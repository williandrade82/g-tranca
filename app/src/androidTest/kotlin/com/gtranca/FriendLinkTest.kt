package com.gtranca

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.model.GameMode
import com.gtranca.ui.HomeRoute
import com.gtranca.ui.RejoinRoute
import com.gtranca.ui.online.FriendLink
import com.gtranca.ui.online.FriendLinkOpener
import com.gtranca.ui.online.OnlineAccountRoute
import com.gtranca.ui.online.OnlineFriendsRoute
import com.gtranca.ui.online.OnlineHomeRoute
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** §18.9 o link de amigo leva a Amigos (docs/telas-app.md 3.21a), só quando o jogador pode ir até lá. */
class FriendLinkTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings(guest: OnlineGuest?) : SettingsRepository {
        override val settings = MutableStateFlow(Settings(onlineGuest = guest))
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
    }

    private val account = OnlineGuest("E_1", "Ana", "tok")
    private lateinit var nav: NavHostController
    private val ready = mutableStateOf(true)

    private fun open(settings: MemorySettings) {
        rule.setContent {
            nav = rememberNavController()
            NavHost(nav, HomeRoute) {
                composable<HomeRoute> {}
                composable<RejoinRoute> {}
                composable<OnlineHomeRoute> {}
                composable<OnlineAccountRoute> {}
                composable<OnlineFriendsRoute> {}
            }
            FriendLinkOpener(settings, nav, ready.value)
        }
        rule.waitForIdle()
    }

    private fun tap(link: String, flags: Int = 0) {
        rule.runOnUiThread { FriendLink.open(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(flags)) }
        rule.waitForIdle()
    }

    private inline fun <reified T : Any> at() = rule.runOnUiThread { nav.currentDestination!!.hasRoute<T>() }

    @After
    fun clean() {
        FriendLink.take()
    }

    @Test
    fun com_conta_abre_amigos_e_voltar_passa_pelo_online() {
        open(MemorySettings(account))
        tap("https://www.funnyandplay.com.br/amigo#abc234")
        assertTrue(at<OnlineFriendsRoute>())
        assertEquals("ABC234", FriendLink.pending.value) // quem consome é a tela Amigos
        rule.runOnUiThread { nav.popBackStack() }
        FriendLink.take()
        rule.waitForIdle()
        assertTrue(at<OnlineHomeRoute>())
    }

    @Test
    fun sem_conta_pede_para_entrar_uma_vez_e_depois_segue_para_amigos() {
        val settings = MemorySettings(null)
        open(settings)
        tap("trancabot://amigo/ABC234")
        assertTrue(at<OnlineAccountRoute>())
        rule.runOnUiThread { nav.popBackStack() } // desistiu de entrar: não fica preso
        rule.waitForIdle()
        assertTrue(at<OnlineHomeRoute>())
        settings.settings.value = Settings(onlineGuest = account)
        rule.waitUntil(5_000) { at<OnlineFriendsRoute>() }
    }

    @Test
    fun espera_sair_da_mesa_e_do_boas_vindas() {
        open(MemorySettings(account))
        ready.value = false
        tap("trancabot://amigo/ABC234")
        assertTrue(at<HomeRoute>())
        rule.runOnUiThread { nav.navigate(RejoinRoute) }
        ready.value = true
        rule.waitForIdle()
        assertTrue(at<RejoinRoute>())
        rule.runOnUiThread { nav.popBackStack() }
        rule.waitUntil(5_000) { at<OnlineFriendsRoute>() }
    }

    @Test
    fun ignora_link_invalido_e_reabertura_pelos_recentes() {
        open(MemorySettings(account))
        tap("https://www.funnyandplay.com.br/amigo")
        tap("trancabot://amigo/ABC234", Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertNull(FriendLink.pending.value)
        assertTrue(at<HomeRoute>())
    }

    @Test
    fun o_app_aceita_os_dois_enderecos() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf("https://www.funnyandplay.com.br/amigo", "trancabot://amigo/ABC234").forEach { link ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName)
            assertEquals(link, MainActivity::class.java.name, intent.resolveActivity(context.packageManager)?.className)
        }
    }
}
