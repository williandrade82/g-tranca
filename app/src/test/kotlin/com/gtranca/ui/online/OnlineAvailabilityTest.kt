package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.data.Settings
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Alcançabilidade do servidor online (§18, pedido 19/12/2026): gate do botão "Jogar online" (Início) e do grupo
 * online do Inventário. [onlineAvailabilityFlow] é testado isolado (sem ViewModel, sem rede de verdade); o
 * ViewModel só encadeia essa função com o [com.gtranca.data.SettingsRepository] de verdade. `backgroundScope`
 * (do `runTest`) coleta o laço e é cancelado sozinho no fim de cada teste.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineAvailabilityTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    // Servidor em branco: nunca chega à rede, emite falso direto.
    @Test
    fun `servidor em branco nunca chama checkServer`() = runTest(dispatcher) {
        var calls = 0
        val server = MutableStateFlow("")
        val results = mutableListOf<Boolean>()
        backgroundScope.launch { onlineAvailabilityFlow(server, pollMs = 60_000) { calls++; true }.toList(results) }
        runCurrent()
        results shouldBe listOf(false)
        calls shouldBe 0
    }

    // Servidor configurado: sonda assim que chega, e de novo só depois de pollMs (nunca antes).
    @Test
    fun `sonda na hora e depois a cada pollMs`() = runTest(dispatcher) {
        var calls = 0
        val server = MutableStateFlow("trancabot.exemplo.com.br")
        val results = mutableListOf<Boolean>()
        backgroundScope.launch { onlineAvailabilityFlow(server, pollMs = 60_000) { calls++; true }.toList(results) }
        runCurrent()
        calls shouldBe 1
        advanceTimeBy(59_999)
        runCurrent()
        calls shouldBe 1
        advanceTimeBy(2)
        runCurrent()
        calls shouldBe 2
    }

    // Servidor fora do ar: o laço continua sondando (e emitindo falso) sem travar nem lançar.
    @Test
    fun `servidor fora do ar fica emitindo falso`() = runTest(dispatcher) {
        val server = MutableStateFlow("trancabot.exemplo.com.br")
        val results = mutableListOf<Boolean>()
        backgroundScope.launch { onlineAvailabilityFlow(server, pollMs = 60_000) { false }.toList(results) }
        runCurrent()
        advanceTimeBy(60_000)
        runCurrent()
        results shouldBe listOf(false, false)
    }

    // Trocar de servidor (Perfil) reinicia o laço na hora: sonda o novo endereço sem esperar o pollMs do antigo.
    @Test
    fun `endereco novo sonda na hora, sem esperar o pollMs do antigo`() = runTest(dispatcher) {
        val seen = mutableListOf<String>()
        val server = MutableStateFlow("servidor-a:8080")
        val results = mutableListOf<Boolean>()
        backgroundScope.launch { onlineAvailabilityFlow(server, pollMs = 60_000) { address -> seen += address; true }.toList(results) }
        runCurrent()
        seen shouldBe listOf("servidor-a:8080")
        server.value = "servidor-b:8080"
        runCurrent()
        seen shouldBe listOf("servidor-a:8080", "servidor-b:8080")
    }

    // Servidor em branco: o próprio laço do ViewModel completa sozinho (flowOf(false)), sem laço eterno a cancelar.
    @Test
    fun `OnlineAvailabilityViewModel sem settings fica indisponivel`() = runTest(dispatcher) {
        val vm = OnlineAvailabilityViewModel(settings = null, checkServer = { true })
        runCurrent()
        vm.available.value shouldBe false
    }

    // Com servidor, o laço de sondagem nunca termina sozinho: cancela o viewModelScope no fim, como
    // [OnlineInviteWatcherViewModelTest] faz com o observador de convites — senão o `runTest` trava tentando
    // esvaziar um tempo virtual que nunca fica ocioso (sempre há uma próxima sondagem agendada).
    @Test
    fun `OnlineAvailabilityViewModel reflete o resultado de checkServer`() = runTest(dispatcher) {
        val settings = FakeSettings(Settings(onlineServer = "trancabot.exemplo.com.br"))
        var up = false
        val vm = OnlineAvailabilityViewModel(settings = settings, pollMs = 60_000, checkServer = { up })
        runCurrent()
        vm.available.value shouldBe false
        up = true
        advanceTimeBy(60_000)
        runCurrent()
        vm.available.value shouldBe true
        vm.viewModelScope.cancel()
    }
}
