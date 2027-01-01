package com.gtranca.ui.online

import com.gtranca.data.Settings
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.ErrorCode
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** §18.1 (31/12/2026): recuperar a senha, confirmar o e-mail e trocar a senha (docs/telas-app.md 3.22). */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineAccountCodesTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val lobby = FakeLobby()
    private val settings = FakeSettings(Settings(onlineServer = "servidor:8080"))
    private val session = OnlineSession()
    private val account = OnlineAccount(lobby, settings, session) { "Ana" }
    private val stored get() = settings.state.value.onlineGuest

    private suspend fun signUp() = lobby.registerEmail("ana@example.com", "segredo1", "Ana", null)

    private suspend fun TestScope.openAccount(): OnlineAccountViewModel {
        account.signIn(signUp(), "ana@example.com")
        return screen()
    }

    private fun TestScope.screen() = OnlineAccountViewModel(account, lobby).also {
        advanceUntilIdle()
        lobby.calls.clear()
    }

    private val OnlineAccountViewModel.s get() = uiState.value

    // ---------- Excluir a conta ----------

    // §18.1 excluir pede a senha de novo; errada, nada muda; certa, o aparelho volta a ser convidado
    @Test
    fun `excluir a conta pede a senha e limpa o aparelho`() = runTest(dispatcher) {
        val vm = openAccount()
        vm.onDelete()
        vm.s.step shouldBe OnlineAccountStep.DELETE
        vm.s.canDelete shouldBe false
        vm.onDeleteWithPassword() // sem senha não chama o servidor
        advanceUntilIdle()
        lobby.calls.any { "deleteAccount" in it } shouldBe false
        vm.onPassword("errada1")
        vm.onDeleteWithPassword()
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.WRONG_CURRENT_PASSWORD
        vm.s.step shouldBe OnlineAccountStep.DELETE
        (stored == null) shouldBe false
        vm.onPassword("segredo1")
        vm.onDeleteWithPassword()
        advanceUntilIdle()
        vm.s.step shouldBe OnlineAccountStep.DELETED
        vm.s.password shouldBe ""
        stored shouldBe null
        settings.state.value.onlineLastEmail shouldBe null
        vm.s.done shouldBe false
        vm.onDeletedSeen()
        vm.s.done shouldBe true
        account.guest().id.startsWith("E_") shouldBe false
    }

    // §18.1 a conta do Google confirma com ele: desistir ou escolher outra conta não exclui
    @Test
    fun `excluir com o Google exige a mesma conta do Google`() = runTest(dispatcher) {
        account.signIn(lobby.loginGoogle("bia@gmail.com", null, null, false, "Bia"), null)
        val vm = screen()
        vm.onDelete()
        vm.onDeleteWithGoogle { null }
        advanceUntilIdle()
        vm.s.problem shouldBe null
        vm.onDeleteWithGoogle { error("sem Play Services") }
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.GOOGLE_NOT_CONFIRMED
        vm.onDeleteWithGoogle { pick("outra@gmail.com") }
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.GOOGLE_MISMATCH
        (stored == null) shouldBe false
        vm.onDeleteWithGoogle { pick("bia@gmail.com") }
        advanceUntilIdle()
        vm.s.step shouldBe OnlineAccountStep.DELETED
        stored shouldBe null
    }

    // §18.1 jogo em andamento e servidor fora explicam o motivo, e a conta continua
    @Test
    fun `recusas de excluir explicam o motivo e voltar leva a Minha conta`() = runTest(dispatcher) {
        account.signIn(signUp(), "ana@example.com")
        val vm = OnlineAccountViewModel(account, lobby, startDeleting = true)
        advanceUntilIdle()
        vm.s.step shouldBe OnlineAccountStep.DELETE // aberto direto pelo link de 3.21
        vm.onPassword("segredo1")
        listOf(
            OnlineException(OnlineErrorKind.API, ErrorCode.MESA_JA_INICIADA, 409) to OnlineAccountProblem.IN_GAME,
            OnlineException(OnlineErrorKind.MAINTENANCE, ErrorCode.SERVICO_INDISPONIVEL, 503) to OnlineAccountProblem.MAINTENANCE,
            OnlineException(OnlineErrorKind.API, ErrorCode.CONTA_BLOQUEADA, 403) to OnlineAccountProblem.ACCOUNT_BLOCKED,
            OnlineException(OnlineErrorKind.NETWORK) to OnlineAccountProblem.NETWORK,
        ).forEach { (failure, problem) ->
            lobby.failNext = failure
            vm.onDeleteWithPassword()
            advanceUntilIdle()
            vm.s.problem shouldBe problem
            (stored == null) shouldBe false
        }
        vm.onBack() shouldBe true
        vm.s.step shouldBe OnlineAccountStep.MANAGE
    }

    // ---------- Google ----------

    private suspend fun pick(email: String) = GoogleAccountPick(email, email)

    // §18.1 sem conta com esse e-mail: um toque cria a conta e entra
    @Test
    fun `continuar com Google entra, e o e-mail nao preenche a tela de senha`() = runTest(dispatcher) {
        val vm = screen()
        vm.onGoogle { pick("bia@gmail.com") }
        advanceUntilIdle()
        vm.s.done shouldBe true
        stored!!.id.startsWith("G_") shouldBe true
        settings.state.value.onlineLastEmail shouldBe null
    }

    // §18.1 desistir da escolha não é erro; Google fora do ar é, e nenhum dos dois troca a conta
    @Test
    fun `desistir da escolha nao mostra erro e a falha do Google mostra`() = runTest(dispatcher) {
        val vm = screen()
        vm.onGoogle { null }
        advanceUntilIdle()
        vm.s.problem shouldBe null
        vm.onGoogle { error("sem Play Services") }
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.GOOGLE_UNAVAILABLE
        // o servidor recusou o token: não é "e-mail ou senha incorretos", e o convidado continua
        val guest = account.guest()
        lobby.failNext = OnlineException(OnlineErrorKind.UNAUTHENTICATED, ErrorCode.NAO_AUTENTICADO, 401)
        vm.onGoogle { pick("bia@gmail.com") }
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.GOOGLE_UNAVAILABLE
        vm.s.done shouldBe false
        stored!!.id shouldBe guest.id
        vm.s.busy shouldBe false
    }

    // §18.1 já existe conta com o e-mail: só junta com a senha dela
    @Test
    fun `conta com o mesmo e-mail pede a senha e junta`() = runTest(dispatcher) {
        val id = signUp().id
        val vm = screen()
        vm.onGoogle { pick("ana@example.com") }
        advanceUntilIdle()
        vm.s.step shouldBe OnlineAccountStep.JOIN_GOOGLE
        vm.s.email shouldBe "ana@example.com"
        vm.s.done shouldBe false
        vm.onPassword("errada1")
        vm.onJoinGoogle()
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.INVALID_CREDENTIALS
        vm.s.step shouldBe OnlineAccountStep.JOIN_GOOGLE
        vm.onPassword("segredo1")
        vm.onJoinGoogle()
        advanceUntilIdle()
        vm.s.done shouldBe true
        stored!!.id shouldBe id
        settings.state.value.onlineLastEmail shouldBe "ana@example.com"
    }

    @Test
    fun `criar outra conta fica separada, e voltar desiste de juntar`() = runTest(dispatcher) {
        val id = signUp().id
        val vm = screen()
        vm.onGoogle { pick("ana@example.com") }
        advanceUntilIdle()
        vm.onBack() shouldBe true
        vm.s.step shouldBe OnlineAccountStep.SIGN_IN
        vm.onGoogle { pick("ana@example.com") }
        advanceUntilIdle()
        vm.onSeparateGoogle()
        advanceUntilIdle()
        vm.s.done shouldBe true
        (stored!!.id == id) shouldBe false
    }

    // ---------- Esqueci a senha ----------

    // §18.1 com o código, a senha nova já entra na conta
    @Test
    fun `esqueci a senha troca a senha e entra`() = runTest(dispatcher) {
        signUp()
        val vm = screen()
        vm.onForgot()
        vm.onEmail(" ana@example.com ")
        vm.onSendCode()
        advanceUntilIdle()
        vm.s.codeSent shouldBe true
        vm.onCode("123 456")
        vm.onNewPassword("outraSenha1")
        vm.onReset()
        advanceUntilIdle()
        vm.s.done shouldBe true
        stored!!.id.startsWith("E_") shouldBe true
        settings.state.value.onlineLastEmail shouldBe "ana@example.com"
    }

    // §18.1 o pedido responde sempre igual: a tela não diz se a conta existe
    @Test
    fun `e-mail sem conta segue para o codigo do mesmo jeito`() = runTest(dispatcher) {
        val vm = screen()
        vm.onForgot()
        vm.onEmail("ninguem@example.com")
        vm.onSendCode()
        advanceUntilIdle()
        vm.s.codeSent shouldBe true
        vm.s.problem shouldBe null
    }

    // §18.1 código errado: explica, não entra e deixa tentar de novo
    @Test
    fun `codigo errado nao entra`() = runTest(dispatcher) {
        signUp()
        val vm = screen()
        vm.onForgot()
        vm.onEmail("ana@example.com")
        vm.onSendCode()
        advanceUntilIdle()
        vm.onCode("000000")
        vm.onNewPassword("outraSenha1")
        vm.onReset()
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.INVALID_CODE
        vm.s.done shouldBe false
        vm.s.step shouldBe OnlineAccountStep.FORGOT
        vm.s.canReset shouldBe true
    }

    // §18.1 a senha já trocou, mas a entrada falhou: o código foi gasto, então pede só para Entrar
    @Test
    fun `senha trocada mas sem entrar volta a tela de entrar`() = runTest(dispatcher) {
        signUp()
        account.guest()
        val vm = screen()
        vm.onForgot()
        vm.onEmail("ana@example.com")
        vm.onSendCode()
        advanceUntilIdle()
        vm.onCode("123456")
        vm.onNewPassword("outraSenha1")
        lobby.failLogin = OnlineException(OnlineErrorKind.NETWORK)
        vm.onReset()
        advanceUntilIdle()
        vm.s.step shouldBe OnlineAccountStep.SIGN_IN
        vm.s.notice shouldBe OnlineAccountNotice.PASSWORD_RESET
        vm.s.problem shouldBe OnlineAccountProblem.NETWORK
        vm.onLogin()
        advanceUntilIdle()
        vm.s.done shouldBe true
    }

    // §18.1 1 código por minuto: o app espera; corrigir o e-mail libera na hora
    @Test
    fun `outro codigo so depois de um minuto`() = runTest(dispatcher) {
        val vm = screen()
        vm.onForgot()
        vm.onEmail("ana@example.com")
        vm.onSendCode()
        runCurrent()
        vm.s.resendWait shouldBe 60
        vm.onSendCode()
        runCurrent()
        lobby.calls.count { it == "requestPasswordCode" } shouldBe 1
        advanceTimeBy(60_001)
        vm.s.resendWait shouldBe 0
        vm.onSendCode()
        runCurrent()
        lobby.calls.count { it == "requestPasswordCode" } shouldBe 2
        vm.onEmail("ana2@example.com")
        vm.s.canSendCode shouldBe true
    }

    // §18.1 limite do servidor e envio fora do ar têm textos próprios
    @Test
    fun `limite e envio indisponivel explicam o motivo`() = runTest(dispatcher) {
        val vm = screen()
        vm.onForgot()
        vm.onEmail("ana@example.com")
        lobby.failNext = OnlineException(OnlineErrorKind.API, ErrorCode.LIMITE_DE_TAXA, 429)
        vm.onSendCode()
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.TOO_MANY_REQUESTS
        vm.s.codeSent shouldBe false
        lobby.failNext = OnlineException(OnlineErrorKind.MAINTENANCE, ErrorCode.SERVICO_INDISPONIVEL, 503)
        vm.onSendCode()
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.CODE_UNAVAILABLE
    }

    // §18.1 Voltar anda um passo e não carrega senha nem código
    @Test
    fun `voltar anda um passo`() = runTest(dispatcher) {
        val vm = screen()
        vm.onForgot()
        vm.onNewPassword("outraSenha1")
        vm.onBack() shouldBe true
        vm.s.step shouldBe OnlineAccountStep.SIGN_IN
        vm.s.newPassword shouldBe ""
        vm.onBack() shouldBe false
    }

    // ---------- Minha conta ----------

    // §18.1 confirmar o e-mail com o código
    @Test
    fun `confirma o e-mail da conta aberta`() = runTest(dispatcher) {
        val vm = openAccount()
        vm.s.step shouldBe OnlineAccountStep.MANAGE
        vm.s.emailConfirmed shouldBe false
        vm.onSendCode()
        advanceUntilIdle()
        vm.onCode("654321")
        vm.onConfirmEmail()
        advanceUntilIdle()
        vm.s.emailConfirmed shouldBe true
        vm.s.notice shouldBe OnlineAccountNotice.EMAIL_CONFIRMED
        vm.s.codeSent shouldBe false
    }

    // §18.1 trocar a senha exige a atual; a conta continua aberta neste aparelho
    @Test
    fun `troca a senha com a senha atual`() = runTest(dispatcher) {
        val vm = openAccount()
        val before = stored
        vm.onChangePassword()
        vm.onPassword("errada12")
        vm.onNewPassword("outraSenha1")
        vm.onSavePassword()
        advanceUntilIdle()
        vm.s.problem shouldBe OnlineAccountProblem.WRONG_CURRENT_PASSWORD
        vm.s.step shouldBe OnlineAccountStep.CHANGE_PASSWORD
        vm.onPassword("segredo1")
        vm.onSavePassword()
        advanceUntilIdle()
        vm.s.step shouldBe OnlineAccountStep.MANAGE
        vm.s.notice shouldBe OnlineAccountNotice.PASSWORD_CHANGED
        vm.s.newPassword shouldBe ""
        stored shouldBe before
    }

    // §18.1 a sessão terminou com a tela aberta: pede para entrar, sem criar convidado
    @Test
    fun `sessao terminada volta a pedir a senha`() = runTest(dispatcher) {
        val vm = openAccount()
        val before = stored
        lobby.forgotten += before!!.token
        vm.onSendCode()
        advanceUntilIdle()
        vm.s.step shouldBe OnlineAccountStep.SIGN_IN
        vm.s.problem shouldBe OnlineAccountProblem.SESSION_ENDED
        vm.s.hasAccount shouldBe true
        stored shouldBe before
    }

    // §18.1 sem rede ao abrir: dá para tentar de novo
    @Test
    fun `situacao da conta carrega de novo`() = runTest(dispatcher) {
        account.signIn(signUp(), "ana@example.com")
        lobby.failNext = OnlineException(OnlineErrorKind.NETWORK)
        val vm = screen()
        vm.s.emailConfirmed shouldBe null
        vm.s.problem shouldBe OnlineAccountProblem.NETWORK
        vm.onRetry()
        advanceUntilIdle()
        vm.s.emailConfirmed shouldBe false
        vm.s.problem shouldBe null
    }

    // §18.1 senhas e código nunca vão para um log
    @Test
    fun `estado nao mostra senha nem codigo`() {
        val text = OnlineAccountUiState(password = "segredoA", newPassword = "segredoB", code = "918273").toString()
        listOf("segredoA", "segredoB", "918273").forEach { text shouldNotContain it }
    }
}
