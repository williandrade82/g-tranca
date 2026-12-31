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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.game.BotProfile
import com.gtranca.online.contracts.MatchHistoryGame
import com.gtranca.online.contracts.MatchHistoryPlayer
import com.gtranca.online.contracts.MatchHistoryTotals
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.TableMode
import com.gtranca.ui.stats.formatPlayedAt
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GSubPanel
import com.gtranca.ui.theme.Spacing

/** *Meus jogos online* (docs/telas-app.md 3.21e, §18.10): totais da conta e os últimos jogos, apurados pelo servidor. */
@Composable
fun OnlineHistoryScreen(viewModel: OnlineHistoryViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    TableFrame(
        stringResource(R.string.online_history_title),
        "online-history-screen",
        bottom = { BottomButton(stringResource(R.string.back), "history-back", GButtonKind.Secondary, onClick = onBack) },
        online = true,
    ) {
        state.totals?.let { HistoryTotals(it) }
        if (state.totals != null && state.games.isEmpty()) {
            Text(
                stringResource(R.string.online_history_empty),
                Modifier.fillMaxWidth().padding(vertical = Spacing.lg).testTag("history-empty"),
                style = MaterialTheme.typography.bodyLarge,
                color = GColors.White,
                textAlign = TextAlign.Center,
            )
        }
        state.games.forEach { HistoryGame(it) }
        state.problem?.let {
            ProblemText(it, "history-error")
            HistoryButton(R.string.online_retry, "history-retry", viewModel::onRetry)
        }
        when {
            state.loading -> Box(Modifier.fillMaxWidth().padding(Spacing.lg), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GColors.Gold)
            }
            state.problem == null && state.next != null -> HistoryButton(R.string.online_history_more, "history-more", viewModel::onMore)
        }
    }
}

@Composable
private fun HistoryButton(text: Int, tag: String, onClick: () -> Unit) {
    GButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag), kind = GButtonKind.Secondary) {
        Text(stringResource(text), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun HistoryTotals(totals: MatchHistoryTotals) {
    GSubPanel(Modifier.fillMaxWidth().testTag("history-totals")) {
        Row(Modifier.fillMaxWidth()) {
            Total(totals.games, R.string.online_history_games, Modifier.weight(1f))
            Total(totals.wins, R.string.online_history_wins, Modifier.weight(1f))
            Total(totals.losses, R.string.online_history_losses, Modifier.weight(1f))
            Total(totals.abandons, R.string.online_history_abandons, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Total(value: Int, label: Int, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = MaterialTheme.typography.titleLarge, color = GColors.Gold, fontWeight = FontWeight.Bold)
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = GColors.Steel, textAlign = TextAlign.Center)
    }
}

@Composable
private fun HistoryGame(game: MatchHistoryGame) {
    GSubPanel(Modifier.fillMaxWidth().testTag("history-game-${game.matchId}")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    when {
                        game.outcome == MatchOutcome.VITORIA -> R.string.online_history_win
                        game.outcome == MatchOutcome.SEM_RESULTADO -> R.string.online_history_none
                        game.abandoned -> R.string.online_history_loss_left
                        else -> R.string.online_history_loss
                    },
                ),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = when (game.outcome) {
                    MatchOutcome.VITORIA -> GColors.Gold
                    MatchOutcome.DERROTA -> GColors.White
                    MatchOutcome.SEM_RESULTADO -> GColors.Steel
                },
            )
            Text(
                stringResource(R.string.online_history_score, game.myScore, game.otherScore),
                style = MaterialTheme.typography.titleMedium,
                color = GColors.White,
            )
        }
        val mode = stringResource(if (game.mode == TableMode.DUPLAS) R.string.mode_duplas_short else R.string.mode_individual)
        Text(
            stringResource(R.string.online_history_details, formatPlayedAt(game.endedMs), mode, game.targetScore),
            style = MaterialTheme.typography.bodySmall,
            color = GColors.Steel,
        )
        game.partner?.let {
            Text(stringResource(R.string.online_history_partner, it.label()), style = MaterialTheme.typography.bodyMedium, color = GColors.White)
        }
        Text(
            stringResource(R.string.online_history_against, game.opponents.map { it.label() }.joinToString(", ")),
            style = MaterialTheme.typography.bodyMedium,
            color = GColors.White,
        )
    }
}

/** Nome da conta, do robô ou "Convidado"; um robô que este app ainda não conhece vira só "Robô" (§18.8). */
@Composable
private fun MatchHistoryPlayer.label(): String {
    val code = robot
    val who = when {
        code != null -> BotProfile.entries.firstOrNull { it.name == code }?.botName ?: stringResource(R.string.online_history_robot)
        else -> name ?: stringResource(R.string.online_history_guest)
    }
    return if (abandoned) stringResource(R.string.online_history_left, who) else who
}
