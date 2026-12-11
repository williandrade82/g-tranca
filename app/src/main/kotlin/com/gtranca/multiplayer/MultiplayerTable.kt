package com.gtranca.multiplayer

import com.gtranca.ai.BotPlayer
import com.gtranca.ai.Difficulty
import com.gtranca.data.GameResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.game.BotCharacter
import com.gtranca.game.BotLevel
import com.gtranca.game.BotProfile
import com.gtranca.game.GameConfig
import com.gtranca.game.Persona
import com.gtranca.net.GuestSession
import com.gtranca.net.GuestStatus
import com.gtranca.net.HostSession
import com.gtranca.net.LocalTransport
import com.gtranca.net.NoticeKind
import com.gtranca.net.PlayerInfo
import com.gtranca.net.TableNotice
import com.gtranca.net.TableRules
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.random.Random

/** Papel deste aparelho na mesa multijogador (§16.1); muda na sucessão (§16.10). */
sealed interface MpRole {
    val tableId: String

    /** Anfitrião: [host] existe depois do início do jogo (na sala de espera, só a sessão). */
    data class Hosting(val session: HostSession, val host: MultiplayerHost? = null) : MpRole {
        override val tableId: String get() = session.tableId
    }

    data class Guesting(val session: GuestSession, override val tableId: String) : MpRole
}

/** Fim da mesa para este aparelho (modais "Mesa encerrada", recusas, sessão substituída, §16.5, §16.11). */
sealed interface MpEnd {
    /** Recusa do anfitrião ou da sessão, com o texto pt-BR que veio dela e, no convite/pedido de entrada, o motivo (§16.2). */
    data class Refused(val message: String, val reason: com.gtranca.net.RefusalReason? = null) : MpEnd

    /** §16.2, §16.7 o anfitrião encerrou a mesa: desfez antes do início ou desligou o Wi-Fi do jogo. */
    data class Ended(val reason: com.gtranca.net.CloseReason) : MpEnd

    /** A mesa sumiu da busca ou fechou. */
    data object Closed : MpEnd

    /** §16.2 a mesa apareceu, mas a conexão com ela falhou em todas as tentativas do prazo (entrada de recrutado). */
    data object ConnectFailed : MpEnd

    /** §16.2 conectou, mas o anfitrião não respondeu a tempo (entrada de recrutado). */
    data object Timeout : MpEnd

    /** A mesa procurada n�o apareceu na busca ao entrar. */
    data object NotFound : MpEnd
}

/** Aviso a mostrar na mesa (§16.8); [name] e [persona] já resolvidos a partir da sala. */
data class MpNotice(
    val kind: NoticeKind,
    val name: String?,
    val persona: String? = null,
    /** §16.2 na escolha de posições, por que o robô assumiu (recusa, saldo, fora do alcance); `null` = saiu. */
    val refusal: com.gtranca.net.RefusalReason? = null,
    /** Aviso da escolha de posições (antes do início do jogo). */
    val lobby: Boolean = false,
    val id: Long = nextNoticeId(),
)

private var noticeCounter = 0L

private fun nextNoticeId(): Long = synchronized(MpNotice::class) { ++noticeCounter }

/** Moedas e estatísticas de cada aparelho (§16.13, §16.14): o saldo é local. */
interface MpCoins {
    /** Debita a aposta (no início do jogo ou ao entrar no lugar de um robô); `false` se não havia saldo. */
    suspend fun debit(stake: Int): Boolean

    /** §14.6, §16.2 o saldo deste aparelho cobre a aposta (senão o convite é recusado sozinho). */
    suspend fun canAfford(stake: Int): Boolean = true

    /** Fim do jogo deste jogador: conta nas estatísticas e credita o que recebeu (uma vez por [gameId]). */
    suspend fun settle(gameId: String, rules: TableRules, result: GameResult, stake: Int, received: Int)

    companion object {
        val None: MpCoins = object : MpCoins {
            override suspend fun debit(stake: Int) = true
            override suspend fun settle(gameId: String, rules: TableRules, result: GameResult, stake: Int, received: Int) = Unit
        }
    }
}

/**
 * §16.12 a sessão do jogador comum (mesa, assento, token, nome), gravada para o "Continuar" da tela Início; nunca o jogo.
 * Quem usa a mesa apaga a sessão nos fins previstos (jogo entregue, desistência sem volta, mesa encerrada, vaga preenchida,
 * sair pelo botão).
 */
interface MpSessions {
    suspend fun save(session: com.gtranca.data.MultiplayerSession)

    suspend fun clear()

    companion object {
        val None: MpSessions = object : MpSessions {
            override suspend fun save(session: com.gtranca.data.MultiplayerSession) = Unit
            override suspend fun clear() = Unit
        }
    }
}

/**
 * A mesa multijogador deste aparelho (§16), viva enquanto o jogador estiver nela (sala de espera, jogo e telas de
 * resultado). Guarda o papel atual ([role]) e o troca na sucessão: o convidado que assume vira anfitrião
 * ([MultiplayerHost.takeOver]) e o anfitrião superado volta como convidado pelo token (§16.10). Nunca valida regra e
 * nunca grava o jogo (§16.12): só sessão em memória.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MultiplayerTable(
    val transport: LocalTransport,
    private val scope: CoroutineScope,
    private val coins: MpCoins = MpCoins.None,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /** Robôs do anfitrião; `null` = os do nível da mesa. */
    private val botFactory: ((GameConfig) -> ((Seat, Random) -> BotPlayer))? = null,
    private val newSeed: () -> Long = { Random.nextLong() },
    /** Saída da mesa anterior no mesmo transporte: entrar ou publicar só depois dela (um leitor por transporte). */
    private val after: Job? = null,
    /** §16.12 onde a sessão do jogador comum é gravada (e apagada). */
    private val sessions: MpSessions = MpSessions.None,
) {
    private val _role = MutableStateFlow<MpRole?>(null)
    val role: StateFlow<MpRole?> = _role.asStateFlow()

    private val _rules = MutableStateFlow<TableRules?>(null)

    /** Regras da mesa (§16.2), conhecidas ao publicar (anfitrião) ou ao entrar (convidado). */
    val rules: StateFlow<TableRules?> = _rules.asStateFlow()

    /** Nome deste jogador na mesa. */
    @Volatile
    var name: String = ""
        private set

    private val _end = MutableStateFlow<MpEnd?>(null)
    val end: StateFlow<MpEnd?> = _end.asStateFlow()

    private val _resigned = MutableStateFlow(false)

    /** §16.9 este jogador desistiu: o jogo acabou para ele (derrota por desistência). */
    val resigned: StateFlow<Boolean> = _resigned.asStateFlow()

    /**
     * §16.7, §16.8, §16.10 as ações de anfitrião deste aparelho (passar o cargo, liberar assento de robô, decisões da
     * pausa): o jogo do anfitrião quando este aparelho é o anfitrião com o jogo em andamento e não desistiu; `null` caso
     * contrário. Segue o papel atual: quem recebe a mesa (passagem do cargo ou sucessão) passa a tê-las e quem a deixa as
     * perde.
     */
    val hostControls: StateFlow<MultiplayerHost?> by lazy {
        combine(_role, _resigned) { role, resigned -> (role as? MpRole.Hosting)?.host?.takeIf { !resigned } }
            .stateIn(scope, SharingStarted.Eagerly, (_role.value as? MpRole.Hosting)?.host?.takeIf { !_resigned.value })
    }

    private val _received = MutableStateFlow<Int?>(null)

    /** §16.13 moedas recebidas no fim do jogo (já sem a aposta); `null` antes do fim. */
    val received: StateFlow<Int?> = _received.asStateFlow()

    private val _tookOver = MutableStateFlow(false)

    /** §16.10 este aparelho acabou de virar anfitrião (modal "Você agora é o anfitrião"). */
    val tookOver: StateFlow<Boolean> = _tookOver.asStateFlow()

    private val _notices = MutableSharedFlow<MpNotice>(extraBufferCapacity = 64)

    /** Avisos da mesa (§16.8), já com os nomes. */
    val notices: SharedFlow<MpNotice> = _notices.asSharedFlow()

    /** Personagem de cada assento de robô, por índice (§16.8: o substituto é o anunciado). */
    private val robots = MutableStateFlow<Map<Int, String>>(emptyMap())

    /** §16.2 foto do perfil deste jogador (Base64, JPEG pequeno) a enviar à mesa; `null` = sem foto. */
    @Volatile
    var myPhoto: String? = null

    private val photoCache = MutableStateFlow<Map<Int, ByteArray>>(emptyMap())

    private val _feed = kotlinx.coroutines.channels.Channel<com.gtranca.game.GameSnapshot>(kotlinx.coroutines.channels.Channel.UNLIMITED)

    /**
     * §16.6 todas as vistas do assento deste aparelho, em ordem e **sem juntar**, desde o início do jogo (o anfitrião
     * assina o controlador antes de ele rodar; o convidado, as vistas recebidas desde a entrada). A tela do jogo consome
     * daqui (um só consumidor): mesmo aberta depois de os robôs jogarem, ela começa na distribuição e anima cada jogada.
     * No reingresso, a primeira vista é a atual da mesa.
     */
    val feed: kotlinx.coroutines.channels.ReceiveChannel<com.gtranca.game.GameSnapshot> get() = _feed

    /**
     * §16.2 fotos dos outros jogadores (id → bytes do JPEG), recebidas uma vez cada e guardadas **só em memória** enquanto
     * esta mesa existe (nunca em disco); sobrevivem à troca de papel (§16.10).
     */
    val photos: StateFlow<Map<Int, ByteArray>> = photoCache.asStateFlow()

    private fun mergePhotos(received: Map<Int, String>) {
        val fresh = received.filterKeys { it !in photoCache.value }.mapNotNull { (id, data) ->
            runCatching { java.util.Base64.getDecoder().decode(data) }.getOrNull()?.let { id to it }
        }
        if (fresh.isNotEmpty()) photoCache.update { it + fresh }
    }

    private var watchers: List<Job> = emptyList()

    /** Sala atual, do papel atual. */
    val roster: StateFlow<List<PlayerInfo>> = _role.flatMapLatest { role ->
        when (role) {
            is MpRole.Hosting -> role.session.roster
            is MpRole.Guesting -> role.session.roster
            null -> flowOf(emptyList())
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /**
     * §16.15 qualidade da conexão deste convidado com o anfitrião (1 a 3 barras); `null` quando este aparelho é o
     * anfitrião ou está fora da mesa.
     */
    val hostLinkQuality: StateFlow<Int?> = _role.flatMapLatest { role ->
        when (role) {
            is MpRole.Guesting -> role.session.linkQuality
            else -> flowOf(null)
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * §17.4 o estado dos boosters do **assento** deste aparelho: o anfitrião o guarda (na tabela dele, para o seu assento) e
     * manda a quem ocupa o assento; segue o papel atual (§16.10).
     */
    val seatBoosters: StateFlow<com.gtranca.engine.SeatBoosters> = _role.flatMapLatest { role ->
        when (role) {
            is MpRole.Hosting -> role.host?.let { host -> host.boosters.map { it.of(host.hostSeat.index) } } ?: flowOf(com.gtranca.engine.SeatBoosters())
            is MpRole.Guesting -> role.session.seatBoosters.map { it ?: com.gtranca.engine.SeatBoosters() }
            null -> flowOf(com.gtranca.engine.SeatBoosters())
        }
    }.stateIn(scope, SharingStarted.Eagerly, com.gtranca.engine.SeatBoosters())

    /** §17.8 reações de qualquer assento (código, assento). */
    val reactions: kotlinx.coroutines.flow.Flow<com.gtranca.net.ReactionShown> = _role.flatMapLatest { role ->
        when (role) {
            is MpRole.Hosting -> role.host?.reactions ?: kotlinx.coroutines.flow.emptyFlow()
            is MpRole.Guesting -> role.session.reactions
            null -> kotlinx.coroutines.flow.emptyFlow()
        }
    }

    /** §17.3 confirma no anfitrião os boosters deste assento na partida [round] (o anfitrião registra direto; o convidado envia). */
    suspend fun chooseBoosters(round: Int, boosters: List<String>) {
        when (val role = _role.value) {
            is MpRole.Hosting -> role.host?.let { it.registerBoosters(it.hostSeat, round, boosters) }
            is MpRole.Guesting -> role.session.chooseBoosters(round, boosters)
            null -> Unit
        }
    }

    /**
     * §17.3 (11/12/2026) altera no anfitrião os boosters deste assento **no meio do jogo** ("Alterar boosters"; o
     * anfitrião registra direto; o convidado envia). Diferente de [chooseBoosters]: não é a 1ª confirmação.
     */
    suspend fun updateBoosters(round: Int, boosters: List<String>) {
        when (val role = _role.value) {
            is MpRole.Hosting -> role.host?.let { it.registerBoosterUpdate(it.hostSeat, boosters) }
            is MpRole.Guesting -> role.session.updateBoosters(round, boosters)
            null -> Unit
        }
    }

    /** §17.8 pede para enviar uma reação (o anfitrião valida e repassa a todos). */
    suspend fun sendReaction(round: Int, reaction: com.gtranca.engine.Reaction) {
        when (val role = _role.value) {
            is MpRole.Hosting -> role.host?.let { it.sendReaction(it.hostSeat, round, reaction) }
            is MpRole.Guesting -> role.session.sendReaction(round, reaction.code)
            null -> Unit
        }
    }

    /** Id público deste jogador (0 enquanto não entrou; o anfitrião original é 0). */
    val myId: Int
        get() = when (val role = _role.value) {
            is MpRole.Hosting -> role.session.hostId
            is MpRole.Guesting -> role.session.playerId
            null -> 0
        }

    /** Assento deste jogador. */
    val mySeat: Seat?
        get() = roster.value.firstOrNull { it.id == myId }?.seat

    val isHost: Boolean get() = _role.value is MpRole.Hosting

    // ---- sala de espera (§16.2) ------------------------------------------------------------------------------------

    /**
     * §14.4, §16.2 abre a mesa do jogo com o plano de lugares da *Seleção de jogadores*: os recrutados entram nos lugares
     * planejados e o jogo começa sozinho depois do "Prepare-se!" ([HostSession.gameStart]).
     */
    suspend fun host(rules: TableRules, playerName: String, tableId: String, plan: com.gtranca.net.TablePlan) {
        name = playerName
        val session = HostSession(transport, tableId, rules, playerName, hostPhoto = myPhoto, plan = plan, log = log)
        session.open(scope)
        _rules.value = rules
        setRole(MpRole.Hosting(session))
    }

    /**
     * Entra na mesa [tableId] (§16.2): pelo convite (com a chave de presença [inviteKey]) ou por pedido de entrada; falha
     * (exceção) se ela não está na busca.
     */
    suspend fun join(tableId: String, playerName: String, inviteKey: String? = null) {
        name = playerName
        val session = GuestSession(transport, playerName, photo = myPhoto, log = log)
        setRole(MpRole.Guesting(session, tableId))
        session.join(scope, tableId, inviteKey = inviteKey)
    }

    /** Diagnóstico (só no build debug): passos da entrada e do início, sem nomes, cartas nem tokens. */
    var log: (String) -> Unit = {}

    /** §16.7 esta mesa foi aberta por uma chamada do anfitrião: aceita, a tela vai direto ao jogo (sem "Prepare-se!"). */
    @Volatile
    var viaCall: Boolean = false
        private set

    private val _lowBalance = MutableStateFlow(false)

    /** §16.7 a chamada foi recusada sozinha: o saldo é menor que o débito (a tela avisa "Saldo insuficiente para esta mesa"). */
    val lowBalance: StateFlow<Boolean> = _lowBalance.asStateFlow()

    /** §16.7 responde à chamada para a partida em andamento (aceitar ou recusar); sem papel de convidado, nada. */
    suspend fun answerCall(accept: Boolean, reason: com.gtranca.net.RefusalReason? = null) {
        (_role.value as? MpRole.Guesting)?.session?.answerCall(accept, reason ?: if (accept) null else com.gtranca.net.RefusalReason.INVITE_REFUSED)
    }

    /**
     * §16.7 jogadores **livres** por perto, para o anfitrião escolher quem chamar: na tela *Iniciar novo jogo*, sem estar
     * recrutando nem já chamados ou recrutados. Só colete com o modal *Chamar jogador* aberto (a busca fica em modo ativo).
     */
    fun freePlayers(): kotlinx.coroutines.flow.Flow<List<com.gtranca.net.PresenceAdvert>> =
        transport.discoverPresence().map { list -> list.filter { it.free && !it.hosting && !it.leaving && it.recruitedBy == null } }

    private fun failureEnd(kind: com.gtranca.net.JoinFailureKind): MpEnd = when (kind) {
        com.gtranca.net.JoinFailureKind.NOT_FOUND -> MpEnd.NotFound
        com.gtranca.net.JoinFailureKind.CONNECT_FAILED -> MpEnd.ConnectFailed
        com.gtranca.net.JoinFailureKind.TIMEOUT -> MpEnd.Timeout
    }

    /** [join] sem esperar: a falha vira o fim com a sua causa (mesa não achada, conexão que falhou, sem resposta). */
    fun joinAsync(tableId: String, playerName: String, inviteKey: String? = null, viaCall: Boolean = false) {
        this.viaCall = viaCall
        scope.launch {
            after?.join()
            try {
                join(tableId, playerName, inviteKey)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: com.gtranca.net.JoinFailure) {
                log("join failed ${e.kind}")
                _end.value = failureEnd(e.kind)
            } catch (e: Exception) {
                // Outra falha ao conectar: nunca vira "Mesa não encontrada".
                log("connect failed: ${describeError(e)}")
                _end.value = MpEnd.ConnectFailed
            }
        }
    }

    /**
     * §16.7 "Wi-Fi ligado no meio de um jogo só com robôs": o jogo local continua hospedado neste aparelho
     * ([HostSession.forRobotGame]) a partir do estado exato ([snapshot]): mesma mão, vez e placar. A aposta já foi
     * debitada no início (nada é debitado de novo). O jogador vira anfitrião e pode liberar assentos de robô.
     */
    suspend fun hostRobotGame(
        rules: TableRules,
        playerName: String,
        tableId: String,
        gameSeed: Long,
        snapshot: com.gtranca.game.SaveSnapshot,
        robots: Map<Int, String>,
        hostSeat: Seat = Seat(0),
        ledger: com.gtranca.engine.GroupBetLedger? = null,
        boosters: com.gtranca.engine.TableBoosters = com.gtranca.engine.TableBoosters(),
    ) {
        name = playerName
        // §16.7 o jogo continua de onde estava: a tela não refaz nenhuma animação (como no reingresso).
        continuing = true
        val session = HostSession.forRobotGame(transport, tableId, rules, playerName, hostSeat, robots, hostPhoto = myPhoto)
        _rules.value = rules
        val config = configOf(rules)
        val state = com.gtranca.net.SuccessorState(
            stateSeq = 0,
            match = snapshot.match,
            events = snapshot.events,
            botRandomCalls = snapshot.botRandomCalls,
            members = session.membersForSuccessor(),
            nextPlayerId = session.nextPlayerId(),
            robotPersonas = robots,
            ledger = ledger,
            boosters = boosters, // §17.3 o jogo que já está em andamento não volta ao seletor
        )
        val host = MultiplayerHost(
            session, config, gameSeed, emptySet(),
            botFactory = botFactory?.invoke(config) ?: { _, random -> com.gtranca.ai.createBot(config.difficulty, random) },
            computeDispatcher = computeDispatcher,
            restored = state,
        )
        session.open(scope)
        setRole(MpRole.Hosting(session, host))
        hostJob = scope.launch { runHost(host) }
    }

    /** [hostRobotGame] sem esperar. */
    fun hostRobotGameAsync(rules: TableRules, playerName: String, tableId: String, gameSeed: Long, snapshot: com.gtranca.game.SaveSnapshot, robots: Map<Int, String>, boosters: com.gtranca.engine.TableBoosters = com.gtranca.engine.TableBoosters()) {
        scope.launch {
            after?.join()
            try {
                hostRobotGame(rules, playerName, tableId, gameSeed, snapshot, robots, boosters = boosters)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                log("hostRobotGame failed: ${describeError(e)}")
                _end.value = MpEnd.Closed
            }
        }
    }

    // ---- sessão (§16.12) -----------------------------------------------------------------------------------------

    /** Este aparelho já foi anfitrião nesta mesa (volta como jogador comum, §16.12). */
    @Volatile
    private var wasHost = false

    private var lastSaved: com.gtranca.data.MultiplayerSession? = null

    private fun hostNameNow(): String = roster.value.firstOrNull { it.isHost }?.name.orEmpty()

    /** §16.12 grava a sessão se mudou (mesa, assento, token, nome ou a última partida vista, §16.5). */
    private fun saveSession(tableId: String, seat: Seat, token: String, roundOverSeen: Int) {
        val next = com.gtranca.data.MultiplayerSession(tableId, seat.index, token, name, hostNameNow().ifBlank { name }, wasHost, roundOverSeen)
        if (lastSaved == next) return
        lastSaved = next
        scope.launch { runCatching { sessions.save(next) } }
    }

    /**
     * §16.12 apaga a sessão guardada (jogo entregue, desistência sem volta, mesa encerrada, vaga preenchida ou sair da mesa
     * pelo botão). Devolve o trabalho para quem precisa esperar.
     */
    fun forgetSession(): Job {
        lastSaved = null
        return scope.launch { runCatching { sessions.clear() } }
    }

    /**
     * §16.5, §16.12 "Continuar": volta à mesa [tableId] como jogador comum, com o [token] e o [seat] guardados. Procura a
     * mesa por até [timeoutMillis] (a busca do rádio é repetida); sem achar, o fim é [MpEnd.NotFound]. A resposta do
     * anfitrião (assento de volta ou recusa) chega em [guestStatus]/[end]; token recusado ("A vaga foi preenchida.") e mesa
     * encerrada apagam a sessão.
     */
    suspend fun rejoin(
        tableId: String,
        playerName: String,
        token: String,
        seat: Seat,
        wasHost: Boolean,
        timeoutMillis: Long = REJOIN_TIMEOUT_MILLIS,
        /** §16.5, §16.12 última partida já vista (gravada junto do token): evita o anfitrião reenviar o fim dela. */
        roundOverSeen: Int = 0,
    ): Boolean {
        name = playerName
        this.wasHost = wasHost
        val joined = kotlinx.coroutines.withTimeoutOrNull(timeoutMillis) {
            while (true) {
                val session = GuestSession(transport, playerName, photo = myPhoto)
                setRole(MpRole.Guesting(session, tableId))
                try {
                    session.join(scope, tableId, token = token, seat = seat, roundOverSeen = roundOverSeen)
                    return@withTimeoutOrNull true
                } catch (e: kotlinx.coroutines.CancellationException) {
                    session.release()
                    throw e
                } catch (_: Exception) {
                    // A mesa ainda não apareceu na busca: tenta de novo até o prazo.
                    session.release()
                }
            }
            @Suppress("UNREACHABLE_CODE")
            false
        }
        if (joined == true) return true
        _end.value = MpEnd.NotFound
        return false
    }

    /** [rejoin] sem esperar. */
    fun rejoinAsync(session: com.gtranca.data.MultiplayerSession) {
        scope.launch {
            after?.join()
            try {
                rejoin(session.tableId, session.playerName, session.token, Seat(session.seat), session.wasHost, roundOverSeen = session.roundOverSeen)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                log("rejoin failed: ${describeError(e)}")
                _end.value = MpEnd.NotFound
            }
        }
    }

    /** [host] sem esperar. */
    fun hostAsync(
        rules: TableRules,
        playerName: String,
        tableId: String,
        plan: com.gtranca.net.TablePlan,
        /** §16.2, §16.15 o que vem depois de a mesa estar no ar: enviar o início aos recrutados. */
        afterOpen: suspend () -> Unit = {},
    ) {
        scope.launch {
            after?.join()
            try {
                host(rules, playerName, tableId, plan)
                afterOpen()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                log("hostAsync failed: ${describeError(e)}")
                _end.value = MpEnd.Closed
            }
        }
    }

    suspend fun rename(newName: String) {
        name = newName
        when (val role = _role.value) {
            is MpRole.Hosting -> role.session.renameHost(newName)
            is MpRole.Guesting -> role.session.rename(newName)
            null -> Unit
        }
    }

    /** §16.2 situação do convidado (`null` no anfitrião). */
    val guestStatus: StateFlow<GuestStatus?> = _role.flatMapLatest { role ->
        (role as? MpRole.Guesting)?.session?.status ?: flowOf(null)
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Laço do jogo do anfitrião neste aparelho (parado para reabrir a mesa, §16.7). */
    @Volatile
    private var hostJob: Job? = null

    /**
     * §16.7 este aparelho continua um jogo que já estava na tela (o local só com robôs que virou online): a primeira vista
     * é a atual, sem distribuição nem replay.
     */
    @Volatile
    var continuing: Boolean = false
        private set

    /**
     * §16.7 Wi-Fi ligado de novo depois de desligado (jogo hospedado fora da rede): reabre a mesa com
     * [HostSession.forRobotGame] a partir do estado atual (mesma mão, vez, placar, personagens e apostas retidas; nada
     * é debitado nem gravado, §16.12). Pode repetir quantas vezes o jogador quiser.
     */
    suspend fun goOnline() {
        val hosting = _role.value as? MpRole.Hosting ?: return
        val old = hosting.host ?: return
        if (!_offline.value) return
        hostJob?.cancelAndJoin()
        val snapshot = old.controller.saveSnapshot()
        hostRobotGame(
            _rules.value ?: return, name, com.gtranca.net.nearby.newTableId(), old.gameSeed, snapshot,
            old.robotPersonas.value, old.hostSeat, old.ledger.value, old.boosters.value,
        )
        _offline.value = false
    }

    private val _offline = MutableStateFlow(false)

    /** §16.7 o anfitrião desligou o Wi-Fi do jogo: a mesa saiu da rede e o jogo segue só neste aparelho. */
    val offline: StateFlow<Boolean> = _offline.asStateFlow()

    /**
     * §16.7 o anfitrião desliga o Wi-Fi do jogo no meio do jogo: avisa os convidados, encerra a sessão e põe um robô no
     * lugar de cada humano remoto, com as regras de aposta da opção 2 de §16.8 ([MultiplayerHost.replaceWithRobot]).
     */
    suspend fun goOffline() {
        val hosting = _role.value as? MpRole.Hosting ?: return
        val host = hosting.host ?: return
        _offline.value = true
        val remote = hosting.session.goOffline()
        remote.keys.forEach { host.replaceWithRobot(it) }
    }

    /** §16.2 todos confirmaram: o jogo começa neste aparelho (anfitrião), com os robôs da escolha de posições. */
    private suspend fun startHosted(hosting: MpRole.Hosting, seats: Set<Seat>) {
        if (hosting.host != null || _role.value !== hosting) return
        val rules = _rules.value ?: return
        val config = configOf(rules)
        // §16.13 cada humano debita a aposta no próprio celular ao começar.
        if (rules.stake > 0) coins.debit(rules.stake)
        val host = MultiplayerHost(
            hosting.session, config, newSeed(), seats,
            botFactory = botFactory?.invoke(config) ?: { _, random -> com.gtranca.ai.createBot(config.difficulty, random) },
            computeDispatcher = computeDispatcher,
        )
        setRole(MpRole.Hosting(hosting.session, host))
        hostJob = scope.launch { runHost(host) }
    }

    /**
     * Sai da mesa e solta o transporte (um só leitor por transporte): na sala avisa a saída; depois do início só
     * desliga (nunca vira desistência). O anfitrião fecha a sessão: uma entrega de resultado ainda aberta (§16.11) acaba
     * aqui. Durante o jogo use [resign].
     */
    suspend fun leave() {
        when (val role = _role.value) {
            // §16.2 "Sair" do anfitrião na escolha de posições desfaz a mesa e avisa os convidados.
            is MpRole.Hosting -> if (role.host == null) role.session.disband() else role.session.close()
            is MpRole.Guesting -> {
                val status = role.session.status.value
                if (status == GuestStatus.Lobby || status == GuestStatus.Connecting ||
                    status == GuestStatus.WaitingApproval || status is GuestStatus.Called
                ) {
                    role.session.leave()
                }
                role.session.release()
            }
            null -> Unit
        }
        watchers.forEach { it.cancel() }
        _role.value = null
    }

    // ---- jogo ------------------------------------------------------------------------------------------------------

    /** §16.9 desistência deste jogador (bandeira, Voltar, Sair). O anfitrião passa o cargo (§16.10). */
    suspend fun resign() {
        when (val role = _role.value) {
            is MpRole.Guesting -> role.session.resign()
            is MpRole.Hosting -> role.host?.handOver(resign = true)
            null -> return
        }
        _resigned.value = true
    }

    /** §16.9 "Voltar à mesa": quem desistiu reingressa pelo token. Devolve se achou a mesa. */
    suspend fun returnToTable(): Boolean {
        val guest = (_role.value as? MpRole.Guesting)?.session ?: return false
        val ok = guest.returnToTable()
        return ok
    }

    /** O jogador viu o modal "Você agora é o anfitrião". */
    fun takeOverSeen() {
        _tookOver.value = false
    }

    /**
     * O jogador saiu das telas da mesa (voltar ao início). Fim do jogo: conta nas estatísticas quem desistiu sem receber
     * nada. O anfitrião mantém a mesa aberta para a entrega do resultado (§16.11), que fecha sozinha.
     */
    suspend fun exitScreens() {
        val rules = _rules.value
        if (_resigned.value && _received.value == null && rules != null) {
            coins.settle(gameId(), rules, GameResult.RESIGNATION, rules.stake, 0)
        }
        // §16.12 desistência sem volta: a sessão não serve mais (quem sai antes do prêmio chegar a mantém para receber depois).
        if (_resigned.value) forgetSession()
        when (val role = _role.value) {
            is MpRole.Guesting -> {
                // §16.13 quem sai das telas antes de o prêmio chegar continua esperando por ele (em segundo plano).
                if (!_resigned.value && _received.value == null && _end.value == null) {
                    withTimeoutOrNull(PAYOUT_WAIT_MILLIS) { combine(_received, _end) { r, e -> r != null || e != null }.first { it } }
                }
                role.session.release()
                watchers.forEach { it.cancel() }
                _role.value = null
            }
            is MpRole.Hosting -> if (role.host == null || _resigned.value) {
                role.session.close()
                watchers.forEach { it.cancel() }
                _role.value = null
            }
            null -> Unit
        }
    }

    // ---- nomes e avatares ------------------------------------------------------------------------------------------

    /**
     * §16.6 personas de cada assento para a mesa de jogo: o jogador deste aparelho com o seu perfil ([self], nome da
     * sala), humanos remotos com a inicial (sem foto), "VAGO" para quem desistiu ([vacant]), [disconnected] no nome de
     * quem caiu, e o personagem de cada robô.
     */
    fun personas(
        self: Persona,
        vacant: String,
        /** §16.2 "Ver fotos nas mesas compartilhadas" (Perfil): desligada, os outros humanos aparecem com a inicial. */
        showPhotos: kotlinx.coroutines.flow.Flow<Boolean> = flowOf(true),
        disconnected: (String) -> String,
    ): StateFlow<List<Persona>> =
        combine(roster, robots, _rules, photoCache, showPhotos) { roster, robots, rules, photos, show ->
            buildPersonas(roster, robots, rules, self, vacant, disconnected, if (show) photos else emptyMap())
        }.stateIn(scope, SharingStarted.Eagerly, buildPersonas(roster.value, robots.value, _rules.value, self, vacant, disconnected, emptyMap()))

    private fun buildPersonas(
        roster: List<PlayerInfo>,
        robots: Map<Int, String>,
        rules: TableRules?,
        self: Persona,
        vacant: String,
        disconnected: (String) -> String,
        photos: Map<Int, ByteArray>,
    ): List<Persona> {
        val mode = rules?.mode ?: return emptyList()
        val level = BotLevel.of(Difficulty.fromId(rules.difficulty))
        val me = myId
        // Antes de o anfitrião anunciar os robôs (não acontece com o jogo em andamento): a mesma conta que ele faz no início.
        val fallback = mode.seats.filter { seat -> roster.none { it.seat == seat } }.zip(rules.robots).associate { (seat, code) -> seat.index to code }
        return mode.seats.map { seat ->
            val player = roster.firstOrNull { it.seat == seat }
            when {
                player != null && player.id == me -> self.copy(firstName = player.name, lastName = "")
                player != null && player.resigned -> Persona(vacant)
                player != null -> Persona(
                    if (player.connected) player.name else disconnected(player.name),
                    color = player.id.mod(Persona.COLORS),
                    photoBytes = photos[player.id],
                )
                else -> {
                    val code = robots[seat.index] ?: fallback[seat.index]
                    val profile = BotProfile.entries.firstOrNull { it.code == code } ?: BotProfile.entries.first()
                    Persona(profile.botName, "", BotCharacter(profile, level))
                }
            }
        }
    }

    // ---- papéis e sucessão (§16.10) --------------------------------------------------------------------------------

    private fun setRole(role: MpRole) {
        watchers.forEach { it.cancel() }
        _role.value = role
        watchers = when (role) {
            is MpRole.Guesting -> watchGuest(role)
            is MpRole.Hosting -> watchHost(role)
        }
    }

    private fun nameOf(id: Int?): String? = id?.let { i -> roster.value.firstOrNull { it.id == i }?.name ?: knownNames[i] }

    private fun watchGuest(role: MpRole.Guesting): List<Job> {
        val guest = role.session
        // Achado do usuário (27/11/2026): `SeatView.history` só vem preenchida de novo em algumas vistas (ver
        // SeatView.toSnapshot); sem guardar a última aqui, o histórico sumia das Informações do jogo no meio da partida.
        var lastHistory: List<com.gtranca.engine.model.RoundRecord> = emptyList()
        return listOf(
            scope.launch { guest.rules.collect { r -> if (r != null) _rules.value = r } },
            // §16.12 a sessão do jogador comum: grava ao entrar (mesa, assento, token) e a cada mudança do assento, do
            // token ou da última partida vista (§16.5: sem isto, reingressar depois de encerrar o app perdia a
            // contagem e o anfitrião reenviava uma tela de fim de partida já superada, achado em 01/12/2026).
            scope.launch {
                combine(guest.status, guest.roster, guest.roundOver) { st, list, _ -> st to list }.collect { (st, list) ->
                    val seat = list.firstOrNull { it.id == guest.playerId }?.seat
                    val token = guest.token
                    val inTable = st == GuestStatus.Lobby || st == GuestStatus.Playing || st == GuestStatus.Reconnecting
                    if (inTable && seat != null && token != null) saveSession(role.tableId, seat, token, guest.roundOverSeen)
                }
            },
            scope.launch {
                var was: GuestStatus? = null
                var staked = false
                guest.status.collect { status ->
                    val rules = guest.rules.value
                    when (status) {
                        GuestStatus.Playing -> {
                            // §16.13 quem estava na sala debita a aposta ao começar (quem entra no meio: StakeDebit).
                            // §16.5, §16.15 uma queda de verdade bem depois do Pronto passa por Reconnecting antes de
                            // Playing (nunca volta a Lobby): sem o staked aqui esse jogador entraria sem pagar a
                            // aposta; staked impede debitar de novo numa reconexão normal em jogo já começado.
                            if (!staked && (was == GuestStatus.Lobby || was == GuestStatus.Reconnecting) && rules != null) {
                                if (rules.stake > 0) coins.debit(rules.stake)
                                staked = true
                            }
                            if (was == GuestStatus.Reconnecting || was == GuestStatus.Resigned) _resigned.value = false
                        }
                        GuestStatus.Resigned -> _resigned.value = true
                        is GuestStatus.Called -> {
                            // §16.7 saldo menor que o débito: recusa sozinha (como no convite de §16.2).
                            val debit = status.offer.debit
                            if (debit > 0 && !coins.canAfford(debit)) {
                                _lowBalance.value = true
                                guest.answerCall(false, com.gtranca.net.RefusalReason.INSUFFICIENT_BALANCE)
                            }
                        }
                        is GuestStatus.Refused -> {
                            _end.value = MpEnd.Refused(status.message, status.reason)
                            // §16.12 token recusado ("A vaga foi preenchida."): a sessão não serve mais (a conexão substituída por
                            // outra do mesmo jogador não é fim da sessão).
                            if (status.message != com.gtranca.net.REPLACED_MESSAGE) forgetSession()
                        }
                        is GuestStatus.Failed -> {
                            log("join failed ${status.kind}")
                            _end.value = failureEnd(status.kind)
                        }
                        is GuestStatus.TableEnded -> if (_received.value == null) { _end.value = MpEnd.Ended(status.reason); forgetSession() }
                        GuestStatus.Closed -> if (_received.value == null) { _end.value = MpEnd.Closed; forgetSession() }
                        GuestStatus.TakingOver -> Unit
                        else -> Unit
                    }
                    was = status
                }
            },
            // §16.2 os robôs são sempre os escolhidos pelo anfitrião (nunca sorteados aqui), por assento.
            scope.launch { guest.robots.collect { if (it.isNotEmpty()) robots.value = it } },
            scope.launch { guest.photos.collect(::mergePhotos) },
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                guest.viewUpdates.collect { view ->
                    lastHistory = com.gtranca.game.resolveNetworkHistory(lastHistory, view.history)
                    guest.rules.value?.let { _feed.trySend(view.toSnapshot(it, 0, lastHistory)) }
                }
            },
            scope.launch { guest.notices.collect { onNotice(it) } },
            scope.launch {
                guest.stakeDebit.collect { amount -> if (amount != null && amount > 0) coins.debit(amount) }
            },
            scope.launch {
                guest.payout.collect { payout ->
                    if (payout != null) {
                        _received.value = payout.received
                        forgetSession() // §16.11 resultado e prêmio entregues: a sessão acabou
                        settle(payout.stake, payout.received, guest.view.value?.winner, guest.view.value?.side)
                    }
                }
            },
            scope.launch {
                guest.takeOver.filter { it != null }.first()
                takeOver(role)
            },
        )
    }

    private suspend fun onNotice(notice: TableNotice) {
        if (notice.kind == NoticeKind.REPLACED_BY_ROBOT && notice.seat != null && notice.persona != null) {
            robots.update { it + (notice.seat!!.index to notice.persona!!) }
        }
        if (notice.kind == NoticeKind.JOINED && notice.seat != null) robots.update { it - notice.seat!!.index }
        _notices.emit(MpNotice(notice.kind, nameOf(notice.playerId), notice.persona, notice.refusal, lobby = inLobby()))
    }

    /** Na escolha de posições (o jogo ainda não começou neste aparelho). */
    private fun inLobby(): Boolean = when (val role = _role.value) {
        is MpRole.Hosting -> role.host == null
        is MpRole.Guesting -> role.session.status.value.let { it == GuestStatus.Lobby || it == GuestStatus.Connecting }
        null -> false
    }

    /** Nomes de todos que já passaram pela sala (quem sai some da sala antes do aviso chegar à tela). */
    private val knownNames = java.util.concurrent.ConcurrentHashMap<Int, String>()

    /** §16.10 este convidado assume: solta a sessão de convidado e abre a mesa como anfitrião no mesmo transporte. */
    private suspend fun takeOver(role: MpRole.Guesting) {
        val guest = role.session
        val state = guest.takeOver.value ?: return
        val rules = guest.rules.value ?: return
        val id = guest.playerId
        val rank = guest.takeOverRank
        guest.release()
        val config = configOf(rules)
        val host = MultiplayerHost.takeOver(
            transport, role.tableId, rules, id, state, scope,
            hostPhoto = myPhoto,
            botFactory = botFactory?.invoke(config),
            computeDispatcher = computeDispatcher,
            provisionalRank = rank,
        )
        _tookOver.value = true
        setRole(MpRole.Hosting(host.hostSession, host))
        hostJob = scope.launch { runHost(host) }
    }

    private fun watchHost(role: MpRole.Hosting): List<Job> {
        val host = role.host ?: return listOf(
            scope.launch { diffRoster(role.session) },
            scope.launch { role.session.photos.collect(::mergePhotos) },
            // §16.2 avisos da escolha de posições (quem saiu, o robô que assumiu e o motivo).
            scope.launch { role.session.lobbyNotices.collect { onNotice(it) } },
            // §16.2 todos confirmaram: 2 s depois o jogo começa sozinho.
            scope.launch {
                val seats = role.session.gameStart.filter { it != null }.first()!!
                scope.launch { startHosted(role, seats.keys) }
            },
        )
        return listOf(
            scope.launch { host.robotPersonas.collect { robots.value = it } },
            // §16.12 o anfitrião grava só a sessão (volta como jogador comum com o token dele), nunca o estado do jogo.
            scope.launch {
                wasHost = true
                role.session.roster.collect { list ->
                    val seat = list.firstOrNull { it.id == role.session.hostId }?.seat ?: host.hostSeat
                    // §16.5 o anfitrião já sabe quantas partidas terminaram (vive o jogo direto, sem Hello nenhum): se
                    // for superado e voltar como convidado, o token salvo já evita o mesmo reenvio indevido.
                    saveSession(role.session.tableId, seat, role.session.hostToken, host.controller.currentMatch.history.size)
                }
            },
            scope.launch { role.session.photos.collect(::mergePhotos) },
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                host.controller.updatesOf(host.hostSeat).collect { _feed.trySend(it) }
            },
            scope.launch { diffRoster(role.session) },
            scope.launch {
                host.payouts.collect { payouts ->
                    if (payouts != null && !_resigned.value) {
                        val received = payouts[role.session.hostId] ?: 0
                        _received.value = received
                        forgetSession() // §16.11 resultado entregue: a sessão acabou
                        val view = host.controller.state.value
                        settle(host.config.stake, received, view.winner, view.viewerSide)
                    }
                }
            },
            // §16.10 outro anfitrião prevaleceu: este aparelho volta como convidado pelo token.
            scope.launch {
                host.superseded.first { it }
                stepDown(role.session, host)
            },
            // §16.11 entrega do resultado encerrada: a mesa fecha (quem está conectado segue nas suas telas).
            scope.launch {
                host.deliveryEnded.first { it }
                role.session.close()
            },
        )
    }

    /** Deixa de ser anfitri�o e volta como jogador comum pelo token (�16.10). Pode ser chamado de um vigia do papel. */
    private fun stepDown(session: HostSession, host: MultiplayerHost) {
        val guest = GuestSession(transport, name, photo = myPhoto)
        scope.launch {
            runCatching { guest.join(scope, session.tableId, token = session.hostToken, seat = host.hostSeat) }
                .onFailure { _end.value = MpEnd.Closed }
        }
        setRole(MpRole.Guesting(guest, session.tableId))
    }

    /** �16.10 o anfitri�o passa o cargo a [playerId] e segue jogando como jogador comum. Devolve se passou. */
    suspend fun passRole(playerId: Int): Boolean {
        val hosting = _role.value as? MpRole.Hosting ?: return false
        val host = hosting.host ?: return false
        host.handOver(playerId, resign = false) ?: return false
        stepDown(hosting.session, host)
        return true
    }

    /** �16.7 libera o assento de rob� [seat] para algu�m entrar (com aprova��o). */
    suspend fun openRobotSeat(seat: Seat) {
        ((_role.value as? MpRole.Hosting)?.host ?: return).openRobotSeat(seat)
    }

    /** O anfitrião não recebe avisos (é ele quem os envia): derivados da sala (§16.8). */
    private suspend fun diffRoster(session: HostSession) {
        var before: Map<Int, PlayerInfo> = session.roster.value.associateBy { it.id }
        session.roster.collect { list ->
            list.forEach { knownNames[it.id] = it.name }
            val now = list.associateBy { it.id }
            now.values.forEach { p ->
                val old = before[p.id]
                val kind = when {
                    old == null -> if (p.id != session.hostId && list.any { it.isHost } && rosterStarted(session)) NoticeKind.JOINED else null
                    old.resigned != p.resigned && p.resigned -> NoticeKind.RESIGNED
                    old.connected && !p.connected && !p.resigned -> NoticeKind.DISCONNECTED
                    !old.connected && p.connected -> NoticeKind.RECONNECTED
                    else -> null
                }
                if (kind != null && p.id != session.hostId) _notices.emit(MpNotice(kind, p.name))
            }
            before.values.filter { it.id !in now && it.id != session.hostId }.forEach { gone ->
                val persona = gone.seat?.let { robots.value[it.index] }
                if (rosterStarted(session)) _notices.emit(MpNotice(NoticeKind.REPLACED_BY_ROBOT, gone.name, persona))
            }
            before = now
        }
    }

    private fun rosterStarted(session: HostSession): Boolean = (_role.value as? MpRole.Hosting)?.host != null && session.roster.value.isNotEmpty()

    private suspend fun settle(stake: Int, received: Int, winner: Side?, mySide: Side?) {
        val rules = _rules.value ?: return
        val result = when {
            _resigned.value -> GameResult.RESIGNATION
            winner != null && winner == mySide -> GameResult.WIN
            else -> GameResult.LOSS
        }
        coins.settle(gameId(), rules, result, stake, received)
    }

    /** Roda o jogo do anfitrião; a passagem do cargo cancela o laço (normal). Outra falha fecha a mesa para este aparelho. */
    private suspend fun runHost(host: MultiplayerHost) {
        try {
            host.run()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // §16: sem isto, qualquer exceção no laço do jogo (GameController.run) fechava a mesa em silêncio — nem
            // o adb logcat mostrava pista alguma (achado numa investigação de regressão, 15/11/2026).
            log("runHost failed: ${describeError(e)}")
            _end.value = MpEnd.Closed
        }
    }

    /** Diagnóstico de uma exceção (§16): classe, mensagem e as primeiras linhas da pilha; nunca cartas nem tokens. */
    private fun describeError(e: Throwable): String {
        val trace = e.stackTrace.take(4).joinToString(" | ") { "${it.className}.${it.methodName}:${it.lineNumber}" }
        return "${e::class.qualifiedName}: ${e.message} [$trace]"
    }

    private fun gameId(): String = "mp-${_role.value?.tableId}-$myId"

    companion object {
        /** Espera técnica pelo prêmio de quem sai das telas antes de ele chegar (não é regra de §16.15). */
        const val PAYOUT_WAIT_MILLIS: Long = 30_000

        /** §16.12 quanto tempo "Continuar" procura a mesa antes de desistir. */
        const val REJOIN_TIMEOUT_MILLIS: Long = 30_000

        fun configOf(rules: TableRules): GameConfig =
            GameConfig(rules.mode, Difficulty.fromId(rules.difficulty), rules.targetScore, rules.rules, rules.stake, rules.skillBoosters)
    }
}
