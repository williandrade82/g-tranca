package com.gtranca.online.admin

import com.gtranca.online.contracts.AccountCodePurpose
import java.time.Instant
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
            remindReports()
        }
    }

    private var nextReportCheckMs = 0L

    /**
     * Sec18.14: a partir das 9 h de Brasilia, no maximo um e-mail por dia para o administrador mais antigo se houver denuncia
     * esperando. Mensagem de servico: sai mesmo com os envios desligados. O dia e marcado ANTES de enviar, para nunca repetir.
     */
    private fun remindReports() {
        val now = clock()
        if (now < nextReportCheckMs) return
        nextReportCheckMs = now + REPORT_CHECK_MS
        val local = Instant.ofEpochMilli(now).atZone(EmailStore.BRASILIA)
        val day = local.toLocalDate().toString()
        if (local.hour < REPORT_HOUR || store.reportNoticeSent(day)) return
        try {
            val waiting = runBlocking { audience.reportsWaiting() }
            val to = store.oldestAdministrator()
            val config = store.serverConfig()
            if (waiting == 0 || to == null || config == null) return
            sender.open(config).use { connection ->
                if (!store.reserveTest() || !store.markReportNotice(day)) return
                val result = connection.send(Recipient(to, ""), EmailTemplateRenderer.renderReports(waiting), null)
                if (result != SendResult.Sent) log.warn("aviso de denuncias nao enviado: {}", result::class.simpleName)
            }
        } catch (e: LobbyAdminGatewayException) {
            log.warn("aviso de denuncias adiado, lobby-service indisponivel: {}", e.message)
        } catch (e: MailConnectionException) {
            log.warn("aviso de denuncias adiado: sem conexao com o servidor de e-mail")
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
            if (!store.reserveTest()) return SendResult.Rejected("O limite de e-mails das últimas 24 horas foi atingido (20% ficam guardados para os códigos de conta).")
            val url = unsubscribeUrl(config.publicUrl, store.unsubscribeToken(to.email))
            connection.send(to, EmailTemplateRenderer.render(subject, body, to, url, format), url)
        }
    }

    @Volatile private var codeFailedMs = 0L

    /**
     * Da para enviar um codigo agora? Quem pergunta ainda nao olhou se a conta existe, entao a resposta nao a revela.
     * Depois de uma falha do servidor de e-mail, responde nao por [CODE_RETRY_MS].
     */
    fun canSendCode(): Boolean = clock() - codeFailedMs >= CODE_RETRY_MS && store.codeSlotFree() &&
        try {
            store.serverConfig() != null
        } catch (e: MailConnectionException) {
            false
        }

    /**
     * Codigo de conta (Sec18.7): sai na hora, mesmo com os envios desligados, pausados ou para quem saiu da lista. Nunca
     * entra no historico, e nem o codigo nem o endereco vao para o log. @return `true` = entregue ao servidor de e-mail.
     */
    fun sendCode(email: String, purpose: AccountCodePurpose, code: String): Boolean {
        val result = try {
            val config = store.serverConfig() ?: return false
            sender.open(config).use { connection ->
                if (!store.reserveCode()) return false
                connection.send(Recipient(email, ""), EmailTemplateRenderer.renderCode(purpose, code), null)
            }
        } catch (e: MailConnectionException) {
            codeFailedMs = clock()
            log.warn("codigo de conta nao enviado: sem conexao com o servidor de e-mail")
            return false
        }
        if (result == SendResult.Sent) return true
        if (result is SendResult.Deferred && result.serverWide) codeFailedMs = clock()
        // O texto do erro pode trazer o endereco: so o tipo vai para o log.
        log.warn("codigo de conta nao enviado: {}", result::class.simpleName)
        return false
    }

    companion object {
        const val REPORT_HOUR = 9
        const val REPORT_CHECK_MS = 10 * 60_000L
        const val CODE_RETRY_MS = 60_000L
        const val POLL_MS = 15_000L
        const val MAX_PER_CYCLE = 200
        const val EVENTS_PAGE = 100
        const val MAX_FAILURES_IN_A_ROW = 5
        const val CONNECTION_PAUSE_MS = 5 * 60_000L
        const val SERVER_PAUSE_MS = 60 * 60_000L

        fun unsubscribeUrl(publicUrl: String, token: String) = "$publicUrl/sair?t=$token"
    }
}
