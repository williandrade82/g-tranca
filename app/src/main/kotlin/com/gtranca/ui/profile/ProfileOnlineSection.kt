package com.gtranca.ui.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gtranca.R
import com.gtranca.data.OnlineCard
import com.gtranca.ui.online.FriendLink
import com.gtranca.ui.online.QrCode
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GMessage
import com.gtranca.ui.theme.GPanel
import com.gtranca.ui.theme.MessageIllustration
import com.gtranca.ui.theme.Spacing
import kotlinx.coroutines.delay

/** Cartão do jogador (docs/telas-app.md 3.6): nível, estrelas do online e código de amigo, só com conta. */
@Composable
internal fun ProfileOnlineIdentity(online: ProfileOnlineState) {
    val card = online.card?.takeIf { online.status == ProfileOnlineStatus.ACCOUNT } ?: return
    card.level?.let { level ->
        Column(Modifier.fillMaxWidth().testTag("profile-online-level").semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(R.string.profile_online_level, level), style = MaterialTheme.typography.titleMedium)
            LinearProgressIndicator(
                progress = { if (card.levelSize > 0) card.intoLevel.toFloat() / card.levelSize else 0f },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).clearAndSetSemantics {},
                color = GColors.Gold,
                trackColor = GColors.Midnight,
                drawStopIndicator = {},
            )
            Text(
                stringResource(R.string.profile_online_level_progress, card.intoLevel, card.levelSize, level + 1),
                style = MaterialTheme.typography.bodySmall,
                color = GColors.Steel,
            )
        }
    }
    val stars = card.stars
    val spoken = if (stars == null) stringResource(R.string.profile_online_stars_none_spoken)
    else pluralStringResource(R.plurals.profile_online_stars_spoken, stars, stars)
    Text(
        stringResource(R.string.profile_online_stars, stars?.let { "★".repeat(it) } ?: "—"),
        Modifier.testTag("profile-online-stars").semantics { contentDescription = spoken },
        style = MaterialTheme.typography.titleMedium,
    )
    card.friendCode?.let { FriendCode(it) }
}

@Composable
private fun FriendCode(code: String) {
    val context = LocalContext.current
    val label = stringResource(R.string.profile_friend_code_label)
    val invite = stringResource(R.string.profile_friend_code_share, code, FriendLink.url(code))
    var copied by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_500)
            copied = false
        }
    }
    Text(label, style = MaterialTheme.typography.titleMedium)
    Text(
        code,
        Modifier.testTag("profile-friend-code"),
        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
        color = GColors.Gold,
    )
    Text(stringResource(R.string.profile_friend_code_hint), style = MaterialTheme.typography.bodySmall)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        GButton(
            onClick = {
                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, code))
                copied = true
            },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("profile-code-copy"),
            kind = GButtonKind.Secondary,
        ) { Text(stringResource(if (copied) R.string.profile_code_copied else R.string.profile_code_copy)) }
        GButton(
            onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, invite)
                context.startActivity(Intent.createChooser(send, null))
            },
            modifier = Modifier.weight(1.4f).heightIn(min = 48.dp).testTag("profile-code-share"),
            kind = GButtonKind.Secondary,
        ) { Text(stringResource(R.string.profile_code_share)) }
    }
    GButton(
        onClick = { showQr = true },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("profile-code-qr"),
        kind = GButtonKind.Secondary,
    ) { Text(stringResource(R.string.profile_code_qr)) }
    if (showQr) {
        GMessage(
            title = stringResource(R.string.profile_code_qr_title),
            text = stringResource(R.string.profile_code_qr_text),
            illustration = MessageIllustration.Info,
            confirmText = stringResource(R.string.profile_code_qr_close),
            onConfirm = { showQr = false },
            onDismissRequest = { showQr = false },
        ) { QrCode(FriendLink.url(code), stringResource(R.string.profile_code_qr_spoken, code), Modifier.widthIn(max = 220.dp).testTag("profile-code-qr-image")) }
    }
}

/** Parte 2 do Perfil (docs/telas-app.md 3.6): a conta online. [onAccount] abre a tela Conta online (3.22). */
@Composable
internal fun ProfileOnlinePanel(online: ProfileOnlineState, onAccount: () -> Unit) {
    if (online.status == ProfileOnlineStatus.LOADING) return
    GPanel(Modifier.fillMaxWidth().testTag("profile-online")) {
        when (online.status) {
            ProfileOnlineStatus.ACCOUNT -> {
                online.card?.let { AccountData(it) }
                if (online.offline) {
                    Text(
                        stringResource(if (online.card != null) R.string.profile_online_offline else R.string.profile_online_offline_empty),
                        Modifier.testTag("profile-online-offline"),
                        style = MaterialTheme.typography.bodySmall,
                        color = GColors.Gold,
                    )
                } else if (online.card == null) {
                    Text(stringResource(R.string.profile_online_loading), style = MaterialTheme.typography.bodySmall)
                }
                AccountButton(R.string.online_account_mine_title, "profile-online-manage", GButtonKind.Secondary, onAccount)
            }
            ProfileOnlineStatus.ENDED -> {
                Text(stringResource(R.string.profile_online_ended), style = MaterialTheme.typography.bodyMedium)
                AccountButton(R.string.online_account_login_button, "profile-online-login", GButtonKind.Primary, onAccount)
            }
            else -> {
                Text(stringResource(R.string.profile_online_benefits), style = MaterialTheme.typography.bodyMedium)
                AccountButton(R.string.profile_online_login, "profile-online-login", GButtonKind.Primary, onAccount)
            }
        }
    }
}

@Composable
private fun AccountData(card: OnlineCard) {
    val how = when {
        card.google && card.password -> R.string.profile_online_by_both
        card.google -> R.string.profile_online_by_google
        else -> R.string.profile_online_by_email
    }
    Text(stringResource(how), style = MaterialTheme.typography.titleMedium)
    if (card.email.isNotBlank()) {
        Text(card.email, style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(if (card.confirmed) R.string.online_account_email_confirmed else R.string.profile_online_unconfirmed),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    card.balance?.let {
        Text(stringResource(R.string.profile_online_balance, it), Modifier.testTag("profile-online-balance"), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.profile_online_balance_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AccountButton(text: Int, tag: String, kind: GButtonKind, onClick: () -> Unit) {
    GButton(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag), kind = kind) {
        Text(stringResource(text), style = MaterialTheme.typography.titleMedium)
    }
}
