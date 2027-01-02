package com.gtranca

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.model.GameMode
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.contracts.NoticeSettings
import com.gtranca.push.PushDevice
import com.gtranca.ui.online.NoticesInvite
import com.gtranca.ui.online.NoticesSection
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.OnlineNoticesViewModel
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** §18.13 avisos no celular (docs/telas-app.md 3.21h), com servidor falso. */
class NoticesScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings : SettingsRepository {
        override val settings = MutableStateFlow(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok")))
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
        override suspend fun setOnlineNotices(on: Boolean) = settings.update { it.copy(onlineNotices = on) }
    }

    private object Phone : PushDevice {
        override val available = true
        override suspend fun token() = "cel"
        override suspend fun forget() = Unit
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = rule.activity.getExternalFilesDir(null)!!
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitFor(tag: String) = rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun ativar_escolher_e_desligar() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(rule.activity.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        }
        val nothing = Proxy.newProxyInstance(LobbyApi::class.java.classLoader, arrayOf(LobbyApi::class.java)) { _, method, _ ->
            error("chamada inesperada: ${method.name}")
        } as LobbyApi
        val devices = mutableSetOf<String>()
        val lobby = object : LobbyApi by nothing {
            override suspend fun registerDevice(token: String, device: String) = NoticeSettings().also { devices += device }
            override suspend fun removeDevice(token: String, device: String) {
                devices -= device
            }
            override suspend fun setNoticeSettings(token: String, settings: NoticeSettings) = settings
        }
        val settings = MemorySettings()
        val vm = OnlineNoticesViewModel(OnlineAccount(lobby, settings) { "Ana" }, settings, Phone)
        rule.setContent { GTrancaTheme { Column { NoticesInvite(vm); NoticesSection(vm) } } }
        waitFor("notices-enable")
        shot("avisos-convite")
        rule.onNodeWithTag("notices-enable").performClick()
        waitFor("notices-reminder")
        rule.onNodeWithTag("notices-invite").assertDoesNotExist()
        rule.onNodeWithTag("notices-reminder").performClick()
        rule.onNodeWithTag("notices-reminder").assertIsOff()
        shot("avisos-ligados")
        assertEquals(setOf("cel"), devices)
        rule.onNodeWithTag("notices-switch").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("notices-reminder")).fetchSemanticsNodes().isEmpty() }
        assertEquals(emptySet<String>(), devices)
    }
}
