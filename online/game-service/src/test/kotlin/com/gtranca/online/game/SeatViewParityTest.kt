package com.gtranca.online.game

import com.gtranca.engine.model.Phase
import com.gtranca.engine.viewFor
import com.gtranca.engine.model.Seat
import com.gtranca.online.contracts.OnlineSeatView
import com.gtranca.online.contracts.SeatUpdate
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableStage
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/** A vista online traz o mesmo que a mesa local mostra: palpite (§3.6) e 3 vermelhos da vez (§3.5, §6.5). */
class SeatViewParityTest {

    private fun TestPlayer.views(): List<OnlineSeatView> = received.filterIsInstance<SeatUpdate>().map { it.view }

    @Test
    fun `3_6 e 3_5 a vista leva o palpite resolvido e os 3 vermelhos da vez de cada assento`() = runBlocking {
        val run = startSession(TableMode.INDIVIDUAL, humans2(), target = 1500, seed = 11)
        val a = TestPlayer(run.session, "ga")
        val b = TestPlayer(run.session, "gb")
        a.attach()
        b.attach()
        listOf(async { a.playToEnd() }, async { b.playToEnd() }).awaitAll()
        val views = a.views() + b.views()

        // §3.6 depois dos dois palpites (fase de jogo normal), a vista traz ambos resolvidos.
        val playing = views.filter { it.stage == TableStage.PLAYING && it.phase != Phase.DEAL_GUESS_HAND && it.phase != Phase.DEAL_GUESS_MORTO }
        playing.size shouldBeGreaterThan 0
        playing.forEach { v ->
            v.dealGuess shouldNotBe null
            v.dealGuess!!.hand shouldNotBe null
            v.dealGuess!!.morto shouldNotBe null
        }
        // §3.6 igual ao que o motor expoe na PlayerView do assento (nada a mais).
        val round = run.session.inspect().match.currentRound
        val expected = round.viewFor(Seat(a.seat), a.welcome!!.ruleSet)
        a.view!!.dealGuess shouldBe expected.dealGuess
        // §6.7 (achado do usuario, 20/12/2026): faltava no protocolo online, entao a pilula "Precisa abrir" nunca
        // aparecia na mesa online, mesmo com openWithMinCardsPastHalfScore ligada e um lado ja tendo passado da
        // metade da pontuacao-alvo.
        a.view!!.openingPending shouldBe expected.openingPending
        a.view!!.openingMinCards shouldBe expected.openingMinCards
        a.view!!.openingBurnedThisTurn shouldBe expected.openingBurnedThisTurn

        // §3.5, §6.5 os 3 vermelhos da vez: sempre 3 vermelhos ja registrados no log publico, com a ordem da vez alinhada.
        var seen = 0
        views.forEach { v ->
            v.turnRedThrees.size shouldBe v.mode.seatCount
            v.turnRedThreeAfter.size shouldBe v.mode.seatCount
            v.turnRedThrees.forEachIndexed { seat, cards ->
                v.turnRedThreeAfter[seat].size shouldBe cards.size
                cards.forEach { card ->
                    card.isRedThree shouldBe true
                    v.redThreeLog.any { it.seat.index == seat && it.card == card } shouldBe true
                    seen++
                }
            }
        }
        seen shouldBeGreaterThan 0
        run.stop()
    }
}
