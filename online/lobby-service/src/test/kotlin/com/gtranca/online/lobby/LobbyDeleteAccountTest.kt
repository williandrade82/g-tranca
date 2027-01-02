package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountCodePurpose
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.DeleteAccountRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GameEndReason
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PlayerEventType
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.util.Base64

/** §18.1 "Excluir a conta" (01/01/2027): na hora, sem volta e sem deixar nada da pessoa no banco. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LobbyDeleteAccountTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }
    private val jpeg = Base64.getEncoder().encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3))
    private val rules = TableRules(TableMode.DUPLAS, "{}")
    private val erased = mutableListOf<String>()
    private var economyDown = false
    private lateinit var deps: LobbyDeps

    private val tables = listOf(
        "convidado", "foto", "mesa", "conta_email", "conta_google", "codigo_conta", "bloqueio_conta", "codigo_amigo", "pedido_amizade", "amizade",
        "jogador_bloqueado", "recente_oculto", "missao_recebida", "aparelho_aviso", "aviso_escolha", "denuncia", "conteudo_apagado", "termos_aceite",
        "xp_online", "xp_online_jogo", "evento_email", "jogo_online", "jogo_online_assento", "jogo_online_total",
    )

    @AfterAll
    fun stop() = pg.close()

    @BeforeEach
    fun start() {
        db.connection.use { it.createStatement().execute("TRUNCATE " + tables.joinToString { t -> "lobby.$t" }) }
        erased.clear()
        economyDown = false
        deps = fresh()
    }

    /** Tambem serve de "servidor reiniciado": relê tudo do banco. */
    private fun fresh() = LobbyDeps(
        store = PersistentTableStore(PostgresTablePersistence(db)), emailPasswordCost = 4, guestCreationPerMinute = 1_000, maintainEveryMs = 0,
        guestPersistence = PostgresGuestPersistence(db), emailAccountPersistence = PostgresEmailAccountPersistence(db),
        googleLinkPersistence = PostgresGoogleLinkPersistence(db), accountBlockPersistence = PostgresAccountBlockPersistence(db),
        friendCodePersistence = PostgresFriendCodePersistence(db), friendshipPersistence = PostgresFriendshipPersistence(db),
        playerPrivacyPersistence = PostgresPlayerPrivacyPersistence(db),
        xpPersistence = PostgresXpPersistence(db), historyStore = PostgresMatchHistoryStore(db), events = PostgresPlayerEventStore(db),
        accountCodeStore = PostgresAccountCodeStore(db), accountEraser = PostgresAccountEraser(db),
        missionClaims = PostgresMissionClaimStore(db), noticeStore = PostgresNoticeStore(db), reportStore = PostgresReportStore(db),
        walletEraser = { id -> if (economyDown) throw EconomyGatewayException("fora") else erased += id },
    )

    private fun account(name: String): Pair<String, String> {
        val (id, _) = deps.emailAccounts.register("${name.lowercase()}@example.com", "segredo1", name)
        return id to deps.guests.createSession(id, name).token
    }

    private suspend fun HttpClient.erase(token: String, password: String? = null, idToken: String? = null): HttpResponse = post("/api/lobby/accounts/delete") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header(HttpHeaders.Authorization, "Bearer $token")
        setBody(OnlineJson.encodeToString(DeleteAccountRequest.serializer(), DeleteAccountRequest(password, idToken)))
    }

    private suspend fun HttpResponse.code() = OnlineJson.decodeFromString<ApiError>(bodyAsText()).code

    private fun game(id: String, vararg people: Pair<String, String>) = MatchResultReport(
        matchId = id, tableId = "ABC234", startedMs = 1, endedMs = 2, rules = rules.copy(mode = TableMode.INDIVIDUAL),
        reason = GameEndReason.PONTUACAO, scores = listOf(1500, 900), rounds = 1, winnerSide = 0,
        seats = listOf(
            people[0].let { MatchResultSeat(0, accountId = it.first, name = it.second, outcome = MatchOutcome.VITORIA) },
            people.getOrNull(1)?.let { MatchResultSeat(1, accountId = it.first, name = it.second, outcome = MatchOutcome.DERROTA) }
                ?: MatchResultSeat(1, name = null, outcome = MatchOutcome.DERROTA),
        ),
    )

    /** Em que tabelas algum texto ainda aparece. */
    private fun traces(vararg texts: String): List<String> = db.connection.use { c ->
        tables.filter { t ->
            c.prepareStatement("SELECT count(*) FROM lobby.$t x WHERE " + texts.joinToString(" OR ") { "x::text LIKE ?" }).use { st ->
                texts.forEachIndexed { i, s -> st.setString(i + 1, "%$s%") }
                st.executeQuery().use { it.next(); it.getInt(1) > 0 }
            }
        }
    }

    @Test
    fun `18_1 excluir apaga tudo da pessoa, encerra as sessoes e poupa os outros`() {
        val (ana, phone) = account("Ana")
        val tablet = deps.guests.createSession(ana, "Ana").token
        val (bia, _) = account("Bia")
        val (caio, _) = account("Caio")
        deps.googleAccounts.link(GoogleUser("sub-da-ana", "ana.google@example.com", true), ana, "Ana")
        deps.guests.setPhoto(ana, jpeg)
        deps.noticeStore.register(ana, "aparelho-da-ana", 1)
        deps.noticeStore.setSettings(ana, com.gtranca.online.contracts.NoticeSettings(reminder = false))
        deps.friends.codeOf(ana)
        deps.friends.request(ana, bia)
        deps.friends.accept(bia, deps.friends.receivedRequests(bia).single().id)
        deps.friends.request(caio, ana)
        val (davi, _) = account("Davi")
        deps.friends.block(ana, davi)
        deps.friends.block(davi, ana)
        deps.friends.setListedInRecent(ana, false)
        deps.missionClaims.add(ana, MissionClaim("TERMINAR_JOGO", "D2027-01-01"), 1)
        deps.xp.report(ana, "j1", listOf(80.0), emptyList())
        deps.codes.issue(ana, AccountCodePurpose.CONFIRMAR_EMAIL)
        deps.events.record(PlayerEventType.CONTA_CRIADA, "ana@example.com", "Ana", 1)
        deps.events.record(PlayerEventType.TESTADOR_INSCRITO, "ana@example.com", "Ana Testadora", 1)
        deps.history.record(game("com-bia", bia to "Bia", ana to "Ana"))
        deps.history.record(game("sozinha", ana to "Ana"))
        // §18.14
        deps.acceptTerms(ana, 1)
        deps.reports.markNames(ana, listOf("Nome Ruim"))
        deps.reportStore.add(Report(0, 1, ana, "Ana", caio, "Caio", null, com.gtranca.online.contracts.ReportReason.NOME, ""))
        deps.reportStore.add(Report(0, 1, bia, "Bia", ana, "Ana", jpeg, com.gtranca.online.contracts.ReportReason.FOTO, ""))
        val table = deps.service.createTable(Guest(bia, "Bia"), rules)
        deps.service.join(Guest(ana, "Ana"), table.id, 1)
        deps.service.sendInvite(Guest(ana, "Ana"), table.id, 2, caio, "Caio")

        testApplication {
            application { lobbyModule(deps) }
            client.erase(phone, "segredo1").status.value shouldBe 200
        }

        // So a inscricao de testador, feita a parte, continua.
        traces(ana, "\"Ana\"", "(Ana)", "ana@example.com", "ana.google") shouldBe listOf("evento_email")
        deps.events.pending(10).map { it.type } shouldBe listOf(PlayerEventType.TESTADOR_INSCRITO)
        erased shouldBe listOf(ana, ana)
        listOf(deps, fresh()).forEach { d ->
            d.guests.authenticate(phone) shouldBe null
            d.guests.authenticate(tablet) shouldBe null
            d.guests.photo(ana) shouldBe null
            d.accountExists(ana) shouldBe false
            d.googleAccounts.isLinked(ana) shouldBe false
            d.friends.friendsOf(bia).shouldBeEmpty()
            d.friends.sentRequests(caio).shouldBeEmpty()
            d.xp.levelOf(ana).mediumLevel shouldBe null
            d.service.pendingInvites(caio).shouldBeEmpty()
            d.service.adminTable(table.id).seats.count { it.guestId != null } shouldBe 1
            // §18.10 no historico da Bia fica "Jogador removido"; o jogo que era so da Ana sai.
            d.history.of(bia, null).games.single().run {
                matchId shouldBe "com-bia"
                opponents.single().name shouldBe "Jogador removido"
            }
            d.history.of(bia, null).totals.wins shouldBe 1
            d.emailAccounts.nameOf(bia) shouldBe "Bia"
        }
        // O mesmo e-mail pode comecar de novo, do zero.
        account("Ana").first shouldNotBe ana
    }

    @Test
    fun `18_1 sem a senha certa, sem prova ou sendo convidado, nada e excluido`() {
        val (ana, token) = account("Ana")
        val guest = deps.guests.create("Zeca").token
        testApplication {
            application { lobbyModule(deps) }
            client.erase(token).code() shouldBe ErrorCode.REQUISICAO_INVALIDA
            client.erase(guest, "segredo1").code() shouldBe ErrorCode.SEM_PERMISSAO
            client.erase(token, idToken = "x").code() shouldBe ErrorCode.LOGIN_INDISPONIVEL // servidor sem Google
            val wrong = client.erase(token, "errada1")
            wrong.status.value shouldBe 400 // nunca 401: o app leria como sessao terminada
            wrong.code() shouldBe ErrorCode.SENHA_INCORRETA
            repeat(4) { client.erase(token, "errada1") }
            client.erase(token, "segredo1").code() shouldBe ErrorCode.LOGIN_BLOQUEADO
        }
        deps.accountExists(ana) shouldBe true
        deps.guests.authenticate(token) shouldNotBe null
        erased.shouldBeEmpty()
    }

    @Test
    fun `18_7 conta bloqueada nao se exclui pelo app`() {
        val (ana, token) = account("Ana")
        deps.accountBlocks.block(ana, "teste")
        testApplication {
            application { lobbyModule(deps) }
            client.erase(token, "segredo1").code() shouldBe ErrorCode.CONTA_BLOQUEADA
        }
        deps.accountExists(ana) shouldBe true
    }

    @Test
    fun `18_1 com jogo em andamento e recusada, e quem ja desistiu pode excluir`() {
        val (ana, token) = account("Ana")
        val (bia, _) = account("Bia")
        val table = deps.service.createTable(Guest(bia, "Bia"), rules)
        deps.service.join(Guest(ana, "Ana"), table.id, 1)
        deps.service.beginStart(Guest(bia, "Bia"), table.id)
        testApplication {
            application { lobbyModule(deps) }
            client.erase(token, "segredo1").code() shouldBe ErrorCode.MESA_JA_INICIADA // comecando agora
            deps.service.commitStart(table.id)
            client.erase(token, "segredo1").code() shouldBe ErrorCode.MESA_JA_INICIADA
            deps.accountExists(ana) shouldBe true
            erased.shouldBeEmpty()
            deps.service.presence(table.id, setOf(bia), setOf(ana))
            client.erase(token, "segredo1").status.value shouldBe 200
        }
        // O jogo termina depois: o resumo ainda traz a conta, e ela nao pode voltar ao banco.
        deps.history.record(game("tarde", bia to "Bia", ana to "Ana"))
        deps.history.of(bia, null).games.single().opponents.single().name shouldBe "Jogador removido"
        traces(ana).filter { it.startsWith("jogo_") }.shouldBeEmpty()
    }

    @Test
    fun `18_1 economia fora do ar nao apaga nada no lobby, e da para tentar de novo`() {
        val (ana, token) = account("Ana")
        testApplication {
            application { lobbyModule(deps) }
            economyDown = true
            client.erase(token, "segredo1").code() shouldBe ErrorCode.SERVICO_INDISPONIVEL
            deps.accountExists(ana) shouldBe true
            economyDown = false
            client.erase(token, "segredo1").status.value shouldBe 200
        }
    }

    @Test
    fun `18_1 banco falhando no meio nao deixa a conta pela metade`() {
        val (ana, _) = account("Ana")
        deps.friends.codeOf(ana)
        db.connection.use { it.createStatement().execute("ALTER TABLE lobby.conta_email RENAME TO conta_email_x") }
        try {
            shouldThrow<java.sql.SQLException> { PostgresAccountEraser(db).erase(ana, emptySet()) }
        } finally {
            db.connection.use { it.createStatement().execute("ALTER TABLE lobby.conta_email_x RENAME TO conta_email") }
        }
        traces(ana) shouldBe listOf("convidado", "conta_email", "codigo_amigo")
    }
}
