package com.gtranca.ui.online

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gtranca.R
import com.gtranca.data.SettingsRepository
import com.gtranca.engine.RuleSet
import com.gtranca.game.Tables
import com.gtranca.game.isAsciiDigits
import com.gtranca.game.parseTargetScore
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.LobbyLimits
import com.gtranca.online.contracts.Punicao
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TempoDeJogada
import com.gtranca.online.contracts.Visibilidade
import com.gtranca.ui.tables.BottomButton
import com.gtranca.ui.tables.RulesChoice
import com.gtranca.ui.tables.RulesDetailsDialog
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.tables.rulesName
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GChoiceChip
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * §18.2 (09/12/2026, docs/telas-app.md 3.21d) "Criar mesa": o jogador escolhe as opções da própria mesa (modo,
 * nível dos robôs, aposta, pontuação-alvo, regras, boosters de skill, tempo de jogada, punição de abandono) em vez
 * de entrar numa mesa padrão do servidor. A visibilidade não aparece aqui: "nesta versão" só existe PRIVADA, igual
 * às mesas do servidor (ver [TableRules.visibilidade]). As regras reaproveitam o mesmo editor e o mesmo perfil
 * personalizado do jogador usados em "Iniciar novo jogo" (3.2, [com.gtranca.ui.tables.RulesChoice]) — uma só
 * "Minhas regras" por jogador, não uma por mesa.
 */
data class OnlineCreateTableUiState(
    val mode: TableMode = TableMode.DUPLAS,
    val targetText: String = "1500",
    val bet: Int = OnlineBetTiers.betsFor(BotLevel.FACIL).first(),
    val skillBoostersAllowed: Boolean = true,
    val tempoDeJogada: TempoDeJogada = TempoDeJogada.QUINZE_MINUTOS,
    val punicao: Punicao = Punicao.PERDE_APOSTA,
    val robotLevel: BotLevel = BotLevel.FACIL,
    val rulesChoice: RulesChoice = RulesChoice.CLASSICA,
    /** Regras personalizadas do jogador (§14.4): a mesma "Minhas regras" de "Iniciar novo jogo" (3.2). */
    val customRules: RuleSet = Tables.defaultCustomRules("Minhas regras"),
    val creating: Boolean = false,
    val problem: OnlineProblem? = null,
    /** Mesa criada com sucesso: a tela abre a Mesa online dela e chama [OnlineCreateTableViewModel.onCreatedHandled]. */
    val createdId: String? = null,
) {
    val targetScore: Int? get() = parseTargetScore(targetText)?.takeIf { it <= LobbyLimits.MAX_TARGET_SCORE }

    /** Só dígitos, mas maior que o limite do servidor (mensagem diferente de "não é um número"). */
    val targetTooLarge: Boolean get() = targetScore == null && targetText.trim().isValidDigits()

    /** Os três valores de aposta do nível de robôs atual (ver [OnlineBetTiers]). */
    val bets: List<Int> get() = OnlineBetTiers.betsFor(robotLevel)

    val rules: RuleSet
        get() = when (rulesChoice) {
            RulesChoice.CLASSICA -> RuleSet.CLASSICA
            RulesChoice.PAULISTA -> RuleSet.PAULISTA
            RulesChoice.SUPER_TRANCA -> RuleSet.SUPER_TRANCA
            RulesChoice.CUSTOM -> customRules
        }

    val canCreate: Boolean get() = targetScore != null && !creating
}

private fun String.isValidDigits() = isAsciiDigits() && trimStart('0').isNotEmpty()

/**
 * Os três valores de aposta de cada nível dos robôs online, pedido pelo usuário em 09/12/2026 (não é a mesma tabela
 * de [com.gtranca.engine.Coins.STAKES_BY_LEVEL], que é da economia local contra os robôs). Ao trocar de nível a
 * aposta mantém o **mesmo índice** (1º, 2º ou 3º valor), igual à tela local (3.2, §14.6).
 */
private object OnlineBetTiers {
    private val BY_LEVEL: Map<BotLevel, List<Int>> = mapOf(
        BotLevel.FACIL to listOf(100, 150, 200),
        BotLevel.MEDIO to listOf(250, 400, 600),
        BotLevel.DIFICIL to listOf(650, 800, 1000),
    )

    fun betsFor(level: BotLevel): List<Int> = BY_LEVEL.getValue(level)
}

/**
 * Codifica/decodifica [RuleSet] em [TableRules.rulesJson] (§18.2): o lobby trata esse campo como opaco, só o
 * game-service o decodifica ([com.gtranca.online.game] `TableRules.ruleSetOrThrow`, já pronto, lenient). Sem os
 * valores padrão (iguais à Clássica), a Clássica codifica em `"{}"`, igual à convenção já usada em
 * `SERVER_TABLE_RULES` (`online/lobby-service`).
 */
private val ruleSetJson = Json { encodeDefaults = false }

/** [OnlineCreateTableViewModel.onCreate] só chama o servidor com um [OnlineCreateTableUiState.canCreate] verdadeiro. */
class OnlineCreateTableViewModel(
    private val account: OnlineAccount,
    private val settings: SettingsRepository? = null,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineCreateTableUiState())
    val uiState: StateFlow<OnlineCreateTableUiState> = _uiState.asStateFlow()

    fun onModeChange(mode: TableMode) = _uiState.update { it.copy(mode = mode) }
    fun onTargetChange(text: String) = _uiState.update { it.copy(targetText = text) }
    fun onBetChange(bet: Int) = _uiState.update { if (bet in it.bets) it.copy(bet = bet) else it }
    fun onSkillBoostersChange(allowed: Boolean) = _uiState.update { it.copy(skillBoostersAllowed = allowed) }
    fun onTempoChange(tempo: TempoDeJogada) = _uiState.update { it.copy(tempoDeJogada = tempo) }
    fun onPunicaoChange(punicao: Punicao) = _uiState.update { it.copy(punicao = punicao) }
    fun onRulesChange(choice: RulesChoice) = _uiState.update { it.copy(rulesChoice = choice) }

    /** Trocar o nível mantém o **mesmo índice** de aposta (3.2, §14.6). */
    fun onRobotLevelChange(level: BotLevel) = _uiState.update {
        val index = it.bets.indexOf(it.bet).coerceAtLeast(0)
        it.copy(robotLevel = level, bet = OnlineBetTiers.betsFor(level)[index])
    }

    /** Relê as regras personalizadas (voltando do editor, 09/12/2026) e, se [select], deixa "Personalizada" escolhida. */
    fun reloadCustomRules(select: Boolean) {
        val repo = settings ?: return
        viewModelScope.launch {
            val stored = safely { repo.settings.first() }?.customRules
            _uiState.update {
                it.copy(
                    customRules = stored ?: it.customRules,
                    rulesChoice = if (select) RulesChoice.CUSTOM else it.rulesChoice,
                )
            }
        }
    }

    /** *Tentar de novo*: repete a mesma criação (os campos digitados continuam valendo). */
    fun retry() = onCreate()

    fun onCreate() {
        val s = _uiState.value
        val target = s.targetScore ?: return
        if (s.creating) return
        _uiState.update { it.copy(creating = true, problem = null) }
        val rules = TableRules(
            mode = s.mode, rulesJson = ruleSetJson.encodeToString(RuleSet.serializer(), s.rules), targetScore = target, bet = s.bet,
            skillBoostersAllowed = s.skillBoostersAllowed, tempoDeJogada = s.tempoDeJogada,
            punicao = s.punicao, visibilidade = Visibilidade.PRIVADA, robotLevel = s.robotLevel,
        )
        viewModelScope.launch {
            attempt { account.call { api, guest -> api.createTable(guest.token, rules) } }.fold(
                onSuccess = { table -> _uiState.update { it.copy(creating = false, createdId = table.id) } },
                onFailure = { e -> _uiState.update { it.copy(creating = false, problem = e.problem()) } },
            )
        }
    }

    fun onCreatedHandled() = _uiState.update { it.copy(createdId = null) }

    /** E/S que falha não derruba a tela: vale como "nada" (mesmo padrão de [com.gtranca.ui.home.HomeViewModel]). */
    private suspend fun <T> safely(block: suspend () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}

@Composable
fun OnlineCreateTableScreen(
    viewModel: OnlineCreateTableViewModel,
    onCreated: (String) -> Unit,
    onCustomize: () -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showDetails by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.createdId) {
        state.createdId?.let {
            viewModel.onCreatedHandled()
            onCreated(it)
        }
    }
    TableFrame(
        stringResource(R.string.online_create_title),
        "online-create-screen",
        bottom = {
            BottomButton(stringResource(R.string.back), "online-create-back", GButtonKind.Text, onClick = onBack)
            BottomButton(
                stringResource(R.string.online_create), "online-create-submit", GButtonKind.Primary,
                enabled = state.canCreate, onClick = viewModel::onCreate,
            )
        },
        online = true,
    ) {
        state.problem?.let { problem ->
            ProblemText(problem, "online-create-error")
            GButton(viewModel::retry, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("online-create-retry"), kind = GButtonKind.Secondary) {
                Text(stringResource(R.string.online_retry))
            }
        }
        CreateSection(stringResource(R.string.home_mode)) {
            GChoiceChip(
                stringResource(R.string.mode_individual), state.mode == TableMode.INDIVIDUAL,
                { viewModel.onModeChange(TableMode.INDIVIDUAL) }, Modifier.weight(1f).testTag("mode-individual"),
            )
            GChoiceChip(
                stringResource(R.string.mode_duplas_short), state.mode == TableMode.DUPLAS,
                { viewModel.onModeChange(TableMode.DUPLAS) }, Modifier.weight(1f).testTag("mode-duplas"),
            )
        }
        CreateSection(stringResource(R.string.online_robot_level)) {
            BotLevel.entries.forEach { level ->
                GChoiceChip(
                    stringResource(level.textRes()), state.robotLevel == level, { viewModel.onRobotLevelChange(level) },
                    Modifier.weight(1f).testTag("online-create-robots-${level.name.lowercase()}"),
                )
            }
        }
        CreateSection(stringResource(R.string.create_stake)) {
            // Valores fixos por nível dos robôs (pedido 09/12/2026), igual à tela local (3.2, §14.6).
            state.bets.forEach { bet ->
                GChoiceChip(
                    state.bet == bet, { viewModel.onBetChange(bet) }, Modifier.weight(1f).testTag("online-create-bet-$bet"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Image(painterResource(R.drawable.coin_bag_small), null, Modifier.size(20.dp))
                        Text(
                            bet.toString(),
                            color = if (state.bet == bet) GColors.Ivory else GColors.Steel,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
        CreateSection(stringResource(R.string.create_rules)) {
            GChoiceChip(
                RuleSet.CLASSICA.name, state.rulesChoice == RulesChoice.CLASSICA,
                { viewModel.onRulesChange(RulesChoice.CLASSICA) }, Modifier.weight(1f).testTag("online-create-rules-classic"),
            )
            GChoiceChip(
                RuleSet.PAULISTA.name, state.rulesChoice == RulesChoice.PAULISTA,
                { viewModel.onRulesChange(RulesChoice.PAULISTA) }, Modifier.weight(1f).testTag("online-create-rules-paulista"),
            )
            GChoiceChip(
                RuleSet.SUPER_TRANCA.name, state.rulesChoice == RulesChoice.SUPER_TRANCA,
                { viewModel.onRulesChange(RulesChoice.SUPER_TRANCA) }, Modifier.weight(1f).testTag("online-create-rules-super-tranca"),
            )
            // §14.4 "Personalizada" sempre abre o editor; ao salvar, volta com ela escolhida (ver reloadCustomRules).
            GChoiceChip(
                stringResource(R.string.rules_custom), state.rulesChoice == RulesChoice.CUSTOM, onCustomize,
                Modifier.weight(1f).testTag("online-create-rules-custom"),
            )
        }
        // §14.4 o resumo das regras não fica na tela: este botão discreto o abre num modal (mesmo de 3.2).
        TextButton(onClick = { showDetails = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("online-create-rules-details")) {
            Text(stringResource(R.string.rules_view_details), style = MaterialTheme.typography.labelLarge, color = GColors.Gold)
        }
        OutlinedTextField(
            value = state.targetText,
            onValueChange = viewModel::onTargetChange,
            label = { Text(stringResource(R.string.home_target)) },
            isError = state.targetScore == null,
            supportingText = when {
                state.targetScore != null -> null
                state.targetTooLarge -> {
                    { Text(stringResource(R.string.home_target_too_large, LobbyLimits.MAX_TARGET_SCORE)) }
                }
                else -> {
                    { Text(stringResource(R.string.home_target_error)) }
                }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("online-create-target"),
        )
        CreateSection(stringResource(R.string.create_skill_boosters)) {
            GChoiceChip(
                stringResource(R.string.skill_boosters_on), state.skillBoostersAllowed,
                { viewModel.onSkillBoostersChange(true) }, Modifier.weight(1f).testTag("skill-boosters-on"),
            )
            GChoiceChip(
                stringResource(R.string.skill_boosters_off), !state.skillBoostersAllowed,
                { viewModel.onSkillBoostersChange(false) }, Modifier.weight(1f).testTag("skill-boosters-off"),
            )
        }
        CreateSection(stringResource(R.string.online_time_limit)) {
            TempoDeJogada.entries.forEach { tempo ->
                GChoiceChip(
                    stringResource(tempo.textRes()), state.tempoDeJogada == tempo, { viewModel.onTempoChange(tempo) },
                    Modifier.weight(1f).testTag("online-create-time-${tempo.name.lowercase()}"),
                )
            }
        }
        CreateSection(stringResource(R.string.online_penalty)) {
            Punicao.entries.forEach { punicao ->
                GChoiceChip(
                    stringResource(punicao.textRes()), state.punicao == punicao, { viewModel.onPunicaoChange(punicao) },
                    Modifier.weight(1f).testTag("online-create-penalty-${punicao.name.lowercase()}"),
                )
            }
        }
    }
    if (showDetails) {
        RulesDetailsDialog(rulesName(state.rules), state.rules, state.targetScore ?: state.rules.targetScore) { showDetails = false }
    }
}

@Composable
private fun CreateSection(title: String, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), content = content)
    }
}
