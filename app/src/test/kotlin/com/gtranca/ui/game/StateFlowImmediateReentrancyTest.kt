package com.gtranca.ui.game

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.newSingleThreadContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

/**
 * Investigação 03/12/2026 (4ª rodada, `docs/plano-distribuicao-certeira.md`, item 2 do pedido do usuário):
 * confirma (ou descarta), com um teste JVM puro e rápido — sem `GameViewModel`, sem Compose, sem
 * `GameController` — o mecanismo exato de reentrância que `GameViewModel.uiState` ([GameViewModel.kt],
 * `local.map(::build).stateIn(viewModelScope, SharingStarted.Eagerly, ...)`) herda do `viewModelScope` padrão
 * do AndroidX (`Dispatchers.Main.immediate`).
 *
 * **O que `Dispatchers.Main.immediate` faz de diferente de um dispatcher comum de uma thread só** (como o
 * `newSingleThreadContext` que as rodadas 2/3 usaram para substituir `Dispatchers.Main` nos testes): a
 * implementação do Android (`HandlerContext`, variante "immediate") só reporta `isDispatchNeeded() == true`
 * quando a chamada NÃO está na própria thread (`Looper.myLooper() != handler.looper`); já ESTANDO nela, ela
 * devolve `false` — e o runtime do kotlinx-coroutines, ao ver isto, roda a continuação **inline, na mesma pilha
 * de chamadas**, em vez de agendar via `Handler.post()`. Um `newSingleThreadContext()` comum, ao contrário,
 * SEMPRE agenda via `executor.execute(...)` (sempre `isDispatchNeeded() == true`), mesmo chamado de dentro da
 * própria thread — por isso as rodadas 2/3, mesmo usando uma thread real e dedicada para "Main", nunca poderiam
 * ter reproduzido um bug que dependesse especificamente desta reentrância: o dispatcher delas nunca a tem.
 *
 * **Resultado provado abaixo** (os dois testes desta classe): com um dispatcher "immediate" de verdade (a
 * pequena implementação [ImmediateSingleThreadDispatcher], que reproduz a mesma regra do Android), chamar
 * `MutableStateFlow.update { }` DA PRÓPRIA THREAD do dispatcher reentra, de verdade, dentro do downstream
 * `.stateIn(scope, SharingStarted.Eagerly, ...)` — o valor novo já está visível ANTES de `update{}` retornar.
 * Com um `newSingleThreadContext()` comum (o 2º teste, controle), a mesma chamada NÃO reentra: o valor novo só
 * aparece depois, quando a tarefa agendada é processada.
 *
 * **O que isto NÃO prova** (ver a seção "4ª rodada" de `docs/plano-distribuicao-certeira.md` para a análise
 * completa): confirma que `GameViewModel.local.update { }`, chamado direto de um gesto da tela (`onGuessDealNumber`,
 * sempre na mesma thread do `viewModelScope`), de fato reentra dentro do `uiState` publicado — mas uma inspeção
 * linha a linha de [GameViewModel.onGuessDealNumber]/[GameUiState.dealGuessPrompt] não achou nenhum par de
 * valores em que essa reentrância troque o resultado de `dealGuessPrompt` por `null` (as duas atualizações de
 * `onGuessDealNumber`, antes e depois de `controller.submit`, preservam o mesmo [DealGuessPrompt]; ver KDoc da
 * seção no plano). A reentrância em si é real; causar o sintoma relatado, por este caminho específico, não foi
 * demonstrado nem aqui nem nos 54 cenários de [LocalDealGuessPromptRaceTest].
 */
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
class StateFlowImmediateReentrancyTest {

    /**
     * Dispatcher de uma thread só que implementa a MESMA regra do `Dispatchers.Main.immediate` do Android:
     * `isDispatchNeeded` só exige agendamento quando a chamada vem de FORA da própria thread. Chamado já na
     * própria thread, o kotlinx-coroutines roda a continuação inline (reentrante), exatamente como o
     * `HandlerContext` immediate do Android faria numa `Activity`/`ViewModel` de verdade.
     */
    private class ImmediateSingleThreadDispatcher : CoroutineDispatcher() {
        private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "immediate-test-thread").apply { isDaemon = true } }

        @Volatile
        private var boundThread: Thread? = null

        init {
            val ready = CountDownLatch(1)
            executor.execute { boundThread = Thread.currentThread(); ready.countDown() }
            ready.await(5, TimeUnit.SECONDS)
        }

        override fun isDispatchNeeded(context: CoroutineContext): Boolean = Thread.currentThread() !== boundThread
        override fun dispatch(context: CoroutineContext, block: Runnable) = executor.execute(block)

        /** Roda [block] na própria thread do dispatcher e só devolve depois dele terminar (síncrono para o teste). */
        fun runOnThreadAndWait(block: () -> Unit) {
            val done = CountDownLatch(1)
            executor.execute { try { block() } finally { done.countDown() } }
            check(done.await(10, TimeUnit.SECONDS)) { "runOnThreadAndWait não terminou a tempo" }
        }

        fun close() = executor.shutdown()
    }

    private var immediate: ImmediateSingleThreadDispatcher? = null
    private var plain: kotlinx.coroutines.ExecutorCoroutineDispatcher? = null

    @AfterEach
    fun tearDown() {
        immediate?.close()
        plain?.close()
    }

    @Test
    fun `MutableStateFlow update na propria thread de um dispatcher immediate reentra dentro do stateIn(Eagerly)`() {
        val dispatcher = ImmediateSingleThreadDispatcher().also { immediate = it }
        val scope = CoroutineScope(dispatcher)
        val local = MutableStateFlow(0)
        val derived = local.map { it * 10 }.stateIn(scope, SharingStarted.Eagerly, 0)

        var seenDuringUpdate = -1
        dispatcher.runOnThreadAndWait {
            local.update { it + 1 }
            // Se a reentrância é real, o `stateIn` já reagiu e republicou ANTES de `update{}` retornar.
            seenDuringUpdate = derived.value
        }

        withClueMessage("reentrância esperada: derived.value já devia ser 10 antes de update{} retornar") {
            seenDuringUpdate shouldBe 10
        }
    }

    @Test
    fun `o mesmo update num newSingleThreadContext comum NAO reentra (controle, mesmo dispatcher das rodadas 2 e 3)`() {
        val dispatcher = newSingleThreadContext("plain-test-thread").also { plain = it }
        val scope = CoroutineScope(dispatcher)
        val local = MutableStateFlow(0)
        val derived = local.map { it * 10 }.stateIn(scope, SharingStarted.Eagerly, 0)

        var seenDuringUpdate = -1
        kotlinx.coroutines.runBlocking(dispatcher) {
            local.update { it + 1 }
            // Sem a regra "immediate": mesmo já estando na própria thread do dispatcher, a propagação para o
            // `stateIn` é sempre agendada (nunca inline) — o valor novo ainda não está visível aqui.
            seenDuringUpdate = derived.value
        }

        withClueMessage("controle: sem reentrância, derived.value ainda devia ser 0 logo após update{}") {
            seenDuringUpdate shouldBe 0
        }
        // Confirma que a propagação realmente acontece (só não é inline): espera até aparecer.
        val deadline = System.nanoTime() + 2_000_000_000L
        while (derived.value != 10 && System.nanoTime() < deadline) Thread.sleep(2)
        derived.value shouldBe 10
    }

    private inline fun withClueMessage(message: String, block: () -> Unit) {
        try {
            block()
        } catch (e: AssertionError) {
            throw AssertionError("$message — ${e.message}", e)
        }
    }
}
