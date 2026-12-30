package com.gtranca.game

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.RoundEngine
import com.gtranca.engine.model.ActionError
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Meld
import com.gtranca.engine.model.MeldError
import com.gtranca.engine.model.MeldId
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.RuleResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.SideTable
import com.gtranca.engine.model.TableMeld
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

class HumanTurnResolverTest {

    private fun cards(vararg text: String) = text.map(Card::parse)

    private fun meld(vararg text: String): Meld = (Meld.create(cards(*text)) as RuleResult.Ok).value

    /** Partida individual montada à mão; o assento 0 é o humano. */
    private fun state(
        hand: List<Card>,
        phase: Phase = Phase.PLAYING,
        discardPile: List<Card> = cards("KD"),
        table: SideTable = SideTable(),
        openingPending: List<Boolean> = listOf(false, false),
        openingMinCards: List<Int> = listOf(7, 7),
    ) = RoundState(
        mode = GameMode.INDIVIDUAL,
        hands = listOf(hand, cards("5C", "6C", "7C", "8D", "9D", "JD", "QD", "KS", "4S", "5S", "6S")),
        stock = cards("4C", "4D", "4H", "5D", "6D"),
        discardPile = discardPile,
        mortos = listOf(cards("9C", "9S", "TC"), cards("TD", "TS", "JC")),
        redThrees = listOf(emptyList(), emptyList()),
        tables = listOf(table, SideTable()),
        firstSeat = Seat(0),
        currentSeat = Seat(0),
        phase = phase,
        openingPending = openingPending,
        openingMinCards = openingMinCards,
    )

    private fun resolve(
        state: RoundState,
        intent: PlayIntent,
        selection: List<Card>,
        target: MeldId? = null,
        rules: com.gtranca.engine.RuleSet = com.gtranca.engine.RuleSet.DEFAULT,
    ): Resolution =
        HumanTurnResolver.resolve(intent, selection, RoundEngine.legalActions(state, Seat(0), rules), target) { action ->
            (RoundEngine.validate(state, Seat(0), action, rules) as? RuleResult.Failure)?.error
        }

    private val hand = cards("7H", "7H'", "8H", "9H", "QS", "QC", "QS'", "5D", "2C", "AS")

    @Test
    fun `selecao valida vira a acao legal correspondente`() {
        val result = resolve(state(hand), PlayIntent.CreateMeld, cards("9H", "7H", "8H"))
        val action = result.shouldBeInstanceOf<Resolution.Play>().action.shouldBeInstanceOf<Action.CreateMeld>()
        action.cards.classCounts() shouldBe cards("7H", "8H", "9H").classCounts()
        RoundEngine.legalActions(state(hand), Seat(0)) shouldContain action
    }

    @Test
    fun `destino da selecao - jogos que recebem tudo e conjunto vazio so com conjunto novo`() {
        val table = SideTable(listOf(TableMeld(MeldId(1), meld("4H", "5H", "6H"))))
        val s = state(hand, table = table)
        val legal = RoundEngine.legalActions(s, Seat(0))
        HumanTurnResolver.addTargets(legal, cards("7H")) shouldBe setOf(MeldId(1))
        HumanTurnResolver.addTargets(legal, cards("7H", "QS")) shouldBe emptySet()
        HumanTurnResolver.canCreateNew(legal, cards("QS", "QC", "QS'")) shouldBe true
        HumanTurnResolver.canCreateNew(legal, cards("7H")) shouldBe false
        // O toque no conjunto vazio só baixa conjunto novo; um acréscimo não vale ali.
        resolve(s, PlayIntent.NewMeld, cards("QS", "QC", "QS'")).shouldBeInstanceOf<Resolution.Play>()
            .action.shouldBeInstanceOf<Action.CreateMeld>()
        resolve(s, PlayIntent.NewMeld, cards("7H")).shouldBeInstanceOf<Resolution.Rejected>()
    }

    @Test
    fun `selecao com a outra copia da carta tambem casa (cartas representativas)`() {
        val result = resolve(state(hand), PlayIntent.CreateMeld, cards("7H'", "8H", "9H"))
        val action = result.shouldBeInstanceOf<Resolution.Play>().action
        // Aplica-se a ação de legal (com a cópia representativa), nunca a montada com a carta física.
        RoundEngine.legalActions(state(hand), Seat(0)) shouldContain action
        RoundEngine.apply(state(hand), Seat(0), action).tables[0].melds.size shouldBe 1
    }

    @Test
    fun `selecao invalida produz o motivo do motor`() {
        // §6.1 naturais que não são do mesmo naipe nem do mesmo número.
        resolve(state(hand), PlayIntent.CreateMeld, cards("7H", "QS", "5D")) shouldBe
            Resolution.Rejected(MeldError.NOT_A_SEQUENCE_OR_GROUP)
        // §6.2 menos de 3 cartas.
        resolve(state(hand), PlayIntent.CreateMeld, cards("7H", "8H")) shouldBe Resolution.Rejected(MeldError.TOO_FEW_CARDS)
        // §4.3 antes de comprar não se baixa.
        resolve(state(hand, Phase.AWAITING_DRAW), PlayIntent.CreateMeld, cards("7H", "8H", "9H")) shouldBe
            Resolution.Rejected(ActionError.MUST_DRAW_FIRST)
    }

    @Test
    fun `descarte exige exatamente uma carta e casa pela classe`() {
        resolve(state(hand), PlayIntent.Discard, cards("7H", "8H")) shouldBe Resolution.SelectOneCardToDiscard
        resolve(state(hand), PlayIntent.Discard, emptyList()) shouldBe Resolution.SelectOneCardToDiscard
        val play = resolve(state(hand), PlayIntent.Discard, cards("QS'")).shouldBeInstanceOf<Resolution.Play>()
        (play.action as Action.Discard).card.cardClass shouldBe Card.parse("QS").cardClass
    }

    @Test
    fun `Baixar so vale quando a selecao forma jogo novo ou completa um jogo da mesa`() {
        val table = SideTable(listOf(TableMeld(MeldId(4), meld("4H", "5H", "6H"))), nextMeldId = 5)
        val legal = RoundEngine.legalActions(state(hand, table = table), Seat(0))
        HumanTurnResolver.canMeld(legal, cards("7H", "8H", "9H")) shouldBe true // §6.1 jogo novo
        HumanTurnResolver.canMeld(legal, cards("7H")) shouldBe true // §6.4 completa o jogo da mesa
        HumanTurnResolver.canMeld(legal, cards("7H", "QS")) shouldBe false
        HumanTurnResolver.canMeld(legal, emptyList()) shouldBe false
        // Só um jogo aceita: "Baixar" acrescenta nele.
        val add = resolve(state(hand, table = table), PlayIntent.CreateMeld, cards("7H")).shouldBeInstanceOf<Resolution.Play>()
        add.action.shouldBeInstanceOf<Action.AddToMeld>().meldId shouldBe MeldId(4)
    }

    @Test
    fun `Baixar com mais de uma possibilidade mostra as opcoes, a que mais pontua primeiro (nada automatico)`() {
        val table = SideTable(
            listOf(TableMeld(MeldId(0), meld("4H", "5H", "6H")), TableMeld(MeldId(1), meld("8H'", "9H'", "TH"))),
            nextMeldId = 2,
        )
        val choice = resolve(state(hand, table = table), PlayIntent.CreateMeld, cards("7H")).shouldBeInstanceOf<Resolution.ChooseMeld>()
        choice.options.map { (it as Action.AddToMeld).meldId } shouldContainExactlyInAnyOrder listOf(MeldId(0), MeldId(1))
        // Jogo novo e acréscimo ao mesmo tempo: as duas opções aparecem.
        // §6.4 grupos podem se repetir: três 5 formam um grupo novo ou completam o grupo de 5 da mesa.
        val one = SideTable(listOf(TableMeld(MeldId(0), meld("5C", "5D", "5S"))), nextMeldId = 1)
        val mixed = resolve(state(cards("5H", "5D'", "5S'", "KH"), table = one), PlayIntent.CreateMeld, cards("5H", "5D'", "5S'"))
            .shouldBeInstanceOf<Resolution.ChooseMeld>()
        mixed.options.map { it::class } shouldContainExactlyInAnyOrder listOf(Action.CreateMeld::class, Action.AddToMeld::class)
    }

    @Test
    fun `§6_4 sequencia que cabe na da mesa pede escolha entre jogo novo e acrescimo`() {
        // Relato de um testador (30/12/2026): canastra 7..K♦ na mesa, 4♦ 5♦ na mão e 6♦ no topo do lixo.
        val table = SideTable(listOf(TableMeld(MeldId(0), meld("7D", "8D", "9D", "TD", "JD", "QD", "KD"))), nextMeldId = 1)
        val take = state(cards("4D", "5D", "2C", "KS", "QS"), Phase.AWAITING_DRAW, discardPile = cards("9C", "6D"), table = table)
        val plans = resolve(take, PlayIntent.TakeDiscardPile, cards("4D", "5D")).shouldBeInstanceOf<Resolution.ChoosePlan>()
        plans.options.map { it.plan::class } shouldContainExactlyInAnyOrder listOf(DiscardPlan.NewMeld::class, DiscardPlan.AddToMeld::class)
        // Com a canastra indicada na mesa, a intenção é clara: acrescenta.
        resolve(take, PlayIntent.TakeDiscardPile, cards("4D", "5D"), target = MeldId(0)).shouldBeInstanceOf<Resolution.Play>()
            .action.shouldBeInstanceOf<Action.TakeDiscardPile>().plan.shouldBeInstanceOf<DiscardPlan.AddToMeld>()
        // Baixando da mão, "Baixar" também mostra as duas opções.
        val play = state(cards("4D", "5D", "6D", "KS", "QS"), table = table)
        val melds = resolve(play, PlayIntent.CreateMeld, cards("4D", "5D", "6D")).shouldBeInstanceOf<Resolution.ChooseMeld>()
        melds.options.map { it::class } shouldContainExactlyInAnyOrder listOf(Action.CreateMeld::class, Action.AddToMeld::class)
    }

    @Test
    fun `acrescimo casa com o conjunto indicado`() {
        val table = SideTable(listOf(TableMeld(MeldId(4), meld("4H", "5H", "6H"))), nextMeldId = 5)
        val result = resolve(state(hand, table = table), PlayIntent.AddToMeld(MeldId(4)), cards("7H'"))
        val action = result.shouldBeInstanceOf<Resolution.Play>().action.shouldBeInstanceOf<Action.AddToMeld>()
        action.meldId shouldBe MeldId(4)
        // §6.4 conjunto inexistente.
        resolve(state(hand, table = table), PlayIntent.AddToMeld(MeldId(9)), cards("7H")) shouldBe
            Resolution.Rejected(MeldError.MELD_NOT_FOUND)
    }

    @Test
    fun `pegar o lixo com mais de um plano compativel pede escolha`() {
        // Topo 8H; na mesa 4-5-6H e um grupo de 8. Selecionando 7H, ele pode ir à sequência com o topo (§5.1).
        val table = SideTable(
            listOf(TableMeld(MeldId(0), meld("4H", "5H", "6H")), TableMeld(MeldId(1), meld("8C", "8D", "8S"))),
            nextMeldId = 2,
        )
        val s = state(hand, Phase.AWAITING_DRAW, discardPile = cards("5C", "8H'"), table = table)
        // Sem indicação: nunca executa sozinho; é engano, com todos os planos legais para "Ver opções", do que usa
        // menos cartas da mão ao que usa mais (o topo sozinho no grupo de 8 vem primeiro).
        val all = RoundEngine.legalActions(s, Seat(0)).filterIsInstance<Action.TakeDiscardPile>()
        val choice0 = resolve(s, PlayIntent.TakeDiscardPile, emptyList()).shouldBeInstanceOf<Resolution.TakeMistake>()
        choice0.indicated shouldBe false
        choice0.options shouldContainExactlyInAnyOrder all
        choice0.options.first() shouldBe Action.TakeDiscardPile(DiscardPlan.AddToMeld(MeldId(1)))
        choice0.options.map { HumanTurnResolver.handCardsOf(it).size } shouldBe choice0.options.map { HumanTurnResolver.handCardsOf(it).size }.sorted()
        // 7H: só o acréscimo à sequência 4-5-6H com o topo (7-8 sozinhos não formam conjunto novo).
        val withSeven = resolve(s, PlayIntent.TakeDiscardPile, cards("7H'"))
        withSeven.shouldBeInstanceOf<Resolution.Play>().action shouldBe
            Action.TakeDiscardPile(DiscardPlan.AddToMeld(MeldId(0), cards("7H")))
        // 8H + 2C: o topo 8H' forma grupo novo de 8 ou entra no grupo de 8 da mesa: o humano escolhe.
        val choice = resolve(s, PlayIntent.TakeDiscardPile, cards("8H", "2C"))
        choice.shouldBeInstanceOf<Resolution.ChoosePlan>().options.map { it.plan } shouldContainExactlyInAnyOrder listOf(
            DiscardPlan.NewMeld(cards("8H", "2C")),
            DiscardPlan.AddToMeld(MeldId(1), cards("8H", "2C")),
        )
        // Indicando o grupo de 8 na mesa, as mesmas cartas viram uma jogada só: executa direto.
        resolve(s, PlayIntent.TakeDiscardPile, cards("8H", "2C"), MeldId(1)) shouldBe
            Resolution.Play(Action.TakeDiscardPile(DiscardPlan.AddToMeld(MeldId(1), cards("8H", "2C"))))
        // Só o grupo de 8 indicado, sem cartas da mão: o topo sozinho vai a ele.
        resolve(s, PlayIntent.TakeDiscardPile, emptyList(), MeldId(1)) shouldBe
            Resolution.Play(Action.TakeDiscardPile(DiscardPlan.AddToMeld(MeldId(1))))
    }

    @Test
    fun `§5_1 indicacao que nao casa com nenhum plano e engano com o motivo e todas as opcoes`() {
        val table = SideTable(
            listOf(TableMeld(MeldId(0), meld("4H", "5H", "6H")), TableMeld(MeldId(1), meld("8C", "8D", "8S"))),
            nextMeldId = 2,
        )
        val s = state(hand, Phase.AWAITING_DRAW, discardPile = cards("5C", "8H'"), table = table)
        val all = RoundEngine.legalActions(s, Seat(0)).filterIsInstance<Action.TakeDiscardPile>()
        // O topo 8H' sozinho não entra na sequência 4-5-6H (falta o 7H).
        val mistake = resolve(s, PlayIntent.TakeDiscardPile, emptyList(), MeldId(0)).shouldBeInstanceOf<Resolution.TakeMistake>()
        mistake.indicated shouldBe true
        (mistake.reason != null) shouldBe true
        mistake.options shouldContainExactlyInAnyOrder all
        // QS + QC não formam conjunto com o 8H'.
        resolve(s, PlayIntent.TakeDiscardPile, cards("QS", "QC")).shouldBeInstanceOf<Resolution.TakeMistake>().indicated shouldBe true
    }

    @Test
    fun `lixo travado por 3 preto explica o motivo`() {
        // §5.3 3 preto no topo trava o lixo.
        val s = state(hand, Phase.AWAITING_DRAW, discardPile = cards("QH", "3S"))
        resolve(s, PlayIntent.TakeDiscardPile, cards("QS", "QC")) shouldBe Resolution.Rejected(ActionError.DISCARD_PILE_LOCKED)
    }

    @Test
    fun `destaque vem das jogadas legais e acompanha a selecao`() {
        val legal = RoundEngine.legalActions(state(hand), Seat(0))
        val all = HumanTurnResolver.highlightCounts(legal, emptyList())
        all.keys shouldContain Card.parse("7H").cardClass
        all.keys shouldContain Card.parse("QS").cardClass
        // 5D não forma conjunto com nenhuma carta da mão.
        (Card.parse("5D").cardClass in all) shouldBe false
        // Selecionando QS, só cartas que completam algum conjunto com ela.
        val withQueen = HumanTurnResolver.highlightCounts(legal, cards("QS"))
        (Card.parse("7H").cardClass in withQueen) shouldBe false
        withQueen.keys shouldContain Card.parse("QC").cardClass
    }

    @Test
    fun `destaque por copias - a 2a copia de uma carta selecionada so acende se alguma jogada usa as duas`() {
        // §6.1 8-9-10♥ usa um só 8♥; não há grupo de 8 (só dois 8 e nenhum coringa).
        val hand2 = cards("8H", "8H'", "9H", "TH", "KS", "KC", "5D", "6C", "4S", "AS")
        val legal = RoundEngine.legalActions(state(hand2), Seat(0))
        val sorted = hand2
        HumanTurnResolver.highlightedCards(sorted, legal, cards("8H")) shouldBe cards("9H", "TH").toSet()
        // Sem seleção, também por contagem: um só 8♥ é destacado (o primeiro na ordem da mão).
        HumanTurnResolver.highlightedCards(sorted, legal, emptyList()) shouldBe cards("8H", "9H", "TH").toSet()
        // Com o coringa na mão, o grupo 8♥ 8♥' 2♣ usa as duas cópias: a 2ª acende com a 1ª selecionada.
        val hand3 = hand2 + cards("2C")
        val legal3 = RoundEngine.legalActions(state(hand3), Seat(0))
        HumanTurnResolver.highlightedCards(hand3, legal3, cards("8H")) shouldContain Card.parse("8H'")
    }

    @Test
    fun `§5_1 cenario do usuario - sem selecao pede escolha entre acrescentar ao grupo e sequencia nova com coringa`() {
        // Na mesa, um grupo de 8 que aceita o topo 8♥ sozinho; na mão, 2♣ e 9♥, que com o topo formam 8♥ 9♥ 2♣.
        val hand = cards("2C", "9H", "QS", "QC", "5D", "AS", "KD")
        val table = SideTable(listOf(TableMeld(MeldId(1), meld("8C", "8D", "8S"))), nextMeldId = 2)
        val s = state(hand, Phase.AWAITING_DRAW, discardPile = cards("5C", "8H"), table = table)
        val legal = RoundEngine.legalActions(s, Seat(0))
        val addToGroup = Action.TakeDiscardPile(DiscardPlan.AddToMeld(MeldId(1)))
        val sequence = legal.filterIsInstance<Action.TakeDiscardPile>().single {
            it.plan is DiscardPlan.NewMeld && HumanTurnResolver.handCardsOf(it).classCounts() == cards("2C", "9H").classCounts()
        }
        // Sem indicação: engano, e "Ver opções" traz os dois planos; nada é aplicado.
        val choice = resolve(s, PlayIntent.TakeDiscardPile, emptyList()).shouldBeInstanceOf<Resolution.TakeMistake>()
        choice.options shouldContain addToGroup
        choice.options shouldContain sequence
        // Escolher a sequência aplica a sequência.
        val after = RoundEngine.apply(s, Seat(0), sequence)
        after.tables[0].melds.last().meld.cards.classCounts() shouldBe cards("8H", "9H", "2C").classCounts()
        // Com 2♣ e 9♥ selecionados, só a sequência usa exatamente essas cartas: executa direto.
        resolve(s, PlayIntent.TakeDiscardPile, cards("9H", "2C")) shouldBe Resolution.Play(sequence)
    }

    @Test
    fun `§5_1 plano unico no total sem indicacao e jogado direto`() {
        // Só o grupo de 8 aceita o topo; nenhuma combinação da mão forma conjunto com ele.
        val hand = cards("QS", "QC", "5D", "AS", "KD", "4S", "7C")
        val table = SideTable(listOf(TableMeld(MeldId(1), meld("8C", "8D", "8S"))), nextMeldId = 2)
        val s = state(hand, Phase.AWAITING_DRAW, discardPile = cards("5C", "8H"), table = table)
        val only = Action.TakeDiscardPile(DiscardPlan.AddToMeld(MeldId(1)))
        RoundEngine.legalActions(s, Seat(0)).filterIsInstance<Action.TakeDiscardPile>() shouldBe listOf(only)
        resolve(s, PlayIntent.TakeDiscardPile, emptyList()) shouldBe Resolution.Play(only)
        // Indicando o grupo, aplica.
        resolve(s, PlayIntent.TakeDiscardPile, emptyList(), MeldId(1)) shouldBe Resolution.Play(only)
    }

    /**
     * §6.7 "Queimar jogada" segue o mesmo padrão de `DeclineDraw`/`DrawFromStock`: sem cartas envolvidas, só
     * confere se `Action.BurnOpeningAttempt` está em `legal` (telas-app.md 3.8.3, `GameViewModel.canBurnOpeningAttempt`).
     * Desde o achado de 19/12/2026, só é legal com algo já baixado na mesa do lado nesta jogada (`melded > 0`).
     */
    @Test
    fun `§6_7 queimar a jogada resolve quando esta em legal, senao recusa com o motivo do motor`() {
        val rules = com.gtranca.engine.RuleSet.DEFAULT.copy(openWithMinCardsPastHalfScore = true)
        val hand = cards("QS", "QC", "5D", "AS", "KD", "4S", "7C")
        // Tentativa em andamento (abaixo das 7 exigidas): mesa do lado já tem algo baixado nesta jogada.
        val attempt = SideTable(listOf(TableMeld(MeldId(1), meld("8H", "8S", "8C"))), nextMeldId = 2)
        // Depois de comprar (PLAYING), com a regra ligada e o próprio lado ainda sem abrir: legal.
        val playing = state(hand, Phase.PLAYING, table = attempt, openingPending = listOf(true, false))
        RoundEngine.legalActions(playing, Seat(0), rules) shouldContain Action.BurnOpeningAttempt
        resolve(playing, PlayIntent.BurnOpeningAttempt, emptyList(), rules = rules) shouldBe Resolution.Play(Action.BurnOpeningAttempt)

        // Sem a regra ligada (padrão da mesa), nunca é legal: recusa com o motivo do motor.
        val withoutRule = resolve(playing, PlayIntent.BurnOpeningAttempt, emptyList())
            .shouldBeInstanceOf<Resolution.Rejected>()
        withoutRule.reason shouldBe ActionError.BURN_NOT_ALLOWED

        // Antes de comprar (AWAITING_DRAW), mesmo com a regra ligada: ainda não é a etapa certa.
        val beforeDraw = state(hand, Phase.AWAITING_DRAW, openingPending = listOf(true, false))
        val tooEarly = resolve(beforeDraw, PlayIntent.BurnOpeningAttempt, emptyList(), rules = rules)
            .shouldBeInstanceOf<Resolution.Rejected>()
        tooEarly.reason shouldBe ActionError.BURN_NOT_ALLOWED
    }
}

