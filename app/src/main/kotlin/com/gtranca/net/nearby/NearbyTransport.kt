package com.gtranca.net.nearby

import com.gtranca.net.EndpointId
import com.gtranca.net.LocalTransport
import com.gtranca.net.PresenceAdvert
import com.gtranca.net.TableAdvert
import com.gtranca.net.TransportEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [LocalTransport] sobre o Nearby Connections (`P2P_CLUSTER`, §16): o anfitrião anuncia a mesa, os convidados procuram e
 * conectam, e os bytes do protocolo vão como payload BYTES. Identidade é o token do protocolo, nunca o endpoint (§16.5):
 * toda conexão pedida é aceita aqui e a sessão recusa quem não deve entrar.
 *
 * Decisões (etapa 5):
 * - **Anúncio:** o Nearby não atualiza o `endpointInfo`; trocar os dados exige parar e anunciar de novo. Parar de
 *   anunciar **não** derruba as conexões existentes. Como a sessão chama [advertise] a cada mudança da sala, aqui só se
 *   reanuncia se os **bytes** mudaram (senão a busca dos outros veria a mesa sumir e voltar, e o sucessor poderia
 *   assumir sem queda, §16.10).
 * - **Busca única e compartilhada:** o Nearby permite uma busca por cliente; vários coletores (lista de mesas, vigia do
 *   anfitrião, reconexão) dividem a mesma, que pára [lingerMillis] depois do último sair. Busca recém-ligada não emite a
 *   lista vazia: espera até achar algo ou [warmUpMillis] (o `discover().first()` da sessão não pode ver "nenhuma mesa"
 *   só porque o rádio acabou de ligar).
 * - **Tamanho:** payload BYTES tem teto de [NearbyApi.maxBytes] (1 MB no AAR 19.5.1); as mensagens do protocolo ficam
 *   muito abaixo (ver o teste de tamanho), então não há fragmentação; acima do teto, o envio é recusado.
 * - Envio a uma ponta que caiu é descartado em silêncio (como no transporte em memória): o reenvio é do protocolo.
 * - **Presença sempre atualizada (§16.2, §16.15):** o Nearby avisa `onLost` com atraso grande (ou nunca) quando o
 *   anunciante só para. Enquanto alguém observa [discoverPresence], a busca recomeça a cada [refreshMillis] (o Nearby
 *   reporta de novo quem continua no ar) e a presença não revista em [sweepGraceMillis] sai da lista. As listas não são
 *   apagadas no recomeço (quem continua não pisca), as **mesas** não são varridas (a "mesa sumida" do sucessor, §16.10,
 *   continua dependendo só do `onLost`) e as conexões não são afetadas.
 * - Nada é logado (nem bytes, nem nomes).
 */
class NearbyTransport(
    private val api: NearbyApi,
    private val scope: CoroutineScope,
    private val warmUpMillis: Long = WARM_UP_MILLIS,
    private val lingerMillis: Long = LINGER_MILLIS,
    private val connectTimeoutMillis: Long = CONNECT_TIMEOUT_MILLIS,
    private val lowPowerTimeoutMillis: Long = LOW_POWER_TIMEOUT_MILLIS,
    /** Relógio do aquecimento da busca (o virtual nos testes). */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val refreshMillis: Long = PRESENCE_REFRESH_MILLIS,
    private val sweepGraceMillis: Long = PRESENCE_SWEEP_GRACE_MILLIS,
    private val leavingMillis: Long = PRESENCE_LEAVING_MILLIS,
    private val lostGraceMillis: Long = PRESENCE_LOST_GRACE_MILLIS,
    /** §16.15 modo ativo (telas *Iniciar novo jogo* e *Seleção de jogadores*): busca e folgas mais curtas. */
    private val activeRefreshMillis: Long = ACTIVE_REFRESH_MILLIS,
    private val activeSweepGraceMillis: Long = ACTIVE_SWEEP_GRACE_MILLIS,
    private val activeLostGraceMillis: Long = ACTIVE_LOST_GRACE_MILLIS,
    /** §16.15 rajada da atualização imediata: busca a cada [burstRefreshMillis] por [BURST_MILLIS]. */
    private val burstRefreshMillis: Long = BURST_REFRESH_MILLIS,
    /** §16.15 orçamento de buscas: no máximo [restartBudget] recomeços por janela de [restartWindowMillis], com [minRestartGapMillis] entre eles. */
    private val restartBudget: Int = RESTART_BUDGET,
    private val restartWindowMillis: Long = RESTART_WINDOW_MILLIS,
    private val minRestartGapMillis: Long = MIN_RESTART_GAP_MILLIS,
    private val burstSweepGraceMillis: Long = BURST_SWEEP_GRACE_MILLIS,
    /** Diagnóstico (só no build debug): eventos sem nomes, fotos nem bytes. */
    private val log: (String) -> Unit = {},
    /** §16.15 prazo de cada chamada ao Nearby (iniciar anúncio/busca, pedir/aceitar conexão). */
    private val apiTimeoutMillis: Long = API_TIMEOUT_MILLIS,
    /** §16.15 prazo de iniciar a busca (mais longo: até 2,5 s medidos nos aparelhos). */
    private val discoveryTimeoutMillis: Long = DISCOVERY_TIMEOUT_MILLIS,
    /**
     * §16.15 prazo do envio de bytes (achado numa investigação de regressão, 26/12/2026): sem ele, `sendPayload`
     * preso no serviço do Google travava a sessão inteira (o `:net` só manda bytes de dentro da trava de contabilidade
     * de [ReliableLink], nunca da trava da sessão — mas sem prazo aqui um envio podia ficar pendurado por dezenas de
     * segundos do mesmo jeito que `startAdvertising`/`startDiscovery`/`requestConnection`, §16.15).
     */
    private val sendTimeoutMillis: Long = SEND_TIMEOUT_MILLIS,
) : LocalTransport {

    /** §16.2 quando cada presença foi vista (achada) pela última vez, por endpoint. */
    private val presenceSeen = mutableMapOf<String, Long>()

    /** §16.2 chaves que a varredura não remove (marcadas, recrutadas, anfitrião de quem aceitou). */
    @Volatile
    private var pinnedKeys: Set<String> = emptySet()

    /** §16.2 remoções adiadas pelo aviso de perda do Nearby (a presença pode voltar com outro endpoint). */
    private val lostJobs = mutableMapOf<String, Job>()

    override fun pinPresence(keys: Set<String>) {
        pinnedKeys = keys
    }

    @Volatile
    private var active = false

    /** Acorda o laço da busca quando o modo muda (o recomeço não espera o intervalo econômico). */
    private val modeChanged = Channel<Unit>(Channel.CONFLATED)

    /** Recomeços rápidos que ainda restam da rajada (a atualização imediata). */
    @Volatile
    private var burstLeft = 0

    /** Quando cada início de busca aconteceu (o inicial e os recomeços), para o orçamento de §16.15. */
    private val startTimes = ArrayDeque<Long>()

    /** Registra um início de busca (exige a trava `control`). */
    private fun recordStartLocked() {
        startTimes.addLast(now())
        while (startTimes.size > 16) startTimes.removeFirst()
    }

    /**
     * §16.15 quanto falta para poder recomeçar a busca: espera a janela de 30 s liberar quando o orçamento acabou e
     * respeita o intervalo mínimo entre inícios. 0 = pode agora. O Android limita os inícios de varredura por app e, acima
     * do limite, a varredura volta vazia sem aviso.
     */
    private fun restartWaitLocked(): Long {
        val t = now()
        while (startTimes.isNotEmpty() && t - startTimes.first() >= restartWindowMillis) startTimes.removeFirst()
        val gap = startTimes.lastOrNull()?.let { minRestartGapMillis - (t - it) } ?: 0
        val budget = if (startTimes.size >= restartBudget) startTimes.first() + restartWindowMillis - t else 0
        return maxOf(gap, budget, 0)
    }

    private fun bursting() = active && burstLeft > 0
    private fun refreshInterval() =
        if (bursting()) burstRefreshMillis else if (searchHolds > 0) SEARCH_HOLD_REFRESH_MILLIS else if (active) activeRefreshMillis else refreshMillis

    /** Quantos aparelhos pedem a busca "viva" para entrar numa mesa ([holdSearch]); o laço de recomeço roda enquanto houver. */
    private var searchHolds = 0

    /**
     * §16.2, §16.15 quem procura a mesa para entrar nela: a busca recomeça a cada [SEARCH_HOLD_REFRESH_MILLIS] (dentro do
     * orçamento de buscas), porque o anúncio novo só é visto quando a busca recomeça.
     */
    override suspend fun holdSearch(on: Boolean) {
        control.withLock {
            if (on) {
                log("search hold on")
                if (searchHolds++ == 0 && refresher == null) refresher = scope.launch { refreshPresence() }
            } else if (searchHolds > 0 && --searchHolds == 0 && presenceSubscribers == 0) {
                refresher?.cancel()
                refresher = null
            }
        }
        modeChanged.trySend(Unit)
    }
    private fun sweepGrace() = if (bursting()) burstSweepGraceMillis else if (active) activeSweepGraceMillis else sweepGraceMillis

    /**
     * §16.2, §16.15 atualização imediata: até [BURST_RESTARTS] recomeços rápidos da busca (2,5 s um do outro), sempre dentro
     * do orçamento de buscas, e volta ao ritmo do modo ativo. Só vale no modo ativo; pedido durante uma rajada em andamento
     * é ignorado (toques repetidos não somam). [durationMillis] é só a compatibilidade com a interface.
     */
    override fun burst(durationMillis: Long) {
        if (!active) return
        if (bursting()) {
            log("burst ignored: running")
            return
        }
        burstLeft = BURST_RESTARTS
        log("burst start restarts=$BURST_RESTARTS")
        modeChanged.trySend(Unit)
    }

    override fun setActiveMode(active: Boolean) {
        if (this.active == active) return
        this.active = active
        log("active mode=$active")
        modeChanged.trySend(Unit)
    }

    override fun forgetPresence(key: String) {
        val gone = foundPresence.value.filterValues { it.key == key }.keys
        if (gone.isEmpty()) return
        synchronized(presenceSeen) { gone.forEach { presenceSeen.remove(it); presenceMisses.remove(it); lostJobs.remove(it)?.cancel() } }
        log("remove ${key.take(2)}: forgotten t=${now()}")
        foundPresence.update { it - gone }
    }

    /** §16.2 varreduras seguidas em que a presença não foi revista (sai da lista na [SWEEPS_TO_REMOVE]ª). */
    private val presenceMisses = mutableMapOf<String, Int>()
    private var presenceSubscribers = 0
    private var refresher: Job? = null

    private val inbox = Channel<TransportEvent>(Channel.UNLIMITED)
    override val events: Flow<TransportEvent> = inbox.receiveAsFlow()

    private val lock = Any()
    private val connected = mutableSetOf<String>()
    private val pending = mutableMapOf<String, CompletableDeferred<Boolean>>()

    /** Quando cada pedido de conexão em andamento começou: ele só adia o recomeço da busca por [BUSY_HOLD_MILLIS]. */
    private val pendingSince = mutableMapOf<String, Long>()

    /** §16.2 completa quando o anúncio do endpoint foi substituído por um novo antes de o pedido ser atendido. */
    private val replaced = mutableMapOf<String, CompletableDeferred<Unit>>()

    /** Pedidos que o outro lado já atendeu: vão até o fim, mesmo que o anúncio mude. */
    private val initiated = mutableSetOf<String>()

    /** §16.2 [stale] já não existem (o jogador reanunciou): larga na hora os pedidos a eles que ninguém atendeu. */
    private fun abandon(stale: Set<String>) = synchronized(lock) {
        stale.filter { it !in initiated }.forEach { replaced[it]?.complete(Unit) }
    }

    private val control = Mutex()

    /** Trava do anúncio (estado de [advertised]): separada da da busca, para um anúncio lento do Nearby não segurar a busca nem a entrada na mesa. */
    private val adLock = Mutex()
    private var advertised: ByteArray? = null

    /** §16.15 nova tentativa do anúncio que falhou (exige [adLock]); [adRetryPresence] diz se é a presença ou a mesa. */
    private var adRetry: Job? = null
    private var adRetryPresence = false

    private fun cancelAdRetryLocked(presence: Boolean) {
        if (adRetryPresence != presence) return
        adRetry?.cancel()
        adRetry = null
    }

    /** §16.15 quando a última conexão com cada endpoint terminou: o serviço pode segurá-la (e recusar outra) por [OLD_LINK_HOLD_MILLIS]. */
    private val closedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** §16.15 falhas seguidas de conexão por endpoint: a cada [LOW_POWER_TRIES] só com BLE, uma pelo meio que o Nearby escolher. */
    private val connectFailures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** Quando o anúncio mudou pela última vez: o pedido de conexão espera a calma depois de uma troca ([ADVERT_SETTLE_MILLIS]). */
    @Volatile
    private var lastAdvertChangeAt = Long.MIN_VALUE / 2

    /** Pedido de busca imediata (endpoint morto): o laço de recomeço não espera o intervalo. */
    @Volatile
    private var kicked = false

    /** O que está anunciado agora é a presença (§16.2), não uma mesa: um aparelho anuncia uma coisa por vez. */
    private var advertisingPresence = false

    /** Mesas achadas, por endpoint do Nearby (a mesma mesa pode reaparecer com outro endpoint depois de reanunciar). */
    private val found = MutableStateFlow<Map<String, TableAdvert>>(emptyMap())

    /** §16.2 jogadores próximos achados (presença), por endpoint do Nearby. */
    private val foundPresence = MutableStateFlow<Map<String, PresenceAdvert>>(emptyMap())
    private var subscribers = 0
    private var discovering = false
    private var discoveryStartedAt = 0L
    private var lingerJob: Job? = null

    private val connectionCallback = object : ConnectionCallback {
        override fun onInitiated(endpointId: String) {
            synchronized(lock) { if (endpointId in pending) initiated += endpointId }
            scope.launch {
                runCatching { call("acceptConnection") { api.acceptConnection(endpointId) { id, bytes -> inbox.trySend(TransportEvent.Received(EndpointId(id), bytes)) } } }
                    .onFailure { synchronized(lock) { pending.remove(endpointId) }?.complete(false) }
            }
        }

        override fun onResult(endpointId: String, success: Boolean) {
            val waiting = synchronized(lock) {
                if (success) connected += endpointId
                pending.remove(endpointId)
            }
            if (success) inbox.trySend(TransportEvent.Connected(EndpointId(endpointId)))
            waiting?.complete(success)
        }

        override fun onDisconnected(endpointId: String) = dropped(endpointId)
    }

    private val discoveryCallback = object : DiscoveryCallback {
        override fun onFound(endpointId: String, endpointInfo: ByteArray) {
            // O primeiro byte distingue a presença (§16.2) do anúncio de mesa.
            if (AdvertCodec.isPresence(endpointInfo)) {
                val presence = AdvertCodec.decodePresence(endpointInfo) ?: return
                found.update { it - endpointId }
                if (presence.leaving) {
                    // §16.2 "saindo": todas as entradas com a chave somem na hora.
                    log("found leaving ${presence.key.take(2)}")
                    val gone = foundPresence.value.filterValues { it.key == presence.key }.keys + endpointId
                    synchronized(presenceSeen) { gone.forEach { presenceSeen.remove(it); presenceMisses.remove(it) } }
                    foundPresence.update { it - gone }
                    return
                }
                log("found presence ${presence.key.take(2)}")
                // A chave é a identidade: o endpoint antigo da mesma chave é descartado (quem reanuncia não duplica).
                val stale = foundPresence.value.filter { it.value.key == presence.key && it.key != endpointId }.keys
                if (stale.isNotEmpty()) log("dedupe ${presence.key.take(2)} x${stale.size}")
                synchronized(presenceSeen) {
                    presenceSeen[endpointId] = now()
                    presenceMisses.remove(endpointId)
                    stale.forEach { presenceSeen.remove(it); presenceMisses.remove(it) }
                    lostJobs.remove(endpointId)?.cancel()
                    stale.forEach { lostJobs.remove(it)?.cancel() }
                }
                foundPresence.update { (it - stale) + (endpointId to presence) }
                abandon(stale)
                return
            }
            val advert = AdvertCodec.decode(endpointInfo) ?: return
            foundPresence.update { it - endpointId }
            found.update { it + (endpointId to advert) }
        }

        override fun onLost(endpointId: String) {
            log("lost ${endpointId.take(2)}")
            found.update { it - endpointId }
            val presence = foundPresence.value[endpointId] ?: return
            // §16.2 quem para e reanuncia não pisca: a presença só sai se não reaparecer na folga.
            synchronized(presenceSeen) {
                lostJobs.remove(endpointId)?.cancel()
                lostJobs[endpointId] = scope.launch {
                    delay(if (active) activeLostGraceMillis else lostGraceMillis)
                    synchronized(presenceSeen) { lostJobs.remove(endpointId); presenceSeen.remove(endpointId); presenceMisses.remove(endpointId) }
                    val current = foundPresence.value[endpointId]
                    if (current != null && current.key == presence.key) {
                        log("remove ${presence.key.take(2)}: lost grace")
                        foundPresence.update { it - endpointId }
                    }
                }
            }
        }
    }

    private fun dropped(endpointId: String) {
        val was = synchronized(lock) { connected.remove(endpointId) }
        if (was) {
            closedAt[endpointId] = now()
            inbox.trySend(TransportEvent.Disconnected(EndpointId(endpointId)))
        }
    }

    // ---- anúncio ----------------------------------------------------------------------------------------------------

    override suspend fun advertise(advert: TableAdvert) = advertiseBytes(AdvertCodec.encode(advert), presence = false)

    /** §16.2 anuncia a presença deste jogador (fora de um jogo); toma o lugar de qualquer anúncio anterior. */
    override suspend fun advertisePresence(presence: PresenceAdvert) =
        advertiseBytes(AdvertCodec.encodePresence(presence), presence = true)

    private suspend fun advertiseBytes(bytes: ByteArray, presence: Boolean, attempt: Int = 0) {
        adLock.withLock {
            // Pedido novo: vale ele, não a nova tentativa do anterior (que é quem chama quando attempt > 0).
            if (attempt == 0) adRetry?.cancel()
            adRetry = null
            val current = advertised
            if (current != null && current.contentEquals(bytes)) return
            // §16.2, §16.15 a mesa do jogo tem prioridade: a presença nunca a substitui (só o fim da mesa libera o anúncio).
            if (presence && current != null && !advertisingPresence) {
                log("advertise presence skipped: table on air")
                return
            }
            if (!presence) log("advertise table")
            if (current != null) api.stopAdvertising()
            advertised = null
            try {
                call("startAdvertising") { api.startAdvertising(bytes, connectionCallback) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Sem resposta no prazo: pede a parada do que ficou pendente no serviço, para o próximo anúncio começar limpo.
                runCatching { api.stopAdvertising() }
                // Falha do rádio não fecha o app nem derruba a mesa: as conexões seguem e o mesmo anúncio é tentado de novo.
                val wait = AD_RETRY_MILLIS[minOf(attempt, AD_RETRY_MILLIS.lastIndex)]
                log("advertise failed ${e.message?.take(40)}: retry in $wait ms")
                adRetryPresence = presence
                adRetry = scope.launch {
                    delay(wait)
                    advertiseBytes(bytes, presence, attempt + 1)
                }
                return
            }
            advertised = bytes
            advertisingPresence = presence
            lastAdvertChangeAt = now()
        }
    }

    /** Para o anúncio da mesa (a presença, se for ela no ar, continua). */
    override suspend fun stopAdvertising() = stopKind(presence = false)

    /**
     * §16.2, §16.15 para a presença (a mesa, se for ela no ar, continua): antes, anuncia "saindo" com a mesma chave por
     * [leavingMillis], para os outros tirarem o jogador da lista na hora.
     */
    override suspend fun stopPresence(announceLeaving: Boolean) {
        val leaving = adLock.withLock {
            cancelAdRetryLocked(presence = true)
            val current = advertised
            if (current == null || !advertisingPresence) return
            if (!announceLeaving) {
                // §16.15 quem vai entrar numa mesa não mexe mais no anúncio (o aviso de saída já foi por mensagem): só para.
                api.stopAdvertising()
                advertised = null
                lastAdvertChangeAt = now()
                log("advertise stopped (no leaving)")
                return
            }
            val presence = AdvertCodec.decodePresence(current) ?: return@withLock null
            if (presence.leaving) return@withLock null
            val bytes = AdvertCodec.encodePresenceLeaving(presence.key)
            api.stopAdvertising()
            advertised = null
            runCatching { call("startAdvertising") { api.startAdvertising(bytes, connectionCallback) } }.onSuccess { advertised = bytes; log("advertise leaving") }
            bytes.takeIf { advertised === it }
        }
        if (leaving != null) delay(leavingMillis)
        adLock.withLock {
            // Outra coisa (a mesa, ou a presença de novo) pode ter tomado o lugar durante o aviso.
            if (leaving != null && advertised !== leaving) return
            if (advertised == null || !advertisingPresence) return
            api.stopAdvertising()
            advertised = null
        }
    }

    private suspend fun stopKind(presence: Boolean) {
        adLock.withLock {
            cancelAdRetryLocked(presence)
            if (advertised == null || advertisingPresence != presence) return
            api.stopAdvertising()
            advertised = null
            lastAdvertChangeAt = now()
        }
    }

    // ---- busca -----------------------------------------------------------------------------------------------------

    override fun discover(): Flow<List<TableAdvert>> = flow {
        val startedAt = acquireDiscovery()
        try {
            val waited = now() - startedAt
            if (waited < warmUpMillis) withTimeoutOrNull(warmUpMillis - waited) { found.first { it.isNotEmpty() } }
            emitAll(found.map { it.values.toList() }.distinctUntilChanged())
        } finally {
            releaseDiscovery()
        }
    }

    /** §16.2 jogadores próximos achados (a mesma busca das mesas, sem o aquecimento: a lista vazia vale como "Recrutando"). */
    override fun discoverPresence(): Flow<List<PresenceAdvert>> = flow {
        acquireDiscovery()
        control.withLock {
            if (presenceSubscribers++ == 0 && refresher == null) refresher = scope.launch { refreshPresence() }
        }
        try {
            emitAll(foundPresence.map { it.values.toList() }.distinctUntilChanged())
        } finally {
            scope.launch { control.withLock { if (--presenceSubscribers == 0 && searchHolds == 0) { refresher?.cancel(); refresher = null } } }
            releaseDiscovery()
        }
    }

    /**
     * §16.2, §16.15 recomeça a busca periodicamente e tira da lista as presenças que não reapareceram em
     * [SWEEPS_TO_REMOVE] recomeços seguidos. Falha ao religar não abandona: tenta de novo depois de [RESTART_RETRY_MILLIS].
     * Com conexão de presença pendente ou aberta (troca de fotos), o recomeço é adiado (no Nearby ele pode abortá-la).
     */
    private suspend fun refreshPresence() {
        waitRefresh(refreshInterval())
        while (true) {
            if (presenceConnectionBusy()) {
                delay(RESTART_RETRY_MILLIS)
                continue
            }
            // §16.15 orçamento de buscas: sem ele o laço espera; recomeço pulado nunca conta como perda de ninguém.
            val wait = control.withLock { restartWaitLocked() }
            if (wait > 0) {
                log("restart skipped budget=${startTimes.size}/$restartBudget wait=$wait ms")
                delay(wait)
                continue
            }
            val restartedAt = control.withLock {
                if (subscribers == 0) return@withLock null
                val at = now()
                if (discovering) runCatching { api.stopDiscovery() }
                recordStartLocked()
                try {
                    call("startDiscovery", discoveryTimeoutMillis) { api.startDiscovery(discoveryCallback) }
                    discovering = true
                    if (burstLeft > 0) burstLeft--
                    log("restart ok budget=${startTimes.size}/$restartBudget")
                    at
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    discovering = false
                    runCatching { api.stopDiscovery() } // o pedido pode completar depois do prazo
                    log("restart failed ${e.message?.take(40)} (no sweep)")
                    null
                }
            }
            if (restartedAt == null) {
                // Falha não conta como perda (sem varredura) e o próximo recomeço também respeita o orçamento.
                delay(RESTART_RETRY_MILLIS)
                continue
            }
            val grace = sweepGrace()
            delay(grace)
            sweep(restartedAt)
            waitRefresh((refreshInterval() - grace).coerceAtLeast(0))
        }
    }

    /** Espera o intervalo da busca, ou menos se o modo mudou nesse meio tempo. */
    private suspend fun waitRefresh(millis: Long) {
        if (kicked) {
            kicked = false
            return
        }
        modeChanged.tryReceive()
        withTimeoutOrNull(millis) { modeChanged.receive() }
        kicked = false
    }

    /**
     * §16.2, §16.15 o endpoint não existe mais (8011): esquece só ele e pede uma busca extra (o laço respeita o orçamento de
     * buscas); o jogador ou a mesa reaparecem com o anúncio novo.
     */
    private fun endpointGone(endpointId: String) {
        synchronized(presenceSeen) { presenceSeen.remove(endpointId); presenceMisses.remove(endpointId); lostJobs.remove(endpointId)?.cancel() }
        found.update { it - endpointId }
        foundPresence.update { it - endpointId }
        log("endpoint gone ${endpointId.take(2)}: forgotten, extra search")
        kicked = true
        modeChanged.trySend(Unit)
    }

    private fun sweep(restartedAt: Long) {
        val live = synchronized(lock) { connected.toSet() }
        val pinned = pinnedKeys
        val remove = synchronized(presenceSeen) {
            foundPresence.value.filter { it.value.key !in pinned }.keys.filter { endpoint ->
                val seen = presenceSeen[endpoint] ?: Long.MIN_VALUE
                if (seen >= restartedAt || endpoint in live) {
                    presenceMisses.remove(endpoint)
                    false
                } else {
                    val misses = (presenceMisses[endpoint] ?: 0) + 1
                    presenceMisses[endpoint] = misses
                    misses >= SWEEPS_TO_REMOVE
                }
            }.toSet().also { gone -> gone.forEach { presenceSeen.remove(it); presenceMisses.remove(it) } }
        }
        if (remove.isNotEmpty()) {
            log("remove x${remove.size}: sweep")
            foundPresence.update { it - remove }
        }
    }

    /**
     * Há pedido de conexão em andamento com um jogador próximo (§16.2): parar a busca nesse momento pode abortá-lo. As
     * conexões já estabelecidas (a de espera do recrutamento) não são afetadas por parar a busca.
     */
    private fun presenceConnectionBusy(): Boolean {
        val presenceEndpoints = foundPresence.value.keys
        // Com a busca pedida para entrar numa mesa, qualquer conexão pendente (a da mesa) também adia o recomeço.
        // Só por [BUSY_HOLD_MILLIS]: o jogador pode ter reanunciado, e o endpoint novo só aparece quando a busca recomeça.
        return synchronized(lock) {
            val fresh = pending.keys.filter { now() - (pendingSince[it] ?: 0) < BUSY_HOLD_MILLIS }
            fresh.any { it in presenceEndpoints } || (searchHolds > 0 && fresh.isNotEmpty())
        }
    }

    /** Liga a busca se preciso; devolve quando ela foi ligada (para o aquecimento). */
    private suspend fun acquireDiscovery(): Long = control.withLock {
        subscribers++
        lingerJob?.cancel()
        lingerJob = null
        if (!discovering) {
            found.value = emptyMap()
            foundPresence.value = emptyMap()
            try {
                call("startDiscovery", discoveryTimeoutMillis) { api.startDiscovery(discoveryCallback) }
                recordStartLocked()
            } catch (e: Exception) {
                runCatching { api.stopDiscovery() } // o pedido pode completar depois do prazo
                subscribers-- // a busca não começou: quem pediu recebe o erro e não fica contado
                throw e
            }
            discovering = true
            discoveryStartedAt = now()
        }
        discoveryStartedAt
    }

    private fun releaseDiscovery() {
        scope.launch {
            control.withLock {
                subscribers--
                if (subscribers > 0 || !discovering) return@withLock
                lingerJob = scope.launch {
                    delay(lingerMillis)
                    control.withLock {
                        if (subscribers == 0 && discovering) {
                            api.stopDiscovery()
                            discovering = false
                            found.value = emptyMap()
                            foundPresence.value = emptyMap()
                        }
                    }
                }
            }
        }
    }

    // ---- conexão e bytes -------------------------------------------------------------------------------------------

    override suspend fun connect(advert: TableAdvert): EndpointId {
        val endpointId = found.value.entries.lastOrNull { it.value.tableId == advert.tableId && it.value.hostId == advert.hostId }?.key
            ?: error("Mesa não encontrada")
        awaitOldLinkClosed(endpointId)
        return connectTo(endpointId)
    }

    /**
     * §16.15 a conexão do recrutamento com o anfitrião ainda está fechando (o enlace desconecta sozinho depois do último
     * envio): usá-la para a mesa daria uma conexão que cai em seguida. Espera o fim; se não vier, fecha à força.
     */
    private suspend fun awaitOldLinkClosed(endpointId: String) {
        val open = { synchronized(lock) { endpointId in connected } }
        if (!open()) return
        log("table connect waits for the old link")
        val closed = withTimeoutOrNull(OLD_LINK_CLOSE_MILLIS) { while (open()) delay(OLD_LINK_POLL_MILLIS) } != null
        if (!closed) {
            log("old link still open: closing")
            disconnect(EndpointId(endpointId))
        }
    }

    /** §16.2 conexão curta com um jogador próximo (pedido da foto). */
    override suspend fun connectPresence(presence: PresenceAdvert): EndpointId = connectTo(
        foundPresence.value.entries.lastOrNull { it.value.key == presence.key }?.key ?: error("Presença não encontrada"),
    )

    private suspend fun connectTo(endpointId: String): EndpointId = try {
        connectEndpoint(endpointId).also {
            connectFailures.remove(endpointId)
            closedAt.remove(endpointId)
            log("connect ok")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Recusa enquanto o serviço ainda segura a conexão anterior: não é defeito do meio.
        val oldLink = e.cause !is ApiTimeoutException && closedAt[endpointId]?.let { now() - it < OLD_LINK_HOLD_MILLIS } == true
        if (!oldLink) connectFailures.merge(endpointId, 1, Int::plus)
        log("connect failed ${(e.cause?.message ?: e.message)?.take(40)}${if (oldLink) " (old link closing)" else ""}")
        throw e
    }

    private suspend fun connectEndpoint(endpointId: String): EndpointId {
        val gone = CompletableDeferred<Unit>()
        val waiting = synchronized(lock) {
            if (endpointId in connected) return EndpointId(endpointId)
            pendingSince[endpointId] = now()
            replaced[endpointId] = gone
            pending.getOrPut(endpointId) { CompletableDeferred() }
        }
        try {
            return requestEndpoint(endpointId, waiting, gone)
        } finally {
            synchronized(lock) {
                pendingSince.remove(endpointId)
                replaced.remove(endpointId)
                initiated.remove(endpointId)
            }
        }
    }

    private suspend fun requestEndpoint(endpointId: String, waiting: CompletableDeferred<Boolean>, gone: CompletableDeferred<Unit>): EndpointId {
        val settle = ADVERT_SETTLE_MILLIS - (now() - lastAdvertChangeAt)
        if (settle > 0) delay(settle)
        val lowPower = (connectFailures[endpointId] ?: 0) % (LOW_POWER_TRIES + 1) < LOW_POWER_TRIES
        if (!lowPower) log("connect via any medium")
        val requestTimeout = if (lowPower) lowPowerTimeoutMillis else connectTimeoutMillis
        try {
            // O pedido pode demorar (o serviço está ocupado) e ainda assim completar: o prazo é o da conexão, não o das outras chamadas.
            // §16.2 se o anúncio for substituído no meio, larga este pedido: o jogador já está em outro endpoint.
            val requested = coroutineScope {
                val request = async { call("requestConnection", requestTimeout) { api.requestConnection(LOCAL_INFO, endpointId, connectionCallback, lowPower) } }
                select {
                    request.onAwait { true }
                    gone.onAwait { false }
                }.also { if (!it) request.cancel() }
            }
            if (!requested) {
                api.disconnect(endpointId)
                error("anuncio substituido")
            }
            if (synchronized(lock) { endpointId in connected }) {
                synchronized(lock) { pending.remove(endpointId) }
                return EndpointId(endpointId)
            }
        } catch (e: Exception) {
            // Prazo estourado, mas o outro lado já respondeu: espera o resultado em vez de derrubar.
            val answered = e is ApiTimeoutException && synchronized(lock) { endpointId in initiated || endpointId in connected }
            if (!answered) {
                synchronized(lock) { pending.remove(endpointId) }
                // §16.15 sem cancelar, o serviço insiste no pedido por dezenas de segundos e não atende mais nada.
                if (e is ApiTimeoutException) runCatching { api.disconnect(endpointId) }
                if (e is EndpointUnknownException) endpointGone(endpointId)
                throw IllegalStateException("Falha ao conectar", e)
            }
        }
        val ok = withTimeoutOrNull(RESULT_TIMEOUT_MILLIS) {
            select {
                waiting.onAwait { it }
                gone.onAwait { false }
            }
        } ?: false
        if (!ok) {
            synchronized(lock) { pending.remove(endpointId) }
            api.disconnect(endpointId)
            error("Falha ao conectar")
        }
        return EndpointId(endpointId)
    }

    override suspend fun send(endpoint: EndpointId, bytes: ByteArray) {
        require(bytes.size <= api.maxBytes) { "Mensagem acima do limite do Nearby" }
        if (synchronized(lock) { endpoint.value !in connected }) return
        // §16.15 prazo no envio (ver o parâmetro sendTimeoutMillis): falha aqui é descartada em silêncio, como já
        // vale para qualquer envio a uma ponta que caiu — o reenvio é do protocolo (ReliableLink), não deste método.
        runCatching { call("sendBytes", sendTimeoutMillis) { api.sendBytes(endpoint.value, bytes) } }
    }

    override suspend fun disconnect(endpoint: EndpointId) {
        api.disconnect(endpoint.value)
        // O Nearby não avisa o lado que desconecta; o transporte em memória avisa os dois, e a sessão conta com isso.
        dropped(endpoint.value)
    }

    /** Larga tudo (sair do modo multijogador). */
    suspend fun close() {
        stopAdvertising()
        stopPresence()
        control.withLock {
            lingerJob?.cancel()
            if (discovering) api.stopDiscovery()
            discovering = false
        }
        synchronized(lock) { connected.toList() }.forEach { disconnect(EndpointId(it)) }
    }

    private fun now(): Long = clock()

    /**
     * §16.15 chamada ao Nearby com prazo de [apiTimeoutMillis]: o serviço do Google serializa as chamadas e uma delas pode
     * ficar presa por dezenas de segundos (ex.: troca de meio em andamento). Estourado o prazo, vira falha (quem chamou
     * trata e tenta de novo) e a trava é liberada. Registra a duração de cada chamada (só no build debug).
     */
    private suspend fun <T> call(name: String, timeoutMillis: Long = apiTimeoutMillis, block: suspend () -> T): T {
        val started = now()
        try {
            val result = kotlinx.coroutines.withTimeout(timeoutMillis) { block() }
            log("api $name ${now() - started} ms")
            return result
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            log("api timeout $name ${now() - started} ms")
            throw ApiTimeoutException("Tempo esgotado: $name", e)
        }
    }

    companion object {
        const val WARM_UP_MILLIS: Long = 3_000

        /** §16.15 espera antes de tentar de novo o anúncio que falhou (a última se repete). */
        val AD_RETRY_MILLIS: List<Long> = listOf(1_000, 2_000, 4_000, 8_000)

        /** §16.15 pedidos de conexão só com BLE antes de deixar o Nearby escolher outro meio. */
        const val LOW_POWER_TRIES: Int = 1

        /** §16.15 prazo do pedido só com BLE; estourado, ele é cancelado no serviço. */
        const val LOW_POWER_TIMEOUT_MILLIS: Long = 6_500

        /** §16.15 o serviço segura a conexão encerrada por até 10 s, e nesse tempo recusa o mesmo aparelho. */
        const val OLD_LINK_HOLD_MILLIS: Long = 12_000

        /** §16.15 espera pelo fim da conexão do recrutamento antes de abrir a da mesa (acima do prazo de um envio). */
        const val OLD_LINK_CLOSE_MILLIS: Long = 3_500
        private const val OLD_LINK_POLL_MILLIS: Long = 25

        const val LINGER_MILLIS: Long = 10_000
        const val CONNECT_TIMEOUT_MILLIS: Long = 20_000

        /** §16.15 pedido atendido pelo serviço: prazo para os dois lados aceitarem. */
        const val RESULT_TIMEOUT_MILLIS: Long = 10_000

        /** §16.15 um pedido de conexão em andamento adia o recomeço da busca por no máximo este tempo. */
        const val BUSY_HOLD_MILLIS: Long = 8_000

        /** §16.15 prazo de cada chamada ao Nearby. */
        const val API_TIMEOUT_MILLIS: Long = 5_000

        /**
         * §16.15 prazo do envio de bytes (`sendPayload`): mais curto que [API_TIMEOUT_MILLIS] porque o envio já corre
         * fora da trava da sessão (um consumidor por enlace, [ReliableLink]) e o protocolo reenvia sozinho; não compensa
         * esperar tanto quanto `startAdvertising`/`requestConnection` antes de desistir desta tentativa.
         */
        const val SEND_TIMEOUT_MILLIS: Long = 3_000

        /** §16.15 calma depois de trocar o anúncio, antes de pedir conexão (a troca no meio do pedido dava erro de rádio). */
        const val ADVERT_SETTLE_MILLIS: Long = 250

        /** §16.15 prazo de iniciar a busca. */
        const val DISCOVERY_TIMEOUT_MILLIS: Long = 8_000

        /** §16.15 a busca recomeça a cada 8 s enquanto alguém observa os jogadores próximos. */
        const val PRESENCE_REFRESH_MILLIS: Long = 15_000

        /** §16.2, §16.15 intervalo de recomeço da busca de quem procura a mesa para entrar (cabe no orçamento de buscas). */
        const val SEARCH_HOLD_REFRESH_MILLIS: Long = 6_000

        /** §16.15 folga depois de cada recomeço para o Nearby reportar de novo quem continua no ar. */
        const val PRESENCE_SWEEP_GRACE_MILLIS: Long = 3_000

        /** §16.15 sai da lista quem não foi revisto em dois recomeços seguidos (cerca de 20 s). */
        const val SWEEPS_TO_REMOVE: Int = 2

        /** §16.15 aviso de "saindo" no ar antes de parar a presença. */
        const val PRESENCE_LEAVING_MILLIS: Long = 500

        /** §16.15 modo ativo: a busca recomeça a cada 1 s, com folga de 0,5 s, e o aviso de perda vale 1 s. */
        const val ACTIVE_REFRESH_MILLIS: Long = 7_500
        const val ACTIVE_SWEEP_GRACE_MILLIS: Long = 1_000

        /** §16.15 atualização imediata: 5 s de busca a cada 1 s (folga de 0,5 s). */
        const val BURST_MILLIS: Long = 5_000
        const val BURST_REFRESH_MILLIS: Long = 2_500

        /** §16.15 a atualização imediata faz no máximo 2 recomeços rápidos. */
        const val BURST_RESTARTS: Int = 2

        /** §16.15 orçamento de buscas: no máximo 4 recomeços por janela móvel de 30 s, nunca em menos de 2,5 s. */
        const val RESTART_BUDGET: Int = 4
        const val RESTART_WINDOW_MILLIS: Long = 30_000
        const val MIN_RESTART_GAP_MILLIS: Long = 2_500
        const val BURST_SWEEP_GRACE_MILLIS: Long = 500
        const val ACTIVE_LOST_GRACE_MILLIS: Long = 1_000

        /** §16.15 folga depois do aviso de perda do Nearby antes de tirar a presença da lista. */
        const val PRESENCE_LOST_GRACE_MILLIS: Long = 3_000

        /** Espera técnica antes de tentar religar a busca (falhou ou havia conexão de presença em andamento). */
        const val RESTART_RETRY_MILLIS: Long = 1_000

        /** Nome local na conexão: neutro (nada privado; a identidade vem no `Hello` do protocolo). */
        private val LOCAL_INFO = byteArrayOf(1)
    }
}

/** §16.15 uma chamada ao Nearby passou do prazo (o serviço pode ainda estar ocupado com ela). */
private class ApiTimeoutException(message: String, cause: Throwable) : IllegalStateException(message, cause)
