package com.gtranca

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isDialog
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
import com.gtranca.game.Persona
import com.gtranca.online.contracts.TermsOfUse
import com.gtranca.ui.game.SeatDetailDialog
import com.gtranca.ui.online.TermsGate
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Rule
import org.junit.Test
import java.io.File

/** §18.14 o aceite dos termos (docs/telas-app.md 3.21i) e o Denunciar do Detalhe do jogador (3.21j). */
class TermsScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private class MemorySettings(initial: Settings) : SettingsRepository {
        override val settings = MutableStateFlow(initial)
        override suspend fun setLastMode(mode: GameMode) = Unit
        override suspend fun setHandSort(id: String) = Unit
        override suspend fun setOnlineTerms(version: Int) = settings.update { it.copy(onlineTerms = version) }
    }

    private var declined = 0

    private fun open(initial: Settings, accountPasses: Boolean = false) = MemorySettings(initial).also { s ->
        rule.setContent { GTrancaTheme { TermsGate(s, onDecline = { declined++ }, accountPasses = accountPasses) { Text("Dentro") } } }
    }

    private fun shot(name: String, dialog: Boolean = false) {
        rule.waitForIdle()
        val node = if (dialog) rule.onNode(isDialog()) else rule.onRoot()
        File(rule.activity.getExternalFilesDir(null)!!, "$name.png").outputStream()
            .use { node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun so_entra_depois_de_aceitar() {
        val settings = open(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok")))
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("terms-accept")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Dentro").assertDoesNotExist()
        shot("termos")
        rule.onNodeWithTag("terms-privacy").performScrollTo().assertIsDisplayed()
        shot("termos-fim")
        rule.onNodeWithTag("terms-decline").performClick()
        rule.runOnIdle { check(declined == 1 && settings.settings.value.onlineTerms == 0) }
        rule.onNodeWithTag("terms-accept").performClick()
        rule.onNodeWithText("Dentro").assertIsDisplayed()
        check(settings.settings.value.onlineTerms == TermsOfUse.VERSION)
    }

    @Test
    fun quem_tem_conta_alcanca_a_exclusao_sem_aceitar_e_a_tela_nao_some_no_meio() {
        val settings = open(Settings(onlineGuest = OnlineGuest("E_1", "Ana", "tok")), accountPasses = true)
        rule.onNodeWithText("Dentro").assertIsDisplayed()
        rule.runOnUiThread { settings.settings.update { it.copy(onlineGuest = null) } } // conta excluida
        rule.onNodeWithText("Dentro").assertIsDisplayed()
    }

    @Test
    fun detalhe_do_jogador_sem_jogada_tem_denunciar() {
        var reported = 0
        rule.setContent { GTrancaTheme { SeatDetailDialog(Persona("Beto"), "Beto", emptyList(), onReport = { reported++ }) {} } }
        rule.onNodeWithText("Nenhuma jogada para mostrar agora.").assertIsDisplayed()
        shot("detalhe-denunciar", dialog = true)
        rule.onNodeWithTag("seat-detail-report").performClick()
        rule.runOnIdle { check(reported == 1) }
    }
}
