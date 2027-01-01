package com.gtranca

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
import com.gtranca.online.contracts.XpRankingEntry
import com.gtranca.online.contracts.XpRankingView
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.OnlineRankingScreen
import com.gtranca.ui.online.OnlineRankingViewModel
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** §18.11 as três abas do ranking entre amigos (docs/telas-app.md 3.21b), com servidor falso. */
class RankingScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings : SettingsRepository {
        override val settings = MutableStateFlow(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok")))
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
    }

    private fun open(view: XpRankingView) {
        val nothing = Proxy.newProxyInstance(LobbyApi::class.java.classLoader, arrayOf(LobbyApi::class.java)) { _, method, _ ->
            error("chamada inesperada: ${method.name}")
        } as LobbyApi
        val lobby = object : LobbyApi by nothing {
            override suspend fun xpRanking(token: String) = view
        }
        val vm = OnlineRankingViewModel(OnlineAccount(lobby, MemorySettings()) { "Ana" })
        rule.setContent { GTrancaTheme { OnlineRankingScreen(vm) {} } }
        rule.waitForIdle()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("ranking-me")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = rule.activity.getExternalFilesDir(null)!!
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun tres_abas_e_o_podio_da_semana_passada() {
        open(
            XpRankingView(
                XpRankingEntry("E_1", "Ana", 82.0, 70.0, 2, level = 4, weekPoints = 180, lastWeekPoints = 240, games = 12, wins = 7),
                listOf(
                    XpRankingEntry("E_2", "Bernardo Augusto", 70.0, 96.0, 3, level = 7, weekPoints = 320, lastWeekPoints = 90, games = 25, wins = 13),
                    XpRankingEntry("E_3", "Célia", level = 1, games = 1, wins = 1),
                ),
            ),
        )
        rule.onNodeWithTag("ranking-friend-E_2").assertIsDisplayed()
        rule.onNode(hasTestTag("ranking-me") and hasText("2º")).assertExists()
        rule.onNode(hasTestTag("ranking-friend-E_3") and hasText("—")).assertExists()
        shot("ranking-semana")
        rule.onNodeWithTag("ranking-podium").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("ranking-tab-performance").performScrollTo().performClick()
        rule.onNodeWithTag("ranking-podium").assertDoesNotExist()
        shot("ranking-desempenho")
        rule.onNodeWithTag("ranking-tab-wins").performClick()
        rule.onNodeWithText("13 vitórias").assertIsDisplayed()
        rule.onNodeWithText("52%").assertIsDisplayed()
        shot("ranking-vitorias")
    }

    @Test
    fun servidor_anterior_sem_nivel_e_sem_amigos() {
        open(XpRankingView(XpRankingEntry("E_1", "Ana")))
        rule.onNodeWithText("Adicione amigos pelo código, no Perfil, para comparar.").assertIsDisplayed()
        rule.onNodeWithText("Nível 1").assertDoesNotExist()
    }
}
