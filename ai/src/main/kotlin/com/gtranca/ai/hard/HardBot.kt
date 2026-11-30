package com.gtranca.ai.hard

import com.gtranca.ai.BotPlayer
import com.gtranca.ai.HARD_DEAL_GUESS_ACCURACY
import com.gtranca.ai.HardBotConfig
import com.gtranca.ai.MediumBot
import com.gtranca.ai.MediumWeights
import com.gtranca.ai.MoveQuality
import com.gtranca.ai.chooseDealGuess
import com.gtranca.engine.PublicEvent
import com.gtranca.ai.PublicHistory
import com.gtranca.engine.Action
import com.gtranca.engine.PlayerView
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Phase
import kotlin.random.Random

/**
 * Bot de dificuldade **Difícil** (§14): ISMCTS com determinização das cartas ocultas e o Médio como
 * política de simulação (ver [Ismcts] para o algoritmo).
 *
 * Como os outros bots, recebe só a [PlayerView] e as ações legais, e lembra só o histórico público
 * ([observe]): as cartas que cada assento levou do lixo (§5.2, §5.6) entram nas determinizações como cartas
 * sabidas na mão dele ([normalizeKnown]). As simulações rodam sobre mundos sorteados, nunca sobre o estado
 * real da partida.
 *
 * **Custo e thread:** [chooseAction] é síncrona e faz uma busca de CPU (até [HardBotConfig.iterations]
 * iterações e, se houver, [HardBotConfig.timeLimitMillis] ms). O `:app` deve chamá-la fora da thread
 * principal, por exemplo `withContext(Dispatchers.Default) { bot.chooseAction(view, legal) }`. O bot não
 * cria threads e não é seguro para uso concorrente: uma instância por assento, uma decisão por vez.
 *
 * Determinismo: a mesma semente e as mesmas entradas (inclusive os eventos observados) dão as mesmas escolhas
 * enquanto a busca completar as [HardBotConfig.iterations] iterações. Se o teto de tempo
 * ([HardBotConfig.timeLimitMillis], rede de segurança) for atingido, o número de iterações passa a depender
 * da máquina e a jogada deixa de ser reproduzível; [timeLimitHits] conta essas decisões.
 *
 * Robustez: se a busca falhar por qualquer exceção, a decisão é a do Médio ([searchFailures] conta isso).
 * Uma decisão com uma única ação legal (ou uma única candidata) volta direto, sem busca.
 *
 * **Distribuição certeira** (§3.6/§14.5): nas fases de palpite, antes da 1ª vez, não há árvore nem
 * simulação — é só um sorteio por probabilidade ([HARD_DEAL_GUESS_ACCURACY], 25%, [chooseDealGuess]),
 * resolvido fora do ISMCTS para não gastar o orçamento de iterações/tempo com uma decisão que não é busca.
 *
 * @param clock relógio em nanossegundos (injetável nos testes do teto de tempo).
 */
class HardBot(
    private val random: Random,
    private val config: HardBotConfig = HardBotConfig.DEFAULT,
    private val clock: () -> Long = System::nanoTime,
    /** Pesos do estilo do personagem (§14.5): ordenam as candidatas e jogam o próprio assento nas simulações. */
    weights: MediumWeights = MediumWeights(),
) : BotPlayer {

    private val history = PublicHistory()
    private val events = ArrayList<PublicEvent>()

    /** Médio com o histórico real: só ordena e poda as candidatas (não usa o RNG nessa função). */
    private val scorer = MediumBot(Random(0), weights)

    /** Iterações da última busca (0 se a decisão foi direta). Para medições e testes. */
    var lastIterations: Int = 0
        private set

    /** Na última busca, a escolha foi diferente da preferida do Médio. Para medições e testes. */
    var lastOverrodeMedium: Boolean = false
        private set

    /** Decisões em que a busca parou pelo teto de tempo (jogada não reproduzível). Para o app e o `:sim` medirem. */
    var timeLimitHits: Int = 0
        private set

    /** Decisões em que a busca falhou com exceção e a jogada foi a do Médio. */
    var searchFailures: Int = 0
        private set

    /** Cópia dos eventos públicos observados nesta partida (para testes: a busca não os altera). */
    internal fun observedEvents(): List<PublicEvent> = events.toList()

    /** Cópia das cartas sabidas na mão de cada assento, segundo o histórico público (para testes). */
    internal fun knownHands(view: PlayerView): Map<Int, List<Card>> =
        view.mode.seats.associate { it.index to history.knownHand(it).toList() }

    override fun observe(event: PublicEvent) {
        history.record(event)
        scorer.observe(event)
        events += event
    }

    override fun onNewRound() {
        history.clear()
        scorer.onNewRound()
        events.clear()
    }

    override fun chooseAction(view: PlayerView, legal: List<Action>): Action {
        require(legal.isNotEmpty()) { "Sem ações legais" }
        lastIterations = 0
        lastOverrodeMedium = false
        if (legal.size == 1) return legal.single()
        // §3.6 palpite da distribuição certeira: é sorteio por probabilidade (§14.5), não uma decisão de jogo
        // com busca; resolvido direto, sem gastar o orçamento de iterações/tempo do ISMCTS.
        if (view.phase == Phase.DEAL_GUESS_HAND || view.phase == Phase.DEAL_GUESS_MORTO) {
            return chooseDealGuess(view, legal, random, HARD_DEAL_GUESS_ACCURACY)
        }
        val result = try {
            val known = normalizeKnown(view, history)
            Ismcts(config, random, clock).search(view, legal, scorer, known, events.toList())
        } catch (_: Exception) {
            // Uma falha da busca nunca derruba a partida: joga como o Médio.
            searchFailures++
            return scorer.chooseAction(view, legal)
        }
        lastIterations = result.iterations
        lastOverrodeMedium = result.action != result.baseline
        if (result.hitTimeLimit) timeLimitHits++
        // A busca só devolve candidatas tiradas de `legal`; a conferência é só uma garantia extra.
        return result.action.takeIf { it in legal } ?: scorer.chooseAction(view, legal)
    }

    /**
     * Qualidade (0..100) de [chosen] entre as [legal] ações de [view], pela métrica do Difícil (XP de
     * desempenho, `docs/plano-xp.md`, Extensão 4): a mesma busca ISMCTS de [chooseAction]
     * ([Ismcts.evaluate]), com [chosen] sempre forçada a entrar nas candidatas da raiz — mesmo fora do
     * recorte que [MediumBot.rankedCandidates] traria por conta própria (ex. um descarte claramente ruim
     * que o Médio nunca sugeriria) — e normalizada entre a melhor e a pior vantagem média **entre as
     * candidatas realmente avaliadas**, não entre todas as [legal] (rodar a busca inteira para cada ação
     * legal custaria iterações × candidatas, não o orçamento de uma única busca).
     *
     * `null` nas mesmas condições de [MediumBot.evaluate]: fases fora da V1
     * ([Phase.DEAL_GUESS_HAND]/[Phase.DEAL_GUESS_MORTO]/[Phase.FINISHED]), uma única ação legal, ou quando
     * a busca não discrimina [chosen] de nenhuma candidata (melhor == pior entre as vantagens avaliadas).
     * Também `null` se a busca falhar por qualquer exceção (mesmo risco de [determinize] falhar que
     * [chooseAction] já trata) — ao contrário de [chooseAction], não existe "cair para o Médio" numa
     * avaliação, só "sem avaliação"; não conta em [searchFailures].
     *
     * **Custo: o MESMO orçamento de uma única busca** ([HardBotConfig.iterations]/
     * [HardBotConfig.timeLimitMillis] de [config], ~800 ms no pior caso com [HardBotConfig.DEFAULT]) —
     * nunca multiplicado pelo número de [legal] nem pelo de candidatas. Como [chooseAction], é síncrona e
     * de CPU: o `:app` deve chamá-la fora da thread principal.
     *
     * Sem efeito colateral observável: não altera [events]/histórico nem [view] (mesma garantia de
     * [chooseAction] — ver o teste `chooseAction nao altera o historico publico nem a vista`), e não muda
     * [lastIterations]/[lastOverrodeMedium]/[timeLimitHits]/[searchFailures] (métricas de [chooseAction]).
     *
     * @param onProgress ver [Ismcts.evaluate]; repassado sem alteração (`docs/plano-xp.md`, Extensão 9).
     */
    fun evaluate(
        view: PlayerView,
        legal: List<Action>,
        chosen: Action,
        onProgress: ((completed: Int, total: Int) -> Unit)? = null,
    ): MoveQuality? {
        require(chosen in legal) { "chosen deve estar em legal" }
        if (view.phase == Phase.DEAL_GUESS_HAND || view.phase == Phase.DEAL_GUESS_MORTO || view.phase == Phase.FINISHED) {
            return null
        }
        if (legal.size <= 1) return null
        val advantages = try {
            val known = normalizeKnown(view, history)
            Ismcts(config, random, clock).evaluate(view, legal, scorer, known, events.toList(), chosen, onProgress)
        } catch (_: Exception) {
            return null
        }
        val chosenScore = advantages[chosen.key()] ?: return null
        val best = advantages.values.maxOf { it }
        val worst = advantages.values.minOf { it }
        if (best == worst) return null
        val quality = ((chosenScore - worst) / (best - worst) * 100.0).coerceIn(0.0, 100.0)
        return MoveQuality(quality = quality, chosenScore = chosenScore, bestScore = best, worstScore = worst)
    }
}
