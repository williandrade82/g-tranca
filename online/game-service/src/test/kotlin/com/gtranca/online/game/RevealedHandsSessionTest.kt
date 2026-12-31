package com.gtranca.online.game

import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundResult
import com.gtranca.online.contracts.OnlineSeatView
import com.gtranca.online.contracts.SeatUpdate
import com.gtranca.online.contracts.TableMode
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/** §11.3, §18.3: o servidor so manda as maos dos outros na vista de depois do fim da partida, e so com a regra ligada. */
class RevealedHandsSessionTest {

    /** Varios jogos (ninguem bate em toda partida entre robos faceis): ha partidas com batida e sem vencedor. */
    private fun views(rulesJson: String): List<OnlineSeatView> = (1L..20L).flatMap { game(rulesJson, it) }

    private fun game(rulesJson: String, seed: Long): List<OnlineSeatView> = runBlocking {
        val run = startSession(TableMode.INDIVIDUAL, humans2(), target = 1500, seed = seed, rulesJson = rulesJson)
        val players = listOf(TestPlayer(run.session, "ga"), TestPlayer(run.session, "gb"))
        players.forEach { it.attach() }
        players.map { async { it.playToEnd() } }.awaitAll()
        run.stop()
        players.flatMap { p -> p.received.filterIsInstance<SeatUpdate>().map { it.view } }
    }

    private fun OnlineSeatView.finished() = phase == Phase.FINISHED

    @Test
    fun `11_3 com a regra ligada as maos so aparecem depois do fim da partida, com ou sem batida, com o tamanho certo`() {
        val all = views("""{"revealHandsOnGoOut":true}""")
        val (after, before) = all.partition { it.finished() }
        after.count { it.result is RoundResult.GoOut } shouldBeGreaterThan 0
        after.count { it.result == RoundResult.NoWinner } shouldBeGreaterThan 0
        before.forEach { it.revealedHands shouldBe emptyList() }
        after.forEach { v ->
            v.revealedHands.size shouldBe v.mode.seatCount
            v.revealedHands.forEachIndexed { i, hand -> hand.size shouldBe if (i == v.seat.index) 0 else v.handSizes[i] }
        }
    }

    @Test
    fun `11_3 com a regra desligada nenhuma vista traz a mao dos outros`() {
        val all = views("{}")
        all.count { it.finished() } shouldBeGreaterThan 0
        all.forEach { it.revealedHands shouldBe emptyList() }
    }
}
