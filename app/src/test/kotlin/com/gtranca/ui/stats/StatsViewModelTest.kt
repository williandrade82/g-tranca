package com.gtranca.ui.stats

import com.gtranca.data.GameResult
import com.gtranca.data.GameStats
import com.gtranca.data.StatsRepository
import com.gtranca.data.XpRepository
import com.gtranca.data.XpState
import com.gtranca.engine.model.GameMode
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {

    @Test
    fun `estatisticas ilegiveis aparecem zeradas e zerar com falha de disco nao derruba a tela`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var resets = 0
            val broken = object : StatsRepository {
                override val stats: Flow<GameStats> = flow { throw IOException("arquivo corrompido") }
                override suspend fun record(gameId: String, mode: GameMode, difficultyId: String, result: GameResult) =
                    throw IOException("disco cheio")
                override suspend fun reset() {
                    resets++
                    throw IOException("disco cheio")
                }
            }
            val vm = StatsViewModel(broken)
            advanceUntilIdle()
            vm.stats.value shouldBe GameStats()
            vm.onReset()
            advanceUntilIdle()
            resets shouldBe 1
            vm.stats.value shouldBe GameStats()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class NoOpStatsRepository : StatsRepository {
        override val stats: Flow<GameStats> = flow { emit(GameStats()) }
        override suspend fun record(gameId: String, mode: GameMode, difficultyId: String, result: GameResult) = true
        override suspend fun reset() = Unit
    }

    /** XP de desempenho (`docs/plano-xp.md`): repositório falso para os testes do painel novo. */
    private class FakeXpRepository(initial: XpState = XpState()) : XpRepository {
        val stateFlow = MutableStateFlow(initial)
        override val state: Flow<XpState> = stateFlow
        var resets = 0
        override suspend fun recordMatch(matchId: String, samples: List<Double>): Boolean = false
        override suspend fun reset() {
            resets++
            stateFlow.value = XpState()
        }
    }

    @Test
    fun `xp exposto pelo view model vem do repositorio de xp`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val xp = FakeXpRepository(XpState(level = 73.4, lastMatch = listOf(10.0, 90.0, 50.0)))
            val vm = StatsViewModel(NoOpStatsRepository(), xp = xp)
            advanceUntilIdle()
            vm.xp.value shouldBe XpState(level = 73.4, lastMatch = listOf(10.0, 90.0, 50.0))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `sem repositorio de xp o estado fica no padrao (sem nivel, sem partida)`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val vm = StatsViewModel(NoOpStatsRepository())
            advanceUntilIdle()
            vm.xp.value shouldBe XpState()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `onReset zera tambem a XP (mesma acao do ponto de vista do jogador)`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val xp = FakeXpRepository(XpState(level = 42.0, lastMatch = listOf(1.0)))
            val vm = StatsViewModel(NoOpStatsRepository(), xp = xp)
            advanceUntilIdle()
            vm.onReset()
            advanceUntilIdle()
            xp.resets shouldBe 1
        } finally {
            Dispatchers.resetMain()
        }
    }
}
