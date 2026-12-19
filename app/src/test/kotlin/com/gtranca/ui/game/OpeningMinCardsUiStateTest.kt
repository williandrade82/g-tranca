package com.gtranca.ui.game

import com.gtranca.engine.Action
import com.gtranca.engine.PlayerView
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideTable
import com.gtranca.game.GameConfig
import com.gtranca.game.GameSnapshot
import com.gtranca.game.HandSort
import com.gtranca.game.Stage
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * §6.7 / §14.2 `openWithMinCardsPastHalfScore`: [GameUiState.canBurnOpeningAttempt] e
 * [GameUiState.mustOpenOrBurnBeforeDiscard], montagem pura (telas-app.md 3.8.3), sem rodar um jogo inteiro —
 * mesmo padrão de construção direta de `GameUiState` já usado em `DealGuessViewModelTest`.
 */
class OpeningMinCardsUiStateTest {

    private fun view(phase: Phase, openingPending: List<Boolean>, openingMinCards: List<Int>) = PlayerView(
        mode = GameMode.INDIVIDUAL,
        seat = Seat(0),
        side = Side(0),
        currentSeat = Seat(0),
        firstSeat = Seat(0),
        phase = phase,
        result = null,
        hand = emptyList(),
        handSizes = listOf(0, 0),
        discardPile = emptyList(),
        stockSize = 0,
        mortoStatus = listOf(MortoStatus.Available, MortoStatus.Available),
        mortoSizes = listOf(0, 0),
        redThrees = listOf(emptyList(), emptyList()),
        tables = listOf(SideTable(), SideTable()),
        openingPending = openingPending,
        openingMinCards = openingMinCards,
    )

    private fun snapshot(view: PlayerView, humanLegal: List<Action>) = GameSnapshot(
        config = GameConfig(),
        viewerSeat = Seat(0),
        view = view,
        roundNumber = 1,
        totals = listOf(0, 0),
        history = emptyList(),
        stage = Stage.PLAYING,
        winner = null,
        humanLegal = humanLegal,
        thinkingSeat = null,
        turnEvents = listOf(emptyList(), emptyList()),
    )

    private fun uiState(snapshot: GameSnapshot) = GameUiState(
        snapshot = snapshot,
        hand = emptyList(),
        customHand = null,
        selected = emptyList(),
        highlighted = emptySet(),
        newCards = emptySet(),
        sort = HandSort.BY_SUIT,
        manualOverride = false,
        redThrees = emptyList(),
        reveal = null,
        ownSwapPending = false,
        banner = null,
        planChoice = null,
        confirmDecline = false,
        confirmResign = false,
        message = null,
        endScreen = null,
    )

    @Test
    fun `canBurnOpeningAttempt so com a acao em legal, na propria jogada`() {
        val pending = view(Phase.PLAYING, listOf(true, false), listOf(9, 7))
        uiState(snapshot(pending, listOf(Action.BurnOpeningAttempt, Action.DrawFromStock))).canBurnOpeningAttempt shouldBe true
        uiState(snapshot(pending, listOf(Action.DrawFromStock))).canBurnOpeningAttempt shouldBe false
        // Fora da própria jogada (fase diferente de PLAYING, ex. AWAITING_DRAW): nunca aparece, mesmo que
        // (por engano) a lista de legal contivesse a ação.
        val awaitingDraw = view(Phase.AWAITING_DRAW, listOf(true, false), listOf(9, 7))
        uiState(snapshot(awaitingDraw, listOf(Action.BurnOpeningAttempt))).canBurnOpeningAttempt shouldBe false
    }

    @Test
    fun `mustOpenOrBurnBeforeDiscard so quando o lado nao abriu e Discard nao esta em legal`() {
        val pending = view(Phase.PLAYING, listOf(true, false), listOf(9, 7))
        val blocked = uiState(snapshot(pending, listOf(Action.BurnOpeningAttempt, Action.CreateMeld(emptyList()))))
        blocked.mustOpenOrBurnBeforeDiscard shouldBe true

        // Já reúne cartas suficientes para abrir nesta mesma jogada: Discard volta a ser legal.
        val canDiscard = uiState(snapshot(pending, listOf(Action.Discard(Card.parse("9S")))))
        canDiscard.mustOpenOrBurnBeforeDiscard shouldBe false

        // Lado já abriu (openingPending = false): nunca bloqueado por este motivo.
        val opened = view(Phase.PLAYING, listOf(false, false), listOf(7, 7))
        uiState(snapshot(opened, listOf(Action.Discard(Card.parse("9S"))))).mustOpenOrBurnBeforeDiscard shouldBe false
    }
}
