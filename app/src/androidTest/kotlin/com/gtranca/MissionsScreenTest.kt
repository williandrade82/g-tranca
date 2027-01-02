package com.gtranca

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.model.GameMode
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.contracts.MissionIds
import com.gtranca.online.contracts.MissionView
import com.gtranca.online.contracts.MissionsView
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.OnlineMissionsScreen
import com.gtranca.ui.online.OnlineMissionsViewModel
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** §18.12 *Missões* (docs/telas-app.md 3.21g), com servidor falso. */
class MissionsScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings : SettingsRepository {
        override val settings = MutableStateFlow(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok")))
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = rule.activity.getExternalFilesDir(null)!!
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun progresso_receber_e_recompensa_de_ontem() {
        val daily = MissionView(MissionIds.FINISH_GAME, "D2", weekly = false, progress = 1, target = 1, coins = 100)
        var missions = listOf(
            daily.copy(period = "D1", past = true),
            daily,
            MissionView(MissionIds.PLAY_WITH_FRIEND, "S1", weekly = true, progress = 1, target = 2, boosterId = "b4", boosters = 10),
            MissionView(MissionIds.CLEAN_CANASTAS, "S1", weekly = true, progress = 3, target = 3, coins = 200, claimed = true),
        )
        val nothing = Proxy.newProxyInstance(LobbyApi::class.java.classLoader, arrayOf(LobbyApi::class.java)) { _, method, _ ->
            error("chamada inesperada: ${method.name}")
        } as LobbyApi
        val lobby = object : LobbyApi by nothing {
            override suspend fun missions(token: String) = MissionsView(missions)
            override suspend fun claimMission(token: String, id: String, period: String): MissionsView {
                missions = missions.mapNotNull { m -> if (m.id != id || m.period != period) m else m.copy(claimed = true).takeUnless { m.past } }
                return MissionsView(missions)
            }
        }
        val vm = OnlineMissionsViewModel(OnlineAccount(lobby, MemorySettings()) { "Ana" })
        rule.setContent { GTrancaTheme { OnlineMissionsScreen(vm) {} } }
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("missions-past")).fetchSemanticsNodes().isNotEmpty() }
        shot("missoes")
        rule.onNodeWithTag("mission-claim-past-TERMINAR_JOGO").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("missions-past")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Você recebeu 100 moedas!").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("mission-claim-TERMINAR_JOGO").performScrollTo().performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("mission-claim-TERMINAR_JOGO")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("10 × Placar").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("1 de 2").assertExists()
        rule.onNodeWithTag("mission-claim-JOGAR_COM_AMIGO").assertDoesNotExist()
        rule.onNodeWithTag("mission-claim-CANASTRAS_LIMPAS").assertDoesNotExist()
        shot("missoes-recebida")
    }
}
