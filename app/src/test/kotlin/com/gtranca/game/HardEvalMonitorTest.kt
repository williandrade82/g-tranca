package com.gtranca.game

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Extensão 9 (`docs/plano-xp.md`, 30/11/2026): fila global que alimenta o indicador "robô pensando" (qualquer
 * tela). `HardEvalMonitor` é um objeto só para o processo todo, então os testes de [HardEvalMonitor.enqueue]/
 * [HardEvalMonitor.start]/[HardEvalMonitor.complete] procuram a própria tarefa pelo `id` (nunca comparam a lista
 * inteira) — outros testes da suíte (`GameControllerTest`) também passam tarefas por aqui. `estimateProgressPercent`
 * é testado à parte, por ser puro: não depende do histórico acumulado pelo resto da suíte.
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

    @Test
    fun `estimateProgressPercent sem historico nao inventa numero`() {
        estimateProgressPercent(startedAtMillis = 0L, nowMillis = 500L, recentDurations = emptyList()).shouldBeNull()
    }

    @Test
    fun `estimateProgressPercent usa a media do historico e nunca chega a 100`() {
        // Média de 1000ms; 400ms decorridos = 40%.
        estimateProgressPercent(startedAtMillis = 0L, nowMillis = 400L, recentDurations = listOf(800L, 1000L, 1200L)) shouldBe 40
        // Já passou da média: fica em 99, nunca 100 (a tarefa ainda não terminou de verdade).
        estimateProgressPercent(startedAtMillis = 0L, nowMillis = 5_000L, recentDurations = listOf(1000L)) shouldBe 99
    }
}
