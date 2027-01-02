package com.gtranca

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.lifecycle.viewModelScope
import com.gtranca.data.GuestHint
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.model.GameMode
import com.gtranca.game.Persona
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.MatchHistoryGame
import com.gtranca.online.contracts.MatchHistoryPlayer
import com.gtranca.online.contracts.MatchHistoryTotals
import com.gtranca.online.contracts.MatchHistoryView
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.TableListView
import com.gtranca.online.contracts.TableMode
import com.gtranca.ui.HomeRoute
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.OnlineAccountRoute
import com.gtranca.ui.online.GoogleAccountPick
import com.gtranca.ui.online.OnlineAccountScreen
import com.gtranca.ui.online.OnlineAccountViewModel
import com.gtranca.ui.online.OnlineHistoryRoute
import com.gtranca.ui.online.OnlineHistoryScreen
import com.gtranca.ui.online.OnlineHistoryViewModel
import com.gtranca.ui.online.OnlineHomeRoute
import com.gtranca.ui.online.OnlineHomeScreen
import com.gtranca.ui.online.OnlineHomeViewModel
import com.gtranca.ui.online.OnlineServices
import com.gtranca.ui.online.OnlineSessionNotice
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy

/** §18.1 (docs/telas-app.md 3.21 e 3.22): fim de sessão, Sair da conta e aviso ao convidado, com servidor falso. */
class OnlineSessionScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings(initial: Settings) : SettingsRepository {
        override val settings = MutableStateFlow(initial)
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
        override suspend fun setOnlineGuest(guest: OnlineGuest?) = settings.update { it.copy(onlineGuest = guest) }
        override suspend fun setOnlineLastEmail(email: String?) = settings.update { it.copy(onlineLastEmail = email) }
        override suspend fun setOnlineGuestHint(hint: GuestHint) = settings.update { it.copy(onlineGuestHint = hint) }
    }

    private var expired = false
    private var confirmed = false

    /** Só o que estas telas chamam; o resto do lobby não existe aqui. */
    private val nothing = Proxy.newProxyInstance(LobbyApi::class.java.classLoader, arrayOf(LobbyApi::class.java)) { _, method, _ ->
        error("chamada inesperada: ${method.name}")
    } as LobbyApi

    private val lobby = object : LobbyApi by nothing {
        private fun check() {
            if (expired) throw OnlineException(OnlineErrorKind.UNAUTHENTICATED, ErrorCode.NAO_AUTENTICADO, 401)
        }
        override suspend fun createGuest(name: String) = GuestIdentity("g1", "Ana", "tok-g1").also { expired = false }
        override suspend fun tables(token: String): TableListView {
            check()
            return TableListView(3, emptyList())
        }
        override suspend fun setPhoto(token: String, photoBase64: String?) = check()
        override suspend fun acceptTerms(token: String, version: Int) = com.gtranca.online.contracts.ConductView().also { check() }
        override suspend fun endSession(token: String) = check()
        override suspend fun emailAccount(token: String): EmailAccountView {
            check()
            return EmailAccountView("ana@example.com", confirmed, google = true)
        }
        override suspend fun requestEmailConfirmation(token: String) = check()
        override suspend fun confirmEmail(token: String, code: String): EmailAccountView {
            if (code != "654321") throw OnlineException(OnlineErrorKind.API, ErrorCode.CODIGO_INVALIDO, 400)
            confirmed = true
            return EmailAccountView("ana@example.com", true)
        }
        override suspend fun changePassword(token: String, currentPassword: String, newPassword: String) = check()
        override suspend fun deleteAccount(token: String, password: String?, idToken: String?) {
            check()
            if (password != "segredo1" && idToken == null) throw OnlineException(OnlineErrorKind.API, ErrorCode.SENHA_INCORRETA, 400)
        }
        override suspend fun requestPasswordCode(email: String) = Unit
        override suspend fun resetPassword(email: String, code: String, newPassword: String) = Unit
        override suspend fun loginGoogle(idToken: String, guestToken: String?, password: String?, separate: Boolean, name: String?): AccountLogin {
            if (password == null) throw OnlineException(OnlineErrorKind.API, ErrorCode.EMAIL_JA_CADASTRADO, 409)
            return AccountLogin("E_1", "Ana", "tok-E1c", kind = AccountKind.EMAIL)
        }
        override suspend fun loginEmail(email: String, password: String, guestToken: String?) =
            AccountLogin("E_1", "Ana", "tok-E1b", kind = AccountKind.EMAIL)
        override suspend fun matchHistory(token: String, cursor: String?): MatchHistoryView {
            check()
            fun game(id: String, outcome: MatchOutcome, left: Boolean = false) = MatchHistoryGame(
                id, endedMs = 1_798_000_000_000, durationMs = 1, mode = TableMode.DUPLAS, targetScore = 1500, outcome = outcome, abandoned = left,
                myScore = 1550, otherScore = 1400, partner = MatchHistoryPlayer(name = "Beto"),
                opponents = listOf(MatchHistoryPlayer(robot = "ROBO_DO_FUTURO"), MatchHistoryPlayer(abandoned = true)),
            )
            val totals = MatchHistoryTotals(games = 3, wins = 1, losses = 2, abandons = 1)
            return if (cursor == null) MatchHistoryView(totals, listOf(game("j3", MatchOutcome.VITORIA), game("j2", MatchOutcome.DERROTA, left = true)), "p2")
            else MatchHistoryView(totals, listOf(game("j1", MatchOutcome.SEM_RESULTADO)))
        }
        override suspend fun friendsOverview(token: String): FriendsOverview = throw OnlineException(OnlineErrorKind.NETWORK)
        override suspend fun missions(token: String) = com.gtranca.online.contracts.MissionsView(
            listOf(com.gtranca.online.contracts.MissionView("TERMINAR_JOGO", "D1", weekly = false, progress = 1, target = 1, coins = 100)),
        )
    }

    private lateinit var settings: MemorySettings

    private var home: OnlineHomeViewModel? = null

    @Before
    fun cleanSession() = OnlineServices.session.reset()

    /** A lista de mesas consulta sem parar: sem isto, a tela de um teste avisaria "sessão terminada" no seguinte. */
    @After
    fun stopPolling() {
        home?.viewModelScope?.cancel()
        OnlineServices.session.reset()
    }

    private fun open(initial: Settings) {
        settings = MemorySettings(initial.copy(onlineServer = "servidor"))
        val account = OnlineAccount(lobby, settings, OnlineServices.session) { "Ana" }
        val home = OnlineHomeViewModel(settings) { account }.also { this.home = it }
        rule.setContent {
            GTrancaTheme {
                val nav = rememberNavController()
                OnlineSessionNotice(nav)
                NavHost(nav, startDestination = HomeRoute) {
                    composable<HomeRoute> { Text("INICIO"); androidx.compose.runtime.LaunchedEffect(Unit) { if (first) { first = false; nav.navigate(OnlineHomeRoute) } } }
                    composable<OnlineHomeRoute> {
                        OnlineHomeScreen(home, Persona("Ana"), onJoined = {}, onProfile = {}, onBack = {}, onLogin = { nav.navigate(OnlineAccountRoute()) { launchSingleTop = true } }, onDeleteAccount = { nav.navigate(OnlineAccountRoute(delete = true)) }, onHistory = { nav.navigate(OnlineHistoryRoute) })
                    }
                    composable<OnlineHistoryRoute> {
                        val vm = androidx.lifecycle.viewmodel.compose.viewModel { OnlineHistoryViewModel(account) }
                        OnlineHistoryScreen(vm, onBack = { nav.popBackStack() })
                    }
                    composable<OnlineAccountRoute> { entry ->
                        val delete = entry.toRoute<OnlineAccountRoute>().delete
                        val vm = androidx.lifecycle.viewmodel.compose.viewModel { OnlineAccountViewModel(account, lobby, startDeleting = delete) }
                        OnlineAccountScreen(vm, onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() }, pickGoogle = { GoogleAccountPick("jwt", "ana@gmail.com") })
                    }
                }
            }
        }
    }

    private var first = true

    private fun waitFor(tag: String) = rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun shot(name: String) {
        rule.waitForIdle()
        val bitmap = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        java.io.File(rule.activity.getExternalFilesDir(null), "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val conta = Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok-E1"), onlineLastEmail = "ana@example.com")

    @Test
    fun sessaoTerminadaAvisaELevaAEntrarComOEmail() {
        expired = true
        open(conta)
        waitFor("online-session-ended")
        shot("sessao-terminada")
        rule.onNodeWithTag("online-session-ended-login").performClick()
        waitFor("online-account-email")
        rule.onNodeWithText("ana@example.com").assertIsDisplayed()
        rule.onNodeWithTag("online-sign-out").performScrollTo().assertIsDisplayed()
        shot("entrar-de-novo")
        assertEquals("E_1", settings.settings.value.onlineGuest?.id)
    }

    @Test
    fun agoraNaoVoltaAoInicio() {
        expired = true
        open(conta)
        waitFor("online-session-ended")
        rule.onNodeWithTag("online-session-ended-later").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("INICIO").assertIsDisplayed()
        rule.onNodeWithTag("online-session-ended").assertDoesNotExist()
        assertEquals("E_1", settings.settings.value.onlineGuest?.id)
    }

    @Test
    fun sairDaContaPedeConfirmacaoEViraConvidado() {
        open(conta)
        waitFor("online-sign-out")
        Thread.sleep(4_000) // mais que uma volta da consulta automática (3 s)
        rule.onNodeWithTag("online-session-ended").assertDoesNotExist()
        rule.onNodeWithTag("online-guest-warning").assertDoesNotExist()
        shot("conta")
        rule.onNodeWithTag("online-sign-out").performScrollTo().performClick()
        waitFor("online-sign-out-dialog")
        shot("sair-confirma")
        rule.onNodeWithTag("online-sign-out-confirm").performClick()
        waitFor("online-guest-warning")
        shot("convidado")
        assertEquals("g1", settings.settings.value.onlineGuest?.id)
        assertNull(settings.settings.value.onlineLastEmail)
        rule.onNodeWithTag("online-sign-out").assertDoesNotExist()
    }

    /** §18.1 (3.22): cancelar não exclui, senha errada também não; excluída, volta a 3.21 como convidado. */
    @Test
    fun excluirAContaConfirmaEViraConvidado() {
        open(conta)
        waitFor("online-sign-out")
        tap("online-delete-account")
        waitFor("online-account-delete-password")
        rule.onNodeWithTag("online-account-delete-google").performScrollTo().assertIsDisplayed()
        shot("excluir-fim")
        type("online-account-password", "errada1")
        tap("online-account-delete-password")
        waitFor("online-account-delete-dialog")
        shot("excluir-confirma")
        rule.onNodeWithText("Cancelar").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("online-account-error").assertDoesNotExist()
        tap("online-account-delete-password")
        waitFor("online-account-delete-confirm")
        rule.onNodeWithTag("online-account-delete-confirm").performClick()
        waitFor("online-account-error")
        assertEquals("E_1", settings.settings.value.onlineGuest?.id)
        rule.onNodeWithTag("online-account-password").performTextClearance()
        type("online-account-password", "segredo1")
        tap("online-account-delete-password")
        waitFor("online-account-delete-confirm")
        rule.onNodeWithTag("online-account-delete-confirm").performClick()
        waitFor("online-account-deleted")
        Thread.sleep(700) // o teclado fecha
        shot("excluida")
        // A lista de mesas, atrás, pode já ter criado o convidado: o que importa é a conta não estar mais aqui.
        assertEquals(false, settings.settings.value.onlineGuest?.id == "E_1")
        tap("online-account-deleted-ok")
        waitFor("online-guest-warning")
        assertEquals("g1", settings.settings.value.onlineGuest?.id)
        rule.onNodeWithTag("online-session-ended").assertDoesNotExist()
    }

    private fun type(tag: String, text: String) {
        rule.onNodeWithTag(tag).performScrollTo().performTextInput(text)
    }

    private fun tap(tag: String) = rule.onNodeWithTag(tag).performScrollTo().performClick()

    /** §18.10 (3.21e): totais, lista, robô que este app não conhece, convidado que saiu e a página seguinte. */
    @Test
    fun meusJogosOnlineMostraTotaisEPaginas() {
        open(conta)
        waitFor("online-history")
        shot("3-21-historico-link")
        tap("online-history")
        waitFor("history-game-j3")
        rule.onNodeWithTag("history-totals").assertIsDisplayed()
        rule.onNodeWithText("Vitória").assertIsDisplayed()
        rule.onAllNodesWithText("Contra: Robô, Convidado (saiu)").assertCountEquals(2)
        shot("3-21e-historico")
        tap("history-more")
        waitFor("history-game-j1")
        rule.onNodeWithText("Sem resultado").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("history-more").assertDoesNotExist()
        shot("3-21e-historico-fim")
    }

    @Test
    fun minhaContaConfirmaOEmailETrocaASenha() {
        open(conta)
        waitFor("online-manage-account")
        shot("3-21-minha-conta")
        tap("online-manage-account")
        waitFor("online-account-confirm-email")
        shot("minha-conta")
        tap("online-account-confirm-email")
        waitFor("online-account-code")
        type("online-account-code", "111111")
        tap("online-account-confirm-code")
        waitFor("online-account-error")
        rule.onNodeWithTag("online-account-error").assertIsDisplayed()
        Thread.sleep(700) // o teclado fecha
        shot("codigo-errado")
        rule.onNodeWithTag("online-account-code").performTextClearance()
        type("online-account-code", "654321")
        tap("online-account-confirm-code")
        waitFor("online-account-notice")
        rule.onNodeWithTag("online-account-confirm-email").assertDoesNotExist()
        shot("email-confirmado")
        tap("online-account-change-password")
        waitFor("online-account-current-password")
        type("online-account-current-password", "segredo1")
        type("online-account-new-password", "outraSenha1")
        tap("online-account-show-password")
        shot("trocar-senha")
        tap("online-account-save-password")
        waitFor("online-account-notice")
        rule.onNodeWithTag("online-account-current-email").assertIsDisplayed()
    }

    @Test
    fun esqueciASenhaEntraNaContaComASenhaNova() {
        open(Settings(onlineGuest = OnlineGuest("g1", "Ana", "tok-g1"), onlineGuestHint = GuestHint.SEEN))
        waitFor("online-login")
        tap("online-login")
        waitFor("online-account-forgot")
        shot("entrar")
        tap("online-account-forgot")
        waitFor("online-account-send-code")
        Thread.sleep(300)
        shot("esqueci-1")
        type("online-account-email", "ana@example.com")
        tap("online-account-send-code")
        waitFor("online-account-code")
        shot("esqueci-2")
        // Voltar desfaz só um passo.
        rule.onNodeWithTag("online-account-back").performClick()
        waitFor("online-account-login")
        tap("online-account-forgot")
        rule.waitUntil(70_000) { runCatching { rule.onNodeWithTag("online-account-send-code").assertIsEnabled() }.isSuccess }
        tap("online-account-send-code")
        waitFor("online-account-code")
        type("online-account-code", "123456")
        type("online-account-new-password", "outraSenha1")
        tap("online-account-reset")
        waitFor("online-manage-account")
        assertEquals("E_1", settings.settings.value.onlineGuest?.id)
    }

    /** §18.1 (3.22): já existe conta com o e-mail do Google: a senha dela junta as duas e entra. */
    @Test
    fun continuarComGoogleJuntaComASenha() {
        open(Settings(onlineGuest = OnlineGuest("g1", "Ana", "tok-g1"), onlineGuestHint = GuestHint.SEEN))
        waitFor("online-login")
        tap("online-login")
        waitFor("online-account-google")
        rule.onNodeWithTag("online-account-guest").performScrollTo().assertIsDisplayed()
        shot("google-entrar-fim")
        tap("online-account-google")
        waitFor("online-account-join")
        rule.onNodeWithText("ana@gmail.com").assertIsDisplayed()
        Thread.sleep(400)
        shot("google-juntar")
        type("online-account-password", "segredo1")
        tap("online-account-join")
        waitFor("online-manage-account")
        assertEquals("E_1", settings.settings.value.onlineGuest?.id)
    }

    @Test
    fun conviteDepoisDoPrimeiroJogoApareceUmaVez() {
        open(Settings(onlineGuest = OnlineGuest("g1", "Ana", "tok-g1"), onlineGuestHint = GuestHint.PENDING))
        waitFor("online-guest-hint")
        rule.onNodeWithTag("online-session-ended").assertDoesNotExist()
        shot("convite")
        rule.onNodeWithTag("online-guest-hint-later").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("online-guest-hint").assertDoesNotExist()
        assertEquals(GuestHint.SEEN, settings.settings.value.onlineGuestHint)
    }
}
