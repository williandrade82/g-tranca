package com.gtranca

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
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
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.TableListView
import com.gtranca.ui.HomeRoute
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.OnlineAccountRoute
import com.gtranca.ui.online.OnlineAccountScreen
import com.gtranca.ui.online.OnlineAccountViewModel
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
        override suspend fun endSession(token: String) = check()
        override suspend fun friendsOverview(token: String): FriendsOverview = throw OnlineException(OnlineErrorKind.NETWORK)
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
                        OnlineHomeScreen(home, Persona("Ana"), onJoined = {}, onProfile = {}, onBack = {}, onLogin = { nav.navigate(OnlineAccountRoute) })
                    }
                    composable<OnlineAccountRoute> {
                        val vm = androidx.lifecycle.viewmodel.compose.viewModel { OnlineAccountViewModel(account, lobby) }
                        OnlineAccountScreen(vm, onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() })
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
