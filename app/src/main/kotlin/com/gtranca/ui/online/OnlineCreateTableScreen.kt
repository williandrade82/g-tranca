package com.gtranca.ui.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gtranca.R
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
import com.gtranca.ui.tables.TableFrame
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GChoiceChip
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.Spacing
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * §18.2 (09/12/2026, docs/telas-app.md 3.21d) "Criar mesa": o jogador escolhe as opções da própria mesa (modo,
 * pontuação-alvo, aposta, boosters de skill, tempo de jogada, punição de abandono, nível dos robôs) em vez de
 * entrar numa mesa padrão do servidor (regras fixas). A visibilidade não aparece aqui: "nesta versão" só existe
 * PRIVADA, igual às mesas do servidor (ver [TableRules.visibilidade]).
 */
data class OnlineCreateTableUiState(
    val mode: TableMode = TableMode.DUPLAS,
    val targetText: String = "1500",
    val betText: String = "50",
    val skillBoostersAllowed: Boolean = true,
    val tempoDeJogada: TempoDeJogada = TempoDeJogada.QUINZE_MINUTOS,
    val punicao: Punicao = Punicao.PERDE_APOSTA,
    val robotLevel: BotLevel = BotLevel.FACIL,
    val creating: Boolean = false,
    val problem: OnlineProblem? = null,
    /** Mesa criada com sucesso: a tela abre a Mesa online dela e chama [OnlineCreateTableViewModel.onCreatedHandled]. */
    val createdId: String? = null,
) {
    val targetScore: Int? get() = parseTargetScore(targetText)?.takeIf { it <= LobbyLimits.MAX_TARGET_SCORE }

    /** Só dígitos, mas maior que o limite do servidor (mensagem diferente de "não é um número"). */
    val targetTooLarge: Boolean get() = targetScore == null && targetText.trim().isValidDigits()

    val bet: Int? get() = betText.trim().takeIf { it.isAsciiDigits() }?.toIntOrNull()?.takeIf { it <= LobbyLimits.MAX_BET }
    val betTooLarge: Boolean get() = bet == null && betText.trim().isValidDigits()

    val canCreate: Boolean get() = targetScore != null && bet != null && !creating
}

private fun String.isValidDigits() = isAsciiDigits() && trimStart('0').isNotEmpty()

/** [OnlineCreateTableViewModel.onCreate] só chama o servidor com um [OnlineCreateTableUiState.canCreate] verdadeiro. */
class OnlineCreateTableViewModel(private val account: OnlineAccount) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineCreateTableUiState())
    val uiState: StateFlow<OnlineCreateTableUiState> = _uiState.asStateFlow()

    fun onModeChange(mode: TableMode) = _uiState.update { it.copy(mode = mode) }
    fun onTargetChange(text: String) = _uiState.update { it.copy(targetText = text) }
    fun onBetChange(text: String) = _uiState.update { it.copy(betText = text) }
    fun onSkillBoostersChange(allowed: Boolean) = _uiState.update { it.copy(skillBoostersAllowed = allowed) }
    fun onTempoChange(tempo: TempoDeJogada) = _uiState.update { it.copy(tempoDeJogada = tempo) }
    fun onPunicaoChange(punicao: Punicao) = _uiState.update { it.copy(punicao = punicao) }
    fun onRobotLevelChange(level: BotLevel) = _uiState.update { it.copy(robotLevel = level) }

    /** *Tentar de novo*: repete a mesma criação (os campos digitados continuam valendo). */
    fun retry() = onCreate()

    fun onCreate() {
        val s = _uiState.value
        val target = s.targetScore ?: return
        val bet = s.bet ?: return
        if (s.creating) return
        _uiState.update { it.copy(creating = true, problem = null) }
        val rules = TableRules(
            mode = s.mode, rulesJson = "{}", targetScore = target, bet = bet,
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
}

@Composable
fun OnlineCreateTableScreen(
    viewModel: OnlineCreateTableViewModel,
    onCreated: (String) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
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
        OutlinedTextField(
            value = state.betText,
            onValueChange = viewModel::onBetChange,
            label = { Text(stringResource(R.string.create_stake)) },
            isError = state.bet == null,
            supportingText = when {
                state.bet != null -> null
                state.betTooLarge -> {
                    { Text(stringResource(R.string.home_target_too_large, LobbyLimits.MAX_BET)) }
                }
                else -> {
                    { Text(stringResource(R.string.online_create_bet_error)) }
                }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("online-create-bet"),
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
        CreateSection(stringResource(R.string.online_robot_level)) {
            BotLevel.entries.forEach { level ->
                GChoiceChip(
                    stringResource(level.textRes()), state.robotLevel == level, { viewModel.onRobotLevelChange(level) },
                    Modifier.weight(1f).testTag("online-create-robots-${level.name.lowercase()}"),
                )
            }
        }
    }
}

@Composable
private fun CreateSection(title: String, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = GColors.Champagne)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), content = content)
    }
}
