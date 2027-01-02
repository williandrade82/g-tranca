package com.gtranca

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.graphics.asAndroidBitmap
import com.gtranca.data.OnlineCard
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.model.GameMode
import com.gtranca.game.PlayerProfile
import com.gtranca.online.client.EconomyApi
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.EconomyStateDto
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendCodeView
import com.gtranca.online.contracts.PlayerLevelView
import com.gtranca.online.contracts.XpLevelView
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.profile.ProfileOnline
import com.gtranca.ui.profile.ProfileScreen
import com.gtranca.ui.profile.ProfileViewModel
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** §18.1 as três partes do Perfil e a conta online nele (docs/telas-app.md 3.6), com servidor falso. */
class ProfileOnlineScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings(initial: Settings) : SettingsRepository {
        override val settings = MutableStateFlow(initial)
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
        override suspend fun setProfile(id: String) = settings.update { it.copy(profileId = id) }
        override suspend fun setOnlineGuest(guest: OnlineGuest?) = settings.update { it.copy(onlineGuest = guest) }
        override suspend fun setOnlineCard(card: OnlineCard) = settings.update { it.copy(onlineCard = card) }
    }

    private var problem: OnlineException? = null
    private var serverName = "Ana"

    private inline fun <reified T : Any> nothing(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
        error("chamada inesperada: ${method.name}")
    } as T

    private val lobby = object : LobbyApi by nothing<LobbyApi>() {
        override suspend fun emailAccount(token: String): EmailAccountView {
            problem?.let { throw it }
            return EmailAccountView("ana@example.com", confirmed = true, google = true, name = serverName)
        }
        override suspend fun friendCode(token: String) = FriendCodeView("ABC234")
        override suspend fun xpLevel(token: String) = XpLevelView(stars = 2, progress = PlayerLevelView(3, 370, 120, 200))
        override suspend fun setName(token: String, name: String): String {
            problem?.let { throw it }
            return name.also { serverName = it }
        }
    }
    private val economy = object : EconomyApi by nothing<EconomyApi>() {
        override suspend fun economyState(token: String, accountId: String) = EconomyStateDto(1_250, emptyMap())
    }

    private lateinit var settings: MemorySettings
    private var accountOpened = 0

    private fun open(guest: OnlineGuest?, card: OnlineCard? = null) {
        settings = MemorySettings(Settings(profileId = PlayerProfile("Ana", color = 2).encode(), onlineGuest = guest, onlineCard = card, onlineTerms = com.gtranca.online.contracts.TermsOfUse.VERSION))
        val online = ProfileOnline(settings, lobby, economy, OnlineAccount(lobby, settings) { "Ana" }, CoroutineScope(Dispatchers.Default)) { null }
        val vm = ProfileViewModel(settings, online = online)
        rule.setContent { GTrancaTheme { ProfileScreen(vm, onAccount = { accountOpened++ }) {} } }
        rule.waitForIdle()
    }

    private val me = OnlineGuest("E_1", "Ana", "tok")

    private fun waitFor(tag: String) = rule.waitUntil(5_000) {
        rule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = rule.activity.getExternalFilesDir(null)!!
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun com_conta_mostra_codigo_estrelas_saldo_e_abre_minha_conta() {
        open(me)
        waitFor("profile-friend-code")
        shot("perfil-topo")
        rule.onNodeWithTag("profile-friend-code").performScrollTo().assertTextContains("ABC234")
        rule.onNodeWithText("Nível online: 3").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("120 de 200 pontos para o nível 4").assertExists()
        rule.onNodeWithText("Desempenho online: ★★").performScrollTo().assertIsDisplayed()
        shot("perfil-nivel")
        rule.onNodeWithTag("profile-code-copy").performScrollTo().performClick()
        rule.onNodeWithText("Copiado").assertIsDisplayed()
        rule.onNodeWithTag("profile-code-qr").performScrollTo().performClick()
        rule.onNodeWithTag("profile-code-qr-image").assertIsDisplayed()
        rule.onNodeWithText("Fechar").performClick()
        rule.onNodeWithTag("profile-online-manage").performScrollTo()
        shot("perfil-conta")
        rule.onNodeWithText("Moedas online: 1250").assertIsDisplayed()
        rule.onNodeWithTag("profile-name").performScrollTo().performTextReplacement("Paula")
        rule.onNodeWithTag("profile-online-manage").performScrollTo().performClick()
        assertEquals(1, accountOpened)
        // o que estava digitado foi gravado e chegou à conta
        rule.waitUntil(5_000) { serverName == "Paula" }
        assertEquals("Paula", PlayerProfile.decode(settings.settings.value.profileId).name)
    }

    @Test
    fun sem_conta_oferece_entrar() {
        open(null)
        rule.onNodeWithTag("profile-online-login").performScrollTo()
        shot("perfil-sem-conta")
        rule.onNodeWithTag("profile-online-login").performClick()
        assertEquals(1, accountOpened)
        rule.onNodeWithTag("profile-save").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun sem_internet_mostra_os_ultimos_dados() {
        problem = OnlineException(OnlineErrorKind.NETWORK)
        open(me, OnlineCard("E_1", "ana@example.com", confirmed = false, google = false, password = true, balance = 300, friendCode = "XYZ789"))
        waitFor("profile-online-offline")
        rule.onNodeWithTag("profile-online-manage").performScrollTo()
        shot("perfil-offline")
        rule.onNodeWithText("Moedas online: 300").assertIsDisplayed()
        rule.onNodeWithTag("profile-friend-code").performScrollTo().assertTextContains("XYZ789")
    }

    @Test
    fun sessao_terminada_pede_para_entrar() {
        problem = OnlineException(OnlineErrorKind.UNAUTHENTICATED, ErrorCode.NAO_AUTENTICADO, 401)
        open(me)
        waitFor("profile-online-login")
        rule.onNodeWithText("Sua sessão terminou. Entre de novo.").performScrollTo().assertIsDisplayed()
    }
}
