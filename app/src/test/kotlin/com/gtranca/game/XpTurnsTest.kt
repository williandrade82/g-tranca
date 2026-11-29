package com.gtranca.game

import com.gtranca.data.MatchRecord
import com.gtranca.data.XpDecision
import com.gtranca.data.XpParticipant
import com.gtranca.engine.Action
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Suit
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * [MatchRecord.turns] (`docs/plano-xp.md`, Extensão 2): agrupa [XpDecision] em jogadas reais (a vez inteira), na
 * ordem em que aconteceram — a base da lista de jogadas do modal "Jogadas do jogo" e da navegação entre elas.
 */
class XpTurnsTest {

    private val someCard = Card(Rank.SEVEN, Suit.HEARTS)

    private fun decision(roundNumber: Int, turnNumber: Int, quality: Double) = XpDecision(
        roundNumber = roundNumber,
        turnNumber = turnNumber,
        hand = listOf(someCard),
        action = Action.Discard(someCard),
        events = listOf(PublicEvent(Seat(0), Action.Discard(someCard))),
        quality = quality,
    )

    private fun matchOf(decisions: List<XpDecision>): MatchRecord = MatchRecord(
        matchId = "m1",
        playedAt = 0L,
        mode = GameMode.INDIVIDUAL,
        participants = listOf(XpParticipant(seatIndex = 0, sideIndex = 0, name = "Você", isHuman = true)),
        finalScores = listOf(0, 0),
        rounds = emptyList(),
        decisions = decisions,
    )

    @Test
    fun `varias decisoes do mesmo turno vao para a mesma XpTurn`() {
        val d1 = decision(roundNumber = 1, turnNumber = 1, quality = 10.0)
        val d2 = decision(roundNumber = 1, turnNumber = 1, quality = 20.0)
        val d3 = decision(roundNumber = 1, turnNumber = 1, quality = 30.0)
        val match = matchOf(listOf(d1, d2, d3))

        val turns = match.turns()

        turns.size shouldBe 1
        turns.single().roundNumber shouldBe 1
        turns.single().turnNumber shouldBe 1
        turns.single().decisions shouldBe listOf(d1, d2, d3)
    }

    @Test
    fun `turnos (ou partidas) diferentes geram XpTurns separadas, na ordem em que apareceram`() {
        val firstRoundTurn1 = decision(roundNumber = 1, turnNumber = 1, quality = 10.0)
        val firstRoundTurn2a = decision(roundNumber = 1, turnNumber = 2, quality = 20.0)
        val firstRoundTurn2b = decision(roundNumber = 1, turnNumber = 2, quality = 25.0)
        val secondRoundTurn1 = decision(roundNumber = 2, turnNumber = 1, quality = 30.0)
        val match = matchOf(listOf(firstRoundTurn1, firstRoundTurn2a, firstRoundTurn2b, secondRoundTurn1))

        val turns = match.turns()

        turns.map { it.roundNumber to it.turnNumber } shouldBe listOf(1 to 1, 1 to 2, 2 to 1)
        turns[0].decisions shouldBe listOf(firstRoundTurn1)
        turns[1].decisions shouldBe listOf(firstRoundTurn2a, firstRoundTurn2b)
        turns[2].decisions shouldBe listOf(secondRoundTurn1)
    }

    /** `groupBy` preserva a ordem da 1ª ocorrência de cada chave (contrato do `LinkedHashMap`): mesmo que uma
     * decisão de um turno já visto apareça fora de ordem, ela entra no grupo certo, na posição da 1ª aparição. */
    @Test
    fun `decisao fora de ordem ainda entra no grupo do turno certo, na posicao da 1a ocorrencia`() {
        val turn1a = decision(roundNumber = 1, turnNumber = 1, quality = 10.0)
        val turn2 = decision(roundNumber = 1, turnNumber = 2, quality = 20.0)
        val turn1b = decision(roundNumber = 1, turnNumber = 1, quality = 15.0)
        val match = matchOf(listOf(turn1a, turn2, turn1b))

        val turns = match.turns()

        turns.map { it.roundNumber to it.turnNumber } shouldBe listOf(1 to 1, 1 to 2)
        turns[0].decisions shouldBe listOf(turn1a, turn1b)
        turns[1].decisions shouldBe listOf(turn2)
    }

    @Test
    fun `lista vazia de decisoes devolve lista vazia`() {
        matchOf(emptyList()).turns() shouldBe emptyList()
    }
}
