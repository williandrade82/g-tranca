package com.gtranca.ui.online

import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.Coins
import com.gtranca.engine.Shop
import com.gtranca.engine.model.GameMode
import com.gtranca.online.client.EconomyApi
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.BoosterLoadoutDto
import com.gtranca.online.contracts.EconomyErrorCode
import com.gtranca.online.contracts.EconomyLimits
import com.gtranca.online.contracts.EconomyStateDto
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendCodeView
import com.gtranca.online.contracts.FriendRequestView
import com.gtranca.online.contracts.FriendView
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.TableInviteView
import com.gtranca.online.contracts.SeatView
import com.gtranca.online.contracts.ShopConfigDto
import com.gtranca.online.contracts.ShopOfferDto
import com.gtranca.online.contracts.TableListView
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableState
import com.gtranca.online.contracts.TableView
import com.gtranca.online.contracts.XpLevelView
import com.gtranca.online.contracts.XpRankingEntry
import com.gtranca.online.contracts.XpRankingView
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Configurações em memória (só o que o online usa). */
class FakeSettings(initial: Settings = Settings()) : SettingsRepository {
    val state = MutableStateFlow(initial)
    override val settings: Flow<Settings> = state
    override suspend fun setLastMode(mode: GameMode) = state.update { it.copy(lastMode = mode) }
    override suspend fun setHandSort(id: String) = state.update { it.copy(handSortId = id) }
    override suspend fun setOnlineServer(server: String) = state.update {
        it.copy(onlineServer = server.trim(), onlineGuest = if (server.trim() != it.onlineServer) null else it.onlineGuest)
    }

    override suspend fun setOnlineGuest(guest: OnlineGuest?) = state.update { it.copy(onlineGuest = guest) }
    override suspend fun setProfile(id: String) = state.update { it.copy(profileId = id) }
    override suspend fun setOnlineCard(card: com.gtranca.data.OnlineCard) = state.update { it.copy(onlineCard = card) }
    override suspend fun setOnlineLastEmail(email: String?) = state.update { it.copy(onlineLastEmail = email) }
    override suspend fun setOnlineGuestHint(hint: com.gtranca.data.GuestHint) = state.update { it.copy(onlineGuestHint = hint) }
    override suspend fun setOnlineTerms(version: Int) = state.update { it.copy(onlineTerms = version) }
    override suspend fun setOnlineNotices(on: Boolean) = state.update { it.copy(onlineNotices = on) }
}

/** Lobby falso em memória, com as mesmas recusas do servidor real (códigos de [ErrorCode]). */
class FakeLobby : LobbyApi {
    /** Jogadores online informados na lista (§18.2). */
    var onlinePlayers = 0
    val guests = mutableMapOf<String, GuestIdentity>()
    val tables = mutableMapOf<String, TableView>()
    val calls = mutableListOf<String>()

    /** Se não for nulo, a próxima chamada falha com isto (e volta a nulo). */
    var failNext: OnlineException? = null

    /** Falha todas as chamadas enquanto não for nulo. */
    var failAll: OnlineException? = null
    private var counter = 0

    /** Tokens que o servidor "esqueceu" (reinício do lobby). */
    val forgotten = mutableSetOf<String>()

    fun api(error: OnlineException): Nothing = throw error

    private fun enter(name: String, token: String? = null) {
        calls += name
        failAll?.let { throw it }
        failNext?.let { failNext = null; throw it }
        if (token != null && (token in forgotten || guests.values.none { it.token == token })) {
            throw OnlineException(OnlineErrorKind.UNAUTHENTICATED, ErrorCode.NAO_AUTENTICADO, 401)
        }
    }

    /** §18.1 "Sair da conta": o token deixa de valer. */
    override suspend fun endSession(token: String) {
        enter("endSession", token)
        forgotten += token
    }

    private fun who(token: String) = guests.values.first { it.token == token }

    private fun error(code: ErrorCode, status: Int = 409): Nothing = throw OnlineException(OnlineErrorKind.API, code, status)

    /** §18.9: contas consideradas "online agora" (sessão ativa); testes podem remover para simular desconexão. */
    val onlineAccounts = mutableSetOf<String>()

    override suspend fun createGuest(name: String): GuestIdentity {
        enter("createGuest")
        val id = "g${++counter}"
        return GuestIdentity(id, name, "tok-$id").also { guests[id] = it; onlineAccounts += id }
    }

    /** Contas por e-mail e senha (§18.1), por e-mail normalizado (minúsculas, sem espaços nas pontas). */
    private data class EmailAccount(val id: String, val password: String, val name: String)
    private val emailAccounts = mutableMapOf<String, EmailAccount>()

    private fun normalizeEmail(raw: String) = raw.trim().lowercase()

    override suspend fun registerEmail(email: String, password: String, name: String?, guestToken: String?): AccountLogin {
        enter("registerEmail")
        val normalized = normalizeEmail(email)
        if (normalized.isBlank() || !normalized.contains('@')) error(ErrorCode.REQUISICAO_INVALIDA, 400)
        if (password.length < 6) error(ErrorCode.REQUISICAO_INVALIDA, 400)
        if (emailAccounts.containsKey(normalized)) error(ErrorCode.EMAIL_JA_CADASTRADO, 409)
        val guest = guestToken?.let { tok -> guests.values.firstOrNull { it.token == tok } }
        val id = "E_${++counter}"
        val accountName = name ?: guest?.name ?: "Jogador"
        emailAccounts[normalized] = EmailAccount(id, password, accountName)
        val token = "tok-$id"
        guests[id] = GuestIdentity(id, accountName, token)
        onlineAccounts += id
        return AccountLogin(id, accountName, token, kind = AccountKind.EMAIL, walletFromGuest = guest != null)
    }

    /** §18.1: o último código "enviado" por e-mail (o do servidor real vai só na mensagem) e os e-mails confirmados. */
    var lastCode: String? = null

    /** Só a próxima entrada por e-mail falha com isto. */
    var failLogin: OnlineException? = null
    val confirmedEmails = mutableSetOf<String>()

    private fun emailOf(token: String): String {
        val id = who(token).id
        return emailAccounts.entries.firstOrNull { it.value.id == id }?.key ?: error(ErrorCode.SEM_PERMISSAO, 403)
    }

    private fun useCode(code: String) {
        if (lastCode == null || code != lastCode) error(ErrorCode.CODIGO_INVALIDO, 400)
        lastCode = null
    }

    override suspend fun emailAccount(token: String): EmailAccountView {
        enter("emailAccount", token)
        val me = who(token)
        googleAccounts.entries.firstOrNull { it.value == me.id && me.id.startsWith("G_") }?.let { (email, _) ->
            return EmailAccountView(email, confirmed = true, google = true, password = false, name = me.name)
        }
        return emailOf(token).let { EmailAccountView(it, it in confirmedEmails, name = who(token).name) }
    }

    override suspend fun setName(token: String, name: String): String {
        enter("setName", token)
        rename(who(token).id, name)
        return name
    }

    /** A conta [id] trocou de nome (também "em outro aparelho"). */
    fun rename(id: String, name: String) {
        guests[id] = guests.getValue(id).copy(name = name)
        emailAccounts.entries.firstOrNull { it.value.id == id }?.let { it.setValue(it.value.copy(name = name)) }
    }

    override suspend fun requestPasswordCode(email: String) {
        enter("requestPasswordCode")
        if (normalizeEmail(email) in emailAccounts) lastCode = "123456"
    }

    override suspend fun resetPassword(email: String, code: String, newPassword: String) {
        enter("resetPassword")
        useCode(code)
        val key = normalizeEmail(email)
        val account = emailAccounts.getValue(key)
        emailAccounts[key] = account.copy(password = newPassword)
        confirmedEmails += key
        forgotten += "tok-${account.id}"
    }

    override suspend fun requestEmailConfirmation(token: String) {
        enter("requestEmailConfirmation", token)
        lastCode = "654321"
    }

    override suspend fun confirmEmail(token: String, code: String): EmailAccountView {
        enter("confirmEmail", token)
        useCode(code)
        return emailOf(token).let { confirmedEmails += it; EmailAccountView(it, true) }
    }

    override suspend fun changePassword(token: String, currentPassword: String, newPassword: String) {
        enter("changePassword", token)
        val key = emailOf(token)
        if (emailAccounts.getValue(key).password != currentPassword) error(ErrorCode.SENHA_INCORRETA, 400)
        emailAccounts[key] = emailAccounts.getValue(key).copy(password = newPassword)
    }

    override suspend fun deleteAccount(token: String, password: String?, idToken: String?) {
        enter("deleteAccount", token)
        val me = who(token)
        when {
            password != null -> if (emailAccounts.values.single { it.id == me.id }.password != password) error(ErrorCode.SENHA_INCORRETA, 400)
            idToken != null -> if (googleAccounts[idToken] != me.id) error(ErrorCode.SEM_PERMISSAO, 403)
            else -> error(ErrorCode.REQUISICAO_INVALIDA, 400)
        }
        emailAccounts.values.removeIf { it.id == me.id }
        googleAccounts.values.removeIf { it == me.id }
        forgotten += token
    }

    /** Contas do Google por token (o token do teste é o próprio e-mail): o id da conta em que cada um entra. */
    val googleAccounts = mutableMapOf<String, String>()

    override suspend fun loginGoogle(idToken: String, guestToken: String?, password: String?, separate: Boolean, name: String?): AccountLogin {
        enter("loginGoogle")
        val existing = emailAccounts[idToken]
        val id = googleAccounts.getOrPut(idToken) {
            when {
                existing == null || separate -> "G_${++counter}"
                password == null -> error(ErrorCode.EMAIL_JA_CADASTRADO)
                password != existing.password -> error(ErrorCode.SENHA_INCORRETA, 400)
                else -> existing.id
            }
        }
        val token = "tok-$id"
        val accountName = guests[id]?.name ?: name ?: "Jogador"
        guests[id] = GuestIdentity(id, accountName, token)
        return AccountLogin(id, accountName, token, kind = if (id.startsWith("G_")) AccountKind.GOOGLE else AccountKind.EMAIL)
    }

    override suspend fun loginEmail(email: String, password: String, guestToken: String?): AccountLogin {
        enter("loginEmail")
        failLogin?.let { failLogin = null; throw it }
        val normalized = normalizeEmail(email)
        val account = emailAccounts[normalized]
        if (account == null || account.password != password) {
            throw OnlineException(OnlineErrorKind.UNAUTHENTICATED, ErrorCode.NAO_AUTENTICADO, 401)
        }
        val guest = guestToken?.let { tok -> guests.values.firstOrNull { it.token == tok } }
        val token = "tok-${account.id}"
        forgotten -= token // sessão nova
        guests[account.id] = GuestIdentity(account.id, account.name, token)
        onlineAccounts += account.id
        return AccountLogin(account.id, account.name, token, kind = AccountKind.EMAIL, walletFromGuest = guest != null)
    }

    /** §18.2 (09/12/2026): o jogador senta no lugar 0, como anfitrião, e os demais ficam VAGO. */
    override suspend fun createTable(token: String, rules: TableRules): TableView {
        enter("createTable", token)
        val me = who(token)
        val id = "T${++counter}"
        val seats = List(rules.mode.seats) { i ->
            if (i == 0) SeatView(i, SeatKind.HUMANO, me.id, me.name) else SeatView(i, SeatKind.VAGO)
        }
        entryOrder.getOrPut(id) { mutableListOf() } += me.id
        return TableView(id, me.id, me.name, TableState.ABERTA, rules, seats).also { tables[id] = it }
    }

    /** Uma mesa do servidor aberta e vazia (duplas, §18.2). */
    fun serverTable(): String {
        val id = "ABC23${4 + tables.size}"
        tables[id] = TableView(id, "", "", TableState.ABERTA, rules, List(4) { SeatView(it, SeatKind.VAGO) })
        return id
    }

    private val entryOrder = mutableMapOf<String, MutableList<String>>()

    override suspend fun tables(token: String): TableListView {
        enter("tables", token)
        val sorted = tables.values.filter { it.state != TableState.ENCERRADA }.sortedBy { if (it.state == TableState.ABERTA) 0 else 1 }
        return TableListView(onlinePlayers, sorted)
    }

    val photos = mutableMapOf<String, String>()

    override suspend fun move(token: String, tableId: String, seat: Int): TableView {
        enter("move", token)
        val me = who(token)
        val t = find(tableId)
        val from = t.seats.indexOfFirst { it.guestId == me.id }
        if (from < 0) error(ErrorCode.LUGAR_INVALIDO)
        if (t.seats[seat].kind != SeatKind.VAGO) error(ErrorCode.MESA_CHEIA)
        return put(t, t.seats.map {
            when (it.index) {
                from -> SeatView(from, SeatKind.VAGO)
                seat -> t.seats[from].copy(index = seat)
                else -> it
            }
        })
    }

    override suspend fun setPhoto(token: String, photoBase64: String?) {
        enter("setPhoto", token)
        val me = who(token)
        if (photoBase64 == null) photos.remove(me.id) else photos[me.id] = photoBase64
    }

    override suspend fun photo(token: String, photoUrl: String): String? {
        enter("photo", token)
        return photos[photoUrl.removePrefix("/api/lobby/guests/").substringBefore('/')]
    }

    override suspend fun passHost(token: String, tableId: String, seat: Int): TableView {
        enter("passHost", token)
        val t = host(token, tableId)
        val target = t.seats[seat]
        if (target.kind != SeatKind.HUMANO || target.guestId == t.hostId) error(ErrorCode.LUGAR_INVALIDO)
        return t.copy(hostId = target.guestId!!, hostName = target.name!!).also { tables[t.id] = it }
    }

    private fun find(id: String): TableView = tables[id] ?: error(ErrorCode.MESA_INEXISTENTE, 404)

    override suspend fun table(token: String, tableId: String): TableView {
        enter("table", token)
        return find(tableId)
    }

    override suspend fun join(token: String, tableId: String, seat: Int?): TableView {
        enter("join", token)
        val me = who(token)
        val t = find(tableId)
        if (t.state != TableState.ABERTA) error(ErrorCode.MESA_JA_INICIADA)
        if (t.seats.any { it.guestId == me.id }) return t
        val target = seat ?: t.seats.indexOfFirst { it.kind == SeatKind.VAGO }
        if (target < 0 || t.seats[target].kind != SeatKind.VAGO) error(ErrorCode.MESA_CHEIA)
        return sit(t, target, me)
    }

    override suspend fun leave(token: String, tableId: String): TableView {
        enter("leave", token)
        val me = who(token)
        return vacate(find(tableId), me.id)
    }

    private fun host(token: String, tableId: String): TableView {
        val t = find(tableId)
        if (t.hostId != who(token).id) error(ErrorCode.SEM_PERMISSAO, 403)
        return t
    }

    override suspend fun seatRobot(token: String, tableId: String, seat: Int): TableView {
        enter("seatRobot", token)
        error(ErrorCode.SEM_PERMISSAO, 403) // §18.2: os robos entram ao iniciar
    }

    override suspend fun removeHuman(token: String, tableId: String, seat: Int): TableView {
        enter("removeHuman", token)
        val t = host(token, tableId)
        if (t.seats[seat].kind != SeatKind.HUMANO || t.seats[seat].guestId == t.hostId) error(ErrorCode.LUGAR_INVALIDO)
        return vacate(t, t.seats[seat].guestId!!)
    }

    override suspend fun fillRobots(token: String, tableId: String): TableView {
        enter("fillRobots", token)
        val t = host(token, tableId)
        if (t.state != TableState.ABERTA) error(ErrorCode.MESA_JA_INICIADA)
        val free = com.gtranca.online.contracts.BotProfile.entries.iterator()
        return put(t, t.seats.map { if (it.kind == SeatKind.VAGO) SeatView(it.index, SeatKind.ROBO, profile = free.next()) else it })
    }

    override suspend fun swapSeats(token: String, tableId: String, from: Int, to: Int): TableView {
        enter("swapSeats", token)
        val t = host(token, tableId)
        if (t.state != TableState.ABERTA) error(ErrorCode.MESA_JA_INICIADA)
        val seats = t.seats.toMutableList()
        seats[from] = t.seats[to].copy(index = from)
        seats[to] = t.seats[from].copy(index = to)
        return put(t, seats)
    }

    override suspend fun placeRobot(token: String, tableId: String, seat: Int, profile: com.gtranca.online.contracts.BotProfile): TableView {
        enter("placeRobot", token)
        val t = host(token, tableId)
        if (t.state != TableState.ABERTA) error(ErrorCode.MESA_JA_INICIADA)
        if (t.seats[seat].kind != SeatKind.VAGO) error(ErrorCode.MESA_CHEIA)
        if (t.seats.any { it.profile == profile }) error(ErrorCode.LUGAR_INVALIDO)
        return put(t, t.seats.map { if (it.index == seat) SeatView(seat, SeatKind.ROBO, profile = profile) else it })
    }

    override suspend fun start(token: String, tableId: String): TableView {
        enter("start", token)
        val t = host(token, tableId)
        if (t.state != TableState.ABERTA) error(ErrorCode.MESA_JA_INICIADA)
        // §18.2: os lugares livres viram robos
        return put(t, t.seats.map { if (it.kind == SeatKind.VAGO) SeatView(it.index, SeatKind.ROBO) else it }, TableState.EM_JOGO)
    }

    override suspend fun close(token: String, tableId: String): TableView {
        enter("close", token)
        return put(host(token, tableId), host(token, tableId).seats, TableState.ENCERRADA)
    }

    /** Senta e, se a mesa estava vazia, faz anfitriao (o 1o a entrar, §18.2). */
    private fun sit(t: TableView, seat: Int, g: GuestIdentity): TableView {
        entryOrder.getOrPut(t.id) { mutableListOf() } += g.id
        val seated = put(t, t.seats.map { if (it.index == seat) SeatView(seat, SeatKind.HUMANO, g.id, g.name) else it })
        return if (t.hostId.isEmpty()) seated.copy(hostId = g.id, hostName = g.name).also { tables[t.id] = it } else seated
    }

    /** Libera o lugar; se era o anfitriao, o cargo passa ao proximo pela ordem de entrada (§18.2). */
    private fun vacate(t: TableView, guestId: String): TableView {
        entryOrder[t.id]?.remove(guestId)
        val freed = put(t, t.seats.map { if (it.guestId == guestId) SeatView(it.index, SeatKind.VAGO) else it })
        if (t.hostId != guestId) return freed
        val next = entryOrder[t.id]?.firstOrNull()?.let { id -> freed.seats.first { it.guestId == id } }
        return freed.copy(hostId = next?.guestId.orEmpty(), hostName = next?.name.orEmpty()).also { tables[t.id] = it }
    }

    private fun put(t: TableView, seats: List<SeatView>, state: TableState = t.state): TableView =
        t.copy(seats = seats, state = state).also { tables[t.id] = it }

    /** Um segundo jogador entra "por fora" (outro celular). */
    fun otherJoins(tableId: String, name: String = "Beto"): GuestIdentity {
        val g = GuestIdentity("g${++counter}", name, "tok-other$counter").also { guests[it.id] = it }
        val t = tables.getValue(tableId)
        sit(t, t.seats.indexOfFirst { it.kind == SeatKind.VAGO }, g)
        return g
    }

    fun setState(tableId: String, state: TableState) {
        val t = tables.getValue(tableId)
        put(t, t.seats, state)
    }

    // ---------------------------------------------------------------------------------------------- amigos (§18.9)

    private val friendCodes = mutableMapOf<String, String>()
    private val codeOwners = mutableMapOf<String, String>()
    private var codeCounter = 0

    private data class FriendRequest(val id: String, val from: String, val to: String)
    private val friendRequests = mutableMapOf<String, FriendRequest>()
    private var requestCounter = 0
    private val friendsOf = mutableMapOf<String, MutableSet<String>>()

    private data class Invite(val id: String, val tableId: String, val seat: Int, val toAccountId: String, val fromAccountId: String, val fromName: String)
    private val invites = mutableMapOf<String, Invite>()
    private var inviteCounter = 0

    private fun link(a: String, b: String) {
        friendsOf.getOrPut(a) { mutableSetOf() } += b
        friendsOf.getOrPut(b) { mutableSetOf() } += a
    }

    override suspend fun friendCode(token: String): FriendCodeView {
        enter("friendCode", token)
        val id = who(token).id
        val code = friendCodes.getOrPut(id) { "COD${++codeCounter}".also { codeOwners[it] = id } }
        return FriendCodeView(code)
    }

    /** §18.9: quem aparece em "Jogou com você há pouco" de todos, e os bloqueios (de quem, a quem). */
    val recents = mutableListOf<com.gtranca.online.contracts.RecentPlayerView>()
    val playing = mutableSetOf<String>()
    private val blocks = mutableSetOf<Pair<String, String>>()
    private val unlisted = mutableSetOf<String>()

    override suspend fun recentPlayers(token: String): com.gtranca.online.contracts.RecentPlayersView {
        enter("recentPlayers", token)
        val me = who(token).id
        return com.gtranca.online.contracts.RecentPlayersView(
            recents.filter { p ->
                p.accountId != me && p.accountId !in friendsOf[me].orEmpty() && me to p.accountId !in blocks &&
                    friendRequests.values.none { it.from == me && it.to == p.accountId }
            },
        )
    }

    override suspend fun addRecentPlayer(token: String, accountId: String) {
        enter("addRecentPlayer", token)
        if (recentPlayers(token).players.none { it.accountId == accountId }) error(ErrorCode.REQUISICAO_INVALIDA, 400)
        val id = "freq${++requestCounter}"
        friendRequests[id] = FriendRequest(id, who(token).id, accountId)
    }

    override suspend fun blockPlayer(token: String, accountId: String) {
        enter("blockPlayer", token)
        val me = who(token).id
        blocks += me to accountId
        friendsOf[me]?.remove(accountId)
        friendsOf[accountId]?.remove(me)
        friendRequests.values.removeIf { it.from == accountId && it.to == me || it.from == me && it.to == accountId }
    }

    /** §18.14: (quem denunciou, a denúncia). */
    val reports = mutableListOf<Pair<String, com.gtranca.online.contracts.ReportPlayerRequest>>()
    val acceptedTerms = mutableMapOf<String, Int>()
    var conduct = com.gtranca.online.contracts.ConductView()

    override suspend fun reportPlayer(token: String, request: com.gtranca.online.contracts.ReportPlayerRequest) {
        enter("reportPlayer", token)
        reports += who(token).id to request
    }

    override suspend fun acceptTerms(token: String, version: Int): com.gtranca.online.contracts.ConductView {
        enter("acceptTerms", token)
        acceptedTerms[who(token).id] = version
        return conduct
    }

    override suspend fun unblockPlayer(token: String, accountId: String) {
        enter("unblockPlayer", token)
        blocks -= who(token).id to accountId
    }

    override suspend fun setListedInRecent(token: String, listed: Boolean) {
        enter("setListedInRecent", token)
        who(token).id.let { if (listed) unlisted -= it else unlisted += it }
    }

    override suspend fun friendsOverview(token: String): FriendsOverview {
        enter("friendsOverview", token)
        val me = who(token).id
        fun nameOf(id: String) = guests[id]?.name ?: id
        val received = friendRequests.values.filter { it.to == me }.map { FriendRequestView(it.id, it.from, nameOf(it.from)) }
        val sent = friendRequests.values.filter { it.from == me }.map { FriendRequestView(it.id, it.to, nameOf(it.to)) }
        val friendsList = friendsOf[me].orEmpty().sorted().map { id -> FriendView(id, nameOf(id), online = id in onlineAccounts, playing = id in playing) }
        val pendingInvites = invites.values
            .filter { it.toAccountId == me }
            .filter { inv -> tables[inv.tableId]?.let { t -> t.state == TableState.ABERTA && t.seats.getOrNull(inv.seat)?.kind == SeatKind.VAGO } == true }
            .map { inv -> TableInviteView(inv.id, inv.tableId, tables[inv.tableId]?.name.orEmpty(), inv.seat, inv.fromAccountId, inv.fromName) }
        val blocked = blocks.filter { it.first == me }.map { com.gtranca.online.contracts.BlockedPlayerView(it.second, nameOf(it.second)) }
        return FriendsOverview(received, sent, friendsList, pendingInvites, blocked, listedInRecent = me !in unlisted)
    }

    /** §18.9: mesmas recusas do servidor real (código inválido ou o próprio código, `ErrorCode.REQUISICAO_INVALIDA`). */
    override suspend fun addFriendByCode(token: String, code: String) {
        enter("addFriendByCode", token)
        val me = who(token).id
        val target = codeOwners[code] ?: error(ErrorCode.REQUISICAO_INVALIDA, 400)
        if (me to target in blocks) error(ErrorCode.JOGADOR_BLOQUEADO)
        if (target == me) error(ErrorCode.REQUISICAO_INVALIDA, 400)
        if (friendsOf[me]?.contains(target) == true) return
        if (friendRequests.values.any { it.from == me && it.to == target }) return
        // Pedido cruzado (B já tinha pedido para A): aceita os dois direto, como o servidor real.
        val reverse = friendRequests.values.firstOrNull { it.from == target && it.to == me }
        if (reverse != null) {
            link(me, target)
            friendRequests.remove(reverse.id)
            return
        }
        val id = "freq${++requestCounter}"
        friendRequests[id] = FriendRequest(id, me, target)
    }

    override suspend fun acceptFriendRequest(token: String, requestId: String) {
        enter("acceptFriendRequest", token)
        val me = who(token).id
        val req = friendRequests[requestId] ?: error(ErrorCode.REQUISICAO_INVALIDA, 404)
        if (req.to != me) error(ErrorCode.SEM_PERMISSAO, 403)
        link(req.from, req.to)
        friendRequests.remove(requestId)
    }

    override suspend fun rejectFriendRequest(token: String, requestId: String) {
        enter("rejectFriendRequest", token)
        val me = who(token).id
        val req = friendRequests[requestId] ?: error(ErrorCode.REQUISICAO_INVALIDA, 404)
        if (req.to != me) error(ErrorCode.SEM_PERMISSAO, 403)
        friendRequests.remove(requestId)
    }

    override suspend fun removeFriend(token: String, friendAccountId: String) {
        enter("removeFriend", token)
        val me = who(token).id
        friendsOf[me]?.remove(friendAccountId)
        friendsOf[friendAccountId]?.remove(me)
    }

    override suspend fun inviteFriendToTable(token: String, tableId: String, seat: Int, toAccountId: String): TableView {
        enter("inviteFriendToTable", token)
        val me = who(token)
        val t = find(tableId)
        if (t.seats.none { it.guestId == me.id }) error(ErrorCode.SEM_PERMISSAO, 403)
        if (t.seats[seat].kind != SeatKind.VAGO) error(ErrorCode.MESA_CHEIA)
        val id = "inv${++inviteCounter}"
        invites[id] = Invite(id, tableId, seat, toAccountId, me.id, me.name)
        return t
    }

    override suspend fun acceptTableInvite(token: String, inviteId: String): TableView {
        enter("acceptTableInvite", token)
        val invite = invites[inviteId] ?: error(ErrorCode.MESA_INEXISTENTE, 404)
        val me = who(token).id
        if (invite.toAccountId != me) error(ErrorCode.SEM_PERMISSAO, 403)
        return join(token, invite.tableId, invite.seat)
    }

    // ---------------------------------------------------------------------------------------------- XP online (Fase 5, docs/plano-xp.md)

    /** Nível do servidor por conta (Fase 5); testes preenchem direto para simular o resultado do `lobby-service`. */
    val xpLevels = mutableMapOf<String, XpLevelView>()

    override suspend fun xpLevel(token: String): XpLevelView {
        enter("xpLevel", token)
        return xpLevels[who(token).id] ?: XpLevelView()
    }

    override suspend fun xpRanking(token: String): XpRankingView {
        enter("xpRanking", token)
        val me = who(token).id
        fun entryOf(id: String): XpRankingEntry {
            val level = xpLevels[id] ?: XpLevelView()
            return XpRankingEntry(id, guests[id]?.name ?: id, level.mediumLevel, level.hardLevel, level.stars)
        }
        return XpRankingView(entryOf(me), friendsOf[me].orEmpty().sorted().map(::entryOf))
    }

    /** §18.11: jogos entre duas contas, por id do amigo. */
    val togetherWith = mutableMapOf<String, com.gtranca.online.contracts.TogetherView>()

    override suspend fun friendPage(token: String, friendAccountId: String): com.gtranca.online.contracts.FriendPageView {
        enter("friendPage", token)
        if (friendAccountId !in friendsOf[who(token).id].orEmpty()) error(ErrorCode.SEM_PERMISSAO, 403)
        return com.gtranca.online.contracts.FriendPageView(
            xpRanking(token).friends.single { it.accountId == friendAccountId }, friendAccountId in onlineAccounts,
            togetherWith[friendAccountId] ?: com.gtranca.online.contracts.TogetherView(),
        )
    }

    /** §18.10: histórico por conta, já na ordem do servidor; páginas de 2 jogos. */
    val histories = mutableMapOf<String, List<com.gtranca.online.contracts.MatchHistoryGame>>()

    override suspend fun matchHistory(token: String, cursor: String?): com.gtranca.online.contracts.MatchHistoryView {
        enter("matchHistory", token)
        val all = histories[who(token).id].orEmpty()
        val from = cursor?.toInt() ?: 0
        val next = (from + 2).takeIf { it < all.size }?.toString()
        return com.gtranca.online.contracts.MatchHistoryView(
            com.gtranca.online.contracts.MatchHistoryTotals(games = all.size), all.drop(from).take(2), next,
        )
    }

    /** §18.13: aparelhos registrados para avisos, por código, com a conta de cada um. */
    val devices = mutableMapOf<String, String>()
    var noticeSettings = com.gtranca.online.contracts.NoticeSettings()

    override suspend fun registerDevice(token: String, device: String): com.gtranca.online.contracts.NoticeSettings {
        enter("registerDevice", token)
        devices[device] = who(token).id
        return noticeSettings
    }

    override suspend fun removeDevice(token: String, device: String) {
        enter("removeDevice", token)
        devices.remove(device)
    }

    override suspend fun setNoticeSettings(token: String, settings: com.gtranca.online.contracts.NoticeSettings): com.gtranca.online.contracts.NoticeSettings {
        enter("setNoticeSettings", token)
        noticeSettings = settings
        return settings
    }

    /** §18.12: missões por conta, como o servidor mandaria; receber marca como recebida e anota em [missionsPaid]. */
    val missionsOf = mutableMapOf<String, List<com.gtranca.online.contracts.MissionView>>()
    val missionsPaid = mutableListOf<String>()

    override suspend fun missions(token: String): com.gtranca.online.contracts.MissionsView {
        enter("missions", token)
        return com.gtranca.online.contracts.MissionsView(missionsOf[who(token).id].orEmpty())
    }

    override suspend fun claimMission(token: String, id: String, period: String): com.gtranca.online.contracts.MissionsView {
        enter("claimMission", token)
        val me = who(token).id
        val all = missionsOf[me].orEmpty()
        val mission = all.firstOrNull { it.id == id && it.period == period } ?: error(ErrorCode.REQUISICAO_INVALIDA)
        if (!mission.claimed) missionsPaid += "$id-$period"
        missionsOf[me] = all.mapNotNull { m -> if (m != mission) m else m.copy(claimed = true).takeUnless { m.past } }
        return com.gtranca.online.contracts.MissionsView(missionsOf.getValue(me))
    }

    companion object {
        val rules = TableRules(TableMode.DUPLAS, "{}", targetScore = 1500, bet = 50)
    }
}

/**
 * Economia falsa em memória (§18.5), com as mesmas recusas do servidor real (por [EconomyErrorCode]) e o mesmo
 * livro-razão idempotente por chave (repetir a MESMA chave não cobra de novo).
 */
class FakeEconomy(private val initialBalance: Long = 1_000) : EconomyApi {
    private data class Account(
        var balance: Long,
        val inventory: MutableMap<String, Int> = mutableMapOf(),
        var lastDailyClaim: Long? = null,
        /** §17.2/§18.5 (06/12/2026): a marcação do próximo jogo online, guardada "na conta" (aqui, em memória). */
        var boosterLoadout: List<String> = emptyList(),
    )

    private val accounts = mutableMapOf<String, Account>()

    /** Chaves já aplicadas (por conta): simula o livro-razão do servidor. */
    private val appliedKeys = mutableSetOf<Pair<String, String>>()

    /** Toda tentativa de compra, mesmo repetida (para o teste de idempotência contar quantas chegaram). */
    val buyAttempts = mutableListOf<Pair<String, String>>()

    /** Se não for nulo, a próxima chamada falha com isto (e volta a nulo). */
    var failNext: OnlineException? = null

    private fun account(id: String) = accounts.getOrPut(id) { Account(initialBalance) }

    /** Dá [quantity] unidades de [boosterId] à conta [accountId] direto no estoque (sem passar pela loja/presente),
     * só para testes que precisam de estoque antes de marcar um booster (§17.2/§18.5). */
    fun seedInventory(accountId: String, boosterId: String, quantity: Int) {
        account(accountId).inventory[boosterId] = quantity
    }

    private fun enter() { failNext?.let { failNext = null; throw it } }

    private fun error(code: EconomyErrorCode, status: Int = 409): Nothing =
        throw OnlineException(OnlineErrorKind.API, status = status, message = code.name, economyCode = code)

    override suspend fun economyState(token: String, accountId: String): EconomyStateDto {
        enter()
        val a = account(accountId)
        return EconomyStateDto(a.balance, a.inventory.toMap(), a.lastDailyClaim)
    }

    override suspend fun claimDaily(token: String, accountId: String, today: Long): EconomyStateDto {
        enter()
        val a = account(accountId)
        if (a.lastDailyClaim != null && today <= a.lastDailyClaim!!) error(EconomyErrorCode.JA_RESGATADO)
        // §18.7: como buyOffer, credita o valor de shopConfigValue (o mesmo que /economy/shop-config anuncia),
        // nunca a constante Coins.DAILY_GAIN isolada — por padrão os dois valem o mesmo.
        a.balance += shopConfigValue.dailyGain
        a.lastDailyClaim = today
        return EconomyStateDto(a.balance, a.inventory.toMap(), a.lastDailyClaim)
    }

    /** O índice de cada pedido de compra que chegou a este servidor falso, na ordem (§18.7: confere que o app manda o
     * índice do SERVIDOR, nunca um achado por igualdade de valor que colidiria com um override do administrador). */
    val buyOfferIndexAttempts = mutableListOf<Int>()

    override suspend fun buyOffer(token: String, accountId: String, offerIndex: Int, key: String): EconomyStateDto {
        // Conta mesmo quando falha (failNext), para o teste de idempotência ver as duas tentativas com a mesma chave.
        buyAttempts += accountId to key
        buyOfferIndexAttempts += offerIndex
        enter()
        val a = account(accountId)
        if (accountId to key in appliedKeys) return EconomyStateDto(a.balance, a.inventory.toMap(), a.lastDailyClaim)
        // §18.7: lê o preço/quantidade de shopConfigValue (como o economy-service real lê config_loja dentro da
        // própria transação de compra) — nunca Shop.OFFERS isolado, senão um override do teste não se refletiria aqui.
        val offer = shopConfigValue.offers.getOrNull(offerIndex) ?: error(EconomyErrorCode.OFERTA_INEXISTENTE, 404)
        if (a.balance < offer.price) error(EconomyErrorCode.SALDO_INSUFICIENTE)
        appliedKeys += accountId to key
        a.balance -= offer.price
        a.inventory[offer.boosterId] = (a.inventory[offer.boosterId] ?: 0) + offer.quantity.toInt()
        return EconomyStateDto(a.balance, a.inventory.toMap(), a.lastDailyClaim)
    }

    /** §17.10/§14.6: a configuração pública simulada do servidor; o padrão espelha `Shop.OFFERS`/`Coins.DAILY_GAIN`
     * (como o economy-service sem nenhum override do administrador, §18.7) — os testes trocam para simular um
     * valor diferente (override) ou [failShopConfig] para simular rede/servidor fora. */
    var shopConfigValue: ShopConfigDto = ShopConfigDto(
        Shop.OFFERS.mapIndexed { i, o -> ShopOfferDto(i, o.boosterId, o.price.toLong(), o.quantity.toLong()) },
        Coins.DAILY_GAIN.toLong(),
    )
    var failShopConfig: OnlineException? = null

    override suspend fun shopConfig(): ShopConfigDto {
        failShopConfig?.let { failShopConfig = null; throw it }
        return shopConfigValue
    }

    /** §17.2/§18.5 (06/12/2026): a marcação atual do próximo jogo online, guardada "na conta" (aqui, em memória). */
    override suspend fun boosterLoadout(token: String, accountId: String): BoosterLoadoutDto {
        enter()
        return BoosterLoadoutDto(account(accountId).boosterLoadout)
    }

    override suspend fun setBoosterLoadout(token: String, accountId: String, boosterIds: List<String>): BoosterLoadoutDto {
        enter()
        if (boosterIds.size > EconomyLimits.MAX_LOADOUT || boosterIds.toSet().size != boosterIds.size) {
            error(EconomyErrorCode.REQUISICAO_INVALIDA, 400)
        }
        val a = account(accountId)
        a.boosterLoadout = boosterIds
        return BoosterLoadoutDto(a.boosterLoadout)
    }
}
