package com.gtranca.ai.hard

import com.gtranca.ai.HardBotConfig
import com.gtranca.ai.MediumBot
import com.gtranca.ai.cards
import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.RoundEngine
import com.gtranca.engine.dealRound
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MeldId
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.viewFor
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.doubles.shouldBeGreaterThan
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * [HardBot.evaluate]: XP de desempenho também pela métrica do Difícil (`docs/plano-xp.md`, Extensão 4) —
 * mesmo contrato de [MediumBot.evaluate], mas pela vantagem que o ISMCTS mede entre as candidatas da raiz
 * ([Ismcts.evaluate]), com a ação escolhida sempre forçada a entrar, mesmo fora do recorte do Médio.
 */
class HardBotEvaluateTest {

    /** Orçamento pequeno (só iterações): testes rápidos e determinísticos. */
    private val small = HardBotConfig(iterations = 6, timeLimitMillis = null, rolloutTurns = 2)

    /** Orçamento maior, para os cenários em que a busca precisa discriminar bem as candidatas. */
    private val tactical = HardBotConfig(iterations = 120, timeLimitMillis = null)

    // ---------- decisão forçada / fases fora da V1: sem avaliação ----------

    @Test
    fun `unica acao legal nao tem avaliacao`() {
        // §5.3 3 preto no topo trava o lixo: só resta comprar do monte.
        val state = fullScenario(hand = "KS KD KC 5C", phase = Phase.AWAITING_DRAW, discard = "3S")
        val legal = RoundEngine.legalActions(state, Seat(0))
        legal shouldBe listOf(Action.DrawFromStock)
        val view = state.viewFor(Seat(0))
        HardBot(Random(1), small).evaluate(view, legal, legal.single()) shouldBe null
    }

    @Test
    fun `fase de palpite da mao nao tem avaliacao`() {
        val state = dealRound(GameMode.INDIVIDUAL, Random(1))
        state.phase shouldBe Phase.DEAL_GUESS_HAND
        val seat = state.currentSeat
        val legal = RoundEngine.legalActions(state, seat)
        val view = state.viewFor(seat)
        HardBot(Random(1), small).evaluate(view, legal, legal.first()) shouldBe null
    }

    @Test
    fun `fase de palpite do morto nao tem avaliacao`() {
        val handGuess = dealRound(GameMode.INDIVIDUAL, Random(1))
        val afterHand = RoundEngine.apply(
            handGuess,
            handGuess.currentSeat,
            RoundEngine.legalActions(handGuess, handGuess.currentSeat).first(),
        )
        afterHand.phase shouldBe Phase.DEAL_GUESS_MORTO
        val seat = afterHand.currentSeat
        val legal = RoundEngine.legalActions(afterHand, seat)
        val view = afterHand.viewFor(seat)
        HardBot(Random(1), small).evaluate(view, legal, legal.first()) shouldBe null
    }

    @Test
    fun `fase finalizada nao tem avaliacao`() {
        val state = fullScenario(hand = "KS KD 7C 5C 9H 9D JS", ownMelds = listOf("4H 5H 6H"))
        val seat = Seat(0)
        val legal = RoundEngine.legalActions(state, seat)
        val finishedView = state.viewFor(seat).copy(phase = Phase.FINISHED)
        HardBot(Random(1), small).evaluate(finishedView, legal, legal.first()) shouldBe null
    }

    @Test
    fun `chosen fora de legal lanca`() {
        val state = fullScenario(hand = "KS KD 7C 5C 9H 9D JS", ownMelds = listOf("4H 5H 6H"))
        val view = state.viewFor(Seat(0))
        val legal = RoundEngine.legalActions(state, Seat(0))
        legal shouldNotContain Action.DrawFromStock // phase PLAYING: comprar não é legal aqui
        shouldThrow<IllegalArgumentException> {
            HardBot(Random(1), small).evaluate(view, legal, Action.DrawFromStock)
        }
    }

    // ---------- sanidade: o próprio Difícil tira nota alta pela própria régua ----------

    @Test
    fun `o Dificil avaliando a propria escolha tira nota alta`() {
        // §11.1 o lado já tem morto e canastra: baixar os reis (e descartar o 5♣) é claramente a melhor jogada.
        val state = fullScenario(
            hand = "KS KD KC 5C",
            ownMelds = listOf("4H 5H 6H 7H 8H 9H TH"),
            mortoStatus = listOf(MortoStatus.Taken(Side(0)), MortoStatus.Available),
        )
        val view = state.viewFor(Seat(0))
        val legal = RoundEngine.legalActions(state, Seat(0))
        val bot = HardBot(Random(3), tactical)
        val chosen = bot.chooseAction(view, legal)
        chosen.shouldBeInstanceOf<Action.CreateMeld>()

        val quality = bot.evaluate(view, legal, chosen)
        quality.shouldNotBe(null)
        quality!!.quality shouldBeGreaterThan 80.0
    }

    /**
     * XP de desempenho (Extensão 9, `docs/plano-xp.md`, 30/11/2026): `onProgress` dá o progresso REAL da busca
     * (não uma estimativa) — uma chamada por iteração de verdade, 1..[HardBotConfig.iterations] em ordem, cada
     * uma já com o total certo.
     */
    @Test
    fun `onProgress reporta cada iteracao ate o total do orcamento`() {
        val state = fullScenario(
            hand = "KS KD KC 5C",
            ownMelds = listOf("4H 5H 6H 7H 8H 9H TH"),
            mortoStatus = listOf(MortoStatus.Taken(Side(0)), MortoStatus.Available),
        )
        val view = state.viewFor(Seat(0))
        val legal = RoundEngine.legalActions(state, Seat(0))
        val bot = HardBot(Random(3), tactical)
        val chosen = bot.chooseAction(view, legal)

        val progress = mutableListOf<Pair<Int, Int>>()
        bot.evaluate(view, legal, chosen) { completed, total -> progress += completed to total }

        progress.map { it.second }.distinct() shouldBe listOf(tactical.iterations)
        progress.map { it.first } shouldBe (1..tactical.iterations).toList()
    }

    // ---------- fora do recorte do Médio ----------

    /**
     * Mesmo cenário de `HardBotTest.nao descarta a carta que deixa o adversario bater pegando o lixo`: o
     * adversário já tem morto e canastra (§11.1) e sabidamente só JH e JS na mão (pegou-os do lixo, §5.6).
     * Com o J♦ no topo ele pega o lixo com os dois valetes (§5.1) e fica sem cartas: bate. 5♠/8♦ dominam o
     * recorte do Médio (perKind=2): o J♦ normalmente nem entraria na busca.
     */
    private fun feedingScenario() = fullScenario(
        hand = "JD 5S 8D",
        opponentHand = "JH JS",
        opponentHandSize = 2,
        opponentMelds = listOf("4C 5C 6C 7C 8C 9C TC"),
        mortoStatus = listOf(MortoStatus.Available, MortoStatus.Taken(Side(1))),
    )

    private val feedingEvent =
        PublicEvent(Seat(1), Action.TakeDiscardPile(DiscardPlan.AddToMeld(MeldId(0))), cards("JH JS"))

    @Test
    fun `avalia um descarte claramente ruim mesmo fora do recorte do Medio`() {
        val state = feedingScenario()
        val view = state.viewFor(Seat(0))
        val legal = RoundEngine.legalActions(state, Seat(0))
        val badDiscard = legal.filterIsInstance<Action.Discard>().first { it.card.rank.symbol == 'J' }

        val scorer = MediumBot(Random(0)).apply { observe(feedingEvent) }
        val recorte = scorer.rankedCandidates(view, legal, perKind = tactical.candidatesPerKind)
        recorte shouldNotContain badDiscard // prova que o cenário está mesmo fora do recorte

        val bot = HardBot(Random(2), tactical)
        bot.observe(feedingEvent)
        val quality = bot.evaluate(view, legal, badDiscard)
        quality.shouldNotBe(null)
        quality!!.quality shouldBeGreaterThanOrEqual 0.0 // nunca lança; dentro da escala
    }

    // ---------- a própria baseline (preferida do Médio) ----------

    @Test
    fun `avaliar a propria preferida do Medio (baseline) nao lanca`() {
        val state = fullScenario(hand = "KS KD 7C 5C 9H 9D JS", ownMelds = listOf("4H 5H 6H"))
        val view = state.viewFor(Seat(0))
        val legal = RoundEngine.legalActions(state, Seat(0))
        val baseline = MediumBot(Random(0)).rankedCandidates(view, legal, perKind = small.candidatesPerKind).first()

        val quality = HardBot(Random(1), small).evaluate(view, legal, baseline)
        // pode ou não discriminar (best == worst é um `null` legítimo); o importante é não lançar.
        quality?.quality?.let { it shouldBeGreaterThanOrEqual 0.0 }
    }

    // ---------- baseline esvazia a mão, chosen não ----------

    @Test
    fun `avalia uma acao que nao esvazia a mao mesmo quando a preferida do Medio esvazia`() {
        // Caso do relatado "Dominó": com 6-6-6-coringa a preferida do Médio baixa tudo (morto direto, §9.2).
        val state = fullScenario(hand = "6S 6D 6C 2H")
        val view = state.viewFor(Seat(0))
        val legal = RoundEngine.legalActions(state, Seat(0))
        val baseline = MediumBot(Random(0)).rankedCandidates(view, legal, perKind = small.candidatesPerKind).first()
        baseline.shouldBeInstanceOf<Action.CreateMeld>()
        (baseline.cards.size == view.hand.size) shouldBe true // esvazia a mão

        val chosen = legal.filterIsInstance<Action.Discard>().first() // não esvazia a mão
        val quality = HardBot(Random(4), small).evaluate(view, legal, chosen)
        quality.shouldNotBe(null)
    }

    // ---------- sem rastro ----------

    @Test
    fun `evaluate nao altera o historico publico nem a vista`() {
        val state = fullScenario(hand = "KS KD 7C 5C 9H 9D JS", ownMelds = listOf("4H 5H 6H"))
        val bot = HardBot(Random(5), small)
        val view = state.viewFor(Seat(0))
        val viewBefore = view.copy()
        val eventsBefore = bot.observedEvents()
        val knownBefore = bot.knownHands(view)
        val legal = RoundEngine.legalActions(state, Seat(0))

        bot.evaluate(view, legal, legal.first())

        bot.observedEvents() shouldBe eventsBefore
        bot.knownHands(view) shouldBe knownBefore
        view shouldBe viewBefore
    }

    @Test
    fun `evaluate nao muda as metricas de chooseAction`() {
        val state = fullScenario(hand = "KS KD 7C 5C 9H 9D JS", ownMelds = listOf("4H 5H 6H"))
        val bot = HardBot(Random(5), small)
        val view = state.viewFor(Seat(0))
        val legal = RoundEngine.legalActions(state, Seat(0))

        bot.evaluate(view, legal, legal.first())

        bot.lastIterations shouldBe 0
        bot.lastOverrodeMedium shouldBe false
        bot.timeLimitHits shouldBe 0
        bot.searchFailures shouldBe 0
    }

    // ---------- orçamento: não escala com o número de candidatas/legal ----------

    @Test
    fun `evaluate custa o mesmo numero de iteracoes independente de forcar uma candidata extra na raiz`() {
        // Mesmo estado/vista para as duas chamadas: só muda se `chosen` já está no recorte do Médio (sem
        // candidata extra na raiz) ou fora dele (uma candidata extra, `rootCandidates.size + 1`). O número
        // de "tiques" do relógio (1 por cálculo do teto + 1 por iteração do laço) não deve mudar entre os
        // dois casos: o laço de iterações não depende de quantas candidatas disputam a raiz.
        val config = HardBotConfig(iterations = 5, timeLimitMillis = 10_000, rolloutTurns = 1)
        val state = fullScenario(hand = "KS KD 7C 5C 9H 9D JS", ownMelds = listOf("4H 5H 6H"))
        val view = state.viewFor(Seat(0))
        val legal = RoundEngine.legalActions(state, Seat(0))

        val recorte = MediumBot(Random(0)).rankedCandidates(view, legal, perKind = config.candidatesPerKind)
        val inRecorte = recorte.first()
        val outOfRecorte = legal.first { action -> recorte.none { it == action } }

        var ticks = 0
        val countingClock = { ticks++; ticks * 1_000_000L }

        ticks = 0
        HardBot(Random(1), config, countingClock).evaluate(view, legal, inRecorte)
        val ticksIn = ticks

        ticks = 0
        HardBot(Random(1), config, countingClock).evaluate(view, legal, outOfRecorte)
        val ticksOut = ticks

        ticksIn shouldBe ticksOut
    }
}
