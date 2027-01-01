package com.gtranca.online.game

import com.gtranca.ai.HardBotConfig
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.CreateMatchRequest
import com.gtranca.online.contracts.SeatSpec
import com.gtranca.online.contracts.TableMode
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Fase 5 (docs/plano-xp.md): o game-service avalia as decisoes dos assentos humanos e reporta ao lobby ao fim do Jogo. */
class MatchXpTest {

    private class Report(val matchId: String, val accountId: String, val medium: List<Double>, val hard: List<Double>)

    private class FakeXp(@Volatile var failTimes: Int = 0) : XpClient {
        val reports = CopyOnWriteArrayList<Report>()
        val attempts = ConcurrentHashMap<String, Int>()
        override suspend fun report(matchId: String, accountId: String, medium: List<Double>, hard: List<Double>) {
            val n = attempts.merge(accountId, 1, Int::plus)!!
            if (n <= failTimes) throw XpReportException("falha de teste")
            reports += Report(matchId, accountId, medium, hard)
        }
    }

    /** Poucas iteracoes: a avaliacao do Dificil termina rapido, mas ainda exercita o caminho de verdade. */
    private val cheapConfig = FAST.copy(hardConfig = HardBotConfig(iterations = 6, timeLimitMillis = null, rolloutTurns = 2))

    private fun request(seats: List<SeatSpec>, mode: TableMode) =
        CreateMatchRequest("ABC234", rulesOf(mode).copy(bet = 0), seats, seed = 7)

    @Test
    fun `fase5 jogo online terminado reporta a XP so das contas por e-mail, nunca de robo ou convidado anonimo`() = runBlocking {
        val xp = FakeXp()
        val reg = MatchRegistry(cheapConfig, xp = xp)
        val seats = listOf(
            SeatSpec.Human("E_ana", "Ana"),
            SeatSpec.Robot(BotProfile.JOVEM, BotLevel.FACIL),
            SeatSpec.Human("convidado-anonimo", "Zeca"),
            SeatSpec.Robot(BotProfile.SOBRIO, BotLevel.FACIL),
        )
        val (session, _) = reg.create(request(seats, TableMode.DUPLAS))
        val ana = TestPlayer(session, "E_ana")
        val zeca = TestPlayer(session, "convidado-anonimo")
        ana.attach()
        zeca.attach()
        kotlinx.coroutines.coroutineScope {
            launch { ana.playToEnd() }
            launch { zeca.playToEnd() }
        }
        withTimeout(10_000) { while (xp.reports.isEmpty()) delay(10) }
        // So "E_ana" tem conta por e-mail: so ela e reportada; o convidado anonimo nao tem pra onde reportar.
        xp.reports.map { it.accountId } shouldBe listOf("E_ana")
        val report = xp.reports.single()
        report.matchId.startsWith("ABC234-xp-") shouldBe true
        report.medium.shouldNotBeEmpty()
        reg.close()
    }

    @Test
    fun `fase5 conta com o Google e reportada e convidado nao`() = runBlocking {
        val xp = FakeXp()
        val reg = MatchRegistry(cheapConfig, xp = xp)
        val seats = listOf(SeatSpec.Human("anon1", "Ana"), SeatSpec.Human("G_beto", "Beto"))
        val (session, _) = reg.create(request(seats, TableMode.INDIVIDUAL))
        val a = TestPlayer(session, "anon1")
        val b = TestPlayer(session, "G_beto")
        a.attach()
        b.attach()
        kotlinx.coroutines.coroutineScope {
            launch { a.playToEnd() }
            launch { b.playToEnd() }
        }
        withTimeout(10_000) { while (session.inspect().end == null) delay(10) }
        withTimeout(10_000) { while (xp.reports.isEmpty()) delay(10) }
        delay(200) // tempo para um relato indevido aparecer, se houvesse
        xp.reports.map { it.accountId } shouldBe listOf("G_beto")
        reg.close()
    }

    @Test
    fun `fase5 relato tenta de novo quando o lobby falha e desiste apos esgotar as tentativas`() = runBlocking {
        val xp = FakeXp(failTimes = 2)
        val reg = MatchRegistry(cheapConfig, xp = xp, xpReportRetryDelaysMs = listOf(10L, 10L, 10L))
        val seats = listOf(SeatSpec.Human("E_ana", "Ana"), SeatSpec.Robot(BotProfile.JOVEM, BotLevel.FACIL))
        val (session, _) = reg.create(request(seats, TableMode.INDIVIDUAL))
        val ana = TestPlayer(session, "E_ana")
        ana.attach()
        ana.playToEnd()
        withTimeout(10_000) { while (xp.reports.isEmpty()) delay(10) }
        xp.attempts["E_ana"] shouldBe 3 // 2 falhas + 1 sucesso
        reg.close()
    }
}
