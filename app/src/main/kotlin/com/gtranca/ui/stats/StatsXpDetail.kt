package com.gtranca.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.gtranca.data.XpDecision
import com.gtranca.data.XpParticipant
import com.gtranca.engine.BoosterCatalog
import com.gtranca.engine.OpponentFit
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Seat
import com.gtranca.game.BotCharacter
import com.gtranca.game.BotLevel
import com.gtranca.game.BotProfile
import com.gtranca.game.Persona
import com.gtranca.game.SeatRole
import com.gtranca.game.XpTurn
import com.gtranca.game.turns
import com.gtranca.ui.cards.CardEmphasis
import com.gtranca.ui.cards.CardSize
import com.gtranca.ui.cards.PlayingCard
import com.gtranca.ui.game.ActionIcon
import com.gtranca.ui.game.ActionKind
import com.gtranca.ui.game.MatchInfo
import com.gtranca.ui.game.MatchRoundRow
import com.gtranca.ui.game.TurnItem
import com.gtranca.ui.game.entryText
import com.gtranca.ui.game.plainPoints
import com.gtranca.ui.game.signed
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
import kotlinx.coroutines.launch

/**
 * XP de desempenho (`docs/plano-xp.md`, Extensão 2, **correção 29/11/2026**): tela única e rolável com **todas
 * as jogadas reais** ([MatchRecord.turns]) do Jogo [match], uma embaixo da outra, cada uma já no formato completo
 * (mão no início, troca de 3 vermelho se houve, descarte recebido como carta, decisão com a carta ganha, demais
 * ações com a própria qualidade) — sem precisar tocar em nada para ver o detalhe. [persona]/[name] são o medalhão
 * do jogador, mostrado **uma vez só** no título (é um jogador só o Jogo inteiro, não muda por jogada). Os botões
 * "« Jogada anterior" / "Próxima jogada »" são apenas um **atalho de rolagem** até o bloco certo, dentro desta
 * mesma tela: não existe mais nenhum modal de detalhe separado (o que a Fase 5 tinha construído — lista resumida
 * símbolo+nota, com um detalhe só ao tocar numa linha — estava errado; esta correção o substitui por inteiro).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchMovesDialog(match: MatchRecord, persona: Persona, name: String, onDismiss: () -> Unit) {
    val turns = match.turns()
    // Extensão 3 (`docs/plano-xp.md`, 29/11/2026): as marcas de b1/b2 só aparecem quando o Jogo realmente tinha
    // o booster — igual ao vivo, "sem o booster na partida, nada disso aparece" (§17.6/§17.7).
    val humanBoosters = match.participants.firstOrNull { it.isHuman }?.boosters.orEmpty()
    // Extensão 6 (`docs/plano-xp.md`, 29/11/2026): placar de cada Partida, pra fechar o grupo de jogadas dela.
    val roundRows = MatchInfo.rows(match.rounds)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var index by rememberSaveable { mutableStateOf(0) }
    GDialog(
        modifier = Modifier.testTag("stats-xp-moves"),
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                PersonaAvatar(persona, 56.dp)
                Text(name)
            }
        },
        text = {
            if (turns.isEmpty()) {
                Text(stringResource(R.string.stats_xp_moves_empty), color = GColors.Steel)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.heightIn(max = 420.dp).testTag("stats-xp-moves-list"),
                        verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        itemsIndexed(turns) { i, turn ->
                            Column(Modifier.testTag("stats-xp-move-$i")) {
                                MoveBlock(turn, i, turns.size, humanBoosters)
                                // Extensão 6: última jogada da Partida na lista (a próxima já é de outra Partida,
                                // ou esta é mesmo a última jogada do Jogo) — fecha o grupo com o placar dela.
                                val lastOfRound = i == turns.lastIndex || turns[i + 1].roundNumber != turn.roundNumber
                                if (lastOfRound) {
                                    roundRows.firstOrNull { it.number == turn.roundNumber }?.let { row ->
                                        RoundEndRow(match, row)
                                    }
                                }
                                if (i < turns.lastIndex) {
                                    HorizontalDivider(Modifier.padding(top = Spacing.sm), color = GColors.Divider)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(
                            onClick = {
                                index = (index - 1).coerceAtLeast(0)
                                scope.launch { listState.animateScrollToItem(index) }
                            },
                            enabled = index > 0,
                            modifier = Modifier.testTag("stats-xp-move-previous"),
                        ) { Text(stringResource(R.string.stats_xp_move_previous)) }
                        TextButton(
                            onClick = {
                                index = (index + 1).coerceAtMost(turns.lastIndex)
                                scope.launch { listState.animateScrollToItem(index) }
                            },
                            enabled = turns.isNotEmpty() && index < turns.lastIndex,
                            modifier = Modifier.testTag("stats-xp-move-next"),
                        ) { Text(stringResource(R.string.stats_xp_move_next)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss, Modifier.testTag("stats-xp-moves-close")) { Text(stringResource(R.string.close)) } },
    )
}

/**
 * Um bloco de [MatchMovesDialog]: a mão no início da jogada, a troca de 3 vermelho que **já estava pronta** no
 * início da jogada (se houve — vem antes do descarte, correção de ordem de 29/11/2026), o descarte recebido
 * (carta de verdade, ou "Início do Jogo") e o resto da linha do tempo ([turnTimeline]) — demais trocas de 3
 * vermelho no meio da jogada e cada ação, com a qualidade ao lado quando pontuada. Comprar do monte
 * (`Action.DrawFromStock`) também mostra a carta ganha quando existe uma próxima decisão pontuada na mesma
 * jogada: a diferença (multiset) entre a mão dela e a mão desta decisão ([drawnCard]) — derivada aqui, não
 * gravada. [humanBoosters] são os boosters do Jogo (`XpParticipant.boosters`): decide se a mão do início da
 * jogada ganha as marcas de b1/b2 (Extensão 3, `docs/plano-xp.md`, 29/11/2026) — [index] também numera o bloco pro
 * jogador (Extensão 11, 30/11/2026: "Jogada N de M", pedido do usuário pra saber a qual jogada os dados se
 * referem sem precisar contar os blocos acima na tela), além de servir às tags de teste do bloco.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MoveBlock(turn: XpTurn, index: Int, total: Int, humanBoosters: List<String>) {
    val firstDecision = turn.decisions.first()
    val lastDecision = turn.decisions.last()
    // §29/11/2026 cada decisão contribui exatamente 1 evento (GameController), então o índice dentro de `events`
    // corresponde 1:1 a `turn.decisions`; a última decisão da jogada acumula o 3 vermelho da vez inteira.
    val events = turn.decisions.flatMap { it.events }
    val items = turnTimeline(events, lastDecision.redThreesLaid, lastDecision.redThreeAfter)
    // Itens na posição 0 do timeline (antes de qualquer ação) são o 3 vermelho que já estava pronto no início.
    val leadingRedThrees = items.takeWhile { it is TurnItem.RedThrees }
    val rest = items.drop(leadingRedThrees.size)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        // Extensão 11 (`docs/plano-xp.md`, 30/11/2026): contador sequencial da jogada, 1-based.
        Text(
            stringResource(R.string.stats_xp_move_number, index + 1, total),
            style = MaterialTheme.typography.labelMedium,
            color = GColors.Steel,
            modifier = Modifier.testTag("stats-xp-move-$index-number"),
        )
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(stringResource(R.string.stats_xp_move_hand), fontWeight = FontWeight.Bold, color = GColors.Gold)
            FlowRow(
                Modifier.testTag("stats-xp-move-$index-hand"),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                firstDecision.hand.forEach {
                    PlayingCard(
                        it,
                        size = CardSize.SMALL,
                        describe = false,
                        emphasis = firstDecision.greenLedEmphasis(it, humanBoosters),
                        opponentFit = firstDecision.yellowLedFitOf(it, humanBoosters),
                    )
                }
            }
        }
        leadingRedThrees.filterIsInstance<TurnItem.RedThrees>().forEach { RedThreesRow(it) }
        val discardTop = firstDecision.discardTop
        Row(
            Modifier.testTag("stats-xp-move-$index-discard"),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (discardTop != null) {
                Text(stringResource(R.string.stats_xp_move_discard_received), color = GColors.Steel)
                PlayingCard(discardTop, size = CardSize.SMALL, describe = false)
            } else {
                Text(stringResource(R.string.stats_xp_move_discard_none), color = GColors.Steel)
            }
        }
        rest.forEach { item ->
            when (item) {
                is TurnItem.RedThrees -> RedThreesRow(item)
                is TurnItem.Entry -> {
                    val entry = item.entry
                    // Mesmo evento (referência) de qual decisão, pra anotar a nota daquele passo ao lado.
                    val stepIndex = events.indexOfFirst { it === item.event }
                    val stepDecision = turn.decisions.getOrNull(stepIndex)
                    val quality = stepDecision?.quality
                    val hardQuality = stepDecision?.hardQuality
                    val cardsToShow = if (entry.kind == ActionKind.DRAW) {
                        val before = turn.decisions.getOrNull(stepIndex)?.hand
                        val after = turn.decisions.getOrNull(stepIndex + 1)?.hand
                        if (before != null && after != null) listOfNotNull(drawnCard(before, after)) else emptyList()
                    } else {
                        entry.cards
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                            ActionIcon(entry.kind, GColors.Gold, Modifier.padding(top = 2.dp).size(22.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                Text(entryText(entry).replaceFirstChar { it.uppercase() })
                                if (cardsToShow.isNotEmpty()) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                        cardsToShow.forEach { PlayingCard(it, size = CardSize.SMALL, describe = false) }
                                    }
                                }
                            }
                        }
                        if (quality != null || hardQuality != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                if (quality != null) {
                                    val qualityDescription = stringResource(R.string.stats_xp_move_quality, quality.roundToInt())
                                    Text(
                                        quality.roundToInt().toString(),
                                        Modifier.semantics { contentDescription = qualityDescription },
                                        fontWeight = FontWeight.Bold,
                                        color = qualityColor(quality),
                                    )
                                }
                                // Extensão 4 (`docs/plano-xp.md`, 29/11/2026): nota do Difícil, sempre dourada — cor
                                // fixa (não varia com a faixa), igual à segunda linha do gráfico de XP.
                                if (hardQuality != null) {
                                    val hardDescription = stringResource(R.string.stats_xp_move_quality_hard, hardQuality.roundToInt())
                                    Text(
                                        hardQuality.roundToInt().toString(),
                                        Modifier.semantics { contentDescription = hardDescription },
                                        fontWeight = FontWeight.Bold,
                                        color = GColors.Gold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Extensão 6 (`docs/plano-xp.md`, 29/11/2026): bloco "Partida N encerrada" entre o fim de uma Partida e o início
 * da próxima (ou o fim do Jogo, na última) — o placar daquela Partida específica, mesmos números de
 * [MatchInfo.rows] (`MatchRoundsTable`, item 7 do painel), só que no ponto da história em que ela terminou.
 */
@Composable
private fun RoundEndRow(match: MatchRecord, row: MatchRoundRow) {
    val mode = match.mode
    val viewerSideIndex = match.participants.firstOrNull { it.isHuman }?.sideIndex ?: 0
    val numbers = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TabularNums, textAlign = TextAlign.End)
    HorizontalDivider(Modifier.padding(vertical = Spacing.xs), color = GColors.Divider)
    Column(
        Modifier.fillMaxWidth().testTag("stats-xp-round-end-${row.number}"),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(
            stringResource(R.string.stats_xp_move_round_end, row.number),
            Modifier.semantics { heading() },
            fontWeight = FontWeight.Bold,
            color = GColors.Gold,
        )
        row.totals.forEachIndexed { side, total ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(sideLabelOf(mode, side, viewerSideIndex), color = GColors.Ivory)
                Text(signed(total), style = numbers)
            }
        }
        val who = row.wentOut?.let { seat ->
            match.participants.firstOrNull { it.seatIndex == seat.index }?.let {
                if (it.isHuman) stringResource(R.string.side_you) else it.name
            }
        } ?: stringResource(R.string.match_info_no_go_out)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.match_info_went_out), color = GColors.Steel)
            Text(who, color = GColors.Ivory)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RedThreesRow(item: TurnItem.RedThrees) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text("♥", Modifier.padding(top = 2.dp).size(22.dp), color = GColors.Ruby, fontWeight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(pluralStringResource(R.plurals.seat_detail_red_threes, item.cards.size))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                item.cards.forEach { PlayingCard(it, size = CardSize.SMALL, describe = false) }
            }
        }
    }
}

/** A carta de [after] que não está em [before] (comprada do monte); null se não achar exatamente 1 diferença. */
private fun drawnCard(before: List<Card>, after: List<Card>): Card? {
    val remaining = before.toMutableList()
    for (card in after) {
        if (!remaining.remove(card)) return card
    }
    return null
}

/**
 * Extensão 3 (`docs/plano-xp.md`, 29/11/2026): ponto verde do b1 em [card], só quando o Jogo tinha o booster —
 * mesma convenção do vivo, "sem o b1 na partida, nada disso aparece" (§17.6). [XpDecision.greenLed] é sempre
 * calculado (vazio sem o booster não distingue de "nenhuma carta se qualificou"), por isso quem decide é
 * [boosters], não o conteúdo do campo.
 */
private fun XpDecision.greenLedEmphasis(card: Card, boosters: List<String>): CardEmphasis =
    if (BoosterCatalog.GREEN_LED in boosters && card in greenLed) CardEmphasis.SUBTLE else CardEmphasis.NONE

/** Como [greenLedEmphasis], para o círculo amarelo do b2 (§17.7); [yellowLed]/[yellowLedFit] são pares por índice. */
private fun XpDecision.yellowLedFitOf(card: Card, boosters: List<String>): OpponentFit {
    if (BoosterCatalog.RED_LED !in boosters) return OpponentFit.NONE
    val index = yellowLed.indexOf(card)
    return if (index >= 0) yellowLedFit[index] else OpponentFit.NONE
}

/** Verde (boa), ouro (mediana) ou bordô (fraca) — a mesma escala 0..100 da fórmula (`docs/plano-xp.md`). */
private fun qualityColor(quality: Double): Color = when {
    quality >= 70.0 -> GColors.Emerald
    quality >= 40.0 -> GColors.Gold
    else -> GColors.Ruby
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
        // Extensão 8 (`docs/plano-xp.md`, 29/11/2026): nível do humano em estrelas, igual ao robô logo abaixo.
        val label = participant.humanStars?.let { stringResource(R.string.stats_xp_team_human, persona.fullName, "★".repeat(it)) }
            ?: stringResource(R.string.stats_xp_team_human_no_xp, persona.fullName)
        persona to label
    } else if (!participant.isRobot) {
        // Fase 4 (`docs/plano-xp.md`, mesa multijogador local, 30/11/2026): outro jogador humano real — a XP dele
        // não é compartilhada entre aparelhos, então só o nome, sem estrelas/dificuldade de robô.
        // BUG relatado 02/12/2026: este ramo usava `livePersona ?: ...` como se fosse a persona do PARCEIRO — mas
        // `livePersona` é sempre a persona AO VIVO DESTE APARELHO (a mesma do ramo `isHuman` acima), nunca a de
        // outro assento. Como [livePersona] quase sempre existe (o próprio jogador deste aparelho tem uma), a
        // célula do parceiro acabava mostrando o avatar e o nome do PRÓPRIO jogador, duplicados — exatamente o
        // relato ("aparece duas vezes os dados do jogador do celular, e não aparece os dados do parceiro"). Este
        // ramo nunca tem a foto/avatar de outro aparelho (só o nome é conhecido, ver `isRobot` acima): sempre um
        // medalhão com a inicial do nome gravado, nunca [livePersona].
        val persona = Persona(participant.name.ifEmpty { stringResource(R.string.side_opponent) })
        persona to stringResource(R.string.stats_xp_team_other_human, persona.fullName)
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

/** Extensão 10 (`docs/plano-xp.md`, 30/11/2026): nível acumulado (Médio/Difícil), arredondado; "—" sem nota ainda. */
fun formatXpLevel(level: Double?): String = level?.roundToInt()?.toString() ?: "—"

/**
 * Extensão 10 (`docs/plano-xp.md`, 30/11/2026): nota do jogador NESTE Jogo por uma métrica (Médio ou Difícil,
 * conforme [score]) — média das decisões que [com.gtranca.data.XpDecision] tem pontuadas por ela; "—" sem
 * nenhuma (Jogo antigo, ou a métrica nunca pontuou nenhuma decisão dele).
 */
fun formatMatchNote(decisions: List<com.gtranca.data.XpDecision>, score: (com.gtranca.data.XpDecision) -> Double?): String {
    val scored = decisions.mapNotNull(score)
    return if (scored.isEmpty()) "—" else scored.average().roundToInt().toString()
}

/**
 * Fase 4 (`docs/plano-xp.md`, mesa multijogador local, 30/11/2026): algum assento deste Jogo é outro jogador
 * humano real (não o deste aparelho, não robô) — decide se "Tipo" mostra "Mesa multijogador local" em vez de
 * "Contra robôs locais" (nunca no jogo offline, onde todo assento sem humano é robô).
 */
fun hasOtherHumans(match: com.gtranca.data.MatchRecord): Boolean = match.participants.any { !it.isHuman && !it.isRobot }
