package com.gtranca

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.model.GameMode
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.contracts.BlockedPlayerView
import com.gtranca.online.contracts.FriendRequestView
import com.gtranca.online.contracts.FriendView
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.RecentPlayerView
import com.gtranca.online.contracts.RecentPlayersView
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.OnlineFriendsScreen
import com.gtranca.ui.online.OnlineFriendsViewModel
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy

/** §18.9 a tela Amigos (docs/telas-app.md 3.21a), com servidor falso. */
class FriendsScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings : SettingsRepository {
        override val settings = MutableStateFlow(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok")))
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
    }

    private var overview = FriendsOverview(
        received = listOf(FriendRequestView("r1", "E_9", "Maximiliano Augusto")),
        friends = listOf(FriendView("E_2", "Beto", online = true, playing = true), FriendView("E_3", "Bernardo Augusto", online = true)),
        blocked = listOf(BlockedPlayerView("E_4", "Chato")),
    )
    private var recent = listOf(
        RecentPlayerView("E_5", "Davi", lastPlayedMs = System.currentTimeMillis()),
        RecentPlayerView("E_6", "Maria das Graças", lastPlayedMs = System.currentTimeMillis() - 3 * 86_400_000L),
    )
    private val asked = mutableListOf<String>()
    private val reported = mutableListOf<String>()

    private fun open(): OnlineFriendsViewModel {
        val nothing = Proxy.newProxyInstance(LobbyApi::class.java.classLoader, arrayOf(LobbyApi::class.java)) { _, method, _ ->
            error("chamada inesperada: ${method.name}")
        } as LobbyApi
        val lobby = object : LobbyApi by nothing {
            override suspend fun friendsOverview(token: String) = overview
            override suspend fun recentPlayers(token: String) = RecentPlayersView(recent)
            override suspend fun addFriendByCode(token: String, code: String) {
                asked += code
                overview = overview.copy(sent = listOf(FriendRequestView("r2", "E_8", "Caio")))
            }
            override suspend fun blockPlayer(token: String, accountId: String) {
                recent = recent.filter { it.accountId != accountId }
                overview = overview.copy(blocked = overview.blocked + BlockedPlayerView(accountId, "Davi"))
            }
            override suspend fun reportPlayer(token: String, request: com.gtranca.online.contracts.ReportPlayerRequest) {
                reported += request.playerId
            }
            override suspend fun setListedInRecent(token: String, listed: Boolean) {
                overview = overview.copy(listedInRecent = listed)
            }
        }
        val vm = OnlineFriendsViewModel(OnlineAccount(lobby, MemorySettings()) { "Ana" })
        rule.setContent { GTrancaTheme { OnlineFriendsScreen(vm, onBack = {}, onJoined = {}, onRanking = {}, onFriend = {}) } }
        waitFor("friends-recent")
        return vm
    }

    private fun waitFor(tag: String) = rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    private fun shot(name: String, dialog: Boolean = false) {
        rule.waitForIdle()
        val node = if (dialog) rule.onNode(isDialog()) else rule.onRoot()
        File(rule.activity.getExternalFilesDir(null)!!, "$name.png").outputStream()
            .use { node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun recentes_bloqueio_e_chave_de_aparecer() {
        open()
        rule.onNodeWithText("Em partida").performScrollTo().assertIsDisplayed()
        shot("amigos-topo")
        rule.onNodeWithText("Hoje").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Há 3 dias").assertExists()
        rule.onNodeWithTag("friend-recent-block-E_5").performScrollTo().performClick()
        shot("amigos-bloquear", dialog = true)
        rule.onNodeWithTag("friend-block-confirm").performClick()
        waitFor("friend-unblock-E_5")
        rule.onNodeWithTag("friends-show-recent").performScrollTo().assertIsOn().performClick()
        rule.waitUntil(5_000) { !overview.listedInRecent }
        rule.waitForIdle()
        rule.onNodeWithTag("friends-show-recent").assertIsOff()
        rule.onNodeWithTag("friends-blocked").performScrollTo()
        shot("amigos-fim")
    }

    @Test
    fun denunciar_quem_jogou_ha_pouco_e_bloquear_junto() {
        open()
        rule.onNodeWithTag("friend-request-report-r1").assertExists()
        rule.onNodeWithTag("friend-recent-report-E_5").performScrollTo().performClick()
        waitFor("report-block")
        rule.onNodeWithTag("report-send").assertIsNotEnabled()
        rule.onNodeWithTag("report-reason-COMPORTAMENTO").performScrollTo().performClick()
        rule.onNodeWithTag("report-text").performScrollTo().performTextInput("Xingou todo mundo")
        rule.onNodeWithTag("report-block").performScrollTo().performClick()
        shot("denunciar", dialog = true)
        rule.onNodeWithTag("report-send").performClick()
        waitFor("report-sent")
        check(reported == listOf("E_5"))
        shot("denunciar-enviada", dialog = true)
        rule.onNodeWithTag("report-sent-close").performClick()
        waitFor("friend-unblock-E_5")
    }

    @Test
    fun link_pede_confirmacao() {
        val vm = open()
        rule.runOnUiThread { vm.onLink("ABC234") }
        waitFor("friend-link-dialog")
        check(asked.isEmpty())
        shot("amigos-link", dialog = true)
        rule.onNodeWithTag("friend-link-confirm").performClick()
        waitFor("friend-code-sent")
        check(asked == listOf("ABC234"))
        rule.onNodeWithTag("friend-code-sent").performScrollTo()
        shot("amigos-enviado")
    }
}
