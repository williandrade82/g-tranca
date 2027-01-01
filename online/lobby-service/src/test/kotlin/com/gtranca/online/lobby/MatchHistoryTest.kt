package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.GameEndReason
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.INTERNAL_SECRET_HEADER
import com.gtranca.online.contracts.MatchHistoryPlayer
import com.gtranca.online.contracts.MatchHistoryTotals
import com.gtranca.online.contracts.MatchHistoryView
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance

/** §18.10: historico dos jogos online no lobby. As mesmas regras valem na memoria e no Postgres. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MatchHistoryTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }
    private val secret = "segredo-de-teste"

    @AfterAll
    fun stop() = pg.close()

    @BeforeEach
    fun clean() = db.connection.use { it.createStatement().execute("TRUNCATE lobby.jogo_online, lobby.jogo_online_assento, lobby.jogo_online_total") }.let { }

    private fun human(side: Int, id: String?, name: String?, outcome: MatchOutcome, left: Boolean = false) =
        MatchResultSeat(side, accountId = id, name = name, outcome = outcome, abandoned = left)

    private fun duplas(id: String, endedMs: Long, ana: MatchOutcome = MatchOutcome.VITORIA, left: Boolean = false) = MatchResultReport(
        matchId = id, tableId = "ABC234", startedMs = endedMs - 1_000, endedMs = endedMs,
        rules = TableRules(TableMode.DUPLAS, "{}", targetScore = 1500, bet = 50),
        reason = GameEndReason.PONTUACAO, scores = listOf(1400, 1550), rounds = 3, winnerSide = 1,
        seats = listOf(
            MatchResultSeat(0, robot = BotProfile.entries.first(), robotLevel = BotLevel.FACIL),
            human(1, "E_ana", "Ana", ana, left),
            human(0, "E_beto", "Beto", MatchOutcome.DERROTA),
            human(1, null, null, MatchOutcome.VITORIA),
        ),
    )

    private fun both(name: String, block: (MatchHistoryStore) -> Unit) = listOf(
        DynamicTest.dynamicTest("$name (memoria)") { block(InMemoryMatchHistoryStore()) },
        DynamicTest.dynamicTest("$name (postgres)") {
            clean()
            block(PostgresMatchHistoryStore(db))
        },
    )

    @TestFactory
    fun `18_10 o mesmo jogo enviado de novo aparece e conta uma unica vez`() = both("idempotente") { store ->
        val history = MatchHistory(store)
        history.record(duplas("j1", 5_000))
        history.record(duplas("j1", 5_000))
        val ana = history.of("E_ana", null)
        ana.games.size shouldBe 1
        ana.totals shouldBe MatchHistoryTotals(games = 1, wins = 1)
        history.of("E_beto", null).totals shouldBe MatchHistoryTotals(games = 1, losses = 1)
    }

    @TestFactory
    fun `18_10 cada um ve o proprio lado primeiro, o parceiro e os adversarios`() = both("vista") { store ->
        val history = MatchHistory(store)
        history.record(duplas("j1", 5_000))
        val game = history.of("E_ana", null).games.single()
        game.myScore shouldBe 1550
        game.otherScore shouldBe 1400
        game.durationMs shouldBe 1_000
        game.targetScore shouldBe 1500
        game.partner shouldBe MatchHistoryPlayer() // convidado: sem nome
        game.opponents shouldBe listOf(MatchHistoryPlayer(robot = BotProfile.entries.first().name), MatchHistoryPlayer(name = "Beto"))
        history.of("E_beto", null).games.single().let {
            it.myScore shouldBe 1400
            it.partner shouldBe MatchHistoryPlayer(robot = BotProfile.entries.first().name)
        }
        history.of("E_outra", null).games.shouldBeEmpty()
    }

    @TestFactory
    fun `18_10 abandono soma na derrota e sem resultado fica fora dos totais`() = both("totais") { store ->
        val history = MatchHistory(store)
        history.record(duplas("j1", 1_000, MatchOutcome.DERROTA, left = true))
        history.record(duplas("j2", 2_000, MatchOutcome.SEM_RESULTADO, left = true))
        history.record(duplas("j3", 3_000))
        val ana = history.of("E_ana", null)
        ana.totals shouldBe MatchHistoryTotals(games = 2, wins = 1, losses = 1, abandons = 1)
        ana.games.map { it.outcome } shouldBe listOf(MatchOutcome.VITORIA, MatchOutcome.SEM_RESULTADO, MatchOutcome.DERROTA)
        ana.games.last().abandoned shouldBe true
    }

    @TestFactory
    fun `18_10 as paginas nao repetem nem pulam jogo, mesmo terminados no mesmo instante`() = both("paginas") { store ->
        val history = MatchHistory(store)
        val ids = (1..45).map { "j%02d-%s".format(it, if (it % 2 == 0) "a" else "B") }
        ids.forEachIndexed { i, id -> history.record(duplas(id, 1_000L + i / 5)) }
        val seen = mutableListOf<String>()
        var cursor: String? = null
        do {
            val page = history.of("E_ana", cursor)
            seen += page.games.map { it.matchId }
            cursor = page.next
        } while (cursor != null)
        seen shouldBe ids.sortedWith(compareByDescending<String> { ids.indexOf(it) / 5 }.thenByDescending { it })
    }

    @TestFactory
    fun `18_10 depois de 12 meses o detalhe sai e os totais ficam`() = both("limpeza") { store ->
        var now = 10_000L
        val history = MatchHistory(store, clock = { now })
        history.record(duplas("velho", 5_000))
        history.record(duplas("novo", 9_000))
        history.purgeOld() shouldBe 0
        now = 5_001 + MatchHistory.KEEP_MS
        history.purgeOld() shouldBe 1
        val ana = history.of("E_ana", null)
        ana.games.map { it.matchId } shouldBe listOf("novo")
        ana.totals.games shouldBe 2
    }

    @Test
    fun `18_10 resumo malformado e recusado e jogo so de convidados nao guarda nada`() {
        val store = InMemoryMatchHistoryStore()
        val history = MatchHistory(store)
        val ok = duplas("j1", 5_000)
        listOf(
            ok.copy(matchId = " "), ok.copy(scores = listOf(1)), ok.copy(seats = ok.seats.take(3)), ok.copy(winnerSide = 2),
            ok.copy(startedMs = 9_000), ok.copy(seats = ok.seats.map { it.copy(accountId = "convidado") }),
            ok.copy(seats = ok.seats.map { it.copy(accountId = "E_ana") }),
        ).forEach { shouldThrow<LobbyException> { history.record(it) }.status shouldBe 400 }
        history.record(ok.copy(seats = ok.seats.map { it.copy(accountId = null, name = null) }))
        store.record(ok) shouldBe true // o id continua livre: nada foi gravado
        shouldThrow<LobbyException> { history.of("E_ana", "xyz") }.status shouldBe 400
    }

    private fun deps() = LobbyDeps(
        internalSecret = secret, emailPasswordCost = 4, walletLinker = { _, _ -> false },
        guestCreationPerMinute = 1_000, ipLimitPerMinute = 1_000, maintainEveryMs = 0,
        historyStore = PostgresMatchHistoryStore(db),
    )

    private suspend fun HttpClient.send(report: MatchResultReport, secretHeader: String?): HttpResponse = post("/internal/matches/result") {
        if (secretHeader != null) header(INTERNAL_SECRET_HEADER, secretHeader)
        setBody(OnlineJson.encodeToString(MatchResultReport.serializer(), report))
    }

    private suspend fun HttpClient.history(token: String?): HttpResponse = get("/api/lobby/history/me") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        if (token != null) header("Authorization", "Bearer $token")
    }

    @Test
    fun `18_10 rota interna exige o segredo e a do jogador so mostra os jogos da propria conta`() = testApplication {
        application { lobbyModule(deps()) }
        val ana: AccountLogin = OnlineJson.decodeFromString(
            client.post("/api/lobby/accounts/email/register") {
                header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                setBody(OnlineJson.encodeToString(EmailRegisterRequest.serializer(), EmailRegisterRequest("ana@exemplo.com", "segredo123", "Ana")))
            }.bodyAsText(),
        )
        val guest: GuestIdentity = OnlineJson.decodeFromString(
            client.post("/api/lobby/guests") {
                header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                setBody(OnlineJson.encodeToString(CreateGuestRequest.serializer(), CreateGuestRequest("Zeca")))
            }.bodyAsText(),
        )
        val report = duplas("j1", 5_000).let { r -> r.copy(seats = r.seats.map { if (it.accountId == "E_ana") it.copy(accountId = ana.id) else it }) }

        client.send(report, null).status.value shouldBe 401
        client.send(report, "errado").status.value shouldBe 401
        client.send(report, secret).status.value shouldBe 200
        client.send(report, secret).status.value shouldBe 200 // repetido: ok, sem duplicar

        val body = client.history(ana.token).also { it.status.value shouldBe 200 }.bodyAsText()
        OnlineJson.decodeFromString<MatchHistoryView>(body).games.single().matchId shouldBe "j1"
        body shouldNotContain "E_beto" // nunca o id de outra conta

        client.history(guest.token).status.value shouldBe 403
        client.history(null).status.value shouldBe 401
    }
}
