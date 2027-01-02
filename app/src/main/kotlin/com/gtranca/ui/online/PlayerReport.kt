package com.gtranca.ui.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ReportLimits
import com.gtranca.online.contracts.ReportPlayerRequest
import com.gtranca.online.contracts.ReportReason
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GDialog
import com.gtranca.ui.theme.GMessage
import com.gtranca.ui.theme.MessageIllustration
import com.gtranca.ui.theme.Spacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlayerReportState(
    val playerId: String,
    val name: String,
    /** §18.9 só entre duas contas, e nunca no meio de uma partida. */
    val canBlock: Boolean = false,
    val reason: ReportReason? = null,
    val text: String = "",
    val block: Boolean = false,
    val sending: Boolean = false,
    val sent: Boolean = false,
    val problem: OnlineProblem? = null,
)

/** §18.14 a denúncia em andamento (docs/telas-app.md 3.21j), igual em todas as telas que a abrem. */
class PlayerReport(
    private val account: OnlineAccount,
    private val scope: CoroutineScope,
    /** O jogador também foi bloqueado e o aviso de enviada foi fechado. */
    private val onBlocked: () -> Unit = {},
) {
    private val _state = MutableStateFlow<PlayerReportState?>(null)

    /** `null` = fechada. */
    val state: StateFlow<PlayerReportState?> = _state.asStateFlow()

    fun open(playerId: String, name: String, offerBlock: Boolean = true) {
        _state.value = PlayerReportState(playerId, name)
        if (offerBlock && AccountLimits.isAccountId(playerId)) scope.launch {
            if (account.hasAccount()) edit { if (it.playerId == playerId) it.copy(canBlock = true) else it }
        }
    }

    fun onReason(reason: ReportReason) = edit { it.copy(reason = reason, problem = null) }
    fun onText(text: String) = edit { it.copy(text = text.take(ReportLimits.MAX_TEXT)) }
    fun onBlock(block: Boolean) = edit { it.copy(block = block) }

    fun onDismiss() {
        val s = _state.value ?: return
        if (s.sending) return
        _state.value = null
        if (s.sent && s.block) onBlocked()
    }

    fun onSend() {
        val s = _state.value ?: return
        val reason = s.reason ?: return
        if (s.sending || s.sent) return
        edit { it.copy(sending = true, problem = null) }
        scope.launch {
            attempt {
                // Se o bloqueio falhar, tentar de novo repete as duas coisas: nenhuma se duplica no servidor.
                account.call { api, me -> api.reportPlayer(me.token, ReportPlayerRequest(s.playerId, reason, s.text.trim())) }
                if (s.block) account.call { api, me -> api.blockPlayer(me.token, s.playerId) }
            }.fold(
                onSuccess = { edit { it.copy(sending = false, sent = true) } },
                onFailure = { e ->
                    val problem = when (val p = e.problem()) {
                        OnlineProblem.NOT_HOST -> OnlineProblem.REPORT_NOT_MET
                        OnlineProblem.RATE_LIMIT -> OnlineProblem.REPORT_TOO_MANY
                        else -> p
                    }
                    edit { it.copy(sending = false, problem = problem) }
                },
            )
        }
    }

    private fun edit(block: (PlayerReportState) -> PlayerReportState) = _state.update { it?.let(block) }
}

private fun ReportReason.labelRes() = when (this) {
    ReportReason.NOME -> R.string.report_reason_name
    ReportReason.FOTO -> R.string.report_reason_photo
    ReportReason.COMPORTAMENTO -> R.string.report_reason_behavior
    ReportReason.OUTRO -> R.string.report_reason_other
}

/** O modal de [report], quando aberto. */
@Composable
fun ReportDialog(report: PlayerReport) {
    val state by report.state.collectAsStateWithLifecycle()
    val s = state ?: return
    if (s.sent) {
        GMessage(
            modifier = Modifier.testTag("report-sent"),
            title = stringResource(R.string.report_sent_title),
            text = stringResource(if (s.block) R.string.report_sent_blocked else R.string.report_sent_text, s.name),
            illustration = MessageIllustration.Info,
            confirmText = stringResource(R.string.close),
            confirmTag = "report-sent-close",
            onConfirm = report::onDismiss,
            onDismissRequest = report::onDismiss,
        )
        return
    }
    GDialog(
        modifier = Modifier.testTag("report-dialog"),
        onDismissRequest = report::onDismiss,
        title = { Text(stringResource(R.string.report_title, s.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(stringResource(R.string.report_hint), style = MaterialTheme.typography.bodyMedium)
                Column(Modifier.selectableGroup()) {
                    ReportReason.entries.forEach { reason ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("report-reason-${reason.name}")
                                .selectable(s.reason == reason, enabled = !s.sending, role = Role.RadioButton) { report.onReason(reason) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        ) {
                            RadioButton(selected = s.reason == reason, onClick = null)
                            Text(stringResource(reason.labelRes()), style = MaterialTheme.typography.bodyLarge, color = GColors.White)
                        }
                    }
                }
                OutlinedTextField(
                    value = s.text,
                    onValueChange = report::onText,
                    label = { Text(stringResource(R.string.report_text_label)) },
                    enabled = !s.sending,
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().testTag("report-text"),
                )
                if (s.canBlock) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("report-block")
                            .toggleable(s.block, enabled = !s.sending, role = Role.Switch, onValueChange = report::onBlock),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text(stringResource(R.string.report_block_too), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = GColors.White)
                        Switch(checked = s.block, onCheckedChange = null)
                    }
                }
                s.problem?.let { ProblemText(it, "report-error") }
            }
        },
        confirmButton = {
            GButton(report::onSend, Modifier.heightIn(min = 48.dp).testTag("report-send"), enabled = s.reason != null && !s.sending) {
                Text(stringResource(if (s.sending) R.string.report_sending else R.string.report_send))
            }
        },
        dismissButton = {
            GButton(report::onDismiss, Modifier.heightIn(min = 48.dp).testTag("report-cancel"), enabled = !s.sending, kind = GButtonKind.Text) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
