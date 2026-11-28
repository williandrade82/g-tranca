package com.gtranca.game

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.model.Phase
import com.gtranca.engine.PlayerView
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MeldId
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.RuleResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideTable
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PlanRankingTest {

    private fun c(text: String) = Card.parse(text)

    private fun view(hand: List<Card>, pile: List<Card>, table: SideTable) = PlayerView(
        mode = GameMode.INDIVIDUAL, seat = Seat(0), side = Side(0), currentSeat = Seat(0), firstSeat = Seat(0),
        phase = Phase.AWAITING_DRAW, result = null, hand = hand, handSizes = listOf(hand.size, 11),
        discardPile = pile, stockSize = 30, mortoStatus = listOf(MortoStatus.Available, MortoStatus.Available),
        mortoSizes = listOf(11, 11), redThrees = listOf(emptyList(), emptyList()),
        tables = listOf(table, SideTable()),
    )

    @Test
    fun `sem coringa e fechando canastra limpa com a mao vem antes de acrescentar o topo ao jogo da mesa`() {
        // §5 caso relatado: o topo (5♠) cabia direto no grupo de 5 da mesa, mas com 6♠–J♠ da mão ele fecha uma
        // canastra limpa. A sugestão que considera a mão vem primeiro; a com coringa, por último.
        val table = (SideTable().createMeld(listOf(c("5H"), c("5D"), c("5C"))) as RuleResult.Ok).value
        val hand = listOf(c("6S"), c("7S"), c("8S"), c("9S"), c("TS"), c("JS"), c("2C"))
        val view = view(hand, listOf(c("KD"), c("5S")), table)
        val addToTable = Action.TakeDiscardPile(DiscardPlan.AddToMeld(MeldId(0)))
        val run = Action.TakeDiscardPile(DiscardPlan.NewMeld(listOf(c("6S"), c("7S"))))
        val withWild = Action.TakeDiscardPile(DiscardPlan.NewMeld(listOf(c("6S"), c("2C"))))

        PlanRanking.rank(listOf(addToTable, withWild, run), view) shouldBe listOf(run, addToTable, withWild)
    }

    // Diálogo "Como usar o descarte?" (pedido do usuário, 27/11/2026, docs/telas-app.md §4).

    @Test
    fun `forDiscardDialog poe fechar canastra antes de sem coringa, e sem coringa antes de quem usa coringa`() {
        val hand = listOf(c("5D"), c("5C"), c("6S"), c("7S"), c("8S"), c("9S"), c("TS"), c("JS"), c("2H"))
        val view = view(hand, listOf(c("KD"), c("5S")), SideTable())
        // 5♠(topo) + 5♦ + 5♣: grupo de 3, sem coringa, não fecha canastra (24 pontos).
        val group = Action.TakeDiscardPile(DiscardPlan.NewMeld(listOf(c("5D"), c("5C"))))
        // 5♠(topo)..J♠: sequência de 7, canastra limpa (258 pontos).
        val canasta = Action.TakeDiscardPile(DiscardPlan.NewMeld(listOf(c("6S"), c("7S"), c("8S"), c("9S"), c("TS"), c("JS"))))
        // 5♠(topo) + 5♦ + coringa: grupo de 3 com coringa (26 pontos, mais que o grupo sem coringa).
        val wild = Action.TakeDiscardPile(DiscardPlan.NewMeld(listOf(c("5D"), c("2H"))))

        val result = PlanRanking.forDiscardDialog(listOf(group, canasta, wild), view)

        result.map { it.action } shouldBe listOf(canasta, group, wild)
        result.first { it.action == canasta }.group shouldBe PlanRanking.DiscardPlanGroup.BECOMES_CLEAN_CANASTA
        result.first { it.action == canasta }.let { it.pointsBefore shouldBe 0; it.pointsAfter shouldBe 258 }
        result.first { it.action == group }.group shouldBe PlanRanking.DiscardPlanGroup.NO_WILD
        result.first { it.action == group }.let { it.pointsBefore shouldBe 0; it.pointsAfter shouldBe 24 }
        result.first { it.action == wild }.group shouldBe PlanRanking.DiscardPlanGroup.HAS_WILD
        result.first { it.action == wild }.let { it.pointsBefore shouldBe 0; it.pointsAfter shouldBe 26 }
    }

    @Test
    fun `forDiscardDialog ordena dentro do grupo pelo maior ganho de pontos`() {
        var table = (SideTable().createMeld(listOf(c("7H"), c("7D"), c("7C"))) as RuleResult.Ok).value
        table = (table.createMeld(listOf(c("4S"), c("5S"), c("6S"))) as RuleResult.Ok).value
        val sevens = table.melds[0]
        val spades = table.melds[1]
        val hand = listOf(c("8S"), c("9S"))
        val view = view(hand, listOf(c("KD"), c("7S")), table)
        // só o topo (7♠) no grupo de setes: +1 carta, ganho de 8 pontos.
        val smallGain = Action.TakeDiscardPile(DiscardPlan.AddToMeld(sevens.id))
        // topo + 8♠/9♠ na sequência de espadas: +3 cartas, ganho de 24 pontos.
        val bigGain = Action.TakeDiscardPile(DiscardPlan.AddToMeld(spades.id, listOf(c("8S"), c("9S"))))

        val result = PlanRanking.forDiscardDialog(listOf(smallGain, bigGain), view)

        result.map { it.action } shouldBe listOf(bigGain, smallGain)
        result.all { it.group == PlanRanking.DiscardPlanGroup.NO_WILD } shouldBe true
        result.first { it.action == smallGain }.let { it.pointsBefore shouldBe 24; it.pointsAfter shouldBe 32 }
        result.first { it.action == bigGain }.let { it.pointsBefore shouldBe 24; it.pointsAfter shouldBe 48 }
    }
}
