package com.gtranca.engine

import com.gtranca.engine.model.ActionError
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.HandPenalty
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundRecord
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.ScoreLine
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideScore
import com.gtranca.engine.model.cards
import com.gtranca.engine.model.shouldBeOk
import com.gtranca.engine.model.shouldFailWith
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** §6.7 / §14.2 `openWithMinCardsPastHalfScore`: baixada mínima para abrir a partida após metade da pontuação. */
class OpeningMinCardsTest {

    private val rules = RuleSet.DEFAULT.copy(openWithMinCardsPastHalfScore = true)

    private fun RoundState.actR(seat: Int, action: Action) = RoundEngine.apply(this, Seat(seat), action, rules)
    private fun RoundState.checkR(seat: Int, action: Action) = RoundEngine.validate(this, Seat(seat), action, rules)

    /** Registro de partida com o total por lado dado em [sideTotals] (tudo no `goOut`, só para somar fácil). */
    private fun record(number: Int, sideTotals: List<Int>): RoundRecord = RoundRecord(
        number = number,
        result = RoundResult.NoWinner,
        scores = sideTotals.mapIndexed { i, total ->
            SideScore(
                side = Side(i),
                redThrees = ScoreLine.ZERO,
                cleanCanastas = ScoreLine.ZERO,
                dirtyCanastas = ScoreLine.ZERO,
                goOut = total,
                mortoNotTaken = 0,
                hand = HandPenalty(ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO),
            )
        },
    )

    @Test
    fun `abrir com um unico conjunto de 7 ou mais cartas libera o lado para descartar`() {
        // §6.7 um único conjunto que feche o valor exigido (7, base) já abre a partida
        val s = round {
            hand(0, "4H 5H 6H 7H 8H 9H TH KS")
            phase = Phase.PLAYING
            openingPending = listOf(true, false)
        }
        // §6.7 achado de 19/12/2026: antes de baixar qualquer coisa, descartar já é livre (mesa do lado vazia)
        s.checkR(0, discardCard("KS")).shouldBeOk()
        val opened = s.actR(0, create("4H 5H 6H 7H 8H 9H TH"))
        opened.openingPending[0] shouldBe false
        opened.checkR(0, discardCard("KS")).shouldBeOk()
        // sem a regra ligada, descartar sem ter baixado nada é livre
        s.check(0, discardCard("KS")).shouldBeOk()
    }

    @Test
    fun `abrir com dois conjuntos novos cuja soma feche o valor na mesma jogada`() {
        // §6.7 "um único jogador, numa única jogada, antes do descarte": a soma de 2+ conjuntos novos vale
        val s = round {
            hand(0, "7D 7S 7C 8D 8S 8C 8H KS")
            phase = Phase.PLAYING
            openingPending = listOf(true, false)
        }
        val afterFirst = s.actR(0, create("7D 7S 7C"))
        afterFirst.openingPending[0] shouldBe true // 3 < 7, ainda não abriu
        afterFirst.checkR(0, discardCard("KS")) shouldFailWith ActionError.MUST_OPEN_OR_BURN_BEFORE_DISCARD
        val afterSecond = afterFirst.actR(0, create("8D 8S 8C 8H"))
        afterSecond.openingPending[0] shouldBe false // 3 + 4 = 7
        afterSecond.checkR(0, discardCard("KS")).shouldBeOk()
    }

    @Test
    fun `abrir usando o topo do lixo, a mao e as demais cartas do lixo em conjuntos separados`() {
        // §6.7 topo + mão fecham um conjunto; as demais cartas do lixo (§5.2) completam outro, na mesma jogada
        val s = round {
            hand(0, "8H 9H KS QD")
            discard("4D 5D 6D 7D TH")
            phase = Phase.AWAITING_DRAW
            openingPending = listOf(true, false)
        }
        val taken = s.actR(0, takeNew("8H 9H")) // sequência 8H-9H-TH (3 cartas); resto do lixo (4D 5D 6D 7D) vai pra mão
        taken.openingPending[0] shouldBe true // 3 < 7
        taken.hand(0) shouldContainExactlyInAnyOrder cards("KS QD 4D 5D 6D 7D")
        val opened = taken.actR(0, create("4D 5D 6D 7D")) // sequência de 4 cartas: 3 + 4 = 7
        opened.openingPending[0] shouldBe false
        opened.checkR(0, discardCard("KS")).shouldBeOk()
    }

    @Test
    fun `baixar parcial e nao completar prende o descarte ate completar ou queimar`() {
        // §6.7 "queimar a jogada": uma vez que o lado já tentou baixar (tentativa em andamento, abaixo do
        // valor exigido), o jogador da vez não pode descartar sem antes completar ou queimar
        val s = round {
            hand(0, "4H 5H 6H KS")
            phase = Phase.PLAYING
            openingPending = listOf(true, false)
        }
        val melded = s.actR(0, create("4H 5H 6H")) // 3 < 7: tentativa em andamento
        melded.checkR(0, discardCard("KS")) shouldFailWith ActionError.MUST_OPEN_OR_BURN_BEFORE_DISCARD
        melded.checkR(0, Action.BurnOpeningAttempt).shouldBeOk()
        // legalActions concorda: com a regra ligada, Discard some e BurnOpeningAttempt aparece
        val withRule = LegalActions.generate(melded, Seat(0), rules)
        withRule shouldContain Action.BurnOpeningAttempt
        withRule.filterIsInstance<Action.Discard>().shouldBeEmpty()
    }

    @Test
    fun `comprar e descartar sem tentar baixar nada eh livre e sem custo`() {
        // §6.7 achado de 19/12/2026: enquanto o lado não tentar baixar nada nesta jogada (mesa do lado vazia),
        // descartar é sempre legal, mesmo pendente — sem precisar abrir nem queimar, e sem nenhum custo
        val s = round {
            hand(0, "4H 5H 6H KS")
            stock("9D 5C 6C")
            openingPending = listOf(true, false)
        }
        val drawn = s.actR(0, Action.DrawFromStock)
        drawn.checkR(0, discardCard("KS")).shouldBeOk()
        // nada para desfazer: BurnOpeningAttempt não se aplica
        drawn.checkR(0, Action.BurnOpeningAttempt) shouldFailWith ActionError.BURN_NOT_ALLOWED
        val withRule = LegalActions.generate(drawn, Seat(0), rules)
        withRule.shouldNotContain(Action.BurnOpeningAttempt)
        withRule shouldContain discardCard("KS")
        // a exigência (valor e partida) continua exatamente igual, passando para a próxima vez
        val afterDiscard = drawn.actR(0, discardCard("KS"))
        afterDiscard.openingPending[0] shouldBe true
        afterDiscard.openingMinCards[0] shouldBe 7
    }

    @Test
    fun `em duplas comprar e descartar sem tentar nada passa a exigencia intacta para o parceiro`() {
        // §6.7 achado de 19/12/2026: "passa para a próxima vez: a do parceiro, em duplas, ou a dele mesmo"
        val s = round(GameMode.DUPLAS) {
            hand(0, "4H 5H 6H KS") // assento 0, lado 0, pendente
            hand(1, "KD QD") // assento 1, lado 1 (já aberto)
            hand(2, "7D 7S 7C") // assento 2, lado 0 (parceiro de 0)
            stock("9S 5C 6C")
            openingPending = listOf(true, false)
        }
        val drawn0 = s.actR(0, Action.DrawFromStock)
        drawn0.checkR(0, Action.BurnOpeningAttempt) shouldFailWith ActionError.BURN_NOT_ALLOWED
        val afterSeat0 = drawn0.actR(0, discardCard("KS"))
        afterSeat0.currentSeat shouldBe Seat(1)
        // a exigência do lado 0 continua intacta
        afterSeat0.openingPending shouldBe listOf(true, false)
        afterSeat0.openingMinCards shouldBe listOf(7, 7)

        val drawn1 = afterSeat0.actR(1, Action.DrawFromStock)
        val afterSeat1 = drawn1.actR(1, discardCard("KD"))
        afterSeat1.currentSeat shouldBe Seat(2)

        // chega a vez do parceiro (assento 2, mesmo lado 0): exigência ainda em 7, intacta
        afterSeat1.openingPending shouldBe listOf(true, false)
        afterSeat1.openingMinCards shouldBe listOf(7, 7)
        val drawn2 = afterSeat1.actR(2, Action.DrawFromStock) // compra "6C" (3º topo do monte)
        drawn2.checkR(2, discardCard("6C")).shouldBeOk() // livre também para o parceiro, sem ter tentado nada
    }

    @Test
    fun `queimar depois de comprar do monte desfaz os conjuntos e soma 2 ao valor exigido`() {
        // §6.7 etapa 1 foi DrawFromStock: só desfaz os conjuntos, a compra fica e a jogada continua em PLAYING
        val s = round {
            hand(0, "4H 5H 6H KS")
            stock("9D 5C 6C")
            openingPending = listOf(true, false)
        }
        val drawn = s.actR(0, Action.DrawFromStock)
        val melded = drawn.actR(0, create("4H 5H 6H"))
        melded.table(0).melds.size shouldBe 1
        val burned = melded.actR(0, Action.BurnOpeningAttempt)
        burned.table(0).melds.shouldBeEmpty()
        burned.hand(0) shouldContainExactlyInAnyOrder cards("4H 5H 6H KS 9D")
        burned.discardPile.shouldBeEmpty()
        burned.openingMinCards[0] shouldBe 9
        burned.openingBurnedThisTurn shouldBe true
        burned.phase shouldBe Phase.PLAYING // a compra já feita não volta
        burned.checkR(0, discardCard("KS")).shouldBeOk() // liberado pela queimada
    }

    @Test
    fun `queimar depois de pegar o lixo devolve a mao e o lixo exatamente como estavam antes`() {
        // §6.7 etapa 1 foi TakeDiscardPile: desfaz tudo, inclusive a pilha do lixo; volta a AWAITING_DRAW
        val s = round {
            hand(0, "7S 7D KS QD")
            discard("4C 9H 7H")
            openingPending = listOf(true, false)
        }
        val taken = s.actR(0, takeNew("7S 7D"))
        taken.discardPile.shouldBeEmpty()
        val burned = taken.actR(0, Action.BurnOpeningAttempt)
        burned.hand(0) shouldContainExactlyInAnyOrder cards("7S 7D KS QD")
        burned.discardPile shouldContainExactly cards("4C 9H 7H")
        burned.table(0).melds.shouldBeEmpty()
        burned.phase shouldBe Phase.AWAITING_DRAW
        burned.openingMinCards[0] shouldBe 9
        // livre para comprar do monte de novo, ou tentar o lixo de novo (restaurado)
        burned.checkR(0, Action.DrawFromStock).shouldBeOk()
        burned.checkR(0, takeNew("7S 7D")).shouldBeOk()
    }

    @Test
    fun `depois de queimar ainda e possivel abrir na mesma jogada atingindo o novo valor`() {
        // §6.7 queimar não termina a jogada; juntando o novo valor exigido, abre ali mesmo
        val s = round {
            hand(0, "4H 5H 6H 7D 7S 7C 8D 8S 8C 8H KS")
            phase = Phase.PLAYING
            openingPending = listOf(true, false)
        }
        val melded = s.actR(0, create("4H 5H 6H"))
        val burned = melded.actR(0, Action.BurnOpeningAttempt) // agora exige 9
        burned.openingMinCards[0] shouldBe 9
        burned.table(0).melds.shouldBeEmpty()
        val m1 = burned.actR(0, create("7D 7S 7C"))
        val m2 = m1.actR(0, create("8D 8S 8C 8H"))
        m2.openingPending[0] shouldBe true // 7 < 9 ainda
        val m3 = m2.actR(0, create("4H 5H 6H"))
        m3.openingPending[0] shouldBe false // 10 >= 9
        m3.checkR(0, discardCard("KS")).shouldBeOk()
    }

    @Test
    fun `pode queimar mais de uma vez na mesma jogada, somando 2 a cada vez`() {
        // §6.7 "pode queimar mais de uma vez na mesma jogada"
        val s = round {
            hand(0, "4H 5H 6H KS")
            phase = Phase.PLAYING
            openingPending = listOf(true, false)
        }
        val melded = s.actR(0, create("4H 5H 6H"))
        val burnedOnce = melded.actR(0, Action.BurnOpeningAttempt)
        burnedOnce.openingMinCards[0] shouldBe 9
        val meldedAgain = burnedOnce.actR(0, create("4H 5H 6H"))
        val burnedTwice = meldedAgain.actR(0, Action.BurnOpeningAttempt)
        burnedTwice.openingMinCards[0] shouldBe 11
        burnedTwice.table(0).melds.shouldBeEmpty()
    }

    @Test
    fun `em duplas a regra e por lado - um parceiro queima e o outro abre depois, passando a vez de verdade`() {
        // §6.7 "os dois parceiros voltam a baixar... normalmente"; a exigência (e o acréscimo por queimada)
        // é do LADO, não do assento, e sobrevive à passagem de vez (inclusive pela vez de um lado diferente)
        val s = round(GameMode.DUPLAS) {
            hand(0, "4H 5H 6H KS") // assento 0, lado 0
            hand(1, "KD QD") // assento 1, lado 1 (nao precisa abrir: openingPending[1] = false)
            hand(2, "7D 7S 7C 8D 8S 8C 9D 9S 9C KH") // assento 2, lado 0 (parceiro de 0)
            stock("9S 5C 6C")
            openingPending = listOf(true, false)
        }

        // assento 0: compra, baixa 3 (nao fecha 7), queima (vira 9) e descarta - liberado pela queimada
        val drawn0 = s.actR(0, Action.DrawFromStock)
        val melded0 = drawn0.actR(0, create("4H 5H 6H"))
        val burned0 = melded0.actR(0, Action.BurnOpeningAttempt)
        burned0.table(0).melds.shouldBeEmpty()
        burned0.openingMinCards[0] shouldBe 9
        val afterSeat0 = burned0.actR(0, discardCard("KS")) // passTurn -> beginTurn do assento 1
        afterSeat0.currentSeat shouldBe Seat(1)
        afterSeat0.phase shouldBe Phase.AWAITING_DRAW
        // o reset por jogada (beginTurn) não mexe no que é do lado
        afterSeat0.openingPending shouldBe listOf(true, false)
        afterSeat0.openingMinCards shouldBe listOf(9, 7)
        afterSeat0.openingBurnedThisTurn shouldBe false

        // assento 1 (lado 1, já "aberto"): joga a vez dele normalmente, sem nenhuma restrição
        val drawn1 = afterSeat0.actR(1, Action.DrawFromStock)
        drawn1.hand(1) shouldContainExactlyInAnyOrder cards("KD QD 5C")
        val beforeSeat2 = drawn1.actR(1, discardCard("5C"))
        beforeSeat2.currentSeat shouldBe Seat(2)
        // depois da vez (inteira) do OUTRO lado, o valor exigido do lado 0 continua elevado e pendente
        beforeSeat2.openingPending shouldBe listOf(true, false)
        beforeSeat2.openingMinCards shouldBe listOf(9, 7)

        // assento 2 (parceiro de 0, mesmo lado): precisa do novo valor (9), não do valor-base (7)
        val drawn2 = beforeSeat2.actR(2, Action.DrawFromStock)
        val m1 = drawn2.actR(2, create("7D 7S 7C"))
        val m2 = m1.actR(2, create("8D 8S 8C"))
        m2.openingPending[0] shouldBe true // 6 < 9, ainda nao abriu
        m2.checkR(2, discardCard("KH")) shouldFailWith ActionError.MUST_OPEN_OR_BURN_BEFORE_DISCARD
        val m3 = m2.actR(2, create("9D 9S 9C"))
        m3.openingPending[0] shouldBe false // 9 >= 9: o parceiro termina de abrir o lado
        // dali em diante, descarta normal (nenhum dos dois precisa abrir de novo nesta partida)
        m3.checkR(2, discardCard("KH")).shouldBeOk()
    }

    @Test
    fun `burn so e legal com a regra ligada, depois de comprar, com algo baixado, e com o lado ainda sem abrir`() {
        val s = round {
            hand(0, "4H 5H 6H KS")
            stock("9D 5C 6C")
            openingPending = listOf(true, false)
        }
        // regra desligada (rules padrão do helper .check, que usa RuleSet.DEFAULT)
        s.check(0, Action.BurnOpeningAttempt) shouldFailWith ActionError.BURN_NOT_ALLOWED
        // fase ainda AWAITING_DRAW (não comprou)
        s.checkR(0, Action.BurnOpeningAttempt) shouldFailWith ActionError.BURN_NOT_ALLOWED
        // comprou, mas não baixou nada nesta jogada ainda: nada para desfazer (achado de 19/12/2026)
        val drawnNothingMelded = s.actR(0, Action.DrawFromStock)
        drawnNothingMelded.checkR(0, Action.BurnOpeningAttempt) shouldFailWith ActionError.BURN_NOT_ALLOWED
        // lado já aberto
        val opened = round {
            hand(0, "4H 5H 6H KS")
            phase = Phase.PLAYING
            openingPending = listOf(false, false)
        }
        opened.checkR(0, Action.BurnOpeningAttempt) shouldFailWith ActionError.BURN_NOT_ALLOWED
    }

    @Test
    fun `o valor exigido volta a 7 a cada partida nova`() {
        // §6.7 "na partida seguinte, o valor volta a começar em 7, mesmo que tenha subido na anterior"
        val match = startMatch(GameMode.INDIVIDUAL, random = Random(1), rules = rules)
        val burnedRound = match.currentRound.copy(
            openingMinCards = listOf(11, 7),
            phase = Phase.FINISHED,
            result = RoundResult.NoWinner,
        )
        val finished = match.copy(currentRound = burnedRound).finishRound(rules)
        val next = finished.startNextRound(rules)
        next.currentRound.openingMinCards shouldBe listOf(7, 7)
    }

    @Test
    fun `o gatilho da metade da pontuacao so vale a partir da proxima partida e e permanente`() {
        // §6.7 "a partir da próxima... até o fim do jogo, mesmo que a pontuação do lado caia de novo depois"
        val match = startMatch(GameMode.INDIVIDUAL, random = Random(1), rules = rules)
        match.currentRound.openingPending shouldBe listOf(false, false) // totais 0, ninguém cruzou a metade

        // lado 0 cruza a metade (1500 de 3000) nesta partida
        val crossing = match.copy(
            history = listOf(record(1, listOf(1500, 0))),
            totals = listOf(1500, 0),
            currentRound = match.currentRound.copy(phase = Phase.FINISHED, result = RoundResult.NoWinner),
            currentRoundRecorded = true,
        )
        val afterCrossing = crossing.startNextRound(rules)
        afterCrossing.currentRound.openingPending shouldBe listOf(true, false) // só a partir desta partida seguinte

        // mesmo que o total do lado 0 caia de novo abaixo da metade numa partida depois, continua precisando abrir
        val droppedBelowHalf = afterCrossing.copy(
            history = afterCrossing.history + record(2, listOf(-600, 0)), // 1500 - 600 = 900 < 1500
            totals = listOf(900, 0),
            currentRound = afterCrossing.currentRound.copy(phase = Phase.FINISHED, result = RoundResult.NoWinner),
            currentRoundRecorded = true,
        )
        val next = droppedBelowHalf.startNextRound(rules)
        next.currentRound.openingPending shouldBe listOf(true, false)
    }

    @Test
    fun `a metade arredonda para cima com pontuacao-alvo impar`() {
        // §6.7 "metade da pontuação-alvo, arredondando para cima se for ímpar"
        val oddRules = rules.copy(targetScore = 1501)
        val match = startMatch(GameMode.INDIVIDUAL, targetScore = 1501, random = Random(1), rules = oddRules)
        val below = match.copy(
            history = listOf(record(1, listOf(750, 0))),
            totals = listOf(750, 0),
            currentRound = match.currentRound.copy(phase = Phase.FINISHED, result = RoundResult.NoWinner),
            currentRoundRecorded = true,
        )
        below.startNextRound(oddRules).currentRound.openingPending shouldBe listOf(false, false)
        val atHalf = match.copy(
            history = listOf(record(1, listOf(751, 0))),
            totals = listOf(751, 0),
            currentRound = match.currentRound.copy(phase = Phase.FINISHED, result = RoundResult.NoWinner),
            currentRoundRecorded = true,
        )
        atHalf.startNextRound(oddRules).currentRound.openingPending shouldBe listOf(true, false)
    }
}
