package com.gtranca.ui.game

import com.gtranca.ai.Difficulty
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.dealGuessMortoTarget
import com.gtranca.game.GameConfig
import com.gtranca.game.GameController
import androidx.lifecycle.viewModelScope
import io.kotest.assertions.withClue
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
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
 * Investigação 02/12/2026 (2ª rodada, achado do usuário ao vivo: partida OFFLINE contra robôs, modo Duplas — NÃO a
 * mesa online já investigada em `OnlineDealGuessMortoIntegrationTest.kt`/`docs/plano-distribuicao-certeira.md`,
 * seção "Investigação 02/12/2026: ... mesa online só com robôs"): o usuário gravou um vídeo (~6,8 s, quadro a
 * quadro) de um jogo offline (barra superior "Partida 1 · alvo 1500", nomes de assentos do pool de bots, sem
 * nenhum ícone de rede/chat) em que, ao errar o palpite do MORTO (§3.6), o indicador animado volta a subir/descer
 * por quase 2 s DEPOIS de o toque já ter congelado um número (18) — e o banner final confirma que o palpite
 * JULGADO foi mesmo 18 (o do 1º congelamento), não o último número mostrado (24): a tela ficou "viva" bem depois
 * da resolução de verdade, reproduzindo o relato ("fecha e abre... com a animação do indicador") num caminho NUNCA
 * tocado pela investigação anterior (`OnlineTableDriver`/`SnapshotPacer`/servidor WebSocket) — aqui não há
 * nenhuma rede: `GameController`/`LocalTableDriver` (via `GameViewModel` direto, sem `externalDriver`), com um
 * `computeDispatcher` de verdade em background (`Dispatchers.Default`) e o laço do controlador publicando
 * `controller.state` desse outro thread.
 *
 * Hipótese testada (ver KDoc de `DealGuessModal`/`GameUiState.dealGuessAwaitingServer`, `GameViewModel.kt`): uma
 * corrida entre o toque (`onGuessDealNumber`, que primeiro `submit()` a ação e SÓ DEPOIS marca a chave em
 * `dealGuessSent`) e a propagação do snapshot resolvido pelo `controller.state.collect` do `init` — se o
 * `dealGuessSent`/`dealGuessModalResult` chegassem a `uiState` em passos SEPARADOS (ou se `dealGuessAwaitingServer`
 * lesse `false` com `dealGuessModalResult == null` antes da resolução de verdade aparecer), o `DealGuessModal`
 * destravaria `frozen` cedo demais (`LaunchedEffect(awaitingServer, result)`), reiniciando o indicador do zero —
 * exatamente o "jump" visto no vídeo.
 *
 * **Fidelidade ao app de verdade** (lição já registrada em `docs/plano-distribuicao-certeira.md`, item 2 da
 * investigação online: um teste "de verdade" só vale a prova se respeitar o confinamento de thread real do
 * código): `Dispatchers.Main` é trocado por um `newSingleThreadContext` de VERDADE (não um `StandardTestDispatcher`
 * de tempo virtual, ao contrário de `DealGuessViewModelTest`) — outra thread física, diferente da do teste e do
 * `computeDispatcher` (`Dispatchers.Default`, thread pool de verdade). O toque (`onGuessDealNumber`) é disparado
 * com `runBlocking(mainThread)`, exatamente como a Compose UI chamaria (sempre na mesma thread do
 * `viewModelScope`), nunca da thread do teste direto (isso reintroduziria uma corrida artificial que não existe no
 * app — mesma lição da investigação online).
 *
 * **1ª rodada deste arquivo, achado e corrigido NO PRÓPRIO TESTE** (não é bug de produção): a 1ª versão comparava
 * `dealGuessAwaitingServer == false && dealGuessModalResult == null` em TODAS as amostras antes da resolução,
 * inclusive as de ANTES do toque — e essa combinação é o estado NORMAL de "ninguém tocou nada ainda"
 * (`dealGuessSent` começa vazio). Isso dava falso positivo sempre. Corrigido: cada amostra leva o instante
 * (`System.nanoTime()`) em que o monitor a observou, e só as de DEPOIS do toque entram na prova.
 */
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class)
class LocalDealGuessMortoRaceTest {

    private val mainThread = newSingleThreadContext("Main-real-offline-test")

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

    /**
     * Procura, a partir de [fromSeed], as próximas [count] sementes de [mode] em que o assento 0 (humano) é
     * `mortoDealerSeat` — e, se [excludeHandDealer], NUNCA `dealerSeat` também (para isolar o caso em que a mão foi
     * resolvida por outro assento, como no vídeo do usuário).
     */
    private fun findSeeds(mode: GameMode, count: Int, fromSeed: Long = 1L, excludeHandDealer: Boolean = true): List<Long> {
        val found = mutableListOf<Long>()
        var seed = fromSeed
        while (found.size < count && seed < fromSeed + 5_000) {
            val match = com.gtranca.engine.startMatch(mode, 3000, kotlin.random.Random(seed))
            val guess = match.currentRound.dealGuess
            if (guess?.mortoDealerSeat == Seat(0) && (!excludeHandDealer || guess.dealerSeat != Seat(0))) found += seed
            seed++
        }
        check(found.size == count) { "Só achei ${found.size}/${count} sementes de $mode a partir de $fromSeed" }
        return found
    }

    /**
     * Roda UM jogo de verdade (threads e tempo reais) até o humano (assento 0) poder palpitar o MORTO, erra de
     * propósito, e prova que nenhuma amostra de `uiState` observada DEPOIS do toque (e antes da 1ª resolução vista)
     * tem `dealGuessAwaitingServer == false` com `dealGuessModalResult == null` — a combinação exata que destrava
     * `frozen` em `DealGuessModal` antes da hora (ver KDoc da classe).
     */
    private fun checkMortoGuessRace(mode: GameMode, seed: Long, botDelayMillis: Long) {
        val vm = GameViewModel(
            GameConfig(mode, Difficulty.FACIL, 3000),
            gameSeed = seed,
            computeDispatcher = Dispatchers.Default,
            botDelayMillis = botDelayMillis,
            swapAnimationMillis = 0,
            animationMillis = 0,
        )
        // Declarado FORA do `try` (ver KDoc acima, item do vazamento): se `pollUntil`/`withClue` lançar antes da
        // linha que cancela, o `finally` abaixo precisa alcançar esta referência mesmo assim — sem isto, um
        // monitor em `GlobalScope` (nunca preso ao ciclo de vida do teste) fica rodando pra sempre, segurando
        // `vm`/`GameController`/`Match` vivos (a coleta do `StateFlow` referencia `vm`) e acumulando pela suíte
        // inteira a cada cenário que falhar/estourar o tempo — achado 03/12/2026 ao rodar a suíte completa depois
        // da 4ª rodada: `:app:testDebugUnitTest` morria com `java.io.EOFException` (o worker do Gradle caindo),
        // não um teste falhando — sintoma clássico de vazamento de memória/thread acumulado, não de asserção.
        var monitor: kotlinx.coroutines.Job? = null
        try {
            // Tempo real: espera o(s) palpite(s) anterior(es) (de outros assentos, robôs) resolverem sozinhos e o
            // motor liberar o palpite do morto para o assento 0 — exatamente como aconteceria no celular.
            pollUntil(timeoutMillis = 20_000) { vm.uiState.value.dealGuessPrompt?.stage == DealGuessStage.MORTO }

            val mortoTarget = dealGuessMortoTarget(vm.uiState.value.snapshot.view.rules)
            val wrongNumber = mortoTarget + 1 // "largura certa + 1" nunca é o alvo (§3.6): erro garantido.

            // Monitor numa 3ª thread (nem a "Main" nem o computeDispatcher): coleta CADA emissão de `uiState` (o
            // mesmo StateFlow conflado que o Compose observaria), com o instante em que a observou.
            val samples = CopyOnWriteArrayList<Pair<Long, GameUiState>>()
            monitor = kotlinx.coroutines.GlobalScope.launch(Dispatchers.IO) {
                vm.uiState.collect { state -> samples += System.nanoTime() to state }
            }
            pollUntil(timeoutMillis = 5_000) { samples.isNotEmpty() }

            // O toque, disparado na mesma thread do `viewModelScope` (Main), como a Compose UI faria de verdade.
            val clickIssuedAtNanos = System.nanoTime()
            val accepted = runBlocking(mainThread) { vm.onGuessDealNumber(wrongNumber) }
            withClue("[seed=$seed, mode=$mode] o toque foi ignorado — não dá pra provar nada sem o palpite ser aceito") {
                accepted.shouldBeTrue()
            }

            // Espera (tempo real) a reação própria terminar de vez (as duas pausas em sequência, §3.6) ou, em
            // individual, a vez do próprio humano começar de verdade (ele mesmo é quem abre a partida).
            pollUntil(timeoutMillis = 15_000) { !vm.uiState.value.isDealGuessing }

            // Só o que foi observado DEPOIS do toque interessa: antes dele, `dealGuessAwaitingServer == false` com
            // `dealGuessModalResult == null` é o estado normal de "ninguém tocou nada ainda" (não é o achado).
            // O instante é o da OBSERVAÇÃO: com a máquina carregada, o monitor pode ver só depois do toque um estado
            // publicado antes dele (`dealGuessSent` vazio, sem resultado). Esses primeiros saem da conta: para o
            // `DealGuessModal` são iguais ao estado de antes do toque e não destravam nada. Um estado assim DEPOIS de
            // o toque já ter aparecido continua sendo o defeito procurado.
            val afterClick = samples.filter { (t, _) -> t >= clickIssuedAtNanos }.map { it.second }
                .dropWhile { it.dealGuessSent.isEmpty() && it.dealGuessModalResult == null }

            val firstResult = afterClick.firstOrNull { it.dealGuessModalResult != null }
                ?: error("[seed=$seed, mode=$mode] o palpite nunca foi resolvido dentro do prazo")
            withClue("[seed=$seed, mode=$mode] selo com número diferente do tocado") {
                firstResult.dealGuessModalResult!!.guessedWidth shouldBe wrongNumber
            }
            firstResult.dealGuessModalResult!!.correct.shouldBeFalse()

            val idx = afterClick.indexOf(firstResult)
            val between = afterClick.subList(0, idx)
            val bad = between.firstOrNull { !it.dealGuessAwaitingServer && it.dealGuessModalResult == null }
            withClue(
                "[seed=$seed, mode=$mode, botDelayMillis=$botDelayMillis] achado REPRODUZIDO: " +
                    "dealGuessAwaitingServer=false com dealGuessModalResult=null entre o toque e a resolução " +
                    "chegar (prompt=${bad?.dealGuessPrompt}, snapshot.phase=${bad?.snapshot?.view?.phase}, " +
                    "sent=${bad?.dealGuessSent}, humanLegal=${bad?.snapshot?.humanLegal})",
            ) {
                bad.shouldBeNull()
            }
        } finally {
            // §3.6 nunca deixa o laço do jogo (bots de verdade, `Dispatchers.Default`) vivo depois do teste: sem
            // isto, o `GameController` de cada uma das 18 sementes continua jogando sozinho em segundo plano (os
            // bots jogam até o fim da Partida/Jogo) bem depois do método de teste retornar — e, quando essa
            // atividade atrasada finalmente tenta publicar em `viewModelScope`/`Dispatchers.Main`, encontra o
            // `mainThread` já fechado por `tearDown()` (ou, pior, outra classe de teste já rodando com seu
            // próprio `Dispatchers.Main`), travando um teste SEGUINTE sem relação nenhuma com este (achado ao
            // rodar a suíte inteira: `ScoreBreakdownTest`/`OnlineDealGuessMortoIntegrationTest` passam isolados,
            // mas falhavam com `Looper`/`TestMainDispatcherJvm` quando esta classe rodava antes deles no mesmo
            // processo do Gradle — clássico vazamento de coroutine entre testes, não um bug de produção).
            vm.viewModelScope.cancel()
            // Idempotente (cancelar um Job já cancelado não faz nada): cobre o caminho de ERRO, onde o `monitor`
            // nunca chegaria a ser cancelado no corpo do `try` (ver comentário na declaração, acima).
            monitor?.cancel()
        }
    }

    /**
     * Cenário exato do vídeo: Duplas, o assento 0 só palpita o MORTO (a mão já foi de outro assento, um robô), e
     * logo depois da resolução a vez passa a OUTRO assento (bot) — `firstSeat != mortoDealerSeat` em Duplas, então
     * o laço do `GameController` pode emendar a jogada de um robô na mesma passagem, sem pausa real nenhuma
     * (`botDelayMillis = 0`, o cenário mais agressivo para a corrida). 8 sementes diferentes, não só 1.
     */
    @Test
    fun `offline Duplas, bots reais, sem pausa - errar o palpite do morto nao destrava o indicador antes da resolucao`() {
        findSeeds(GameMode.DUPLAS, count = 8).forEach { seed ->
            checkMortoGuessRace(GameMode.DUPLAS, seed, botDelayMillis = 0)
        }
    }

    /**
     * Mesmo cenário, mas com a pausa REAL entre jogadas de robô do app de produção
     * ([GameController.DEFAULT_BOT_DELAY_MILLIS], 700 ms) — caso a corrida dependa de um tempo específico de
     * agendamento, não só de "o mais rápido possível".
     */
    @Test
    fun `offline Duplas, bots reais, com pausa de producao - errar o palpite do morto nao destrava o indicador antes da resolucao`() {
        findSeeds(GameMode.DUPLAS, count = 4, fromSeed = 1_000L).forEach { seed ->
            checkMortoGuessRace(GameMode.DUPLAS, seed, botDelayMillis = GameController.DEFAULT_BOT_DELAY_MILLIS)
        }
    }

    /**
     * Individual: `mortoDealerSeat` é sempre `firstSeat` (`DealGuess.kt`) — ao contrário de Duplas, é o PRÓPRIO
     * humano (assento 0) quem começa a jogar imediatamente depois de errar o morto, sem nenhum robô no meio. Forma
     * da corrida diferente (nenhuma "rajada" de bot — é a própria vez do humano que chega rápido demais).
     */
    @Test
    fun `offline Individual, sem pausa - errar o palpite do morto nao destrava o indicador antes da resolucao`() {
        findSeeds(GameMode.INDIVIDUAL, count = 6, excludeHandDealer = false).forEach { seed ->
            checkMortoGuessRace(GameMode.INDIVIDUAL, seed, botDelayMillis = 0)
        }
    }
}
