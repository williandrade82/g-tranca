package com.gtranca.ui.game

import com.gtranca.ai.Difficulty
import com.gtranca.data.GameResult
import com.gtranca.data.MatchRecord
import com.gtranca.data.SavedConfig
import com.gtranca.data.SavedGame
import com.gtranca.engine.Action
import com.gtranca.engine.model.GameMode
import com.gtranca.game.GameConfig
import com.gtranca.game.GamePersistence
import com.gtranca.game.GameSnapshot
import com.gtranca.game.HardEvalMonitor
import com.gtranca.game.NO_DEAL_GUESS
import com.gtranca.game.Stage
import com.gtranca.game.TableDriver
import com.gtranca.game.WriteQueue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Fase 4 (`docs/plano-xp.md`, mesa multijogador local, 30/11/2026): cada aparelho avalia e grava a XP do seu
 * próprio jogador na mesa multijogador, sem o `GameController` interno que só existe no jogo offline (`submit`
 * em `GameViewModel.kt` é o ponto único de captura para os dois modos).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MultiplayerXpTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private class FakePersistence : GamePersistence {
        val records = mutableListOf<MatchRecord>()
        val finishes = mutableListOf<GameResult>()
        val debits = mutableListOf<Int>()
        override suspend fun save(game: SavedGame) = Unit
        override suspend fun finish(gameId: String, config: SavedConfig, result: GameResult) { finishes += result }
        override suspend fun saveHandSort(id: String) = Unit
        override suspend fun debitStake(stake: Int): Boolean { debits += stake; return true }
        override suspend fun recordXp(record: MatchRecord) { records += record }
    }

    /** Driver mínimo: aceita a jogada enviada e passa direto para a vista [after] (sem mesa de verdade). */
    private class FakeDriver(initial: GameSnapshot, private val after: GameSnapshot) : TableDriver {
        val flow = MutableStateFlow(initial)
        override val state: StateFlow<GameSnapshot> = flow
        override fun awaitingHuman() = true
        override fun submit(action: Action, requestId: Long): Boolean {
            flow.value = after
            return true
        }
        override fun explain(action: Action, requestId: Long) = null
        override var dealDelayScale: Double = 1.0
        override fun continueToNextRound() {}
        override fun resign() {}
        override suspend fun run() = awaitCancellation()
    }

    /** Uma vista real (mesmo motor de um jogo offline) só para ter uma `humanLegal` e uma `PlayerView` plausíveis. */
    private fun TestScope.referenceGame(): GameViewModel {
        val vm = GameViewModel(
            GameConfig(GameMode.INDIVIDUAL, Difficulty.FACIL, 3000, rules = NO_DEAL_GUESS),
            gameSeed = 9,
            computeDispatcher = dispatcher,
            animationMillis = 0,
        )
        return vm
    }

    @Test
    fun `mesa multijogador local grava a XP deste aparelho ao fim do Jogo`() = runTest(dispatcher) {
        val reference = referenceGame()
        advanceUntilIdle()
        while (reference.uiState.value.reveal != null) {
            reference.onRevealConfirmed()
            advanceUntilIdle()
        }
        val initial = reference.uiState.value.snapshot
        initial.isHumanTurn shouldBe true
        val after = initial.copy(stage = Stage.GAME_OVER, winner = initial.view.side, humanLegal = emptyList())
        val driver = FakeDriver(initial, after)
        val persistence = FakePersistence()
        val vm = GameViewModel(
            initial.config,
            gameSeed = 9,
            computeDispatcher = dispatcher,
            externalDriver = driver,
            multiplayer = true,
            animationMillis = 0,
            persistence = persistence,
            // A fila padrão grava em Dispatchers.IO (thread real): advanceUntilIdle não a espera.
            writes = WriteQueue(CoroutineScope(dispatcher + Job())),
        )
        advanceUntilIdle()
        // Semente com 3 vermelho na mão do humano no início da 1ª vez: este `vm` é uma instância nova (mesma
        // semente, mas estado local próprio) que ainda não confirmou a troca que o `reference` já confirmou —
        // precisa do próprio "Baixar 3 vermelho" antes de poder comprar (mesmo padrão de MultiplayerTableTest).
        while (vm.uiState.value.reveal != null) { vm.onRevealConfirmed(); advanceUntilIdle() }
        vm.onDraw()
        advanceUntilIdle()

        persistence.records.size shouldBe 1
        val record = persistence.records.single()
        record.decisions.size shouldBe 1
        record.decisions.single().hand shouldBe initial.view.hand
        record.decisions.single().roundNumber shouldBe initial.roundNumber
        val human = record.participants.first { it.isHuman }
        human.seatIndex shouldBe initial.viewerSeat.index
        persistence.finishes shouldBe listOf(GameResult.WIN)
        // §16.13: a aposta em grupo já é da GroupBetLedger; GameViewModel nunca debita de novo na mesa multijogador.
        persistence.debits.shouldBeEmpty()
        // A fila do "robô pensando" não deixa tarefa presa (a decisão única, sem nota do Médio, nem chega a entrar nela).
        HardEvalMonitor.tasks.value.shouldBeEmpty()
    }

    @Test
    fun `mesa online (multiplayer sem persistence) nunca grava nem enfileira o Dificil`() = runTest(dispatcher) {
        val reference = referenceGame()
        advanceUntilIdle()
        while (reference.uiState.value.reveal != null) {
            reference.onRevealConfirmed()
            advanceUntilIdle()
        }
        val initial = reference.uiState.value.snapshot
        val after = initial.copy(stage = Stage.GAME_OVER, winner = initial.view.side, humanLegal = emptyList())
        val driver = FakeDriver(initial, after)
        val vm = GameViewModel(
            initial.config,
            gameSeed = 9,
            computeDispatcher = dispatcher,
            externalDriver = driver,
            multiplayer = true,
            animationMillis = 0,
        )
        advanceUntilIdle()
        vm.onDraw()
        advanceUntilIdle()
        HardEvalMonitor.tasks.value.shouldBeEmpty()
    }
}
