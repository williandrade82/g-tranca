package com.gtranca.online.admin

import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory

/**
 * Mecanismo de envio (Sec18.7): a cada [POLL_MS] comeca os envios cuja hora chegou e esvazia a fila respeitando o
 * limite de 24 horas, o intervalo entre e-mails, a pausa e o descadastro. Tudo o que decide fica no banco
 * ([EmailStore]); reiniciar o servico continua de onde parou, sem repetir ninguem.
 */
class EmailWorker(
    private val store: EmailStore,
    private val audience: EmailAudience,
    private val sender: MailSender,
    private val clock: () -> Long,
    private val sleep: (Long) -> Unit,
) {
    // Nunca o endereco nem o texto do e-mail no log.
    private val log = LoggerFactory.getLogger("admin.email")

    fun start() = thread(name = "email-worker", isDaemon = true) {
        while (true) {
            try {
                runOnce()
            } catch (e: InterruptedException) {
                return@thread
            } catch (e: Exception) {
                log.error("ciclo de envio falhou: {}", e.toString())
            }
            Thread.sleep(POLL_MS)
        }
    }

    fun runOnce() {
        store.exclusive {
            store.closeInterrupted()
            // Mesmo desligado ou pausado: o evento entra na fila do gatilho e espera como qualquer envio.
            collectEvents()
            // Desligado ou pausado: nem fixa destinatarios (o grupo e lido quando o envio comeca de verdade).
            if (store.readyToSend()) {
                beginDue()
                if (store.hasWork()) drain()
            }
            store.completeFinished()
        }
    }

    private var lobbyDown = false

    /** Le os eventos do lobby e poe na fila dos gatilhos. So confirma (apaga la) depois de gravar aqui. */
    private fun collectEvents() {
        try {
            do {
                val events = runBlocking { audience.events(EVENTS_PAGE) }
                if (events.isNotEmpty()) {
                    store.queueEvents(events)
                    runBlocking { audience.ackEvents(events.map { it.id }) }
                }
            } while (events.size == EVENTS_PAGE)
            lobbyDown = false
        } catch (e: LobbyAdminGatewayException) {
            if (!lobbyDown) log.warn("gatilhos esperando, lobby-service indisponivel: {}", e.message)
            lobbyDown = true
        }
    }

    private fun beginDue() {
        for ((id, group) in store.dueCampaigns()) {
            try {
                val members = runBlocking { audience.members(group) }
                store.begin(id, members)
                log.info("envio {} comecou: {} destinatarios", id, members.size)
            } catch (e: LobbyAdminGatewayException) {
                log.warn("envio {} adiado, lobby-service indisponivel: {}", id, e.message)
            } catch (e: AdminException) {
                log.warn("envio {} adiado: {}", id, e.message)
            }
        }
    }

    private fun drain() {
        var connection: MailConnection? = null
        try {
            val config = store.serverConfig() ?: return
            connection = sender.open(config)
            var failuresInARow = 0
            repeat(MAX_PER_CYCLE) { i ->
                if (i > 0 && config.intervalSeconds > 0) sleep(config.intervalSeconds * 1_000L)
                // Reconecta ANTES de reservar: falha de conexao nunca gasta vaga nem destinatario.
                if (!connection!!.alive) {
                    connection!!.close()
                    connection = sender.open(config)
                }
                val claimed = store.claimNext(config.updatedMs) ?: return
                val url = unsubscribeUrl(config.publicUrl, claimed.token)
                val result = connection!!.send(claimed.to, EmailTemplateRenderer.render(claimed.subject, claimed.body, claimed.to, url, claimed.format), url)
                store.finish(claimed.id, result)
                failuresInARow = if (result == SendResult.Sent) 0 else failuresInARow + 1
                if (result is SendResult.Deferred && result.serverWide) {
                    return pause(result.error, SERVER_PAUSE_MS)
                }
                if (failuresInARow >= MAX_FAILURES_IN_A_ROW) {
                    val last = when (result) {
                        is SendResult.Rejected -> result.error
                        is SendResult.Deferred -> result.error
                        is SendResult.Unknown -> result.error
                        SendResult.Sent -> ""
                    }
                    return pause("$MAX_FAILURES_IN_A_ROW falhas seguidas. Última: $last", SERVER_PAUSE_MS)
                }
            }
        } catch (e: MailConnectionException) {
            pause(e.message.orEmpty(), CONNECTION_PAUSE_MS)
        } finally {
            connection?.close()
        }
    }

    private fun pause(error: String, ms: Long) {
        log.warn("fila de e-mail pausada por {} min", ms / 60_000)
        store.pause(error, ms)
    }

    /** E-mail de teste para [to]: gasta uma vaga do limite, funciona com o envio desligado. */
    fun sendTest(to: Recipient, subject: String, body: String, format: EmailFormat = EmailFormat.MARKDOWN): SendResult {
        val config = store.serverConfig() ?: return SendResult.Rejected("Configure o servidor de e-mail primeiro.")
        return sender.open(config).use { connection ->
            if (!store.reserveTest()) return SendResult.Rejected("O limite de e-mails das últimas 24 horas foi atingido.")
            val url = unsubscribeUrl(config.publicUrl, store.unsubscribeToken(to.email))
            connection.send(to, EmailTemplateRenderer.render(subject, body, to, url, format), url)
        }
    }

    companion object {
        const val POLL_MS = 15_000L
        const val MAX_PER_CYCLE = 200
        const val EVENTS_PAGE = 100
        const val MAX_FAILURES_IN_A_ROW = 5
        const val CONNECTION_PAUSE_MS = 5 * 60_000L
        const val SERVER_PAUSE_MS = 60 * 60_000L

        fun unsubscribeUrl(publicUrl: String, token: String) = "$publicUrl/sair?t=$token"
    }
}
