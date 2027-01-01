package com.gtranca.ui.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.gtranca.online.contracts.XpRankingEntry
import com.gtranca.ui.persona.PersonaAvatar
import com.gtranca.ui.stats.formatXpLevel
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GChoiceChip
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GSubPanel
import com.gtranca.ui.theme.Spacing

/**
 * Ranking entre amigos (docs/telas-app.md 3.21b, §18.11): só o que o SERVIDOR apurou nos jogos online, em três abas.
 * NUNCA soma com o nível LOCAL (`StatsScreen`, 3.7): os dois aparecem sempre em telas separadas.
 */
@Composable
fun OnlineRankingScreen(viewModel: OnlineRankingViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(RankingTab.WEEK) }
    TableFrame(
        stringResource(R.string.online_ranking_title),
        "online-ranking-screen",
        bottom = { BottomButton(stringResource(R.string.back), "ranking-back", GButtonKind.Secondary, onClick = onBack) },
        online = true,
    ) {
        // Cada aba com a largura do texto; com letra grande no celular, passam para a linha de baixo.
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            RankingTab.entries.forEach {
                GChoiceChip(stringResource(it.label), it == tab, { tab = it }, Modifier.testTag(it.tag))
            }
        }
        Text(stringResource(tab.hint), style = MaterialTheme.typography.bodySmall, color = GColors.Steel)
        state.problem?.let { ProblemText(it, "online-ranking-error") }
        when (val ranking = state.ranking) {
            null -> Box(Modifier.fillMaxWidth().padding(Spacing.xl), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GColors.Gold)
            }
            else -> {
                GSubPanel(Modifier.fillMaxWidth().testTag("ranking-list")) {
                    ranking.rows(tab).forEach { RankingLine(it, tab, photos[it.entry.accountId]) }
                    if (ranking.friends.isEmpty()) {
                        Text(stringResource(R.string.online_ranking_empty), style = MaterialTheme.typography.bodyMedium, color = GColors.Steel)
                    }
                }
                val podium = ranking.podium()
                if (tab == RankingTab.WEEK && podium.isNotEmpty()) Podium(podium)
            }
        }
    }
}

private val RankingTab.label
    get() = when (this) {
        RankingTab.WEEK -> R.string.online_ranking_tab_week
        RankingTab.PERFORMANCE -> R.string.online_ranking_tab_performance
        RankingTab.WINS -> R.string.online_ranking_tab_wins
    }

private val RankingTab.hint
    get() = when (this) {
        RankingTab.WEEK -> R.string.online_ranking_hint_week
        RankingTab.PERFORMANCE -> R.string.online_ranking_hint_performance
        RankingTab.WINS -> R.string.online_ranking_hint_wins
    }

private val RankingTab.tag
    get() = when (this) {
        RankingTab.WEEK -> "ranking-tab-week"
        RankingTab.PERFORMANCE -> "ranking-tab-performance"
        RankingTab.WINS -> "ranking-tab-wins"
    }

@Composable
private fun RankingLine(row: RankingRow, tab: RankingTab, photoBytes: ByteArray?) {
    val entry = row.entry
    Row(
        Modifier.fillMaxWidth().testTag(if (row.isMe) "ranking-me" else "ranking-friend-${entry.accountId}").semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(
            row.position?.let { stringResource(R.string.online_ranking_position, it) } ?: "—",
            Modifier.width(32.dp),
            style = MaterialTheme.typography.titleMedium,
            color = if (row.position == null) GColors.Steel else GColors.Gold,
            textAlign = TextAlign.Center,
        )
        PersonaAvatar(Persona(entry.name, color = entry.accountId.hashCode().mod(Persona.COLORS), photoBytes = photoBytes), 40.dp)
        Column(Modifier.weight(1f)) {
            Text(
                rankingName(row),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (row.isMe) FontWeight.Bold else FontWeight.Normal,
                color = GColors.White,
            )
            // Servidor de versão anterior não manda o nível.
            entry.level?.let {
                Text(stringResource(R.string.online_ranking_level, it), style = MaterialTheme.typography.bodySmall, color = GColors.Steel)
            }
            val detail = when (tab) {
                RankingTab.WEEK -> null
                RankingTab.PERFORMANCE -> stringResource(R.string.stats_xp_level_detail, formatXpLevel(entry.mediumLevel), formatXpLevel(entry.hardLevel))
                RankingTab.WINS -> pluralStringResource(R.plurals.online_ranking_games, entry.games, entry.games)
            }
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = GColors.Steel) }
        }
        RankingValue(entry, tab)
    }
}

@Composable
private fun RankingValue(entry: XpRankingEntry, tab: RankingTab) = Column(horizontalAlignment = Alignment.End) {
    val stars = entry.stars
    val spokenStars = stars?.let { pluralStringResource(R.plurals.profile_online_stars_spoken, it, it) } ?: stringResource(R.string.profile_online_stars_none_spoken)
    when (tab) {
        RankingTab.WEEK -> Value(pluralStringResource(R.plurals.online_ranking_points, entry.weekPoints, entry.weekPoints))
        RankingTab.PERFORMANCE -> Value(stars?.let { "★".repeat(it) } ?: "—", Modifier.semantics { contentDescription = spokenStars })
        RankingTab.WINS -> {
            Value(pluralStringResource(R.plurals.online_ranking_wins, entry.wins, entry.wins))
            entry.winPercent?.let {
                Text(stringResource(R.string.online_ranking_percent, it), style = MaterialTheme.typography.bodySmall, color = GColors.Steel)
            }
        }
    }
}

@Composable
private fun Value(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = GColors.Gold, textAlign = TextAlign.End)

@Composable
private fun Podium(rows: List<RankingRow>) = GSubPanel(Modifier.fillMaxWidth().testTag("ranking-podium")) {
    Text(stringResource(R.string.online_ranking_last_week), style = MaterialTheme.typography.titleMedium, color = GColors.White)
    rows.forEach { row ->
        val points = row.entry.lastWeekPoints
        val place = stringResource(R.string.online_ranking_position, row.position!!)
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(MEDALS[row.position - 1], Modifier.width(32.dp).semantics { contentDescription = place }, textAlign = TextAlign.Center)
            Text(rankingName(row), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = GColors.White)
            Value(pluralStringResource(R.plurals.online_ranking_points, points, points))
        }
    }
}

private val MEDALS = listOf("🥇", "🥈", "🥉")

@Composable
private fun rankingName(row: RankingRow): String =
    if (row.isMe) stringResource(R.string.online_ranking_me, row.entry.name) else row.entry.name
