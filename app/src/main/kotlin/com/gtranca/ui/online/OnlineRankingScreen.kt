package com.gtranca.ui.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.gtranca.online.contracts.XpRankingEntry
import com.gtranca.ui.persona.PersonaAvatar
import com.gtranca.ui.stats.formatXpLevel
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GSubPanel
import com.gtranca.ui.theme.Spacing

/**
 * Ranking entre amigos (docs/telas-app.md 3.21b, §18.9, Fase 5 `docs/plano-xp.md`): nível de XP do SERVIDOR (só
 * Jogos online verificados pelo `game-service`) de você e dos seus amigos, já ordenado pela API (estrelas →
 * Difícil → Médio, sem XP por último). NUNCA soma/combina com o nível LOCAL (`StatsScreen`, 3.7, offline +
 * multijogador local) — os dois aparecem sempre em telas separadas, nunca juntos num valor só.
 */
@Composable
fun OnlineRankingScreen(viewModel: OnlineRankingViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    TableFrame(
        stringResource(R.string.online_ranking_title),
        "online-ranking-screen",
        bottom = { BottomButton(stringResource(R.string.back), "ranking-back", GButtonKind.Secondary, onClick = onBack) },
        online = true,
    ) {
        Text(stringResource(R.string.online_ranking_hint), style = MaterialTheme.typography.bodySmall, color = GColors.Steel)
        state.problem?.let { ProblemText(it, "online-ranking-error") }
        when (val ranking = state.ranking) {
            null -> Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GColors.Gold)
            }
            else -> {
                GSubPanel(Modifier.fillMaxWidth().testTag("ranking-list")) {
                    RankingRow(ranking.me, photoBytes = null, isMe = true)
                    if (ranking.friends.isEmpty()) {
                        Text(stringResource(R.string.online_ranking_empty), style = MaterialTheme.typography.bodyMedium, color = GColors.Steel)
                    } else {
                        ranking.friends.forEach { entry -> RankingRow(entry, photos[entry.accountId], isMe = false) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RankingRow(entry: XpRankingEntry, photoBytes: ByteArray?, isMe: Boolean) {
    Row(
        Modifier.fillMaxWidth().testTag(if (isMe) "ranking-me" else "ranking-friend-${entry.accountId}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        PersonaAvatar(Persona(entry.name, color = entry.accountId.hashCode().mod(Persona.COLORS), photoBytes = photoBytes), 40.dp)
        Column(Modifier.weight(1f)) {
            Text(
                if (isMe) stringResource(R.string.online_ranking_me, entry.name) else entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isMe) FontWeight.Bold else FontWeight.Normal,
                color = GColors.White,
            )
            Text(
                stringResource(R.string.stats_xp_level_detail, formatXpLevel(entry.mediumLevel), formatXpLevel(entry.hardLevel)),
                style = MaterialTheme.typography.bodySmall,
                color = GColors.Steel,
            )
        }
        Text(
            entry.stars?.let { stringResource(R.string.stats_xp_level_stars, "★".repeat(it)) } ?: stringResource(R.string.stats_xp_level_none),
            style = MaterialTheme.typography.bodyMedium,
            color = GColors.Gold,
        )
    }
}
