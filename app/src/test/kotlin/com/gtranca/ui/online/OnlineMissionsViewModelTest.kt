package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.data.Settings
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.MissionIds
import com.gtranca.online.contracts.MissionView
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** §18.12 missões na tela (docs/telas-app.md 3.21g). */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineMissionsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val lobby = FakeLobby()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val daily = MissionView(MissionIds.FINISH_GAME, "D2", weekly = false, progress = 1, target = 1, coins = 100)
    private val friend = MissionView(MissionIds.PLAY_WITH_FRIEND, "S1", weekly = true, progress = 1, target = 2, boosterId = "b4", boosters = 10)
    private val yesterday = daily.copy(period = "D1", past = true)

    private suspend fun open(vararg missions: MissionView): OnlineMissionsViewModel {
        val account = OnlineAccount(lobby, FakeSettings(Settings(onlineServer = "servidor:8080"))) { "Ana" }
        lobby.missionsOf[account.guest().id] = missions.toList()
        return OnlineMissionsViewModel(account)
    }

    @Test
    fun `18_12 receber paga uma vez, mesmo com toque duplo, e confirma`() = runTest(dispatcher) {
        val vm = open(yesterday, daily, friend)
        runCurrent()
        vm.onClaim(daily)
        vm.onClaim(daily)
        runCurrent()
        lobby.missionsPaid shouldBe listOf("TERMINAR_JOGO-D2")
        vm.uiState.value.received shouldBe daily
        vm.uiState.value.missions!!.map { it.claimed } shouldBe listOf(false, true, false)
        vm.onClaim(yesterday)
        runCurrent()
        vm.uiState.value.missions!!.none { it.past } shouldBe true
        vm.viewModelScope.cancel()
    }

    @Test
    fun `18_12 missao nao cumprida ou ja recebida nao chega ao servidor`() = runTest(dispatcher) {
        val vm = open(daily.copy(claimed = true), friend)
        runCurrent()
        vm.uiState.value.missions!!.forEach(vm::onClaim)
        runCurrent()
        lobby.calls.count { it == "claimMission" } shouldBe 0
        vm.viewModelScope.cancel()
    }

    @Test
    fun `18_8 missao que o app nao conhece fica de fora`() = runTest(dispatcher) {
        val vm = open(daily, daily.copy(id = "NOVA"))
        runCurrent()
        vm.uiState.value.missions shouldBe listOf(daily)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `18_12 falha ao receber mantem a lista e deixa tentar de novo`() = runTest(dispatcher) {
        val vm = open(daily)
        runCurrent()
        lobby.failNext = OnlineException(OnlineErrorKind.API, ErrorCode.SERVICO_INDISPONIVEL, 503)
        vm.onClaim(daily)
        runCurrent()
        vm.uiState.value.let { it.problem shouldBe OnlineProblem.MAINTENANCE; it.missions shouldBe listOf(daily); it.claiming shouldBe null; it.received shouldBe null }
        vm.onClaim(daily)
        runCurrent()
        vm.uiState.value.let { it.problem shouldBe null; it.received shouldBe daily }
        vm.viewModelScope.cancel()
    }
}
