package com.gtranca.ui.online

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.engine.BoosterCatalog
import com.gtranca.online.contracts.MissionIds
import com.gtranca.online.contracts.MissionView
import com.gtranca.ui.inventory.boosterIconRes
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GSubPanel
import com.gtranca.ui.theme.Spacing

/** *Missões* (docs/telas-app.md 3.21g, §18.12): objetivos do dia e da semana, com a recompensa na carteira online. */
@Composable
fun OnlineMissionsScreen(viewModel: OnlineMissionsViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    TableFrame(
        stringResource(R.string.online_missions_title),
        "online-missions-screen",
        bottom = { BottomButton(stringResource(R.string.back), "missions-back", GButtonKind.Secondary, onClick = onBack) },
        online = true,
    ) {
        state.received?.let {
            Text(
                stringResource(R.string.online_missions_received, it.reward()),
                Modifier.fillMaxWidth().testTag("missions-received").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium,
                color = GColors.Gold,
                textAlign = TextAlign.Center,
            )
        }
        state.problem?.let { ProblemText(it, "online-missions-error") }
        val missions = state.missions
        if (missions == null) {
            if (state.problem == null) {
                Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = GColors.Gold) }
            }
            return@TableFrame
        }
        @Composable
        fun group(title: Int, hint: Int, items: List<MissionView>, tag: String) {
            if (items.isEmpty()) return
            Column(Modifier.fillMaxWidth().testTag(tag), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleLarge, color = GColors.Champagne)
                Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = GColors.Steel)
                items.forEach { MissionCard(it, busy = state.claiming != null, onClaim = { viewModel.onClaim(it) }) }
            }
        }
        val (past, current) = missions.partition { it.past }
        group(R.string.online_missions_past, R.string.online_missions_past_hint, past, "missions-past")
        group(R.string.online_missions_today, R.string.online_missions_today_hint, current.filter { !it.weekly }, "missions-today")
        group(R.string.online_missions_week, R.string.online_missions_week_hint, current.filter { it.weekly }, "missions-week")
    }
}

@Composable
private fun MissionCard(mission: MissionView, busy: Boolean, onClaim: () -> Unit) {
    val tag = (if (mission.past) "past-" else "") + mission.id
    GSubPanel(Modifier.fillMaxWidth().testTag("mission-$tag").alpha(if (mission.claimed) 0.6f else 1f)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            RewardIcon(mission)
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(mission.goal(), style = MaterialTheme.typography.titleMedium, color = GColors.White, fontWeight = FontWeight.Bold)
                Text(mission.reward(), style = MaterialTheme.typography.bodyMedium, color = GColors.Gold)
            }
            if (mission.claimed) {
                Text(stringResource(R.string.online_missions_claimed), style = MaterialTheme.typography.labelLarge, color = GColors.Champagne)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { mission.progress.toFloat() / mission.target.coerceAtLeast(1) },
                modifier = Modifier.weight(1f).height(8.dp).clip(CircleShape).clearAndSetSemantics {}, // o texto ao lado diz o mesmo
                color = GColors.Gold,
                trackColor = GColors.Midnight,
                drawStopIndicator = {},
            )
            Text(
                stringResource(R.string.online_missions_progress, mission.progress, mission.target),
                style = MaterialTheme.typography.bodySmall,
                color = GColors.Steel,
            )
        }
        if (mission.ready) {
            GButton(onClaim, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("mission-claim-$tag"), enabled = !busy) {
                Text(stringResource(R.string.online_missions_claim), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun RewardIcon(mission: MissionView) {
    val booster = mission.boosterId?.let(::boosterIconRes)
    Image(painterResource(booster ?: R.drawable.coin_bag), contentDescription = null, modifier = Modifier.size(40.dp))
}

@Composable
private fun MissionView.goal(): String = when (id) {
    MissionIds.FINISH_GAME -> pluralStringResource(R.plurals.online_mission_finish_game, target, target)
    MissionIds.PLAY_WITH_FRIEND -> pluralStringResource(R.plurals.online_mission_play_with_friend, target, target)
    else -> pluralStringResource(R.plurals.online_mission_clean_canastas, target, target)
}

@Composable
private fun MissionView.reward(): String = when (val booster = boosterId) {
    null -> stringResource(R.string.online_missions_coins, coins)
    else -> stringResource(R.string.online_missions_boosters, boosters, BoosterCatalog.DEFAULT.firstOrNull { it.id == booster }?.name ?: booster)
}
