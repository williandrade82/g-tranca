package com.gtranca

import androidx.compose.runtime.collectAsState
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gtranca.ai.Difficulty
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Seat
import com.gtranca.game.GameConfig
import com.gtranca.game.GameController
import com.gtranca.ui.game.DealGuessMountCounter
import com.gtranca.ui.game.DealGuessModal
import com.gtranca.ui.game.DealGuessPrompt
import com.gtranca.ui.game.DealGuessStage
import com.gtranca.ui.game.GameViewModel
import com.gtranca.ui.game.TableScreen
import com.gtranca.ui.theme.GTrancaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Investigação 02/12/2026 (3ª rodada, achado do usuário com o log de diagnóstico ligado, vídeo quadro a quadro:
 * `frozen` lido como `null` dentro do `LaunchedEffect(awaitingServer, result)` de `DealGuessModal`, ~115 ms depois
 * do toque, SEM nenhum log de "DESTRAVOU" — ou seja, não foi o caminho explícito `if (!awaitingServer && result ==
 * null) frozen = null`; a única explicação que sobra é `DealGuessModal` ter sido DESMONTADA e REMONTADA nesse meio-
 * tempo, perdendo o `remember(prompt)` sem passar pelo código que o KDoc documenta).
 *
 * Ao contrário de `LocalDealGuessMortoRaceTest` (que só observa `GameViewModel.uiState`, sem nunca montar
 * `DealGuessModal` de verdade — por isso não pegaria este bug, que é da CAMADA DE COMPOSIÇÃO, não dos valores do
 * `GameUiState`), este teste monta o `DealGuessModal` de verdade, com o MESMO padrão de `TableScreen.kt`
 * (`state.dealGuessPrompt?.let { prompt -> DealGuessModal(...) }`), alimentado por um `GameViewModel` de verdade
 * (com um `computeDispatcher` de verdade em background, `Dispatchers.Default`, e o laço do `GameController`
 * publicando `controller.state` desse outro thread — a mesma fonte real de concorrência que já serviu a
 * `LocalDealGuessMortoRaceTest`). O toque é um `performClick()` de verdade (não uma chamada direta a
 * `onGuessDealNumber`), para passar pelo MESMO código do `onClick` do `clickable` que a Compose UI roda.
 *
 * **Achados no caminho**:
 * 1. `rule.waitForIdle()`/`rule.waitUntil` nunca terminam enquanto o indicador animado estiver "vivo"
 *    (`dealGuessLiveStage`, `withFrameNanos` em laço `while(true)`, de propósito — roda mesmo com "remover
 *    animações" ligado, ver KDoc dele): o `Recomposer` nunca fica ocioso de verdade, e o `IdlingResourceRegistry` do
 *    Espresso estoura (`ComposeNotIdleException`). Corrigido com `mainClock.autoAdvance = false`: o relógio do
 *    Compose só avança quando [pump] chama (o controlador/bots de verdade continuam rodando livremente em
 *    `Dispatchers.Default`, sem depender do relógio da composição) — padrão documentado do próprio Compose para
 *    testar telas com animação contínua.
 * 2. `createComposeRule()`/`ComponentActivity` só aceita `setContent` UMA VEZ por `Activity` — por isso a semente
 *    vira um `mutableStateOf` lido de dentro da ÚNICA composição ([setSeed]/[setBotDelay]), recriando o
 *    `GameViewModel` com `remember(seed, botDelay)` a cada caso, em vez de chamar `rule.setContent` de novo.
 *
 * A prova usa `DealGuessMountCounter` (ver KDoc em `DealGuessOverlay.kt`): conta quantas vezes `DealGuessModal`
 * executa a 1ª composição (`remember(prompt) { ... }`) para o MESMO [DealGuessPrompt] (por valor, não por
 * referência) — se o composable nunca desmontar, a contagem fica em 1 do início ao fim da janela (antes do toque
 * até a reação terminar); mais que 1 é a remontagem, provada sem precisar interpretar nada.
 */
@RunWith(AndroidJUnit4::class)
class DealGuessModalRemountTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var setSeed: (Long) -> Unit
    private lateinit var setBotDelay: (Long) -> Unit
    private lateinit var vmRef: () -> GameViewModel

    /** Acha, a partir de [fromSeed], a próxima semente de [mode] em que o assento 0 (humano) só palpita o MORTO (a
     * mão já foi resolvida por outro assento) — mesmo critério de `LocalDealGuessMortoRaceTest.findSeeds`. */
    private fun findMortoOnlySeed(mode: GameMode, fromSeed: Long): Long {
        var seed = fromSeed
        while (seed < fromSeed + 5_000) {
            val match = com.gtranca.engine.startMatch(mode, 3000, kotlin.random.Random(seed))
            val guess = match.currentRound.dealGuess
            if (guess?.mortoDealerSeat == Seat(0) && guess.dealerSeat != Seat(0)) return seed
            seed++
        }
        error("Sem semente de $mode a partir de $fromSeed")
    }

    /** Avança o relógio do Compose um punhado de quadros (sem deixar a animação correr livre), para a composição
     * absorver qualquer mudança real do `GameViewModel` (que roda em threads de verdade, fora do relógio do teste). */
    private fun pump(frames: Int = 3) = repeat(frames) { rule.mainClock.advanceTimeByFrame() }

    /** Espera, em tempo real (o controlador roda numa thread de verdade, nunca presa ao relógio do Compose),
     * bombeando alguns quadros a cada passagem — nunca `waitForIdle()`/`waitUntil` sozinhos: o indicador animado
     * nunca fica ocioso de verdade enquanto não travar (ver KDoc da classe). */
    private fun waitRealTime(timeoutMillis: Long, condition: () -> Boolean) {
        val deadlineNanos = System.nanoTime() + timeoutMillis * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > deadlineNanos) error("Tempo esgotado esperando a condição")
            Thread.sleep(8)
            pump()
        }
    }

    private fun checkMortoModalDoesNotRemount(mode: GameMode, seed: Long, botDelayMillis: Long) {
        DealGuessMountCounter.reset()
        setSeed(seed)
        setBotDelay(botDelayMillis)
        pump()
        val vm = vmRef()
        try {
            // Tempo real: espera o(s) palpite(s) anterior(es) (de outros assentos) resolverem sozinhos e o motor
            // liberar o palpite do morto para o assento 0 — como no celular.
            waitRealTime(30_000) { vm.uiState.value.dealGuessPrompt?.stage == DealGuessStage.MORTO }
            pump(10)
            val mortoPrompt: DealGuessPrompt = vm.uiState.value.dealGuessPrompt
                ?: error("[seed=$seed, mode=$mode] palpite do morto não chegou a aparecer")
            check(DealGuessMountCounter.countFor(mortoPrompt) == 1) {
                "[seed=$seed, mode=$mode] montagem inicial estranha: ${DealGuessMountCounter.countFor(mortoPrompt)}"
            }

            // O toque de verdade: passa pelo MESMO onClick do clickable que a interface usa (não chama
            // `onGuessDealNumber` direto) — na thread principal, como a Compose UI faria de verdade.
            rule.onNodeWithTag("deal-guess-modal").performClick()
            pump(5)

            // Tempo real: espera a reação própria terminar de vez (as duas pausas em sequência do §3.6) ou, em
            // individual, a vez do humano começar de verdade — o mesmo alvo de `LocalDealGuessMortoRaceTest`, só que
            // aqui a cada passagem a composição de verdade também roda (bombeada por `waitRealTime`).
            waitRealTime(20_000) { !vm.uiState.value.isDealGuessing }
            pump(10)
            check(!vm.uiState.value.isDealGuessing) { "[seed=$seed, mode=$mode] o palpite nunca terminou de resolver dentro do prazo" }

            val mounts = DealGuessMountCounter.countFor(mortoPrompt)
            check(mounts == 1) {
                "[seed=$seed, mode=$mode, botDelayMillis=$botDelayMillis] DealGuessModal montou $mounts vezes para o " +
                    "mesmo prompt ($mortoPrompt) entre o toque e a resolução — devia ser 1 (remember(prompt) perdeu o " +
                    "`frozen` numa remontagem, não pelo caminho explícito de destravar, que já teria sido afastado " +
                    "pelo `DealGuessDebugLog`)"
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun tocarNoPalpiteDoMortoNaoRemontaOModalAntesDaResolucao() {
        rule.setContent {
            var seed by remember { mutableStateOf(1L) }
            var botDelay by remember { mutableStateOf(0L) }
            setSeed = { seed = it }
            setBotDelay = { botDelay = it }
            val vm = remember(seed, botDelay) {
                GameViewModel(
                    GameConfig(GameMode.DUPLAS, Difficulty.FACIL, 3000),
                    gameSeed = seed,
                    computeDispatcher = Dispatchers.Default,
                    botDelayMillis = botDelay,
                    swapAnimationMillis = 0,
                    animationMillis = 0,
                )
            }
            vmRef = { vm }
            val state by vm.uiState.collectAsState()
            GTrancaTheme {
                state.dealGuessPrompt?.let { prompt ->
                    DealGuessModal(prompt, state.dealGuessModalResult?.correct, state.dealGuessAwaitingServer, state.dealGuessTappedNumber, vm::onGuessDealNumber)
                }
            }
        }
        // O indicador do palpite anima todo quadro de propósito (ver KDoc da classe): o relógio do Compose precisa
        // ficar sob controle manual para `waitForIdle()`/`performClick()` baixo funcionarem.
        rule.mainClock.autoAdvance = false
        pump()

        var seed = 1L
        repeat(6) { i ->
            seed = findMortoOnlySeed(GameMode.DUPLAS, seed)
            checkMortoModalDoesNotRemount(GameMode.DUPLAS, seed, botDelayMillis = if (i % 2 == 0) 0 else 700)
            seed++
        }
    }

    /**
     * Mesmo toque, mas com a `TableScreen` INTEIRA (não só o `DealGuessModal` isolado), com a pausa de produção
     * entre jogadas de robô ([GameController.DEFAULT_BOT_DELAY_MILLIS]) e animações de verdade (`animationMillis`
     * padrão) — mais fiel ao vídeo do usuário: a recomposição de toda a mesa (placar, mãos, jogos, monte/mortos) a
     * cada `uiState` novo é bem maior que a do `DealGuessModal` isolado acima; se a remontagem depender do tamanho
     * da árvore de composição em volta (hipótese ainda não eliminada), só apareceria aqui.
     */
    @Test
    fun tocarNoPalpiteDoMortoNaoRemontaOModalDentroDaMesaCompleta() {
        val seed = findMortoOnlySeed(GameMode.DUPLAS, 1L)
        DealGuessMountCounter.reset()
        lateinit var vm: GameViewModel
        // Precisa valer ANTES do 1º `setContent`: a `TableScreen` inteira já tem outras animações contínuas
        // (LEDs, barras, tour) próprias, e o próprio `setContent` espera ociosidade ao terminar a composição
        // inicial — sem isto, já falha na 1ª composição, antes de qualquer toque (achado nesta mesma investigação).
        rule.mainClock.autoAdvance = false
        rule.setContent {
            vm = remember {
                GameViewModel(
                    GameConfig(GameMode.DUPLAS, Difficulty.FACIL, 3000),
                    gameSeed = seed,
                    computeDispatcher = Dispatchers.Default,
                    botDelayMillis = GameController.DEFAULT_BOT_DELAY_MILLIS,
                )
            }
            val state by vm.uiState.collectAsState()
            GTrancaTheme { TableScreen(state, vm) }
        }
        try {
            pump()

            waitRealTime(40_000) { vm.uiState.value.dealGuessPrompt?.stage == DealGuessStage.MORTO }
            pump(10)
            val mortoPrompt: DealGuessPrompt = vm.uiState.value.dealGuessPrompt
                ?: error("[seed=$seed] palpite do morto não chegou a aparecer")
            check(DealGuessMountCounter.countFor(mortoPrompt) == 1) {
                "[seed=$seed] montagem inicial estranha: ${DealGuessMountCounter.countFor(mortoPrompt)}"
            }

            rule.onNodeWithTag("deal-guess-modal").performClick()
            pump(5)

            waitRealTime(25_000) { !vm.uiState.value.isDealGuessing }
            pump(10)
            check(!vm.uiState.value.isDealGuessing) { "[seed=$seed] o palpite nunca terminou de resolver dentro do prazo" }

            val mounts = DealGuessMountCounter.countFor(mortoPrompt)
            check(mounts == 1) {
                "[seed=$seed] (mesa completa) DealGuessModal montou $mounts vezes para o mesmo prompt ($mortoPrompt) " +
                    "entre o toque e a resolução — devia ser 1"
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
