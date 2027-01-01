package com.gtranca

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.platform.app.InstrumentationRegistry
import com.gtranca.data.SavedConfig
import com.gtranca.data.SavedGame
import com.gtranca.data.SavedGameStore
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.startMatch
import com.gtranca.ui.home.HomeScreen
import com.gtranca.ui.home.HomeViewModel
import com.gtranca.ui.theme.GTrancaTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** Tela 3.1 (docs/telas-app.md): a ordem dos botões do Início. */
class HomeOrderScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private object Saved : SavedGameStore {
        override suspend fun load() = SavedGame(
            gameId = "g", config = SavedConfig(GameMode.DUPLAS, "dificil", 2000), gameSeed = 1,
            match = startMatch(GameMode.DUPLAS, targetScore = 2000, random = Random(1)), events = emptyList(),
        )
        override suspend fun save(game: SavedGame) = Unit
        override suspend fun clear() = Unit
    }

    /** Jogar online vem antes de tudo, mesmo com uma partida salva esperando em "Continuar". */
    @Test
    fun jogarOnlineEOPrimeiroBotao() {
        val vm = HomeViewModel(Saved)
        rule.setContent { GTrancaTheme { HomeScreen(vm, onNewGame = {}) } }
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("continue").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1_500) // entrada animada
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { bitmap ->
            File(rule.activity.getExternalFilesDir(null), "inicio.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        val online = rule.onNodeWithTag("online-play").getBoundsInRoot()
        val resume = rule.onNodeWithTag("continue").getBoundsInRoot()
        val newGame = rule.onNodeWithTag("new-game").getBoundsInRoot()
        assertTrue("$online antes de $resume", online.bottom <= resume.top)
        assertTrue("$resume antes de $newGame", resume.bottom <= newGame.top)
    }
}
