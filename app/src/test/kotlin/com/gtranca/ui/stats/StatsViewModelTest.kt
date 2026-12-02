package com.gtranca.ui.stats

import com.gtranca.data.GameResult
import com.gtranca.data.GameStats
import com.gtranca.data.MatchRecord
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.StatsRepository
import com.gtranca.data.XpDecision
import com.gtranca.data.XpRepository
import com.gtranca.data.XpState
import com.gtranca.engine.Action
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Suit
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.XpLevelView
import com.gtranca.ui.online.FakeLobby
import com.gtranca.ui.online.FakeSettings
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
        override suspend fun recordMatch(record: MatchRecord): Boolean = false
        override suspend fun patchHardQuality(matchId: String, decisionIndex: Int, hardQuality: Double): Boolean = false
        override suspend fun reset() {
            resets++
            stateFlow.value = XpState()
        }
    }

    private val someCard = Card(Rank.SEVEN, Suit.HEARTS)

    /** Jogo mínimo (`docs/plano-xp.md`, extensão): uma decisão de descarte por qualidade de [qualities]. */
    private fun matchOf(id: String, qualities: List<Double>): MatchRecord = MatchRecord(
        matchId = id,
        playedAt = 0L,
        mode = GameMode.INDIVIDUAL,
        participants = emptyList(),
        finalScores = emptyList(),
        rounds = emptyList(),
        decisions = qualities.map { quality ->
            XpDecision(
                roundNumber = 1,
                turnNumber = 1,
                hand = listOf(someCard),
                action = Action.Discard(someCard),
                events = listOf(PublicEvent(Seat(0), Action.Discard(someCard))),
                quality = quality,
            )
        },
    )

    @Test
    fun `xp exposto pelo view model vem do repositorio de xp`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val state = XpState(mediumLevel = 73.4, matches = listOf(matchOf("m1", listOf(10.0, 90.0, 50.0))))
            val xp = FakeXpRepository(state)
            val vm = StatsViewModel(NoOpStatsRepository(), xp = xp)
            advanceUntilIdle()
            vm.xp.value shouldBe state
            vm.xp.value.lastMatch shouldBe listOf(10.0, 90.0, 50.0)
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
            val xp = FakeXpRepository(XpState(mediumLevel = 42.0, matches = listOf(matchOf("m1", listOf(1.0)))))
            val vm = StatsViewModel(NoOpStatsRepository(), xp = xp)
            advanceUntilIdle()
            vm.onReset()
            advanceUntilIdle()
            xp.resets shouldBe 1
        } finally {
            Dispatchers.resetMain()
        }
    }

    // Fase 5 (`docs/plano-xp.md`, "Fronteira de confiança"): nível do SERVIDOR, SEPARADO do nível local (`xp`
    // acima) — os testes abaixo cobrem quando ele aparece e quando NUNCA deve nem ser consultado.

    @Test
    fun `sem settings ou lobbyApi, onlineXp fica nulo (comportamento de antes desta extensao)`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val vm = StatsViewModel(NoOpStatsRepository())
            advanceUntilIdle()
            vm.onlineXp.value shouldBe null
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `sem conta guardada, nao consulta o servidor`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val lobby = FakeLobby()
            val settings = FakeSettings(Settings(onlineGuest = null))
            val vm = StatsViewModel(NoOpStatsRepository(), settings = settings, lobbyApi = lobby)
            advanceUntilIdle()
            vm.onlineXp.value shouldBe null
            lobby.calls shouldBe emptyList()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `convidado comum, sem conta por e-mail, nao consulta o servidor`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val lobby = FakeLobby()
            val settings = FakeSettings(Settings(onlineGuest = OnlineGuest("g1", "Ana", "tok-g1")))
            val vm = StatsViewModel(NoOpStatsRepository(), settings = settings, lobbyApi = lobby)
            advanceUntilIdle()
            vm.onlineXp.value shouldBe null
            lobby.calls shouldBe emptyList()
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `conta por e-mail guardada le o nivel do servidor, separado do nivel local`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val lobby = FakeLobby()
            lobby.guests["E_1"] = GuestIdentity("E_1", "Ana", "tok-E_1")
            lobby.xpLevels["E_1"] = XpLevelView(mediumLevel = 70.0, hardLevel = 60.0, stars = 2)
            val settings = FakeSettings(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok-E_1")))
            val xp = FakeXpRepository(XpState(mediumLevel = 10.0, hardLevel = 10.0))
            val vm = StatsViewModel(NoOpStatsRepository(), xp = xp, settings = settings, lobbyApi = lobby)
            advanceUntilIdle()
            vm.onlineXp.value shouldBe XpLevelView(mediumLevel = 70.0, hardLevel = 60.0, stars = 2)
            vm.xp.value.mediumLevel shouldBe 10.0 // nível local intacto: os dois nunca se somam
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `falha de rede ao ler o nivel do servidor nao derruba a tela`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val lobby = FakeLobby()
            lobby.guests["E_1"] = GuestIdentity("E_1", "Ana", "tok-E_1")
            lobby.failNext = com.gtranca.online.client.OnlineException(
                com.gtranca.online.client.OnlineErrorKind.NETWORK,
                null,
                0,
            )
            val settings = FakeSettings(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok-E_1")))
            val vm = StatsViewModel(NoOpStatsRepository(), settings = settings, lobbyApi = lobby)
            advanceUntilIdle()
            vm.onlineXp.value shouldBe null
        } finally {
            Dispatchers.resetMain()
        }
    }
}
