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
import com.gtranca.data.XpParticipant
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Seat
import com.gtranca.game.BotCharacter
import com.gtranca.game.BotLevel
import com.gtranca.game.BotProfile
import com.gtranca.game.Persona
import com.gtranca.game.SeatRole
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
import com.gtranca.ui.persona.PersonaAvatar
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
 * Tabela **Equipe | Adversário** do Jogo guardado para a XP (`docs/plano-xp.md`, Extensão 2, Fase 6): 1 linha em
 * Individual (você × adversário), 2 em Duplas (você+parceiro × os dois adversários), cada célula com miniatura,
 * nome e nível ([TeamCell]). [livePersona] é a persona atual do humano (igual à pílula ao vivo); para os robôs,
 * o personagem é reconstruído a partir de [XpParticipant.profileCode]/[XpParticipant.difficultyId] (Jogos
 * gravados antes desta extensão não têm `profileCode`: cai num [BotProfile] qualquer, de forma determinística).
 */
@Composable
fun MatchTeamsTable(match: MatchRecord, livePersona: Persona?) {
    val mode = match.mode
    val humanSeat = Seat(match.participants.first { it.isHuman }.seatIndex)
    val seatByRole = mode.seats.associateBy { SeatRole.of(mode, it, humanSeat) }
    fun participantOf(seat: Seat) = match.participants.first { it.seatIndex == seat.index }
    val opponentSeat = seatByRole[SeatRole.RIGHT_OPPONENT] ?: seatByRole[SeatRole.OPPONENT]
    val rows = buildList {
        if (opponentSeat != null) add(humanSeat to opponentSeat)
        val partnerSeat = seatByRole[SeatRole.PARTNER]
        val leftOpponentSeat = seatByRole[SeatRole.LEFT_OPPONENT]
        if (partnerSeat != null && leftOpponentSeat != null) add(partnerSeat to leftOpponentSeat)
    }
    Column(Modifier.fillMaxWidth().testTag("stats-xp-teams"), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.stats_xp_team_header), Modifier.weight(1f), fontWeight = FontWeight.Bold, color = GColors.Gold)
            Text(stringResource(R.string.stats_xp_opponent_header), Modifier.weight(1f), fontWeight = FontWeight.Bold, color = GColors.Gold)
        }
        rows.forEachIndexed { index, (teamSeat, opponentSeatOfRow) ->
            Row(Modifier.fillMaxWidth().testTag("stats-xp-teams-row-$index"), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                TeamCell(participantOf(teamSeat), livePersona, Modifier.weight(1f))
                TeamCell(participantOf(opponentSeatOfRow), livePersona, Modifier.weight(1f))
            }
        }
    }
}

/** Uma célula da tabela Equipe/Adversário: miniatura (`PersonaAvatar`), nome e nível (xp do humano, estrelas do robô). */
@Composable
private fun TeamCell(participant: XpParticipant, livePersona: Persona?, modifier: Modifier = Modifier) {
    val (persona, label) = if (participant.isHuman) {
        val persona = livePersona ?: Persona(participant.name.ifEmpty { stringResource(R.string.side_you) })
        val label = participant.humanLevel?.let { stringResource(R.string.stats_xp_team_human, persona.fullName, it.roundToInt()) }
            ?: stringResource(R.string.stats_xp_team_human_no_xp, persona.fullName)
        persona to label
    } else {
        // §29/11/2026 Jogo gravado antes do `profileCode` existir: cai num perfil qualquer, só para ter avatar.
        val profile = BotProfile.entries.firstOrNull { it.code == participant.profileCode } ?: BotProfile.entries.first()
        val difficulty = participant.difficultyId?.let { id -> runCatching { Difficulty.fromId(id) }.getOrNull() } ?: Difficulty.MEDIO
        val level = BotLevel.of(difficulty)
        val persona = Persona(participant.name.ifEmpty { profile.botName }, "", BotCharacter(profile, level))
        persona to stringResource(R.string.stats_xp_team_bot, persona.fullName, "★".repeat(level.stars))
    }
    Row(
        modifier.heightIn(min = 48.dp).testTag("stats-xp-teams-cell-${participant.seatIndex}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        PersonaAvatar(persona, 32.dp)
        Text(label, style = MaterialTheme.typography.bodySmall, color = GColors.Ivory, maxLines = 2)
    }
}

/**
 * Tabela de **resultados das partidas** do Jogo guardado (nº da Partida, pontos de cada lado e quem bateu),
 * mesma tabela que o modal *Informações do jogo* ao vivo usa (`MatchInfo.rows`), agora direto na tela de
 * Estatísticas (`docs/plano-xp.md`, Extensão 2, Fase 6).
 */
@Composable
fun MatchRoundsTable(match: MatchRecord) {
    val mode = match.mode
    val viewerSideIndex = match.participants.firstOrNull { it.isHuman }?.sideIndex ?: 0
    val rows = MatchInfo.rows(match.rounds)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            stringResource(R.string.match_info_rounds),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = GColors.Gold,
        )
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
}

@Composable
private fun sideLabelOf(mode: GameMode, sideIndex: Int, viewerSideIndex: Int): String = when (mode) {
    GameMode.INDIVIDUAL -> stringResource(if (sideIndex == viewerSideIndex) R.string.side_you else R.string.side_opponent)
    GameMode.DUPLAS -> stringResource(if (sideIndex == viewerSideIndex) R.string.score_us else R.string.score_them)
}

/** "28/11/2026 14:32" (pt-BR), a partir do instante em que o Jogo terminou ([MatchRecord.playedAt]). */
fun formatPlayedAt(epochMillis: Long): String =
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-BR")).format(Date(epochMillis))
