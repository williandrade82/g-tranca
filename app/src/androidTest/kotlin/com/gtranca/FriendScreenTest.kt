package com.gtranca

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import com.gtranca.online.contracts.FriendPageView
import com.gtranca.online.contracts.TogetherView
import com.gtranca.online.contracts.XpRankingEntry
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.OnlineFriendScreen
import com.gtranca.ui.online.OnlineFriendViewModel
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** §18.11 a página do amigo (docs/telas-app.md 3.21f), com servidor falso. */
class FriendScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings : SettingsRepository {
        override val settings = MutableStateFlow(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok")))
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
    }

    private var invites = 0

    private fun open(view: FriendPageView) {
        val nothing = Proxy.newProxyInstance(LobbyApi::class.java.classLoader, arrayOf(LobbyApi::class.java)) { _, method, _ ->
            error("chamada inesperada: ${method.name}")
        } as LobbyApi
        val lobby = object : LobbyApi by nothing {
            override suspend fun friendPage(token: String, friendAccountId: String) = view
        }
        val vm = OnlineFriendViewModel(OnlineAccount(lobby, MemorySettings()) { "Ana" }, "E_2")
        rule.setContent { GTrancaTheme { OnlineFriendScreen(vm, onBack = {}, onInvite = { invites++ }) } }
        rule.waitForIdle()
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("friend-page-card")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        val dir = rule.activity.getExternalFilesDir(null)!!
        File(dir, "$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun amigo_online_com_jogos_entre_os_dois() {
        open(
            FriendPageView(
                XpRankingEntry("E_2", "Bernardo Augusto", 70.0, 96.0, 3, level = 7, weekPoints = 320, games = 25, wins = 13),
                online = true, together = TogetherView(3, 2, 5, 6, 4),
            ),
        )
        rule.onNodeWithText("Nível 7", substring = true).assertIsDisplayed()
        rule.onNode(hasText("13 (52%)")).assertExists()
        rule.onNode(hasTestTag("friend-page-versus") and hasText("Você 3 × 2 Bernardo Augusto")).assertExists()
        rule.onNode(hasTestTag("friend-page-duo") and hasText("4 vitórias em 6 jogos")).assertExists()
        shot("amigo-online")
        rule.onNodeWithTag("friend-page-invite").performScrollTo().assertIsEnabled().performClick()
        check(invites == 1)
    }

    @Test
    fun amigo_offline_sem_jogos() {
        open(FriendPageView(XpRankingEntry("E_2", "Beto", level = 1)))
        rule.onNode(hasTestTag("friend-page-versus") and hasText("Nenhum jogo ainda")).assertExists()
        rule.onNodeWithTag("friend-page-invite").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Dá para convidar quando Beto estiver online.").performScrollTo().assertIsDisplayed()
        shot("amigo-offline")
    }
}
