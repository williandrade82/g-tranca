package com.gtranca.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** Â§16.2 aviso ao recrutador: o chamado recusou, saiu da mesa ou sumiu ([reason] `null` = "Sair da mesa"). */
data class RecruitNotice(val key: String, val name: String, val refused: Boolean, val reason: RefusalReason?)

/** Jogador chamado (`accepted = false`) ou recrutado deste recrutador, na ordem dos lugares. */
data class Recruit(val key: String, val name: String, val accepted: Boolean)

/** Chamados e recrutados do layout, por lugar. */
fun TableLayout.recruits(): List<Recruit> = slots.mapNotNull {
    when (it) {
        is Slot.Called -> Recruit(it.key, it.name, accepted = false)
        is Slot.Recruited -> Recruit(it.key, it.name, accepted = true)
        else -> null
    }
}

/** Â§16.2 situaÃ§Ã£o deste aparelho como chamado/recrutado por outro recrutador. */
sealed interface RecruitStatus {
    /** Livre: pode ser chamado. */
    data object Free : RecruitStatus

    /**
     * Convite imediato recebido do recrutador [hostKey] (sem prazo): Aceitar ou Recusar. [table] traz aposta, tipo, regras e
     * lugares; [you] Ã© o lugar do chamado (a posiÃ§Ã£o vem de `table.layout.relationOf(you)`). Atualizado a cada [RecruitSync].
     */
    data class Invited(
        val hostKey: String,
        val hostName: String,
        val table: RecruitTable,
        val you: Int,
        val version: Long = 0,
        /**
         * Â§16.15 limite para responder, no relÃ³gio local ([Recruitment.nowMillis]) de quem recebeu o convite: o aparelho desenha
         * a contagem com [remainingMillis]. Sem resposta atÃ© ele, o convite vale como recusa.
         */
        val deadlineMillis: Long = 0,
    ) : RecruitStatus {
        /** Quanto falta para responder agora ([now] = [Recruitment.nowMillis]). */
        fun remainingMillis(now: Long): Long = (deadlineMillis - now).coerceAtLeast(0)
    }

    /** Aceitou: vÃª a mesa do recrutador ([table], com os lugares) ao vivo e sÃ³ para leitura. */
    data class Joined(val hostKey: String, val hostName: String, val table: RecruitTable, val you: Int, val version: Long = 0) : RecruitStatus
}

/** Â§16.2 acontecimentos do lado do chamado/recrutado (avisos e o inÃ­cio). */
sealed interface RecruitEvent {
    /** "<recrutador> tirou vocÃª da mesa". */
    data class Removed(val hostName: String) : RecruitEvent

    /** O convite foi recusado sozinho (Â§14.6, Â§16.2): saldo menor que a aposta. A tela avisa "Saldo insuficiente para esta mesa". */
    data class Refused(val hostName: String, val reason: RefusalReason) : RecruitEvent

    /** "Mesa encerrada" (o recrutador voltou, saiu, desligou o Wi-Fi do jogo ou a conexÃ£o nÃ£o voltou a tempo). */
    data class Closed(val hostName: String) : RecruitEvent

    /** O recrutador tocou em ComeÃ§ar Partida: mostrar "Prepare-se!" por no mÃ­nimo [prepareMillis] e entrar na mesa [tableId]. */
    data class Start(val tableId: String, val inviteKey: String, val prepareMillis: Long = PREPARE_MILLIS) : RecruitEvent

    /**
     * §16.7 o anfitrião de uma partida em andamento chamou este jogador livre (a chave dele está em `invited` do anúncio da
     * mesa [tableId], que está em andamento): conectar à mesa com [inviteKey] para receber o convite. Sem "Prepare-se!".
     */
    data class Called(val tableId: String, val inviteKey: String) : RecruitEvent
}

/**
 * Â§16.2 recrutamento (chamar jogadores prÃ³ximos para os lugares da mesa). MÃ¡quina de estados e regras de sincronizaÃ§Ã£o:
 * `docs/recrutamento.md`.
 *
 * - **Estado na presenÃ§a:** [setFree] (tela *Iniciar novo jogo*, pode ser chamado) e [openTable] (tela *SeleÃ§Ã£o de jogadores*,
 *   recrutando). Quem estÃ¡ livre abre a conexÃ£o de **espera** com um recrutador; recrutadores nÃ£o se conectam entre si.
 * - **Recrutador:** [call], [placeRobot], [removeSeat], [move], [fillWithRobots] mexem em [layout]; o convite sai pela
 *   conexÃ£o na hora; o estado completo e numerado ([RecruitSync]) vai a chamados e recrutados 0,3 s depois da Ãºltima
 *   mudanÃ§a; [start] devolve o [TablePlan] para a mesa do jogo.
 * - **Chamado/recrutado:** [status], [events], [accept], [refuse], [leave].
 * - Enquanto [run] roda, Ã© o Ãºnico leitor dos eventos do transporte (as fotos vÃ£o a [photos]).
 */
class Recruitment(
    private val transport: LocalTransport,
    private val scope: CoroutineScope,
    val myKey: String,
    myName: String,
    private val photos: PresencePhotos? = null,
    /** Â§14.6 o saldo cobre a aposta? (pode esperar a leitura da carteira). */
    private val canAfford: suspend (stake: Int) -> Boolean = { true },
    private val codec: ProtocolCodec = ProtocolCodec(),
    /** DiagnÃ³stico (sÃ³ no build debug): eventos e versÃµes, sem nomes, fotos nem bytes. */
    private val log: (String) -> Unit = {},
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val mutex = Mutex()
    private var myName: String = myName

    /** Todas as conexÃµes de recrutamento (deste aparelho como recrutador ou como chamado). */
    private val links = ConcurrentHashMap<EndpointId, ReliableLink>()
    private val peerKey = mutableMapOf<EndpointId, String>()
    private val photoSent = mutableSetOf<EndpointId>()

    private fun k(key: String) = key.take(2)

    /** RelÃ³gio monotÃ´nico local (ms) em que os prazos ([RecruitStatus.Invited.deadlineMillis]) sÃ£o medidos. */
    fun nowMillis(): Long = clock()

    private val lastHeard = mutableMapOf<EndpointId, Long>()
    private var heartbeatJob: Job? = null
    private var inviteTimer: Job? = null

    /** Â§16.15 liga a mensagem de teste das conexÃµes abertas (sÃ³ roda enquanto hÃ¡ conexÃ£o). */
    private fun ensureHeartbeatLocked() {
        if (heartbeatJob != null) return
        heartbeatJob = scope.launch {
            while (true) {
                delay(HEARTBEAT_MILLIS)
                if (mutex.withLock { heartbeatTickLocked() }) break
            }
        }
    }

    /** Devolve se acabou (sem conexÃµes). ConexÃ£o muda por mais de [DEAD_AFTER_MILLIS] Ã© dada como caÃ­da. */
    private suspend fun heartbeatTickLocked(): Boolean {
        if (links.isEmpty()) {
            heartbeatJob = null
            return true
        }
        val now = clock()
        links.entries.toList().forEach { (ep, link) ->
            if (!startPending && now - (lastHeard[ep] ?: now) > DEAD_AFTER_MILLIS) {
                log("heartbeat dead ${k(peerKey[ep] ?: "??")} silent=${now - (lastHeard[ep] ?: now)} ms")
                val key = peerKey[ep]
                links.remove(ep)
                // §16.15 close() só fecha a fila de saída; o enlace desconecta sozinho quando esvaziar.
                link.close()
                key?.let { transport.forgetPresence(it) }
                lostLocked(ep, link)
            } else {
                link.controlLocked(RecruitPing)
            }
        }
        return false
    }

    // ---- presenÃ§a -----------------------------------------------------------------------------------------------
    private var freeFlag = false
    private var presences: List<PresenceAdvert> = emptyList()

    private val _recruiters = MutableStateFlow<List<PresenceAdvert>>(emptyList())

    /** Â§16.2 outros jogadores **recrutando** (para a lista da tela *Iniciar novo jogo*; sÃ³ informativa). */
    val recruiters: StateFlow<List<PresenceAdvert>> = _recruiters.asStateFlow()

    private val _free = MutableStateFlow<List<PresenceAdvert>>(emptyList())

    /**
     * Â§16.2 jogadores prÃ³ximos **livres** (para a *SeleÃ§Ã£o de jogadores*); `recruitedBy` diferente de nulo e de [myKey] =
     * "Recrutado" por outro (nÃ£o selecionÃ¡vel).
     */
    val free: StateFlow<List<PresenceAdvert>> = _free.asStateFlow()

    private val _connected = MutableStateFlow<Set<String>>(emptySet())

    /** §16.2 chaves dos jogadores com a conexão de espera aberta: o convite a eles é imediato (os demais: "Conectando..."). */
    val connected: StateFlow<Set<String>> = _connected.asStateFlow()

    /** §16.2 último estado que cada conexão contou ([RecruitState]) e o último que este aparelho contou a ela. */
    private val peerState = mutableMapOf<EndpointId, RecruitState>()
    private val toldState = mutableMapOf<EndpointId, RecruitState>()

    /** Nome de quem chegou pela conexão antes de contar o estado. */
    private val helloNames = mutableMapOf<EndpointId, String>()

    /** Avisaram que saíram ([RecruitBye]) e a conexão ainda não fechou: fora das listas. */
    private val leavingPeers = mutableSetOf<EndpointId>()

    /**
     * §16.2 os jogadores conhecidos: os achados pela busca, com o estado que a conexão contou valendo mais que o anúncio
     * (que só se atualiza quando a busca recomeça), e quem conectou antes de a busca o achar.
     */
    private fun knownLocked(): List<PresenceAdvert> {
        val byKey = presences.associateByTo(linkedMapOf()) { it.key }
        peerKey.forEach { (endpoint, key) ->
            val state = peerState[endpoint]
            when {
                endpoint in leavingPeers -> byKey.remove(key)
                state != null -> byKey[key] = PresenceAdvert(key, state.name, recruitedBy = state.recruitedBy, hosting = state.hosting, free = state.free)
                key !in byKey -> helloNames[endpoint]?.let { byKey[key] = PresenceAdvert(key, it, free = true) }
            }
        }
        return byKey.values.filter { it.key != myKey && !it.leaving }
    }

    /** §16.2 publica os livres, os recrutadores e quem já está conectado. */
    private fun publishLocked() {
        val known = knownLocked()
        _free.value = known.filter { it.free && !it.hosting }
        _recruiters.value = known.filter { it.hosting }
        _connected.value = peerKey.values.toSet()
    }

    // ---- recrutador ---------------------------------------------------------------------------------------------
    private class Remote(val key: String, var name: String, val calledAt: Long) {
        var link: ReliableLink? = null
        var absentJob: Job? = null
        var graceJob: Job? = null
    }

    private val remotes = linkedMapOf<String, Remote>()
    private var rules: TableRules? = null
    private var hostDisplayName: String = ""
    private var layoutState: TableLayout? = null
    /** Começa no relógio: uma instância nova (mesma chave de presença) nunca repete versões já respondidas pelos outros. */
    private var version = clock()
    private var debounceJob: Job? = null

    private val _layout = MutableStateFlow<TableLayout?>(null)

    /** Â§16.2 os lugares da mesa (`null` = a *SeleÃ§Ã£o de jogadores* nÃ£o estÃ¡ aberta). */
    val layout: StateFlow<TableLayout?> = _layout.asStateFlow()

    private val _notices = MutableSharedFlow<RecruitNotice>(extraBufferCapacity = 64)

    /** Â§16.2 recusas, saÃ­das e quedas dos chamados/recrutados (com o motivo). */
    val notices: SharedFlow<RecruitNotice> = _notices.asSharedFlow()

    // ---- chamado/recrutado --------------------------------------------------------------------------------------
    private val _status = MutableStateFlow<RecruitStatus>(RecruitStatus.Free)

    /** Â§16.2 situaÃ§Ã£o deste aparelho como chamado/recrutado. */
    val status: StateFlow<RecruitStatus> = _status.asStateFlow()

    private val _events = MutableSharedFlow<RecruitEvent>(extraBufferCapacity = 64)

    /** Â§16.2 avisos ao chamado/recrutado e o inÃ­cio. */
    val events: SharedFlow<RecruitEvent> = _events.asSharedFlow()

    /** ConexÃ£o que trouxe o convite: vale para aceite, lugares, saÃ­da e inÃ­cio. */
    private var hostLink: ReliableLink? = null
    private var hostKey: String? = null

    @Volatile
    private var closed = false

    /** §16.15 o recrutador montou o plano e ainda não enviou o início: nada pode sair dizendo "o recrutador saiu" (Bye, Leave, fechar conexões). */
    @Volatile
    private var startPending = false

    /** Últimos anúncios de mesa vistos: o recrutado em reingresso procura neles a sua chave de convite. */
    private var lastTables: List<TableAdvert> = emptyList()

    /** §16.15 o início foi enviado ou recebido: o anúncio é da mesa do jogo e a presença não o toca mais. */
    @Volatile
    private var yielded = false

    /** §16.7 já avisei o hub da chamada para a partida em andamento (uma vez por instância). */
    private var callEmitted = false

    /** Recrutado sem conexÃ£o e recusado no reingresso: o inÃ­cio se perdeu; espera a mesa aparecer. */
    private var awaitingStart = false
    private var appliedVersion = 0L
    private var contacting: Job? = null
    private var rejoinJob: Job? = null

    private fun recruiting() = layoutState != null
    private fun isFree() = freeFlag && !recruiting()

    /** O endpoint Ã© uma conexÃ£o de recrutamento (a troca de fotos nÃ£o deve tocÃ¡-lo). */
    fun ownsEndpoint(endpoint: EndpointId): Boolean = links.containsKey(endpoint)

    /** Anuncia a presenÃ§a e atende o recrutamento atÃ© ser cancelado. */
    suspend fun run() = coroutineScope {
        mutex.withLock { advertiseLocked() }
        launch {
            for (ignored in advertSignal) {
                val advert = mutex.withLock { wantedAdvert.takeIf { !yielded && !closed } } ?: continue
                runCatching { transport.advertisePresence(advert) }
            }
        }
        launch { keepSearching("presence") { transport.discoverPresence().collect { list -> mutex.withLock { presencesLocked(list) } } } }
        launch { keepSearching("tables") { transport.discover().collect { list -> mutex.withLock { tablesLocked(list) } } } }
        transport.events.collect { event ->
            // §16.15 um erro numa mensagem não pode calar o recrutamento inteiro.
            try {
                handle(event)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("rec event failed ${e.javaClass.simpleName}")
            }
        }
    }

    /** §16.15 a busca que não liga (serviço do Google ocupado) é tentada de novo: a falha nunca encerra o recrutamento. */
    private suspend fun keepSearching(what: String, search: suspend () -> Unit) {
        var failures = 0
        while (true) {
            try {
                search()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val wait = SEARCH_RETRY_MILLIS[minOf(failures++, SEARCH_RETRY_MILLIS.lastIndex)]
                log("rec search $what failed ${e.message?.take(40)}: retry in $wait ms")
                delay(wait)
            }
        }
    }

    /** VersÃ£o do Ãºltimo convite que o usuÃ¡rio jÃ¡ respondeu (por recrutador): o reenvio dele nÃ£o reabre o modal. */
    private val answeredVersion = mutableMapOf<String, Long>()
    private var inviteLossJob: Job? = null

    private fun transition(to: RecruitStatus, reason: String = "") {
        val from = _status.value
        if (from::class == to::class && from !is RecruitStatus.Invited && from !is RecruitStatus.Joined) return
        _status.value = to
        if (to == RecruitStatus.Free) {
            awaitingStart = false
            // A conexão com o recrutador continua, agora como espera comum.
            hostLink = null
            hostKey = null
        }
        if (from::class != to::class) log("rec state ${from::class.simpleName}->${to::class.simpleName}${if (reason.isEmpty()) "" else " reason=$reason"}")
        if (to !is RecruitStatus.Invited) {
            inviteTimer?.cancel()
            inviteTimer = null
        }
    }

    private fun pinned(): Set<String> = remotes.keys + listOfNotNull(hostKey)

    /** §16.15 o anúncio a publicar: quem publica é [run], fora da trava, para um anúncio lento não segurar convites nem toques. */
    private var wantedAdvert: PresenceAdvert? = null
    private val advertSignal = Channel<Unit>(Channel.CONFLATED)

    private suspend fun advertiseLocked() {
        transport.setActiveMode(!closed && (freeFlag || recruiting()))
        if (closed) return
        // §16.2, §16.15 a mesa do jogo já tem o anúncio (ou está para ter): a presença nunca anuncia por cima dela.
        if (yielded) {
            log("rec presence advert skipped (table has priority)")
            return
        }
        val recruitedBy = if (_status.value == RecruitStatus.Free) null else hostKey
        runCatching { transport.pinPresence(pinned()) }
        // §16.2 o anúncio nunca diz quem foi chamado: trocá-lo derrubaria a conexão que está abrindo com o próprio chamado.
        wantedAdvert = PresenceAdvert(myKey, myName, recruitedBy = recruitedBy, hosting = recruiting(), free = isFree())
        advertSignal.trySend(Unit)
        links.values.toList().forEach { tellStateLocked(it) }
    }

    /** §16.2 conta o estado deste aparelho ao outro lado de [link], se mudou desde a última vez. */
    private suspend fun tellStateLocked(link: ReliableLink) {
        if (link.endpoint !in peerKey) return
        val state = RecruitState(myName, isFree(), recruiting(), if (_status.value == RecruitStatus.Free) null else hostKey)
        if (toldState.put(link.endpoint, state) != state) link.sendLocked(state)
    }

    /** Â§16.2, Â§16.15 "atualizar": rajada de busca de 5 s a cada 1 s (os toques repetidos durante a rajada sÃ£o ignorados). */
    fun refreshNow() {
        log("rec refreshNow")
        transport.burst()
    }

    /** O nome do perfil mudou: o anÃºncio acompanha (o estado do recrutamento nÃ£o muda). */
    suspend fun rename(name: String) {
        mutex.withLock {
            if (myName == name) return
            myName = name
            advertiseLocked()
        }
    }

    /** Â§16.2 a tela *Iniciar novo jogo* estÃ¡ aberta (`true`) ou fechou: sÃ³ quem estÃ¡ livre pode ser chamado. */
    suspend fun setFree(on: Boolean) {
        mutex.withLock {
            if (freeFlag == on) return
            freeFlag = on
            log("rec free=$on")
            idleJob?.cancel()
            if (on) {
                advertiseLocked()
                evaluateContactLocked()
            } else {
                goIdleLaterLocked()
            }
        }
    }

    private var idleJob: Job? = null

    /**
     * §16.2, §16.15 o jogador saiu das telas 1 e 2: deixa de estar livre e larga as conexões de espera, mas só depois de
     * [IDLE_GRACE_MILLIS], porque ao passar da tela 1 para a 2 (e de volta) elas têm de continuar abertas.
     */
    private fun goIdleLaterLocked() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(IDLE_GRACE_MILLIS)
            mutex.withLock {
                if (closed || yielded || freeFlag || recruiting()) return@withLock
                log("rec idle: standby links dropped")
                advertiseLocked()
                links.values.filter { it !== hostLink }.forEach { dropLinkLocked(it) }
            }
        }
    }

    /** Este aparelho está nas telas 1 ou 2 (ou acabou de sair delas): aceita conexões de espera. */
    private fun openToPeersLocked() = !closed && !yielded && (freeFlag || recruiting() || idleJob?.isActive == true)

    // ---- API do recrutador --------------------------------------------------------------------------------------

    /**
     * Â§16.2 abre a *SeleÃ§Ã£o de jogadores*: os lugares comeÃ§am VAGO ([TableLayout.initial]) e a presenÃ§a passa a dizer
     * "recrutando". [rules] traz modo, aposta, dificuldade, regras, alvo e o tÃ­tulo da regra.
     */
    suspend fun openTable(rules: TableRules, hostName: String) {
        mutex.withLock {
            if (_status.value != RecruitStatus.Free) return
            this.rules = rules
            hostDisplayName = hostName
            layoutState = TableLayout.initial(rules.mode)
            _layout.value = layoutState
            log("rec table open mode=${rules.mode}")
            // §16.2 as conexões já abertas com os livres continuam: o convite a eles sai na hora.
            idleJob?.cancel()
            advertiseLocked()
            publishLocked()
            evaluateContactLocked()
        }
    }

    /** A mesa como o jogador [key] a vÃª: sÃ³ a prÃ³pria chave de presenÃ§a nos lugares (Â§16.4). */
    private fun tableFor(key: String): RecruitTable? = layoutState?.let { RecruitTable(hostDisplayName, rules!!, it.redactedFor(key)) }

    private suspend fun changedLocked(immediate: Boolean = false) {
        val l = layoutState ?: return
        _layout.value = l
        version++
        advertiseLocked()
        if (immediate) {
            debounceJob?.cancel()
            syncAllLocked()
        } else {
            debounceJob?.cancel()
            debounceJob = scope.launch {
                delay(SYNC_DEBOUNCE_MILLIS)
                mutex.withLock { syncAllLocked() }
            }
        }
    }

    private suspend fun syncAllLocked() {
        remotes.values.forEach { r ->
            val link = r.link ?: return@forEach
            val table = tableFor(r.key) ?: return@forEach
            val seat = layoutState?.seatOf(r.key) ?: return@forEach
            link.sendLocked(RecruitSync(version, table, seat))
            log("rec seats v=$version send to=${k(r.key)}")
        }
    }

    /**
     * Â§16.2 chama o jogador [presence] para o lugar [seat] (VAGO): o convite chega na hora, pela conexÃ£o de espera se ela
     * existe (senÃ£o pela reserva do anÃºncio). `false` se o lugar nÃ£o estÃ¡ VAGO, o jogador jÃ¡ estÃ¡ em outro lugar ou foi
     * recrutado por outro recrutador.
     */
    suspend fun call(seat: Int, presence: PresenceAdvert): Boolean = mutex.withLock {
        val l = layoutState ?: return@withLock false
        if (presence.key == myKey || remotes.size >= 3) return@withLock false
        if (presence.recruitedBy != null && presence.recruitedBy != myKey) return@withLock false
        val next = l.call(seat, presence.key, presence.name) ?: return@withLock false
        layoutState = next
        val r = Remote(presence.key, presence.name, clock())
        remotes[presence.key] = r
        // Â§16.2, Â§16.15 o chamado tem 25 s (+ folga): sem resposta, o lugar volta a VAGO e o jogador pode ser chamado de novo.
        scope.launch {
            delay(INVITE_TIMEOUT_MILLIS + INVITE_HOST_GRACE_MILLIS)
            mutex.withLock {
                if (remotes[presence.key] === r && layoutState?.slots?.any { it is Slot.Called && it.key == presence.key } == true) {
                    r.link?.sendLocked(RecruitEnd(RecruitEndReason.CANCELLED))
                    vacateLocked(presence.key, RecruitNotice(presence.key, r.name, refused = true, reason = RefusalReason.NO_RESPONSE), "no response")
                }
            }
        }
        val link = links.entries.firstOrNull { peerKey[it.key] == presence.key }?.value
        if (link != null) {
            r.link = link
            version++
            _layout.value = next
            link.sendLocked(RecruitInvite(version, tableFor(presence.key)!!, seat))
            log("rec call ${k(presence.key)} invite sent via link in ${clock() - r.calledAt} ms")
            debounceJob?.cancel()
            syncOthersLocked(except = presence.key)
            advertiseLocked()
        } else {
            log("rec call ${k(presence.key)} not connected yet: invite waits for the link")
            changedLocked(immediate = true)
        }
        true
    }

    private suspend fun syncOthersLocked(except: String) {
        remotes.values.filter { it.key != except }.forEach { r ->
            val table = tableFor(r.key) ?: return@forEach
            val seat = layoutState?.seatOf(r.key) ?: return@forEach
            r.link?.sendLocked(RecruitSync(version, table, seat))
        }
    }

    /** Â§14.5, Â§16.2 pÃµe o robÃ´ [persona] no lugar [seat] (VAGO). */
    suspend fun placeRobot(seat: Int, persona: String): Boolean = mutate { it.placeRobot(seat, persona) }

    /** Â§16.2 "Completar com robÃ´s": sorteia (semente do recrutador) robÃ´s ainda nÃ£o usados nos lugares VAGO. */
    suspend fun fillWithRobots(pool: List<String>, seed: Long) {
        mutate { it.fillWithRobots(pool, Random(seed)) }
    }

    /**
     * Â§16.2 remove quem estÃ¡ no lugar [seat] (nunca o do recrutador): robÃ´ volta Ã  lista; Chamado tem o convite cancelado
     * (sem aviso); Recrutado recebe "tirou vocÃª da mesa".
     */
    suspend fun removeSeat(seat: Int): Boolean = mutex.withLock {
        val l = layoutState ?: return@withLock false
        val key = l.slots.getOrNull(seat)?.remoteKey()
        val next = l.remove(seat) ?: return@withLock false
        layoutState = next
        key?.let { endRemoteLocked(it, if (l.slots[seat] is Slot.Recruited) RecruitEndReason.REMOVED else RecruitEndReason.CANCELLED) }
        log("rec remove seat=$seat")
        changedLocked(immediate = true)
        true
    }

    /** Â§16.2 sÃ³ o recrutador move gente: [from] -> [to] (ocupado troca, VAGO move; o lugar do recrutador nÃ£o se move). */
    suspend fun move(from: Int, to: Int): Boolean = mutate(immediate = false) { it.move(from, to) }

    private suspend fun mutate(immediate: Boolean = false, change: (TableLayout) -> TableLayout?): Boolean = mutex.withLock {
        val l = layoutState ?: return@withLock false
        val next = change(l) ?: return@withLock false
        if (next == l) return@withLock false
        layoutState = next
        changedLocked(immediate)
        true
    }

    private suspend fun endRemoteLocked(key: String, reason: RecruitEndReason) {
        val r = remotes.remove(key) ?: return
        r.absentJob?.cancel()
        r.graceJob?.cancel()
        r.link?.sendLocked(RecruitEnd(reason))
    }

    /**
     * Â§16.2 ComeÃ§ar Partida: exige [TableLayout.canStart]. Os recrutados recebem [RecruitStart] (mostrar "Prepare-se!" por
     * no mÃ­nimo [PREPARE_MILLIS] e entrar na mesa [tableId] com a prÃ³pria chave); a presenÃ§a volta a "livre". Devolve o
     * plano de lugares para a mesa do jogo, ou `null` se ainda nÃ£o dÃ¡.
     */
    suspend fun start(tableId: String, personaPool: List<String>, seed: Long): TablePlan? {
        val plan = plan(personaPool, seed) ?: return null
        sendStart(tableId, plan)
        return plan
    }

    /** §16.2 o plano de lugares da mesa do jogo, ou `null` se ainda não dá para começar. Não envia nada. */
    suspend fun plan(personaPool: List<String>, seed: Long): TablePlan? = mutex.withLock {
        val l = layoutState ?: return@withLock null
        if (rules == null || !l.canStart) return@withLock null
        // Daqui em diante o único passo válido é [sendStart]: encerrar a mesa de lugares agora avisaria os recrutados de "Mesa encerrada".
        yielded = true
        startPending = true
        log("rec start planned")
        TablePlan(l, personaPool, seed)
    }

    /**
     * §16.2, §16.15 envia o início aos recrutados. Quem chama já deixou a mesa do jogo **no ar** (o anúncio da mesa vem
     * antes) e largou a leitura dos eventos. A partir daqui a presença não anuncia mais por cima da mesa
     * ([advertiseLocked]).
     */
    suspend fun sendStart(tableId: String, plan: TablePlan) {
        val all = mutex.withLock {
            yielded = true
            debounceJob?.cancel()
            remotes.values.forEach { it.link?.sendLocked(RecruitStart(tableId, PREPARE_MILLIS)) }
            // Quem estava só em espera (não é recrutado) fica sabendo que este recrutador saiu; os recrutados só recebem o início.
            val recruitedLinks = remotes.values.mapNotNull { it.link }.toSet()
            links.values.filter { it !in recruitedLinks }.forEach { it.sendLocked(RecruitBye(myKey)) }
            log("rec start sent prepare=$PREPARE_MILLIS remotes=${remotes.size}")
            remotes.values.forEach { it.absentJob?.cancel(); it.graceJob?.cancel() }
            remotes.clear()
            layoutState = null
            _layout.value = null
            advertiseLocked()
            links.values.toList()
        }
        // §16.15 (achado 15/11/2026, dispositivos reais): `startPending` só protegia até aqui, mas a conexão de
        // recrutamento ainda precisa ser encerrada (abaixo) antes de virar "morta" para o batimento cardíaco —
        // num rádio lento de verdade, o recrutado pode já estar algum tempo em silêncio (ocupado entrando na mesa
        // do jogo de verdade) exatamente neste intervalo. Sem isso, o batimento corria risco de declarar "morta"
        // uma conexão que [closeAfterConfirm] já ia fechar de propósito mais abaixo, tratando como queda (e
        // acionando o assento VAGO, §16.8/§16.9) uma transição normal — foi exatamente o caso observado: o
        // recrutado reconectava com sucesso meio segundo depois de o anfitrião já ter esquecido a presença.
        closeAfterConfirm(all, START_CONFIRM_MILLIS)
        mutex.withLock { startPending = false }
    }

    /** Â§16.2 o recrutador voltou Ã  tela 1, saiu ou desligou o Wi-Fi: chamados tÃªm o convite cancelado; recrutados, "Mesa encerrada". */
    suspend fun closeHosting() {
        mutex.withLock {
            if (yielded) return
            if (layoutState == null && remotes.isEmpty()) return
            debounceJob?.cancel()
            remotes.values.forEach { r ->
                val recruited = layoutState?.slots?.any { it is Slot.Recruited && it.key == r.key } == true
                r.link?.sendLocked(RecruitEnd(if (recruited) RecruitEndReason.CLOSED else RecruitEndReason.CANCELLED))
                r.absentJob?.cancel()
                r.graceJob?.cancel()
            }
            remotes.clear()
            layoutState = null
            _layout.value = null
            log("rec table closed")
            // §16.2 as conexões continuam abertas (o jogador voltou à tela 1): o estado novo tira este recrutador das listas.
            advertiseLocked()
            publishLocked()
            if (!closed && !freeFlag) goIdleLaterLocked()
            evaluateContactLocked()
        }
    }

    /** Larga tudo (Wi-Fi do jogo desligado ou o aparelho entrou numa mesa/jogo): encerra o recrutamento nos dois papÃ©is. */
    suspend fun shutdown() {
        // §16.15 entre o plano e o início, largar as conexões diria aos recrutados que o recrutador saiu: só marca como fechado;
        // o início (sendStart) entrega a mensagem e fecha as conexões.
        if (mutex.withLock { closed = true; startPending }) {
            log("rec shutdown deferred: start pending")
            return
        }
        mutex.withLock {
            closed = true
            // Â§16.2 aviso explÃ­cito de saÃ­da: quem recebe me tira das listas na hora (as confirmaÃ§Ãµes esperam atÃ© 0,5 s).
            links.values.forEach { it.sendLocked(RecruitBye(myKey)) }
            advertiseLocked()
        }
        closeHosting()
        val rest = mutex.withLock {
            contacting?.cancel()
            rejoinJob?.cancel()
            idleJob?.cancel()
            cooling.values.forEach { it.cancel() }
            cooling.clear()
            val l = hostLink
            if (l != null && _status.value is RecruitStatus.Joined) l.sendLocked(RecruitLeave(null))
            val all = links.values.toList()
            hostLink = null
            hostKey = null
            _status.value = RecruitStatus.Free
            all
        }
        // §16.15 depois do início (enviado ou recebido) nada espera confirmação: a entrada na mesa não pode ficar atrás da desconexão.
        if (rest.isNotEmpty()) closeAfterConfirm(rest, if (yielded) 0 else CLOSE_CONFIRM_MILLIS)
    }

    // ---- API do chamado/recrutado -------------------------------------------------------------------------------

    /** Â§16.2 aceita o convite: passa a ver a mesa do recrutador. Devolve se havia convite e conexÃ£o. */
    suspend fun accept(): Boolean = mutex.withLock {
        val invited = _status.value as? RecruitStatus.Invited ?: return@withLock false
        val link = hostLink ?: return@withLock false
        link.sendLocked(RecruitReply(myKey, true))
        answeredVersion[invited.hostKey] = maxOf(answeredVersion[invited.hostKey] ?: 0, invited.version)
        inviteLossJob?.cancel()
        log("rec accept sent")
        transition(RecruitStatus.Joined(invited.hostKey, invited.hostName, invited.table, invited.you, invited.version))
        advertiseLocked()
        true
    }

    /** Â§16.2 recusa o convite (volta a ficar disponÃ­vel para todos). */
    suspend fun refuse() {
        mutex.withLock { refuseLocked(RefusalReason.INVITE_REFUSED) }
    }

    private suspend fun refuseLocked(reason: RefusalReason) {
        val invited = _status.value as? RecruitStatus.Invited ?: return
        if (reason != RefusalReason.INVITE_REFUSED) _events.tryEmit(RecruitEvent.Refused(invited.hostName, reason))
        hostLink?.sendLocked(RecruitReply(myKey, false, reason))
        answeredVersion[invited.hostKey] = maxOf(answeredVersion[invited.hostKey] ?: 0, invited.version)
        inviteLossJob?.cancel()
        transition(RecruitStatus.Free, "refused:$reason")
        advertiseLocked()
    }

    /** Â§16.2 "Sair da mesa": o lugar volta a VAGO e este aparelho fica livre. */
    suspend fun leave() {
        mutex.withLock {
            if (_status.value !is RecruitStatus.Joined) return
            hostLink?.sendLocked(RecruitLeave(null))
            transition(RecruitStatus.Free)
            advertiseLocked()
        }
    }

    // ---- descoberta ---------------------------------------------------------------------------------------------

    /** §16.2 interessa a conexão de espera com [other]? Entre recrutadores, nunca. */
    private fun wants(other: PresenceAdvert): Boolean {
        val takenByOther = other.recruitedBy != null && other.recruitedBy != myKey
        return when {
            closed || other.leaving || other.key == myKey -> false
            recruiting() -> other.free && !other.hosting && !takenByOther
            myKey in other.inviting -> true
            !freeFlag -> false
            other.hosting -> true
            else -> other.free && !takenByOther && freeLinksLocked() < MAX_FREE_LINKS
        }
    }

    private fun freeLinksLocked() = peerKey.keys.count { peerState[it]?.hosting != true }

    /** §16.2 quem abre a conexão: o livre com o recrutador; entre dois livres, a menor chave. O outro só depois de [FALLBACK_MILLIS]. */
    private fun opensFirst(other: PresenceAdvert): Boolean = !recruiting() && (other.hosting || myKey in other.inviting || myKey < other.key)

    private suspend fun presencesLocked(list: List<PresenceAdvert>) {
        presences = list.associateBy { it.key }.values.toList()
        publishLocked()
        val keys = presences.map { it.key }.toSet()
        // Recrutador: chamado sem conexÃ£o que sumiu da busca por 10 s volta a VAGO ("fora do alcance").
        remotes.values.forEach { r ->
            val called = layoutState?.slots?.any { it is Slot.Called && it.key == r.key } == true
            if (!called || r.key in keys || r.link != null) {
                r.absentJob?.cancel()
                r.absentJob = null
            } else if (r.absentJob == null) {
                r.absentJob = scope.launch {
                    delay(PENDING_ABSENT_MILLIS)
                    mutex.withLock {
                        if (remotes[r.key] === r && r.link == null && presences.none { it.key == r.key }) {
                            vacateLocked(r.key, RecruitNotice(r.key, r.name, refused = false, reason = RefusalReason.OUT_OF_RANGE), "out of range")
                        }
                    }
                }
            }
        }
        evaluateContactLocked()
    }

    /** O jogador [key] deixa o lugar (recusa, saÃ­da, queda): o lugar volta a VAGO e o recrutador Ã© avisado. */
    private suspend fun vacateLocked(key: String, notice: RecruitNotice?, why: String) {
        val l = layoutState ?: return
        val next = l.vacate(key) ?: return
        val r = remotes.remove(key)
        r?.absentJob?.cancel()
        r?.graceJob?.cancel()
        layoutState = next
        log("rec vacate ${k(key)}: $why")
        notice?.let { _notices.tryEmit(it) }
        changedLocked(immediate = true)
    }

    /** Jogadores que esperam para uma nova tentativa (falha) ou a vez do lado que não abre primeiro. */
    private val cooling = mutableMapOf<String, Job>()
    private val attempts = mutableMapOf<String, Int>()

    /** Lado que não abre primeiro: à espera do outro (`false`) ou já pode tentar (`true`). */
    private val fallback = mutableMapOf<String, Boolean>()

    private fun coolLocked(key: String, millis: Long) {
        cooling.remove(key)?.cancel()
        cooling[key] = scope.launch {
            delay(millis)
            mutex.withLock {
                cooling.remove(key)
                if (key in fallback) fallback[key] = true
                evaluateContactLocked()
            }
        }
    }

    /** §16.2 abre a próxima conexão de espera (uma tentativa por vez): reingresso, chamado, recrutador e, por fim, livre. */
    private suspend fun evaluateContactLocked() {
        // §16.15 depois do início (plano, envio ou recebimento) o aparelho vai para a mesa do jogo: não procura mais ninguém.
        if (closed || yielded) return
        val known = knownLocked()
        val keys = known.map { it.key }.toSet()
        (cooling.keys + attempts.keys + fallback.keys).filter { it !in keys }.forEach { forgetContactLocked(it) }
        val linked = peerKey.values.toSet()
        if (_status.value is RecruitStatus.Joined) {
            if (contacting != null || hostLink != null || awaitingStart) return
            known.firstOrNull { it.key == hostKey && it.key !in cooling }?.let { startContactLocked(it.key, rejoin = true) }
            return
        }
        val ready = known.filter { it.key !in linked && wants(it) }.filter { other ->
            if (opensFirst(other)) {
                // Virou recrutador (ou eu fiquei livre) enquanto eu esperava por ele: a vez agora é minha.
                if (fallback.remove(other.key) == false) cooling.remove(other.key)?.cancel()
            } else if (other.key !in fallback) {
                fallback[other.key] = false
                coolLocked(other.key, FALLBACK_MILLIS)
            }
            other.key !in cooling
        }
        if (contacting != null) return
        // Com um convite na tela, o rádio só trabalha para a conexão de quem convidou.
        if (_status.value is RecruitStatus.Invited) {
            ready.firstOrNull { it.key == hostKey }?.let { startContactLocked(it.key, rejoin = false) }
            return
        }
        ready.minWithOrNull(
            compareBy({ if (it.key == hostKey || it.key in remotes || myKey in it.inviting) 0 else if (it.hosting) 1 else 2 }, { it.key }),
        )?.let { startContactLocked(it.key, rejoin = false) }
    }

    private fun forgetContactLocked(key: String) {
        cooling.remove(key)?.cancel()
        attempts.remove(key)
        fallback.remove(key)
    }

    private fun startContactLocked(key: String, rejoin: Boolean) {
        contacting = scope.launch {
            val started = clock()
            val presence = mutex.withLock { presences.firstOrNull { it.key == key } }
            val endpoint = presence?.let {
                runCatching { transport.connectPresence(it) }.getOrElse { e -> log("rec connect failed ${e.message?.take(40)} after ${clock() - started} ms"); null }
            }
            mutex.withLock {
                contacting = null
                if (endpoint != null) {
                    openedLocked(endpoint, key, rejoin, clock() - started)
                } else {
                    val n = attempts[key] ?: 0
                    attempts[key] = n + 1
                    coolLocked(key, CONTACT_BACKOFF_MILLIS[minOf(n, CONTACT_BACKOFF_MILLIS.lastIndex)])
                }
                evaluateContactLocked()
            }
        }
    }

    /** §16.2 este aparelho abriu a conexão com [key]: apresenta-se e, se for o recrutador que o chamou, entrega o convite. */
    private suspend fun openedLocked(endpoint: EndpointId, key: String, rejoin: Boolean, tookMillis: Long) {
        // Os dois lados tentaram ao mesmo tempo e o outro já se apresentou por aqui.
        if (!rejoin && peerKey[endpoint] == key) return
        val link = links[endpoint] ?: ReliableLink(endpoint, transport, codec, scope, mutex).also { links[endpoint] = it }
        if (!rejoin && !openToPeersLocked()) {
            dropLinkLocked(link)
            return
        }
        bindLocked(link, key)
        if (rejoin) {
            hostLink = link
            hostKey = key
            rejoinJob?.cancel()
        }
        link.sendLocked(RecruitHello(myKey, myName, rejoin))
        tellStateLocked(link)
        sendPhotoOnceLocked(link)
        log("rec connected to ${k(key)} rejoin=$rejoin in $tookMillis ms")
        publishLocked()
        attachRemoteLocked(link, key)
    }

    /** [link] passa a ser **a** conexão com [key]: uma anterior com o mesmo jogador é substituída. */
    private fun bindLocked(link: ReliableLink, key: String) {
        links.entries.filter { peerKey[it.key] == key && it.value !== link }.forEach { (_, old) ->
            if (hostLink === old) hostLink = link
            unlinkLocked(old)
        }
        peerKey[link.endpoint] = key
        lastHeard[link.endpoint] = clock()
        forgetContactLocked(key)
        ensureHeartbeatLocked()
    }

    /** Esquece a conexão e a fecha (§16.15 [ReliableLink.close] desconecta sozinho quando a fila de saída esvaziar). */
    private fun unlinkLocked(l: ReliableLink) {
        if (links[l.endpoint] === l) {
            links.remove(l.endpoint)
            clearPeerLocked(l.endpoint)
        }
        l.close()
    }

    private fun clearPeerLocked(endpoint: EndpointId) {
        peerKey.remove(endpoint)
        peerState.remove(endpoint)
        toldState.remove(endpoint)
        helloNames.remove(endpoint)
        leavingPeers.remove(endpoint)
        lastHeard.remove(endpoint)
        photoSent -= endpoint
    }

    private fun dropLinkLocked(l: ReliableLink) {
        if (hostLink === l) hostLink = null
        unlinkLocked(l)
        publishLocked()
    }

    /** O inÃ­cio se perdeu: a mesa do recrutador apareceu com a minha chave em `invited`. */
    private suspend fun tablesLocked(list: List<TableAdvert>) {
        lastTables = list
        // §16.7 livre (tela 1) e chamado por uma partida em andamento: avisa o hub, que conecta à mesa (uma vez só).
        if (_status.value == RecruitStatus.Free && isFree()) {
            if (!callEmitted) {
                list.firstOrNull { it.inProgress && myKey in it.invited }?.let { table ->
                    callEmitted = true
                    log("rec called to a game in progress")
                    _events.tryEmit(RecruitEvent.Called(table.tableId, myKey))
                }
            }
            return
        }
        if (_status.value !is RecruitStatus.Joined) return
        val table = list.firstOrNull { myKey in it.invited } ?: return
        log("rec start via table advert")
        startedLocked(table.tableId, PREPARE_MILLIS)
    }

    private suspend fun startedLocked(tableId: String, prepareMillis: Long) {
        rejoinJob?.cancel()
        yielded = true
        log("rec start received")
        val link = hostLink
        transition(RecruitStatus.Free)
        _events.tryEmit(RecruitEvent.Start(tableId, myKey, prepareMillis))
        link?.let { dropLinkLocked(it) }
    }

    // ---- eventos ------------------------------------------------------------------------------------------------

    private suspend fun handle(event: TransportEvent) {
        val forPhotos = mutex.withLock {
            when (event) {
                is TransportEvent.Connected -> false
                is TransportEvent.Disconnected -> {
                    val link = links.remove(event.endpoint)
                    if (link != null) {
                        link.close()
                        lostLocked(event.endpoint, link)
                        false
                    } else {
                        true
                    }
                }
                is TransportEvent.Received -> receiveLocked(event)
            }
        }
        if (forPhotos) photos?.handle(event)
    }

    /** Devolve se o evento Ã© da troca de fotos. */
    private suspend fun receiveLocked(event: TransportEvent.Received): Boolean {
        val envelope = (codec.decode(event.bytes) as? Decoded.Ok)?.envelope ?: return false
        var link = links[event.endpoint]
        if (link == null) {
            if (envelope.p is PresencePhoto) return true
            if (envelope.p !is RecruitHello) return false
            link = ReliableLink(event.endpoint, transport, codec, scope, mutex).also { links[event.endpoint] = it }
            ensureHeartbeatLocked()
        }
        lastHeard[event.endpoint] = clock()
        link.receiveLocked(envelope).forEach { processLocked(link, it) }
        return false
    }

    private suspend fun sendPhotoOnceLocked(link: ReliableLink) {
        if (photoSent.add(link.endpoint)) link.sendLocked(photos?.mine() ?: PresencePhoto(myKey))
    }

    private suspend fun processLocked(link: ReliableLink, payload: Payload) {
        when (payload) {
            // ---- recrutador ----
            is RecruitHello -> helloLocked(link, payload)
            is RecruitReply -> {
                val l = layoutState ?: return
                val r = remotes[payload.key]
                if (r == null || l.slots.none { it is Slot.Called && it.key == payload.key }) {
                    if (payload.accepted) link.sendLocked(RecruitEnd(RecruitEndReason.CANCELLED))
                    return
                }
                r.link = link
                if (payload.accepted) {
                    layoutState = l.accept(payload.key)
                    log("rec accepted ${k(payload.key)}")
                    changedLocked(immediate = true)
                } else {
                    log("rec refused ${k(payload.key)}")
                    vacateLocked(payload.key, RecruitNotice(payload.key, r.name, refused = true, reason = payload.reason ?: RefusalReason.INVITE_REFUSED), "refused")
                }
            }
            is RecruitLeave -> {
                val r = remotes.values.firstOrNull { it.link === link } ?: return
                vacateLocked(r.key, RecruitNotice(r.key, r.name, refused = false, reason = payload.reason), "left")
            }
            // ---- chamado/recrutado ----
            is RecruitInvite -> {
                val host = peerKey[link.endpoint] ?: return
                val current = _status.value
                if (current is RecruitStatus.Invited && current.hostKey == host) {
                    // Convite reenviado depois de uma queda: atualiza no lugar, sem reabrir o modal e SEM renovar o prazo.
                    inviteLossJob?.cancel()
                    hostLink = link
                    appliedVersion = maxOf(appliedVersion, payload.version)
                    _status.value = current.copy(table = payload.table, you = payload.you, version = maxOf(current.version, payload.version))
                    log("rec invite resent: kept deadline, remaining=${current.remainingMillis(clock())} ms")
                    return
                }
                if (current is RecruitStatus.Joined && hostKey == host) return
                if (current != RecruitStatus.Free || recruiting()) {
                    // §16.2 já chamado ou recrutado por outro (ou recrutando): recusa sozinho, para o lugar não ficar preso 25 s.
                    log("rec invite auto-refused: busy")
                    link.sendLocked(RecruitReply(myKey, false, RefusalReason.BUSY))
                    return
                }
                if (payload.version <= (answeredVersion[host] ?: 0)) {
                    log("rec invite ignored: already answered v=${payload.version}")
                    return
                }
                hostLink = link
                hostKey = host
                if (!canAffordNow(payload.table.rules.stake)) {
                    log("rec invite auto-refused: balance")
                    transition(RecruitStatus.Invited(host, payload.table.hostName, payload.table, payload.you, payload.version))
                    refuseLocked(RefusalReason.INSUFFICIENT_BALANCE)
                    return
                }
                appliedVersion = payload.version
                val deadline = clock() + payload.timeoutMillis
                transition(RecruitStatus.Invited(host, payload.table.hostName, payload.table, payload.you, payload.version, deadline))
                // Â§16.15 sem resposta no prazo vale como recusa (nunca aceita sozinho).
                inviteTimer?.cancel()
                inviteTimer = scope.launch {
                    delay(payload.timeoutMillis)
                    mutex.withLock {
                        val s = _status.value
                        if (s is RecruitStatus.Invited && s.deadlineMillis == deadline) {
                            log("rec invite expired: no response")
                            refuseLocked(RefusalReason.NO_RESPONSE)
                        }
                    }
                }
                log("rec invite shown v=${payload.version} timeout=${payload.timeoutMillis}")
                advertiseLocked()
            }
            is RecruitSync -> {
                if (link !== hostLink) return
                if (payload.version <= appliedVersion) {
                    log("rec seats stale v=${payload.version} applied=$appliedVersion")
                    return
                }
                appliedVersion = payload.version
                when (val s = _status.value) {
                    is RecruitStatus.Invited -> _status.value = s.copy(table = payload.table, you = payload.you, version = payload.version)
                    is RecruitStatus.Joined -> _status.value = s.copy(table = payload.table, you = payload.you, version = payload.version)
                    RecruitStatus.Free -> return
                }
                log("rec seats v=${payload.version} apply")
            }
            is RecruitEnd -> {
                if (link !== hostLink) return
                val s = _status.value
                val name = (s as? RecruitStatus.Joined)?.hostName ?: (s as? RecruitStatus.Invited)?.hostName ?: ""
                if (s == RecruitStatus.Free) return
                if (s is RecruitStatus.Joined && payload.reason == RecruitEndReason.CANCELLED) {
                    // O recrutador jÃ¡ nÃ£o tem este aceite (ex.: comeÃ§ou a partida e o inÃ­cio se perdeu): espera a mesa aparecer.
                    log("rec cancelled while joined: awaiting table")
                    awaitingStart = true
                    dropLinkLocked(link)
                    rejoinJob?.cancel()
                    rejoinJob = scope.launch {
                        delay(REJOIN_MILLIS)
                        mutex.withLock {
                            if (hostLink == null && _status.value is RecruitStatus.Joined) {
                                transition(RecruitStatus.Free)
                                _events.tryEmit(RecruitEvent.Closed(s.hostName))
                                advertiseLocked()
                            }
                        }
                    }
                    return
                }
                inviteLossJob?.cancel()
                transition(RecruitStatus.Free, "end:${payload.reason}")
                advertiseLocked()
                when (payload.reason) {
                    RecruitEndReason.REMOVED -> _events.tryEmit(RecruitEvent.Removed(name))
                    RecruitEndReason.CLOSED -> _events.tryEmit(RecruitEvent.Closed(name))
                    RecruitEndReason.CANCELLED -> Unit
                }
            }
            is RecruitStart -> {
                if (_status.value !is RecruitStatus.Joined || link !== hostLink) return
                startedLocked(payload.tableId, payload.prepareMillis)
            }
            // ---- os dois ----
            RecruitPing -> link.controlLocked(RecruitPong)
            is RecruitState -> {
                if (link.endpoint !in peerKey) return
                peerState[link.endpoint] = payload
                publishLocked()
                evaluateContactLocked()
            }
            RecruitPong -> Unit
            is RecruitBye -> {
                // §16.15 o recrutador que me recrutou não sai da mesa por aviso de saída: o fim vem como RecruitEnd; o início, como RecruitStart.
                if (_status.value is RecruitStatus.Joined && payload.key == hostKey) {
                    log("rec bye from host ignored while joined")
                    return
                }
                log("rec bye ${k(payload.key)}")
                transport.forgetPresence(payload.key)
                leavingPeers += link.endpoint
                publishLocked()
                // Quem estava na minha mesa e saiu de propÃ³sito: o lugar volta a VAGO na hora.
                if (layoutState?.seatOf(payload.key) != null) {
                    val r = remotes[payload.key]
                    vacateLocked(payload.key, RecruitNotice(payload.key, r?.name.orEmpty(), refused = false, reason = null), "bye")
                }
                // §16.15 fecha já, sem esperar o outro: o serviço do Google segurava a conexão por 10 s e recusava quem voltasse.
                if (link !== hostLink) {
                    link.controlLocked(AckOnly)
                    dropLinkLocked(link)
                }
            }
            is PresencePhoto -> {
                photos?.store(payload)
                sendPhotoOnceLocked(link)
            }
            else -> Unit
        }
    }

    /** Â§14.6 o saldo cobre a aposta? (a leitura da carteira Ã© rÃ¡pida; sem ela, o convite Ã© aceito para a tela decidir). */
    private suspend fun canAffordNow(stake: Int): Boolean = runCatching { canAfford(stake) }.getOrDefault(true)

    /** Recrutador: um jogador prÃ³ximo conectou (espera, convite pendente pela reserva ou reingresso). */
    private suspend fun helloLocked(link: ReliableLink, hello: RecruitHello) {
        val inLayout = layoutState?.seatOf(hello.key)
        val others = peerKey.values.toSet() - hello.key
        if (inLayout == null && (hello.rejoin || !openToPeersLocked() || others.size >= MAX_STANDBY)) {
            link.sendLocked(RecruitEnd(RecruitEndReason.CANCELLED))
            log("rec hello ${k(hello.key)} rejected rejoin=${hello.rejoin} links=${others.size}")
            // Quem reingressa fecha a conexão sozinho depois de ler a resposta.
            if (!hello.rejoin) dropLinkLocked(link)
            return
        }
        bindLocked(link, hello.key)
        helloNames[link.endpoint] = hello.name
        tellStateLocked(link)
        sendPhotoOnceLocked(link)
        // §16.2 o jogador livre entra na lista já com a conexão de espera (sem esperar a busca do recrutador).
        publishLocked()
        log("rec standby ${k(hello.key)}")
        remotes[hello.key]?.let { r -> r.name = hello.name.ifBlank { r.name } }
        attachRemoteLocked(link, hello.key)
        evaluateContactLocked()
    }

    /** Recrutador: [key] está nos lugares e a conexão com ele abriu: entrega o convite pendente ou, no reingresso, os lugares. */
    private suspend fun attachRemoteLocked(link: ReliableLink, key: String) {
        val l = layoutState ?: return
        val seat = l.seatOf(key) ?: return
        val r = remotes[key] ?: return
        if (r.link === link) return
        r.link = link
        r.graceJob?.cancel()
        r.graceJob = null
        r.absentJob?.cancel()
        r.absentJob = null
        val table = tableFor(key)!!
        if (l.slots[seat] is Slot.Called) {
            val remaining = (INVITE_TIMEOUT_MILLIS - (clock() - r.calledAt)).coerceAtLeast(0)
            link.sendLocked(RecruitInvite(version, table, seat, remaining))
            log("rec invite sent after hello in ${clock() - r.calledAt} ms")
        } else {
            version++
            link.sendLocked(RecruitSync(version, table, seat))
            log("rec rejoin ${k(key)}")
        }
        advertiseLocked()
    }

    /** A conexÃ£o caiu: o recrutador dÃ¡ o prazo de reingresso a quem aceitou; o chamado/recrutado tenta voltar. */
    private suspend fun lostLocked(endpoint: EndpointId, link: ReliableLink) {
        val key = peerKey[endpoint]
        val knew = endpoint in peerState
        clearPeerLocked(endpoint)
        publishLocked()
        // Espera comum que caiu: respira antes de tentar de novo (mais, se o outro lado nem chegou a responder: recusou).
        if (key != null && link !== hostLink && key !in remotes) coolLocked(key, if (knew) LOST_RETRY_MILLIS else CONTACT_BACKOFF_MILLIS.last())
        remotes.values.firstOrNull { it.link === link }?.let { r ->
            r.link = null
            val recruited = layoutState?.slots?.any { it is Slot.Recruited && it.key == r.key } == true
            if (recruited) {
                log("rec recruited ${k(r.key)} link lost: grace")
                r.graceJob?.cancel()
                r.graceJob = scope.launch {
                    delay(REJOIN_MILLIS)
                    mutex.withLock {
                        if (remotes[r.key] === r && r.link == null) {
                            vacateLocked(r.key, RecruitNotice(r.key, r.name, refused = false, reason = RefusalReason.OUT_OF_RANGE), "link lost")
                        }
                    }
                }
            } else {
                log("rec called ${k(r.key)} link lost: waiting for the link")
                advertiseLocked()
            }
        }
        if (link === hostLink) {
            hostLink = null
            when (val s = _status.value) {
                is RecruitStatus.Joined -> {
                    log("rec host link lost: rejoin for $REJOIN_MILLIS ms")
                    rejoinJob?.cancel()
                    rejoinJob = scope.launch {
                        // §16.15 o início pode ter saído com a conexão já caída: a busca fica viva para ver a mesa do recrutador.
                        transport.holdSearch(true)
                        try {
                            delay(REJOIN_MILLIS)
                        } finally {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { transport.holdSearch(false) }
                        }
                        mutex.withLock {
                            val table = lastTables.firstOrNull { myKey in it.invited }
                            if (table != null && _status.value is RecruitStatus.Joined) {
                                log("rec start via table advert (last look)")
                                startedLocked(table.tableId, PREPARE_MILLIS)
                            } else if (hostLink == null && _status.value is RecruitStatus.Joined) {
                                transition(RecruitStatus.Free)
                                _events.tryEmit(RecruitEvent.Closed(s.hostName))
                                advertiseLocked()
                            }
                        }
                    }
                }
                is RecruitStatus.Invited -> {
                    // Â§16.15 queda de conexÃ£o: o modal fica 1,5 s Ã  espera de a conexÃ£o voltar (o convite reenviado atualiza no lugar).
                    log("rec invite link lost: keeping modal ${INVITE_LOSS_GRACE_MILLIS} ms")
                    inviteLossJob?.cancel()
                    inviteLossJob = scope.launch {
                        delay(INVITE_LOSS_GRACE_MILLIS)
                        mutex.withLock {
                            val cur = _status.value
                            if (cur is RecruitStatus.Invited && cur.deadlineMillis == s.deadlineMillis && hostLink == null) {
                                transition(RecruitStatus.Free, "link lost")
                                advertiseLocked()
                            }
                        }
                    }
                }
                RecruitStatus.Free -> hostKey = null
            }
        }
        evaluateContactLocked()
    }

    /** Espera a confirmaÃ§Ã£o (atÃ© [maxMillis]) e desconecta. */
    private suspend fun closeAfterConfirm(sent: List<ReliableLink>, maxMillis: Long) {
        var waited = 0L
        while (waited < maxMillis && !mutex.withLock { sent.all { it.allConfirmed } }) {
            delay(POLL_MILLIS)
            waited += POLL_MILLIS
        }
        // §16.15 close() só fecha a fila de saída; cada enlace desconecta sozinho quando esvaziar.
        mutex.withLock {
            sent.forEach { link ->
                if (link === hostLink) hostLink = null
                unlinkLocked(link)
            }
        }
    }

    companion object {
        /** ConexÃµes de espera aceitas alÃ©m dos chamados (limite de rÃ¡dio). */
        const val MAX_STANDBY: Int = 6

        /** §16.2 conexões que um livre abre com outros livres (a mesa tem no máximo 4 pessoas). */
        const val MAX_FREE_LINKS: Int = 3

        /** §16.2, §16.15 o lado que não abre primeiro só tenta se a conexão não veio neste prazo. */
        const val FALLBACK_MILLIS: Long = 10_000

        /** §16.2, §16.15 fora das telas 1 e 2 por este tempo, o jogador larga as conexões de espera. */
        const val IDLE_GRACE_MILLIS: Long = 1_000

        /** §16.15 espera comum que caiu: tempo até a nova tentativa. */
        const val LOST_RETRY_MILLIS: Long = 1_000

        /** Â§16.15 os lugares sÃ³ vÃ£o aos chamados/recrutados 0,3 s depois da Ãºltima mudanÃ§a (convite e resposta nÃ£o esperam). */
        const val SYNC_DEBOUNCE_MILLIS: Long = 300

        /** Â§16.15 reingresso de quem aceitou e perdeu a conexÃ£o. */
        const val REJOIN_MILLIS: Long = 8_000

        /** Â§16.15 chamado sem conexÃ£o que sumiu da busca. */
        const val PENDING_ABSENT_MILLIS: Long = 10_000

        /** Â§16.15 tentativas de conexÃ£o ao recrutador: 0,3 s, 1 s, 2 s, 4 s e, daÃ­ em diante, 8 s. */
        val CONTACT_BACKOFF_MILLIS: List<Long> = listOf(300, 1_000, 2_000, 4_000, 8_000)

        /** Â§16.15 confirmaÃ§Ãµes antes de desconectar: no ComeÃ§ar Partida e ao fechar / desligar o Wi-Fi. */
        const val START_CONFIRM_MILLIS: Long = 2_000

        /** §16.15 espera antes de religar a busca que falhou (a última se repete). */
        val SEARCH_RETRY_MILLIS: List<Long> = listOf(2_000, 4_000, 8_000)
        const val CLOSE_CONFIRM_MILLIS: Long = 500
        const val POLL_MILLIS: Long = 50

        /** Â§16.15 mensagem de teste das conexÃµes abertas a cada 400 ms; sem resposta por 1 s a conexÃ£o Ã© dada como caÃ­da. */
        const val HEARTBEAT_MILLIS: Long = 400
        const val DEAD_AFTER_MILLIS: Long = 4_000

        /** Â§16.15 convite que perde a conexÃ£o continua na tela por este tempo Ã  espera de ela voltar. */
        const val INVITE_LOSS_GRACE_MILLIS: Long = 1_500
    }
}
