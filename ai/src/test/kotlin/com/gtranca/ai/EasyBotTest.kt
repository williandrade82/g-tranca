package com.gtranca.ai

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.RoundEngine
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Seat
import com.gtranca.engine.viewFor
import io.kotest.common.ExperimentalKotest
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldNotBeInstanceOf
import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.long
import io.kotest.property.checkAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.random.Random

@OptIn(ExperimentalKotest::class)
class EasyBotTest {

    /** Bot sem erros propositais, para testar as heurísticas de forma determinística. */
    private fun perfectBot(seed: Long = 1) = EasyBot(Random(seed), mistakeRate = 0.0)

    // ---------- etapa 1: monte ou lixo ----------

    @Test
    fun `pega o lixo quando ha plano para levar o topo a mesa`() {
        // §5.1 7♦ no topo forma grupo com 7♥ e 7♠ da mão
        val state = scenario(hand = "7H 7S 9C KD 5H", discard = "4S 7D")
        val action = perfectBot().decide(state)
        action.shouldBeInstanceOf<Action.TakeDiscardPile>()
        (action.plan as DiscardPlan.NewMeld).handCards shouldContainExactlyInAnyOrder cards("7H 7S")
    }

    @Test
    fun `compra do monte quando o lixo esta travado por 3 preto`() {
        // §5.3 3 preto no topo trava o lixo
        val state = scenario(hand = "7H 7S 9C KD 5H", discard = "7D 3S")
        perfectBot().decide(state) shouldBe Action.DrawFromStock
    }

    @Test
    fun `com coringa no topo prefere conjunto novo a sujar canastra limpa`() {
        // §5.4 / §6.3 o coringa do topo sujaria a canastra limpa 4…9♥; o grupo de K com o coringa não
        val state = scenario(
            hand = "KS KD QC JD 5C",
            discard = "8C 2D",
            ownMelds = listOf("4H 5H 6H 7H 8H 9H TH"),
        )
        val action = perfectBot().decide(state)
        action.shouldBeInstanceOf<Action.TakeDiscardPile>()
        (action.plan as DiscardPlan.NewMeld).handCards shouldContainExactlyInAnyOrder cards("KS KD")
    }

    // ---------- etapa 2: baixar ----------

    @Test
    fun `baixa o maior conjunto possivel`() {
        val state = scenario(hand = "5H 6H 7H 8H KS KD KC 9C 4D", phase = Phase.PLAYING)
        val action = perfectBot().decide(state)
        action.shouldBeInstanceOf<Action.CreateMeld>()
        action.cards shouldContainExactlyInAnyOrder cards("5H 6H 7H 8H")
    }

    @Test
    fun `nao suja canastra limpa com coringa da mao`() {
        // §6.3 / §7.3 sujar a canastra limpa é escolha de estratégia (a suja vale 100 pontos a menos, §7.2);
        // o Fácil não faz isso se não for para esvaziar a mão
        val state = scenario(
            hand = "2C KS QD 9C 5D",
            phase = Phase.PLAYING,
            ownMelds = listOf("4H 5H 6H 7H 8H 9H TH"),
        )
        val legal = RoundEngine.legalActions(state, state.currentSeat)
        legal.any { it is Action.AddToMeld && it.cards.any { card -> card.isWild } } shouldBe true
        val action = perfectBot().decide(state)
        action.shouldNotBeInstanceOf<Action.AddToMeld>()
        action.shouldBeInstanceOf<Action.Discard>()
        action.card.isWild shouldBe false
    }

    // ---------- etapa 3: descartar ----------

    @Test
    fun `descarta o 3 preto de preferencia`() {
        // §6.6 / §5.3 o 3 preto descartado trava o lixo para o próximo
        val state = scenario(hand = "3C KS QD 9C 8D 5H", phase = Phase.PLAYING)
        perfectBot().decide(state) shouldBe Action.Discard(cards("3C").single())
    }

    @Test
    fun `mantem o par e descarta a carta isolada`() {
        val state = scenario(hand = "9C 9D KS 5H", phase = Phase.PLAYING)
        val action = perfectBot().decide(state)
        action.shouldBeInstanceOf<Action.Discard>()
        action.card shouldBeIn cards("KS 5H")
        // desempate: a figura penaliza mais na mão (§12.2)
        action.card shouldBe cards("KS").single()
    }

    @Test
    fun `mantem vizinhas de naipe e descarta a isolada`() {
        val state = scenario(hand = "7H 8H 5S QD", phase = Phase.PLAYING)
        val action = perfectBot().decide(state)
        action.shouldBeInstanceOf<Action.Discard>()
        action.card shouldBeIn cards("5S QD")
    }

    @Test
    fun `evita descartar coringa`() {
        val state = scenario(hand = "2C 9C 7D KS JH", phase = Phase.PLAYING)
        repeat(20) { seed ->
            val action = perfectBot(seed.toLong()).decide(state)
            action.shouldBeInstanceOf<Action.Discard>()
            action.card.isWild shouldBe false
        }
    }

    @Test
    fun `com taxa de erro maxima ainda escolhe acao legal`() {
        val state = scenario(hand = "7H 7S 9C KD 5H", discard = "4S 7D")
        val legal = RoundEngine.legalActions(state, state.currentSeat)
        val action = EasyBot(Random(3), mistakeRate = 1.0).chooseAction(state.viewFor(state.currentSeat), legal)
        action shouldBe Action.DrawFromStock // erro proposital: ignora o lixo
    }

    // ---------- §6.7 baixada mínima após metade da pontuação ----------

    private val openingRules = RuleSet.DEFAULT.copy(openWithMinCardsPastHalfScore = true)

    @Test
    fun `§6_7 sem combinacao capaz de fechar o valor exigido descarta em vez de tentar baixar`() {
        // achado do rules-auditor de 19/12/2026: o Fácil tinha a mesma falha do Médio antes da correção —
        // com o valor exigido em 9 e só um conjunto novo possível (8♦ 9♦ J♦ com o coringa no 10, 4 cartas),
        // baixar sempre resultaria em queimada (nunca completa); a mesa do lado ainda está vazia, então
        // descartar é de graça (§6.7).
        val state = scenario(hand = "8D 9D JD 2C 3S 5H", phase = Phase.PLAYING)
            .copy(openingPending = listOf(true, false), openingMinCards = listOf(9, 7))
        val legal = RoundEngine.legalActions(state, state.currentSeat, openingRules)
        val action = perfectBot().chooseAction(state.viewFor(state.currentSeat, openingRules), legal)
        action.shouldBeInstanceOf<Action.Discard>()

        val after = RoundEngine.apply(state, state.currentSeat, action, openingRules)
        after.tables[0].melds shouldBe emptyList()
        after.openingPending[0] shouldBe true
        after.openingMinCards[0] shouldBe 9 // nenhuma queimada: não baixou nada para desfazer
        after.currentSeat shouldBe Seat(1) // a jogada terminou normalmente, sem travar
    }

    @Test
    fun `§6_7 repete a decisao varias vezes sem nunca crescer o valor exigido alem de uma queimada (sem laco)`() {
        // Rede de segurança, inclusive com os erros propositais do Fácil ligados (mistakeRate padrão): com a
        // mesa do lado ainda vazia, a 1ª decisão é sempre descartar (sem erro) ou tentar a melhor baixa
        // isolada (erro proposital, achado do usuário de 19/12/2026) — nunca outra coisa, e nunca mais de
        // uma vez por tentativa (ver a próxima), então o valor exigido nunca passa de uma queimada (9 → 11).
        val state = scenario(hand = "8D 9D JD 2C 3S 5H", phase = Phase.PLAYING)
            .copy(openingPending = listOf(true, false), openingMinCards = listOf(9, 7))
        repeat(20) { seed ->
            val bot = EasyBot(Random(seed.toLong()))
            val legal = RoundEngine.legalActions(state, state.currentSeat, openingRules)
            val action = bot.chooseAction(state.viewFor(state.currentSeat, openingRules), legal)
            if (action is Action.CreateMeld) {
                val after = RoundEngine.apply(state, state.currentSeat, action, openingRules)
                after.openingMinCards[0] shouldBe 9 // só baixou, ainda não queimou
            } else {
                action.shouldBeInstanceOf<Action.Discard>()
            }
        }
    }

    @Test
    fun `§6_7 erro proposital de leitura da mao queima no maximo uma vez por tentativa`() {
        // achado do usuário de 19/12/2026: com mistakeRate=1.0 (sempre erra), o Fácil tenta a melhor baixa
        // isolada mesmo sabendo (se calculasse) que ela não fecha o valor exigido — mas só uma vez: depois
        // de queimar, a mesma jogada nunca tenta de novo (openingBurnedThisTurn trava o erro).
        var state = scenario(hand = "8D 9D JD 2C 3S 5H", phase = Phase.PLAYING)
            .copy(openingPending = listOf(true, false), openingMinCards = listOf(9, 7))
        val bot = EasyBot(Random(1), mistakeRate = 1.0)

        var legal = RoundEngine.legalActions(state, state.currentSeat, openingRules)
        var action = bot.chooseAction(state.viewFor(state.currentSeat, openingRules), legal)
        action.shouldBeInstanceOf<Action.CreateMeld>() // erro proposital: tenta mesmo sem fechar
        state = RoundEngine.apply(state, state.currentSeat, action, openingRules)
        state.tables[0].melds.isEmpty() shouldBe false

        legal = RoundEngine.legalActions(state, state.currentSeat, openingRules)
        action = bot.chooseAction(state.viewFor(state.currentSeat, openingRules), legal)
        action shouldBe Action.BurnOpeningAttempt // preso: não fechou, só pode queimar
        state = RoundEngine.apply(state, state.currentSeat, action, openingRules)
        state.tables[0].melds shouldBe emptyList()
        state.openingBurnedThisTurn shouldBe true
        state.openingMinCards[0] shouldBe 11 // +2 da única queimada

        legal = RoundEngine.legalActions(state, state.currentSeat, openingRules)
        action = bot.chooseAction(state.viewFor(state.currentSeat, openingRules), legal)
        action.shouldBeInstanceOf<Action.Discard>() // já queimou nesta jogada: não erra de novo
    }

    @Test
    fun `§6_7 com conjuntos suficientes completa a abertura em duas baixas na mesma jogada`() {
        // dois grupos de 3 (4's e 7's) somam exatamente o valor exigido (6); o Fácil baixa os dois, nessa
        // jogada, e a partida abre (openingPending vira falso) sem nenhuma queimada.
        var state = scenario(hand = "4H 4D 4S 7C 7D 7H 3S", phase = Phase.PLAYING)
            .copy(openingPending = listOf(true, false), openingMinCards = listOf(6, 7))
        val bot = perfectBot()
        repeat(2) {
            val legal = RoundEngine.legalActions(state, state.currentSeat, openingRules)
            val action = bot.chooseAction(state.viewFor(state.currentSeat, openingRules), legal)
            action.shouldBeInstanceOf<Action.CreateMeld>()
            state = RoundEngine.apply(state, state.currentSeat, action, openingRules)
        }
        state.openingPending[0] shouldBe false
        state.tables[0].melds.sumOf { it.meld.cards.size } shouldBe 6
    }

    @Test
    fun `§6_7 partidas inteiras com a regra ligada desde o inicio terminam sem travar`() {
        // Validação mais ampla, igual à do Médio: muitas partidas de verdade, nos dois modos, com a
        // exigência mínima já valendo desde a 1ª partida — se o ciclo baixar+queimar ainda existisse,
        // alguma semente bateria no teto de ações bem antes do normal.
        val rules = openingRules
        for (mode in GameMode.entries) {
            for (seed in 1L..150L) {
                playRound(mode, seed, List(mode.seatCount) { EasyBot(Random(seed * 17 + it)) }, maxActions = 800, rules = rules)
            }
        }
    }

    // ---------- propriedades ----------

    @Test
    fun `sempre devolve acao legal em partidas completas`() = runBlocking<Unit> {
        for (mode in GameMode.entries) {
            checkAll(PropTestConfig(iterations = 50, seed = 20_261_002), Arb.long()) { seed ->
                val bots = List(mode.seatCount) { EasyBot(Random(seed + it)) }
                playRound(mode, seed, bots) // confere cada ação contra legalActions
            }
        }
    }

    @Test
    fun `mesma semente produz as mesmas escolhas`() = runBlocking<Unit> {
        checkAll(PropTestConfig(iterations = 10, seed = 7), Arb.long()) { seed ->
            for (mode in GameMode.entries) {
                fun run() = playRound(mode, seed, List(mode.seatCount) { EasyBot(Random(seed * 31 + it)) })
                run() shouldBe run()
            }
        }
    }
}
