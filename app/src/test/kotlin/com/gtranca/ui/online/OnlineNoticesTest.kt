package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.NoticeSettings
import com.gtranca.push.Notice
import com.gtranca.push.PushDevice
import com.gtranca.push.noticeOf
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

/** §18.13 avisos no celular (docs/telas-app.md 3.21h). */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineNoticesTest {
    private val dispatcher = StandardTestDispatcher()
    private val lobby = FakeLobby().apply { guests["E_1"] = GuestIdentity("E_1", "Ana", "tok") }
    private val settings = FakeSettings(Settings(onlineServer = "servidor:8080", onlineGuest = OnlineGuest("E_1", "Ana", "tok")))

    private class FakePush(override val available: Boolean = true) : PushDevice {
        var created = 0
        var forgotten = 0
        override suspend fun token(): String = "cel".also { created++ }
        override suspend fun forget() {
            forgotten++
        }
    }

    private val push = FakePush()
    private val account = OnlineAccount(lobby, settings, push = push) { "Ana" }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun open(device: PushDevice = push) = OnlineNoticesViewModel(account, settings, device).also { it.refresh() }

    @Test
    fun `18_13 nada e registrado antes de ativar, e ativar registra o aparelho`() = runTest(dispatcher) {
        val vm = open()
        runCurrent()
        vm.uiState.value.let { it.visible shouldBe true; it.enabled shouldBe null }
        push.created shouldBe 0
        vm.onEnable(allowed = true)
        runCurrent()
        lobby.devices shouldBe mapOf("cel" to "E_1")
        settings.state.value.onlineNotices shouldBe true
        vm.uiState.value.choices shouldBe NoticeSettings()
        vm.viewModelScope.cancel()
    }

    @Test
    fun `18_13 agora nao e permissao negada valem como desligado, sem criar codigo`() = runTest(dispatcher) {
        open().run { runCurrent(); onDisable(); runCurrent(); viewModelScope.cancel() }
        settings.state.value.onlineNotices shouldBe false
        open().run { runCurrent(); onEnable(allowed = false); runCurrent(); uiState.value.blocked shouldBe true; viewModelScope.cancel() }
        settings.state.value.onlineNotices shouldBe false
        push.created shouldBe 0
        lobby.calls.contains("registerDevice") shouldBe false
    }

    @Test
    fun `18_13 convidado e app sem Firebase nao veem a opcao`() = runTest(dispatcher) {
        open(FakePush(available = false)).run { runCurrent(); uiState.value.visible shouldBe false; viewModelScope.cancel() }
        settings.setOnlineGuest(OnlineGuest("g1", "Ana", "tok"))
        open().run { runCurrent(); uiState.value.visible shouldBe false; viewModelScope.cancel() }
    }

    @Test
    fun `18_13 desligar apaga o aparelho, e a falha numa chave volta atras`() = runTest(dispatcher) {
        settings.setOnlineNotices(true)
        val vm = open()
        runCurrent()
        lobby.devices.keys shouldBe setOf("cel") // ligado: entrar renova o registro
        lobby.failNext = OnlineException(OnlineErrorKind.NETWORK)
        vm.onChoices(NoticeSettings(reminder = false))
        runCurrent()
        vm.uiState.value.let { it.choices shouldBe NoticeSettings(); it.problem shouldBe OnlineProblem.NETWORK }
        vm.onChoices(NoticeSettings(reminder = false))
        runCurrent()
        lobby.noticeSettings shouldBe NoticeSettings(reminder = false)
        vm.onDisable()
        runCurrent()
        lobby.devices shouldBe emptyMap()
        push.forgotten shouldBe 1
        settings.state.value.onlineNotices shouldBe false
        vm.viewModelScope.cancel()
    }

    @Test
    fun `18_13 sair da conta tira o aparelho, mesmo sem rede`() = runTest(dispatcher) {
        settings.setOnlineNotices(true)
        lobby.devices["cel"] = "E_1"
        account.signOut()
        lobby.devices shouldBe emptyMap()
        push.forgotten shouldBe 1

        settings.setOnlineGuest(OnlineGuest("E_1", "Ana", "tok"))
        lobby.failAll = OnlineException(OnlineErrorKind.NETWORK)
        account.signOut()
        push.forgotten shouldBe 2
        settings.state.value.onlineGuest shouldBe null
    }

    @Test
    fun `18_13 so mostra aviso da conta deste aparelho, com o app fechado e de um tipo conhecido`() {
        val on = settings.state.value.copy(onlineNotices = true)
        val invite = mapOf("tipo" to "CONVITE_MESA", "conta" to "E_1", "nome" to " Be\nto ")
        noticeOf(invite, on, appInFront = false) shouldBe Notice("CONVITE_MESA", "Beto")
        noticeOf(invite, on, appInFront = true) shouldBe null
        noticeOf(invite, on.copy(onlineNotices = false), appInFront = false) shouldBe null
        noticeOf(invite + ("conta" to "E_2"), on, appInFront = false) shouldBe null
        noticeOf(invite, on.copy(onlineGuest = null), appInFront = false) shouldBe null
        noticeOf(invite - "conta", on.copy(onlineGuest = null), appInFront = false) shouldBe null
        noticeOf(invite + ("tipo" to "NOVO"), on, appInFront = false) shouldBe null
        noticeOf(mapOf("tipo" to "LEMBRETE", "conta" to "E_1", "moedas" to "100"), on, appInFront = false) shouldBe Notice("LEMBRETE", coins = 100)
    }
}
