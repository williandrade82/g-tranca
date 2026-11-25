package com.gtranca.online.game

import com.gtranca.online.contracts.BetPayout
import com.gtranca.online.contracts.BoostersConfirmed
import com.gtranca.online.contracts.ReactionShown
import com.gtranca.online.contracts.SeatReactions
import com.gtranca.online.contracts.SendReaction
import com.gtranca.online.contracts.ServerMessage
import com.gtranca.online.contracts.TableMode
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test

/** §17.8 reacoes do b3 na mesa online: o servidor valida (b3 debitado, usos, partida) e repassa a todos. */
class ReactionSessionTest {

    private class Eco : EconomyClient {
        override suspend fun hold(betId: String, amount: Long, accounts: List<String>): Set<String> = accounts.toSet()
        override suspend fun settle(betId: String, payouts: List<BetPayout>) = Unit
        override suspend fun debitBoosters(matchId: String, seat: Int, accountId: String, boosterIds: List<String>): Set<String> = boosterIds.toSet()
    }

    private suspend fun TestPlayer.until(predicate: (List<ServerMessage>) -> Boolean): List<ServerMessage> {
        val acc = mutableListOf<ServerMessage>()
        withTimeout(5_000) {
            while (true) {
                acc += drain()
                if (predicate(acc)) return@withTimeout
                delay(5)
            }
        }
        return acc
    }

    /** Espera um pouco e devolve tudo o que chegou (para provar que NADA chegou). */
    private suspend fun TestPlayer.settle(): List<ServerMessage> {
        delay(150)
        return drain()
    }

    private var seqA = 100L

    private suspend fun TestPlayer.react(code: String = "clap", round: Int = 1, seq: Long = ++seqA) =
        session.submit(seat, link, SendReaction(seq, round, code))

    private suspend fun setUp(boostersA: List<String>): Triple<RunningSession, TestPlayer, TestPlayer> {
        val run = startSession(TableMode.INDIVIDUAL, humans2(), economy = Eco())
        val a = TestPlayer(run.session, "ga")
        val b = TestPlayer(run.session, "gb")
        a.attach(); b.attach()
        a.selectBoosters(boostersA); b.selectBoosters(emptyList())
        a.until { it.any { m -> m is BoostersConfirmed } }
        b.until { it.any { m -> m is BoostersConfirmed } }
        a.settle(); b.settle()
        return Triple(run, a, b)
    }

    @Test
    fun `17_8 com b3 a reacao vai a todos, inclusive a quem enviou, e gasta 1 uso`() = runBlocking {
        val (run, a, b) = setUp(listOf("b3"))
        a.react("chicken")
        val gotA = a.until { it.any { m -> m is ReactionShown } }
        gotA.filterIsInstance<ReactionShown>().single() shouldBe ReactionShown(a.seat, "chicken")
        gotA.filterIsInstance<SeatReactions>().single() shouldBe SeatReactions(1, 1)
        b.until { it.any { m -> m is ReactionShown } }.filterIsInstance<ReactionShown>().single() shouldBe ReactionShown(a.seat, "chicken")
        b.settle().filterIsInstance<SeatReactions>().shouldBeEmpty() // a contagem e so do dono
        run.stop()
    }

    @Test
    fun `17_8 sem b3 no assento a reacao e recusada`() = runBlocking {
        val (run, a, b) = setUp(listOf("b1"))
        a.react()
        a.settle().filterIsInstance<ReactionShown>().shouldBeEmpty()
        b.settle().filterIsInstance<ReactionShown>().shouldBeEmpty()
        run.stop()
    }

    @Test
    fun `17_8 so 3 por partida, a 4a e recusada`() = runBlocking {
        val (run, a, b) = setUp(listOf("b3"))
        repeat(4) { a.react() }
        delay(200)
        b.settle().filterIsInstance<ReactionShown>().size shouldBe 3
        a.settle().filterIsInstance<SeatReactions>().last() shouldBe SeatReactions(1, 3)
        run.stop()
    }

    @Test
    fun `17_8 partida errada, codigo desconhecido e seq repetido sao recusados`() = runBlocking {
        val (run, a, b) = setUp(listOf("b3"))
        a.react(round = 2)
        a.react(code = "inventada")
        a.react(seq = 50) // menor que o ultimo seq visto: descartada
        b.settle().filterIsInstance<ReactionShown>().shouldBeEmpty()
        a.react(seq = 500)
        a.react(seq = 500) // duplicada: nunca gasta dois usos
        delay(150)
        b.settle().filterIsInstance<ReactionShown>().size shouldBe 1
        run.stop()
    }

    @Test
    fun `17_8 reconectar devolve os usos ja gastos`() = runBlocking {
        val (run, a, _) = setUp(listOf("b3"))
        a.react(); a.react()
        a.until { it.filterIsInstance<SeatReactions>().any { s -> s.reactionsUsed == 2 } }
        a.attach()
        a.until { it.any { m -> m is BoostersConfirmed } }.filterIsInstance<BoostersConfirmed>().single().reactionsUsed shouldBe 2
        run.stop()
    }
}
