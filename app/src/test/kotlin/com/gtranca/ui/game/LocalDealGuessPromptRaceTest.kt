package com.gtranca.ui.game

import androidx.lifecycle.viewModelScope
import com.gtranca.ai.Difficulty
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.dealGuessHandTarget
import com.gtranca.engine.model.dealGuessMortoTarget
import com.gtranca.game.GameConfig
import com.gtranca.game.GameController
import io.kotest.assertions.withClue
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Investigação 03/12/2026 (4ª rodada, `docs/plano-distribuicao-certeira.md`): o usuário reproduziu de novo com o
 * `DealGuessMountCounter` ligado (commit `8d78e24`) e desta vez a PRÓPRIA remontagem apareceu no log
 * ("MODAL MOUNTED #2", 43 ms depois do toque, ANTES da resolução) — prova direta e inequívoca de que
 * `DealGuessModal` desmonta e remonta de verdade, perdendo o `frozen`. Desta vez foi o palpite da MÃO (não do
 * morto, como nas rodadas anteriores) e o palpite estava CERTO (não errado): o bug não é específico de uma
 * etapa nem de errar.
 *
 * As rodadas 2 e 3 ([LocalDealGuessMortoRaceTest]) só monitoravam a combinação
 * `dealGuessAwaitingServer == false && dealGuessModalResult == null` — a condição exata que o `LaunchedEffect`
 * de [DealGuessModal] usa para destravar `frozen` PELO PRÓPRIO CÓDIGO (`DESTRAVOU`). Mas a 3ª rodada já tinha
 * provado, pelos logs do usuário, que o reset NÃO passou por esse caminho (nenhum "DESTRAVOU" no log) — a
 * remontagem é uma causa DIFERENTE, na camada de composição. A condição que de fato dispara uma remontagem (o
 * `if (prompt != null) DealGuessModal(prompt, ...)` em `TableScreen.kt` ser removido e readicionado) é
 * [GameUiState.dealGuessPrompt] passar por `null`, não a combinação antiga. Este arquivo testa ESSA condição
 * direto, nas duas etapas (mão e morto, acerto e erro), com bem mais sementes que as rodadas anteriores.
 *
 * Mesma técnica de fidelidade de thread das rodadas 2/3 (`Dispatchers.Main` substituído por um
 * `newSingleThreadContext` de verdade; o toque disparado com `runBlocking(mainThread)`, exatamente como a
 * Compose UI chamaria).
 */
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
class LocalDealGuessPromptRaceTest {

    private val mainThread = newSingleThreadContext("Main-real-prompt-race-test")

    @BeforeEach
    fun setUp() = Dispatchers.setMain(mainThread)

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
        mainThread.close()
    }

    private fun pollUntil(timeoutMillis: Long = 15_000, intervalMillis: Long = 2, condition: () -> Boolean) {
        val deadlineNanos = System.nanoTime() + timeoutMillis * 1_000_000
        while (!condition()) {
            if (System.nanoTime() > deadlineNanos) error("Tempo esgotado esperando a condição (jogo offline travou?)")
            Thread.sleep(intervalMillis)
        }
    }

    /** Como `findSeeds` das rodadas 2/3, mas parametrizado pelo papel ([wantHand] = mão; `false` = morto). */
    private fun findSeeds(mode: GameMode, wantHand: Boolean, count: Int, fromSeed: Long = 1L): List<Long> {
        val found = mutableListOf<Long>()
        var seed = fromSeed
        while (found.size < count && seed < fromSeed + 20_000) {
            val match = com.gtranca.engine.startMatch(mode, 3000, kotlin.random.Random(seed))
            val guess = match.currentRound.dealGuess
            val seatMatches = if (wantHand) guess?.dealerSeat == Seat(0) else guess?.mortoDealerSeat == Seat(0)
            if (seatMatches) found += seed
            seed++
        }
        check(found.size == count) { "Só achei ${found.size}/${count} sementes de $mode ($wantHand) a partir de $fromSeed" }
        return found
    }

    /**
     * Roda um jogo de verdade até o humano poder palpitar a etapa pedida, toca (certo ou errado, conforme
     * [correct]) e prova que NENHUMA amostra de `uiState` observada DEPOIS do toque (e antes da 1ª resolução
     * vista) tem [GameUiState.dealGuessPrompt] `null` — a condição exata que desmontaria `DealGuessModal`
     * em `TableScreen.kt` (`state.dealGuessPrompt?.let { ... DealGuessModal(...) }`).
     */
    private fun checkPromptRace(mode: GameMode, seed: Long, hand: Boolean, correct: Boolean, botDelayMillis: Long) {
        val vm = GameViewModel(
            GameConfig(mode, Difficulty.FACIL, 3000),
            gameSeed = seed,
            computeDispatcher = Dispatchers.Default,
            botDelayMillis = botDelayMillis,
            swapAnimationMillis = 0,
            animationMillis = 0,
        )
        val stage = if (hand) DealGuessStage.HAND else DealGuessStage.MORTO
        // Declarado FORA do `try` (ver KDoc de `LocalDealGuessMortoRaceTest.checkMortoGuessRace`, mesmo achado
        // 03/12/2026: um monitor em `GlobalScope` nunca cancelado no caminho de ERRO vazava pela suíte inteira,
        // segurando `vm`/`GameController` vivos até `:app:testDebugUnitTest` morrer com `java.io.EOFException`).
        var monitor: kotlinx.coroutines.Job? = null
        try {
            pollUntil(timeoutMillis = 20_000) { vm.uiState.value.dealGuessPrompt?.stage == stage }

            val rules = vm.uiState.value.snapshot.view.rules
            val target = if (hand) dealGuessHandTarget(mode, rules) else dealGuessMortoTarget(rules)
            val number = if (correct) target else target + 1 // "+1" nunca é o alvo (§3.6): erro garantido.

            val samples = CopyOnWriteArrayList<Pair<Long, GameUiState>>()
            monitor = kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) {
                vm.uiState.collect { state -> samples += System.nanoTime() to state }
            }
            pollUntil(timeoutMillis = 5_000) { samples.isNotEmpty() }

            val clickIssuedAtNanos = System.nanoTime()
            val accepted = runBlocking(mainThread) { vm.onGuessDealNumber(number) }
            withClue("[seed=$seed, mode=$mode, hand=$hand, correct=$correct] o toque foi ignorado") {
                accepted.shouldBeTrue()
            }

            pollUntil(timeoutMillis = 15_000) { !vm.uiState.value.isDealGuessing }

            val afterClick = samples.filter { (t, _) -> t >= clickIssuedAtNanos }.map { it.second }
            val firstResult = afterClick.firstOrNull { it.dealGuessModalResult?.stage == stage }
                ?: error("[seed=$seed, mode=$mode, hand=$hand] o palpite nunca foi resolvido dentro do prazo")
            val idx = afterClick.indexOf(firstResult)
            val between = afterClick.subList(0, idx)

            val bad = between.firstOrNull { it.dealGuessPrompt == null }
            withClue(
                "[seed=$seed, mode=$mode, hand=$hand, correct=$correct, botDelayMillis=$botDelayMillis] achado " +
                    "REPRODUZIDO: dealGuessPrompt=null entre o toque e a resolução chegar " +
                    "(snapshot.phase=${bad?.snapshot?.view?.phase}, sent=${bad?.dealGuessSent}, " +
                    "done=${bad?.dealGuessDone}, modalResult=${bad?.dealGuessModalResult}, " +
                    "awaitingServer=${bad?.dealGuessAwaitingServer}, isHumanTurn=${bad?.isHumanTurn})",
            ) {
                bad.shouldBeNull()
            }
        } finally {
            // Ver KDoc de `LocalDealGuessMortoRaceTest.checkMortoGuessRace`: nunca deixa o laço (bots de verdade,
            // `Dispatchers.Default`) vivo depois do teste, senão ele tenta publicar num `Dispatchers.Main` já
            // fechado e trava um teste seguinte sem relação nenhuma com este.
            vm.viewModelScope.cancel()
            // Idempotente: cobre o caminho de ERRO, onde `monitor` nunca seria cancelado no corpo do `try`.
            monitor?.cancel()
        }
    }

    @Test
    fun `offline Duplas, palpite da MAO certo nao deixa dealGuessPrompt nulo entre o toque e a resolucao`() {
        findSeeds(GameMode.DUPLAS, wantHand = true, count = 12).forEach { seed ->
            checkPromptRace(GameMode.DUPLAS, seed, hand = true, correct = true, botDelayMillis = 0)
        }
    }

    @Test
    fun `offline Duplas, palpite da MAO errado nao deixa dealGuessPrompt nulo entre o toque e a resolucao`() {
        findSeeds(GameMode.DUPLAS, wantHand = true, count = 8, fromSeed = 2_000L).forEach { seed ->
            checkPromptRace(GameMode.DUPLAS, seed, hand = true, correct = false, botDelayMillis = 0)
        }
    }

    @Test
    fun `offline Duplas, palpite do MORTO certo nao deixa dealGuessPrompt nulo entre o toque e a resolucao`() {
        findSeeds(GameMode.DUPLAS, wantHand = false, count = 12, fromSeed = 3_000L).forEach { seed ->
            checkPromptRace(GameMode.DUPLAS, seed, hand = false, correct = true, botDelayMillis = 0)
        }
    }

    @Test
    fun `offline Duplas, palpite do MORTO errado, pausa de producao nao deixa dealGuessPrompt nulo entre o toque e a resolucao`() {
        findSeeds(GameMode.DUPLAS, wantHand = false, count = 6, fromSeed = 4_000L).forEach { seed ->
            checkPromptRace(GameMode.DUPLAS, seed, hand = false, correct = false, botDelayMillis = GameController.DEFAULT_BOT_DELAY_MILLIS)
        }
    }

    @Test
    fun `offline Individual, palpite da MAO certo nao deixa dealGuessPrompt nulo entre o toque e a resolucao`() {
        findSeeds(GameMode.INDIVIDUAL, wantHand = true, count = 8, fromSeed = 5_000L).forEach { seed ->
            checkPromptRace(GameMode.INDIVIDUAL, seed, hand = true, correct = true, botDelayMillis = 0)
        }
    }

    @Test
    fun `offline Individual, palpite do MORTO errado nao deixa dealGuessPrompt nulo entre o toque e a resolucao`() {
        findSeeds(GameMode.INDIVIDUAL, wantHand = false, count = 8, fromSeed = 6_000L).forEach { seed ->
            checkPromptRace(GameMode.INDIVIDUAL, seed, hand = false, correct = false, botDelayMillis = 0)
        }
    }
}
