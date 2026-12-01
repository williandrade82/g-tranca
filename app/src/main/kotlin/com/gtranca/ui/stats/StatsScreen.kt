package com.gtranca.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.gtranca.ui.theme.GoldBrush
import com.gtranca.ui.theme.TabularNums
import com.gtranca.ui.theme.goldTitleStyle
import com.gtranca.ui.theme.GMessage
import com.gtranca.ui.theme.MessageIllustration
import com.gtranca.ui.theme.MessageTone

import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.graphics.Color
import com.gtranca.ui.theme.GBackground
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GPanel
import com.gtranca.ui.theme.GTitle
import com.gtranca.ui.theme.Spacing
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.res.painterResource
import com.gtranca.ui.home.homeCrest
import com.gtranca.ui.home.rememberHomeMotion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.gtranca.ui.theme.GDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gtranca.R
import com.gtranca.ai.Difficulty
import com.gtranca.data.GameStats
import com.gtranca.data.SettingsRepository
import com.gtranca.data.StatsRepository
import com.gtranca.data.WalletRepository
import com.gtranca.data.XpRepository
import com.gtranca.data.XpState
import com.gtranca.engine.Coins
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.XpLevelView
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import com.gtranca.engine.model.GameMode
import com.gtranca.ui.home.labelRes
import com.gtranca.ui.tables.modeLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** §14.6 saldo da carteira e resultado total em moedas. */
data class CoinsSummary(val balance: Int = Coins.INITIAL_BALANCE, val net: Int = 0)

/** Estatísticas por modo e dificuldade (jogos, vitórias, %); zerar com confirmação. */
class StatsViewModel(
    private val repository: StatsRepository,
    wallet: WalletRepository? = null,
    /** XP de desempenho (`docs/plano-xp.md`); `null` = sem XP (testes). */
    xp: XpRepository? = null,
    /** Configurações (`docs/plano-xp.md`, Fase 5): só para ler se já existe conta por e-mail guardada — nunca para
     * criar uma conta nova (ver [onlineXp]). `null` = sem leitura do nível do servidor (testes, ou online desligado). */
    settings: SettingsRepository? = null,
    /** Cliente do lobby do servidor configurado no Perfil, se houver; `null` = sem leitura do nível do servidor. */
    lobbyApi: LobbyApi? = null,
) : ViewModel() {
    private val xpRepository = xp

    /** Estatísticas ilegíveis aparecem zeradas (nunca derrubam o app). */
    val stats: StateFlow<GameStats> = repository.stats
        .catch { emit(GameStats()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, GameStats())

    /** §14.6 saldo atual e resultado total em moedas (recebido menos apostado) de todos os jogos apostados. */
    val coins: StateFlow<CoinsSummary> = (wallet?.let { w ->
        combine(w.wallet, w.lifetimeNet) { wallet, net -> CoinsSummary(wallet.balance, net) }
    } ?: flowOf(CoinsSummary()))
        .catch { emit(CoinsSummary()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, CoinsSummary())

    /** XP de desempenho (`docs/plano-xp.md`): nível acumulado e os "momentos" da última partida. */
    val xp: StateFlow<XpState> = (xpRepository?.state ?: flowOf(XpState()))
        .catch { emit(XpState()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, XpState())

    private val _onlineXp = MutableStateFlow<XpLevelView?>(null)

    /**
     * Nível de XP do SERVIDOR (Fase 5, `docs/plano-xp.md`, "Fronteira de confiança" — decisão de 01/12/2026): um
     * dado SEPARADO do nível local acima ([xp]), nunca somado nem combinado com ele. `null` enquanto não há
     * resultado (sem [settings]/[lobbyApi], sem conta por e-mail GUARDADA, ou falha de rede) — a tela então mostra
     * só o nível local, como antes desta extensão. Nunca cria uma conta nova para ler isto (diferente de
     * [com.gtranca.ui.online.OnlineAccount.call]): só lê se já existir uma conta por e-mail salva no aparelho.
     */
    val onlineXp: StateFlow<XpLevelView?> = _onlineXp.asStateFlow()

    init {
        if (settings != null && lobbyApi != null) {
            viewModelScope.launch {
                try {
                    val guest = settings.settings.first().onlineGuest
                    if (guest != null && guest.id.startsWith(AccountLimits.EMAIL_ID_PREFIX)) {
                        _onlineXp.value = lobbyApi.xpLevel(guest.token)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Falha de rede/servidor: a tela continua mostrando só o nível local, sem aviso novo.
                }
            }
        }
    }

    fun onReset() {
        viewModelScope.launch {
            try {
                repository.reset()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Falha de disco: os números continuam os de antes.
            }
            try {
                xpRepository?.reset()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Falha de disco: os números continuam os de antes.
            }
        }
    }
}

@Composable
fun StatsScreen(viewModel: StatsViewModel, persona: com.gtranca.game.Persona? = null, onBack: () -> Unit) {
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val coins by viewModel.coins.collectAsStateWithLifecycle()
    val xp by viewModel.xp.collectAsStateWithLifecycle()
    val onlineXp by viewModel.onlineXp.collectAsStateWithLifecycle()
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    // XP de desempenho (`docs/plano-xp.md`, extensão "histórico jogada a jogada"): carrossel entre os Jogos
    // guardados (até 5). Ordem de exibição invertida (mais recente primeiro, índice 0) para que o gesto padrão
    // do HorizontalPager (arrastar p/ esquerda avança a página) resulte em "esquerda = mais antigo, direita =
    // mais recente", como pedido pelo usuário — `xp.matches` continua guardado do mais antigo ao mais recente.
    val matchesByRecency = xp.matches.asReversed()
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        pageCount = { matchesByRecency.size.coerceAtLeast(1) },
    )
    val selectedMatch = matchesByRecency.getOrNull(pagerState.currentPage)
    var showMoves by rememberSaveable { mutableStateOf(false) }
    val motion = rememberHomeMotion()
    val pagerScope = rememberCoroutineScope()
    GBackground(Modifier.fillMaxSize().testTag("stats-screen")) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Image(
                painterResource(R.drawable.home_crest), null,
                Modifier.align(Alignment.CenterHorizontally).width(120.dp).aspectRatio(640f / 298f).homeCrest(motion),
            )
            GTitle(stringResource(R.string.stats_title), Modifier.semantics { heading() })
            // §14.6 moedas: saldo e resultado de todos os jogos apostados (zerar as estatísticas não mexe na carteira)
            GPanel(Modifier.fillMaxWidth().testTag("stats-coins")) {
                Text(stringResource(R.string.stats_coins_balance, coins.balance), style = MaterialTheme.typography.titleMedium, color = GColors.Gold, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(if (coins.net >= 0) R.string.stats_coins_net_gain else R.string.stats_coins_net_loss, kotlin.math.abs(coins.net)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (coins.net >= 0) GColors.Emerald else GColors.Ruby,
                )
            }
            // XP de desempenho (`docs/plano-xp.md`, Extensão 2, Fase 6): nível acumulado no lugar do antigo botão
            // "Informações do Jogo" (modal removido; o conteúdo dele passa a viver direto nesta tela) e, se houver
            // Jogo guardado, a análise completa do Jogo mostrado no carrossel.
            GPanel(Modifier.fillMaxWidth().testTag("stats-xp")) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.stats_xp_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = GColors.Champagne)
                    Text(
                        // Extensão 8 (`docs/plano-xp.md`, 29/11/2026): nível em estrelas, combinando o nível do
                        // Médio e o do Difícil (`XpState.stars`); "—" sem XP nenhum ainda.
                        xp.stars?.let { stringResource(R.string.stats_xp_level_stars, "★".repeat(it)) } ?: stringResource(R.string.stats_xp_level_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = GColors.Ivory,
                    )
                }
                // Extensão 10 (`docs/plano-xp.md`, 30/11/2026): os dois níveis que compõem as estrelas acima, por
                // extenso — pedido do usuário para ver o número de cada métrica, não só o resumo em estrelas.
                Text(
                    stringResource(R.string.stats_xp_level_detail, formatXpLevel(xp.mediumLevel), formatXpLevel(xp.hardLevel)),
                    style = MaterialTheme.typography.bodySmall,
                    color = GColors.Steel,
                    modifier = Modifier.testTag("stats-xp-level-detail"),
                )
                // Fase 5 (`docs/plano-xp.md`, "Fronteira de confiança", 01/12/2026): nível do SERVIDOR (só Jogos
                // online verificados), SEPARADO do nível local acima — nunca somado. `null` sem conta por e-mail
                // guardada (a maioria dos jogadores, só offline/local): a linha simplesmente não aparece.
                onlineXp?.let { level ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.stats_xp_online_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = GColors.Champagne)
                        Text(
                            level.stars?.let { stringResource(R.string.stats_xp_level_stars, "★".repeat(it)) } ?: stringResource(R.string.stats_xp_level_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = GColors.Ivory,
                        )
                    }
                    Text(
                        stringResource(R.string.stats_xp_level_detail, formatXpLevel(level.mediumLevel), formatXpLevel(level.hardLevel)),
                        style = MaterialTheme.typography.bodySmall,
                        color = GColors.Steel,
                        modifier = Modifier.testTag("stats-xp-online-level-detail"),
                    )
                }
                if (selectedMatch != null) {
                    val matchCount = matchesByRecency.size
                    Text(
                        pluralStringResource(R.plurals.stats_xp_analyze_title, matchCount, matchCount),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = GColors.Gold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(stringResource(R.string.stats_xp_when, formatPlayedAt(selectedMatch.playedAt)), color = GColors.Ivory)
                    Text(
                        stringResource(
                            if (hasOtherHumans(selectedMatch)) R.string.stats_xp_type_multiplayer else R.string.stats_xp_type,
                            modeLabel(selectedMatch.mode),
                        ),
                        color = GColors.Ivory,
                    )
                    // Extensão 10 (`docs/plano-xp.md`, 30/11/2026): nota do jogador NESTE Jogo, pelas duas
                    // métricas — média das decisões pontuadas por cada uma (nem toda decisão tem as duas, Extensão
                    // 4/5); "—" sem nenhuma decisão pontuada por aquela métrica (Jogo antigo, ou Difícil ainda sem
                    // nenhuma nota concluída a tempo).
                    Text(
                        stringResource(
                            R.string.stats_xp_game_note,
                            formatMatchNote(selectedMatch.decisions) { it.quality },
                            formatMatchNote(selectedMatch.decisions) { it.hardQuality },
                        ),
                        color = GColors.Ivory,
                        modifier = Modifier.testTag("stats-xp-game-note"),
                    )
                    MatchTeamsTable(selectedMatch, persona)
                    Text(
                        stringResource(R.string.stats_xp_performance_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = GColors.Champagne,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (matchesByRecency.size > 1) {
                        // XP de desempenho (`docs/plano-xp.md`, extensão "histórico jogada a jogada"): carrossel
                        // só aparece com mais de um Jogo guardado.
                        androidx.compose.foundation.pager.HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxWidth(),
                        ) { page ->
                            val pageMatch = matchesByRecency[page]
                            if (pageMatch.decisions.isNotEmpty()) {
                                val tag = if (page == pagerState.currentPage) "stats-xp-chart" else "stats-xp-chart-$page"
                                StatsLineChart(
                                    pageMatch.decisions,
                                    onClick = { showMoves = true },
                                    modifier = Modifier.fillMaxWidth().testTag(tag),
                                )
                            }
                        }
                    } else if (selectedMatch.decisions.isNotEmpty()) {
                        StatsLineChart(
                            selectedMatch.decisions,
                            onClick = { showMoves = true },
                            modifier = Modifier.fillMaxWidth().testTag("stats-xp-chart"),
                        )
                    }
                    MatchRoundsTable(selectedMatch)
                    if (matchesByRecency.size > 1) {
                        // Indicador numerado do mais antigo (1) ao mais recente (total), junto com os botões
                        // explícitos de navegação (além do gesto de arrastar que já existia no gráfico acima).
                        val total = matchesByRecency.size
                        val position = total - pagerState.currentPage
                        val playedAt = formatPlayedAt(selectedMatch.playedAt)
                        val pagerDescription = stringResource(R.string.stats_xp_pager_description, position, total, playedAt)
                        Text(
                            stringResource(R.string.stats_xp_pager_label, position, total, playedAt),
                            style = MaterialTheme.typography.labelMedium,
                            color = GColors.Steel,
                            modifier = Modifier
                                .testTag("stats-xp-pager")
                                .semantics { contentDescription = pagerDescription },
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(
                                onClick = {
                                    val previousPage = (pagerState.currentPage + 1).coerceAtMost(matchesByRecency.size - 1)
                                    pagerScope.launch { pagerState.animateScrollToPage(previousPage) }
                                },
                                enabled = pagerState.currentPage < matchesByRecency.size - 1,
                                modifier = Modifier.testTag("stats-xp-game-previous"),
                            ) { Text(stringResource(R.string.stats_xp_game_previous)) }
                            TextButton(
                                onClick = {
                                    val nextPage = (pagerState.currentPage - 1).coerceAtLeast(0)
                                    pagerScope.launch { pagerState.animateScrollToPage(nextPage) }
                                },
                                enabled = pagerState.currentPage > 0,
                                modifier = Modifier.testTag("stats-xp-game-next"),
                            ) { Text(stringResource(R.string.stats_xp_game_next)) }
                        }
                    }
                }
            }
            GameMode.entries.forEach { mode ->
                GPanel(Modifier.fillMaxWidth().testTag("stats-${mode.name.lowercase()}")) {
                    Text(
                        stringResource(if (mode == GameMode.DUPLAS) R.string.mode_duplas_short else R.string.mode_individual),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                        color = GColors.Champagne,
                    )
                    val lines = Difficulty.entries.map { stats.line(mode, it.id) }
                    WinRing(lines.sumOf { it.wins }, lines.sumOf { it.games })
                    if (lines.any { it.games > 0 }) {
                        StatsBarChart(
                            Difficulty.entries.map { stringResource(it.labelRes()) },
                            lines.map { it.games },
                            lines.map { it.wins },
                            Modifier.testTag("stats-chart-${mode.name.lowercase()}"),
                        )
                    }
                    StatsRow(
                        stringResource(R.string.stats_difficulty),
                        listOf(stringResource(R.string.stats_games), stringResource(R.string.stats_wins), stringResource(R.string.stats_percent)),
                        bold = true,
                    )
                    HorizontalDivider(color = GColors.Divider, thickness = 2.dp)
                    Difficulty.entries.forEach { difficulty ->
                        val line = stats.line(mode, difficulty.id)
                        StatsRow(
                            stringResource(difficulty.labelRes()),
                            listOf(line.games.toString(), line.wins.toString(), if (line.games == 0) "—" else "${line.winPercent}%"),
                            winsColor = GColors.Emerald,
                        )
                    }
                }
            }
            Text(stringResource(R.string.stats_defeats_note), style = MaterialTheme.typography.bodySmall, color = GColors.OnTable)
            GButton(
                onClick = { confirmReset = true },
                kind = GButtonKind.DangerOutline,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("stats-reset"),
            ) { Text(stringResource(R.string.stats_reset)) }
            GButton(onBack, Modifier.heightIn(min = 48.dp), kind = GButtonKind.Text) { Text(stringResource(R.string.back)) }
        }
    }
    if (confirmReset) {
        GMessage(
            title = stringResource(R.string.stats_reset_title),
            text = stringResource(R.string.stats_reset_text),
            illustration = MessageIllustration.Trash,
            tone = MessageTone.Danger,
            confirmText = stringResource(R.string.stats_reset_confirm),
            onConfirm = {
                confirmReset = false
                viewModel.onReset()
            },
            confirmTag = "stats-reset-confirm",
            dismissText = stringResource(R.string.cancel),
            onDismissRequest = { confirmReset = false },
        )
    }
    // XP de desempenho (`docs/plano-xp.md`, Extensão 2, correção 29/11/2026): tela única e rolável com todas as
    // jogadas reais do Jogo mostrado — sem modal de detalhe separado.
    if (showMoves && selectedMatch != null) {
        MatchMovesDialog(
            match = selectedMatch,
            persona = persona ?: com.gtranca.game.Persona(stringResource(R.string.side_you)),
            name = persona?.fullName ?: stringResource(R.string.side_you),
            onDismiss = { showMoves = false },
        )
    }
}

@Composable
private fun StatsRow(label: String, values: List<String>, bold: Boolean = false, winsColor: Color = Color.Unspecified) {
    val weight = if (bold) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1.4f), fontWeight = weight)
        values.forEachIndexed { i, value ->
            val color = if (i == 1) winsColor else Color.Unspecified
            Text(value, Modifier.weight(1f), fontWeight = if (i == 1 && !bold) FontWeight.Bold else weight, color = color, textAlign = TextAlign.End)
        }
    }
}

/** Anel de progresso: vitórias (ouro) × derrotas (bordô) do modo, com o total de vitórias grande no meio. */
@Composable
private fun WinRing(wins: Int, games: Int) {
    val fraction = if (games == 0) 0f else wins.toFloat() / games
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.matchParentSize()) {
                val stroke = 9.dp.toPx()
                val inset = stroke / 2
                val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
                val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
                drawArc(if (games == 0) GColors.IndigoLight else GColors.Bordeaux, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                if (fraction > 0f) drawArc(GoldBrush, -90f, 360f * fraction, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Text(
                wins.toString(),
                style = goldTitleStyle(MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = TabularNums)),
            )
        }
        Column {
            Text(stringResource(R.string.stats_wins), color = GColors.Gold, fontWeight = FontWeight.Bold)
            Text(
                "${stringResource(R.string.stats_games)}: $games" + if (games > 0) " · ${(fraction * 100).toInt()}%" else "",
                color = GColors.Steel,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TabularNums),
            )
        }
    }
}

/** Cores das séries do gráfico (validadas para daltonismo sobre o índigo). */
private val ChartGames = Color(0xFF6EB8EC)
private val ChartWins = Color(0xFFC8921A)

/** Cor da linha do gráfico de XP de desempenho (nota do Médio). */
private val ChartXp = Color(0xFF7ED957)

/** Extensão 4 (`docs/plano-xp.md`): cor fixa da nota do Difícil — no gráfico e junto da nota do Médio no modal de jogadas. */
private val ChartXpHard = GColors.Gold

/**
 * Barras agrupadas por dificuldade: jogos (azul) e vitórias (ouro), com o valor sobre cada barra e
 * legenda; a tabela logo abaixo traz os mesmos números.
 */
@Composable
private fun StatsBarChart(labels: List<String>, games: List<Int>, wins: List<Int>, modifier: Modifier = Modifier) {
    val gamesLabel = stringResource(R.string.stats_games)
    val winsLabel = stringResource(R.string.stats_wins)
    val description = labels.indices.joinToString("; ") { "${labels[it]}: $gamesLabel ${games[it]}, $winsLabel ${wins[it]}" }
    val max = (games.maxOrNull() ?: 0).coerceAtLeast(1)
    val numbers = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularNums)
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = description }, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            listOf(ChartGames to gamesLabel, ChartWins to winsLabel).forEach { (color, label) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
                    Text(label, style = MaterialTheme.typography.labelSmall, color = GColors.Steel)
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(120.dp), verticalAlignment = Alignment.Bottom) {
            labels.indices.forEach { i ->
                Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.Bottom) {
                    listOf(games[i] to ChartGames, wins[i] to ChartWins).forEach { (value, color) ->
                        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(value.toString(), style = numbers, color = GColors.Ivory)
                            Box(
                                Modifier
                                    .width(18.dp)
                                    .fillMaxHeight(0.8f * value / max)
                                    .heightIn(min = 1.dp)
                                    .background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)),
                            )
                        }
                    }
                }
            }
        }
        // Linha de base e rótulos das dificuldades.
        Box(Modifier.fillMaxWidth().height(1.dp).background(GColors.Steel.copy(alpha = 0.4f)))
        Row(Modifier.fillMaxWidth()) {
            labels.forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = GColors.Steel, textAlign = TextAlign.Center) }
        }
    }
}

/**
 * XP de desempenho (`docs/plano-xp.md`, extensão "histórico jogada a jogada"): linha dos "momentos" (qualidade
 * de cada jogada, 0 a 100) do Jogo mostrado, na ordem em que aconteceram, com uma **divisória vertical fina** em
 * cada início de Partida ([XpDecision.roundNumber] mudando). Eixo Y fixo em 0..100 (linha de base e topo); eixo
 * X é só a ordem das decisões, sem rótulo (não é tempo real). O gráfico inteiro é **tocável** (sem tooltip por
 * ponto): qualquer toque chama [onClick], que abre a lista de jogadas.
 *
 * Extensão 4 (`docs/plano-xp.md`, 29/11/2026): quando pelo menos uma decisão já tem
 * [com.gtranca.data.XpDecision.hardQuality], ganha uma **segunda linha dourada** com a nota do Difícil (e a
 * legenda acima explicando as duas cores) — só liga os pontos que já têm nota; um buraco onde falta (jogada
 * recém-avaliada ainda em segundo plano, ou Jogo antigo), sem interpolar.
 *
 * Extensão 5 (`docs/plano-xp.md`, 29/11/2026): [decisions] pode trazer decisões forçadas (sem nota do Médio,
 * gravadas para o modal de jogadas) — este gráfico continua mostrando só os **momentos avaliáveis** (filtra por
 * `quality != null` antes de montar os pontos e as divisórias), igual a antes da extensão.
 */
@Composable
private fun StatsLineChart(allDecisions: List<com.gtranca.data.XpDecision>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val decisions = allDecisions.filter { it.quality != null }
    val description = stringResource(R.string.stats_xp_chart_description, decisions.size)
    val values = decisions.map { it.quality!! }
    val hardValues = decisions.map { it.hardQuality }
    val hasHard = hardValues.any { it != null }
    val mediumLabel = stringResource(R.string.stats_xp_chart_legend_medium)
    val hardLabel = stringResource(R.string.stats_xp_chart_legend_hard)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (hasHard) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                listOf(ChartXp to mediumLabel, ChartXpHard to hardLabel).forEach { (color, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(10.dp).background(color, RoundedCornerShape(2.dp)))
                        Text(label, style = MaterialTheme.typography.labelSmall, color = GColors.Steel)
                    }
                }
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clickable(onClickLabel = description) { onClick() }
                .semantics { contentDescription = description },
        ) {
            val axisStroke = 1.dp.toPx()
            drawLine(
                GColors.Steel.copy(alpha = 0.4f),
                androidx.compose.ui.geometry.Offset(0f, size.height),
                androidx.compose.ui.geometry.Offset(size.width, size.height),
                axisStroke,
            )
            drawLine(
                GColors.Steel.copy(alpha = 0.2f),
                androidx.compose.ui.geometry.Offset(0f, 0f),
                androidx.compose.ui.geometry.Offset(size.width, 0f),
                axisStroke,
            )
            fun yOf(value: Double): Float = size.height * (1f - (value / 100.0).toFloat().coerceIn(0f, 1f))
            if (values.size == 1) {
                drawCircle(ChartXp, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2f, yOf(values[0])))
                hardValues[0]?.let { drawCircle(ChartXpHard, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width / 2f, yOf(it))) }
            } else if (values.size > 1) {
                val stepX = size.width / (values.size - 1)
                // §3.7 divisória nos índices onde a Partida muda (início de uma nova Partida).
                for (i in 1 until decisions.size) {
                    if (decisions[i].roundNumber != decisions[i - 1].roundNumber) {
                        val x = stepX * (i - 0.5f)
                        drawLine(
                            GColors.Steel.copy(alpha = 0.3f),
                            androidx.compose.ui.geometry.Offset(x, 0f),
                            androidx.compose.ui.geometry.Offset(x, size.height),
                            axisStroke,
                        )
                    }
                }
                val path = androidx.compose.ui.graphics.Path()
                values.forEachIndexed { i, value ->
                    val point = androidx.compose.ui.geometry.Offset(stepX * i, yOf(value))
                    if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                drawPath(path, ChartXp, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                if (hasHard) {
                    // Um `moveTo` por início de trecho contínuo: os buracos (nota ainda não calculada) não ligam.
                    val hardPath = androidx.compose.ui.graphics.Path()
                    var segmentOpen = false
                    hardValues.forEachIndexed { i, value ->
                        if (value == null) {
                            segmentOpen = false
                        } else {
                            val point = androidx.compose.ui.geometry.Offset(stepX * i, yOf(value))
                            if (segmentOpen) hardPath.lineTo(point.x, point.y) else hardPath.moveTo(point.x, point.y)
                            segmentOpen = true
                        }
                    }
                    drawPath(hardPath, ChartXpHard, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
    }
}
