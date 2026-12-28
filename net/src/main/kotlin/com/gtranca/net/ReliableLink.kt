package com.gtranca.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Uma conexão confiável sobre o [LocalTransport] (§16.5): numera o que sai, guarda o que ainda não foi confirmado e o
 * **reenvia** quando falta (pedido de reenvio do outro lado, ao ver uma lacuna) ou quando a confirmação não chega a tempo
 * (a última mensagem perdida não deixa lacuna). Confirmações vão junto de toda mensagem ([Envelope.ack]) e, sem nada a
 * enviar, num [AckOnly] depois de [ackDelayMillis]. Os temporizadores só existem enquanto há o que confirmar ou reenviar
 * (nada roda com a conexão parada) e desistem depois de [maxResends] tentativas (a queda é avisada pelo transporte).
 *
 * Todas as funções `...Locked` exigem a [lock] da sessão dona; os temporizadores a tomam sozinhos.
 *
 * **Envio físico fora da trava da sessão (§16.15, achado numa investigação de regressão, 26/12/2026):** o
 * [transport] pode demorar segundos de verdade (o Nearby serializa as chamadas do serviço do Google) — por isso
 * [transmit] e [control] só **enfileiram** os bytes em [outbox] (operação local, instantânea) em vez de chamar
 * [LocalTransport.send] na hora; um único consumidor por enlace ([sender]) drena a fila numa corrotina própria, sem
 * nunca tomar o [lock] da sessão. Isso preserva a ordem de **saída** deste enlace (um consumidor só); a ordem de
 * **chegada** já tolera reordenação (o lado de quem recebe reordena pela sequência, [SequencedLink]), então um envio
 * lento aqui nunca prende o laço único de eventos da sessão nem os outros enlaces (era a causa da tela travar ao
 * iniciar o jogo com todos já conectados: `HostSession.beginPlan` mandava `GameStarted` a cada convidado, um de cada
 * vez, com a trava da sessão presa até cada envio voltar do Nearby).
 *
 * **[close] não espera nada (achado numa 2ª investigação de regressão, no mesmo dia):** a 1ª versão desta correção
 * fazia [close] suspender até a fila esvaziar (`sender.join()`), para a recusa final de uma sessão não se perder —
 * mas isso tirou a garantia de ordem entre "a última mensagem saiu" e "a conexão caiu" que o chamador original
 * (`transport.send` síncrono) dava de graça, e um teste pego ao vivo mostrou que esperar um `Job` que mora no mesmo
 * `Mutex`/`Dispatcher` de teste trava às vezes (corrida, não determinística). Por isso [close] agora só fecha
 * [outbox] **sem cancelar [sender]**: quem chama nunca mais espera nada, e [sender] continua sozinho, fora da trava,
 * até a fila esvaziar — só então ele mesmo chama [LocalTransport.disconnect] (por isso quem chama [close] não deve
 * mais desconectar o transporte na sequência: a ordem "mensagem final antes da queda" passa a ser **sempre**
 * verdadeira, porque as duas coisas são passos consecutivos da mesma corrotina).
 */
class ReliableLink(
    val endpoint: EndpointId,
    private val transport: LocalTransport,
    private val codec: ProtocolCodec,
    private val scope: CoroutineScope,
    private val lock: Mutex,
    private val ackDelayMillis: Long = ACK_DELAY_MILLIS,
    private val resendAfterMillis: Long = RESEND_AFTER_MILLIS,
    private val maxResends: Int = MAX_RESENDS,
    /** §16.15 mede a qualidade da conexão (ida e volta e reenvios); `null` = não mede. */
    private val meter: LinkQualityMeter? = null,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** Quando cada mensagem ainda sem confirmação foi enviada (ms), para medir a ida e volta. */
    private val sentAt = HashMap<Long, Long>()

    /** Última mensagem enviada na sequência (ms do [clock]). */
    @Volatile
    var lastSentAt: Long = 0
        private set

    /** Agora, no relógio do enlace (ms). */
    fun now(): Long = clock()
    private val link = SequencedLink()
    private val unacked = ArrayDeque<Pair<Long, Payload>>()
    private var ackSent = 0L
    private var ackJob: Job? = null
    private var resendJob: Job? = null
    private var resends = 0
    private var closed = false
    private var requested: Long? = null

    /** Mensagem na fila de saída; o conteúdo pode ser trocado enquanto ela não saiu ([supersedeLocked]). */
    private class Outgoing(val seq: Long, @Volatile var payload: Payload, val ack: Long)

    /** Fila de saída deste enlace; só [sender] a consome. Nunca registra cartas nem tokens. */
    private val outbox = Channel<Outgoing>(Channel.UNLIMITED)

    /** O que está em [outbox] e ainda não começou a sair. */
    private val waiting = ConcurrentLinkedQueue<Outgoing>()

    /**
     * Único consumidor da fila: o envio físico corre aqui, nunca sob a trava da sessão. Ao esvaziar de vez (fila
     * fechada por [close] e drenada), desconecta sozinho — depois, nunca antes, de tentar tudo que tinha para sair.
     */
    private val sender: Job = scope.launch {
        for (item in outbox) {
            waiting.remove(item)
            runCatching { transport.send(endpoint, codec.encode(item.seq, item.payload, item.ack)) }
        }
        runCatching { transport.disconnect(endpoint) }
    }

    /** Tudo o que foi enviado já foi confirmado pelo outro lado (exige a [lock]). */
    val allConfirmed: Boolean get() = unacked.isEmpty()

    /** Envia [payload] na sequência (será reenviado até ser confirmado). */
    suspend fun sendLocked(payload: Payload) {
        if (closed) return
        val seq = link.nextSeq()
        unacked.addLast(seq to payload)
        val now = clock()
        sentAt[seq] = now
        lastSentAt = now
        transmit(seq, payload)
        armResend()
    }

    /** Processa um envelope recebido; devolve o que está pronto, em ordem (duplicadas e atrasadas somem). */
    suspend fun receiveLocked(envelope: Envelope): List<Payload> {
        if (closed) return emptyList()
        confirm(envelope.ack)
        if (envelope.seq == 0L) {
            return when (val p = envelope.p) {
                is ResendRequest -> {
                    unacked.filter { it.first >= p.from }.forEach { transmit(it.first, it.second) }
                    emptyList()
                }
                AckOnly -> emptyList()
                // Controle da sessão (ex.: confirmação do sucessor): fora da sequência, não segura nem é segurado.
                else -> listOf(p)
            }
        }
        val ready = link.accept(envelope).map { it.p }
        if (ready.isNotEmpty()) requested = null
        // Pede o reenvio uma vez por lacuna (sem tempestade de pedidos); se o reenvio também se perder, o temporizador
        // do outro lado reenvia.
        link.missing?.takeIf { it != requested }?.let { requested = it; control(ResendRequest(it)) }
        if (link.lastInOrder > ackSent) armAck() else if (ready.isEmpty() && link.missing == null) control(AckOnly)
        return ready
    }

    /** Envia [payload] fora da sequência (controle): sem reenvio nem ordem; para o que não pode segurar o resto. */
    suspend fun controlLocked(payload: Payload) {
        if (!closed) control(payload)
    }

    /**
     * Encerra a conexão para a sessão: nada mais sai nem é reenviado. **Não espera nada** (instantâneo, como antes):
     * só fecha [outbox] para novos itens — o que já estava na fila ainda sai, e só depois disso [sender] desconecta o
     * transporte sozinho (ele, não quem chama [close], agora é dono do [LocalTransport.disconnect] deste enlace: por
     * isso quem chamava `transport.disconnect(link.endpoint)` logo depois de [close] não deve mais chamá-lo).
     */
    fun close() {
        if (closed) return
        closed = true
        ackJob?.cancel()
        resendJob?.cancel()
        unacked.clear()
        outbox.close()
    }

    /**
     * Troca por [replacement] toda mensagem ainda não confirmada, na fila ou à espera de reenvio, que atende a [stale]:
     * o que deixou de valer não sai mais. A numeração não muda, então o outro lado não fica com uma lacuna na sequência.
     */
    fun supersedeLocked(replacement: Payload, stale: (Payload) -> Boolean) {
        waiting.forEach { if (stale(it.payload)) it.payload = replacement }
        for (i in unacked.indices) if (stale(unacked[i].second)) unacked[i] = unacked[i].first to replacement
    }

    private fun confirm(ack: Long) {
        if (ack <= 0) return
        var progressed = false
        while (unacked.isNotEmpty() && unacked.first().first <= ack) {
            val seq = unacked.removeFirst().first
            sentAt.remove(seq)?.let { meter?.onRtt(clock() - it) }
            progressed = true
        }
        if (progressed) resends = 0
        if (unacked.isEmpty()) {
            resendJob?.cancel()
            resendJob = null
        }
    }

    /** Só enfileira (instantâneo, local): o envio físico é do [sender], fora da trava de quem chamou. */
    private fun transmit(seq: Long, payload: Payload) {
        ackSent = link.lastInOrder
        enqueue(Outgoing(seq, payload, ackSent))
    }

    /** Só enfileira (instantâneo, local): o envio físico é do [sender], fora da trava de quem chamou. */
    private fun control(payload: Payload) {
        ackSent = link.lastInOrder
        enqueue(Outgoing(0, payload, ackSent))
    }

    private fun enqueue(item: Outgoing) {
        waiting.add(item)
        if (!outbox.trySend(item).isSuccess) waiting.remove(item)
    }

    private fun armAck() {
        if (ackJob?.isActive == true) return
        ackJob = scope.launch {
            delay(ackDelayMillis)
            lock.withLock {
                ackJob = null
                if (!closed && link.lastInOrder > ackSent) control(AckOnly)
            }
        }
    }

    private fun armResend() {
        if (resendJob?.isActive == true) return
        resendJob = scope.launch {
            while (true) {
                delay(resendAfterMillis)
                val again = lock.withLock {
                    if (closed || unacked.isEmpty() || resends >= maxResends) {
                        resendJob = null
                        return@withLock false
                    }
                    resends++
                    meter?.onResend()
                    unacked.toList().forEach { transmit(it.first, it.second) }
                    true
                }
                if (!again) break
            }
        }
    }

    companion object {
        const val ACK_DELAY_MILLIS: Long = 200
        const val RESEND_AFTER_MILLIS: Long = 1_000
        const val MAX_RESENDS: Int = 5
    }
}
