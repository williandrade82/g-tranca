package com.gtranca.ai

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.RoundEngine
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.Seat
import com.gtranca.engine.viewFor
import com.gtranca.ai.hard.HardBot
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** §14.5 "sequências encostadas" é estratégia dos robôs; §6.4 permite a sequência nova. */
class SequenceStrategyTest {

    private fun candidates(state: RoundState, rules: RuleSet = RuleSet.DEFAULT): Pair<List<Action>, List<Action>> {
        val legal = RoundEngine.legalActions(state, Seat(0), rules)
        return legal to legal.preferringToGrowSequences(state.viewFor(Seat(0), rules))
    }

    private fun List<Action>.created() = filterIsInstance<Action.CreateMeld>().map { it.cards.toSet() }
    private fun List<Action>.takenNew() =
        filterIsInstance<Action.TakeDiscardPile>().mapNotNull { (it.plan as? DiscardPlan.NewMeld)?.handCards?.toSet() }

    @Test
    fun `sequencia encostada e legal mas o robo prefere acrescentar`() {
        val (legal, kept) = candidates(scenario(hand = "7H 8H 9H KD 9S", phase = Phase.PLAYING, ownMelds = listOf("4H 5H 6H")))
        legal.created() shouldContain cards("7H 8H 9H").toSet()
        kept.created().shouldBeEmpty()
        (legal - kept.toSet()).all { it is Action.CreateMeld } shouldBe true // só a sequência nova sai
    }

    @Test
    fun `ao pegar o lixo o robo tambem prefere acrescentar`() {
        val (legal, kept) = candidates(scenario(hand = "8H 9H KD 9S", discard = "7H", ownMelds = listOf("4H 5H 6H")))
        legal.takenNew() shouldContain cards("8H 9H").toSet()
        kept.takenNew() shouldNotContain cards("8H 9H").toSet()
    }

    @Test
    fun `sequencia com coringa ao lado de canastra limpa continua candidata`() {
        // §6.3 acrescentar sujaria a canastra limpa
        val (_, kept) = candidates(scenario(hand = "JH QH 2C KD 9S", phase = Phase.PLAYING, ownMelds = listOf("4H 5H 6H 7H 8H 9H TH")))
        kept.created() shouldContain cards("JH QH 2C").toSet()
    }

    @Test
    fun `sequencia nova que ja nasce canastra continua candidata`() {
        // §7.1 uma segunda canastra vale mais que alongar a existente
        val (_, kept) = candidates(scenario(hand = "7H 8H 9H TH JH QH KH KD 9S", phase = Phase.PLAYING, ownMelds = listOf("4H 5H 6H")))
        kept.created() shouldContain cards("7H 8H 9H TH JH QH KH").toSet()
    }

    @Test
    fun `sequencia que mudaria o coringa da existente continua candidata`() {
        // §6.3 para caber em 4-5-6-2♥, 8-9-10♥ travaria o coringa no 7
        val (_, kept) = candidates(scenario(hand = "8H 9H TH KD 9S", phase = Phase.PLAYING, ownMelds = listOf("4H 5H 6H 2C")))
        kept.created() shouldContain cards("8H 9H TH").toSet()
        // já 7-8-9♥ cabe com o coringa ainda solto: o robô prefere acrescentar
        val (_, loose) = candidates(scenario(hand = "7H 8H 9H KD 9S", phase = Phase.PLAYING, ownMelds = listOf("4H 5H 6H 2C")))
        loose.created() shouldNotContain cards("7H 8H 9H").toSet()
    }

    @Test
    fun `com a abertura pendente a sequencia encostada conta para fechar o valor`() {
        // §6.7 4-5-6♥ já baixado nesta jogada e 7 cartas exigidas: 7-8-9-10♥ fecha a abertura
        val rules = RuleSet.DEFAULT.copy(openWithMinCardsPastHalfScore = true)
        val state = scenario(hand = "7H 8H 9H TH KD 9S QC", phase = Phase.PLAYING, ownMelds = listOf("4H 5H 6H"))
            .copy(openingPending = listOf(true, false), openingMinCards = listOf(7, 7))
        val (legal, kept) = candidates(state, rules)
        kept shouldBe legal
        for (bot in listOf(MediumBot(Random(1)), EasyBot(Random(1), mistakeRate = 0.0))) {
            val action = bot.chooseAction(state.viewFor(Seat(0), rules), legal).shouldBeInstanceOf<Action.CreateMeld>()
            action.cards.toSet() shouldBe cards("7H 8H 9H TH").toSet()
        }
    }

    @Test
    fun `os tres niveis nao abrem sequencia encostada`() {
        val state = scenario(hand = "7H 8H 9H KD 9S", phase = Phase.PLAYING, ownMelds = listOf("4H 5H 6H"))
        for (bot in listOf(EasyBot(Random(1), mistakeRate = 0.0), MediumBot(Random(1)), HardBot(Random(1)))) {
            (bot.decide(state) is Action.CreateMeld) shouldBe false
        }
    }

    @Test
    fun `sem acrescimo possivel a sequencia nova continua candidata`() {
        // §5.1 / §14.2 Super Tranca: o 4♦ do topo só vai à mesa num conjunto novo
        val state = scenario(hand = "5D 6D KS QS JH", discard = "4D", ownMelds = listOf("7D 8D 9D TD JD QD KD"))
        val (_, kept) = candidates(state, RuleSet.SUPER_TRANCA)
        kept.takenNew() shouldContain cards("5D 6D").toSet()
    }
}
