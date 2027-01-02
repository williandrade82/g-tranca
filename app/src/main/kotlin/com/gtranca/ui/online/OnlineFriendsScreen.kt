package com.gtranca.ui.online

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Switch
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.game.Persona
import com.gtranca.online.contracts.FriendRequestView
import com.gtranca.online.contracts.FriendView
import com.gtranca.online.contracts.RecentPlayerView
import com.gtranca.online.contracts.TableInviteView
import com.gtranca.ui.persona.PersonaAvatar
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GMessage
import com.gtranca.ui.theme.GPanel
import com.gtranca.ui.theme.GSubPanel
import com.gtranca.ui.theme.MessageIllustration
import com.gtranca.ui.theme.MessageTone
import com.gtranca.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Amigos e presença (docs/telas-app.md 3.21a, §18.9): código de amigo, pedidos, amigos (com presença) e convites de
 * mesa pendentes. Só acessível com conta por e-mail (a tela não abre para convidado, docs/telas-app.md 3.21).
 */
@Composable
fun OnlineFriendsScreen(
    viewModel: OnlineFriendsViewModel,
    onBack: () -> Unit,
    /** Entrou numa mesa por um convite de amigo (§18.9): abre a sala. */
    onJoined: (String) -> Unit,
    /** Abre o Ranking entre amigos (3.21b, Fase 5 `docs/plano-xp.md`), pelo nível do SERVIDOR. */
    onRanking: () -> Unit,
    /** Abre a página de um amigo (3.21f). */
    onFriend: (String) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    LaunchedEffect(state.joinedTableId) {
        state.joinedTableId?.let {
            viewModel.onJoinedHandled()
            onJoined(it)
        }
    }
    TableFrame(
        stringResource(R.string.online_friends),
        "online-friends-screen",
        bottom = {
            BottomButton(stringResource(R.string.back), "friends-back", GButtonKind.Secondary, weight = 0.8f, onClick = onBack)
            BottomButton(stringResource(R.string.friends_ranking_button), "friends-ranking", GButtonKind.Primary, weight = 1.2f, onClick = onRanking)
        },
        online = true,
    ) {
        GPanel(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = state.codeInput,
                onValueChange = viewModel::onCodeChange,
                label = { Text(stringResource(R.string.friend_code_input_label)) },
                singleLine = true,
                enabled = !state.adding,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().testTag("friend-code-input"),
            )
            GButton(
                viewModel::onAddFriend,
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("friend-code-add"),
                enabled = !state.adding && state.codeInput.isNotBlank(),
                kind = GButtonKind.Secondary,
            ) { Text(stringResource(R.string.friend_code_add)) }
            state.addError?.let { problem ->
                Text(
                    stringResource(if (problem == OnlineProblem.INVALID_REQUEST) R.string.friend_code_invalid else problem.textRes()),
                    Modifier.fillMaxWidth().testTag("friend-code-error"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = GColors.Ruby,
                )
            }
            state.added?.let { added ->
                Text(
                    stringResource(
                        when (added) {
                            FriendAdded.SENT -> R.string.friend_added_sent
                            FriendAdded.FRIENDS -> R.string.friend_added_friends
                            FriendAdded.NOTHING_NEW -> R.string.friend_added_nothing_new
                        },
                    ),
                    Modifier.fillMaxWidth().testTag("friend-code-sent"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = GColors.Emerald,
                )
            }
        }
        state.problem?.let { ProblemText(it, "online-friends-error") }
        val overview = state.overview
        when {
            overview == null -> Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GColors.Gold)
            }
            overview.received.isEmpty() && overview.sent.isEmpty() && overview.friends.isEmpty() && overview.invites.isEmpty() ->
                Text(stringResource(R.string.friends_empty_hint), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = GColors.Steel)
            else -> {
                if (overview.received.isNotEmpty()) {
                    GSubPanel(Modifier.fillMaxWidth().testTag("friends-received")) {
                        Text(stringResource(R.string.friends_received_title), style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
                        overview.received.forEach { req ->
                            ReceivedRequestRow(req, state.busyId == req.id, viewModel::onAcceptRequest, viewModel::onRejectRequest, { viewModel.report.open(req.accountId, req.name) }) { viewModel.onAskBlock(req.accountId, req.name) }
                        }
                    }
                }
                if (overview.sent.isNotEmpty()) {
                    GSubPanel(Modifier.fillMaxWidth().testTag("friends-sent")) {
                        Text(stringResource(R.string.friends_sent_title), style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
                        overview.sent.forEach { req -> SentRequestRow(req) }
                    }
                }
                if (overview.friends.isNotEmpty() || overview.invites.isNotEmpty()) {
                    GSubPanel(Modifier.fillMaxWidth().testTag("friends-list")) {
                        Text(stringResource(R.string.online_friends), style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
                        // §18.9: convites de mesa pendentes, destacados no TOPO da lista de amigos.
                        overview.invites.forEach { invite -> InviteRow(invite, state.busyId == invite.id, viewModel::onJoinInvite) }
                        overview.friends.forEach { friend ->
                            FriendRow(friend, photos[friend.accountId], state.busyId == friend.accountId, onOpen = { onFriend(friend.accountId) }, onRemove = { viewModel.onAskRemove(friend.accountId) })
                        }
                    }
                }
            }
        }
        if (state.recent.isNotEmpty()) {
            GSubPanel(Modifier.fillMaxWidth().testTag("friends-recent")) {
                Text(stringResource(R.string.friends_recent_title), style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
                state.recent.forEach { p ->
                    RecentRow(p, photos[p.accountId], state.busyId == p.accountId, { viewModel.onAddRecent(p.accountId) }, { viewModel.report.open(p.accountId, p.name) }) { viewModel.onAskBlock(p.accountId, p.name) }
                }
            }
        }
        if (overview != null) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("friends-show-recent")
                    .toggleable(overview.listedInRecent, enabled = state.busyId == null, role = Role.Switch, onValueChange = viewModel::onListedInRecent),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.friends_listed), style = MaterialTheme.typography.titleMedium, color = GColors.White)
                    Text(stringResource(R.string.friends_listed_hint), style = MaterialTheme.typography.bodySmall, color = GColors.Steel)
                }
                Switch(checked = overview.listedInRecent, onCheckedChange = null)
            }
            if (overview.blocked.isNotEmpty()) {
                GSubPanel(Modifier.fillMaxWidth().testTag("friends-blocked")) {
                    Text(stringResource(R.string.friends_blocked_title), style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
                    overview.blocked.forEach { p ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = GColors.White)
                            SmallAction(R.string.friend_unblock, "friend-unblock-${p.accountId}", state.busyId == null) { viewModel.onUnblock(p.accountId) }
                        }
                    }
                }
            }
        }
    }
    ReportDialog(viewModel.report)
    state.confirmBlock?.let { BlockDialog(it.name, viewModel::onConfirmBlock, viewModel::onDismissBlock) }
    state.linkCode?.let { code ->
        GMessage(
            modifier = Modifier.testTag("friend-link-dialog"),
            title = stringResource(R.string.friend_link_title),
            text = stringResource(R.string.friend_link_text, code),
            illustration = MessageIllustration.Question,
            confirmText = stringResource(R.string.friend_link_confirm),
            confirmTag = "friend-link-confirm",
            onConfirm = viewModel::onLinkConfirm,
            dismissText = stringResource(R.string.mp_access_not_now),
            onDismissRequest = viewModel::onLinkDismiss,
        )
    }
    state.confirmRemove?.let { id ->
        val name = state.overview?.friends?.firstOrNull { it.accountId == id }?.name.orEmpty()
        GMessage(
            modifier = Modifier.testTag("friend-remove-confirm"),
            title = stringResource(R.string.friend_remove_confirm_title, name),
            illustration = MessageIllustration.Exit,
            tone = MessageTone.Danger,
            confirmText = stringResource(R.string.friend_remove),
            onConfirm = viewModel::onConfirmRemove,
            confirmTag = "friend-remove-$id",
            dismissText = stringResource(R.string.cancel),
            onDismiss = viewModel::onDismissRemove,
            onDismissRequest = viewModel::onDismissRemove,
        )
    }
}

@Composable
private fun ReceivedRequestRow(req: FriendRequestView, busy: Boolean, onAccept: (String) -> Unit, onReject: (String) -> Unit, onReport: () -> Unit, onBlock: () -> Unit) = Column(Modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(req.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = GColors.White)
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), color = GColors.Gold, strokeWidth = 2.dp)
        } else {
            GButton({ onAccept(req.id) }, Modifier.heightIn(min = 44.dp).testTag("friend-request-accept-${req.id}"), kind = GButtonKind.Secondary) {
                Text(stringResource(R.string.friend_accept), style = MaterialTheme.typography.labelLarge)
            }
            GButton({ onReject(req.id) }, Modifier.heightIn(min = 44.dp).testTag("friend-request-reject-${req.id}"), kind = GButtonKind.Text) {
                Text(stringResource(R.string.friend_reject), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (!busy) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SmallAction(R.string.friend_block, "friend-request-block-${req.id}", onClick = onBlock)
            SmallAction(R.string.report_action, "friend-request-report-${req.id}", onClick = onReport)
        }
    }
}

@Composable
private fun SmallAction(label: Int, tag: String, enabled: Boolean = true, onClick: () -> Unit) =
    GButton(onClick, Modifier.heightIn(min = 44.dp).testTag(tag), enabled = enabled, kind = GButtonKind.Text) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
    }

/** §18.9 "Jogou com você há pouco". */
@Composable
private fun RecentRow(
    player: RecentPlayerView, photoBytes: ByteArray?, busy: Boolean, onAdd: () -> Unit, onReport: () -> Unit, onBlock: () -> Unit,
) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        PersonaAvatar(Persona(player.name, color = player.accountId.hashCode().mod(Persona.COLORS), photoBytes = photoBytes), 40.dp)
        Column(Modifier.weight(1f)) {
            Text(player.name, style = MaterialTheme.typography.bodyLarge, color = GColors.White)
            val days = daysAgo(player.lastPlayedMs, System.currentTimeMillis())
            Text(
                when (days) {
                    0 -> stringResource(R.string.friends_recent_today)
                    1 -> stringResource(R.string.friends_recent_yesterday)
                    else -> pluralStringResource(R.plurals.friends_recent_days, days, days)
                },
                style = MaterialTheme.typography.bodySmall,
                color = GColors.Steel,
            )
        }
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = GColors.Gold, strokeWidth = 2.dp)
    }
    if (!busy) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            GButton(onAdd, Modifier.heightIn(min = 44.dp).testTag("friend-recent-add-${player.accountId}"), kind = GButtonKind.Secondary) {
                Text(stringResource(R.string.friend_code_add), style = MaterialTheme.typography.labelLarge)
            }
            SmallAction(R.string.friend_block, "friend-recent-block-${player.accountId}", onClick = onBlock)
            SmallAction(R.string.report_action, "friend-recent-report-${player.accountId}", onClick = onReport)
        }
    }
}

/** Dias de calendário, no fuso do aparelho, entre [thenMs] e [nowMs]; relógio atrasado conta como hoje. */
internal fun daysAgo(thenMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    return ChronoUnit.DAYS.between(day(thenMs), day(nowMs)).toInt().coerceAtLeast(0)
}

/** Confirmação de **Bloquear** (3.21a e 3.21f, §18.9). */
@Composable
internal fun BlockDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) = GMessage(
    modifier = Modifier.testTag("friend-block-dialog"),
    title = stringResource(R.string.friend_block_title, name),
    text = stringResource(R.string.friend_block_text),
    illustration = MessageIllustration.Warning,
    tone = MessageTone.Danger,
    confirmText = stringResource(R.string.friend_block),
    confirmTag = "friend-block-confirm",
    onConfirm = onConfirm,
    dismissText = stringResource(R.string.cancel),
    onDismissRequest = onDismiss,
)

@Composable
private fun SentRequestRow(req: FriendRequestView) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(req.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = GColors.White)
        Text(stringResource(R.string.friends_sent_pending), style = MaterialTheme.typography.labelLarge, color = GColors.Steel)
    }
}

@Composable
private fun InviteRow(invite: TableInviteView, busy: Boolean, onJoin: (String) -> Unit) {
    GSubPanel(Modifier.fillMaxWidth().testTag("friend-invite-${invite.id}")) {
        Text(
            stringResource(R.string.friend_invite_text, invite.fromName, invite.tableName.ifBlank { invite.tableId }),
            style = MaterialTheme.typography.bodyLarge,
            color = GColors.Gold,
            fontWeight = FontWeight.Bold,
        )
        if (busy) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), color = GColors.Gold, strokeWidth = 2.dp)
            }
        } else {
            GButton({ onJoin(invite.id) }, Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("friend-invite-join-${invite.id}")) {
                Text(stringResource(R.string.friend_invite_join), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

@Composable
private fun FriendRow(friend: FriendView, photoBytes: ByteArray?, busy: Boolean, onOpen: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().testTag("friend-online-${friend.accountId}")
            .clickable(onClickLabel = stringResource(R.string.friend_page_open, friend.name), onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Box {
            PersonaAvatar(Persona(friend.name, color = friend.accountId.hashCode().mod(Persona.COLORS), photoBytes = photoBytes), 40.dp)
            if (friend.online) {
                Box(
                    Modifier.size(14.dp).align(Alignment.BottomEnd).testTag("friend-online-dot-${friend.accountId}")
                        .background(GColors.Midnight, CircleShape)
                        .padding(2.dp)
                        .background(GColors.Emerald, CircleShape),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(friend.name, style = MaterialTheme.typography.bodyLarge, color = GColors.White)
            if (friend.playing) Text(stringResource(R.string.friend_playing), style = MaterialTheme.typography.bodySmall, color = GColors.Gold)
        }
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), color = GColors.Gold, strokeWidth = 2.dp)
        } else {
            GButton(onRemove, Modifier.heightIn(min = 44.dp).testTag("friend-remove-${friend.accountId}"), kind = GButtonKind.Text) {
                Text(stringResource(R.string.friend_remove), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
