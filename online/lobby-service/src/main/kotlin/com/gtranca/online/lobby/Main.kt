package com.gtranca.online.lobby

import com.gtranca.online.contracts.ADMIN_API_VERSION
import com.gtranca.online.contracts.ADMIN_API_VERSION_HEADER
import com.gtranca.online.contracts.ADMIN_SECRET_HEADER
import com.gtranca.online.contracts.AcceptTermsRequest
import com.gtranca.online.contracts.AccountCodePurpose
import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.AckPlayerEventsRequest
import com.gtranca.online.contracts.AddFriendRequest
import com.gtranca.online.contracts.AdminAccountDetail
import com.gtranca.online.contracts.AdminAccountSummary
import com.gtranca.online.contracts.AdminAccountsPage
import com.gtranca.online.contracts.AdminBlockRequest
import com.gtranca.online.contracts.AdminCloseTableRequest
import com.gtranca.online.contracts.AdminDecideReportRequest
import com.gtranca.online.contracts.AdminDecidedReport
import com.gtranca.online.contracts.AdminPreviewTestersPage
import com.gtranca.online.contracts.AdminReportsPage
import com.gtranca.online.contracts.AdminResetPasswordResponse
import com.gtranca.online.contracts.AdminRevokeSessionsResponse
import com.gtranca.online.contracts.AdminTablesPage
import com.gtranca.online.contracts.AdminUpdatePreviewTesterRequest
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.AppSignature
import com.gtranca.online.contracts.BlockPlayerRequest
import com.gtranca.online.contracts.BlockedPlayerView
import com.gtranca.online.contracts.ChangePasswordRequest
import com.gtranca.online.contracts.ClaimMissionRequest
import com.gtranca.online.contracts.ConductView
import com.gtranca.online.contracts.ConfirmEmailRequest
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.CreateTableRequest
import com.gtranca.online.contracts.DeleteAccountRequest
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.EmailLoginRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendCodeView
import com.gtranca.online.contracts.FriendPageView
import com.gtranca.online.contracts.FriendRequestView
import com.gtranca.online.contracts.FriendSettings
import com.gtranca.online.contracts.FriendView
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.GoogleLoginRequest
import com.gtranca.online.contracts.GuestPhoto
import com.gtranca.online.contracts.Health
import com.gtranca.online.contracts.INTERNAL_SECRET_HEADER
import com.gtranca.online.contracts.JoinRequest
import com.gtranca.online.contracts.LobbyLimits
import com.gtranca.online.contracts.MIN_ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.MatchEndedNotice
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.NoticeDevice
import com.gtranca.online.contracts.NoticeSettings
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PassHostRequest
import com.gtranca.online.contracts.PlaceRobotRequest
import com.gtranca.online.contracts.PlayerEventType
import com.gtranca.online.contracts.PlayerEventsResponse
import com.gtranca.online.contracts.PlayerName
import com.gtranca.online.contracts.PresenceNotice
import com.gtranca.online.contracts.PreviewTesterStatus
import com.gtranca.online.contracts.RecentPlayerView
import com.gtranca.online.contracts.RecentPlayersView
import com.gtranca.online.contracts.RecoverPasswordRequest
import com.gtranca.online.contracts.ReportDto
import com.gtranca.online.contracts.ReportOutcome
import com.gtranca.online.contracts.ReportPlayerRequest
import com.gtranca.online.contracts.ReportStatus
import com.gtranca.online.contracts.ResetPasswordRequest
import com.gtranca.online.contracts.ResetPasswordResponse
import com.gtranca.online.contracts.ResetWithCodeRequest
import com.gtranca.online.contracts.ResolveGuestRequest
import com.gtranca.online.contracts.ResolvedGuest
import com.gtranca.online.contracts.ServerInfo
import com.gtranca.online.contracts.SwapSeatsRequest
import com.gtranca.online.contracts.TableId
import com.gtranca.online.contracts.TableInviteRequest
import com.gtranca.online.contracts.TableInviteView
import com.gtranca.online.contracts.TableState
import com.gtranca.online.contracts.TableView
import com.gtranca.online.contracts.TermsOfUse
import com.gtranca.online.contracts.VersionCheck
import com.gtranca.online.contracts.XpMatchReportRequest
import com.gtranca.online.contracts.XpRankingEntry
import com.gtranca.online.contracts.XpRankingView
import com.gtranca.online.contracts.checkProtocolVersion
import com.gtranca.online.contracts.forProtocol
import com.gtranca.online.contracts.rateLimitAddress
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.parseQueryString
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.request.contentLength
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.uri
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import io.ktor.utils.io.readRemaining
import java.security.MessageDigest
import java.util.Locale
import kotlin.system.exitProcess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readByteArray
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory

const val SERVICE_NAME = "lobby-service"

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Tudo configuravel por variavel de ambiente; nada de endereco fixo. */
fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val secret = System.getenv("INTERNAL_SECRET")?.takeIf { it.isNotBlank() }
        ?: run {
            System.err.println("ERRO: INTERNAL_SECRET nao definido (Secret do Kubernetes). Sem ele o lobby nao inicia partidas.")
            exitProcess(1)
        }
    // Plano 2.4: com DB_URL, convidados, fotos e mesas ficam no Postgres (schema `lobby`); sem, tudo em memoria.
    val dbUrl = System.getenv("DB_URL")?.takeIf { it.isNotBlank() }
    val db = dbUrl?.let {
        LobbyDatabase.connect(it, System.getenv("DB_USER").orEmpty(), System.getenv("DB_PASSWORD").orEmpty())
            .also(LobbyDatabase::migrateWithRetry)
    } ?: null.also { System.err.println("AVISO: DB_URL ausente; convidados e mesas ficam so na memoria (perdidos ao reiniciar)") }
    val wallets = System.getenv("ECONOMY_URL")?.takeIf { it.isNotBlank() }?.let { HttpAccountWalletLinker(it, secret) }
    val deps = LobbyDeps(
        store = db?.let { PersistentTableStore(PostgresTablePersistence(it)) } ?: InMemoryTableStore(),
        guestPersistence = db?.let(::PostgresGuestPersistence),
        trustForwardedFor = System.getenv("TRUST_FORWARDED_FOR") == "true",
        config = LobbyConfig(
            openTtlMs = (System.getenv("TABLE_OPEN_TTL_MINUTES")?.toLongOrNull() ?: 30L) * 60_000L,
        ),
        ipLimitPerMinute = System.getenv("RATE_LIMIT_PER_MINUTE")?.toIntOrNull() ?: 600,
        appKey = System.getenv("APP_SIGNING_KEY")?.takeIf { it.isNotBlank() }
            ?: null.also { System.err.println("AVISO: APP_SIGNING_KEY ausente; o lobby aceita pedidos sem assinatura do app") },
        guestCreationPerMinute = System.getenv("GUEST_CREATION_PER_MINUTE")?.toIntOrNull() ?: 10,
        gateway = HttpGameGateway(System.getenv("GAME_SERVICE_URL")?.takeIf { it.isNotBlank() } ?: "http://game-service", secret),
        internalSecret = secret,
        economy = System.getenv("ECONOMY_URL")?.takeIf { it.isNotBlank() }?.let { HttpEconomyGateway(it, secret) }
            ?: null.also { System.err.println("AVISO: ECONOMY_URL ausente; o lobby nao confere o saldo ao sentar") },
        // Plano 2.6: login Google. Sem GOOGLE_CLIENT_ID a rota responde "indisponivel".
        google = System.getenv("GOOGLE_CLIENT_ID")?.takeIf { it.isNotBlank() }?.let {
            GoogleIdTokenVerifier(it, HttpJwksSource(System.getenv("GOOGLE_JWKS_URL")?.takeIf { u -> u.isNotBlank() } ?: "https://www.googleapis.com/oauth2/v3/certs"))
        } ?: null.also { System.err.println("AVISO: GOOGLE_CLIENT_ID ausente; login Google desligado") },
        walletLinker = wallets,
        walletEraser = wallets,
        missionPayer = wallets,
        missionClaims = db?.let(::PostgresMissionClaimStore) ?: InMemoryMissionClaimStore(),
        // §18.13: avisos no celular. O arquivo e a chave da conta de servico do Firebase (segredo, fora do git).
        noticeStore = db?.let(::PostgresNoticeStore) ?: InMemoryNoticeStore(),
        reportStore = db?.let(::PostgresReportStore) ?: InMemoryReportStore(),
        pushSender = pushSenderFrom(System.getenv("FCM_CREDENTIALS_FILE")),
        accountEraser = db?.let(::PostgresAccountEraser),
        // §18.1 (mudanca de 02/11/2026): contas por e-mail e senha. Custo do bcrypt fixo em produção (12).
        emailAccountPersistence = db?.let(::PostgresEmailAccountPersistence),
        googleLinkPersistence = db?.let(::PostgresGoogleLinkPersistence),
        // §18.7: bloqueio de conta pelo console de gerenciamento.
        accountBlockPersistence = db?.let(::PostgresAccountBlockPersistence),
        // §18.9 (fase 4): amigos, codigo e presenca.
        friendCodePersistence = db?.let(::PostgresFriendCodePersistence),
        friendshipPersistence = db?.let(::PostgresFriendshipPersistence),
        playerPrivacyPersistence = db?.let(::PostgresPlayerPrivacyPersistence),
        // Fase 5 (docs/plano-xp.md): nivel de desempenho no servidor.
        xpPersistence = db?.let(::PostgresXpPersistence),
        // §18.10: historico dos jogos online.
        historyStore = db?.let(::PostgresMatchHistoryStore) ?: InMemoryMatchHistoryStore(),
        // Teste fechado da Google Play (21/12/2026): inscricoes de testadores pela pagina publica do site.
        previewTesters = db?.let(::PostgresPreviewTesterStore) ?: InMemoryPreviewTesterStore(),
        // §18.7: gatilhos de e-mail.
        events = db?.let(::PostgresPlayerEventStore) ?: InMemoryPlayerEventStore(),
        previewSignupOrigins = System.getenv("PREVIEW_SIGNUP_ORIGINS")?.takeIf { it.isNotBlank() }
            ?.split(',')?.map { it.trim().trimEnd('/') }?.filter { it.isNotEmpty() }?.toSet()
            ?: DEFAULT_PREVIEW_SIGNUP_ORIGINS,
        loginAttemptLimit = System.getenv("LOGIN_ATTEMPT_LIMIT")?.toIntOrNull() ?: 5,
        loginLockoutMinutes = System.getenv("LOGIN_LOCKOUT_MINUTES")?.toLongOrNull() ?: 15L,
        // §18.7: segredo PROPRIO do console de gerenciamento (admin-api), nunca o INTERNAL_SECRET (servico a
        // servico entre lobby/game/economy, que tambem abre o reset de senha). Igual ao INTERNAL_SECRET = erro de
        // configuracao: as rotas /internal/admin ficam desativadas em vez de aceitar o segredo errado.
        adminSecret = run {
            val candidate = System.getenv("ADMIN_INTERNAL_SECRET")?.takeIf { it.isNotBlank() }
            when {
                candidate == null -> null.also { System.err.println("AVISO: ADMIN_INTERNAL_SECRET ausente; rotas /internal/admin (console de gerenciamento) desativadas.") }
                candidate == secret -> null.also { System.err.println("ERRO: ADMIN_INTERNAL_SECRET nao pode ser igual a INTERNAL_SECRET; rotas /internal/admin desativadas.") }
                else -> candidate
            }
        },
        accountCodeStore = db?.let(::PostgresAccountCodeStore) ?: InMemoryAccountCodeStore(),
        // §18.1/§18.7: o admin-api envia os codigos por e-mail. Sem o endereco ou o segredo, "Esqueci a senha" responde indisponivel.
        codeMailer = run {
            val url = System.getenv("ADMIN_API_URL")?.takeIf { it.isNotBlank() }
            val adminSecret = System.getenv("ADMIN_INTERNAL_SECRET")?.takeIf { it.isNotBlank() && it != secret }
            if (url != null && adminSecret != null) HttpAccountCodeMailer(url, adminSecret)
            else null.also { System.err.println("AVISO: ADMIN_API_URL/ADMIN_INTERNAL_SECRET ausentes; codigos de conta por e-mail desligados.") }
        },
    )
    embeddedServer(Netty, port = port, host = "0.0.0.0") { lobbyModule(deps) }.start(wait = true)
}

/** `null` = avisos desligados. Um arquivo errado avisa no log e nao impede o lobby de subir. */
private fun pushSenderFrom(path: String?): PushSender? {
    if (path.isNullOrBlank()) {
        System.err.println("AVISO: FCM_CREDENTIALS_FILE ausente; avisos no celular desligados")
        return null
    }
    return try {
        FcmSender(FcmCredentials.read(java.io.File(path)))
    } catch (e: IllegalArgumentException) {
        System.err.println("ERRO: avisos no celular desligados: ${e.message}")
        null
    }
}

class LobbyDeps(
    val clock: () -> Long = System::currentTimeMillis,
    val store: TableStore = InMemoryTableStore(),
    val config: LobbyConfig = LobbyConfig(),
    val trustForwardedFor: Boolean = false,
    val ipLimitPerMinute: Int = 600,
    val tokenLimitPerMinute: Int = 120,
    val guestCreationPerMinute: Int = 10,
    /** Passagem ao game-service ao iniciar (§18.3). `null` = so marca EM_JOGO (testes antigos; main exige o gateway). */
    val gateway: GameGateway? = null,
    /** Segredo servico a servico. Vazio/nulo = rotas `/internal/...` FECHADAS. */
    val internalSecret: String? = null,
    /** A cada quanto o servidor roda os prazos das mesas (abrir a proxima, §18.2). 0 = so nas chamadas (testes). */
    val maintainEveryMs: Long = 5_000L,
    /** Chave do aplicativo (§18.2). `null` = sem verificacao (desenvolvimento e testes antigos). */
    val appKey: String? = null,
    /** Saldo para sentar (§18.2). `null` = nao confere (desenvolvimento e testes antigos). */
    val economy: EconomyGateway? = null,
    /** Convidados e fotos no banco (plano 2.4). `null` = memoria. */
    val guestPersistence: GuestPersistence? = null,
    /** Verificador do ID token do Google (plano 2.6). `null` = login Google desligado. */
    val google: GoogleIdTokenVerifier? = null,
    /** Carteira da conta no login (§18.5). `null` = sem economia (desenvolvimento): a conta entra sem migrar nada. */
    val walletLinker: AccountWalletLinker? = null,
    /** Contas por e-mail e senha no banco (§18.1). `null` = so memoria (desenvolvimento e testes). */
    val emailAccountPersistence: EmailAccountPersistence? = null,
    /** Entrar com o Google no banco (§18.1). `null` = so memoria (desenvolvimento e testes). */
    val googleLinkPersistence: GoogleLinkPersistence? = null,
    /** Custo do bcrypt (§18.1). Baixo nos testes (bcrypt e lento de proposito); 12 em produção. */
    val emailPasswordCost: Int = 12,
    /** Tentativas erradas de login seguidas, pelo mesmo e-mail, antes de bloquear (§18.1, forca bruta). */
    val loginAttemptLimit: Int = 5,
    val loginLockoutMinutes: Long = 15L,
    /** Segredo do console de gerenciamento (§18.7). `null` = rotas `/internal/admin/...` FECHADAS. Nunca igual a [internalSecret]. */
    val adminSecret: String? = null,
    /** Bloqueio de conta no banco (§18.7). `null` = so memoria (desenvolvimento e testes). */
    val accountBlockPersistence: AccountBlockPersistence? = null,
    /** Codigo de amigo no banco (§18.9). `null` = so memoria (desenvolvimento e testes). */
    val friendCodePersistence: FriendCodePersistence? = null,
    /** Pedidos e amizades no banco (§18.9). `null` = so memoria (desenvolvimento e testes). */
    val friendshipPersistence: FriendshipPersistence? = null,
    /** Bloqueios entre jogadores e a escolha dos recentes, no banco (§18.9). `null` = so memoria. */
    val playerPrivacyPersistence: PlayerPrivacyPersistence? = null,
    /** Niveis de XP online e jogos ja contabilizados no banco (Fase 5, docs/plano-xp.md). `null` = so memoria (desenvolvimento e testes). */
    val xpPersistence: XpPersistence? = null,
    /** Historico dos jogos online (§18.10). Sem banco, so memoria (desenvolvimento e testes). */
    val historyStore: MatchHistoryStore = InMemoryMatchHistoryStore(),
    /** Inscricoes de testadores do teste fechado (21/12/2026). Sem banco, so memoria (desenvolvimento e testes). */
    val previewTesters: PreviewTesterStore = InMemoryPreviewTesterStore(),
    /** Eventos para os gatilhos de e-mail do console (§18.7). */
    val events: PlayerEventStore = InMemoryPlayerEventStore(),
    /** Origens (pagina do site) que podem enviar a inscricao pelo navegador. Ver [DEFAULT_PREVIEW_SIGNUP_ORIGINS]. */
    val previewSignupOrigins: Set<String> = DEFAULT_PREVIEW_SIGNUP_ORIGINS,
    /** Inscricoes por IP por hora, alem do limite geral de /api/lobby (pagina publica, sem login). */
    val previewSignupPerIpPerHour: Int = 5,
    /** Teto de inscricoes por hora somando todos os IPs (protege a tabela de uma enxurrada). */
    val previewSignupPerHour: Int = 300,
    /** Codigos da conta (§18.1). Sem banco, so memoria (desenvolvimento e testes). */
    val accountCodeStore: AccountCodeStore = InMemoryAccountCodeStore(),
    /** Envio dos codigos por e-mail. `null` = desligado: os pedidos de codigo respondem "indisponivel". */
    val codeMailer: AccountCodeMailer? = null,
    /** §18.1 "Excluir a conta", na economia. `null` = sem economia (desenvolvimento). */
    val walletEraser: AccountWalletEraser? = null,
    /** §18.12: entrega a recompensa das missoes. `null` = sem economia (desenvolvimento). */
    val missionPayer: MissionPayer? = null,
    val missionClaims: MissionClaimStore = InMemoryMissionClaimStore(),
    val noticeStore: NoticeStore = InMemoryNoticeStore(),
    /** §18.13: entrega dos avisos. `null` = desligada. */
    val pushSender: PushSender? = null,
    /** §18.14: denuncias e aceite dos termos. */
    val reportStore: ReportStore = InMemoryReportStore(),
    /** §18.1 "Excluir a conta", no banco do lobby. Sem banco, so o historico guarda algo alem da memoria dos registros. */
    val accountEraser: AccountEraser? = historyStore as? AccountEraser,
) {
    val codes = AccountCodes(accountCodeStore, internalSecret, clock)
    val codeRequests = CodeRequestLimiter(clock)

    val guests = GuestRegistry(clock, persistence = guestPersistence)
    val emailAccounts = EmailAccountRegistry(emailAccountPersistence, emailPasswordCost, clock)
    val googleAccounts = GoogleAccountRegistry(googleLinkPersistence, clock)
    val loginAttempts = FailedLoginLimiter(loginAttemptLimit, loginLockoutMinutes * 60_000L, clock)
    val service = LobbyService(store, clock, config = config, photoVersion = guests::photoVersion)
    val ipLimiter = RateLimiter(ipLimitPerMinute, clock = clock)
    val tokenLimiter = RateLimiter(tokenLimitPerMinute, clock = clock)
    val guestLimiter = RateLimiter(guestCreationPerMinute, clock = clock)
    val renameLimiter = RateLimiter(RENAMES_PER_HOUR, windowMs = 3_600_000L, clock = clock)
    val friendAddLimiter = RateLimiter(FRIEND_REQUESTS_PER_HOUR, windowMs = 3_600_000L, clock = clock)
    val friendAddIpLimiter = RateLimiter(FRIEND_REQUESTS_PER_IP_PER_HOUR, windowMs = 3_600_000L, clock = clock)
    val accountBlocks = AccountBlockRegistry(accountBlockPersistence, clock)
    val adminAccounts = AdminAccountDirectory(guests, emailAccounts, accountBlocks, googleAccounts)
    val friends = FriendRegistry(friendCodePersistence, friendshipPersistence, clock = clock, privacyPersistence = playerPrivacyPersistence)
    val xp = XpRegistry(xpPersistence, clock)
    val history = MatchHistory(historyStore, ::accountExists, clock)
    val missions = Missions(historyStore, missionClaims, missionPayer, friends::friendsOf, clock)
    val notices = Notices(noticeStore, pushSender, Mission.FINISH_GAME.coins, clock)
    val reports = Reports(reportStore, clock)
    val reportLimiter = RateLimiter(Reports.PER_HOUR, windowMs = 3_600_000L, clock = clock)
    val reportIpLimiter = RateLimiter(Reports.PER_IP_PER_HOUR, windowMs = 3_600_000L, clock = clock)
    val previewSignupIpLimiter = RateLimiter(previewSignupPerIpPerHour, windowMs = 3_600_000L, clock = clock)
    val previewSignupLimiter = RateLimiter(previewSignupPerHour, windowMs = 3_600_000L, clock = clock)

    /** §18.7: registra um evento para os gatilhos de e-mail. Falha aqui nunca derruba a acao que ja aconteceu. */
    suspend fun recordEvent(type: PlayerEventType, email: String?, name: String) {
        if (email == null) return // convidado e conta criada com o Google nao recebem estes e-mails
        try {
            withContext(Dispatchers.IO) { events.record(type, email, name, clock()) }
        } catch (e: java.sql.SQLException) {
            LoggerFactory.getLogger("lobby.events").warn("evento {} nao registrado: {}", type, e.toString())
        }
    }

    /** A conta existe? (§18.1: um resumo de jogo pode chegar depois de ela ter sido excluida.) */
    fun accountExists(id: String): Boolean = emailAccounts.nameOf(id) != null || googleAccounts.account(id) != null

    /**
     * §18.1 "Excluir a conta", ja conferido quem pede. A economia vai primeiro: se ela nao responder, nada se apagou no lobby
     * e o jogador tenta de novo. Tudo vai outra vez no fim porque, ate as sessoes cairem, outro aparelho aberto na conta ainda
     * pode gravar algo (consultar a carteira, por exemplo, a cria de novo).
     */
    suspend fun deleteAccount(id: String) {
        service.releaseAccount(id)
        walletEraser?.erase(id)
        withContext(Dispatchers.IO) {
            reportStore.erase(id)
            accountEraser?.erase(id, setOfNotNull(emailAccounts.byId(id)?.email, googleAccounts.emailOf(id)))
        }
        guests.forget(id)
        emailAccounts.forget(id)
        googleAccounts.forget(id)
        friends.forget(id)
        xp.forget(id)
        try {
            withContext(Dispatchers.IO) {
                reportStore.erase(id)
                accountEraser?.erase(id, emptySet())
            }
            walletEraser?.erase(id)
        } catch (e: Exception) {
            LoggerFactory.getLogger("lobby.accounts").warn("segunda limpeza da conta falhou: {}", e.message)
        }
    }

    /** Nome de exibicao de uma conta (§18.9), para as listas de amigos/pedidos/convites. */
    fun friendAccountName(accountId: String): String = emailAccounts.nameOf(accountId) ?: googleAccounts.account(accountId)?.name ?: "Jogador"

    fun photoUrl(accountId: String): String? = guests.photoVersion(accountId)?.let { v -> "/api/lobby/guests/$accountId/photo?v=$v" }

    /** §18.9 "Jogou com voce ha pouco": so quem pode aparecer para [accountId], com o fim do ultimo jogo. */
    suspend fun recentPlayers(accountId: String): List<RecentPlayerView> =
        withContext(Dispatchers.IO) { history.recentPlayers(accountId) }
            .filter { (id, _) -> friends.canSuggest(accountId, id) && accountExists(id) }
            .take(MAX_RECENT_PLAYERS)
            .map { (id, ms) -> RecentPlayerView(id, friendAccountName(id), photoUrl(id), ms) }

    /** O nome que o jogador usa agora no servidor; `null` = o convidado (ou a conta) nao existe mais. */
    private fun currentName(id: String): String? = emailAccounts.nameOf(id) ?: googleAccounts.account(id)?.name ?: guests.nameOf(id)

    fun rename(id: String, name: String) {
        emailAccounts.rename(id, name)
        googleAccounts.rename(id, name)
        guests.rename(id, name)
    }

    /** §18.7 "Bloquear conta": impede logar de novo e entrar em mesa nova; nao ejeta nem invalida tokens. Idempotente. */
    suspend fun blockAccount(id: String, reason: String?) {
        val alreadyBlocked = accountBlocks.isBlocked(id)
        withContext(Dispatchers.IO) { accountBlocks.block(id, reason) }
        notices.forgetDevices(id)
        if (!alreadyBlocked) adminAccounts.detail(id)?.let { recordEvent(PlayerEventType.CONTA_BLOQUEADA, it.mailableEmail, it.name) }
        LoggerFactory.getLogger("lobby.admin").info("conta {} bloqueada (motivo: {})", id, reason ?: "-")
    }

    /** §18.14: so denuncia quem ele encontrou no jogo. Ja ter uma denuncia esperando responde igual. */
    suspend fun report(from: Guest, req: ReportPlayerRequest, ip: String) {
        val text = reports.cleanText(req.text)
        val target = req.playerId
        if (!reportLimiter.allow(from.id) || !reportIpLimiter.allow(ip)) {
            lobbyError(ErrorCode.LIMITE_DE_TAXA, "Muitas denúncias seguidas. Tente de novo mais tarde.", 429)
        }
        withContext(Dispatchers.IO) {
            val name = currentName(target)
            if (target == from.id || name == null || !hasMet(from.id, target)) {
                lobbyError(ErrorCode.SEM_PERMISSAO, "Só dá para denunciar quem você encontrou no jogo.", 403)
            }
            reportStore.add(Report(0, clock(), from.id, from.name, target, name, guests.photo(target), req.reason, text))
        }
    }

    private fun hasMet(me: String, other: String): Boolean = service.sharesTable(me, other) || friends.isFriend(me, other) ||
        friends.receivedRequests(me).any { it.otherAccountId == other } || history.recentPlayers(me).any { it.first == other }

    fun acceptTerms(id: String, version: Int): ConductView {
        if (version !in 1..TermsOfUse.VERSION) lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Versão dos termos inválida.", 400)
        reportStore.acceptTerms(id, version, clock())
        val removed = reports.removedTypes(id)
        return ConductView(
            nameRemoved = RemovedContent.NOME in removed && currentName(id) == Reports.DEFAULT_NAME,
            photoRemoved = RemovedContent.FOTO in removed && guests.photo(id) == null,
        )
    }

    fun adminReports(status: ReportStatus, limit: Int, offset: Int): AdminReportsPage {
        val (total, page) = reportStore.list(status, limit, offset)
        val waiting = reportStore.waitingAgainst(page.map { it.playerId }.toSet())
        return AdminReportsPage(
            total, reportStore.waiting(),
            page.map { r ->
                ReportDto(
                    r.id, r.createdMs, r.playerId, r.playerName, r.photo, r.reason, r.text, r.reporterId, r.reporterName,
                    currentName(r.playerId), guests.photo(r.playerId) != null, accountBlocks.isBlocked(r.playerId),
                    (waiting[r.playerId] ?: 0) - (if (r.decidedMs == null) 1 else 0), r.decidedMs, r.outcome,
                )
            },
        )
    }

    /**
     * §18.14: o que a equipe decidiu. A denuncia so fecha no fim: se algo falhar no meio, ela continua esperando e a mesma
     * decisao pode ser repetida. @return quem foi denunciado.
     */
    suspend fun decideReport(id: Long, outcome: ReportOutcome, reason: String): String {
        val r = withContext(Dispatchers.IO) { reportStore.find(id) } ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Denúncia não encontrada.", 404)
        if (r.decidedMs != null) {
            if (r.outcome == outcome) return r.playerId
            lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Esta denúncia já foi decidida.", 409)
        }
        withContext(Dispatchers.IO) {
            if (outcome.nameRemoved) {
                // Primeiro marca: entre uma coisa e outra o app nao consegue por o mesmo nome de volta.
                reports.markNames(r.playerId, setOfNotNull(r.playerName, currentName(r.playerId)))
                rename(r.playerId, Reports.DEFAULT_NAME)
                service.renameSeats(r.playerId, Reports.DEFAULT_NAME)
                historyStore.rename(r.playerId, Reports.DEFAULT_NAME)
            }
            if (outcome.photoRemoved) {
                reports.markPhotos(r.playerId, setOfNotNull(r.photo, guests.photo(r.playerId)))
                guests.setPhoto(r.playerId, null)
            }
        }
        if (outcome.blocked) blockAccount(r.playerId, reason)
        withContext(Dispatchers.IO) { reportStore.decide(id, outcome, clock()) }
        LoggerFactory.getLogger("lobby.admin").info("denuncia {} decidida: {}", id, outcome)
        return r.playerId
    }

    /** §18.11: o que os amigos veem de uma conta. */
    internal fun rankingEntry(id: String, name: String, standing: Standing): XpRankingEntry {
        val level = xp.levelOf(id)
        return XpRankingEntry(
            id, name, level.mediumLevel, level.hardLevel, level.stars, photoUrl(id),
            LevelRules.progress(standing.points).level, standing.week, standing.lastWeek, standing.totals.games, standing.totals.wins,
        )
    }
}

/** §18.1 "Nome": trocas por jogador em uma hora. */
private const val RENAMES_PER_HOUR = 10

/** §18.9: pedidos de amizade em uma hora, certos ou errados (o codigo e curto e permanente). */
private const val FRIEND_REQUESTS_PER_HOUR = 20
private const val FRIEND_REQUESTS_PER_IP_PER_HOUR = 60
private const val MAX_RECENT_PLAYERS = 10

private val StartedAt = io.ktor.util.AttributeKey<Long>("lobby.startedAt")

private fun ApplicationCall.clientIp(trustForwarded: Boolean): String {
    if (trustForwarded) {
        // O proxy (Traefik) acrescenta o IP real ao FIM da lista; entradas anteriores podem ser forjadas.
        request.headers["X-Forwarded-For"]?.split(',')?.lastOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return request.local.remoteAddress
}

/** Confere o segredo servico a servico; responde o erro e devolve `false` se nao vale. */
private suspend fun ApplicationCall.internalAllowed(expected: String?): Boolean {
    when {
        expected == null -> respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Rotas internas desativadas.", 503))
        !MessageDigest.isEqual(expected.toByteArray(), (request.headers[INTERNAL_SECRET_HEADER] ?: "").toByteArray()) ->
            respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Não autorizado.", 401))
        else -> return true
    }
    return false
}

/**
 * §18.7: confere o segredo do console de gerenciamento (admin-api) e a versao dos contratos `/internal/admin/...`
 * ([ADMIN_API_VERSION], §18.8). Cabecalho e valor do segredo PROPRIOS, diferentes de
 * [internalAllowed]/[INTERNAL_SECRET_HEADER]: nunca aceita o segredo servico a servico aqui, nem o contrario.
 */
private suspend fun ApplicationCall.adminAllowed(expected: String?): Boolean {
    when {
        expected == null -> respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Rotas administrativas desativadas.", 503))
        !MessageDigest.isEqual(expected.toByteArray(), (request.headers[ADMIN_SECRET_HEADER] ?: "").toByteArray()) ->
            respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Não autorizado.", 401))
        else -> {
            val remote = request.headers[ADMIN_API_VERSION_HEADER]?.toIntOrNull()
            if (remote == ADMIN_API_VERSION) return true
            val older = remote == null || remote < ADMIN_API_VERSION
            respondError(
                LobbyException(ErrorCode.VERSAO_INCOMPATIVEL, if (older) "Atualize o admin-api." else "Servidor em manutenção.", if (older) 426 else 503),
            )
        }
    }
    return false
}

/** §18.2/§18.7: jogadores online, a mesma conta usada pela lista de mesas e pelo Painel (nao duplicar a logica). */
private fun LobbyDeps.onlinePlayerIds(): Set<String> = guests.activeIds(ONLINE_WINDOW_MS) + service.connectedInGame()

/** Jogador "online" (§18.2): usou o token neste intervalo (a lista e a sala consultam a cada poucos segundos). */
private const val ONLINE_WINDOW_MS = 60_000L

/** §18.13: a cada quanto se confere se e hora do lembrete. */
private const val REMINDER_CHECK_MS = 60_000L

/** Quanto o pedido de confirmacao espera o e-mail sair. Menor que os 15 s do app. */
private const val CODE_WAIT_MS = 8_000L

private suspend fun ApplicationCall.respondError(e: LobbyException) {
    respondText(json.encodeToString(e.toApiError()), ContentType.Application.Json, HttpStatusCode.fromValue(e.status))
}

private suspend inline fun <reified T> ApplicationCall.respondJson(value: T, status: HttpStatusCode = HttpStatusCode.OK) {
    respondText(json.encodeToString(value), ContentType.Application.Json, status)
}

/** §18.8: toda mesa enviada ao APP sai na versao que ele declarou (o console de gerenciamento recebe a original). */
private suspend fun ApplicationCall.respondTable(table: TableView, status: HttpStatusCode = HttpStatusCode.OK) =
    respondJson(table.forProtocol(appVersion()), status)

private fun ApplicationCall.appVersion(): Int = request.headers[PROTOCOL_HEADER]?.toIntOrNull() ?: MIN_ONLINE_PROTOCOL_VERSION

/** Le o corpo com teto de tamanho (mesmo sem Content-Length) e decodifica. */
private suspend inline fun <reified T> ApplicationCall.receiveLimited(max: Int = LobbyLimits.MAX_BODY_BYTES): T {
    if ((request.contentLength() ?: 0L) > max) {
        lobbyError(ErrorCode.CORPO_GRANDE_DEMAIS, "Mensagem grande demais.", 413)
    }
    val bytes = receiveChannel().readRemaining(max + 1L).readByteArray()
    if (bytes.size > max) lobbyError(ErrorCode.CORPO_GRANDE_DEMAIS, "Mensagem grande demais.", 413)
    return try {
        json.decodeFromString<T>(if (bytes.isEmpty()) "{}" else bytes.decodeToString())
    } catch (e: Exception) {
        lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Mensagem inválida.", 400)
    }
}

/** §18.8: toda chamada de /api/lobby declara a versao do protocolo. */
private fun ApplicationCall.checkVersion(): Int {
    val remote = request.headers[PROTOCOL_HEADER]?.toIntOrNull()
        ?: lobbyError(ErrorCode.VERSAO_INCOMPATIVEL, "Atualize o aplicativo", 426)
    when (val r = checkProtocolVersion(remote)) {
        VersionCheck.Compatible -> Unit
        is VersionCheck.Incompatible ->
            lobbyError(ErrorCode.VERSAO_INCOMPATIVEL, r.message, if (remote < ONLINE_PROTOCOL_VERSION) 426 else 503)
    }
    return remote
}

private fun ApplicationCall.bearer(): String? =
    request.headers[HttpHeaders.Authorization]?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ")?.trim()

private fun ApplicationCall.seatParam(): Int =
    parameters["n"]?.toIntOrNull() ?: lobbyError(ErrorCode.LUGAR_INVALIDO, "Lugar inválido.", 400)

/** §18.7: so conta de e-mail e senha recebe os e-mails dos gatilhos. */
private val AdminAccountSummary.mailableEmail: String? get() = email.takeIf { kind == AccountKind.EMAIL }

/** Nome da conta: sem controles, ate o limite do nome; vazio vira "Jogador". */
internal fun accountName(raw: String?): String =
    raw.orEmpty().filterNot { it.isISOControl() }.trim().take(LobbyLimits.MAX_NAME).trim().ifEmpty { "Jogador" }

/** Site publico do jogo (online/site): unica origem que, por padrao, envia a inscricao de testador pelo navegador. */
val DEFAULT_PREVIEW_SIGNUP_ORIGINS = setOf("https://www.funnyandplay.com.br", "https://funnyandplay.com.br")

/** Le um formulario `application/x-www-form-urlencoded` com o mesmo teto de tamanho de [receiveLimited]. */
private suspend fun ApplicationCall.receiveFormLimited(): Map<String, String> {
    val max = LobbyLimits.MAX_BODY_BYTES
    if ((request.contentLength() ?: 0L) > max) lobbyError(ErrorCode.CORPO_GRANDE_DEMAIS, "Mensagem grande demais.", 413)
    val bytes = receiveChannel().readRemaining(max + 1L).readByteArray()
    if (bytes.size > max) lobbyError(ErrorCode.CORPO_GRANDE_DEMAIS, "Mensagem grande demais.", 413)
    return try {
        val params = parseQueryString(bytes.decodeToString())
        params.names().associateWith { params[it].orEmpty() }
    } catch (e: Exception) {
        lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Mensagem inválida.", 400)
    }
}

fun Application.lobbyModule(deps: LobbyDeps = LobbyDeps()) {
    // Log de acesso: metodo, caminho (sem query), status, IP usado no limite de taxa e o X-Forwarded-For bruto. Nunca o token.
    val accessLog = LoggerFactory.getLogger("lobby.access")
    install(
        createApplicationPlugin("LobbyAccessLog") {
            onCall { it.attributes.put(StartedAt, System.nanoTime()) }
            on(ResponseSent) { call ->
                if (call.request.path() == "/health") return@on
                val ms = call.attributes.getOrNull(StartedAt)?.let { (System.nanoTime() - it) / 1_000_000 }
                accessLog.info(
                    "{} {} {} ip={} xff={} {}ms",
                    call.request.httpMethod.value, call.request.path(), call.response.status()?.value,
                    call.clientIp(deps.trustForwardedFor), call.request.headers["X-Forwarded-For"] ?: "-", ms,
                )
            }
        },
    )
    val limiter = createApplicationPlugin("LobbyRateLimit") {
        onCall { call ->
            val path = call.request.uri
            if (path.startsWith("/api/lobby") || path.startsWith("/m/")) {
                val ip = rateLimitAddress(call.clientIp(deps.trustForwardedFor))
                var ok = deps.ipLimiter.allow("ip:$ip")
                if (ok && (path.startsWith("/api/lobby/guests") || path.startsWith("/api/lobby/accounts"))) ok = deps.guestLimiter.allow("guest:$ip")
                call.bearer()?.let { if (ok) ok = deps.tokenLimiter.allow("tok:" + GuestRegistry.hash(it)) }
                if (!ok) {
                    call.response.header(HttpHeaders.RetryAfter, "60")
                    call.respondError(LobbyException(ErrorCode.LIMITE_DE_TAXA, "Muitas requisições. Aguarde um instante.", 429))
                    return@onCall
                }
                // §18.2: so o aplicativo oficial. Versao diferente segue para a recusa "Atualize o aplicativo" (§18.8).
                val key = deps.appKey
                // Toda versao ACEITA precisa da assinatura (nunca so a atual: a antiga entraria sem ela).
                val accepted = call.request.headers[PROTOCOL_HEADER]?.toIntOrNull()?.let { checkProtocolVersion(it) } == VersionCheck.Compatible
                if (key != null && accepted && path.startsWith("/api/lobby") &&
                    !AppSignature.verify(
                        key, call.request.httpMethod.value, call.request.path(), call.request.headers[AppSignature.TIME_HEADER],
                        call.request.headers[AppSignature.SIGNATURE_HEADER], call.bearer(), deps.clock(),
                    )
                ) {
                    call.respondError(LobbyException(ErrorCode.APP_NAO_RECONHECIDO, "Aplicativo não reconhecido. Atualize o Tranca-Bot.", 401))
                }
            }
        }
    }
    install(limiter)

    if (deps.maintainEveryMs > 0) {
        launch {
            while (isActive) {
                delay(deps.maintainEveryMs)
                runCatching { deps.service.maintain() }
            }
        }
        launch {
            while (isActive) {
                delay(REMINDER_CHECK_MS)
                deps.notices.remind()
            }
        }
        launch(Dispatchers.IO) {
            while (isActive) {
                runCatching {
                    deps.history.purgeOld()
                    deps.missions.purgeOld()
                    deps.notices.purgeOld()
                    deps.reports.purgeOld()
                }
                    .onFailure { LoggerFactory.getLogger("lobby.history").warn("limpeza do historico falhou: {}", it.toString()) }
                delay(MatchHistory.PURGE_EVERY_MS)
            }
        }
    }

    suspend fun ApplicationCall.guarded(authenticated: Boolean = true, block: suspend (Guest) -> Unit) {
        try {
            val version = checkVersion()
            val guest = if (authenticated) {
                (bearer()?.let(deps.guests::authenticate))
                    ?: lobbyError(ErrorCode.NAO_AUTENTICADO, "Entre novamente.", 401)
            } else {
                Guest("", "")
            }
            if (authenticated) deps.service.seenVersion(guest.id, version)
            block(guest)
        } catch (e: LobbyException) {
            respondError(e)
        }
    }

    val service = deps.service
    /** Trabalho que continua depois da resposta. */
    val background = this

    fun codeUnavailable(): Nothing =
        lobbyError(ErrorCode.SERVICO_INDISPONIVEL, "Não foi possível enviar o código agora. Tente de novo em alguns minutos.", 503)

    /** Tudo que recusa um pedido de codigo (§18.1), sem olhar se a conta existe. */
    suspend fun ApplicationCall.checkCodeRequest(email: String, purpose: AccountCodePurpose): AccountCodeMailer {
        val mailer = deps.codeMailer?.takeIf { it.available() } ?: codeUnavailable()
        deps.codeRequests.check(rateLimitAddress(clientIp(deps.trustForwardedFor)), email, purpose)
        return mailer
    }

    /** Fora do pedido HTTP: a falha aqui vira `false` e log, nunca derruba o servico. */
    fun sendCode(mailer: AccountCodeMailer, purpose: AccountCodePurpose, account: () -> EmailAccountRegistry.Snapshot?) = async(Dispatchers.IO) {
        try {
            account()?.let { mailer.send(it.email, purpose, deps.codes.issue(it.id, purpose)) } ?: false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LoggerFactory.getLogger("lobby.codes").warn("codigo de conta nao gerado: {}", e::class.simpleName)
            false
        }
    }

    /** §18.1: a conta por e-mail de quem esta logado (convidado e Google nao tem e-mail nem senha aqui). */
    fun emailAccountOf(guest: Guest): EmailAccountRegistry.Snapshot = deps.emailAccounts.byId(guest.id)
        ?: lobbyError(ErrorCode.SEM_PERMISSAO, "Só para contas com e-mail e senha.", 403)

    /** Quem o Google diz que e; `null` = token recusado. */
    suspend fun googleUser(idToken: String): GoogleUser? {
        val verifier = deps.google
            ?: lobbyError(ErrorCode.LOGIN_INDISPONIVEL, "Entrar com o Google não está disponível neste servidor.", 503)
        return try {
            verifier.verify(idToken)
        } catch (e: InvalidIdTokenException) {
            LoggerFactory.getLogger("lobby.login").info("ID token recusado: {}", e.message)
            null
        } catch (e: JwksUnavailableException) {
            lobbyError(ErrorCode.LOGIN_INDISPONIVEL, "Não foi possível falar com o Google agora. Tente de novo.", 503)
        }
    }

    /** §18.1: confere a senha atual com a conta ja aberta. Nunca 401 (o app leria como sessao terminada). */
    suspend fun checkOwnPassword(accountId: String, password: String, action: String) {
        val attemptKey = "$action:$accountId" // chave propria: errar aqui nao bloqueia o login
        deps.loginAttempts.checkAllowed(attemptKey)
        if (!withContext(Dispatchers.Default) { deps.emailAccounts.checkPassword(accountId, password) }) {
            deps.loginAttempts.recordFailure(attemptKey)
            lobbyError(ErrorCode.SENHA_INCORRETA, "A senha atual não confere.", 400)
        }
        deps.loginAttempts.recordSuccess(attemptKey)
    }

    /**
     * §18.1: a conta de e-mail e senha em que este Google (ainda sem vinculo) deve entrar, ou `null` para criar outra. Une
     * sozinho so com o e-mail confirmado na conta E garantido pelo Google; senao pede a senha dela. Sem isso, quem
     * cadastrasse antes o e-mail de outra pessoa ficaria com acesso a conta dela.
     */
    suspend fun emailAccountToJoin(user: GoogleUser, req: GoogleLoginRequest): EmailAccountRegistry.Snapshot? {
        val account = user.email?.let(deps.emailAccounts::byEmail)?.takeUnless { req.separate } ?: return null
        val password = req.password
        if (password != null) {
            deps.loginAttempts.checkAllowed(account.email) // mesma chave do login: nao abre tentativas extras
            if (!withContext(Dispatchers.Default) { deps.emailAccounts.checkPassword(account.id, password) }) {
                deps.loginAttempts.recordFailure(account.email)
                lobbyError(ErrorCode.SENHA_INCORRETA, "A senha não confere.", 400)
            }
            deps.loginAttempts.recordSuccess(account.email)
        } else if (!account.confirmed || !user.emailGuaranteed) {
            lobbyError(ErrorCode.EMAIL_JA_CADASTRADO, "Já existe uma conta com esse e-mail.", 409)
        }
        return account
    }

    routing {
        get("/health") { call.respondJson(Health()) }
        get("/info") { call.respondJson(ServerInfo(SERVICE_NAME)) }
        // §18 (pedido 20/12/2026): mesmo health-check acima, mas sob /api/lobby, o unico prefixo exposto
        // publicamente (ingress/edge so repassam /m e /api/lobby - o /health de cima so serve pra sonda
        // interna do Kubernetes). Sem guarded{}/checkVersion: o app sonda sem token nem versao, igual ao /health.
        get("/api/lobby/health") { call.respondJson(Health()) }

        // Teste fechado da Google Play (pedido de 21/12/2026): a pagina www.funnyandplay.com.br/testadores envia
        // nome completo e e-mail. Rota PUBLICA, sem token, sem versao do protocolo e sem assinatura do app (quem
        // chama e o navegador; sem o cabecalho de protocolo o LobbyRateLimit nao pede a assinatura). Formulario
        // urlencoded de proposito: e um pedido "simples" do navegador (sem preflight OPTIONS); o CORS so devolve
        // Access-Control-Allow-Origin para as origens do site. Defesas: limite por IP e geral por hora (alem do
        // limite por minuto de /api/lobby), campo-isca "site" (robo que preenche nao grava nada) e resposta igual
        // para e-mail novo ou ja inscrito (nao revela quem ja se inscreveu). Risco aceito em
        // docs/seguranca-pendencias.md: sem CAPTCHA nem confirmacao por e-mail.
        post("/api/lobby/preview-testers") {
            val origin = call.request.headers[HttpHeaders.Origin]?.trimEnd('/')
            if (origin != null) {
                if (origin !in deps.previewSignupOrigins) {
                    return@post call.respondError(LobbyException(ErrorCode.REQUISICAO_INVALIDA, "Origem não permitida.", 403))
                }
                call.response.header(HttpHeaders.AccessControlAllowOrigin, origin)
                call.response.header(HttpHeaders.Vary, HttpHeaders.Origin)
            }
            try {
                val ip = rateLimitAddress(call.clientIp(deps.trustForwardedFor))
                if (!deps.previewSignupIpLimiter.allow("ip:$ip") || !deps.previewSignupLimiter.allow("todos")) {
                    call.response.header(HttpHeaders.RetryAfter, "3600")
                    lobbyError(ErrorCode.LIMITE_DE_TAXA, "Muitas inscrições agora. Tente de novo mais tarde.", 429)
                }
                val form = call.receiveFormLimited()
                if (form["site"].orEmpty().isNotEmpty()) {
                    LoggerFactory.getLogger("lobby.preview").info("inscricao de testador descartada (campo-isca preenchido)")
                    return@post call.respondJson(Health())
                }
                if (form["consentimento"] != "sim") {
                    lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Confirme que leu a Política de privacidade.", 400)
                }
                val name = normalizePreviewTesterName(form["nome"].orEmpty())
                val email = normalizePreviewTesterEmail(form["email"].orEmpty())
                val created = withContext(Dispatchers.IO) { deps.previewTesters.signUp(name, email, deps.clock()) }
                if (created) deps.recordEvent(PlayerEventType.TESTADOR_INSCRITO, email, name)
                // Nunca o e-mail nem o nome no log (dado pessoal).
                LoggerFactory.getLogger("lobby.preview").info("inscricao de testador recebida (nova: {})", created)
                call.respondJson(Health())
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }

        // Pagina do convite /m/<id>: desligada nesta fase (§18.2, sem convite); InvitePage fica para a mesa do jogador.

        post("/api/lobby/guests") {
            call.guarded(authenticated = false) {
                val req = call.receiveLimited<CreateGuestRequest>()
                call.respondJson(deps.guests.create(req.name), HttpStatusCode.Created)
            }
        }
        // §18.1 / plano 2.6: entrar com o Google. O ID token e verificado aqui; a carteira do convidado deste aparelho passa
        // para a conta se ela ainda nao tem carteira (§18.5). A resposta tem o token de sessao, no mesmo esquema do convidado.
        post("/api/lobby/accounts/google") {
            call.guarded(authenticated = false) {
                val req = call.receiveLimited<GoogleLoginRequest>()
                val user = googleUser(req.idToken)
                    ?: lobbyError(ErrorCode.NAO_AUTENTICADO, "Não foi possível confirmar a sua conta Google. Entre de novo.", 401)
                val guest = req.guestToken?.takeIf { it.isNotBlank() }?.let(deps.guests::authenticate)
                    ?.takeIf { !AccountLimits.isAccountId(it.id) }
                val link = deps.googleAccounts.find(user.accountId)
                val joining = if (link == null) emailAccountToJoin(user, req) else null
                val id = link?.accountId ?: joining?.id ?: user.accountId
                // §18.7: conta bloqueada nao loga de novo (so a partir desta tentativa; nao afeta sessoes ja abertas).
                if (deps.accountBlocks.isBlocked(id)) {
                    lobbyError(ErrorCode.CONTA_BLOQUEADA, "Esta conta foi bloqueada. Entre em contato com o suporte.", 403)
                }
                val account = link ?: withContext(Dispatchers.IO) {
                    deps.googleAccounts.link(user, id, joining?.name ?: accountName(req.name ?: guest?.name))
                }
                joining?.let { deps.emailAccounts.confirmEmail(it.id) }
                val migrated = deps.walletLinker?.let { linker ->
                    try {
                        linker.adopt(account.accountId, guest?.id)
                    } catch (e: EconomyGatewayException) {
                        lobbyError(ErrorCode.LOGIN_INDISPONIVEL, "Não foi possível abrir a sua carteira agora. Tente de novo.", 503)
                    }
                } ?: false
                val session = deps.guests.createSession(account.accountId, deps.emailAccounts.nameOf(account.accountId) ?: account.name)
                call.respondJson(
                    AccountLogin(
                        session.id, session.name, session.token, walletFromGuest = migrated, emailConfirmed = true,
                        kind = if (account.ownsAccount) AccountKind.GOOGLE else AccountKind.EMAIL,
                    ),
                )
            }
        }
        // §18.1 (mudanca de 02/11/2026): cadastro por e-mail e senha. Se a carteira nao puder ser aberta agora
        // (economia fora do ar), a conta ja existe com a senha escolhida: o jogador entra com "Entrar" depois,
        // que tenta a mesma adocao da carteira do convidado (idempotente, §18.5).
        post("/api/lobby/accounts/email/register") {
            call.guarded(authenticated = false) {
                val req = call.receiveLimited<EmailRegisterRequest>()
                val guest = req.guestToken?.takeIf { it.isNotBlank() }?.let(deps.guests::authenticate)
                    ?.takeIf { !AccountLimits.isAccountId(it.id) }
                if (normalizeEmail(req.email)?.let(deps.googleAccounts::hasAccountWith) == true) {
                    lobbyError(ErrorCode.EMAIL_JA_CADASTRADO, "Esse e-mail já entra com o Google.", 409)
                }
                // O bcrypt e CPU pesada de proposito: nao roda na thread que processa a chamada HTTP.
                val (id, name) = withContext(Dispatchers.Default) { deps.emailAccounts.register(req.email, req.password, req.name ?: guest?.name) }
                deps.recordEvent(PlayerEventType.CONTA_CRIADA, normalizeEmail(req.email), name)
                val migrated = deps.walletLinker?.let { linker ->
                    try {
                        linker.adopt(id, guest?.id)
                    } catch (e: EconomyGatewayException) {
                        lobbyError(ErrorCode.LOGIN_INDISPONIVEL, "Não foi possível abrir a sua carteira agora. Tente de novo entrando com a conta.", 503)
                    }
                } ?: false
                val session = deps.guests.createSession(id, name)
                call.respondJson(
                    AccountLogin(session.id, session.name, session.token, kind = AccountKind.EMAIL, walletFromGuest = migrated, emailConfirmed = false),
                    HttpStatusCode.Created,
                )
            }
        }
        // §18.1: entrar com e-mail e senha ja cadastrados. Forca bruta: tentativas erradas seguidas pelo mesmo
        // e-mail bloqueiam a chave por um tempo, alem do limite de taxa por IP/token (LobbyRateLimit acima).
        post("/api/lobby/accounts/email/login") {
            call.guarded(authenticated = false) {
                val req = call.receiveLimited<EmailLoginRequest>()
                val attemptKey = req.email.trim().lowercase(Locale.ROOT)
                deps.loginAttempts.checkAllowed(attemptKey)
                val (id, name) = try {
                    // O bcrypt e CPU pesada de proposito: nao roda na thread que processa a chamada HTTP.
                    withContext(Dispatchers.Default) { deps.emailAccounts.login(req.email, req.password) }
                } catch (e: LobbyException) {
                    if (e.code == ErrorCode.NAO_AUTENTICADO) deps.loginAttempts.recordFailure(attemptKey)
                    throw e
                }
                deps.loginAttempts.recordSuccess(attemptKey)
                // §18.7: so DEPOIS da senha confirmada (uma senha errada nunca revela se a conta esta bloqueada).
                if (deps.accountBlocks.isBlocked(id)) {
                    lobbyError(ErrorCode.CONTA_BLOQUEADA, "Esta conta foi bloqueada. Entre em contato com o suporte.", 403)
                }
                val guestId = req.guestToken?.takeIf { it.isNotBlank() }?.let(deps.guests::authenticate)?.id
                    ?.takeIf { !AccountLimits.isAccountId(it) }
                val migrated = deps.walletLinker?.let { linker ->
                    try {
                        linker.adopt(id, guestId)
                    } catch (e: EconomyGatewayException) {
                        lobbyError(ErrorCode.LOGIN_INDISPONIVEL, "Não foi possível abrir a sua carteira agora. Tente de novo.", 503)
                    }
                } ?: false
                val session = deps.guests.createSession(id, name)
                call.respondJson(
                    AccountLogin(
                        session.id, session.name, session.token, kind = AccountKind.EMAIL, walletFromGuest = migrated,
                        emailConfirmed = deps.emailAccounts.byId(id)?.confirmed ?: false,
                    ),
                )
            }
        }
        get("/api/lobby/accounts/email/me") {
            call.guarded { guest ->
                val google = deps.googleAccounts.account(guest.id)
                call.respondJson(
                    if (google != null) EmailAccountView(google.email.orEmpty(), confirmed = true, google = true, password = false, name = google.name)
                    else emailAccountOf(guest).let { EmailAccountView(it.email, it.confirmed, google = deps.googleAccounts.isLinked(it.id), name = it.name) },
                )
            }
        }
        // §18.1 "Esqueci a senha". A resposta sai ANTES de procurar a conta: nem o texto nem o tempo dizem se ela existe.
        post("/api/lobby/accounts/email/recover") {
            call.guarded(authenticated = false) {
                val email = normalizeEmail(call.receiveLimited<RecoverPasswordRequest>().email)
                    ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Informe um e-mail válido.", 400)
                val mailer = call.checkCodeRequest(email, AccountCodePurpose.RECUPERAR_SENHA)
                sendCode(mailer, AccountCodePurpose.RECUPERAR_SENHA) { deps.emailAccounts.byEmail(email) }
                call.respondJson(Health())
            }
        }
        post("/api/lobby/accounts/email/reset") {
            call.guarded(authenticated = false) {
                val req = call.receiveLimited<ResetWithCodeRequest>()
                validatePassword(req.newPassword) // antes do codigo: uma senha curta nao gasta tentativa
                val account = normalizeEmail(req.email)?.let(deps.emailAccounts::byEmail)
                // Sem conta, consulta o banco do mesmo jeito: o tempo da recusa e o mesmo.
                val ok = withContext(Dispatchers.IO) { deps.codes.redeem(account?.id ?: "-", AccountCodePurpose.RECUPERAR_SENHA, req.code) }
                if (account == null || !ok) lobbyError(ErrorCode.CODIGO_INVALIDO, "Código inválido ou vencido.", 400)
                withContext(Dispatchers.Default) { deps.emailAccounts.setPassword(account.id, req.newPassword) }
                deps.emailAccounts.confirmEmail(account.id)
                deps.guests.revokeSessions(account.id)
                deps.notices.forgetDevices(account.id)
                deps.loginAttempts.recordSuccess(account.email) // quem se bloqueou errando a senha antiga ja pode entrar
                call.respondJson(Health())
            }
        }
        post("/api/lobby/accounts/email/confirm/request") {
            call.guarded { guest ->
                val account = emailAccountOf(guest)
                if (!account.confirmed) {
                    val sending = sendCode(call.checkCodeRequest(account.email, AccountCodePurpose.CONFIRMAR_EMAIL), AccountCodePurpose.CONFIRMAR_EMAIL) { account }
                    // Aqui a conta e de quem pede: da para contar a falha. Demorou = segue em segundo plano.
                    if (withTimeoutOrNull(CODE_WAIT_MS) { sending.await() } == false) codeUnavailable()
                }
                call.respondJson(Health())
            }
        }
        post("/api/lobby/accounts/email/confirm") {
            call.guarded { guest ->
                val account = emailAccountOf(guest)
                val code = call.receiveLimited<ConfirmEmailRequest>().code
                if (!account.confirmed) {
                    if (!withContext(Dispatchers.IO) { deps.codes.redeem(account.id, AccountCodePurpose.CONFIRMAR_EMAIL, code) }) {
                        lobbyError(ErrorCode.CODIGO_INVALIDO, "Código inválido ou vencido.", 400)
                    }
                    deps.emailAccounts.confirmEmail(account.id)
                }
                call.respondJson(EmailAccountView(account.email, true, google = deps.googleAccounts.isLinked(account.id), name = account.name))
            }
        }
        // §18.1 "Trocar a senha": pede a atual mesmo com a sessao aberta; este aparelho continua dentro, os outros saem.
        post("/api/lobby/accounts/email/password") {
            call.guarded { guest ->
                val account = emailAccountOf(guest)
                val req = call.receiveLimited<ChangePasswordRequest>()
                validatePassword(req.newPassword)
                checkOwnPassword(account.id, req.currentPassword, "trocar")
                withContext(Dispatchers.Default) { deps.emailAccounts.setPassword(account.id, req.newPassword) }
                deps.codes.cancelRecovery(account.id)
                deps.guests.revokeOtherSessions(account.id, call.bearer().orEmpty())
                deps.notices.forgetDevices(account.id) // o deste volta ao abrir Jogar online
                call.respondJson(Health())
            }
        }
        // §18.1 "Excluir a conta": na hora e sem volta. Pede a senha ou o Google de novo, mesmo com a sessao aberta.
        post("/api/lobby/accounts/delete") {
            call.guarded { guest ->
                if (!AccountLimits.isAccountId(guest.id)) lobbyError(ErrorCode.SEM_PERMISSAO, "Só para quem tem conta.", 403)
                // §18.7: excluir e criar outra com o mesmo Google desfaria o bloqueio.
                if (deps.accountBlocks.isBlocked(guest.id)) {
                    lobbyError(ErrorCode.CONTA_BLOQUEADA, "Esta conta foi bloqueada. Entre em contato com o suporte.", 403)
                }
                val req = call.receiveLimited<DeleteAccountRequest>()
                val password = req.password
                val idToken = req.idToken
                when {
                    password != null -> checkOwnPassword(emailAccountOf(guest).id, password, "excluir")
                    idToken != null -> {
                        val user = googleUser(idToken)
                            ?: lobbyError(ErrorCode.LOGIN_INDISPONIVEL, "Não foi possível confirmar a sua conta Google. Tente de novo.", 400)
                        if (deps.googleAccounts.find(user.accountId)?.accountId != guest.id) {
                            lobbyError(ErrorCode.SEM_PERMISSAO, "Essa não é a conta do Google usada aqui.", 403)
                        }
                    }
                    else -> lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Informe a senha ou confirme com o Google.", 400)
                }
                try {
                    // Comecou, termina: o app fechado no meio do pedido nao deixa a conta pela metade.
                    withContext(NonCancellable) { deps.deleteAccount(guest.id) }
                } catch (e: EconomyGatewayException) {
                    lobbyError(ErrorCode.SERVICO_INDISPONIVEL, "Não foi possível excluir a conta agora. Tente de novo.", 503)
                }
                LoggerFactory.getLogger("lobby.accounts").info("conta excluida pelo jogador")
                call.respondJson(Health())
            }
        }
        // §18.1 "Sair da conta": encerra a sessao deste aparelho (so o token do pedido).
        delete("/api/lobby/session") {
            call.guarded { _ ->
                call.bearer()?.let(deps.guests::revokeToken)
                call.respondJson(Health())
            }
        }
        // §18.1 "Nome": um so no aparelho e no servidor. Quem ja esta sentado numa mesa continua nela com o de antes.
        put("/api/lobby/guests/me/name") {
            call.guarded { guest ->
                val raw = call.receiveLimited<PlayerName>().name
                if (raw.none { !it.isISOControl() && !it.isWhitespace() }) lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Informe um nome.", 400)
                val name = accountName(raw)
                if (name != guest.name) {
                    // §18.14: apps antigos mandam o nome do Perfil sempre de novo; recusar com erro os deixaria presos.
                    if (withContext(Dispatchers.IO) { deps.reports.isRemovedName(guest.id, name) }) return@guarded call.respondJson(PlayerName(guest.name))
                    if (!deps.renameLimiter.allow(guest.id)) {
                        lobbyError(ErrorCode.LIMITE_DE_TAXA, "Você trocou de nome muitas vezes. Tente de novo mais tarde.", 429)
                    }
                    withContext(Dispatchers.IO) { deps.rename(guest.id, name) }
                }
                call.respondJson(PlayerName(name))
            }
        }
        // §18.2: a foto do proprio jogador (reduzida no app) e a foto de outro jogador, so para quem tem token.
        put("/api/lobby/guests/me/photo") {
            call.guarded { guest ->
                val photo = call.receiveLimited<GuestPhoto>(LobbyLimits.MAX_PHOTO_BODY_BYTES).photoBase64
                // §18.14: a foto que a equipe apagou nao volta; o app a manda de novo a cada entrada no online.
                if (photo == null || !withContext(Dispatchers.IO) { deps.reports.isRemovedPhoto(guest.id, photo) }) deps.guests.setPhoto(guest.id, photo)
                call.respondJson(Health())
            }
        }
        get("/api/lobby/guests/{id}/photo") {
            call.guarded { _ ->
                val photo = deps.guests.photo(call.parameters["id"].orEmpty())
                    ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Sem foto.", 404)
                call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
                call.respondJson(GuestPhoto(photo))
            }
        }
        // §18.9 (fase 4): amigos e presenca. Todas exigem conta (deps.friends.requireAccount).
        get("/api/lobby/friends/code") {
            call.guarded { guest -> call.respondJson(FriendCodeView(deps.friends.codeOf(guest.id))) }
        }
        get("/api/lobby/friends") {
            call.guarded { guest ->
                deps.friends.requireAccount(guest.id)
                val onlineIds = deps.onlinePlayerIds()
                val playing = service.connectedInGame()
                fun view(info: FriendRegistry.RequestInfo) = FriendRequestView(info.id, info.otherAccountId, deps.friendAccountName(info.otherAccountId))
                call.respondJson(
                    FriendsOverview(
                        received = deps.friends.receivedRequests(guest.id).map(::view),
                        sent = deps.friends.sentRequests(guest.id).map(::view),
                        friends = deps.friends.friendsOf(guest.id).map { id ->
                            FriendView(
                                id, deps.friendAccountName(id),
                                photoUrl = deps.photoUrl(id),
                                online = id in onlineIds,
                                playing = id in playing,
                            )
                        },
                        invites = service.pendingInvites(guest.id).map { (t, invite) -> TableInviteView(invite.id, t.id, t.name, invite.seat, invite.fromAccountId, invite.fromName) },
                        blocked = deps.friends.blockedOf(guest.id).map { BlockedPlayerView(it, deps.friendAccountName(it)) },
                        listedInRecent = deps.friends.listedInRecent(guest.id),
                    ),
                )
            }
        }
        post("/api/lobby/friends/requests") {
            call.guarded { guest ->
                deps.friends.requireAccount(guest.id)
                val req = call.receiveLimited<AddFriendRequest>()
                if (!deps.friendAddLimiter.allow(guest.id) || !deps.friendAddIpLimiter.allow(rateLimitAddress(call.clientIp(deps.trustForwardedFor)))) {
                    lobbyError(ErrorCode.LIMITE_DE_TAXA, "Muitos pedidos de amizade. Tente de novo mais tarde.", 429)
                }
                val target = when (val id = req.accountId) {
                    null -> deps.friends.accountOfCode(req.code) ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Código de amigo inválido.", 400)
                    // So quem esta na lista dos recentes pode ser pedido sem o codigo.
                    else -> id.takeIf { deps.recentPlayers(guest.id).any { p -> p.accountId == it } }
                        ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Esse jogador não está mais na lista.", 400)
                }
                val pending = deps.friends.request(guest.id, target)
                call.respondJson(Health())
                // §18.9: o pedido de quem foi bloqueado parece enviado, mas nao chega.
                if (pending && !deps.friends.hasBlocked(target, guest.id)) background.launch { deps.notices.friendRequest(guest.id, guest.name, target) }
            }
        }
        get("/api/lobby/friends/recent") {
            call.guarded { guest ->
                deps.friends.requireAccount(guest.id)
                call.respondJson(RecentPlayersView(deps.recentPlayers(guest.id)))
            }
        }
        post("/api/lobby/friends/blocks") {
            call.guarded { guest ->
                val target = call.receiveLimited<BlockPlayerRequest>().accountId
                deps.friends.requireAccount(guest.id)
                if (!deps.accountExists(target)) lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Jogador não encontrado.", 404)
                deps.friends.block(guest.id, target)
                service.dropInvitesBetween(guest.id, target)
                call.respondJson(Health())
            }
        }
        delete("/api/lobby/friends/blocks/{id}") {
            call.guarded { guest ->
                deps.friends.unblock(guest.id, call.parameters["id"].orEmpty())
                call.respondJson(Health())
            }
        }
        put("/api/lobby/friends/settings") {
            call.guarded { guest ->
                deps.friends.setListedInRecent(guest.id, call.receiveLimited<FriendSettings>().listedInRecent)
                call.respondJson(Health())
            }
        }
        post("/api/lobby/friends/requests/{id}/accept") {
            call.guarded { guest ->
                deps.friends.accept(guest.id, call.parameters["id"].orEmpty())
                call.respondJson(Health())
            }
        }
        post("/api/lobby/friends/requests/{id}/reject") {
            call.guarded { guest ->
                deps.friends.reject(guest.id, call.parameters["id"].orEmpty())
                call.respondJson(Health())
            }
        }
        delete("/api/lobby/friends/{id}") {
            call.guarded { guest ->
                deps.friends.remove(guest.id, call.parameters["id"].orEmpty())
                call.respondJson(Health())
            }
        }
        // §18.9: aceita um convite de mesa entrando pela MESMA regra de corrida de join() (§18.2).
        post("/api/lobby/friends/invites/{id}/accept") {
            call.guarded { guest -> call.respondTable(service.acceptInvite(guest, call.parameters["id"].orEmpty())) }
        }

        // Fase 5 (docs/plano-xp.md): nivel de desempenho no SERVIDOR (so Jogos online verificados; nunca soma com
        // o nivel local do aparelho). Exige conta, mesma restricao de amigos (deps.friends.requireAccount).
        get("/api/lobby/xp/me") {
            call.guarded { guest ->
                deps.friends.requireAccount(guest.id)
                val standing = withContext(Dispatchers.IO) { deps.history.standings(listOf(guest.id)).getValue(guest.id) }
                call.respondJson(deps.xp.levelOf(guest.id).copy(progress = LevelRules.progress(standing.points)))
            }
        }
        // §18.11: ranking entre amigos, so com o que o SERVIDOR apurou. Sai na ordem do desempenho (estrelas, depois
        // Dificil, depois Medio), a unica do app antigo; o novo reordena conforme a aba.
        get("/api/lobby/xp/ranking") {
            call.guarded { guest ->
                deps.friends.requireAccount(guest.id)
                val friendIds = deps.friends.friendsOf(guest.id)
                val standings = withContext(Dispatchers.IO) { deps.history.standings(friendIds + guest.id) }
                fun entry(id: String, name: String) = deps.rankingEntry(id, name, standings.getValue(id))
                val friends = friendIds.map { entry(it, deps.friendAccountName(it)) }
                    .sortedWith(
                        compareByDescending<XpRankingEntry> { it.stars ?: -1 }
                            .thenByDescending { it.hardLevel ?: -1.0 }
                            .thenByDescending { it.mediumLevel ?: -1.0 },
                    )
                call.respondJson(XpRankingView(entry(guest.id, guest.name), friends))
            }
        }

        // §18.11: a pagina de um amigo. So para quem e amigo agora.
        get("/api/lobby/friends/{id}") {
            call.guarded { guest ->
                deps.friends.requireAccount(guest.id)
                val id = call.parameters["id"].orEmpty()
                if (!deps.friends.isFriend(guest.id, id)) lobbyError(ErrorCode.SEM_PERMISSAO, "Vocês não são mais amigos.", 403)
                val (standing, together) = withContext(Dispatchers.IO) {
                    deps.history.standings(listOf(id)).getValue(id) to deps.history.together(guest.id, id)
                }
                call.respondJson(FriendPageView(deps.rankingEntry(id, deps.friendAccountName(id), standing), id in deps.onlinePlayerIds(), together, playing = id in service.connectedInGame()))
            }
        }

        // §18.10: os jogos online da propria conta, apurados pelo servidor.
        get("/api/lobby/history/me") {
            call.guarded { guest ->
                call.respondJson(withContext(Dispatchers.IO) { deps.history.of(guest.id, call.request.queryParameters["cursor"]) })
            }
        }

        // §18.12: missoes do dia e da semana.
        // §18.13: avisos no celular. O aparelho e da conta; as escolhas valem para todos os aparelhos dela.
        put("/api/lobby/notices/device") {
            call.guarded { guest -> call.respondJson(deps.notices.register(guest.id, call.receiveLimited<NoticeDevice>().token)) }
        }
        post("/api/lobby/notices/device/remove") {
            call.guarded { guest ->
                deps.notices.unregister(guest.id, call.receiveLimited<NoticeDevice>().token)
                call.respondJson(Health())
            }
        }
        put("/api/lobby/notices/settings") {
            call.guarded { guest -> call.respondJson(deps.notices.setSettings(guest.id, call.receiveLimited<NoticeSettings>())) }
        }
        // §18.14: termos de uso e denuncia de jogador, para conta e convidado.
        put("/api/lobby/terms") {
            call.guarded { guest ->
                val version = call.receiveLimited<AcceptTermsRequest>().version
                call.respondJson(withContext(Dispatchers.IO) { deps.acceptTerms(guest.id, version) })
            }
        }
        post("/api/lobby/reports") {
            call.guarded { guest ->
                deps.report(guest, call.receiveLimited<ReportPlayerRequest>(), rateLimitAddress(call.clientIp(deps.trustForwardedFor)))
                call.respondJson(Health())
            }
        }
        get("/api/lobby/missions") {
            call.guarded { guest -> call.respondJson(withContext(Dispatchers.IO) { deps.missions.of(guest.id) }) }
        }
        post("/api/lobby/missions/claim") {
            call.guarded { guest ->
                val req = call.receiveLimited<ClaimMissionRequest>()
                call.respondJson(deps.missions.claim(guest.id, req.id, req.period))
            }
        }

        post("/api/lobby/tables") {
            call.guarded { guest ->
                val req = call.receiveLimited<CreateTableRequest>()
                call.respondTable(service.createTable(guest, req.rules), HttpStatusCode.Created)
            }
        }
        // §18.2: todas as mesas do servidor e quantos jogadores estao online.
        get("/api/lobby/tables") {
            call.guarded { _ -> call.respondJson(service.list(deps.onlinePlayerIds().size).forProtocol(call.appVersion())) }
        }
        get("/api/lobby/tables/{id}") {
            call.guarded { guest -> call.respondTable(service.get(guest, call.parameters["id"].orEmpty())) }
        }
        delete("/api/lobby/tables/{id}") {
            call.guarded { guest ->
                val id = call.parameters["id"].orEmpty()
                // §18.4: encerrar uma mesa EM_JOGO manda o game-service encerrar a partida ANTES de marcar ENCERRADA; se ele
                // nao responde, a mesa segue EM_JOGO (o lobby nunca diz "encerrada" com o jogo rodando).
                val gateway = deps.gateway
                if (gateway != null && service.closeNeedsGame(guest, id)) {
                    try {
                        gateway.closeMatch(TableId.normalize(id) ?: id, guest.id)
                    } catch (e: GameGatewayException) {
                        lobbyError(ErrorCode.PARTIDA_INDISPONIVEL, "Não foi possível encerrar a partida agora. Tente de novo.", 503)
                    }
                }
                call.respondTable(service.close(guest, id))
            }
        }
        post("/api/lobby/tables/{id}/join") {
            call.guarded { guest ->
                // §18.7: conta bloqueada nao entra em mesa NOVA (uma partida ja em andamento nao e afetada; esta
                // rota so cobre entrar num assento, nunca a mesa onde a conta ja esta sentada).
                if (deps.accountBlocks.isBlocked(guest.id)) {
                    lobbyError(ErrorCode.CONTA_BLOQUEADA, "Esta conta foi bloqueada. Entre em contato com o suporte.", 403)
                }
                val req = call.receiveLimited<JoinRequest>()
                val id = call.parameters["id"].orEmpty()
                deps.economy?.let { eco ->
                    // §18.2: so ocupa um assento quem tem saldo >= aposta da mesa. Conferido fora da trava do lobby.
                    val table = service.get(guest, id)
                    val bet = table.rules.bet
                    if (bet > 0 && table.seats.none { it.guestId == guest.id }) {
                        val balance = try {
                            eco.balance(guest.id)
                        } catch (e: EconomyGatewayException) {
                            lobbyError(ErrorCode.PARTIDA_INDISPONIVEL, "Não foi possível conferir o seu saldo agora. Tente de novo.", 503)
                        }
                        if (balance < bet) {
                            lobbyError(ErrorCode.SALDO_INSUFICIENTE, "Saldo insuficiente: a aposta desta mesa é de $bet moedas.", 409)
                        }
                    }
                }
                call.respondTable(service.join(guest, id, req.seat))
            }
        }
        post("/api/lobby/tables/{id}/move") {
            call.guarded { guest ->
                val seat = call.receiveLimited<JoinRequest>().seat
                    ?: lobbyError(ErrorCode.LUGAR_INVALIDO, "Escolha um lugar.", 400)
                call.respondTable(service.move(guest, call.parameters["id"].orEmpty(), seat))
            }
        }
        // 3.23: sortear robos nos lugares livres e trocar lugares, antes do jogo (so o anfitriao).
        post("/api/lobby/tables/{id}/robots") {
            call.guarded { guest -> call.respondTable(service.fillRobots(guest, call.parameters["id"].orEmpty())) }
        }
        post("/api/lobby/tables/{id}/swap") {
            call.guarded { guest ->
                val req = call.receiveLimited<SwapSeatsRequest>()
                call.respondTable(service.swapSeats(guest, call.parameters["id"].orEmpty(), req.from, req.to))
            }
        }
        // 3.23 (pedido 20/12/2026): colocar um robo escolhido (nao sorteado) num lugar VAGO.
        post("/api/lobby/tables/{id}/robot") {
            call.guarded { guest ->
                val req = call.receiveLimited<PlaceRobotRequest>()
                call.respondTable(service.placeRobot(guest, call.parameters["id"].orEmpty(), req.seat, req.profile))
            }
        }
        post("/api/lobby/tables/{id}/leave") {
            call.guarded { guest -> call.respondTable(service.leave(guest, call.parameters["id"].orEmpty())) }
        }
        post("/api/lobby/tables/{id}/host") {
            call.guarded { guest ->
                val req = call.receiveLimited<PassHostRequest>()
                call.respondTable(service.passHost(guest, call.parameters["id"].orEmpty(), req.seat))
            }
        }
        // §18.9 (fase 4): convidar um amigo para um lugar livre desta mesa. A amizade e conferida aqui (o
        // lobby-service de mesas nao conhece o grafo de amigos); quem convida precisa estar sentado na mesa.
        post("/api/lobby/tables/{id}/invites") {
            call.guarded { guest ->
                deps.friends.requireAccount(guest.id)
                val req = call.receiveLimited<TableInviteRequest>()
                if (!deps.friends.isFriend(guest.id, req.toAccountId)) {
                    lobbyError(ErrorCode.SEM_PERMISSAO, "Só pode convidar quem é seu amigo.", 403)
                }
                val toName = deps.friendAccountName(req.toAccountId)
                call.respondTable(service.sendInvite(guest, call.parameters["id"].orEmpty(), req.seat, req.toAccountId, toName))
                background.launch { deps.notices.tableInvite(guest.id, guest.name, req.toAccountId) }
            }
        }
        post("/api/lobby/tables/{id}/seats/{n}/remove") {
            call.guarded { guest ->
                call.respondTable(service.removeHuman(guest, call.parameters["id"].orEmpty(), call.seatParam()))
            }
        }
        post("/api/lobby/tables/{id}/start") {
            call.guarded { guest ->
                val id = call.parameters["id"].orEmpty()
                val gateway = deps.gateway
                if (gateway == null) {
                    service.beginStart(guest, id)
                    call.respondTable(service.commitStart(id))
                } else {
                    // §18.3: pede a partida ao game-service (rede interna) ANTES de marcar EM_JOGO. Falhou = mesa ABERTA.
                    val plan = service.beginStart(guest, id)
                    var committed = false
                    try {
                        try {
                            gateway.createMatch(plan)
                        } catch (e: GameGatewayException) {
                            if (e.status != null && e.status in 400..499) {
                                lobbyError(ErrorCode.REQUISICAO_INVALIDA, "O servidor de jogo não aceitou as regras desta mesa.", 400)
                            }
                            lobbyError(ErrorCode.PARTIDA_INDISPONIVEL, "Não foi possível iniciar a partida agora. A mesa continua aberta; tente de novo.", 503)
                        }
                        val view = service.commitStart(id)
                        committed = true
                        call.respondTable(view)
                    } finally {
                        if (!committed) service.abortStart(id)
                    }
                }
            }
        }

        // Servico a servico (game-service): o jogo terminou/foi encerrado; a mesa EM_JOGO vira ENCERRADA (§18.4).
        post("/internal/tables/{id}/ended") {
            val expected = deps.internalSecret
            when {
                expected == null -> call.respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Rotas internas desativadas.", 503))
                !MessageDigest.isEqual(expected.toByteArray(), (call.request.headers[INTERNAL_SECRET_HEADER] ?: "").toByteArray()) ->
                    call.respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Não autorizado.", 401))
                else -> try {
                    call.receiveLimited<MatchEndedNotice>()
                    service.matchEnded(call.parameters["id"].orEmpty())
                    call.respondJson(Health())
                } catch (e: LobbyException) {
                    call.respondError(e)
                }
            }
        }

        // Servico a servico (game-service): quem esta conectado/abandonou; base da sucessao do anfitriao (§18.2).
        post("/internal/tables/{id}/presence") {
            if (!call.internalAllowed(deps.internalSecret)) return@post
            try {
                val notice = call.receiveLimited<PresenceNotice>()
                service.presence(call.parameters["id"].orEmpty(), notice.connected.toSet(), notice.abandoned.toSet(), notice.replacements)
                call.respondJson(Health())
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }

        // Servico a servico (game-service): relato de XP de um Jogo online terminado (Fase 5, docs/plano-xp.md).
        post("/internal/xp/accounts/{id}/report") {
            if (!call.internalAllowed(deps.internalSecret)) return@post
            try {
                val req = call.receiveLimited<XpMatchReportRequest>()
                val id = call.parameters["id"].orEmpty()
                // Conta excluida enquanto o jogo seguia (§18.1): nao ha de quem guardar o nivel.
                if (deps.accountExists(id)) deps.xp.report(id, req.matchId, req.medium, req.hard)
                call.respondJson(Health())
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }

        // §18.10 (game-service): resumo de um jogo terminado. Repetir o mesmo jogo responde ok e nao muda nada.
        post("/internal/matches/result") {
            if (!call.internalAllowed(deps.internalSecret)) return@post
            try {
                val report = call.receiveLimited<MatchResultReport>()
                withContext(Dispatchers.IO) { deps.history.record(report) }
                call.respondJson(Health())
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }

        // Suporte, a mao (§18.1), para quem nao consegue usar "Esqueci a senha". Gera uma senha
        // temporaria nova para a conta do [email] informado; a antiga deixa de valer. Sem tela nem API publica.
        post("/internal/lobby/accounts/reset-password") {
            if (!call.internalAllowed(deps.internalSecret)) return@post
            try {
                val req = call.receiveLimited<ResetPasswordRequest>()
                val temp = withContext(Dispatchers.Default) { deps.emailAccounts.resetPassword(req.email) }
                    ?: return@post call.respondError(LobbyException(ErrorCode.REQUISICAO_INVALIDA, "Conta não encontrada.", 404))
                call.respondJson(ResetPasswordResponse(temp))
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }

        // Servico a servico (game-service): de quem e este token? Protegido pelo segredo; o ingress nao expoe /internal.
        post("/internal/guests/resolve") {
            val expected = deps.internalSecret
            when {
                expected == null -> call.respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Rotas internas desativadas.", 503))
                !MessageDigest.isEqual(expected.toByteArray(), (call.request.headers[INTERNAL_SECRET_HEADER] ?: "").toByteArray()) ->
                    call.respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Não autorizado.", 401))
                else -> {
                    val guest = try {
                        call.receiveLimited<ResolveGuestRequest>().token.let(deps.guests::authenticate)
                    } catch (e: LobbyException) {
                        return@post call.respondError(e)
                    }
                    if (guest == null) {
                        call.respondError(LobbyException(ErrorCode.NAO_AUTENTICADO, "Token inválido.", 404))
                    } else {
                        call.respondJson(ResolvedGuest(guest.id, guest.name))
                    }
                }
            }
        }

        // Console de gerenciamento (admin-api), so LEITURA (§18.7). Segredo PROPRIO: ver [adminAllowed].
        get("/internal/admin/stats") {
            if (!call.adminAllowed(deps.adminSecret)) return@get
            call.respondJson(service.stats(deps.onlinePlayerIds().size))
        }
        get("/internal/admin/accounts") {
            if (!call.adminAllowed(deps.adminSecret)) return@get
            val q = call.request.queryParameters["q"].orEmpty().take(AccountLimits.MAX_EMAIL)
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 20
            val offset = call.request.queryParameters["offset"]?.toIntOrNull() ?: 0
            val (total, page) = deps.adminAccounts.search(q, limit, offset)
            call.respondJson(AdminAccountsPage(total, page))
        }
        get("/internal/admin/accounts/{id}") {
            if (!call.adminAllowed(deps.adminSecret)) return@get
            val id = call.parameters["id"].orEmpty()
            // Mesmo codigo e status da rota interna de reset de senha (§18.1) para conta inexistente: nao ha um
            // ErrorCode so para isto (adicionar um novo valor ao enum compartilhado quebraria o `when` exaustivo
            // do app em OnlineProblem.kt, que nao e deste agente mudar).
            val summary = deps.adminAccounts.detail(id)
                ?: return@get call.respondError(LobbyException(ErrorCode.REQUISICAO_INVALIDA, "Conta não encontrada.", 404))
            val tables = service.currentTablesOf(id)
            call.respondJson(
                AdminAccountDetail(
                    summary.id, summary.kind, summary.name, summary.email, summary.createdMs, summary.lastSeenMs,
                    summary.blocked, tables,
                ),
            )
        }

        // §18.7 "Bloquear conta": impede logar de novo e entrar em mesa nova; nao ejeta de partida em andamento
        // nem invalida tokens ja emitidos (isso e /revoke-sessions, acao independente). Idempotente.
        post("/internal/admin/accounts/{id}/block") {
            if (!call.adminAllowed(deps.adminSecret)) return@post
            try {
                val id = call.accountIdParam()
                val reason = call.receiveLimited<AdminBlockRequest>().reason
                deps.blockAccount(id, reason)
                call.respondJson(Health())
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }
        post("/internal/admin/accounts/{id}/unblock") {
            if (!call.adminAllowed(deps.adminSecret)) return@post
            try {
                val id = call.accountIdParam()
                val wasBlocked = deps.accountBlocks.isBlocked(id)
                deps.accountBlocks.unblock(id)
                if (wasBlocked) deps.adminAccounts.detail(id)?.let { deps.recordEvent(PlayerEventType.CONTA_DESBLOQUEADA, it.mailableEmail, it.name) }
                LoggerFactory.getLogger("lobby.admin").info("conta {} desbloqueada", id)
                call.respondJson(Health())
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }
        // §18.7 "Encerrar sessões": invalida os tokens vivos da conta, SEM bloquear logins futuros (acao
        // independente do bloqueio acima).
        post("/internal/admin/accounts/{id}/revoke-sessions") {
            if (!call.adminAllowed(deps.adminSecret)) return@post
            try {
                val id = call.accountIdParam()
                val revoked = deps.guests.revokeSessions(id)
                deps.notices.forgetDevices(id)
                LoggerFactory.getLogger("lobby.admin").info("sessoes da conta {} encerradas ({} token(s))", id, revoked)
                call.respondJson(AdminRevokeSessionsResponse(revoked))
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }
        // §18.7 "Redefinir senha": gera uma senha temporaria nova para uma conta de e-mail e, na MESMA chamada,
        // revoga as sessoes vivas dela (risco (5) do docs/seguranca-pendencias.md, corrigido em 01/12/2026). 404
        // se a conta nao existir ou nao for de e-mail (Google/convidado nao tem senha). O bcrypt (CPU pesada de
        // proposito) nao roda na thread que processa a chamada HTTP.
        post("/internal/admin/accounts/{id}/reset-password") {
            if (!call.adminAllowed(deps.adminSecret)) return@post
            try {
                val id = call.accountIdParam()
                val temp = withContext(Dispatchers.Default) { deps.emailAccounts.resetPasswordById(id) }
                    ?: return@post call.respondError(LobbyException(ErrorCode.REQUISICAO_INVALIDA, "Conta não encontrada.", 404))
                val revoked = deps.guests.revokeSessions(id)
                deps.notices.forgetDevices(id)
                deps.codes.cancelRecovery(id)
                deps.adminAccounts.detail(id)?.let { deps.recordEvent(PlayerEventType.SENHA_REDEFINIDA, it.email, it.name) }
                LoggerFactory.getLogger("lobby.admin").info("senha da conta {} redefinida ({} sessao(oes) encerrada(s))", id, revoked)
                call.respondJson(AdminResetPasswordResponse(temp, revoked))
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }

        // Console de gerenciamento (admin-api), tela Mesas (§18.7). Em QUALQUER estado (ao contrario da lista
        // publica /api/lobby/tables, que nunca mostra ENCERRADA); reaproveita TableView/TableListView.
        get("/internal/admin/tables") {
            if (!call.adminAllowed(deps.adminSecret)) return@get
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 20
            val offset = call.request.queryParameters["offset"]?.toIntOrNull() ?: 0
            val (total, page) = service.adminTables(limit, offset)
            call.respondJson(AdminTablesPage(total, page))
        }
        get("/internal/admin/tables/{id}") {
            if (!call.adminAllowed(deps.adminSecret)) return@get
            try {
                call.respondJson(service.adminTable(call.parameters["id"].orEmpty()))
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }
        // §18.7 "Encerrar mesa travada": idempotente (ENCERRADA fica como esta). Mesa EM_JOGO: avisa o
        // game-service pelo caminho do OPERADOR (§18.4, decisao de 03/11/2026 - ninguem e punido, a aposta de
        // todos os humanos volta, aviso honesto aos conectados) ANTES de marcar ENCERRADA no lobby, como o
        // DELETE do anfitriao faz com o caminho dele.
        post("/internal/admin/tables/{id}/close") {
            if (!call.adminAllowed(deps.adminSecret)) return@post
            try {
                val id = call.parameters["id"].orEmpty()
                val reason = call.receiveLimited<AdminCloseTableRequest>().reason
                val current = service.adminTable(id)
                if (current.state == TableState.EM_JOGO) {
                    val gateway = deps.gateway
                        ?: lobbyError(ErrorCode.SERVICO_INDISPONIVEL, "Encerrar mesa em jogo não está disponível neste servidor.", 503)
                    try {
                        gateway.closeByOperator(id, reason)
                    } catch (e: GameGatewayException) {
                        lobbyError(ErrorCode.SERVICO_INDISPONIVEL, "Não foi possível encerrar a partida agora. Tente de novo.", 503)
                    }
                }
                LoggerFactory.getLogger("lobby.admin").info("mesa {} encerrada pelo operador (motivo: {})", id, reason ?: "-")
                call.respondJson(service.adminClose(id))
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }

        // §18.7 "Gatilhos de envio": o admin-api busca os eventos, grava do lado dele e so entao confirma.
        get("/internal/admin/events") {
            if (!call.adminAllowed(deps.adminSecret)) return@get
            val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 100).coerceIn(1, 200)
            call.respondJson(PlayerEventsResponse(withContext(Dispatchers.IO) { deps.events.pending(limit) }))
        }
        post("/internal/admin/events/ack") {
            if (!call.adminAllowed(deps.adminSecret)) return@post
            try {
                val ids = call.receiveLimited<AckPlayerEventsRequest>().ids
                withContext(Dispatchers.IO) { deps.events.ack(ids) }
                call.respondJson(Health())
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }

        // Console de gerenciamento, tela Testadores (21/12/2026): inscricoes do teste fechado da Google Play.
        // §18.14: fila de denuncias.
        get("/internal/admin/reports") {
            if (!call.adminAllowed(deps.adminSecret)) return@get
            val status = ReportStatus.entries.firstOrNull { it.name == call.request.queryParameters["status"] }
                ?: return@get call.respondError(LobbyException(ErrorCode.REQUISICAO_INVALIDA, "Situação inválida.", 400))
            val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 20).coerceIn(1, 50)
            val offset = (call.request.queryParameters["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
            call.respondJson(withContext(Dispatchers.IO) { deps.adminReports(status, limit, offset) })
        }
        post("/internal/admin/reports/{id}/decide") {
            if (!call.adminAllowed(deps.adminSecret)) return@post
            try {
                val id = call.parameters["id"]?.toLongOrNull() ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Denúncia inválida.", 400)
                val req = call.receiveLimited<AdminDecideReportRequest>()
                call.respondJson(AdminDecidedReport(deps.decideReport(id, req.outcome, req.reason)))
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }
        get("/internal/admin/preview-testers") {
            if (!call.adminAllowed(deps.adminSecret)) return@get
            val statusParam = call.request.queryParameters["status"].orEmpty()
            val status = if (statusParam.isEmpty()) null else PreviewTesterStatus.entries.firstOrNull { it.name == statusParam }
                ?: return@get call.respondError(LobbyException(ErrorCode.REQUISICAO_INVALIDA, "Situação inválida.", 400))
            val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 50).coerceIn(1, 200)
            val offset = (call.request.queryParameters["offset"]?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val page = withContext(Dispatchers.IO) {
                val (total, testers) = deps.previewTesters.list(status, limit, offset)
                AdminPreviewTestersPage(total, deps.previewTesters.counts(), testers)
            }
            call.respondJson(page)
        }
        put("/internal/admin/preview-testers/{id}") {
            if (!call.adminAllowed(deps.adminSecret)) return@put
            try {
                val id = call.parameters["id"]?.toLongOrNull()
                    ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Inscrição inválida.", 400)
                val req = call.receiveLimited<AdminUpdatePreviewTesterRequest>()
                val name = normalizePreviewTesterName(req.name)
                val email = normalizePreviewTesterEmail(req.email)
                when (val r = withContext(Dispatchers.IO) { deps.previewTesters.update(id, name, email, req.status, deps.clock()) }) {
                    is PreviewTesterStore.UpdateResult.Updated -> {
                        if (r.statusChanged) testerEvent(req.status)?.let { deps.recordEvent(it, r.tester.email, r.tester.name) }
                        LoggerFactory.getLogger("lobby.admin").info("inscricao de testador {} editada (situacao: {})", id, req.status)
                        call.respondJson(r.tester)
                    }
                    PreviewTesterStore.UpdateResult.NotFound ->
                        call.respondError(LobbyException(ErrorCode.REQUISICAO_INVALIDA, "Inscrição não encontrada.", 404))
                    PreviewTesterStore.UpdateResult.EmailTaken ->
                        call.respondError(LobbyException(ErrorCode.REQUISICAO_INVALIDA, "Este e-mail já está em outra inscrição.", 409))
                }
            } catch (e: LobbyException) {
                call.respondError(e)
            }
        }
    }
}

/** Id de conta nas rotas administrativas (§18.7): nao vazio, dentro de um tamanho razoavel. */
private fun ApplicationCall.accountIdParam(): String {
    val id = parameters["id"].orEmpty()
    if (id.isBlank() || id.length > 128) lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Conta inválida.", 400)
    return id
}
