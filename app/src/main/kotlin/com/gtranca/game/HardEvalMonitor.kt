package com.gtranca.game

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentLinkedDeque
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
     */
    data class Task(
        val id: Long,
        val roundNumber: Int,
        val turnNumber: Int,
        val queuedAtMillis: Long,
        val startedAtMillis: Long? = null,
    )

    private val nextId = AtomicLong(0)
    private val _tasks = MutableStateFlow<List<Task>>(emptyList())

    /** Tarefas pendentes agora (fila + em andamento), na ordem em que entraram. */
    val tasks: StateFlow<List<Task>> = _tasks

    /** Últimas durações concluídas neste processo (no máx. [HISTORY_SIZE]); base da estimativa de % em [progressOf]. */
    private val recentDurationsMillis = ConcurrentLinkedDeque<Long>()

    /** Registra uma nova avaliação na fila; devolve a tarefa para [start]/[complete] a identificarem depois. */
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

    /** Remove [task] da lista (terminou, com ou sem nota) e guarda a duração para a próxima estimativa de %. */
    fun complete(task: Task) {
        task.startedAtMillis?.let { startedAt ->
            recentDurationsMillis.addLast(System.currentTimeMillis() - startedAt)
            while (recentDurationsMillis.size > HISTORY_SIZE) recentDurationsMillis.pollFirst()
        }
        _tasks.update { list -> list.filterNot { it.id == task.id } }
    }

    /**
     * Progresso estimado (0..99) de uma tarefa já em andamento, com base na duração média das últimas avaliações
     * concluídas **neste processo** — não é inventado: sem nenhuma concluída ainda (app recém-aberto) não há base
     * de comparação, e a função devolve `null` em vez de chutar um número. Nunca chega a 100 (ainda não terminou).
     */
    fun progressOf(task: Task, nowMillis: Long = System.currentTimeMillis()): Int? {
        val startedAt = task.startedAtMillis ?: return null
        return estimateProgressPercent(startedAt, nowMillis, recentDurationsMillis.toList())
    }

    private const val HISTORY_SIZE = 20
}

/**
 * Lógica pura de [HardEvalMonitor.progressOf] (sem o estado global), para os testes cobrirem sem depender do
 * histórico de durações acumulado pelo resto da suíte: `null` sem nenhuma duração em [recentDurations] para
 * comparar (nunca inventa um número); senão, `elapsed / média` em 0..99 (nunca 100, a tarefa ainda não terminou).
 */
internal fun estimateProgressPercent(startedAtMillis: Long, nowMillis: Long, recentDurations: List<Long>): Int? {
    if (recentDurations.isEmpty()) return null
    val average = recentDurations.average()
    if (average <= 0) return null
    val elapsed = nowMillis - startedAtMillis
    return (elapsed * 100 / average).toInt().coerceIn(0, 99)
}
