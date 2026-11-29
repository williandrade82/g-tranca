package com.gtranca.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gtranca.R
import com.gtranca.ai.Difficulty
import com.gtranca.data.MatchRecord
import com.gtranca.engine.model.GameMode
import com.gtranca.game.Persona
import com.gtranca.game.XpTurn
import com.gtranca.game.turns
import com.gtranca.ui.cards.CardSize
import com.gtranca.ui.cards.PlayingCard
import com.gtranca.ui.cards.shortLabel
import com.gtranca.ui.game.ActionIcon
import com.gtranca.ui.game.ActionKind
import com.gtranca.ui.game.MatchInfo
import com.gtranca.ui.game.RecordEntry
import com.gtranca.ui.game.SymbolWithDetail
import com.gtranca.ui.game.TurnItem
import com.gtranca.ui.game.entryText
import com.gtranca.ui.game.plainPoints
import com.gtranca.ui.game.record
import com.gtranca.ui.game.signed
import com.gtranca.ui.game.symbol
import com.gtranca.ui.game.turnTimeline
import com.gtranca.ui.home.labelRes
import com.gtranca.ui.persona.PersonaAvatar
import com.gtranca.ui.tables.modeLabel
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GDialog
import com.gtranca.ui.theme.Spacing
import com.gtranca.ui.theme.TabularNums
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * XP de desempenho (`docs/plano-xp.md`, Extensão 2): lista das **jogadas reais** (a vez inteira, [MatchRecord.turns])
 * do Jogo [match] na ordem em que aconteceram, com o símbolo da **última** ação da jogada (igual à pílula da mesa,
 * que também mostra a ação mais recente da vez) e a qualidade **média** das decisões daquela jogada (0..100).
 * Tocar numa linha pede o detalhe dela ([onMoveClick], índice em [MatchRecord.turns], não mais em
 * [MatchRecord.decisions]).
 */
@Composable
fun MatchMovesDialog(match: MatchRecord, onMoveClick: (Int) -> Unit, onDismiss: () -> Unit) {
    val turns = match.turns()
    GDialog(
        modifier = Modifier.testTag("stats-xp-moves"),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.stats_xp_moves_title)) },
        text = {
            if (turns.isEmpty()) {
                Text(stringResource(R.string.stats_xp_moves_empty), color = GColors.Steel)
            } else {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    turns.forEachIndexed { index, turn ->
                        MoveRow(turn, index, onMoveClick)
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss, Modifier.testTag("stats-xp-moves-close")) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun MoveRow(turn: XpTurn, index: Int, onMoveClick: (Int) -> Unit) {
    // §29/11/2026 símbolo da última ação da jogada, a mesma convenção da pílula ao vivo.
    val entry = turn.decisions.last().events.single().record().firstOrNull() ?: RecordEntry(ActionKind.DRAW)
    val quality = turn.decisions.map { it.quality }.average()
    val qualityRounded = quality.roundToInt()
    val description = stringResource(R.string.stats_xp_move_description, entryText(entry), qualityRounded)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onMoveClick(index) }
            .padding(vertical = Spacing.xs)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .testTag("stats-xp-move-$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        SymbolWithDetail(entry.symbol())
        Text(qualityRounded.toString(), fontWeight = FontWeight.Bold, color = qualityColor(quality))
    }
}

/** Verde (boa), ouro (mediana) ou bordô (fraca) — a mesma escala 0..100 da fórmula (`docs/plano-xp.md`). */
private fun qualityColor(quality: Double): Color = when {
    quality >= 70.0 -> GColors.Emerald
    quality >= 40.0 -> GColors.Gold
    else -> GColors.Ruby
}

/**
 * Detalhe de uma jogada real histórica da XP (`docs/plano-xp.md`, Extensão 2): o medalhão do jogador (persona
 * atual, ao vivo), a mão no início da jogada ([XpTurn.decisions] primeira), o descarte recebido (ou "Início do
 * Jogo") e a linha do tempo completa da jogada — [turnTimeline] com a troca de 3 vermelho (se houve) e cada
 * ação, cada uma com a própria qualidade ao lado. Mesmo tipo de conteúdo do modal *Detalhe do jogador* da mesa
 * de jogo, mas sobre uma jogada histórica. [onPrevious]/[onNext] navegam entre as jogadas **deste Jogo**
 * ([turnIndex] 0-based em [totalTurns]) — não confundir com o carrossel entre Jogos da tela de Estatísticas.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchMoveDetailDialog(
    persona: Persona,
    name: String,
    turn: XpTurn,
    turnIndex: Int,
    totalTurns: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onDismiss: () -> Unit,
) {
    val firstDecision = turn.decisions.first()
    val lastDecision = turn.decisions.last()
    // §29/11/2026 cada decisão contribui exatamente 1 evento (GameController), então o índice dentro de `events`
    // corresponde 1:1 a `turn.decisions`; a última decisão da jogada acumula o 3 vermelho da vez inteira.
    val events = turn.decisions.flatMap { it.events }
    val items = turnTimeline(events, lastDecision.redThreesLaid, lastDecision.redThreeAfter)
    GDialog(
        modifier = Modifier.testTag("stats-xp-move-detail"),
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                PersonaAvatar(persona, 56.dp)
                Text(name)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(stringResource(R.string.stats_xp_move_hand), fontWeight = FontWeight.Bold, color = GColors.Gold)
                    FlowRow(
                        Modifier.testTag("stats-xp-move-detail-hand"),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        firstDecision.hand.forEach { PlayingCard(it, size = CardSize.SMALL, describe = false) }
                    }
                }
                val discardTop = firstDecision.discardTop
                Text(
                    if (discardTop != null) stringResource(R.string.stats_xp_move_discard_received, discardTop.shortLabel)
                    else stringResource(R.string.stats_xp_move_discard_none),
                    Modifier.testTag("stats-xp-move-detail-discard"),
                    color = GColors.Steel,
                )
                items.forEach { item ->
                    when (item) {
                        is TurnItem.RedThrees -> Row(
                            Modifier.testTag("stats-xp-move-detail-red-threes"),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            Text("♥", Modifier.padding(top = 2.dp).size(22.dp), color = GColors.Ruby, fontWeight = FontWeight.Bold)
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                Text(pluralStringResource(R.plurals.seat_detail_red_threes, item.cards.size))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                    item.cards.forEach { PlayingCard(it, size = CardSize.SMALL, describe = false) }
                                }
                            }
                        }
                        is TurnItem.Entry -> {
                            val entry = item.entry
                            // Mesmo evento (referência) de qual decisão, pra anotar a nota daquele passo ao lado.
                            val stepIndex = events.indexOfFirst { it === item.event }
                            val quality = turn.decisions.getOrNull(stepIndex)?.quality
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                                    ActionIcon(entry.kind, GColors.Gold, Modifier.padding(top = 2.dp).size(22.dp))
                                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                        Text(entryText(entry).replaceFirstChar { it.uppercase() })
                                        if (entry.cards.isNotEmpty() && entry.kind != ActionKind.DRAW) {
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                                entry.cards.forEach { PlayingCard(it, size = CardSize.SMALL, describe = false) }
                                            }
                                        }
                                    }
                                }
                                if (quality != null) {
                                    val qualityDescription = stringResource(R.string.stats_xp_move_quality, quality.roundToInt())
                                    Text(
                                        quality.roundToInt().toString(),
                                        Modifier.semantics { contentDescription = qualityDescription },
                                        fontWeight = FontWeight.Bold,
                                        color = qualityColor(quality),
                                    )
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(
                        onClick = onPrevious,
                        enabled = turnIndex > 0,
                        modifier = Modifier.testTag("stats-xp-move-previous"),
                    ) { Text(stringResource(R.string.stats_xp_move_previous)) }
                    TextButton(
                        onClick = onNext,
                        enabled = turnIndex < totalTurns - 1,
                        modifier = Modifier.testTag("stats-xp-move-next"),
                    ) { Text(stringResource(R.string.stats_xp_move_next)) }
                }
            }
        },
        confirmButton = { TextButton(onDismiss, Modifier.testTag("stats-xp-move-detail-close")) { Text(stringResource(R.string.close)) } },
    )
}

/**
 * Informações do Jogo guardado para a XP: mesmo desenho visual do modal *Informações do jogo* ao vivo
 * (`com.gtranca.ui.game.MatchInfoDialog`), alimentado pelo resumo gravado ao fim do Jogo ([MatchRecord]), sem
 * depender do `GameSnapshot` (que não é serializável).
 */
@Composable
fun MatchXpInfoDialog(match: MatchRecord, onDismiss: () -> Unit) {
    val mode = match.mode
    val viewerSideIndex = match.participants.firstOrNull { it.isHuman }?.sideIndex ?: 0
    val botDifficulty = match.participants.firstOrNull { !it.isHuman }?.difficultyId
        ?.let { id -> Difficulty.entries.firstOrNull { it.id == id } }
    GDialog(
        modifier = Modifier.testTag("stats-xp-info-dialog"),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.match_info_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                XpInfoSection(stringResource(R.string.match_info_game))
                Text(stringResource(R.string.stats_xp_info_when, formatPlayedAt(match.playedAt)))
                Text(
                    stringResource(
                        R.string.stats_xp_info_mode,
                        modeLabel(mode),
                        botDifficulty?.let { stringResource(it.labelRes()) } ?: "—",
                    ),
                )

                XpInfoSection(stringResource(R.string.match_info_sides))
                match.participants.sortedBy { it.seatIndex }.forEach { participant ->
                    val text = if (participant.isHuman) {
                        stringResource(R.string.side_you)
                    } else {
                        val difficultyLabel = participant.difficultyId
                            ?.let { id -> Difficulty.entries.firstOrNull { it.id == id } }
                            ?.let { stringResource(it.labelRes()) } ?: "—"
                        stringResource(R.string.stats_xp_info_robot, participant.name, difficultyLabel)
                    }
                    Text(text, Modifier.testTag("stats-xp-info-seat-${participant.seatIndex}"))
                }

                XpInfoSection(stringResource(R.string.match_info_rounds))
                val rows = MatchInfo.rows(match.rounds)
                if (rows.isEmpty()) {
                    Text(stringResource(R.string.match_info_no_rounds), color = GColors.Steel)
                } else {
                    Column(Modifier.fillMaxWidth().testTag("match-info-rounds")) {
                        val numbers = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TabularNums, textAlign = TextAlign.End)
                        Row(Modifier.fillMaxWidth()) {
                            Text("#", Modifier.weight(0.4f), fontWeight = FontWeight.Bold)
                            (0 until mode.sideCount).forEach { side ->
                                Text(sideLabelOf(mode, side, viewerSideIndex), Modifier.weight(1f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End, maxLines = 1)
                            }
                            Text(stringResource(R.string.match_info_went_out), Modifier.weight(1.1f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End, maxLines = 1)
                        }
                        rows.forEach { row ->
                            Row(Modifier.fillMaxWidth().testTag("match-info-round-${row.number}")) {
                                Text(row.number.toString(), Modifier.weight(0.4f))
                                row.totals.forEach { total -> Text(signed(total), Modifier.weight(1f), style = numbers) }
                                val who = row.wentOut?.let { seat ->
                                    match.participants.firstOrNull { it.seatIndex == seat.index }?.let {
                                        if (it.isHuman) stringResource(R.string.side_you) else it.name
                                    }
                                } ?: stringResource(R.string.match_info_no_go_out)
                                Text(who, Modifier.weight(1.1f), textAlign = TextAlign.End, maxLines = 1)
                            }
                        }
                        HorizontalDivider(color = GColors.Divider)
                        Row(Modifier.fillMaxWidth()) {
                            Text("", Modifier.weight(0.4f))
                            match.finalScores.forEach { total -> Text(plainPoints(total), Modifier.weight(1f), style = numbers, fontWeight = FontWeight.Bold) }
                            Text(stringResource(R.string.score_cumulative), Modifier.weight(1.1f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss, Modifier.testTag("stats-xp-info-close")) { Text(stringResource(R.string.match_info_close)) } },
    )
}

@Composable
private fun XpInfoSection(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = GColors.Gold)
}

@Composable
private fun sideLabelOf(mode: GameMode, sideIndex: Int, viewerSideIndex: Int): String = when (mode) {
    GameMode.INDIVIDUAL -> stringResource(if (sideIndex == viewerSideIndex) R.string.side_you else R.string.side_opponent)
    GameMode.DUPLAS -> stringResource(if (sideIndex == viewerSideIndex) R.string.score_us else R.string.score_them)
}

/** "28/11/2026 14:32" (pt-BR), a partir do instante em que o Jogo terminou ([MatchRecord.playedAt]). */
fun formatPlayedAt(epochMillis: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR")).format(Date(epochMillis))
