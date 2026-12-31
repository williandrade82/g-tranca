package com.gtranca

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gtranca.engine.BoosterCatalog
import com.gtranca.engine.PlayerView
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MeldId
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideTable
import com.gtranca.ai.Difficulty
import com.gtranca.game.GameConfig
import com.gtranca.game.GameSnapshot
import com.gtranca.game.HandSort
import com.gtranca.game.Stage
import com.gtranca.ui.game.GameUiState
import com.gtranca.ui.game.TableEvents
import com.gtranca.ui.game.TableScreen
import com.gtranca.ui.theme.GTrancaTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** §11.3 mãos reveladas no fim da partida (docs/telas-app.md 3.12.1): só com a regra, tocar amplia, tocar de novo volta. */
@RunWith(AndroidJUnit4::class)
class RevealedHandsScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val noEvents = object : TableEvents {
        override fun onCardClick(card: Card) {}
        override fun onClearSelection() {}
        override fun onSortChange(sort: HandSort) {}
        override fun onSpecialColumnToggle() {}
        override fun onDiscardPileClick() {}
        override fun onRevealConfirmed() {}
        override fun onResign() {}
        override fun onConfirmResign() {}
        override fun onDismissResign() {}
        override fun onDraw() {}
        override fun onTakeDiscardPile() {}
        override fun onCreateMeld() {}
        override fun onAddToMeld(meldId: MeldId) {}
        override fun onDiscard() {}
        override fun onDeclineDraw() {}
        override fun onConfirmDecline() {}
        override fun onDismissDecline() {}
        override fun onPlanChosen(action: com.gtranca.engine.Action.TakeDiscardPile) {}
        override fun onDismissPlanChoice() {}
        override fun onMeldChosen(action: com.gtranca.engine.Action) {}
        override fun onDismissMeldChoice() {}
        override fun onMessageShown() {}
    }

    private fun cards(text: String) = text.split(" ").map(Card::parse)

    private val partner = cards("9H 2D 3S KC QC 4D 4C 8S JD AH 5S")
    private val right = cards("7D")

    private fun state(revealed: Boolean, scoreboard: Boolean, noWinner: Boolean = false): GameUiState {
        val hand = cards("5H 6H KD")
        // O assento 1 bateu (mão vazia) ou, sem vencedor (§11.2), ficou com um K; parceiro (2) e o outro adversário (3) ficaram com cartas.
        val view = PlayerView(
            mode = GameMode.DUPLAS, seat = Seat(0), side = Side(0), currentSeat = Seat(1), firstSeat = Seat(0),
            phase = Phase.FINISHED, result = if (noWinner) RoundResult.NoWinner else RoundResult.GoOut(Side(1), Seat(1)), hand = hand,
            handSizes = listOf(3, if (noWinner) 1 else 0, partner.size, right.size), discardPile = cards("4S"), stockSize = 20,
            mortoStatus = listOf(MortoStatus.Available, MortoStatus.Taken(Side(1))), mortoSizes = listOf(11, 0),
            redThrees = listOf(emptyList(), emptyList()), tables = listOf(SideTable(), SideTable()),
            rules = RuleSet.DEFAULT.copy(revealHandsOnGoOut = revealed),
            revealedHands = if (revealed) listOf(emptyList(), if (noWinner) cards("KS") else emptyList(), partner, right) else emptyList(),
        )
        val snapshot = GameSnapshot(
            GameConfig(GameMode.DUPLAS, Difficulty.MEDIO, 3000), Seat(0), view, 1, listOf(0, 0), emptyList(),
            Stage.ROUND_OVER, null, emptyList(), null, List(4) { emptyList() },
        )
        return GameUiState(
            snapshot = snapshot, hand = hand, customHand = null, selected = emptyList(), highlighted = emptySet(),
            newCards = emptySet(), sort = HandSort.BY_SUIT, manualOverride = false, redThrees = view.redThrees, reveal = null,
            ownSwapPending = false, banner = null, planChoice = null, confirmDecline = false, confirmResign = false,
            message = null, endScreen = null, animationMillis = 450,
            boosters = if (scoreboard) listOf(BoosterCatalog.SCOREBOARD) else emptyList(),
        )
    }

    private fun show(state: GameUiState) = rule.setContent {
        GTrancaTheme {
            Box(Modifier.width(360.dp).height(700.dp)) { TableScreen(state, noEvents, onReviewContinue = {}, revealHands = true) }
        }
    }

    @Test
    fun tocarAmpliaETocarDeNovoVoltaAoLugar() {
        show(state(revealed = true, scoreboard = true))
        rule.waitForIdle()
        rule.onNodeWithTag("seat-hand-2", useUnmergedTree = true).assertContentDescriptionContains("9 de copas", substring = true)
        // §12.2: 4 cartas de 4 a 8 e o 9 (5 × −8), figuras e ás (4 × −10), coringa (−10) e 3 preto (−5).
        rule.onNodeWithTag("hand-points-2", useUnmergedTree = true).assertTextEquals("Mão: −95")
        rule.onNodeWithTag("hand-points-1", useUnmergedTree = true).assertTextEquals("Mão: 0")
        rule.onNodeWithTag("hand-points-0", useUnmergedTree = true).assertTextEquals("Mão: −26")
        val before = rule.onNodeWithTag("seat-hand-2", useUnmergedTree = true).getBoundsInRoot()

        rule.onNodeWithTag("seat-hand-2", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("revealed-hand").assertExists()
        // O painel abre logo abaixo das cartas da pílula, sem cobri-las.
        check(rule.onNodeWithTag("revealed-hand-panel", useUnmergedTree = true).getBoundsInRoot().top >= before.bottom) { "o painel cobre a pílula" }
        rule.onNodeWithTag("revealed-hand").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithTag("revealed-hand").assertCountEquals(0)
        check(rule.onNodeWithTag("seat-hand-2", useUnmergedTree = true).getBoundsInRoot() == before) { "as cartas mudaram de lugar" }
    }

    @Test
    fun semVencedorTodasAsMaosViram() {
        show(state(revealed = true, scoreboard = true, noWinner = true))
        rule.waitForIdle()
        rule.onNodeWithTag("seat-hand-1", useUnmergedTree = true).assertContentDescriptionContains("Rei de espadas", substring = true)
        rule.onNodeWithTag("seat-hand-3", useUnmergedTree = true).assertContentDescriptionContains("7 de ouros", substring = true)
        rule.onNodeWithTag("hand-points-1", useUnmergedTree = true).assertTextEquals("Mão: −10")
    }

    @Test
    fun semOB4NaoHaValorESemARegraNadaMuda() {
        show(state(revealed = false, scoreboard = true))
        rule.waitForIdle()
        rule.onAllNodesWithTag("hand-points-2", useUnmergedTree = true).assertCountEquals(0)
        rule.onNodeWithTag("seat-hand-2", useUnmergedTree = true).assertContentDescriptionContains("11 cartas na mão")
        rule.onAllNodesWithTag("revealed-hand").assertCountEquals(0)
    }

    @Test
    fun comARegraMasSemOB4NaoApareceValor() {
        show(state(revealed = true, scoreboard = false))
        rule.waitForIdle()
        rule.onNodeWithTag("seat-hand-3", useUnmergedTree = true).assertContentDescriptionContains("7 de ouros", substring = true)
        rule.onAllNodesWithTag("hand-points-2", useUnmergedTree = true).assertCountEquals(0)
    }
}
