package com.gtranca.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.game.BotCharacter
import com.gtranca.game.BotLevel
import com.gtranca.game.BotProfile
import com.gtranca.game.HardEvalMonitor
import com.gtranca.ui.persona.Pose
import com.gtranca.ui.persona.characterRes
import kotlinx.coroutines.delay

/** Personagem fixo do indicador (Extensão 9): só o ícone do indicador global, não liga a nenhum jogador real. */
private val ThinkingCharacter = BotCharacter(BotProfile.SOBRIO, BotLevel.SENIOR)

/**
 * Indicador flutuante "robô pensando" (`docs/plano-xp.md`, Extensão 9, 30/11/2026): visível no canto inferior
 * direito de qualquer tela enquanto há avaliação do Difícil pendente em segundo plano
 * ([HardEvalMonitor]) — a fila sobrevive ao fechar a tela do jogo (Extensão 7), então sem isto o jogador não tinha
 * como saber que ainda havia cálculo rodando ali. Toque abre a lista das jogadas em fila/calculando, com o
 * progresso estimado (quando há base para estimar) de quem já começou.
 */
@Composable
fun HardEvalIndicator(modifier: Modifier = Modifier) {
    val tasks by HardEvalMonitor.tasks.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    // Fila esvaziou com o diálogo aberto: fecha, para não reabrir sozinho na próxima vez que o indicador aparecer.
    LaunchedEffect(tasks.isEmpty()) { if (tasks.isEmpty()) expanded = false }
    if (tasks.isEmpty()) return
    Box(
        modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(GColors.Midnight.copy(alpha = 0.85f))
            .clickable { expanded = true }
            .testTag("hard-eval-indicator"),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator(Modifier.size(48.dp), color = GColors.Gold, strokeWidth = 3.dp)
        Image(
            painterResource(characterRes(ThinkingCharacter, Pose.PENSADOR)),
            contentDescription = stringResource(R.string.hard_eval_indicator_cd),
            modifier = Modifier.size(36.dp).clip(CircleShape),
        )
    }
    if (expanded) {
        HardEvalDialog(tasks, onDismiss = { expanded = false })
    }
}

/** Lista das avaliações pendentes (`HardEvalIndicator`), com o progresso estimado de quem já começou a rodar. */
@Composable
private fun HardEvalDialog(tasks: List<HardEvalMonitor.Task>, onDismiss: () -> Unit) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    GDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.hard_eval_dialog_close)) } },
        title = { Text(stringResource(R.string.hard_eval_dialog_title)) },
        text = {
            Column(Modifier.testTag("hard-eval-dialog")) {
                Text(stringResource(R.string.hard_eval_dialog_explainer), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.size(Spacing.sm))
                tasks.sortedWith(compareBy({ it.roundNumber }, { it.turnNumber })).forEach { task ->
                    val progress = HardEvalMonitor.progressOf(task, now)
                    val line = when {
                        task.startedAtMillis == null ->
                            stringResource(R.string.hard_eval_dialog_task_queued, task.roundNumber, task.turnNumber)
                        progress != null ->
                            stringResource(R.string.hard_eval_dialog_task_running_pct, task.roundNumber, task.turnNumber, progress)
                        else ->
                            stringResource(R.string.hard_eval_dialog_task_running, task.roundNumber, task.turnNumber)
                    }
                    Text("• $line", style = MaterialTheme.typography.bodyMedium, color = GColors.Ivory)
                }
            }
        },
    )
}
