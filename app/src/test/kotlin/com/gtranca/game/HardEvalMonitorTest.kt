package com.gtranca.game

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Extensão 9 (`docs/plano-xp.md`, 30/11/2026): fila global que alimenta o indicador "robô pensando" (qualquer
 * tela). `HardEvalMonitor` é um objeto só para o processo todo, então os testes procuram a própria tarefa pelo
 * `id` (nunca comparam a lista inteira) — outros testes da suíte (`GameControllerTest`) também passam tarefas por
 * aqui. [HardEvalMonitor.progressOf] é puro dado um `Task` (só olha os campos dele), então não sofre com isso.
 */
class HardEvalMonitorTest {

    @Test
    fun `enqueue entra na fila sem comeco, start marca o inicio, complete tira da lista`() {
        val task = HardEvalMonitor.enqueue(roundNumber = 1, turnNumber = 3)
        task.startedAtMillis.shouldBeNull()
        HardEvalMonitor.tasks.value.any { it.id == task.id && it.startedAtMillis == null } shouldBe true

        val running = HardEvalMonitor.start(task)
        running.startedAtMillis.shouldNotBeNull()
        HardEvalMonitor.tasks.value.any { it.id == task.id && it.startedAtMillis != null } shouldBe true

        HardEvalMonitor.complete(running)
        HardEvalMonitor.tasks.value.any { it.id == task.id } shouldBe false
    }

    @Test
    fun `complete sem start tambem tira da fila (decisao cancelada antes de rodar)`() {
        val task = HardEvalMonitor.enqueue(roundNumber = 2, turnNumber = 1)
        HardEvalMonitor.complete(task)
        HardEvalMonitor.tasks.value.any { it.id == task.id } shouldBe false
    }

    /**
     * Extensão 9 (30/11/2026, correção a pedido do usuário): o progresso é a contagem REAL de iterações da busca
     * ([HardEvalMonitor.updateProgress], chamada pelo `onProgress` de `HardBot.evaluate`/`Ismcts.evaluate`), não
     * mais uma estimativa por tempo decorrido.
     */
    @Test
    fun `updateProgress alimenta progressOf com a contagem real de iteracoes`() {
        val task = HardEvalMonitor.start(HardEvalMonitor.enqueue(roundNumber = 3, turnNumber = 2))

        // Sem nenhuma iteração reportada ainda: sem base para percentual (nunca inventa número).
        HardEvalMonitor.progressOf(task).shouldBeNull()

        HardEvalMonitor.updateProgress(task.id, completedIterations = 5, totalIterations = 20)
        val afterFive = HardEvalMonitor.tasks.value.single { it.id == task.id }
        HardEvalMonitor.progressOf(afterFive) shouldBe 25

        // Mesmo "completo" (5/5), nunca mostra 100 — a tarefa só sai da lista quando `complete` for chamado.
        HardEvalMonitor.updateProgress(task.id, completedIterations = 20, totalIterations = 20)
        val afterAll = HardEvalMonitor.tasks.value.single { it.id == task.id }
        HardEvalMonitor.progressOf(afterAll) shouldBe 99

        HardEvalMonitor.complete(afterAll)
        HardEvalMonitor.tasks.value.any { it.id == task.id } shouldBe false
    }

    @Test
    fun `progressOf sem total reportado ainda nao inventa numero`() {
        val task = HardEvalMonitor.start(HardEvalMonitor.enqueue(roundNumber = 4, turnNumber = 1))
        HardEvalMonitor.progressOf(task).shouldBeNull()
        HardEvalMonitor.complete(task)
    }
}
