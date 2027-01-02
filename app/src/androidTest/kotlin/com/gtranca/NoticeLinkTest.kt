package com.gtranca

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.model.GameMode
import com.gtranca.online.contracts.NoticeTypes
import com.gtranca.ui.HomeRoute
import com.gtranca.ui.RejoinRoute
import com.gtranca.ui.online.NoticeLink
import com.gtranca.ui.online.NoticeOpener
import com.gtranca.ui.online.OnlineFriendsRoute
import com.gtranca.ui.online.OnlineHomeRoute
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** §18.13 o toque no aviso (docs/telas-app.md 3.21h): só navega, e só quando o jogador pode sair de onde está. */
class NoticeLinkTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings(guest: OnlineGuest?) : SettingsRepository {
        override val settings = MutableStateFlow(Settings(onlineGuest = guest))
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
    }

    private lateinit var nav: NavHostController
    private val ready = mutableStateOf(true)

    private fun open(guest: OnlineGuest? = OnlineGuest("E_1", "Ana", "tok")) {
        val settings = MemorySettings(guest)
        rule.setContent {
            nav = rememberNavController()
            NavHost(nav, HomeRoute) {
                composable<HomeRoute> {}
                composable<RejoinRoute> {}
                composable<OnlineHomeRoute> {}
                composable<OnlineFriendsRoute> {}
            }
            NoticeOpener(settings, nav, ready.value)
        }
        rule.waitForIdle()
    }

    private fun tap(type: String, flags: Int = 0) {
        rule.runOnUiThread { NoticeLink.open(Intent().putExtra(NoticeLink.EXTRA, type).addFlags(flags)) }
        rule.waitForIdle()
    }

    private inline fun <reified T : Any> at() = rule.runOnUiThread { nav.currentDestination!!.hasRoute<T>() }

    @After
    fun clean() {
        NoticeLink.take()
    }

    @Test
    fun convite_e_pedido_abrem_amigos_e_voltar_passa_pelo_online() {
        open()
        listOf(NoticeTypes.TABLE_INVITE, NoticeTypes.FRIEND_REQUEST).forEach { type ->
            tap(type)
            rule.waitUntil(5_000) { at<OnlineFriendsRoute>() }
            rule.runOnUiThread { nav.popBackStack() }
            rule.waitForIdle()
            assertTrue(at<OnlineHomeRoute>())
        }
    }

    @Test
    fun lembrete_e_convite_sem_conta_abrem_jogar_online() {
        open(guest = null)
        listOf(NoticeTypes.DAILY_REMINDER, NoticeTypes.TABLE_INVITE).forEach { type ->
            tap(type)
            rule.waitUntil(5_000) { at<OnlineHomeRoute>() }
            assertNull(NoticeLink.pending.value)
        }
    }

    @Test
    fun espera_sair_da_mesa_e_ignora_a_reabertura_pelos_recentes() {
        open()
        tap(NoticeTypes.TABLE_INVITE, Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertTrue(at<HomeRoute>())
        ready.value = false
        tap(NoticeTypes.TABLE_INVITE)
        assertTrue(at<HomeRoute>())
        rule.runOnUiThread { nav.navigate(RejoinRoute) }
        ready.value = true
        rule.waitForIdle()
        assertTrue(at<RejoinRoute>())
        rule.runOnUiThread { nav.popBackStack() }
        rule.waitUntil(5_000) { at<OnlineFriendsRoute>() }
    }
}
