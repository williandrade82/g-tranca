package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.GameEndReason
import com.gtranca.online.contracts.MatchHistoryTotals
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PlayerLevelView
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.FriendPageView
import com.gtranca.online.contracts.TogetherView
import com.gtranca.online.contracts.XpLevelView
import com.gtranca.online.contracts.XpRankingView
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import java.time.OffsetDateTime

/** §18.11: nivel por experiencia, semana e ranking. As mesmas regras valem na memoria e no Postgres. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PlayerLevelTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }
    private var nextId = 0

    @AfterAll
    fun stop() = pg.close()

    private fun both(name: String, block: (MatchHistoryStore) -> Unit) = listOf(
        DynamicTest.dynamicTest("$name (memoria)") { block(InMemoryMatchHistoryStore()) },
        DynamicTest.dynamicTest("$name (postgres)") {
            db.connection.use { it.createStatement().execute("TRUNCATE lobby.jogo_online, lobby.jogo_online_assento, lobby.jogo_online_total") }
            block(PostgresMatchHistoryStore(db))
        },
    )

    private fun at(brasilia: String): Long = OffsetDateTime.parse("$brasilia:00-03:00").toInstant().toEpochMilli()

    private val robot = MatchResultSeat(0, robot = BotProfile.entries.first(), robotLevel = BotLevel.FACIL)
    private fun human(id: String?, outcome: MatchOutcome? = MatchOutcome.DERROTA, left: Boolean = false) =
        MatchResultSeat(0, accountId = id, name = id, outcome = outcome, abandoned = left)

    private fun game(
        end: String, vararg seats: MatchResultSeat, target: Int = 3_000, minutes: Int = 30, id: String = "n${nextId++}",
    ): MatchResultReport = at(end).let { ms ->
        MatchResultReport(
            id, "ABC234", ms - minutes * 60_000L, ms,
            TableRules(if (seats.size == 2) TableMode.INDIVIDUAL else TableMode.DUPLAS, "{}", targetScore = target, bet = 50),
            GameEndReason.PONTUACAO, listOf(100, 200), 1, 1, seats.mapIndexed { i, s -> s.copy(side = i % 2) },
        )
    }

    private val won = MatchOutcome.VITORIA

    @TestFactory
    fun `18_9 jogou com voce ha pouco, so contas, 7 dias, a mais recente primeiro`() = both("recentes") { store ->
        val h = MatchHistory(store, clock = { at("2027-01-10T12:00") })
        h.record(game("2027-01-03T11:59", human("E_ana"), human("E_velho")))
        h.record(game("2027-01-03T12:00", human("E_ana"), human("E_limite")))
        h.record(game("2027-01-08T10:00", human("E_ana"), human("E_beto", left = true), robot, human(null)))
        h.record(game("2027-01-09T10:00", human("E_ana"), human("E_caio")))
        h.record(game("2027-01-09T11:00", human("E_outro"), human("E_caio")))
        h.recentPlayers("E_ana") shouldBe listOf(
            "E_caio" to at("2027-01-09T10:00"), "E_beto" to at("2027-01-08T10:00"), "E_limite" to at("2027-01-03T12:00"),
        )
    }
    private fun MatchHistory.points(id: String) = standings(listOf(id)).getValue(id).points

    @TestFactory
    fun `18_11 terminar, vencer, humanos que ficaram e primeiro jogo do dia`() = both("pontos") { store ->
        val h = MatchHistory(store)
        h.record(game("2027-01-04T10:00", human("E_ana", won), human("E_beto"), human(null, won), human("E_caio", left = true)))
        h.points("E_ana") shouldBe 50 + 30 + 2 * 10 + 20 // o convidado conta; quem abandonou, nao
        h.points("E_beto") shouldBe 50 + 2 * 10 + 20
        h.points("E_caio") shouldBe 0
        h.record(game("2027-01-04T12:00", human("E_ana", won), human("E_beto"), human(null), robot))
        h.points("E_ana") shouldBe 120 + 100 // sem o bonus do dia
    }

    @TestFactory
    fun `18_11 o mesmo jogo enviado de novo nao pontua outra vez`() = both("idempotente") { store ->
        val h = MatchHistory(store)
        val g = game("2027-01-04T10:00", human("E_ana", won), human("E_beto"))
        h.record(g)
        h.record(g)
        h.points("E_ana") shouldBe 110
    }

    @TestFactory
    fun `18_11 jogo curto ou sem resultado nao pontua e nao gasta o bonus do dia`() = both("nao pontua") { store ->
        val h = MatchHistory(store)
        val semResultado = human("E_ana", MatchOutcome.SEM_RESULTADO)
        h.record(game("2027-01-04T09:00", human("E_ana", won), human("E_beto"), minutes = 4))
        h.record(game("2027-01-04T10:00", semResultado, human("E_beto", MatchOutcome.SEM_RESULTADO)))
        h.points("E_ana") shouldBe 0
        h.record(game("2027-01-04T11:00", human("E_ana", won), human("E_beto"), minutes = 5))
        h.points("E_ana") shouldBe 110
    }

    @TestFactory
    fun `18_11 alvo menor que 1000 e mesa so de robos valem metade, e as metades se somam`() = both("metade") { store ->
        val h = MatchHistory(store)
        h.record(game("2027-01-04T10:00", human("E_ana"), human("E_beto"), target = 999))
        h.points("E_ana") shouldBe 40 // (50 + 10 + 20) / 2
        h.record(game("2027-01-04T11:00", human("E_bia"), robot, target = 1_000))
        h.points("E_bia") shouldBe 35 // (50 + 20) / 2
        h.record(game("2027-01-04T12:00", human("E_caio"), robot, target = 150))
        h.points("E_caio") shouldBe 18 // 70 -> 35 -> 17,5, para cima
        // o adversario que saiu no meio era humano: nao vira jogo so de robos
        h.record(game("2027-01-04T13:00", human("E_davi", won), human("E_eva", left = true)))
        h.points("E_davi") shouldBe 100
    }

    @TestFactory
    fun `18_11 no individual, do 4o jogo do dia contra a mesma pessoa em diante vale metade`() = both("mesmo par") { store ->
        val h = MatchHistory(store)
        repeat(3) { h.record(game("2027-01-04T1$it:00", human("E_ana"), human("E_beto"))) }
        h.points("E_ana") shouldBe 80 + 60 + 60
        h.record(game("2027-01-04T14:00", human("E_ana"), human("E_beto")))
        h.points("E_ana") shouldBe 200 + 30
        h.record(game("2027-01-04T15:00", human("E_ana"), human("E_caio"))) // outra pessoa: inteiro
        h.record(game("2027-01-04T16:00", human("E_ana"), human("E_beto"), human("E_caio"), robot)) // duplas: inteiro
        h.points("E_ana") shouldBe 230 + 60 + 70
        // os convidados contam como uma pessoa so
        repeat(4) { h.record(game("2027-01-05T1$it:00", human("E_ana"), human(null))) }
        h.points("E_ana") shouldBe 360 + 80 + 60 + 60 + 30
    }

    @TestFactory
    fun `18_11 so 10 jogos pontuam por dia, e o dia vira a meia-noite de Brasilia`() = both("limite") { store ->
        val h = MatchHistory(store)
        repeat(12) { h.record(game("2027-01-04T%02d:00".format(it + 10), human("E_ana"), human("E_b$it"), human("E_c$it"), robot)) }
        h.points("E_ana") shouldBe 90 + 9 * 70
        h.record(game("2027-01-04T23:59", human("E_ana"), human("E_b"), human("E_c"), robot))
        h.points("E_ana") shouldBe 720
        h.record(game("2027-01-05T00:00", human("E_ana"), human("E_b"), human("E_c"), robot))
        h.points("E_ana") shouldBe 720 + 90
    }

    @TestFactory
    fun `18_11 a semana vai de segunda 00h ao fim do domingo e a anterior fica para o podio`() = both("semana") { store ->
        var now = at("2027-01-10T23:59") // domingo
        val h = MatchHistory(store, clock = { now })
        h.record(game("2027-01-03T23:59", human("E_ana"), human("E_beto"))) // domingo anterior
        h.record(game("2027-01-04T00:00", human("E_ana", won), human("E_beto"))) // segunda
        h.record(game("2027-01-10T23:58", human("E_ana"), human("E_beto")))
        h.standings(listOf("E_ana", "E_nova")) shouldBe mapOf(
            "E_ana" to Standing(points = 270, week = 190, lastWeek = 80, totals = MatchHistoryTotals(3, 1, 2)),
            "E_nova" to Standing(),
        )
        now = at("2027-01-11T00:00")
        h.standings(listOf("E_ana")).getValue("E_ana").let { it.week to it.lastWeek } shouldBe (0 to 190)
    }

    @TestFactory
    fun `18_11 depois de 12 meses os pontos do jogo saem e o nivel fica`() = both("limpeza") { store ->
        var now = at("2027-01-04T10:00")
        val h = MatchHistory(store, clock = { now })
        h.record(game("2027-01-04T10:00", human("E_ana"), human("E_beto")))
        now += MatchHistory.KEEP_MS + 1
        h.purgeOld() shouldBe 1
        h.points("E_ana") shouldBe 80
    }

    @TestFactory
    fun `18_1 a conta excluida perde os pontos e a dos outros fica igual`() = both("excluir") { store ->
        val h = MatchHistory(store)
        h.record(game("2027-01-04T10:00", human("E_ana"), human("E_beto")))
        (store as? AccountEraser ?: PostgresAccountEraser(db)).erase("E_ana", emptySet())
        h.points("E_ana") shouldBe 0
        h.points("E_beto") shouldBe 80
    }

    @Test
    fun `18_11 o nivel 2 pede 100 pontos e cada um seguinte pede 50 a mais`() {
        fun at(points: Long) = LevelRules.progress(points).let { Triple(it.level, it.intoLevel, it.levelSize) }
        at(0) shouldBe Triple(1, 0, 100)
        at(99) shouldBe Triple(1, 99, 100)
        at(100) shouldBe Triple(2, 0, 150)
        at(249) shouldBe Triple(2, 149, 150)
        at(700) shouldBe Triple(5, 0, 300)
        at(2_700) shouldBe Triple(10, 0, 550)
    }

    @TestFactory
    fun `18_11 jogos entre dois amigos, contra e como dupla`() = both("entre os dois") { store ->
        val h = MatchHistory(store, clock = { at("2027-01-06T12:00") })
        h.together("E_ana", "E_beto") shouldBe TogetherView()
        h.record(game("2027-01-04T10:00", human("E_ana", won), human("E_beto")))
        h.record(game("2027-01-04T11:00", human("E_beto", won), human("E_ana")))
        // Beto abandonou: a vitoria e so da Ana
        h.record(game("2027-01-04T12:00", human("E_ana", won), human("E_beto", left = true)))
        // os dois abandonaram: joga-se contra, ninguem vence
        h.record(game("2027-01-04T13:00", human("E_ana", left = true), human("E_beto", left = true)))
        // sem resultado para um deles: nao conta
        h.record(game("2027-01-04T14:00", human("E_ana", MatchOutcome.SEM_RESULTADO), human("E_beto", left = true)))
        h.together("E_ana", "E_beto") shouldBe TogetherView(myWins = 2, friendWins = 1, versusGames = 4)
        // dupla: lugares 0 e 2
        h.record(game("2027-01-05T10:00", human("E_ana", won), human("E_caio"), human("E_beto", won), robot))
        h.record(game("2027-01-05T11:00", human("E_ana"), human("E_caio", won), human("E_beto"), robot))
        h.record(game("2027-01-05T12:00", human("E_ana", won), robot, human("E_beto", left = true), robot))
        // jogos com outras pessoas nao entram
        h.record(game("2027-01-05T13:00", human("E_ana", won), human("E_caio")))
        h.together("E_ana", "E_beto") shouldBe TogetherView(2, 1, 4, duoGames = 3, duoWins = 1)
        h.together("E_beto", "E_ana") shouldBe TogetherView(1, 2, 4, duoGames = 3, duoWins = 1)
        store.purge(at("2027-01-05T00:00"))
        h.together("E_ana", "E_beto") shouldBe TogetherView(duoGames = 3, duoWins = 1) // so os ultimos 12 meses
    }

    private suspend fun HttpClient.register(name: String): AccountLogin = OnlineJson.decodeFromString(
        post("/api/lobby/accounts/email/register") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            setBody(OnlineJson.encodeToString(EmailRegisterRequest.serializer(), EmailRegisterRequest("$name@exemplo.com", "segredo123", name)))
        }.bodyAsText(),
    )

    private suspend fun HttpClient.fetch(path: String, token: String): String = get("/api/lobby/$path") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header("Authorization", "Bearer $token")
    }.bodyAsText()

    @Test
    fun `18_11 o ranking leva nivel, semana e vitorias, so dos amigos`() = testApplication {
        val store = InMemoryMatchHistoryStore()
        val deps = LobbyDeps(
            emailPasswordCost = 4, walletLinker = { _, _ -> false }, guestCreationPerMinute = 1_000, ipLimitPerMinute = 1_000,
            maintainEveryMs = 0, historyStore = store, clock = { at("2027-01-06T12:00") },
        )
        application { lobbyModule(deps) }
        val ana = client.register("Ana")
        val beto = client.register("Beto")
        val caio = client.register("Caio")
        deps.friends.request(ana.id, beto.id)
        deps.friends.accept(beto.id, deps.friends.receivedRequests(beto.id).single().id)
        deps.history.record(game("2027-01-06T10:00", human(ana.id), human(beto.id, won), human(caio.id), robot))

        val view: XpRankingView = OnlineJson.decodeFromString(client.fetch("xp/ranking", ana.token))
        view.me.let { listOf(it.level, it.weekPoints, it.games, it.wins) } shouldBe listOf(1, 90, 1, 0)
        view.friends.single().let {
            it.accountId shouldBe beto.id
            listOf(it.level, it.weekPoints, it.lastWeekPoints, it.games, it.wins) shouldBe listOf(2, 120, 0, 1, 1)
        }
        OnlineJson.decodeFromString<XpLevelView>(client.fetch("xp/me", ana.token)).progress shouldBe PlayerLevelView(1, 90, 90, 100)

        // a pagina do amigo: o mesmo do ranking, mais os jogos entre os dois
        val page: FriendPageView = OnlineJson.decodeFromString(client.fetch("friends/${beto.id}", ana.token))
        page.friend shouldBe view.friends.single()
        page.online shouldBe true
        page.together shouldBe TogetherView(myWins = 0, friendWins = 1, versusGames = 1)
        // quem nao e amigo, ou deixou de ser, nao abre
        suspend fun status(id: String) = client.get("/api/lobby/friends/$id") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
        }.status.value
        status(caio.id) shouldBe 403
        status(ana.id) shouldBe 403
        deps.friends.remove(beto.id, ana.id)
        status(beto.id) shouldBe 403
    }
}
