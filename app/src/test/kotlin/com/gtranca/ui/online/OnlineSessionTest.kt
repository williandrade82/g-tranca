package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.data.GuestHint
import com.gtranca.data.Settings
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.AccountLimits
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** §18.1 (31/12/2026): fim de sessão, Sair da conta e aviso ao convidado (docs/telas-app.md 3.21 e 3.22). */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineSessionTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val lobby = FakeLobby()
    private val settings = FakeSettings(Settings(onlineServer = "servidor:8080"))
    private val session = OnlineSession()

    /** Cada tela tem a sua [OnlineAccount]; a sessão é a mesma, como no app. */
    private fun account() = OnlineAccount(lobby, settings, session) { "Ana" }

    private val stored get() = settings.state.value.onlineGuest

    private suspend fun signedIn(): OnlineAccount = account().also {
        it.signIn(lobby.registerEmail("ana@example.com", "segredo1", "Ana", null), "ana@example.com")
        lobby.calls.clear()
    }

    private fun expire() {
        lobby.forgotten += stored!!.token
    }

    // ---------- fim de sessão ----------

    // §18.1/§18.7 sessão vencida ou encerrada pelo operador: a conta nunca vira convidado sozinha
    @Test
    fun `401 de uma conta nao cria convidado e pede para entrar de novo`() = runTest(dispatcher) {
        val acc = signedIn()
        val before = stored
        expire()
        shouldThrow<OnlineException> { acc.call { api, g -> api.tables(g.token) } }.kind shouldBe OnlineErrorKind.UNAUTHENTICATED
        stored shouldBe before
        session.notice.value shouldBe true
        lobby.calls.count { it == "createGuest" } shouldBe 0
    }

    // §18.1 o aviso é um só, mesmo com chamadas de várias telas falhando juntas e depois de respondido
    @Test
    fun `varias chamadas falhando juntas dao um aviso so`() = runTest(dispatcher) {
        signedIn()
        expire()
        val results = List(5) { async { runCatching { account().call { api, g -> api.tables(g.token) } } } }.awaitAll()
        results.all { it.isFailure } shouldBe true
        session.notice.value shouldBe true
        session.dismissNotice()
        lobby.calls.clear()
        runCatching { account().call { api, g -> api.friendsOverview(g.token) } }.isFailure shouldBe true
        session.notice.value shouldBe false
        lobby.calls shouldBe emptyList() // nem consulta o servidor de novo
        AccountLimits.isAccountId(stored!!.id) shouldBe true
    }

    // §18.1 consulta automática (convites, 3.21c) com a sessão vencida não troca a conta
    @Test
    fun `o observador de convites nao troca a conta por convidado`() = runTest(dispatcher) {
        val acc = signedIn()
        val before = stored
        expire()
        val vm = OnlineInviteWatcherViewModel(acc)
        vm.setActive(true)
        advanceTimeBy(10_000)
        runCurrent()
        stored shouldBe before
        session.notice.value shouldBe true
        vm.viewModelScope.cancel()
    }

    // §18.1 falha de rede não é fim de sessão
    @Test
    fun `sem rede nao mostra o aviso`() = runTest(dispatcher) {
        val acc = signedIn()
        lobby.failAll = OnlineException(OnlineErrorKind.NETWORK)
        runCatching { acc.call { api, g -> api.tables(g.token) } }
        session.notice.value shouldBe false
    }

    // §18.1 o convidado continua sendo renovado sozinho, sem aviso
    @Test
    fun `convidado vencido vira convidado novo sem aviso`() = runTest(dispatcher) {
        val acc = account()
        val first = acc.guest()
        expire()
        acc.call { api, g -> api.tables(g.token) }
        stored!!.id shouldNotBe first.id
        session.notice.value shouldBe false
    }

    // docs/telas-app.md 3.21: "Agora não" vale até voltar a Jogar online, que confere a sessão de novo
    @Test
    fun `voltar a Jogar online avisa de novo se a sessao continua vencida`() = runTest(dispatcher) {
        val acc = signedIn()
        expire()
        val vm = OnlineHomeViewModel(settings) { acc }
        runCurrent()
        session.notice.value shouldBe true
        session.dismissNotice()
        advanceTimeBy(10_000)
        runCurrent()
        session.notice.value shouldBe false
        vm.refresh()
        runCurrent()
        session.notice.value shouldBe true
        AccountLimits.isAccountId(stored!!.id) shouldBe true
        vm.viewModelScope.cancel()
    }

    // §18.1 entrar de novo recupera a mesma conta, com o e-mail já preenchido
    @Test
    fun `entrar de novo volta a mesma conta`() = runTest(dispatcher) {
        val acc = signedIn()
        val id = stored!!.id
        expire()
        runCatching { acc.call { api, g -> api.tables(g.token) } }
        val vm = OnlineAccountViewModel(account(), lobby)
        advanceUntilIdle()
        vm.uiState.value.email shouldBe "ana@example.com"
        vm.uiState.value.hasAccount shouldBe true
        vm.onPassword("segredo1")
        vm.onLogin()
        advanceUntilIdle()
        vm.uiState.value.done shouldBe true
        stored!!.id shouldBe id
        session.notice.value shouldBe false
        acc.call { api, g -> api.tables(g.token) }
    }

    // ---------- Sair da conta ----------

    // §18.1 sair encerra a sessão no servidor, apaga o e-mail e volta a ser convidado
    @Test
    fun `sair da conta volta a ser convidado`() = runTest(dispatcher) {
        val acc = signedIn()
        val token = stored!!.token
        val vm = OnlineHomeViewModel(settings) { acc }
        runCurrent()
        vm.uiState.value.isAccount shouldBe true
        vm.onSignOut()
        runCurrent()
        (token in lobby.forgotten) shouldBe true
        settings.state.value.onlineLastEmail shouldBe null
        vm.uiState.value.isAccount shouldBe false
        vm.uiState.value.signingOut shouldBe false
        AccountLimits.isAccountId(stored!!.id) shouldBe false
        session.notice.value shouldBe false
        vm.viewModelScope.cancel()
    }

    // §18.1 sem internet, sai do aparelho do mesmo jeito
    @Test
    fun `sair sem rede esquece a conta no aparelho`() = runTest(dispatcher) {
        val acc = signedIn()
        lobby.failAll = OnlineException(OnlineErrorKind.NETWORK)
        acc.signOut()
        stored shouldBe null
        settings.state.value.onlineLastEmail shouldBe null
    }

    // §18.1 uma consulta que estava no ar enquanto o jogador saía não vira "sua sessão terminou"
    @Test
    fun `chamada em andamento durante a saida nao mostra o aviso`() = runTest(dispatcher) {
        val acc = signedIn()
        var first = true
        acc.call { api, g ->
            if (first) {
                first = false
                account().signOut()
            }
            api.tables(g.token)
        }
        session.notice.value shouldBe false
        AccountLimits.isAccountId(stored!!.id) shouldBe false
    }

    // §18.1 com a sessão terminada, "Sair da conta" em 3.22 libera jogar como convidado
    @Test
    fun `sair pela tela Entrar com a sessao terminada`() = runTest(dispatcher) {
        val acc = signedIn()
        expire()
        runCatching { acc.call { api, g -> api.tables(g.token) } }
        val vm = OnlineAccountViewModel(account(), lobby)
        advanceUntilIdle()
        vm.onSignOut()
        advanceUntilIdle()
        vm.uiState.value.done shouldBe true
        stored shouldBe null
        AccountLimits.isAccountId(acc.guest().id) shouldBe false
    }

    // ---------- aviso ao convidado ----------

    // §18.1 depois do 1º jogo online terminado como convidado, o convite aparece uma única vez
    @Test
    fun `convite para criar conta aparece uma vez depois do primeiro jogo`() = runTest(dispatcher) {
        val acc = account()
        acc.guest()
        val vm = OnlineHomeViewModel(settings) { acc }
        runCurrent()
        vm.uiState.value.showGuestHint shouldBe false
        acc.onGameFinished()
        vm.refresh()
        runCurrent()
        vm.uiState.value.showGuestHint shouldBe true
        vm.onGuestHintSeen()
        runCurrent()
        vm.uiState.value.showGuestHint shouldBe false
        acc.onGameFinished()
        vm.refresh()
        runCurrent()
        vm.uiState.value.showGuestHint shouldBe false
        settings.state.value.onlineGuestHint shouldBe GuestHint.SEEN
        vm.viewModelScope.cancel()
    }

    // §18.1 quem tem conta não recebe o convite
    @Test
    fun `quem tem conta nao recebe o convite`() = runTest(dispatcher) {
        signedIn().onGameFinished()
        settings.state.value.onlineGuestHint shouldBe GuestHint.NONE
    }
}
