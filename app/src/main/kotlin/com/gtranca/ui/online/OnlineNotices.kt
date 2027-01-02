package com.gtranca.ui.online

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gtranca.R
import com.gtranca.data.SettingsRepository
import com.gtranca.online.contracts.NoticeSettings
import com.gtranca.push.PushDevice
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GPanel
import com.gtranca.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnlineNoticesUiState(
    /** Há conta aberta e o app foi gerado com o Firebase; sem isso nada aparece. */
    val visible: Boolean = false,
    /** A escolha deste aparelho; `null` = ainda não respondeu ao convite de 3.21. */
    val enabled: Boolean? = null,
    /** As chaves de cada tipo, da conta; `null` enquanto o servidor não respondeu. */
    val choices: NoticeSettings? = null,
    /** O Android não deixa o app mostrar notificações. */
    val blocked: Boolean = false,
    val busy: Boolean = false,
    val problem: OnlineProblem? = null,
)

/** Avisos no celular (§18.13; docs/telas-app.md 3.21h), em 3.21 e em Minha conta. */
class OnlineNoticesViewModel(
    private val account: OnlineAccount,
    private val settings: SettingsRepository,
    private val device: PushDevice,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineNoticesUiState())
    val uiState: StateFlow<OnlineNoticesUiState> = _uiState.asStateFlow()

    /** Relê a conta e, com os avisos ligados, renova o registro do aparelho: é por ele que o servidor sabe quem entrou hoje. */
    fun refresh() {
        if (!device.available || _uiState.value.busy) return
        viewModelScope.launch {
            val open = account.hasOpenAccount()
            val enabled = settings.settings.first().onlineNotices
            _uiState.update { it.copy(visible = open, enabled = enabled) }
            if (open && enabled == true) register().onFailure { e -> _uiState.update { it.copy(problem = e.problem()) } }
        }
    }

    /** Voltou à tela: o jogador pode ter mudado a permissão nas configurações do Android. */
    fun onSystemAllows(allowed: Boolean) = _uiState.update { it.copy(blocked = !allowed) }

    /** **Ativar avisos**, já com a resposta do Android ([allowed]). */
    fun onEnable(allowed: Boolean) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(blocked = !allowed, busy = true, problem = null) }
        viewModelScope.launch {
            if (allowed) {
                register().fold(onSuccess = { remember(true) }, onFailure = { e -> _uiState.update { it.copy(problem = e.problem()) } })
            } else {
                remember(false)
            }
            _uiState.update { it.copy(busy = false) }
        }
    }

    /** **Agora não**, ou a chave geral desligada. */
    fun onDisable() {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true, problem = null) }
        viewModelScope.launch {
            val was = _uiState.value.enabled
            remember(false) // primeiro aqui: sem rede, o app já descarta o que chegar
            if (was == true) {
                device.token()?.let { code -> attempt { account.call { api, me -> api.removeDevice(me.token, code) } } }
                device.forget()
            }
            _uiState.update { it.copy(busy = false, choices = null) }
        }
    }

    fun onChoices(choices: NoticeSettings) {
        val before = _uiState.value.choices
        if (_uiState.value.busy || before == null) return
        _uiState.update { it.copy(choices = choices, busy = true, problem = null) }
        viewModelScope.launch {
            attempt { account.call { api, me -> api.setNoticeSettings(me.token, choices) } }.fold(
                onSuccess = { saved -> _uiState.update { it.copy(choices = saved, busy = false) } },
                onFailure = { e -> _uiState.update { it.copy(choices = before, busy = false, problem = e.problem()) } },
            )
        }
    }

    private suspend fun remember(enabled: Boolean) {
        settings.setOnlineNotices(enabled)
        _uiState.update { it.copy(enabled = enabled) }
    }

    private suspend fun register(): Result<Unit> = attempt {
        val code = device.token() ?: throw com.gtranca.online.client.OnlineException(com.gtranca.online.client.OnlineErrorKind.NETWORK)
        val choices = account.call { api, me -> api.registerDevice(me.token, code) }
        _uiState.update { it.copy(choices = choices, problem = null) }
    }
}

/** Ativar pede antes a permissão do Android 13 em diante; nos outros ela já vem dada. */
@Composable
private fun rememberEnable(viewModel: OnlineNoticesViewModel): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.onEnable(allowed(context)) }
    return {
        if (Build.VERSION.SDK_INT >= 33 && !allowed(context)) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else viewModel.onEnable(allowed(context))
    }
}

private fun allowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

@Composable
private fun RefreshOnResume(viewModel: OnlineNoticesViewModel) {
    val context = LocalContext.current
    LifecycleResumeEffect(viewModel) {
        viewModel.onSystemAllows(allowed(context))
        viewModel.refresh()
        onPauseOrDispose { }
    }
}

/** 3.21: o convite para ativar, uma vez. */
@Composable
fun NoticesInvite(viewModel: OnlineNoticesViewModel) {
    RefreshOnResume(viewModel)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val enable = rememberEnable(viewModel)
    if (!state.visible || state.enabled != null) return
    GPanel(Modifier.fillMaxWidth().testTag("notices-invite")) {
        Text(stringResource(R.string.notices_invite), style = MaterialTheme.typography.titleMedium, color = GColors.White)
        Text(stringResource(R.string.notices_invite_hint), style = MaterialTheme.typography.bodyMedium, color = GColors.Steel)
        state.problem?.let { ProblemText(it, "notices-error") }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            GButton(enable, Modifier.weight(1f).heightIn(min = 48.dp).testTag("notices-enable"), enabled = !state.busy) { Text(stringResource(R.string.notices_enable)) }
            GButton(viewModel::onDisable, Modifier.weight(1f).heightIn(min = 48.dp).testTag("notices-later"), enabled = !state.busy, kind = GButtonKind.Text) {
                Text(stringResource(R.string.mp_access_not_now))
            }
        }
    }
}

/** 3.22 Minha conta: a chave geral e as de cada tipo. */
@Composable
fun NoticesSection(viewModel: OnlineNoticesViewModel) {
    RefreshOnResume(viewModel)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val enable = rememberEnable(viewModel)
    val context = LocalContext.current
    if (!state.visible) return
    val on = state.enabled == true
    GPanel(Modifier.fillMaxWidth().testTag("notices-section")) {
        Choice(R.string.notices_title, "notices-switch", on, !state.busy, R.string.notices_hint) { if (it) enable() else viewModel.onDisable() }
        if (state.blocked) {
            Text(stringResource(R.string.notices_blocked), style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne)
            GButton(
                { context.startActivity(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName)) },
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("notices-settings"), kind = GButtonKind.Secondary,
            ) { Text(stringResource(R.string.notices_open_settings)) }
        }
        val choices = state.choices
        if (on && choices != null) {
            Choice(R.string.notices_invites, "notices-invites", choices.invites, !state.busy) { viewModel.onChoices(choices.copy(invites = it)) }
            Choice(R.string.notices_requests, "notices-requests", choices.requests, !state.busy) { viewModel.onChoices(choices.copy(requests = it)) }
            Choice(R.string.notices_reminder, "notices-reminder", choices.reminder, !state.busy, R.string.notices_reminder_hint) {
                viewModel.onChoices(choices.copy(reminder = it))
            }
        }
        state.problem?.let { ProblemText(it, "notices-error") }
    }
}

@Composable
private fun Choice(label: Int, tag: String, checked: Boolean, enabled: Boolean, hint: Int? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium, color = GColors.White)
            hint?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = GColors.Steel) }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
