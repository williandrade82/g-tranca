package com.gtranca.online.lobby

import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.ClaimMissionRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GameEndReason
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.MissionIds.CLEAN_CANASTAS
import com.gtranca.online.contracts.MissionIds.FINISH_GAME
import com.gtranca.online.contracts.MissionIds.PLAY_WITH_FRIEND
import com.gtranca.online.contracts.MissionView
import com.gtranca.online.contracts.MissionsView
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import java.time.OffsetDateTime

/** §18.12: missoes do dia e da semana. As mesmas regras valem na memoria e no Postgres. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MissionsTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }
    private var nextId = 0

    @AfterAll
    fun stop() = pg.close()

    /** A economia de verdade paga uma vez por chave; aqui fica tudo o que foi pedido a ela. */
    private class Bench(val store: MatchHistoryStore, claims: MissionClaimStore) {
        var now = at("2027-01-06T12:00") // quarta-feira
        var down = false
        val friends = mutableSetOf("E_beto", "E_caio")
        val asked = mutableListOf<List<Any?>>()
        val missions = Missions(
            store, claims,
            { account, key, coins, booster, quantity ->
                if (down) throw EconomyGatewayException("fora")
                asked += listOf(account, key, coins, booster, quantity)
            },
            { friends }, { now },
        )

        fun all(account: String = "E_ana"): List<MissionView> = missions.of(account).missions
        fun current(id: String) = all().single { it.id == id && !it.past }
        fun claim(m: MissionView) = runBlocking { missions.claim("E_ana", m.id, m.period) }
    }

    private fun both(name: String, block: (Bench) -> Unit) = listOf(
        DynamicTest.dynamicTest("$name (memoria)") { block(Bench(InMemoryMatchHistoryStore(), InMemoryMissionClaimStore())) },
        DynamicTest.dynamicTest("$name (postgres)") {
            db.connection.use { it.createStatement().execute("TRUNCATE lobby.jogo_online, lobby.jogo_online_assento, lobby.jogo_online_total, lobby.missao_recebida") }
            block(Bench(PostgresMatchHistoryStore(db), PostgresMissionClaimStore(db)))
        },
    )

    private val robot = MatchResultSeat(0, robot = BotProfile.entries.first())
    private fun human(id: String?, clean: Int = 0, outcome: MatchOutcome = MatchOutcome.DERROTA, left: Boolean = false) =
        MatchResultSeat(0, accountId = id, name = id, outcome = outcome, abandoned = left, cleanCanastas = clean)

    private fun Bench.game(end: String, vararg seats: MatchResultSeat, minutes: Int = 30) {
        val ms = at(end)
        store.record(
            MatchResultReport(
                "m${nextId++}", "ABC234", ms - minutes * 60_000L, ms,
                TableRules(if (seats.size == 2) TableMode.INDIVIDUAL else TableMode.DUPLAS, "{}", targetScore = 500),
                GameEndReason.PONTUACAO, listOf(100, 200), 1, 1, seats.mapIndexed { i, s -> s.copy(side = i % 2) },
            ),
        )
    }

    @TestFactory
    fun `18_12 as tres missoes e as recompensas`() = both("tabela") { b ->
        b.all().map { listOf(it.id, it.weekly, it.target, it.coins, it.boosters, it.progress, it.claimed, it.past) } shouldContainExactly listOf(
            listOf(FINISH_GAME, false, 1, 100L, 0, 0, false, false),
            listOf(PLAY_WITH_FRIEND, true, 2, 0L, 10, 0, false, false),
            listOf(CLEAN_CANASTAS, true, 3, 200L, 0, 0, false, false),
        )
    }

    @TestFactory
    fun `18_12 so conta jogo com resultado, sem abandono e de 5 minutos ou mais`() = both("o que conta") { b ->
        b.game("2027-01-06T10:00", human("E_ana", clean = 1, left = true), robot)
        b.game("2027-01-06T10:10", human("E_ana", clean = 1, outcome = MatchOutcome.SEM_RESULTADO), robot)
        b.game("2027-01-06T10:20", human("E_ana", clean = 1), robot, minutes = 4)
        b.game("2027-01-06T10:30", human("E_outro", clean = 1), robot)
        b.current(FINISH_GAME).progress shouldBe 0
        b.current(CLEAN_CANASTAS).progress shouldBe 0
        b.game("2027-01-06T10:40", human("E_ana", clean = 1), robot, minutes = 5) // so robos tambem vale
        b.current(FINISH_GAME).progress shouldBe 1
        b.current(CLEAN_CANASTAS).progress shouldBe 1
    }

    @TestFactory
    fun `18_12 com um amigo, parceiro ou adversario, que ficou ate o fim e e amigo agora`() = both("amigo") { b ->
        b.game("2027-01-04T10:00", human("E_ana"), human("E_desconhecido"))
        b.game("2027-01-04T11:00", human("E_ana"), human("E_beto", left = true))
        b.game("2027-01-04T12:00", human("E_ana"), human(null))
        b.current(PLAY_WITH_FRIEND).progress shouldBe 0
        // Dois amigos no mesmo jogo contam um jogo so.
        b.game("2027-01-05T10:00", human("E_ana"), human("E_caio"), human("E_beto"), robot)
        b.current(PLAY_WITH_FRIEND).progress shouldBe 1
        b.game("2027-01-06T10:00", human("E_ana"), human("E_beto"))
        b.current(PLAY_WITH_FRIEND).progress shouldBe 2
        b.friends.clear()
        b.current(PLAY_WITH_FRIEND).progress shouldBe 0
    }

    @TestFactory
    fun `18_12 dia e semana viram no horario de Brasilia, e a cumprida ainda se recebe no periodo seguinte`() = both("prazos") { b ->
        b.now = at("2027-01-10T23:59") // domingo
        b.game("2027-01-10T23:00", human("E_ana", clean = 5), robot)
        b.current(FINISH_GAME).progress shouldBe 1
        b.current(CLEAN_CANASTAS).progress shouldBe 3 // nunca passa do alvo
        val daily = b.current(FINISH_GAME)
        daily.period shouldBe "D2027-01-10"
        b.current(CLEAN_CANASTAS).period shouldBe "S2027-01-04"

        b.now = at("2027-01-11T00:00") // segunda
        b.current(FINISH_GAME).let { it.progress shouldBe 0; it.period shouldBe "D2027-01-11" }
        b.current(CLEAN_CANASTAS).let { it.progress shouldBe 0; it.period shouldBe "S2027-01-11" }
        b.all().filter { it.past }.map { it.id } shouldContainExactly listOf(FINISH_GAME, CLEAN_CANASTAS)
        b.claim(daily).missions.filter { it.past }.map { it.id } shouldContainExactly listOf(CLEAN_CANASTAS)
        b.asked.single() shouldBe listOf("E_ana", "TERMINAR_JOGO-D2027-01-10", 100L, null, 0)
        b.claim(daily) // repetido: da certo e nao pede de novo
        b.asked.size shouldBe 1

        b.now = at("2027-01-12T00:00")
        b.all().filter { it.past }.map { it.id } shouldContainExactly listOf(CLEAN_CANASTAS)
        b.now = at("2027-01-18T00:00")
        b.all().none { it.past } shouldBe true
        shouldThrow<LobbyException> { b.claim(MissionView(CLEAN_CANASTAS, "S2027-01-04", true, 3, 3)) }.code shouldBe ErrorCode.REQUISICAO_INVALIDA
        b.asked.size shouldBe 1
    }

    @TestFactory
    fun `18_12 receber exige cumprir, falha da economia nao marca como recebida, e repetir nao paga de novo`() = both("receber") { b ->
        shouldThrow<LobbyException> { b.claim(b.current(FINISH_GAME)) }.code shouldBe ErrorCode.REQUISICAO_INVALIDA
        b.game("2027-01-06T10:00", human("E_ana"), human("E_beto"))
        b.game("2027-01-06T11:00", human("E_ana"), human("E_beto"))
        val friend = b.current(PLAY_WITH_FRIEND)
        b.down = true
        shouldThrow<LobbyException> { b.claim(friend) }.code shouldBe ErrorCode.SERVICO_INDISPONIVEL
        b.current(PLAY_WITH_FRIEND).claimed shouldBe false
        b.down = false
        b.claim(friend).missions.single { it.id == PLAY_WITH_FRIEND }.claimed shouldBe true
        b.claim(friend)
        b.asked.single() shouldBe listOf("E_ana", "JOGAR_COM_AMIGO-S2027-01-04", 0L, friend.boosterId, 10)
        // Desfeita a amizade, a recebida segue completa.
        b.friends.clear()
        b.current(PLAY_WITH_FRIEND).let { it.progress shouldBe 2; it.claimed shouldBe true }
        b.all("E_beto").none { it.claimed } shouldBe true
    }

    @Test
    fun `18_12 o booster da semana e fixo para a conta e a semana, e sai do catalogo inteiro`() {
        val b = Bench(InMemoryMatchHistoryStore(), InMemoryMissionClaimStore())
        fun booster(account: String) = b.all(account).single { it.id == PLAY_WITH_FRIEND }.boosterId
        booster("E_ana") shouldBe booster("E_ana")
        (1..200).map { booster("E_$it") }.toSet() shouldBe setOf("b1", "b2", "b3", "b4")
    }

    @Test
    fun `18_12 rotas - so conta, com login, e sem economia responde indisponivel`() = testApplication {
        val now = at("2027-01-06T12:00")
        var paid = 0
        val d = LobbyDeps(clock = { now }, emailPasswordCost = 4, maintainEveryMs = 0, missionPayer = { _, _, _, _, _ -> paid++ })
        application { lobbyModule(d) }
        val (id, _) = d.emailAccounts.register("ana@example.com", "segredo1", "Ana")
        val token = d.guests.createSession(id, "Ana").token
        val guest = d.guests.create("Zeca").token
        suspend fun list(t: String?) = client.get("/api/lobby/missions") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            t?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        }
        suspend fun claim(m: ClaimMissionRequest) = client.post("/api/lobby/missions/claim") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header(HttpHeaders.Authorization, "Bearer $token")
            setBody(OnlineJson.encodeToString(ClaimMissionRequest.serializer(), m))
        }
        list(null).status.value shouldBe 401
        list(guest).status.value shouldBe 403
        val daily = OnlineJson.decodeFromString<MissionsView>(list(token).bodyAsText()).missions.first()
        val request = ClaimMissionRequest(daily.id, daily.period)
        claim(request).let { it.status.value shouldBe 409; OnlineJson.decodeFromString<ApiError>(it.bodyAsText()).code shouldBe ErrorCode.REQUISICAO_INVALIDA }
        d.history.record(
            MatchResultReport(
                "j1", "ABC234", now - 600_000, now, TableRules(TableMode.INDIVIDUAL, "{}"), GameEndReason.PONTUACAO, listOf(0, 0), 1, 0,
                listOf(human(id), robot.copy(side = 1)),
            ),
        )
        OnlineJson.decodeFromString<MissionsView>(claim(request).bodyAsText()).missions.first().claimed shouldBe true
        claim(request).status.value shouldBe 200
        paid shouldBe 1
        claim(ClaimMissionRequest("INVENTADA", "D2027-01-06")).status.value shouldBe 409
    }

    private companion object {
        fun at(brasilia: String): Long = OffsetDateTime.parse("$brasilia:00-03:00").toInstant().toEpochMilli()
    }
}
