package com.gtranca.ui.online

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.data.OnlineDefaults
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.TermsOfUse
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GPanel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** §18.14 o jogador aceitou a versão atual dos termos neste aparelho. */
val Settings.termsAccepted: Boolean get() = onlineTerms >= TermsOfUse.VERSION

/** §18.14 sem o aceite, o app não cria convidado nem manda nome e foto; quem já tem conta ainda vê e exclui o que é seu. */
val Settings.onlineAllowed: Boolean get() = termsAccepted || onlineGuest?.let { AccountLimits.isAccountId(it.id) } == true

/** [Settings] ouvidas; `null` enquanto carregam. */
@Composable
internal fun rememberSettings(repository: SettingsRepository): Settings? {
    val settings by remember(repository) { repository.settings.catch { emit(Settings()) } }.collectAsStateWithLifecycle(null)
    return settings
}

/**
 * §18.14 o aceite dos termos (docs/telas-app.md 3.21i) antes de uma tela online: [content], com o ViewModel dela, só existe
 * depois. [accountPasses]: em 3.22 quem já tem conta passa, para poder sair dela ou excluí-la sem aceitar nada.
 */
@Composable
internal fun TermsGate(repository: SettingsRepository, onDecline: () -> Unit, accountPasses: Boolean = false, content: @Composable () -> Unit) {
    // Depois de passar, a tela fica: excluir a conta em 3.22 não pode trazer os termos de volta no meio.
    var passed by rememberSaveable { mutableStateOf(false) }
    val settings = rememberSettings(repository)
    val allowed = settings != null && if (accountPasses) settings.onlineAllowed else settings.termsAccepted
    LaunchedEffect(allowed) { if (allowed) passed = true }
    when {
        passed || allowed -> content()
        settings != null -> {
            val scope = rememberCoroutineScope()
            TermsScreen(onAccept = { scope.launch { repository.setOnlineTerms(TermsOfUse.VERSION) } }, onDecline = onDecline)
        }
    }
}

@Composable
fun TermsScreen(onAccept: () -> Unit, onDecline: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    TableFrame(
        stringResource(R.string.terms_title),
        "terms-screen",
        bottom = {
            BottomButton(stringResource(R.string.mp_access_not_now), "terms-decline", GButtonKind.Secondary, weight = 0.8f, onClick = onDecline)
            BottomButton(stringResource(R.string.terms_accept), "terms-accept", GButtonKind.Primary, weight = 1.2f, onClick = onAccept)
        },
        online = true,
    ) {
        GPanel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.terms_intro), style = MaterialTheme.typography.bodyLarge, color = GColors.White)
            listOf(R.string.terms_rule_respect, R.string.terms_rule_profile, R.string.terms_rule_play, R.string.terms_rule_report).forEach {
                Text("•  " + stringResource(it), style = MaterialTheme.typography.bodyLarge, color = GColors.White)
            }
            Text(stringResource(R.string.terms_consequence), style = MaterialTheme.typography.bodyLarge, color = GColors.Champagne)
            Text(stringResource(R.string.terms_age), style = MaterialTheme.typography.bodyMedium, color = GColors.Steel)
        }
        listOf(
            Triple(R.string.terms_open, "terms-open", OnlineDefaults.TERMS_URL),
            Triple(R.string.terms_privacy, "terms-privacy", OnlineDefaults.PRIVACY_URL),
        ).forEach { (label, tag, url) ->
            // Aparelho sem navegador: o link não abre, mas a tela não pode cair.
            GButton({ runCatching { uriHandler.openUri(url) } }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag), kind = GButtonKind.Text) {
                Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
