package com.gtranca.online.lobby

import com.gtranca.online.contracts.AdminStatsDto
import com.gtranca.online.contracts.AdminTableSummary
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.EIGHT_ROBOTS_PROTOCOL_VERSION
import com.gtranca.online.contracts.MIN_ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.knownBy
import com.gtranca.online.contracts.knownRobots
import java.util.concurrent.ConcurrentHashMap
import com.gtranca.online.contracts.CreateMatchRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.LobbyLimits
import com.gtranca.online.contracts.Punicao
import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.SeatSpec
import com.gtranca.online.contracts.SeatView
import com.gtranca.online.contracts.TableId
import com.gtranca.online.contracts.TableListView
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableState
import com.gtranca.online.contracts.TableView
import com.gtranca.online.contracts.TempoDeJogada
import com.gtranca.online.contracts.Visibilidade
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.random.Random

/** §18.2: opcoes fixas de toda mesa do servidor. `"{}"` = perfil Classica (RuleSet padrao do motor). */
val SERVER_TABLE_RULES = TableRules(
    mode = TableMode.DUPLAS,
    rulesJson = "{}",
    targetScore = 1500,
    bet = 50,
    skillBoostersAllowed = true,
    tempoDeJogada = TempoDeJogada.QUINZE_MINUTOS,
    punicao = Punicao.PERDE_APOSTA,
    visibilidade = Visibilidade.PRIVADA,
    robotLevel = BotLevel.FACIL,
)

data class LobbyConfig(
    /** Mesa ABERTA cujos humanos ficaram sem atividade por isto volta a ser uma mesa aberta vazia. */
    val openTtlMs: Long = 30 * 60_000L,
    val closedRetentionMs: Long = 10 * 60_000L,
    val playingTtlMs: Long = 6 * 3_600_000L,
    /** §18.2: depois que o 1o jogador entra numa mesa, o servidor abre a proxima mesa passado este tempo. */
    val nextTableDelayMs: Long = 5 * 60_000L,
    val serverRules: TableRules = SERVER_TABLE_RULES,
)

/**
 * Mesas do pool do servidor (§18.2, §18.4) e mesas criadas por jogadores (§18.2, 09/12/2026, [createTable]). O
 * servidor mantem sempre uma mesa do pool aberta, abre a proxima 5 min depois que o 1o jogador entra nela (antecipado
 * quando nao sobra mesa com lugar) e nunca guarda mais de uma aberta vazia; o anfitriao e o 1o a entrar. Entregar a
 * mesa e a sucessao seguem a ordem de entrada (§16.10), nas duas origens de mesa.
 *
 * As decisoes do conjunto de mesas usam uma trava unica (`lock`): o lobby roda com uma replica so. SALDO: sem
 * economy-service, a aposta NAO e verificada ao entrar; [ErrorCode.SALDO_INSUFICIENTE] nunca e devolvido.
 */
class LobbyService(
    private val store: TableStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
    private val config: LobbyConfig = LobbyConfig(),
    /** Versao da foto do convidado (§18.2), para o caminho da foto em cada lugar. */
    private val photoVersion: (String) -> Int? = { null },
) {
    private val lock = Any()

    private fun Table.toView() = toView(photoVersion)

    /**
     * §18.8: quem usou por ultimo um app que so conhece os robos originais. So em memoria: depois de um reinicio, o
     * proximo pedido de cada um (a sala consulta a cada poucos segundos) refaz a lista.
     */
    private val olderApps = ConcurrentHashMap.newKeySet<String>()

    /** Cada pedido autenticado informa a versao do app de quem o fez. */
    fun seenVersion(guestId: String, version: Int) {
        if (version >= EIGHT_ROBOTS_PROTOCOL_VERSION) olderApps.remove(guestId) else olderApps.add(guestId)
    }

    /** §18.8: a menor versao entre os humanos sentados: os robos da mesa precisam existir nela. */
    private fun Table.robotsVersion(): Int =
        if (humanIds().any { it in olderApps }) MIN_ONLINE_PROTOCOL_VERSION else ONLINE_PROTOCOL_VERSION

    /** Antes do jogo, troca os robos que alguem da mesa nao conhece; durante o inicio e em jogo a mesa nao muda. */
    private fun Table.withKnownRobots(): Table {
        if (state != TableState.ABERTA || starting) return this
        val current = seats.map { (it as? Seat.Robo)?.profile }
        val known = current.knownRobots(robotsVersion())
        if (known == current) return this
        return copy(seats = seats.mapIndexed { i, s -> if (s is Seat.Robo) s.copy(profile = known[i]!!) else s })
    }

    /** Quando abrir a proxima mesa por tempo (`null` = sem contagem). */
    private var nextOpenAt: Long? = null

    /**
     * §18.7: o instante (relogio do servidor) de cada partida encerrada, para contar "na ultima hora" no Painel.
     * So em memoria (zera ao reiniciar o pod; nos primeiros 60 min depois de um reinicio o numero fica menor que o
     * real) - preferido a inventar uma contagem a partir das mesas ENCERRADA, que somem do [store] poucos minutos
     * depois (ver [LobbyConfig.closedRetentionMs]) e teriam o id reaproveitado.
     */
    private val matchEndedTimestamps = ConcurrentLinkedDeque<Long>()

    /**
     * §18.2 (09/12/2026): o jogador cria a propria mesa, com as proprias [TableRules]. O anfitriao (quem chama)
     * senta no lugar 0; os demais ficam [Seat.Vago]. Mesa aditiva ao pool do servidor (ver [openServerTable]):
     * nasce [Table.openedByServer] = false, entao nunca fica ABERTA e vazia (ver [vacate]/[sweep]) e nao entra
     * no calculo de "mais de uma mesa aberta vazia" nem precisa disso, ja que isso nunca acontece com ela.
     *
     * Sem limite de quantas mesas abertas um mesmo jogador pode criar ao mesmo tempo (achado registrado em
     * `docs/seguranca-pendencias.md`, 09/12/2026): nao pedido nesta etapa.
     */
    fun createTable(host: Guest, rules: TableRules): TableView = synchronized(lock) {
        validateRules(rules)
        maintainLocked()
        val now = clock()
        val seats = List(rules.mode.seats) { i -> if (i == 0) Seat.Humano(host.id, host.name) else Seat.Vago }
        val name = friendlyName()
        repeat(MAX_ID_ATTEMPTS) {
            val table = Table(
                TableId.generate(random), host, rules, seats, TableState.ABERTA, now,
                createdMs = now, name = name, entryOrder = listOf(host.id), openedByServer = false,
            )
            if (store.insert(table)) return@synchronized table.toView()
        }
        error("nao foi possivel gerar o id da mesa")
    }

    /** §18.2: limites compartilhados com o app ([LobbyLimits]); so visibilidade PRIVADA e aceita nesta fase. */
    private fun validateRules(rules: TableRules) {
        if (rules.targetScore < 1 || rules.targetScore > LobbyLimits.MAX_TARGET_SCORE) {
            lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Pontuação-alvo inválida.", 400)
        }
        if (rules.bet < 0 || rules.bet > LobbyLimits.MAX_BET) {
            lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Aposta inválida.", 400)
        }
        if (rules.rulesJson.length > LobbyLimits.MAX_RULES_JSON) {
            lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Regras grandes demais.", 400)
        }
        if (rules.visibilidade != Visibilidade.PRIVADA) {
            lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Nesta versão só mesas privadas são aceitas.", 400)
        }
    }

    /** Lista (§18.2): abertas primeiro, depois em jogo; encerradas nao aparecem. */
    fun list(onlinePlayers: Int): TableListView = synchronized(lock) {
        maintainLocked()
        val tables = store.all()
            .filter { it.state != TableState.ENCERRADA }
            .sortedWith(compareBy<Table> { if (it.state == TableState.ABERTA) 0 else 1 }.thenBy { it.createdMs }.thenBy { it.id })
        TableListView(onlinePlayers, tables.map { it.toView() })
    }

    /** Humanos conectados nas mesas em jogo (segundo o game-service). */
    fun connectedInGame(): Set<String> = synchronized(lock) {
        store.all().filter { it.state == TableState.EM_JOGO }.flatMap { it.connected - it.abandoned }.toSet()
    }

    /** Roda os prazos (abrir a proxima mesa, limpar mesas velhas). Chamado periodicamente pelo servidor. */
    fun maintain() = synchronized(lock) { maintainLocked() }

    /** Consulta; quem esta sentado renova a atividade da mesa aberta. */
    fun get(guest: Guest, rawId: String): TableView = synchronized(lock) {
        maintainLocked()
        val table = store.update(idOf(rawId)) { t ->
            if (t.state == TableState.ABERTA && t.seatOf(guest.id) >= 0) t.touched(clock()) else t
        } ?: missing()
        table.toView()
    }

    fun join(guest: Guest, rawId: String, seat: Int?): TableView = mutate(rawId) { t ->
        requireOpen(t)
        if (t.seatOf(guest.id) >= 0) return@mutate t // idempotente
        val elsewhere = store.all().firstOrNull { it.id != t.id && it.state == TableState.ABERTA && it.seatOf(guest.id) >= 0 }
        if (elsewhere != null) {
            lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Você já está na mesa ${elsewhere.id}. Saia dela antes.", 409)
        }
        val target = if (seat != null) {
            checkSeat(t, seat)
            seat
        } else {
            t.seats.indexOfFirst { it is Seat.Vago }
        }
        if (target < 0) lobbyError(ErrorCode.MESA_CHEIA, "A mesa está cheia.", 409)
        if (t.seats[target] !is Seat.Vago) lobbyError(ErrorCode.MESA_CHEIA, "Esse lugar já está ocupado.", 409)
        val first = t.humans() == 0
        if (first && nextOpenAt == null) nextOpenAt = clock() + config.nextTableDelayMs // §18.2: conta 5 min
        t.withSeat(target, Seat.Humano(guest.id, guest.name)).copy(
            host = if (first) guest else t.host,
            entryOrder = t.entryOrder + guest.id,
        )
    }

    /** Trocar de lugar antes do jogo (§18.2): só para um lugar VAGO; o primeiro pedido vence. Anfitrião não muda. */
    fun move(guest: Guest, rawId: String, seat: Int): TableView = mutate(rawId) { t ->
        requireOpen(t)
        val from = t.seatOf(guest.id)
        if (from < 0) lobbyError(ErrorCode.LUGAR_INVALIDO, "Você não está nesta mesa.", 409)
        checkSeat(t, seat)
        if (from == seat) return@mutate t
        if (t.seats[seat] !is Seat.Vago) lobbyError(ErrorCode.MESA_CHEIA, "Esse lugar já está ocupado.", 409)
        val me = t.seats[from]
        t.withSeat(from, Seat.Vago).withSeat(seat, me)
    }

    /** Sair antes do jogo; o anfitriao tambem pode (o cargo passa ao proximo pela ordem de entrada, §18.2). */
    fun leave(guest: Guest, rawId: String): TableView = mutate(rawId) { t ->
        requireOpen(t)
        val idx = t.seatOf(guest.id)
        if (idx < 0) t else t.vacate(idx)
    }

    /**
     * §18.1 "Excluir a conta": tira a conta das mesas abertas, e os convites dela. Recusa, sem mexer em nada, se ela esta
     * jogando. Quem ja desistiu nao conta: o robo segue no lugar.
     */
    fun releaseAccount(accountId: String) = synchronized(lock) {
        maintainLocked()
        val live = store.all().filter { it.state != TableState.ENCERRADA }
        if (live.any { it.seatOf(accountId) >= 0 && accountId !in it.abandoned && (it.starting || it.state == TableState.EM_JOGO) }) {
            lobbyError(ErrorCode.MESA_JA_INICIADA, "Você está num jogo em andamento. Termine ou desista dele antes de excluir a conta.", 409)
        }
        live.filter { it.state == TableState.ABERTA }.forEach { open ->
            store.update(open.id) { t ->
                val idx = t.seatOf(accountId)
                val left = if (idx >= 0) t.vacate(idx).touched(clock()) else t
                left.copy(invites = left.invites.filter { it.toAccountId != accountId && it.fromAccountId != accountId })
            }
        }
        maintainLocked()
    }

    fun removeHuman(guest: Guest, rawId: String, seat: Int): TableView = mutate(rawId) { t ->
        requireHost(t, guest)
        requireOpen(t)
        checkSeat(t, seat)
        val s = t.seats[seat]
        if (s is Seat.Robo) return@mutate t.withSeat(seat, Seat.Vago) // robo sorteado (3.23)
        if (s !is Seat.Humano || s.guestId == guest.id) {
            lobbyError(ErrorCode.LUGAR_INVALIDO, "Esse lugar não tem um jogador para remover.", 409)
        }
        t.vacate(seat)
    }

    /**
     * Sortear robos (§18.2, telas-app 3.23, igual a Selecao 3.3): so o anfitriao, antes do jogo; cada lugar VAGO recebe um
     * robo de personagem diferente dos ja sentados, no nivel da mesa. Sem lugar vago, nada muda (idempotente).
     */
    fun fillRobots(guest: Guest, rawId: String): TableView = mutate(rawId) { t ->
        requireHost(t, guest)
        requireOpen(t)
        t.fillVacant()
    }

    /**
     * Trocar dois lugares (§18.2, telas-app 3.23): so o anfitriao, antes do jogo; qualquer conteudo (humano, robo, VAGO).
     * O anfitriao continua o mesmo; a ordem de entrada nao muda.
     */
    fun swapSeats(guest: Guest, rawId: String, from: Int, to: Int): TableView = mutate(rawId) { t ->
        requireHost(t, guest)
        requireOpen(t)
        checkSeat(t, from)
        checkSeat(t, to)
        if (from == to) return@mutate t
        val a = t.seats[from]
        t.withSeat(from, t.seats[to]).withSeat(to, a)
    }

    /**
     * Colocar um robo ESPECIFICO, ainda nao sentado, num lugar VAGO (§18.2, telas-app 3.23, pedido 20/12/2026): so
     * o anfitriao, antes do jogo; ao contrario de [fillRobots] (sorteio cego), aqui o personagem e escolhido -
     * mantem o sorteio para quem nao se importa e permite trocar um ja sorteado por outro que nao veio nele.
     */
    fun placeRobot(guest: Guest, rawId: String, seat: Int, profile: BotProfile): TableView = mutate(rawId) { t ->
        requireHost(t, guest)
        requireOpen(t)
        checkSeat(t, seat)
        if (t.seats[seat] !is Seat.Vago) lobbyError(ErrorCode.MESA_CHEIA, "Esse lugar já está ocupado.", 409)
        if (t.seats.any { it is Seat.Robo && it.profile == profile }) {
            lobbyError(ErrorCode.LUGAR_INVALIDO, "Esse robô já está sentado nesta mesa.", 409)
        }
        if (!profile.knownBy(t.robotsVersion())) {
            lobbyError(ErrorCode.ROBO_INDISPONIVEL, "Alguém nesta mesa usa uma versão antiga do app, sem esse robô. Escolha Bolt, Domino, Turbo ou Zen.", 409)
        }
        t.withSeat(seat, Seat.Robo(profile, t.rules.robotLevel))
    }

    /**
     * §18.9: convida a conta [toAccountId] para o lugar [seat], que precisa estar VAGO agora. So quem esta
     * sentado na mesa pode convidar (nao precisa ser o anfitriao). A amizade entre [guest] e [toAccountId] e
     * conferida por quem chama (este servico so sabe de mesas e lugares, nunca do grafo de amigos).
     */
    fun sendInvite(guest: Guest, rawId: String, seat: Int, toAccountId: String, toName: String): TableView = mutate(rawId) { t ->
        requireOpen(t)
        if (t.seatOf(guest.id) < 0) lobbyError(ErrorCode.SEM_PERMISSAO, "Você precisa estar sentado nesta mesa para convidar.", 403)
        checkSeat(t, seat)
        if (t.seats[seat] !is Seat.Vago) lobbyError(ErrorCode.MESA_CHEIA, "Esse lugar já está ocupado.", 409)
        t.copy(invites = t.invites + TableInvite(randomInviteId(), seat, toAccountId, guest.id, guest.name, clock()))
    }

    /** §18.9: convites pendentes de [accountId] (mesa ABERTA e com o lugar AINDA vago): mesa, nome e o convite. */
    fun pendingInvites(accountId: String): List<Pair<Table, TableInvite>> = synchronized(lock) {
        maintainLocked()
        store.all()
            .filter { it.state == TableState.ABERTA }
            .flatMap { t -> t.invites.filter { it.toAccountId == accountId && t.seats[it.seat] is Seat.Vago }.map { t to it } }
    }

    /**
     * §18.9: aceita um convite entrando pela MESMA rota/regra de corrida de [join] (§18.2) - quem chega primeiro ao
     * servidor vence; se o lugar ja foi ocupado por outra via, [join] lanca o mesmo erro de sempre.
     */
    fun acceptInvite(guest: Guest, inviteId: String): TableView {
        val found = synchronized(lock) {
            maintainLocked()
            store.all().asSequence()
                .flatMap { t -> t.invites.asSequence().filter { it.id == inviteId }.map { t.id to it } }
                .firstOrNull()
        } ?: lobbyError(ErrorCode.MESA_INEXISTENTE, "Convite não encontrado.", 404)
        val (tableId, invite) = found
        if (invite.toAccountId != guest.id) lobbyError(ErrorCode.SEM_PERMISSAO, "Esse convite não é seu.", 403)
        return join(guest, tableId, invite.seat)
    }

    /** §18.9 "Bloquear": apaga os convites de mesa entre as duas contas. */
    fun dropInvitesBetween(a: String, b: String) = synchronized(lock) {
        fun TableInvite.between() = (fromAccountId == a && toAccountId == b) || (fromAccountId == b && toAccountId == a)
        store.all().filter { t -> t.invites.any { it.between() } }
            .forEach { open -> store.update(open.id) { t -> t.copy(invites = t.invites.filterNot { it.between() }) } }
        Unit
    }

    private fun randomInviteId(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** Entregar a mesa (§18.2, §16.10): so o anfitriao, a um humano da mesa que esteja conectado. */
    fun passHost(guest: Guest, rawId: String, seat: Int): TableView = mutate(rawId) { t ->
        requireHost(t, guest)
        if (t.starting) lobbyError(ErrorCode.MESA_JA_INICIADA, "O jogo desta mesa está começando.", 409)
        if (t.state == TableState.ENCERRADA) lobbyError(ErrorCode.MESA_INEXISTENTE, "Esta mesa foi encerrada.", 404)
        checkSeat(t, seat)
        val s = t.seats[seat]
        if (s !is Seat.Humano || s.guestId == guest.id || s.guestId in t.abandoned) {
            lobbyError(ErrorCode.LUGAR_INVALIDO, "Escolha outro jogador da mesa.", 409)
        }
        if (!t.isConnected(s.guestId)) lobbyError(ErrorCode.LUGAR_INVALIDO, "Esse jogador não está conectado.", 409)
        t.copy(host = Guest(s.guestId, s.name))
    }

    /**
     * Passagem ao game-service (§18.3), em 3 tempos para NAO segurar a trava durante a chamada HTTP: [beginStart] valida,
     * poe robos nos lugares vagos (§18.2: o anfitriao inicia quando quiser) e marca `starting` (nada mais muda); o
     * chamador pede a partida; [commitStart] muda para EM_JOGO ou [abortStart] desfaz os robos e desmarca.
     */
    fun beginStart(guest: Guest, rawId: String): CreateMatchRequest {
        var plan: CreateMatchRequest? = null
        mutate(rawId) { t ->
            requireHost(t, guest)
            requireOpen(t)
            val filled = t.seats.indices.filter { t.seats[it] is Seat.Vago }.toSet()
            val seats = t.fillVacant().seats
            plan = CreateMatchRequest(
                tableId = t.id,
                rules = t.rules,
                seats = seats.map { s ->
                    when (s) {
                        is Seat.Humano -> SeatSpec.Human(s.guestId, s.name)
                        is Seat.Robo -> SeatSpec.Robot(s.profile, s.level)
                        Seat.Vago -> error("lugar vago depois de preencher")
                    }
                },
            )
            t.copy(seats = seats, starting = true, robotFilled = filled)
        }
        return plan!!
    }

    fun commitStart(rawId: String): TableView = mutate(rawId) { t ->
        if (t.starting) t.copy(state = TableState.EM_JOGO, starting = false, robotFilled = emptySet(), connected = t.humanIds()) else t
    }

    fun abortStart(rawId: String): TableView = mutate(rawId) { t ->
        if (!t.starting) return@mutate t
        t.copy(
            seats = t.seats.mapIndexed { i, s -> if (i in t.robotFilled) Seat.Vago else s },
            starting = false,
            robotFilled = emptySet(),
        )
    }

    /**
     * O game-service informa quem esta conectado e quem abandonou (§18.4). Se o anfitriao nao esta mais conectado (caiu,
     * desistiu), o cargo passa ao proximo humano conectado pela ordem de entrada, nunca a um robo (§18.2); sem ninguem,
     * a mesa fica sem anfitriao ate alguem poder assumir.
     *
     * [replacements] (achado 19/11/2026): por guestId abandonado, o robo que assumiu o assento dele — sem isso a
     * listagem de mesas (`seats`) continuava mostrando o nome de quem desistiu/caiu para sempre, mesmo com um robo
     * jogando de verdade no lugar (o jogo em si, no game-service, ja trocava certo; so a vitrine do lobby ficava presa).
     */
    fun presence(rawId: String, connected: Set<String>, abandoned: Set<String>, replacements: Map<String, SeatSpec.Robot> = emptyMap()): TableView =
        mutate(rawId) { t ->
            if (t.state != TableState.EM_JOGO) return@mutate t
            val seats = if (replacements.isEmpty()) {
                t.seats
            } else {
                t.seats.map { seat ->
                    val robot = (seat as? Seat.Humano)?.let { replacements[it.guestId] }
                    if (robot != null) Seat.Robo(robot.profile, robot.level) else seat
                }
            }
            t.copy(seats = seats, connected = connected, abandoned = t.abandoned + abandoned).reelectHost()
        }

    /** Antes de encerrar: so o anfitriao, e so com o jogo em andamento (§18.2). `true` = avisar o game-service antes. */
    fun closeNeedsGame(guest: Guest, rawId: String): Boolean = synchronized(lock) {
        maintainLocked()
        val t = store.find(idOf(rawId)) ?: missing()
        requireHost(t, guest)
        requireCanClose(t)
        t.state == TableState.EM_JOGO
    }

    /**
     * O game-service avisa que o jogo terminou ou foi encerrado (§18.4): a mesa EM_JOGO vira ENCERRADA. Idempotente; mesa
     * ABERTA nao e tocada (um aviso atrasado de outro jogo nao a fecha).
     */
    fun matchEnded(rawId: String): TableView {
        var wasInGame = false
        val view = mutate(rawId) { t ->
            if (t.state == TableState.EM_JOGO) {
                wasInGame = true
                t.copy(state = TableState.ENCERRADA)
            } else {
                t
            }
        }
        recordMatchEndedIfJustNow(wasInGame, view)
        return view
    }

    /**
     * §18.7: registra o fim de UMA partida, so quando [mutate] de fato terminou (nunca dentro da transformacao
     * que o [TableStore] pode tentar de novo/perder no meio, ver [PersistentTableStore.update]): gravar o
     * instante ANTES de [persistence] confirmar criaria uma conta dupla se o game-service reenviar o aviso
     * depois de um erro de rede/banco (o estado em memoria so muda se a gravacao deu certo, entao o proximo
     * [wasInGame] so fica `true` de novo se esta chamada nao tiver realmente concluido a transicao).
     */
    private fun recordMatchEndedIfJustNow(wasInGame: Boolean, view: TableView) {
        if (wasInGame && view.state == TableState.ENCERRADA) matchEndedTimestamps.addLast(clock())
    }

    /** §18.7: numeros do Painel do console de gerenciamento. [onlinePlayers] vem de fora (depende do [GuestRegistry]). */
    fun stats(onlinePlayers: Int): AdminStatsDto = synchronized(lock) {
        val all = store.all()
        AdminStatsDto(
            playersOnline = onlinePlayers,
            tablesOpen = all.count { it.state == TableState.ABERTA },
            tablesInGame = all.count { it.state == TableState.EM_JOGO },
            matchesEndedLastHour = matchesEndedLastHour(),
        )
    }

    private fun matchesEndedLastHour(): Int {
        val cutoff = clock() - 3_600_000L
        while (true) {
            val head = matchEndedTimestamps.peekFirst() ?: break
            if (head < cutoff) matchEndedTimestamps.pollFirst() else break
        }
        return matchEndedTimestamps.size
    }

    /**
     * §18.7: mesas onde [accountId] esta sentado AGORA (nao e historico: uma mesa ENCERRADA some do [store] poucos
     * minutos depois, ver [LobbyConfig.closedRetentionMs]). So leitura: nunca chama [maintainLocked] (que pode
     * abrir/fechar mesas) para uma consulta do console nao ter efeito colateral nenhum.
     */
    fun currentTablesOf(accountId: String): List<AdminTableSummary> = synchronized(lock) {
        store.all().filter { it.seatOf(accountId) >= 0 }.map { AdminTableSummary(it.id, it.name, it.state, it.lastActivityMs) }
    }

    /** §18.14: os dois estao (ou estavam, na mesa que acabou de encerrar) sentados na mesma mesa. */
    fun sharesTable(a: String, b: String): Boolean = synchronized(lock) { store.all().any { it.seatOf(a) >= 0 && it.seatOf(b) >= 0 } }

    /** §18.14 "apagar o nome": vale ja nas mesas que nao encerraram. */
    fun renameSeats(guestId: String, name: String) = synchronized(lock) {
        store.all().filter { it.state != TableState.ENCERRADA && it.seatOf(guestId) >= 0 }.forEach { open ->
            store.update(open.id) { t -> t.copy(seats = t.seats.map { if (it is Seat.Humano && it.guestId == guestId) it.copy(name = name) else it }) }
        }
    }

    /**
     * §18.7: mesas para o console de gerenciamento, em QUALQUER estado (ao contrario de [list], que nunca mostra
     * ENCERRADA — aqui o operador pode ver uma mesa recem-encerrada para investigar). So leitura: nunca chama
     * [maintainLocked] (uma consulta do console nao pode abrir nem fechar mesa). Mais recente primeiro dentro de
     * cada estado; ABERTA e EM_JOGO antes de ENCERRADA. @return (total sem paginar, a pagina pedida).
     */
    fun adminTables(limit: Int, offset: Int): Pair<Int, List<TableView>> = synchronized(lock) {
        val all = store.all().sortedWith(
            compareBy<Table> { stateOrder(it.state) }.thenByDescending { it.lastActivityMs }.thenBy { it.id },
        )
        val page = all.drop(offset.coerceAtLeast(0)).take(limit.coerceIn(1, ADMIN_TABLES_MAX_LIMIT)).map { it.toView() }
        all.size to page
    }

    private fun stateOrder(state: TableState) = when (state) {
        TableState.ABERTA -> 0
        TableState.EM_JOGO -> 1
        TableState.ENCERRADA -> 2
    }

    /** §18.7: a mesa, em qualquer estado (404 tipado se nao existe). So leitura. */
    fun adminTable(rawId: String): TableView = synchronized(lock) {
        (store.find(idOf(rawId)) ?: missing()).toView()
    }

    /**
     * §18.7 "Encerrar mesa travada": o operador encerra a mesa, idempotente (ENCERRADA fica como esta), em
     * qualquer estado. Mesa EM_JOGO: o CHAMADOR ja avisou o game-service ANTES de chamar isto
     * ([GameGateway.closeByOperator], §18.4 decisao de 03/11/2026 - ninguem e punido, a aposta de todos os
     * humanos volta); aqui so se reflete o estado no lobby, exatamente como o DELETE do anfitriao faz com
     * [close] depois de [GameGateway.closeMatch]. Conta para [recordMatchEndedIfJustNow] como as demais.
     */
    fun adminClose(rawId: String): TableView {
        var wasInGame = false
        val view = mutate(rawId) { t ->
            if (t.state == TableState.EM_JOGO) wasInGame = true
            if (t.state == TableState.ENCERRADA) t else t.copy(state = TableState.ENCERRADA, starting = false)
        }
        recordMatchEndedIfJustNow(wasInGame, view)
        return view
    }

    fun close(guest: Guest, rawId: String): TableView {
        var wasInGame = false
        val view = mutate(rawId) { t ->
            requireHost(t, guest)
            if (t.state == TableState.ENCERRADA) return@mutate t
            requireCanClose(t)
            wasInGame = true // so chega aqui com EM_JOGO (ABERTA cai em requireCanClose, ENCERRADA no return@mutate acima)
            t.copy(state = TableState.ENCERRADA)
        }
        recordMatchEndedIfJustNow(wasInGame, view)
        return view
    }

    // ------------------------------------------------------------------------------------------ conjunto de mesas

    private fun maintainLocked() {
        sweep()
        val now = clock()
        val open = store.all().filter { it.state == TableState.ABERTA }
        val withRoom = open.any { !it.starting && it.seats.any { s -> s is Seat.Vago } }
        if (!withRoom) {
            // §18.2: lotou sem outra com lugar: a contagem em curso termina e a mesa abre ja (nunca duas).
            nextOpenAt = null
            openServerTable(now)
            return
        }
        val due = nextOpenAt ?: return
        if (now >= due) {
            nextOpenAt = null
            if (open.none { it.humans() == 0 }) openServerTable(now) // nunca mais de uma aberta vazia
        }
    }

    private fun openServerTable(now: Long) {
        val seats = List(config.serverRules.mode.seats) { Seat.Vago }
        val name = friendlyName()
        repeat(MAX_ID_ATTEMPTS) {
            val table = Table(
                TableId.generate(random), null, config.serverRules, seats, TableState.ABERTA, now,
                createdMs = now, name = name, openedByServer = true,
            )
            if (store.insert(table)) return
        }
        error("nao foi possivel gerar o id da mesa")
    }

    /** §18.2: nome sorteado entre os que nenhuma mesa existente usa; esgotados, o nome ganha um número. */
    private fun friendlyName(): String {
        val used = store.all().map { it.name }.toSet()
        val free = TABLE_NAMES.map { "Mesa $it" }.filter { it !in used }
        if (free.isNotEmpty()) return free.random(random)
        var n = 2
        while (true) {
            val candidate = "Mesa ${TABLE_NAMES.random(random)} $n"
            if (candidate !in used) return candidate
            n++
        }
    }

    private fun sweep() {
        val now = clock()
        store.removeIf { t ->
            val idle = now - t.lastActivityMs
            when (t.state) {
                TableState.ABERTA -> false
                TableState.ENCERRADA -> idle > config.closedRetentionMs
                TableState.EM_JOGO -> idle > config.playingTtlMs
            }
        }
        // Sala abandonada (ninguem consulta ha muito tempo): mesa do servidor volta a ser aberta vazia (reciclavel);
        // mesa de jogador (§18.2, 09/12/2026) se encerra, pois nunca reciclamos a mesa de um jogador especifico.
        store.all().filter { it.state == TableState.ABERTA && !it.starting && it.humans() > 0 && now - it.lastActivityMs > config.openTtlMs }
            .forEach { stale ->
                store.update(stale.id) {
                    if (it.openedByServer) {
                        it.copy(seats = it.seats.map { Seat.Vago }, host = null, entryOrder = emptyList())
                    } else {
                        it.copy(state = TableState.ENCERRADA, starting = false)
                    }
                }
            }
        // So mesa do servidor fica ABERTA e vazia (ver [Table.vacate]); sobra no maximo uma.
        val empties = store.all().filter { it.state == TableState.ABERTA && it.humans() == 0 }.sortedBy { it.createdMs }
        if (empties.size > 1) {
            val extra = empties.drop(1).map { it.id }.toSet()
            store.removeIf { it.id in extra }
        }
    }

    private fun mutate(rawId: String, f: (Table) -> Table): TableView = synchronized(lock) {
        maintainLocked()
        val table = store.update(idOf(rawId)) { t ->
            val next = f(t).withKnownRobots()
            if (next === t) t else next.touched(clock())
        } ?: missing()
        maintainLocked()
        (store.find(table.id) ?: table).toView()
    }

    // ------------------------------------------------------------------------------------------ apoio

    private fun Table.humans() = seats.count { it is Seat.Humano }

    private fun Table.humanIds() = seats.filterIsInstance<Seat.Humano>().map { it.guestId }.toSet()

    /** Antes do jogo todo sentado conta como conectado (a sala consulta o lobby); em jogo vale o que o game-service diz. */
    private fun Table.isConnected(guestId: String) = state != TableState.EM_JOGO || guestId in connected

    /**
     * Libera o lugar antes do jogo; se era o anfitriao, o cargo passa ao proximo pela ordem de entrada. Ficando sem
     * nenhum humano: mesa do servidor volta vazia (reciclavel pelo pool, 3.23: os robos sorteados antes do jogo
     * saem junto); mesa de jogador (§18.2, 09/12/2026) se ENCERRA sozinha, sem ninguem precisar confirmar nada -
     * nunca existe uma mesa de jogador ABERTA e vazia. Convites pendentes caem nos dois casos (§18.9): nao faz
     * sentido um convite antigo apontar pra uma mesa esvaziada/encerrada.
     */
    private fun Table.vacate(idx: Int): Table {
        val gone = (seats[idx] as Seat.Humano).guestId
        val left = withSeat(idx, Seat.Vago)
        val emptied = left.state == TableState.ABERTA && left.seats.none { it is Seat.Humano }
        val cleared = when {
            !emptied -> left
            openedByServer -> left.copy(seats = left.seats.map { Seat.Vago }, invites = emptyList())
            else -> left.copy(state = TableState.ENCERRADA, invites = emptyList())
        }
        return cleared.copy(entryOrder = entryOrder - gone).reelectHost()
    }

    /** Robos nos lugares VAGO, com personagens diferentes dos robos ja sentados (§14.5, 3.23). */
    private fun Table.fillVacant(): Table {
        val used = seats.filterIsInstance<Seat.Robo>().map { it.profile }.toSet()
        val version = robotsVersion()
        val known = BotProfile.entries.filter { it.knownBy(version) }
        val profiles = (known.filter { it !in used }.shuffled(random) + known.shuffled(random)).iterator()
        return copy(seats = seats.map { s -> if (s is Seat.Vago) Seat.Robo(profiles.next(), rules.robotLevel) else s })
    }

    private fun Table.reelectHost(): Table {
        val current = host
        if (current != null && seatOf(current.id) >= 0 && current.id !in abandoned && isConnected(current.id)) return this
        val next = entryOrder.firstOrNull { id -> seatOf(id) >= 0 && id !in abandoned && isConnected(id) }
        val seat = next?.let { seats[seatOf(it)] as Seat.Humano }
        return copy(host = seat?.let { Guest(it.guestId, it.name) })
    }

    private fun idOf(raw: String): String = TableId.normalize(raw) ?: missing()

    private fun missing(): Nothing = lobbyError(ErrorCode.MESA_INEXISTENTE, "Mesa não encontrada.", 404)

    private fun requireHost(t: Table, g: Guest) {
        if (t.host?.id != g.id) lobbyError(ErrorCode.SEM_PERMISSAO, "Só o anfitrião pode fazer isso.", 403)
    }

    private fun requireCanClose(t: Table) {
        if (t.starting) lobbyError(ErrorCode.MESA_JA_INICIADA, "O jogo desta mesa está começando.", 409)
        if (t.state == TableState.ABERTA) {
            lobbyError(ErrorCode.SEM_PERMISSAO, "A mesa do servidor não pode ser encerrada antes do jogo.", 403)
        }
    }

    private fun requireOpen(t: Table) {
        if (t.starting) lobbyError(ErrorCode.MESA_JA_INICIADA, "O jogo desta mesa está começando.", 409)
        when (t.state) {
            TableState.ABERTA -> Unit
            TableState.EM_JOGO -> lobbyError(ErrorCode.MESA_JA_INICIADA, "O jogo desta mesa já começou.", 409)
            TableState.ENCERRADA -> lobbyError(ErrorCode.MESA_INEXISTENTE, "Esta mesa foi encerrada.", 404)
        }
    }

    private fun checkSeat(t: Table, seat: Int) {
        if (seat !in t.seats.indices) lobbyError(ErrorCode.LUGAR_INVALIDO, "Lugar inexistente nesta mesa.", 400)
    }

    /** §18.9: ao trocar o ocupante de um lugar, qualquer convite pendente PARA ESSE lugar deixa de valer. */
    private fun Table.withSeat(i: Int, s: Seat) =
        copy(seats = seats.toMutableList().also { it[i] = s }, invites = invites.filterNot { it.seat == i })

    companion object {
        private const val MAX_ID_ATTEMPTS = 50

        /** §18.7: paginacao de GET /internal/admin/tables (mesmo teto de GET /internal/admin/accounts). */
        const val ADMIN_TABLES_MAX_LIMIT = 100

        /** Praias do Brasil, com as mais conhecidas de Florianópolis (§18.2). */
        val TABLE_NAMES = listOf(
            // Florianópolis
            "Joaquina", "Campeche", "Jurerê", "Mole", "Ingleses", "Canasvieiras", "Barra da Lagoa", "Lagoinha do Leste",
            "Santinho", "Brava", "Armação", "Daniela", "Moçambique", "Pântano do Sul", "Matadeiro", "Galheta",
            // outras praias do Brasil
            "Ipanema", "Copacabana", "Jericoacoara", "Porto de Galinhas", "Trancoso", "Maragogi", "Pipa", "Canoa Quebrada",
            "Itacaré", "Caraíva", "Garopaba", "Geribá", "Lopes Mendes", "Praia do Forte",
        )
    }
}

fun Table.toView(photoVersion: (String) -> Int? = { null }) = TableView(
    id = id,
    name = name,
    hostId = host?.id.orEmpty(),
    hostName = host?.name.orEmpty(),
    state = state,
    rules = rules,
    seats = seats.mapIndexed { i, s ->
        when (s) {
            Seat.Vago -> SeatView(i, SeatKind.VAGO)
            is Seat.Robo -> SeatView(i, SeatKind.ROBO, profile = s.profile, level = s.level)
            is Seat.Humano -> SeatView(
                i, SeatKind.HUMANO, s.guestId, s.name,
                photoUrl = photoVersion(s.guestId)?.let { v -> "/api/lobby/guests/${s.guestId}/photo?v=$v" },
            )
        }
    },
)
