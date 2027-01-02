package com.gtranca.online.game

import com.gtranca.online.contracts.AbandonReason
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.CreateMatchRequest
import com.gtranca.online.contracts.GameEndReason
import com.gtranca.online.contracts.INTERNAL_SECRET_HEADER
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchOutcome.DERROTA
import com.gtranca.online.contracts.MatchOutcome.SEM_RESULTADO
import com.gtranca.online.contracts.MatchOutcome.VITORIA
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.Punicao
import com.gtranca.online.contracts.SeatSpec
import com.gtranca.online.contracts.TableMode
import com.sun.net.httpserver.HttpServer
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** §18.10: o resumo do jogo terminado e a entrega dele ao lobby, sem perder nem repetir. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MatchResultsTest {
    private val pg = EmbeddedPostgres.start()

    @AfterAll
    fun stop() = pg.close()

    /** Como o lobby de verdade: grava uma vez por jogo, mesmo recebendo de novo. */
    private class FakeLobby(@Volatile var up: Boolean = true) : ResultClient {
        val received = CopyOnWriteArrayList<MatchResultReport>()
        val stored: List<MatchResultReport> get() = received.distinctBy { it.matchId }
        override suspend fun deliver(report: MatchResultReport) {
            if (!up) throw ResultDeliveryException("fora do ar")
            received += report
        }
    }

    private class BrokenOutbox : ResultOutbox {
        override fun save(report: MatchResultReport): Unit = throw java.sql.SQLException("banco fora do ar")
        override fun pending(limit: Int): List<MatchResultReport> = throw java.sql.SQLException("banco fora do ar")
        override fun remove(matchId: String): Unit = throw java.sql.SQLException("banco fora do ar")
    }

    private suspend fun eventually(what: () -> Boolean) = withTimeout(15_000) { while (!what()) delay(10) }

    private fun sender(outbox: ResultOutbox, lobby: ResultClient) = ResultSender(outbox, lobby, firstRetryMs = 10, maxRetryMs = 40)

    private val duplas = listOf(
        SeatSpec.Human("E_ana", "Ana"),
        SeatSpec.Robot(BotProfile.JOVEM, BotLevel.FACIL),
        SeatSpec.Human("convidado", "Zeca"),
        SeatSpec.Human("G_beto", "Beto"),
    )

    private fun request(seats: List<SeatSpec>, mode: TableMode) = CreateMatchRequest("ABC234", rulesOf(mode), seats, seed = 7)

    private fun end(reason: GameEndReason, winner: Int?, vararg left: Pair<Int, AbandonReason>) = MatchEnd(
        reason, atEpochMs = 100_000, elapsedMs = 40_000, othersRefunded = false,
        abandonments = left.map { (seat, r) -> AbandonEvent(seat, "x", r, 1, 90_000, 30_000, Punicao.SEM_PUNICAO, 0, false, true) },
        winnerSide = winner, seatSides = listOf(0, 1, 0, 1), scores = listOf(310, 120), rounds = 2,
    )

    private fun result(end: MatchEnd) = matchResult("jogo", "ABC234", request(duplas, TableMode.DUPLAS), end)
    private fun outcomes(end: MatchEnd): List<MatchOutcome?> = result(end).seats.map { it.outcome }

    @Test
    fun `18_10 o resumo leva conta e nome so de quem tem conta, e nenhum dado do convidado`() {
        val r = result(end(GameEndReason.PONTUACAO, 0))
        r.seats shouldContainExactly listOf(
            MatchResultSeat(0, accountId = "E_ana", name = "Ana", outcome = VITORIA),
            MatchResultSeat(1, robot = BotProfile.JOVEM, robotLevel = BotLevel.FACIL),
            MatchResultSeat(0, outcome = VITORIA),
            MatchResultSeat(1, accountId = "G_beto", name = "Beto", outcome = DERROTA),
        )
        r.startedMs shouldBe 60_000
        r.endedMs shouldBe 100_000
        r.scores shouldBe listOf(310, 120)
        r.rounds shouldBe 2
        val sent = OnlineJson.encodeToString(MatchResultReport.serializer(), r)
        sent shouldNotContain "Zeca"
        sent shouldNotContain "convidado"
    }

    @Test
    fun `18_12 os dois parceiros levam as canastras limpas do lado, o robo nao`() {
        result(end(GameEndReason.PONTUACAO, 0).copy(cleanCanastas = listOf(3, 1))).seats.map { it.cleanCanastas } shouldBe listOf(3, 0, 3, 1)
    }

    @Test
    fun `18_10 quem abandonou perde mesmo que o lado dele venca com o robo`() {
        val r = result(end(GameEndReason.PONTUACAO, 0, 0 to AbandonReason.TEMPO))
        r.seats[0].outcome shouldBe DERROTA
        r.seats[0].abandoned shouldBe true
        r.seats[0].robot shouldBe null // o robo que assumiu nao vira jogador
        r.seats[2].outcome shouldBe VITORIA
    }

    @Test
    fun `18_10 anfitriao que encerra perde e os demais ficam sem resultado`() {
        outcomes(end(GameEndReason.ANFITRIAO_ENCERROU, null, 0 to AbandonReason.ANFITRIAO_ENCERROU)) shouldBe
            listOf(DERROTA, null, SEM_RESULTADO, SEM_RESULTADO)
    }

    @Test
    fun `18_10 todos desconectados fica sem resultado, menos para quem ja tinha desistido`() {
        val r = result(
            end(
                GameEndReason.TODOS_DESCONECTADOS, null, 3 to AbandonReason.DESISTIU,
                0 to AbandonReason.TODOS_DESCONECTADOS, 2 to AbandonReason.TODOS_DESCONECTADOS,
            ),
        )
        r.seats.map { it.outcome } shouldBe listOf(SEM_RESULTADO, null, SEM_RESULTADO, DERROTA)
        r.seats.map { it.abandoned } shouldBe listOf(false, false, false, true)
    }

    @Test
    fun `18_10 operador ou erro do servidor nao contam para ninguem, nem para quem tinha abandonado`() {
        for (reason in listOf(GameEndReason.ENCERRADO_PELO_OPERADOR, GameEndReason.ERRO)) {
            outcomes(end(reason, null, 0 to AbandonReason.DESISTIU)) shouldBe listOf(SEM_RESULTADO, null, SEM_RESULTADO, SEM_RESULTADO)
        }
    }

    @Test
    fun `18_10 lobby fora do ar no fim do jogo e servico reiniciado antes do envio, o jogo chega uma unica vez`() = runBlocking {
        val db = pg.postgresDatabase
        val lobby = FakeLobby(up = false)
        val before = PostgresResultOutbox(db)
        val reg = MatchRegistry(FAST, results = sender(before, lobby))
        val (session, _) = reg.create(request(listOf(SeatSpec.Human("E_ana", "Ana"), SeatSpec.Human("E_beto", "Beto")), TableMode.INDIVIDUAL))
        val ana = TestPlayer(session, "E_ana")
        val beto = TestPlayer(session, "E_beto")
        ana.attach()
        beto.attach()
        coroutineScope {
            launch { ana.playToEnd() }
            launch { beto.playToEnd() }
        }
        eventually { before.pending(10).size == 1 }
        val end = session.inspect()
        reg.close()
        lobby.received.shouldBeEmpty()

        lobby.up = true
        val after = PostgresResultOutbox(db)
        val restarted = MatchRegistry(FAST, results = sender(after, lobby))
        eventually { lobby.stored.isNotEmpty() && after.pending(10).isEmpty() }
        val report = lobby.stored.single()
        report.reason shouldBe GameEndReason.PONTUACAO
        report.scores shouldBe end.match.totals
        report.rounds shouldBe end.match.history.size
        // §18.12: as canastras limpas do lado de cada um, somadas em todas as partidas.
        report.seats.map { it.cleanCanastas } shouldBe report.seats.map { s -> end.match.history.sumOf { it.scores[s.side].cleanCanastas.count } }
        report.seats.count { it.outcome == VITORIA } shouldBe 1
        report.seats.count { it.outcome == DERROTA } shouldBe 1
        restarted.close()
    }

    @Test
    fun `18_10 com o banco fora do ar o resultado vai direto ao lobby`() = runBlocking {
        val lobby = FakeLobby()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val s = sender(BrokenOutbox(), lobby)
        s.start(scope)
        s.submit(result(end(GameEndReason.PONTUACAO, 0)))
        eventually { lobby.received.isNotEmpty() }
        delay(150) // varias voltas do laco: ja entregue, nao repete
        lobby.received.size shouldBe 1
        scope.cancel()
    }

    @Test
    fun `18_10 desligando, o que estava so na memoria vai para a fila`() {
        val outbox = InMemoryResultOutbox()
        val s = sender(outbox, FakeLobby())
        s.submit(result(end(GameEndReason.PONTUACAO, 0)))
        s.saveRemaining()
        outbox.pending(10).map { it.matchId } shouldBe listOf("jogo")
    }

    @Test
    fun `18_10 um resumo recusado nao segura os outros`() = runBlocking {
        val got = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val s = sender(InMemoryResultOutbox()) { if (it.matchId == "ruim") throw ResultDeliveryException("lobby respondeu 400") else got += it.matchId }
        val ok = result(end(GameEndReason.PONTUACAO, 0))
        s.submit(ok.copy(matchId = "ruim"))
        s.submit(ok)
        s.start(scope)
        eventually { got.isNotEmpty() }
        got.toList() shouldBe listOf("jogo")
        scope.cancel()
    }

    @Test
    fun `18_10 a entrega usa a rota interna com o segredo e so vale com resposta de sucesso`() = runBlocking<Unit> {
        var status = 200
        val seen = CopyOnWriteArrayList<Triple<String, String?, String>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { x ->
            seen += Triple("${x.requestMethod} ${x.requestURI}", x.requestHeaders.getFirst(INTERNAL_SECRET_HEADER), x.requestBody.readBytes().decodeToString())
            x.sendResponseHeaders(status, -1)
            x.close()
        }
        server.start()
        try {
            val report = result(end(GameEndReason.PONTUACAO, 0))
            val client = HttpResultClient("http://127.0.0.1:${server.address.port}", "s3gredo")
            client.deliver(report)
            seen.single().first shouldBe "POST /internal/matches/result"
            seen.single().second shouldBe "s3gredo"
            OnlineJson.decodeFromString(MatchResultReport.serializer(), seen.single().third) shouldBe report
            status = 404 // lobby antigo, sem a rota: continua na fila
            shouldThrow<ResultDeliveryException> { client.deliver(report) }
        } finally {
            server.stop(0)
        }
    }
}
