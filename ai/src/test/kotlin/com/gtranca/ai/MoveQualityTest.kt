package com.gtranca.ai

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.RoundEngine
import com.gtranca.engine.dealRound
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.viewFor
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.doubles.shouldBeBetween
import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.doubles.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * [MediumBot.evaluate]: XP de desempenho (`docs/plano-xp.md`), não é regra do jogo — é um critério de
 * qualidade sobre jogadas já legais, medido pela mesma régua interna que [MediumBot] usa para decidir.
 */
class MoveQualityTest {

    private fun bot(seed: Long = 1) = MediumBot(Random(seed))

    private fun card(text: String) = cards(text).single()

    // ---------- decisão forçada: sem avaliação ----------

    @Test
    fun `unica acao legal nao tem avaliacao`() {
        // §10.2 sem monte nem morto disponível e sem lixo: só resta recusar a compra
        val state = scenario(
            hand = "KS QD 9C 5D 7S",
            stock = "",
            opponentHand = "JC JC' TC",
            mortoStatus = listOf(MortoStatus.Taken(Side(1)), MortoStatus.BecameStock),
        )
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        legal shouldBe listOf(Action.DeclineDraw)
        val view = state.viewFor(seat)
        bot().evaluate(view, legal, Action.DeclineDraw) shouldBe null
    }

    @Test
    fun `acoes legais empatadas nao tem avaliacao`() {
        // 5H e 5D são simétricos (nenhum conjunto na mesa, nenhuma memória): o custo de descartar um ou
        // outro é exatamente igual pela heurística.
        val state = scenario(
            hand = "5H 5D QS QC KS",
            phase = Phase.PLAYING,
            opponentHand = "JC JC' TC",
        )
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        val tied = legal.filter { it is Action.Discard && (it.card == card("5H") || it.card == card("5D")) }
        tied.size shouldBe 2
        val view = state.viewFor(seat)
        bot().evaluate(view, tied, tied[0]) shouldBe null
    }

    // ---------- fases fora da V1 ----------

    @Test
    fun `fase de palpite da mao nao tem avaliacao`() {
        val state = dealRound(GameMode.INDIVIDUAL, Random(1))
        state.phase shouldBe Phase.DEAL_GUESS_HAND
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        val view = state.viewFor(seat)
        bot().evaluate(view, legal, legal.first()) shouldBe null
    }

    @Test
    fun `fase de palpite do morto nao tem avaliacao`() {
        val handGuess = dealRound(GameMode.INDIVIDUAL, Random(1))
        val afterHand = RoundEngine.apply(handGuess, handGuess.currentSeat, RoundEngine.legalActions(handGuess, handGuess.currentSeat).first())
        afterHand.phase shouldBe Phase.DEAL_GUESS_MORTO
        val seat = afterHand.currentSeat
        val legal = RoundEngine.legalActions(afterHand, seat)
        val view = afterHand.viewFor(seat)
        bot().evaluate(view, legal, legal.first()) shouldBe null
    }

    @Test
    fun `fase finalizada nao tem avaliacao`() {
        val state = scenario(hand = "KS QD 9C 5D 7S", phase = Phase.PLAYING, opponentHand = "JC JC' TC")
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        val finishedView = state.viewFor(seat).copy(phase = Phase.FINISHED)
        bot().evaluate(finishedView, legal, legal.first()) shouldBe null
    }

    // ---------- baixar vs. descartar ----------

    @Test
    fun `baixar uma carta que fecha a canastra do parceiro tira qualidade alta, descartar tira baixa`() {
        // §6.4 o 9♥ fecha a canastra 4…8♥ do parceiro (§7.1); descartar o K♠ não ajuda em nada.
        val state = duplasScenario(hand = "9H KS 6C QD 8S", ownMelds = listOf("4H 5H 6H 7H 8H"))
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        val view = state.viewFor(seat)
        val addMeld = legal.filterIsInstance<Action.AddToMeld>().single { it.cards == cards("9H") }
        val discard = legal.filterIsInstance<Action.Discard>().first { it.card == card("KS") }

        val meldQuality = bot().evaluate(view, legal, addMeld)!!
        val discardQuality = bot().evaluate(view, legal, discard)!!

        meldQuality.quality shouldBeGreaterThan 90.0
        discardQuality.quality shouldBeLessThan meldQuality.quality
    }

    // ---------- descarte que alimenta o adversário ----------

    @Test
    fun `descarte que alimenta o adversario tira qualidade mais baixa que um descarte seguro`() {
        // §5.1 o K♥ completa o grupo de reis do adversário; o 5♦ fica isolado (descarte seguro)
        val state = scenario(
            hand = "KH 9C 5D 7S",
            phase = Phase.PLAYING,
            discard = "4S",
            opponentMelds = listOf("KS KC KD"),
            opponentHand = "JC JC' TC",
        )
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        val view = state.viewFor(seat)
        val feeding = legal.filterIsInstance<Action.Discard>().first { it.card == card("KH") }
        val safe = legal.filterIsInstance<Action.Discard>().first { it.card == card("5D") }

        val feedingQuality = bot().evaluate(view, legal, feeding)!!.quality
        val safeQuality = bot().evaluate(view, legal, safe)!!.quality

        feedingQuality shouldBeLessThan safeQuality
    }

    // ---------- pegar o lixo vs. comprar do monte ----------

    @Test
    fun `pegar um lixo valioso tira qualidade mais alta que comprar do monte`() {
        // §5.1 o 7♦ do topo forma grupo com 7♥ e 7♠ da mão: claramente melhor que comprar
        val state = scenario(hand = "7H 7S 9D KD 5H", discard = "9C 7D", opponentHand = "JC JC' TC")
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        val view = state.viewFor(seat)
        val take = legal.filterIsInstance<Action.TakeDiscardPile>()
            .first { (it.plan as? DiscardPlan.NewMeld)?.handCards?.toSet() == cards("7H 7S").toSet() }
        val draw = legal.first { it == Action.DrawFromStock }

        val takeQuality = bot().evaluate(view, legal, take)!!.quality
        val drawQuality = bot().evaluate(view, legal, draw)!!.quality

        takeQuality shouldBeGreaterThan drawQuality
    }

    @Test
    fun `comprar do monte tira qualidade mais alta quando o lixo nao compensa`() {
        // §5.4 / §7.2 o único plano suja a canastra limpa com o coringa do topo: claramente pior que comprar
        val state = scenario(
            hand = "KS QD 9C 5D 7S",
            discard = "8C 2D",
            ownMelds = listOf("4H 5H 6H 7H 8H 9H TH"),
            opponentHand = "JC JC' TC",
        )
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        val view = state.viewFor(seat)
        val take = legal.filterIsInstance<Action.TakeDiscardPile>().first()
        val draw = legal.first { it == Action.DrawFromStock }

        val takeQuality = bot().evaluate(view, legal, take)!!.quality
        val drawQuality = bot().evaluate(view, legal, draw)!!.quality

        drawQuality shouldBeGreaterThan takeQuality
    }

    // ---------- limites ----------

    @Test
    fun `qualidade nunca sai de 0 a 100`() {
        val scenarios = listOf(
            scenario(hand = "7H 7S 9D KD 5H", discard = "9C 7D", opponentHand = "JC JC' TC"),
            scenario(
                hand = "KH 9C 5D 7S",
                phase = Phase.PLAYING,
                discard = "4S",
                opponentMelds = listOf("KS KC KD"),
                opponentHand = "JC JC' TC",
            ),
            duplasScenario(hand = "9H KS 6C QD 8S", ownMelds = listOf("4H 5H 6H 7H 8H")),
            scenario(
                hand = "KS QD 9C 5D 7S",
                discard = "8C 2D",
                ownMelds = listOf("4H 5H 6H 7H 8H 9H TH"),
                opponentHand = "JC JC' TC",
            ),
        )
        for (state in scenarios) {
            val seat = state.currentSeat
            val legal = RoundEngine.legalActions(state, seat)
            val view = state.viewFor(seat)
            for (action in legal) {
                val result = bot().evaluate(view, legal, action) ?: continue
                result.quality.shouldBeBetween(0.0, 100.0, 0.0)
            }
        }
    }

    // ---------- validação: o Médio tende a tirar qualidade alta contra a própria régua ----------

    @Test
    fun `o Medio tende a tirar qualidade alta contra a propria regua`() {
        val qualities = mutableListOf<Double>()
        for (seed in 0 until 15L) {
            var state = dealRound(GameMode.INDIVIDUAL, Random(seed)).pastDealGuess()
            val bots = List(2) { MediumBot(Random(seed * 7 + it)) }
            var steps = 0
            while (state.phase != Phase.FINISHED && steps < 150) {
                val seat = state.currentSeat
                val legal = RoundEngine.legalActions(state, seat)
                if (legal.isEmpty()) break
                val view = state.viewFor(seat)
                val bot = bots[seat.index]
                val action = bot.chooseAction(view, legal)
                bot.evaluate(view, legal, action)?.let { qualities += it.quality }
                val event = PublicEvent.of(state.discardPile, seat, action)
                state = RoundEngine.apply(state, seat, action)
                bots.forEach { it.observe(event) }
                steps++
            }
        }
        qualities.shouldNotBeEmpty()
        qualities.average() shouldBeGreaterThan 90.0
        (qualities.count { it >= 99.0 }.toDouble() / qualities.size) shouldBeGreaterThan 0.85
    }
}
