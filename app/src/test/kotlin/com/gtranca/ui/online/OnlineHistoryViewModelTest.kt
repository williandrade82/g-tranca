package com.gtranca.ui.online

import com.gtranca.data.Settings
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.MatchHistoryGame
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.TableMode
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Meus jogos online (docs/telas-app.md 3.21e, §18.10). */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineHistoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val lobby = FakeLobby()

    private fun game(id: String) = MatchHistoryGame(id, 1, 1, TableMode.INDIVIDUAL, 1500, MatchOutcome.VITORIA, myScore = 1, otherScore = 0)

    private suspend fun open(vararg ids: String): OnlineHistoryViewModel {
        val account = OnlineAccount(lobby, FakeSettings(Settings(onlineServer = "servidor:8080"))) { "Ana" }
        lobby.histories[account.guest().id] = ids.map(::game)
        return OnlineHistoryViewModel(account)
    }

    @Test
    fun `18_10 ver mais junta a pagina seguinte ate acabar`() = runTest(dispatcher) {
        val vm = open("j3", "j2", "j1")
        runCurrent()
        vm.uiState.value.games.map { it.matchId } shouldBe listOf("j3", "j2")
        vm.uiState.value.totals!!.games shouldBe 3
        vm.onMore()
        vm.onMore() // toque repetido enquanto carrega não pede duas vezes
        runCurrent()
        vm.uiState.value.games.map { it.matchId } shouldBe listOf("j3", "j2", "j1")
        vm.uiState.value.next shouldBe null
    }

    @Test
    fun `18_10 falha ao ver mais mantem a lista e Tentar de novo continua dali`() = runTest(dispatcher) {
        val vm = open("j3", "j2", "j1")
        runCurrent()
        lobby.failNext = OnlineException(OnlineErrorKind.NETWORK)
        vm.onMore()
        runCurrent()
        vm.uiState.value.problem shouldBe OnlineException(OnlineErrorKind.NETWORK).problem()
        vm.uiState.value.games.size shouldBe 2
        vm.onRetry()
        runCurrent()
        vm.uiState.value.problem shouldBe null
        vm.uiState.value.games.size shouldBe 3
    }

    @Test
    fun `18_10 sem jogos, a lista vem vazia e carregada`() = runTest(dispatcher) {
        val vm = open()
        runCurrent()
        vm.uiState.value.games.shouldBeEmpty()
        vm.uiState.value.totals!!.games shouldBe 0
        vm.uiState.value.loading shouldBe false
    }
}
