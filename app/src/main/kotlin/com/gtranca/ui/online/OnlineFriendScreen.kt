package com.gtranca.ui.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.game.Persona
import com.gtranca.online.contracts.FriendPageView
import com.gtranca.ui.persona.PersonaAvatar
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GSubPanel
import com.gtranca.ui.theme.Spacing

/** Página do amigo (docs/telas-app.md 3.21f, §18.11). [onInvite] leva a Criar mesa, já com o convite para ele. */
@Composable
fun OnlineFriendScreen(viewModel: OnlineFriendViewModel, onBack: () -> Unit, onInvite: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    LaunchedEffect(state.gone) { if (state.gone) onBack() }
    val page = state.page
    TableFrame(
        stringResource(R.string.friend_page_title),
        "online-friend-screen",
        bottom = { BottomButton(stringResource(R.string.back), "friend-page-back", GButtonKind.Secondary, onClick = onBack) },
        online = true,
    ) {
        state.problem?.let { ProblemText(it, "friend-page-error") }
        if (page == null) {
            if (state.problem == null) {
                Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = GColors.Gold) }
            }
            return@TableFrame
        }
        FriendCard(page, photos[page.friend.accountId])
        Together(page)
        GButton(onInvite, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("friend-page-invite"), enabled = page.online) {
            Text(stringResource(R.string.friend_page_invite), style = MaterialTheme.typography.titleSmall)
        }
        if (!page.online || page.playing) {
            Text(
                stringResource(if (page.online) R.string.friend_page_invite_playing else R.string.friend_page_invite_offline, page.friend.name),
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = GColors.Steel,
                textAlign = TextAlign.Center,
            )
        }
        GButton(
            viewModel::onAskBlock, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("friend-page-block"),
            enabled = !state.blocking, kind = GButtonKind.Text,
        ) { Text(stringResource(R.string.friend_block), style = MaterialTheme.typography.labelLarge) }
        GButton(
            { viewModel.report.open(page.friend.accountId, page.friend.name) },
            Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("friend-page-report"), kind = GButtonKind.Text,
        ) { Text(stringResource(R.string.report_action), style = MaterialTheme.typography.labelLarge) }
        ReportDialog(viewModel.report)
        if (state.confirmBlock) BlockDialog(page.friend.name, viewModel::onConfirmBlock, viewModel::onDismissBlock)
    }
}

@Composable
private fun FriendCard(page: FriendPageView, photoBytes: ByteArray?) = GSubPanel(Modifier.fillMaxWidth().testTag("friend-page-card")) {
    val friend = page.friend
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        PersonaAvatar(Persona(friend.name, color = friend.accountId.hashCode().mod(Persona.COLORS), photoBytes = photoBytes), 88.dp)
        Column(Modifier.weight(1f)) {
            Text(friend.name, style = MaterialTheme.typography.titleLarge, color = GColors.White, fontWeight = FontWeight.Bold)
            Text(
                stringResource(if (page.playing) R.string.friend_playing else if (page.online) R.string.friend_page_online else R.string.friend_page_offline),
                style = MaterialTheme.typography.bodyMedium,
                color = if (page.online) GColors.Emerald else GColors.Steel,
            )
            friend.level?.let {
                Text(stringResource(R.string.online_ranking_level, it), style = MaterialTheme.typography.titleMedium, color = GColors.Gold)
            }
        }
    }
    val stars = friend.stars
    val spoken = stars?.let { pluralStringResource(R.plurals.profile_online_stars_spoken, it, it) } ?: stringResource(R.string.profile_online_stars_none_spoken)
    Line(R.string.online_ranking_tab_performance, stars?.let { "★".repeat(it) } ?: "—", spoken = spoken)
    Line(R.string.friend_page_week, pluralStringResource(R.plurals.online_ranking_points, friend.weekPoints, friend.weekPoints))
    Line(R.string.online_history_games, friend.games.toString())
    val percent = friend.winPercent?.let { " (" + stringResource(R.string.online_ranking_percent, it) + ")" }.orEmpty()
    Line(R.string.online_history_wins, friend.wins.toString() + percent)
}

@Composable
private fun Together(page: FriendPageView) = GSubPanel(Modifier.fillMaxWidth().testTag("friend-page-together")) {
    val t = page.together
    val none = stringResource(R.string.friend_page_no_games)
    Text(stringResource(R.string.friend_page_together), style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
    Line(
        R.string.friend_page_versus,
        if (t.versusGames == 0) none else stringResource(R.string.friend_page_versus_score, t.myWins, t.friendWins, page.friend.name),
        "friend-page-versus",
    )
    Line(
        R.string.friend_page_duo,
        if (t.duoGames == 0) none
        else stringResource(
            R.string.friend_page_duo_score,
            pluralStringResource(R.plurals.online_ranking_wins, t.duoWins, t.duoWins),
            pluralStringResource(R.plurals.online_ranking_games, t.duoGames, t.duoGames),
        ),
        "friend-page-duo",
    )
    Text(stringResource(R.string.friend_page_together_hint), style = MaterialTheme.typography.bodySmall, color = GColors.Steel)
}

@Composable
private fun Line(label: Int, value: String, tag: String? = null, spoken: String? = null) = Row(
    Modifier.fillMaxWidth().then(if (tag != null) Modifier.testTag(tag) else Modifier).semantics(mergeDescendants = true) {},
    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
) {
    Text(stringResource(label), Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = GColors.Steel)
    Text(
        value,
        Modifier.weight(1f).alignByBaseline().then(if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier),
        style = MaterialTheme.typography.bodyLarge,
        color = GColors.White,
        textAlign = TextAlign.End,
    )
}
