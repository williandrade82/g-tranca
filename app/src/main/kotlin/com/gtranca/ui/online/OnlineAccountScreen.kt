package com.gtranca.ui.online

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GPanel
import com.gtranca.ui.theme.Spacing

/** 3.22 Conta online: texto do que deu errado (§18.1). */
@StringRes
private fun OnlineAccountProblem.textRes(): Int = when (this) {
    OnlineAccountProblem.INVALID_CREDENTIALS -> R.string.online_account_problem_invalid_credentials
    OnlineAccountProblem.EMAIL_ALREADY_REGISTERED -> R.string.online_account_problem_email_registered
    OnlineAccountProblem.WALLET_PENDING -> R.string.online_account_problem_wallet_pending
    OnlineAccountProblem.LOGIN_LOCKED -> R.string.online_problem_login_locked
    OnlineAccountProblem.ACCOUNT_BLOCKED -> R.string.online_problem_account_blocked
    OnlineAccountProblem.INVALID_REQUEST -> R.string.online_account_problem_invalid_request
    OnlineAccountProblem.INVALID_CODE -> R.string.online_account_problem_code
    OnlineAccountProblem.WRONG_CURRENT_PASSWORD -> R.string.online_account_problem_current_password
    OnlineAccountProblem.TOO_MANY_REQUESTS -> R.string.online_account_problem_too_many
    OnlineAccountProblem.CODE_UNAVAILABLE -> R.string.online_account_problem_code_unavailable
    OnlineAccountProblem.SESSION_ENDED -> R.string.online_session_ended_title
    OnlineAccountProblem.NETWORK -> R.string.online_problem_network
    OnlineAccountProblem.MAINTENANCE -> R.string.online_problem_maintenance
    OnlineAccountProblem.UNEXPECTED -> R.string.online_problem_unexpected
}

@StringRes
private fun OnlineAccountNotice.textRes(): Int = when (this) {
    OnlineAccountNotice.EMAIL_CONFIRMED -> R.string.online_account_notice_confirmed
    OnlineAccountNotice.PASSWORD_CHANGED -> R.string.online_account_notice_changed
    OnlineAccountNotice.PASSWORD_RESET -> R.string.online_account_notice_reset
}

/**
 * Conta online por e-mail e senha (docs/telas-app.md 3.22, §18.1): entrar, criar conta e recuperar a senha; com a conta
 * aberta, confirmar o e-mail e trocar a senha.
 */
@Composable
fun OnlineAccountScreen(
    viewModel: OnlineAccountViewModel,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.done) {
        if (state.done) {
            viewModel.onDoneHandled()
            onDone()
        }
    }
    // Fecha o teclado ao mandar, e leva a tela até o aviso: senão ele fica escondido atrás do teclado.
    val focus = LocalFocusManager.current
    LaunchedEffect(state.busy) { if (state.busy) focus.clearFocus() }
    val back = { if (!viewModel.onBack()) onBack() }
    BackHandler(onBack = back)
    val title = when (state.step) {
        OnlineAccountStep.SIGN_IN -> R.string.online_account_title
        OnlineAccountStep.FORGOT -> R.string.online_account_forgot_title
        OnlineAccountStep.MANAGE -> R.string.online_account_mine_title
        OnlineAccountStep.CHANGE_PASSWORD -> R.string.online_account_change_password
    }
    TableFrame(
        stringResource(title),
        "online-account",
        bottom = { BottomButton(stringResource(R.string.back), "online-account-back", GButtonKind.Secondary, enabled = !state.busy, onClick = back) },
        online = true,
    ) {
        if (!state.ready) {
            Busy()
            return@TableFrame
        }
        state.notice?.let { Message(it.textRes(), "online-account-notice", GColors.Gold) }
        GPanel(Modifier.fillMaxWidth()) {
            when (state.step) {
                OnlineAccountStep.SIGN_IN -> SignIn(state, viewModel)
                OnlineAccountStep.FORGOT -> Forgot(state, viewModel)
                OnlineAccountStep.MANAGE -> Manage(state, viewModel)
                OnlineAccountStep.CHANGE_PASSWORD -> ChangePassword(state, viewModel)
            }
        }
        if (state.busy) Busy()
        state.problem?.let { Message(it.textRes(), "online-account-error", GColors.Ruby) }
        if (state.step == OnlineAccountStep.SIGN_IN && state.hasAccount) {
            SignOutLink(enabled = !state.busy, onSignOut = viewModel::onSignOut, modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun ColumnScope.SignIn(state: OnlineAccountUiState, viewModel: OnlineAccountViewModel) {
    var visible by remember { mutableStateOf(false) }
    Hint(stringResource(R.string.online_account_offline_hint))
    EmailField(state, viewModel)
    PasswordField(state.password, viewModel::onPassword, R.string.online_account_password, "online-account-password", visible, !state.busy, hint = true)
    ShowPassword(visible) { visible = !visible }
    MainButton(R.string.online_account_login_button, "online-account-login", state.canSubmit, onClick = viewModel::onLogin)
    MainButton(R.string.online_account_signup_button, "online-account-signup", state.canSubmit, GButtonKind.Secondary, viewModel::onSignup)
    AccountLink(
        stringResource(R.string.online_account_forgot_password), "online-account-forgot",
        Modifier.align(Alignment.CenterHorizontally), enabled = !state.busy, onClick = viewModel::onForgot,
    )
}

@Composable
private fun ColumnScope.Forgot(state: OnlineAccountUiState, viewModel: OnlineAccountViewModel) {
    var visible by remember { mutableStateOf(false) }
    Hint(
        if (state.codeSent) stringResource(R.string.online_account_code_sent_forgot, AccountLimits.CODE_TTL_MINUTES)
        else stringResource(R.string.online_account_forgot_hint),
    )
    // Com o código pedido, o e-mail fica travado: o código é daquela conta. Voltar recomeça.
    EmailField(state, viewModel, enabled = !state.codeSent)
    if (!state.codeSent) {
        val label = if (state.resendWait > 0) stringResource(R.string.online_account_resend_wait, state.resendWait) else stringResource(R.string.online_account_send_code)
        MainButton(label, "online-account-send-code", state.canSendCode, onClick = viewModel::onSendCode)
        return
    }
    CodeField(state, viewModel)
    PasswordField(state.newPassword, viewModel::onNewPassword, R.string.online_account_new_password, "online-account-new-password", visible, !state.busy, hint = true)
    ShowPassword(visible) { visible = !visible }
    MainButton(R.string.online_account_save_password, "online-account-reset", state.canReset, onClick = viewModel::onReset)
    ResendLink(state, viewModel)
}

@Composable
private fun ColumnScope.Manage(state: OnlineAccountUiState, viewModel: OnlineAccountViewModel) {
    if (state.email.isNotEmpty()) {
        Text(state.email, Modifier.testTag("online-account-current-email"), style = MaterialTheme.typography.titleMedium, color = GColors.Gold)
    }
    when (state.emailConfirmed) {
        true -> Hint(stringResource(R.string.online_account_email_confirmed))
        false -> {
            Hint(
                if (state.codeSent) stringResource(R.string.online_account_code_sent_confirm, AccountLimits.CODE_TTL_MINUTES)
                else stringResource(R.string.online_account_email_unconfirmed),
            )
            if (state.codeSent) {
                CodeField(state, viewModel)
                MainButton(R.string.online_account_confirm_code, "online-account-confirm-code", state.canConfirm, onClick = viewModel::onConfirmEmail)
                ResendLink(state, viewModel)
            } else {
                val label = if (state.resendWait > 0) stringResource(R.string.online_account_resend_wait, state.resendWait) else stringResource(R.string.online_account_confirm_email)
                MainButton(label, "online-account-confirm-email", !state.busy && state.resendWait == 0, onClick = viewModel::onSendCode)
            }
        }
        null -> if (state.problem != null && !state.busy) {
            MainButton(R.string.online_retry, "online-account-retry", true, onClick = viewModel::onRetry)
        } else if (!state.busy) {
            Busy()
        }
    }
    MainButton(R.string.online_account_change_password, "online-account-change-password", !state.busy, GButtonKind.Secondary, viewModel::onChangePassword)
}

@Composable
private fun ColumnScope.ChangePassword(state: OnlineAccountUiState, viewModel: OnlineAccountViewModel) {
    var visible by remember { mutableStateOf(false) }
    Hint(stringResource(R.string.online_account_others_out))
    PasswordField(state.password, viewModel::onPassword, R.string.online_account_current_password, "online-account-current-password", visible, !state.busy)
    PasswordField(state.newPassword, viewModel::onNewPassword, R.string.online_account_new_password, "online-account-new-password", visible, !state.busy, hint = true)
    ShowPassword(visible) { visible = !visible }
    MainButton(R.string.online_account_save_password, "online-account-save-password", state.canChangePassword, onClick = viewModel::onSavePassword)
}

// ---------- peças ----------

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = GColors.Champagne)

@Composable
private fun Message(@StringRes text: Int, tag: String, color: androidx.compose.ui.graphics.Color) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(text) { requester.bringIntoView() }
    Text(
        stringResource(text),
        Modifier.fillMaxWidth().bringIntoViewRequester(requester).testTag(tag),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Bold,
        color = color,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun Busy() {
    Box(Modifier.fillMaxWidth().padding(Spacing.md), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = GColors.Gold) }
}

@Composable
private fun EmailField(state: OnlineAccountUiState, viewModel: OnlineAccountViewModel, enabled: Boolean = true) {
    OutlinedTextField(
        value = state.email,
        onValueChange = viewModel::onEmail,
        label = { Text(stringResource(R.string.online_account_email)) },
        singleLine = true,
        enabled = enabled && !state.busy,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth().testTag("online-account-email"),
    )
}

@Composable
private fun PasswordField(
    value: String,
    onValue: (String) -> Unit,
    @StringRes label: Int,
    tag: String,
    visible: Boolean,
    enabled: Boolean,
    hint: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(stringResource(label)) },
        supportingText = if (hint) ({ Text(stringResource(R.string.online_account_password_hint, AccountLimits.MIN_PASSWORD)) }) else null,
        singleLine = true,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

@Composable
private fun CodeField(state: OnlineAccountUiState, viewModel: OnlineAccountViewModel) {
    OutlinedTextField(
        value = state.code,
        onValueChange = viewModel::onCode,
        label = { Text(stringResource(R.string.online_account_code, AccountLimits.CODE_DIGITS)) },
        singleLine = true,
        enabled = !state.busy,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().testTag("online-account-code"),
    )
}

@Composable
private fun ShowPassword(visible: Boolean, onClick: () -> Unit) = AccountLink(
    stringResource(if (visible) R.string.online_account_hide_password else R.string.online_account_show_password),
    "online-account-show-password", onClick = onClick,
)

@Composable
private fun ColumnScope.ResendLink(state: OnlineAccountUiState, viewModel: OnlineAccountViewModel) = AccountLink(
    if (state.resendWait > 0) stringResource(R.string.online_account_resend_wait, state.resendWait) else stringResource(R.string.online_account_resend),
    "online-account-resend",
    Modifier.align(Alignment.CenterHorizontally),
    enabled = !state.busy && state.resendWait == 0,
    onClick = viewModel::onSendCode,
)

@Composable
private fun MainButton(@StringRes text: Int, tag: String, enabled: Boolean, kind: GButtonKind = GButtonKind.Primary, onClick: () -> Unit) =
    MainButton(stringResource(text), tag, enabled, kind, onClick)

@Composable
private fun MainButton(text: String, tag: String, enabled: Boolean, kind: GButtonKind = GButtonKind.Primary, onClick: () -> Unit) {
    GButton(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag), enabled = enabled, kind = kind) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

/** Link discreto da conta (3.21 e 3.22), com área de toque de 48 dp. */
@Composable
internal fun AccountLink(text: String, tag: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text,
        modifier
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .wrapContentHeight()
            .testTag(tag),
        style = MaterialTheme.typography.bodyMedium,
        color = if (enabled) GColors.Champagne else GColors.Steel,
        textDecoration = if (enabled) TextDecoration.Underline else null,
    )
}
