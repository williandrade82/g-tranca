package com.gtranca.game

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * XP de desempenho (Extensão 9, `docs/plano-xp.md`, 30/11/2026): acompanha, para o processo todo (não só uma tela),
 * quantas avaliações do Difícil ([GameController.scheduleHardEvaluation]) estão na fila ou rodando agora — a base
 * do indicador "robô pensando" que fica visível em qualquer tela, porque a fila sobrevive ao fechar a tela do jogo
 * (Extensão 7) e, sem isto, o jogador não tinha como saber que ainda havia cálculo pendente.
 *
 * Um objeto só (não um campo por `GameController`) de propósito: mais de um Jogo pode ter avaliações pendentes ao
 * mesmo tempo (o anterior ainda esvaziando a fila quando um novo já começou), e o indicador soma todas.
 */
object HardEvalMonitor {
    /**
     * Uma avaliação pendente. Não carrega a mão nem a jogada em si (só o necessário para localizar a decisão) —
     * o indicador é sobre "quanto falta", não sobre reexibir a jogada.
     *
     * @property startedAtMillis `null` enquanto na fila (ainda não chegou a vez dela no dispatcher de paralelismo 1).
     * @property completedIterations/[totalIterations] contagem real da busca ISMCTS em andamento
     *   ([com.gtranca.ai.hard.Ismcts.evaluate], via o `onProgress` repassado por `HardBot.evaluate`), atualizada a
     *   cada iteração; `totalIterations == 0` antes da primeira (a busca ainda nem começou a iterar).
     */
    data class Task(
        val id: Long,
        val roundNumber: Int,
        val turnNumber: Int,
        val queuedAtMillis: Long,
        val startedAtMillis: Long? = null,
        val completedIterations: Int = 0,
        val totalIterations: Int = 0,
    )

    private val nextId = AtomicLong(0)
    private val _tasks = MutableStateFlow<List<Task>>(emptyList())

    /** Tarefas pendentes agora (fila + em andamento), na ordem em que entraram. */
    val tasks: StateFlow<List<Task>> = _tasks

    /** Registra uma nova avaliação na fila; devolve a tarefa para [start]/[updateProgress]/[complete] a identificarem depois. */
    fun enqueue(roundNumber: Int, turnNumber: Int): Task {
        val task = Task(nextId.incrementAndGet(), roundNumber, turnNumber, queuedAtMillis = System.currentTimeMillis())
        _tasks.update { it + task }
        return task
    }

    /** Marca que [task] saiu da fila e começou a rodar agora; devolve a tarefa já atualizada. */
    fun start(task: Task): Task {
        val running = task.copy(startedAtMillis = System.currentTimeMillis())
        _tasks.update { list -> list.map { if (it.id == task.id) running else it } }
        return running
    }

    /**
     * Atualiza a contagem real de iterações da tarefa [id] (chamado a cada iteração da busca, pelo `onProgress`
     * de [com.gtranca.ai.hard.HardBot.evaluate]) — base exata de [progressOf], sem estimativa.
     */
    fun updateProgress(id: Long, completedIterations: Int, totalIterations: Int) {
        _tasks.update { list ->
            list.map { if (it.id == id) it.copy(completedIterations = completedIterations, totalIterations = totalIterations) else it }
        }
    }

    /** Remove [task] da lista (terminou, com ou sem nota). */
    fun complete(task: Task) {
        _tasks.update { list -> list.filterNot { it.id == task.id } }
    }

    /**
     * Progresso real (0..99) de uma tarefa já em andamento: iterações já feitas da busca ISMCTS sobre o total
     * orçado ([com.gtranca.ai.HardBotConfig.iterations]) — não é estimativa; vem direto de [updateProgress].
     * `null` sem nenhuma iteração reportada ainda (a busca ainda não começou a de fato iterar) — a tela então
     * mostra só "calculando…", sem percentual. Nunca chega a 100 (a tarefa só some da lista quando [complete]
     * for chamado, depois da própria `evaluate` terminar).
     */
    fun progressOf(task: Task): Int? {
        if (task.totalIterations <= 0) return null
        return (task.completedIterations * 100 / task.totalIterations).coerceIn(0, 99)
    }
}
