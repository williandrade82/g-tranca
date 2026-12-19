package com.gtranca.game

import com.gtranca.ai.BotPlayer
import com.gtranca.ai.HardBotConfig
import com.gtranca.ai.MediumBot
import com.gtranca.ai.hard.HardBot
import com.gtranca.data.XpDecision
import com.gtranca.engine.PublicEvent
import com.gtranca.ai.createBot
import com.gtranca.engine.Action
import com.gtranca.engine.PlayerView
import com.gtranca.engine.RoundEngine
import com.gtranca.engine.finishRound
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Match
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundRecord
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.RuleError
import com.gtranca.engine.model.RuleResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.play
import com.gtranca.engine.startMatch
import com.gtranca.engine.startNextRound
import com.gtranca.engine.viewFor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random

/** Etapa do jogo, do ponto de vista de quem acompanha. */
enum class Stage {
    /** Partida em andamento. */
    PLAYING,

    /** Partida encerrada e pontuada (§12); aguarda a confirmação para a próxima (§13: inclui o empate). */
    ROUND_OVER,

    /** §13 jogo terminado com vencedor (inclusive por desistência, §13.1). */
    GAME_OVER,
}


/**
 * Estado publicado pelo [GameController]. Tudo o que a interface precisa, **sem** o estado completo da
 * partida: a mesa vem de `viewFor(viewerSeat)` (mãos dos outros, monte e mortos só como tamanhos).
 *
 * @property view vista do assento [viewerSeat] (o humano).
 * @property history partidas encerradas, com o detalhamento §12 ([RoundRecord.scores]).
 * @property humanLegal ações legais do humano quando o controlador espera a jogada dele; vazia caso contrário.
 * @property humanRequestId identificador do pedido ao humano a que [humanLegal] se refere (0 sem pedido); a
 *   interface o devolve em [GameController.submit] e [GameController.explain].
 * @property thinkingSeat bot que está decidindo (inclui a pausa entre jogadas), ou `null`.
 * @property turnEvents por assento ([Seat.index]), as ações públicas da vez mais recente (ou atual) dele
 *   nesta partida.
 * @property turnRedThrees por assento ([Seat.index]), os 3 vermelhos baixados na vez mais recente (ou atual) dele.
 * @property resigned §13.1 o humano desistiu: [winner] é o outro lado e a partida em andamento não foi pontuada.
 */
data class GameSnapshot(
    val config: GameConfig,
    val viewerSeat: Seat,
    val view: PlayerView,
    val roundNumber: Int,
    val totals: List<Int>,
    val history: List<RoundRecord>,
    val stage: Stage,
    val winner: Side?,
    val humanLegal: List<Action>,
    val thinkingSeat: Seat?,
    val turnEvents: List<List<PublicEvent>>,
    val humanRequestId: Long = 0,
    val resigned: Boolean = false,
    /** §3.5, §6.5 por assento, os 3 vermelhos que ele baixou na vez mais recente (ou atual) dele. */
    val turnRedThrees: List<List<Card>> = emptyList(),
    /** Por assento, depois de quantas ações da vez cada 3 vermelho de [turnRedThrees] foi baixado (ordem real da vez). */
    val turnRedThreeAfter: List<List<Int>> = emptyList(),
) {
    val viewerSide: Side get() = view.side

    /** É a vez do humano e o controlador espera a escolha dele. */
    val isHumanTurn: Boolean get() = humanLegal.isNotEmpty()
}

/**
 * Laço do jogo (§15): pergunta a ação ao jogador da vez, confere que está em `legalActions`, monta o
 * [PublicEvent] **antes** de aplicar (depois o lixo já foi levado), aplica no motor, avisa todos os bots e
 * publica o novo [state]. A cada partida distribuída chama `onNewRound()` em todos os bots. Ao fim de cada
 * partida pontua (`finishRound`) e, se houver humano, espera [continueToNextRound] antes de distribuir a
 * próxima.
 *
 * Mesmo procedimento de `Simulator.runGame` (`:sim`): o jogo é `startMatch(mode, alvo, Random(gameSeed))` e
 * cada bot recebe `Random(botSeed(gameSeed, assento))`. Com os mesmos bots e semente, o resultado é idêntico,
 * desde que nenhuma decisão dependa do relógio: o Difícil do app tem teto de 800 ms (`HardBotConfig.DEFAULT`) e,
 * quando o atinge, a escolha passa a depender da máquina. Por isso a partida salva guarda o `Match` e os eventos,
 * e nunca é refeita a partir da semente.
 *
 * Os 3 vermelhos (§6.5) continuam automáticos no motor; quem baixou cada um está no registro público
 * `PlayerView.redThreeLog`, que a interface usa para encenar as trocas.
 *
 * Kotlin puro (sem Android): testável na JVM. Todo o processamento (motor e decisões dos bots, inclusive a
 * busca de CPU do Difícil) roda em [computeDispatcher], nunca na thread principal.
 *
 * **Vários humanos (§16, multijogador):** [players] pode ter um [HumanPlayer] por assento. Cada humano tem o seu pedido
 * (`humanRequestId` do snapshot dele), a sua vista ([stateOf]) e o seu [explain]/[submit]; [state] é a vista do
 * [viewerSeat]. Cada jogada aplicada sai uma vez em [events]. Um assento pode trocar de dono durante o jogo
 * ([replaceWithBot], [replacePlayer]) sem reiniciar nada. Com [PacingPolicy.FREE] o laço não espera nenhuma encenação
 * de um aparelho: só pára para a decisão de um humano.
 *
 * @param players quem ocupa cada assento, por [Seat.index].
 * @param viewerSeat assento cuja vista é publicada em [state] (o humano deste aparelho; num jogo só de bots, qualquer um).
 * @param botDelayMillis pausa antes de cada jogada de bot, para o humano acompanhar (0 nos testes; ignorada em [PacingPolicy.FREE]).
 * @param pacing ver [PacingPolicy]; o padrão é o jogo local de sempre.
 */
class GameController(
    val config: GameConfig,
    /**
     * Semente do jogo: determina **todas** as cartas (mãos, monte e mortos de todas as partidas). Só para
     * persistência e testes; nunca a exiba nem a coloque no estado da interface.
     */
    val gameSeed: Long,
    private val players: List<SeatPlayer>,
    private val viewerSeat: Seat = Seat(0),
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val botDelayMillis: Long = DEFAULT_BOT_DELAY_MILLIS,
    /** Pausa depois da distribuição de cada partida (com humano), para a interface animar as cartas antes da 1ª jogada. */
    private val dealDelayMillis: Long = 0,
    /** Jogo salvo a retomar (mesmo `Match` e os eventos públicos da partida atual), ou `null` para um jogo novo. */
    private val restored: RestoredGame? = null,
    /**
     * Chamado sob a trava, sem suspender, a cada ponto de salvamento: depois de cada ação aplicada, ao pontuar a
     * partida e ao distribuir a próxima. Deve só repassar a foto (a gravação fica fora do laço).
     */
    private val onSave: ((SaveSnapshot) -> Unit)? = null,
    /**
     * XP de desempenho (`docs/plano-xp.md`, Extensão 4): também avaliar cada jogada do humano pela métrica do
     * Difícil, em segundo plano. Custa até [HardBotConfig.timeLimitMillis] por decisão (bem mais que o Médio), por
     * isso **desligado por padrão**: só vale ligar onde o resultado é de fato gravado (hoje o jogo offline contra
     * robôs; nunca o multijogador local, que ainda não lê `hardQuality`) — e nunca nos testes que não testam isto,
     * para não pagar ~800 ms por jogada do humano à toa.
     */
    private val enableHardXp: Boolean = false,
    /** Orçamento da avaliação do Difícil quando [enableHardXp]; testável com um `HardBotConfig` barato. */
    private val hardXpConfig: HardBotConfig = HardBotConfig.DEFAULT,
    /**
     * XP de desempenho (Extensão 7, `docs/plano-xp.md`): chamado (fora da thread principal) toda vez que uma nota
     * do Difícil termina — mesmo bem depois do Jogo já ter sido gravado (a fila sobrevive ao fim da tela). Quem
     * chama decide o que fazer com isso (ex. corrigir o Jogo já salvo); `null` não agenda nada a mais.
     */
    private val onHardQualityReady: ((seat: Seat, decisionIndex: Int, hardQuality: Double) -> Unit)? = null,
    private val pacing: PacingPolicy = PacingPolicy.LOCAL_ANIMATED,
) {
    init {
        require(players.size == config.mode.seatCount) { "Um jogador por assento: ${config.mode.seatCount}" }
        require(players.filterIsInstance<HumanPlayer>().let { it.size == it.distinct().size }) { "Um HumanPlayer por assento" }
        config.mode.requireSeat(viewerSeat)
        require(botDelayMillis >= 0) { "Pausa negativa" }
    }

    /** Quem ocupa cada assento agora (muda com [replacePlayer]); só se altera sob a trava. */
    @Volatile
    private var current: List<SeatPlayer> = players.toList()

    private fun humanSeats(): List<Seat> = config.mode.seats.filter { current[it.index] is HumanPlayer }

    private fun bots(): List<BotPlayer> = current.filterIsInstance<BotSeatPlayer>().map { it.bot }

    /** Há humano e o ritmo é o do aparelho local: o laço espera as encenações da interface. */
    private fun animated(): Boolean = pacing == PacingPolicy.LOCAL_ANIMATED && humanSeats().isNotEmpty()

    /** Assento do humano a que [submit] e [explain] sem assento se referem: o único humano, ou o do [viewerSeat]. */
    private fun primarySeat(): Seat = humanSeats().singleOrNull() ?: viewerSeat
    private val started = AtomicBoolean(false)
    private val nextRoundSignal = Channel<Unit>(Channel.CONFLATED)
    private val awaitingNextRound = AtomicBoolean(false)

    /** Escala da pausa da distribuição (velocidade das animações escolhida pelo jogador; 1 = normal). */
    @Volatile
    var dealDelayScale: Double = 1.0
    private val requestCounter = AtomicLong(0)
    private val presentationSignal = Channel<Unit>(Channel.CONFLATED)
    private val dealAnimationSignal = Channel<Int>(Channel.CONFLATED)

    /**
     * Encenação de trocas de 3 vermelho que o controlador espera (§3.5, §6.5): a partida e o tamanho do registro
     * (`redThreeLog`) depois das trocas a encenar; `null` se nenhuma. Ver [presentationDone].
     */
    private data class PresentationKey(val roundNumber: Int, val logSize: Int)

    private val awaitingPresentation = AtomicReference<PresentationKey?>(null)

    /**
     * §3.6 palpite da distribuição certeira que o controlador espera a interface reconhecer antes de pedir a
     * próxima jogada (a reação em tela cheia, quando houver, só fecha com o toque do jogador): a partida e qual
     * fase ([hand] = mão, `false` = morto) acabou de resolver. `null` se nada em aberto. Ver [guessRevealDone].
     */
    private data class GuessRevealKey(val roundNumber: Int, val hand: Boolean)

    private val awaitingGuessReveal = AtomicReference<GuessRevealKey?>(null)
    private val guessRevealSignal = Channel<Unit>(Channel.CONFLATED)

    /**
     * Trava única do estado do jogo: aplicar uma ação, encerrar/iniciar partida, publicar o snapshot e desistir
     * (§13.1) acontecem sob ela. Assim a desistência, vinda da thread principal, nunca intercala com o laço (que
     * roda em [computeDispatcher]): ou a ação/pontuação já aconteceu antes, ou não acontece mais. Nunca suspender
     * com a trava.
     */
    private val lock = Any()

    @Volatile
    private var match: Match = restored?.match ?: startMatch(config.mode, config.targetScore, Random(gameSeed), config.rules)

    @Volatile
    private var turnEvents: List<List<PublicEvent>> = List(config.mode.seatCount) { emptyList() }

    /** §3.5 os 3 vermelhos baixados na vez mais recente de cada assento (detalhe da última jogada). */
    private val turnReds = TurnRedThrees(config.mode.seatCount)

    /** Eventos públicos da partida atual, em ordem (vão para o jogo salvo). */
    @Volatile
    private var roundEvents: List<PublicEvent> = emptyList()

    /**
     * XP de desempenho (`docs/plano-xp.md`): avalia cada jogada do humano pela régua do Médio ([MediumBot.evaluate]).
     * O RNG não é consumido por `evaluate`, então qualquer instância serve (mesmo padrão do `HardBot`, que já usa
     * `MediumBot(Random(0), weights)` só para pontuar).
     */
    private val xpScorer = MediumBot(Random(0))

    /** Decisões avaliáveis (`docs/plano-xp.md`) do humano nesta partida, por assento ([Seat.index]), em ordem. */
    private val xpDecisions = mutableMapOf<Int, MutableList<XpDecision>>()

    /**
     * XP de desempenho (Extensão 4): instância dedicada só para [HardBot.evaluate] (nunca joga, só pontua) —
     * mesmo padrão de [xpScorer]. Ao contrário dele, o Difícil consome o RNG de verdade (busca estocástica); a
     * semente fixa só define o ponto de partida, cada chamada segue dali. Recebe os mesmos [onNewRound]/[observe]
     * que os bots de verdade (ver [loop]), para que a determinização das cartas ocultas use o mesmo histórico
     * público que um Difícil jogando este assento teria.
     */
    private val xpHardScorer = HardBot(Random(1), hardXpConfig)

    /**
     * Notas do Difícil (Extensão 4) já concluídas, por assento e índice da decisão em `xpDecisions[seat]`.
     * `ConcurrentHashMap` porque [scheduleHardEvaluation] escreve em segundo plano enquanto [xpDecisions] (função)
     * pode ser lida de fora do laço principal, ao fim do Jogo.
     */
    private val hardQualities = ConcurrentHashMap<Pair<Int, Int>, Double>()

    /**
     * Uma instância de [HardBot] não é segura para uso concorrente ("uma decisão por vez"): todo
     * [scheduleHardEvaluation] roda neste dispatcher de paralelismo 1 — em fila, nunca duas avaliações ao mesmo
     * tempo, sem travar o laço principal do jogo (que continua em [computeDispatcher]).
     */
    private val hardEvalDispatcher = computeDispatcher.limitedParallelism(1)

    /**
     * Escopo das avaliações do Difícil (Extensão 7, `docs/plano-xp.md`): **não** é o `coroutineScope` de [run] —
     * de propósito, um `SupervisorJob` próprio, para sobreviver ao fim do jogo e até a tela ser fechada (a fila
     * atrasada de uma vez rápida no fim da Partida termina de avaliar depois, e [onHardQualityReady] corrige o
     * Jogo já gravado). Só morre com o processo.
     */
    private val hardEvalScope = CoroutineScope(SupervisorJob() + hardEvalDispatcher)

    /**
     * Decisões (`docs/plano-xp.md`, extensão "histórico jogada a jogada") do humano do [seat] ao longo deste
     * jogo, na ordem em que aconteceram; vazia para um assento de bot ou sem nenhuma jogada avaliável. Decidir se
     * isso é gravado (e quando) é responsabilidade de quem chama (hoje só o jogo offline contra robôs, nunca o
     * multijogador). Cada decisão já vem com [XpDecision.hardQuality] preenchido, se [enableHardXp] e a avaliação
     * já tiver terminado a tempo — as que não deram tempo chegam depois por [onHardQualityReady].
     */
    fun xpDecisions(seat: Seat = primarySeat()): List<XpDecision> =
        xpDecisions[seat.index]?.mapIndexed { i, decision ->
            hardQualities[seat.index to i]?.let { decision.copy(hardQuality = it) } ?: decision
        }.orEmpty()

    /** Agenda a nota do Difícil da decisão [decisionIndex] de [seat] em segundo plano (ver [hardEvalDispatcher]). */
    private fun scheduleHardEvaluation(
        seat: Seat,
        decisionIndex: Int,
        view: PlayerView,
        legal: List<Action>,
        action: Action,
        roundNumber: Int,
        turnNumber: Int,
    ) {
        // Extensão 9 (`docs/plano-xp.md`): anota a fila global antes de entrar no dispatcher (mesmo que ainda não
        // tenha começado a rodar) — é o que alimenta o indicador "robô pensando" em qualquer tela.
        val queued = HardEvalMonitor.enqueue(roundNumber, turnNumber)
        hardEvalScope.launch {
            val running = HardEvalMonitor.start(queued)
            val hardQuality = try {
                runCatching {
                    xpHardScorer.evaluate(view, legal, action) { completed, total ->
                        HardEvalMonitor.updateProgress(running.id, completed, total)
                    }
                }.getOrNull()?.quality
            } finally {
                HardEvalMonitor.complete(running)
            }
            if (hardQuality != null) {
                hardQualities[seat.index to decisionIndex] = hardQuality
                // Extensão 7: avisa mesmo que o Jogo já tenha sido gravado (a avaliação não deu tempo antes) —
                // quem estiver ouvindo (`GameViewModel`) corrige o registro já salvo, sem travar nada aqui.
                onHardQualityReady?.invoke(seat, decisionIndex, hardQuality)
            }
        }
    }

    init {
        require(restored == null || restored.match.mode == config.mode) { "Jogo salvo de outro modo" }
        if (restored != null) {
            // Retomada: a vista da última vez de cada assento vem do log; trocas já passadas não se reencenam.
            roundEvents = restored.events
            restored.events.forEach(::recordEvent)
        } else if (animated() && hasStartSwaps()) {
            // §3.5 com humano, a 1ª jogada espera a encenação das trocas do início da vez do 1º jogador (ver [dealPresentationDone]).
            awaitingPresentation.set(PresentationKey(1, match.currentRound.redThreeLog.size))
        }
    }

    /** Por assento ([Seat.index]), identificador e partida do pedido em aberto ao humano dele; ausente fora da espera. */
    private val humanRequests = java.util.concurrent.atomic.AtomicReference<Map<Int, Pair<Long, RoundState>>>(emptyMap())

    private fun setRequest(seat: Seat, request: Pair<Long, RoundState>?) {
        humanRequests.updateAndGet { if (request == null) it - seat.index else it + (seat.index to request) }
    }

    private val _events = MutableSharedFlow<GameEvent>(extraBufferCapacity = EVENT_BUFFER)

    /**
     * Cada jogada processada, em ordem (§16.6). Só informação pública ([GameEvent]). Quem retransmite deve consumir sem
     * demora: o buffer é de [EVENT_BUFFER] eventos e, se encher, o evento novo é descartado (nunca bloqueia o jogo).
     */
    val events: SharedFlow<GameEvent> = _events.asSharedFlow()

    /** §13.1 o humano desistiu: nada mais é aplicado nem publicado além do fim de jogo. */
    @Volatile
    private var resignedWinner: Side? = null

    @Volatile
    private var loopJob: Job? = null

    /** Uma vista por assento humano (mais a do [viewerSeat]), por [Seat.index]. */
    private val seatStates = ConcurrentHashMap<Int, MutableStateFlow<GameSnapshot>>().also { states ->
        (humanSeats() + viewerSeat).distinct().forEach { seat ->
            states[seat.index] = MutableStateFlow(snapshot(seat, initialStage(), humanLegal = emptyList(), thinkingSeat = null))
        }
    }

    /** Estado atual para a interface deste aparelho: a vista do [viewerSeat]. */
    val state: StateFlow<GameSnapshot> = seatStates.getValue(viewerSeat.index).asStateFlow()

    /**
     * Estado atual na vista do [seat] humano (§16.4): a mão é só a dele, e as ações legais e o pedido são os dele.
     * Só existe para os assentos humanos (e o [viewerSeat]).
     */
    fun stateOf(seat: Seat): StateFlow<GameSnapshot> =
        (seatStates[seat.index] ?: error("Sem vista para o assento ${seat.index}")).asStateFlow()

    /** Fluxos sem junção por assento ([updatesOf]), criados sob a trava quando alguém pede. */
    private val seatUpdates = ConcurrentHashMap<Int, MutableSharedFlow<GameSnapshot>>()

    /**
     * §16.6 cada vista publicada para o [seat], em ordem e **sem juntar** ([stateOf] guarda só a última): uma por jogada,
     * para outro aparelho animar uma jogada por vez. Começa pela vista atual. Só o multijogador usa; o jogo local segue
     * com [state].
     */
    fun updatesOf(seat: Seat): Flow<GameSnapshot> = synchronized(lock) {
        val current = stateOf(seat).value
        seatUpdates.getOrPut(seat.index) {
            MutableSharedFlow<GameSnapshot>(replay = 1, extraBufferCapacity = SEAT_UPDATES_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)
                .also { it.tryEmit(current) }
        }.asSharedFlow()
    }

    /** Publica a vista do assento [index] no [StateFlow] dele e no fluxo sem junção; chamar só com a trava. */
    private fun setSeatLocked(index: Int, flow: MutableStateFlow<GameSnapshot>, snapshot: GameSnapshot) {
        flow.value = snapshot
        seatUpdates[index]?.tryEmit(snapshot)
    }

    /**
     * Jogo atual completo, para persistência e testes. **Não** use para desenhar a mesa (contém as mãos de
     * todos, o monte e os mortos): a interface usa [state].
     */
    val currentMatch: Match get() = match

    private val resigned: Boolean get() = resignedWinner != null

    /**
     * Roda o jogo até o fim (§13) ou até a desistência (§13.1). Só pode ser chamado uma vez. Cancelável: ao
     * cancelar, a espera pelo humano ou pela confirmação de nova partida é interrompida.
     */
    suspend fun run() {
        check(started.compareAndSet(false, true)) { "O jogo já foi iniciado" }
        coroutineScope {
            val job = launch(computeDispatcher) { loop() }
            loopJob = job
            if (resigned) job.cancel()
        }
    }

    private suspend fun loop() {
        var resuming = restored != null
        while (true) {
            // §13 partida já pontuada sem a próxima distribuída (fim de partida, ou jogo retomado nesse ponto): espera a
            // confirmação do humano e distribui a próxima (§4.1).
            val awaitNext = synchronized(lock) {
                if (match.isOver || resigned) return
                if (!match.isAwaitingNextRound) return@synchronized false
                if (humanSeats().isNotEmpty()) awaitingNextRound.set(true)
                publishLocked(Stage.ROUND_OVER)
                true
            }
            if (awaitNext) {
                if (humanSeats().isNotEmpty()) nextRoundSignal.receive()
                synchronized(lock) {
                    if (resigned) return
                    match = match.startNextRound()
                    roundEvents = emptyList()
                    save()
                }
                resuming = false
            }
            val freshDeal = !resuming
            val waitDeal = synchronized(lock) {
                if (match.isOver || resigned) return
                bots().forEach { it.onNewRound() }
                if (enableHardXp) xpHardScorer.onNewRound()
                if (resuming) {
                    // Retomada no meio da partida: os bots reconstroem a memória com os eventos públicos já aplicados.
                    roundEvents.forEach { event ->
                        bots().forEach { it.observe(event) }
                        if (enableHardXp) xpHardScorer.observe(event)
                    }
                    publishLocked(Stage.PLAYING)
                    return@synchronized false
                }
                turnEvents = List(config.mode.seatCount) { emptyList() }
                turnReds.reset(match.currentRound.redThreeLog)
                turnReds.beginTurn(match.currentRound.currentSeat)
                roundEvents = emptyList()
                // Com humano, a 1ª jogada só acontece depois de a interface encenar as trocas de 3 vermelho do início da
                // vez do 1º jogador (§3.5). Sem humano (bots, :sim), não há espera.
                val wait = animated() && hasStartSwaps()
                // Na 1ª partida a espera já foi armada na construção (o 1º snapshot pode ser igual ao inicial).
                if (wait && match.roundNumber > 1) {
                    awaitingPresentation.set(PresentationKey(match.roundNumber, match.currentRound.redThreeLog.size))
                }
                _events.tryEmit(GameEvent.RoundStarted(match.roundNumber))
                publishLocked(Stage.PLAYING)
                wait
            }
            resuming = false
            // A pausa da distribuição vem antes da espera das trocas do início da vez: elas só são encenadas depois da
            // distribuição, então o tempo total é o maior dos dois, e não a soma (sem pausa morta depois do "Baixar").
            // §3.6 com o palpite da distribuição certeira ligado, a partida começa numa dessas fases em vez de já
            // esperar a animação da distribuição: ela só acontece depois dos dois palpites resolvidos (mais abaixo,
            // junto do `GuessDealRange` que sai de [Phase.DEAL_GUESS_MORTO]). Na 1ª partida, o 1º palpite ainda espera o
            // "Prepare-se!" (como a distribuição esperaria, sem a regra).
            val startPhase = match.currentRound.phase
            if (freshDeal && animated() && dealDelayMillis > 0) {
                if (startPhase == Phase.DEAL_GUESS_HAND || startPhase == Phase.DEAL_GUESS_MORTO) {
                    if (match.roundNumber == 1) delay(com.gtranca.net.PREPARE_MILLIS)
                } else {
                    awaitDealAnimation(match.roundNumber)
                }
            }
            if (waitDeal) presentationSignal.receive()
            while (true) {
                val round = synchronized(lock) {
                    if (resigned) return
                    match.currentRound
                }
                if (round.phase == Phase.FINISHED) break
                val seat = round.currentSeat
                val legal = RoundEngine.legalActions(round, seat, match.rules)
                check(legal.isNotEmpty()) { "Assento ${seat.index} sem ações legais na fase ${round.phase}" }
                val player = current[seat.index]
                val chosen: Action? = when (player) {
                    is BotSeatPlayer -> {
                        publish(Stage.PLAYING, thinkingSeat = seat)
                        if (botDelayMillis > 0 && pacing == PacingPolicy.LOCAL_ANIMATED) delay(botDelayMillis)
                        player.bot.chooseAction(round.viewFor(seat, match.rules), legal)
                    }
                    is HumanPlayer -> {
                        val requestId = requestCounter.incrementAndGet()
                        val registered = synchronized(lock) {
                            if (resigned) return
                            // §16.8 o assento mudou de dono antes de o pedido abrir: refaz a vez com o novo jogador.
                            if (current[seat.index] !== player) return@synchronized false
                            setRequest(seat, requestId to round)
                            publishLocked(Stage.PLAYING, humanSeat = seat, humanLegal = legal, requestId = requestId)
                            true
                        }
                        if (!registered) {
                            null
                        } else {
                            try {
                                player.chooseAction(legal, requestId)
                            } catch (_: SeatReplacedException) {
                                null
                            } finally {
                                setRequest(seat, null)
                            }
                        }
                    }
                }
                // Assento trocado durante a decisão (§16.8, §16.9): a escolha do antigo dono é descartada.
                val action = chosen ?: continue
                check(action in legal) { "Assento ${seat.index}: ação fora de legalActions: $action" }
                // Monta o evento antes de aplicar a ação (depois o lixo já foi levado); a XP e o laço reaproveitam
                // o mesmo evento (`PublicEvent.of` é pura: montá-lo antes da trava não muda nada).
                val event = PublicEvent.of(round.discardPile, seat, action)
                if (player is HumanPlayer) {
                    val view = round.viewFor(seat, match.rules)
                    // Extensão 5 (`docs/plano-xp.md`, 29/11/2026): TODA decisão do humano é gravada, mesmo sem nota
                    // (única ação legal, ou candidatas empatadas) — antes, uma decisão forçada nem virava
                    // `XpDecision`, e o passo (ex. compra obrigatória com 3 preto travando o lixo, §5.3) sumia
                    // inteiro da tela "Jogadas do jogo", não só a nota dele.
                    val quality = xpScorer.evaluate(view, legal, action)?.quality
                    // §17.6/§17.7 marcas dos boosters b1/b2: sempre calculadas (função pura de view/legal, como
                    // discardTop); a tela histórica é que decide se desenha, conforme o Jogo tinha o booster
                    // (`docs/plano-xp.md`, Extensão 3) — GameController não precisa saber do inventário.
                    val yellowMarks = com.gtranca.engine.RedLed.marks(view)
                    val decisions = xpDecisions.getOrPut(seat.index) { mutableListOf() }
                    val decisionIndex = decisions.size
                    decisions += XpDecision(
                        roundNumber = match.roundNumber,
                        turnNumber = view.turnsBegun,
                        hand = view.hand,
                        action = action,
                        events = listOf(event),
                        quality = quality,
                        discardTop = view.discardTop,
                        redThreesLaid = turnReds.current[seat.index],
                        redThreeAfter = turnReds.currentAfter[seat.index],
                        greenLed = HumanTurnResolver.highlightedCards(view.hand, legal, selection = emptyList()),
                        yellowLed = yellowMarks.keys.toList(),
                        yellowLedFit = yellowMarks.values.toList(),
                    )
                    // Extensão 4 (`docs/plano-xp.md`): nota do Difícil em segundo plano, fora do caminho síncrono
                    // desta jogada — nunca atrasa a vez do humano nem a dos bots; sem nota do Médio não há o que
                    // comparar, então nem agenda.
                    if (enableHardXp && quality != null) {
                        scheduleHardEvaluation(seat, decisionIndex, view, legal, action, match.roundNumber, view.turnsBegun)
                    }
                }
                val waitSwaps: Boolean? = synchronized(lock) {
                    // §13.1 desistência durante a decisão (ex.: bot pensando): nada mais é aplicado.
                    if (resigned) return
                    if (current[seat.index] !== player) return@synchronized null
                    match = match.play(seat, action)
                    recordEvent(event)
                    val laid = match.currentRound.redThreeLog.drop(round.redThreeLog.size)
                    turnReds.record(seat, startsTurn(event), laid, eventsInTurn = turnEvents[seat.index].size)
                    // §3.5 a vez passou: a do próximo começa já (com as trocas de 3 vermelho do início dela), antes da compra.
                    match.currentRound.let { next ->
                        if (next.phase != Phase.FINISHED && next.currentSeat != seat) {
                            turnReds.beginTurn(next.currentSeat)
                        }
                    }
                    roundEvents = roundEvents + event
                    bots().forEach { it.observe(event) }
                    if (enableHardXp) xpHardScorer.observe(event)
                    _events.tryEmit(GameEvent.ActionApplied(match.roundNumber, event, laid))
                    save()
                    // §4.3/§6.5 com humano, uma ação que fez alguém trocar 3 vermelho (compra, reposição em cadeia,
                    // morto) só é seguida da próxima depois de a interface encenar essas trocas: assim a ordem vista é a
                    // real (compra/troca → baixas → descarte) e o descarte é sempre o último movimento de quem joga.
                    val after = match.currentRound
                    // Inclui as trocas do início da vez do PRÓXIMO jogador (§3.5), feitas na mesma passagem de vez.
                    val wait = animated() && after.phase != Phase.FINISHED && after.redThreeLog.size > round.redThreeLog.size
                    if (wait) awaitingPresentation.set(PresentationKey(match.roundNumber, after.redThreeLog.size))
                    // §3.6 BUG (relatado 2026-11-14): quando o palpite do morto resolve na MESMA ação que o início da
                    // vez do dealer (`RoundEngine.beginTurn`, acima, pode trocar um 3 vermelho dele), a interface
                    // publica os dois avisos juntos (a reação do palpite, zIndex mais alto, e "Baixar 3 vermelho") — e
                    // o jogador pode tocar no de cima (fechar a reação) ANTES de a troca ser confirmada. Arma a espera
                    // aqui, antes de publicar o snapshot e antes de esperar [presentationSignal]: o canal é conflado
                    // (`guessRevealSignal`), então um toque que chegue adiantado fica guardado até [guessRevealSignal]
                    // ser mesmo esperado, em vez de se perder (motivo do travamento: o motor nunca mais publicava o
                    // próximo pedido). Descarta primeiro qualquer sinal perdido de uma espera anterior já desarmada
                    // pelo tempo limite (ver abaixo) para não resolver esta de cara.
                    val guessKey = (action as? Action.GuessDealRange)?.takeIf { animated() }
                        ?.let { GuessRevealKey(match.roundNumber, round.phase == Phase.DEAL_GUESS_HAND) }
                    if (guessKey != null) {
                        guessRevealSignal.tryReceive()
                        awaitingGuessReveal.set(guessKey)
                    }
                    // Durante a encenação, quem trocou continua "jogando" (a vez passa ao humano só depois): o texto e o
                    // destaque seguem o adversário em vez de um "Aguarde…" neutro (cada vista exclui o próprio assento).
                    publishLocked(Stage.PLAYING, thinkingSeat = after.redThreeLog.lastOrNull()?.seat.takeIf { wait })
                    wait
                }
                if (waitSwaps == null) continue
                if (waitSwaps) presentationSignal.receive()
                // §3.6 depois de resolver um palpite, espera a interface reconhecer a reação (pílula sempre; tela cheia
                // só no toque, quando é a vez do jogador ou do parceiro dele) antes de pedir o próximo palpite ou a 1ª
                // jogada de verdade. Sem humano/ritmo animado (bots, `:sim`, anfitrião de mesa multijogador em
                // `PacingPolicy.FREE`), segue direto: ninguém vai reconhecer nada ([guessKey] fica `null`).
                if (action is Action.GuessDealRange && animated()) {
                    val key = GuessRevealKey(match.roundNumber, round.phase == Phase.DEAL_GUESS_HAND)
                    // Rede de segurança: sem o toque (bug na interface, app em segundo plano etc.), segue depois de um
                    // tempo bem generoso em vez de travar o jogo para sempre — a reação "fica até o toque" (§3.8.2 do
                    // telas-app.md) em condições normais, então isto nunca deve disparar de verdade.
                    val acknowledged = withTimeoutOrNull(GUESS_REVEAL_SAFETY_MILLIS) { guessRevealSignal.receive() } != null
                    if (!acknowledged) awaitingGuessReveal.compareAndSet(key, null)
                    // O palpite do morto é o último: só depois dele a animação da distribuição começa (adiada do
                    // início da partida, ver acima), antes da 1ª jogada de verdade.
                    if (round.phase == Phase.DEAL_GUESS_MORTO && dealDelayMillis > 0) {
                        awaitDealAnimation(match.roundNumber)
                    }
                }
                // §5.7 lixo oculto (`discardPileVisible` = não): pausa de apresentação extra depois do descarte, só
                // para dar tempo de ver a carta antes dela "desaparecer" na pilha. Só com ritmo animado (sem
                // humano, bots e `:sim` não esperam); não conta no tempo de jogada de ninguém (§18.4) porque
                // acontece aqui, antes de pedir a próxima ação, nunca durante a espera de um pedido já em aberto.
                if (action is Action.Discard && !match.rules.discardPileVisible && animated()) {
                    delay(DISCARD_HIDDEN_PAUSE_MILLIS)
                }
            }
            synchronized(lock) {
                // §13.1 a partida que terminou depois da desistência nunca é pontuada.
                if (resigned) return
                val scoredRound = match.roundNumber
                match = match.finishRound()
                lastScored = scoredRound to match.currentRound
                _events.tryEmit(GameEvent.RoundScored(scoredRound, match.history.last(), match.totals, match.winner))
                if (match.isOver) {
                    match.winner?.let { _events.tryEmit(GameEvent.GameFinished(it, resigned = false)) }
                    publishLocked(Stage.GAME_OVER)
                    return
                }
                save()
            }
            // A espera da próxima partida fica no começo do laço (mesmo caminho do jogo retomado em ROUND_OVER).
        }
    }

    /**
     * §3.5 espera a interface avisar que a distribuição da partida [roundNumber] terminou ([dealAnimationDone]); sem aviso,
     * segue depois do tempo da animação mais uma folga (rede de segurança para quem não avisa).
     */
    private suspend fun awaitDealAnimation(roundNumber: Int) {
        // Na 1ª partida a distribuição só começa depois do "Prepare-se!" sobre a mesa.
        val opening = if (roundNumber == 1) com.gtranca.net.PREPARE_MILLIS else 0
        withTimeoutOrNull((dealDelayMillis * dealDelayScale).toLong() + opening + DEAL_SIGNAL_GRACE_MILLIS) {
            while (dealAnimationSignal.receive() != roundNumber) Unit
        }
    }

    /** A interface terminou de animar a distribuição da partida [roundNumber]: libera a 1ª jogada (e as trocas do início). */
    fun dealAnimationDone(roundNumber: Int) {
        dealAnimationSignal.trySend(roundNumber)
    }

    /**
     * §3.6 a interface reconheceu o palpite resolvido ([hand] = mão, `false` = morto) da partida [roundNumber]: libera o
     * próximo pedido (o palpite seguinte, ou a 1ª jogada de verdade, depois dos dois resolvidos). Sem reação em tela
     * cheia (não é a vez nem do jogador nem do parceiro dele), a interface chama isto assim que mostra só a pílula, sem
     * esperar toque nenhum; com reação em tela cheia, só no toque de "Toque na tela para fechar.". Ignorada se o
     * controlador não espera por este palpite (jogo sem humano, ou pedido já liberado). Devolve se foi aceita.
     */
    fun guessRevealDone(roundNumber: Int, hand: Boolean): Boolean {
        val key = GuessRevealKey(roundNumber, hand)
        val current = awaitingGuessReveal.get() ?: return false
        if (current != key || !awaitingGuessReveal.compareAndSet(current, null)) return false
        return guessRevealSignal.trySend(Unit).isSuccess
    }

    /** Ponto de salvamento: repassa a foto do jogo (sob a trava; a gravação fica fora do laço). */
    private fun save() {
        onSave?.invoke(SaveSnapshot(match, roundEvents, botRandomCalls()))
    }

    /** Etapa do primeiro snapshot (o jogo retomado pode estar no fim de uma partida). */
    private fun initialStage(): Stage = when {
        match.isOver -> Stage.GAME_OVER
        match.isAwaitingNextRound -> Stage.ROUND_OVER
        else -> Stage.PLAYING
    }

    /** Foto atual do jogo para salvar (mesmo conteúdo dos pontos de salvamento). */
    fun saveSnapshot(): SaveSnapshot = synchronized(lock) { SaveSnapshot(match, roundEvents, botRandomCalls()) }

    /** Posição do sorteio de cada assento (0 para o humano), para o jogo retomado continuar igual. */
    private fun botRandomCalls(): List<Long> = current.map { (it as? BotSeatPlayer)?.random?.calls ?: 0L }

    /**
     * Confirmação do humano para distribuir a próxima partida (tela de fim de partida). Ignorada fora da
     * etapa [Stage.ROUND_OVER]; devolve se foi aceita.
     */
    fun continueToNextRound(): Boolean {
        if (resigned) return false
        if (!awaitingNextRound.compareAndSet(true, false)) return false
        return nextRoundSignal.trySend(Unit).isSuccess
    }

    /**
     * A interface terminou de encenar as trocas de 3 vermelho da distribuição da partida [roundNumber]: libera a 1ª
     * jogada. Ignorada se o controlador não espera essa partida; devolve se foi aceita.
     */
    fun dealPresentationDone(roundNumber: Int): Boolean {
        val key = awaitingPresentation.get() ?: return false
        return key.roundNumber == roundNumber && hasStartSwaps() && presentationDone(roundNumber, key.logSize)
    }

    /**
     * A interface terminou de encenar as trocas de 3 vermelho da partida [roundNumber] até o registro ter [logSize]
     * entradas (§3.5, §6.5): libera a próxima ação. Aceita só a espera exata em aberto; confirmação tardia, de outra
     * partida, de um registro menor ou depois da desistência é recusada. Devolve se foi aceita.
     */
    fun presentationDone(roundNumber: Int, logSize: Int): Boolean {
        if (resigned) return false
        val key = PresentationKey(roundNumber, logSize)
        val current = awaitingPresentation.get() ?: return false
        if (current != key || !awaitingPresentation.compareAndSet(current, null)) return false
        return presentationSignal.trySend(Unit).isSuccess
    }

    /**
     * Envia a jogada do humano para o pedido [requestId] (o de [GameSnapshot.humanRequestId] em que ela foi
     * resolvida). Recusada se o pedido não é mais o em aberto ou se a ação não está em `legal`.
     */
    fun submit(action: Action, requestId: Long): Boolean = submit(primarySeat(), action, requestId)

    /** Como [submit], para o humano do [seat] (§16.1: o anfitrião só aceita a jogada de quem tem o pedido em aberto). */
    fun submit(seat: Seat, action: Action, requestId: Long): Boolean {
        if (resigned) return false
        return (current.getOrNull(seat.index) as? HumanPlayer)?.submit(action, requestId) ?: false
    }

    /**
     * Motivo pelo qual [action] do humano seria recusada (`RoundEngine.validate`), ou `null` se ela é válida ou se
     * o pedido [requestId] não é mais o em aberto. Valida contra a partida desse pedido, a mesma das ações
     * publicadas em [GameSnapshot.humanLegal]: um toque atrasado nunca recebe o motivo de outra situação.
     * Só devolve o motivo, nunca o estado oculto.
     */
    fun explain(action: Action, requestId: Long): RuleError? = explain(primarySeat(), action, requestId)

    /** Como [explain], para o humano do [seat]. */
    fun explain(seat: Seat, action: Action, requestId: Long): RuleError? {
        val (id, round) = humanRequests.get()[seat.index] ?: return null
        if (id != requestId || resigned) return null
        return (RoundEngine.validate(round, seat, action, match.rules) as? RuleResult.Failure)?.error
    }

    /** Última partida pontuada (número e a partida encerrada), para a vista de fim de partida de cada assento (§16.11). */
    @Volatile
    private var lastScored: Pair<Int, RoundState>? = null

    /**
     * §16.11 vista do [seat] na partida [roundNumber] já encerrada (a mesa final, só com a mão dele), mesmo que a próxima
     * já tenha sido distribuída; `null` se essa não é a última partida pontuada.
     */
    fun roundEndViewOf(seat: Seat, roundNumber: Int): PlayerView? {
        val (number, round) = lastScored ?: return null
        return if (number == roundNumber) round.viewFor(seat, match.rules) else null
    }

    /** §13.1 desistência do humano deste aparelho: [resign] do [viewerSeat] (o jogo local de sempre). */
    fun resign(): Boolean = resign(viewerSeat)

    /**
     * §13.1 desistência do humano do [seat]: o jogo termina imediatamente, o outro lado vence e a partida em andamento não
     * é pontuada (os totais ficam como estavam). Publica [Stage.GAME_OVER] e encerra o laço, inclusive se um bot
     * estiver pensando (a decisão dele é descartada). Devolve `false` se o jogo já tinha terminado.
     */
    fun resign(seat: Seat): Boolean {
        config.mode.requireSeat(seat)
        val accepted = synchronized(lock) {
            if (match.isOver || resigned) return@synchronized false
            resignedWinner = config.mode.sides.first { it != config.mode.sideOf(seat) }
            awaitingNextRound.set(false)
            awaitingPresentation.set(null)
            // Sob a trava, `match` não está no meio de uma ação nem de uma pontuação: os totais e o histórico são
            // os de antes da partida em andamento (ela nunca é pontuada).
            seatStates.forEach { (index, flow) -> setSeatLocked(index, flow, snapshot(Seat(index), Stage.GAME_OVER, humanLegal = emptyList(), thinkingSeat = null)) }
            resignedWinner?.let { _events.tryEmit(GameEvent.GameFinished(it, resigned = true)) }
            true
        }
        // Interrompe esperas (humano, distribuição, próxima partida, pausa); decisões de CPU em curso terminam e
        // são descartadas na próxima seção sob a trava.
        if (accepted) loopJob?.cancel()
        return accepted
    }

    /** A ação abre a vez do jogador (compra, recusa do lixo ou lixo). */
    private fun startsTurn(event: PublicEvent): Boolean =
        event.action == Action.DrawFromStock || event.action == Action.DeclineDraw || event.action is Action.TakeDiscardPile

    private fun recordEvent(event: PublicEvent) {
        // §3.6 o palpite da distribuição certeira não é uma jogada da vez (a vez do assento sorteado para abrir a
        // partida só começa depois dos dois resolvidos, §4.3): não entra no registro da pílula nem do detalhe.
        if (event.action is Action.GuessDealRange) return
        val index = event.seat.index
        val startsTurn = startsTurn(event)
        turnEvents = turnEvents.mapIndexed { i, events ->
            when {
                i != index -> events
                startsTurn -> listOf(event)
                else -> events + event
            }
        }
    }

    /** §3.5 houve troca de 3 vermelho no início da vez do 1º jogador (registro público do motor ainda não vazio). */
    private fun hasStartSwaps(): Boolean = match.currentRound.redThreeLog.isNotEmpty()

    /**
     * §16.8, §16.9 troca o jogador do [seat] por [newPlayer] (um robô ou outro humano), sem reiniciar o jogo: a mão e a vez
     * do assento ficam como estão. O pedido em aberto do antigo humano é abandonado, a decisão em curso do antigo bot é
     * descartada e o laço refaz a vez com o novo jogador. Um robô novo reconstrói a memória com os eventos públicos da
     * partida (como no jogo retomado). Devolve `false` se o jogo já terminou (ou foi desistido).
     */
    fun replacePlayer(seat: Seat, newPlayer: SeatPlayer): Boolean {
        config.mode.requireSeat(seat)
        var old: SeatPlayer? = null
        val accepted = synchronized(lock) {
            if (match.isOver || resigned) return@synchronized false
            old = current[seat.index]
            if (old === newPlayer) return@synchronized false
            require(newPlayer !is HumanPlayer || current.none { it === newPlayer }) { "Esse HumanPlayer já ocupa outro assento" }
            current = current.toMutableList().also { it[seat.index] = newPlayer }
            when (newPlayer) {
                is BotSeatPlayer -> {
                    newPlayer.bot.onNewRound()
                    roundEvents.forEach { newPlayer.bot.observe(it) }
                }
                is HumanPlayer -> seatStates.getOrPut(seat.index) {
                    MutableStateFlow(snapshot(seat, initialStage(), humanLegal = emptyList(), thinkingSeat = null))
                }
            }
            _events.tryEmit(GameEvent.SeatReplaced(seat, byBot = newPlayer is BotSeatPlayer))
            true
        }
        if (!accepted) return false
        (old as? HumanPlayer)?.abandon()
        if (humanSeats().isEmpty() || pacing == PacingPolicy.FREE) {
            // Sem humano na tela local, ninguém mais vai confirmar encenação nem a próxima partida: libera as esperas.
            if (awaitingPresentation.getAndSet(null) != null) presentationSignal.trySend(Unit)
            if (humanSeats().isEmpty() && awaitingNextRound.compareAndSet(true, false)) nextRoundSignal.trySend(Unit)
        }
        return true
    }

    /** §16.9 troca o jogador do [seat] por um robô [bot] (com o [random] contado, se o jogo precisa retomar o sorteio dele). */
    fun replaceWithBot(seat: Seat, bot: BotPlayer, random: CountingRandom? = null): Boolean =
        replacePlayer(seat, BotSeatPlayer(bot, random))

    private fun publish(stage: Stage, thinkingSeat: Seat? = null) {
        synchronized(lock) { publishLocked(stage, thinkingSeat = thinkingSeat) }
    }

    /** Publica o snapshot; chamar só com a trava. Depois da desistência, o fim de jogo nunca é sobrescrito. */
    private fun publishLocked(
        stage: Stage,
        humanSeat: Seat? = null,
        humanLegal: List<Action> = emptyList(),
        thinkingSeat: Seat? = null,
        requestId: Long = 0,
    ) {
        if (resigned) return
        // Só o humano da vez recebe as ações legais e o pedido; as demais vistas são só de quem observa.
        seatStates.forEach { (index, flow) ->
            val owner = index == humanSeat?.index
            setSeatLocked(index, flow, snapshot(Seat(index), stage, if (owner) humanLegal else emptyList(), thinkingSeat, if (owner) requestId else 0))
        }
    }

    private fun snapshot(seat: Seat, stage: Stage, humanLegal: List<Action>, thinkingSeat: Seat?, requestId: Long = 0): GameSnapshot {
        val current = match
        return GameSnapshot(
            config = config,
            viewerSeat = seat,
            view = current.currentRound.viewFor(seat, current.rules),
            roundNumber = current.roundNumber,
            totals = current.totals,
            history = current.history,
            stage = stage,
            winner = resignedWinner ?: current.winner,
            humanLegal = humanLegal,
            thinkingSeat = thinkingSeat?.takeIf { it != seat },
            turnEvents = turnEvents,
            turnRedThrees = turnReds.current,
            turnRedThreeAfter = turnReds.currentAfter,
            humanRequestId = requestId,
            resigned = resignedWinner != null,
        )
    }

    companion object {
        /** Pausa padrão antes de cada jogada de bot. */
        const val DEFAULT_BOT_DELAY_MILLIS: Long = 700

        /** §5.7 pausa extra depois de cada descarte, só com `discardPileVisible` = não. */
        const val DISCARD_HIDDEN_PAUSE_MILLIS: Long = 1_000

        /** Folga da espera pelo aviso da interface de que a distribuição terminou (rede de segurança). */
        private const val DEAL_SIGNAL_GRACE_MILLIS: Long = 4_000

        /**
         * §3.6 rede de segurança da reação do palpite (`guessRevealSignal`): espera o toque do jogador por até isto
         * antes de seguir sozinho. Bem mais generoso que [DEAL_SIGNAL_GRACE_MILLIS] (que só espera uma animação de
         * duração conhecida): aqui é um toque humano, que pode legitimamente demorar; em condições normais, com a
         * correção de 2026-11-14 (armar a espera antes de publicar o snapshot, não depois), isto nunca deve disparar.
         */
        private const val GUESS_REVEAL_SAFETY_MILLIS: Long = 300_000

        /** Eventos que cabem em [events] sem o consumidor ler. */
        private const val EVENT_BUFFER: Int = 512

        /** Vistas que cabem em [updatesOf] sem o consumidor ler. */
        private const val SEAT_UPDATES_BUFFER: Int = 4096

        /**
         * Jogadores de um jogo do app: o [human] no [humanSeat] e bots da dificuldade da [config] nos demais
         * assentos, cada um com `Random(botSeed(gameSeed, assento))`. [botFactory] permite trocar os bots nos
         * testes.
         */
        fun playersFor(
            config: GameConfig,
            gameSeed: Long,
            human: HumanPlayer,
            humanSeat: Seat = Seat(0),
            botFactory: (Seat, Random) -> BotPlayer = { _, random -> createBot(config.difficulty, random) },
            /** Sorteios já feitos por assento (jogo salvo): cada bot continua do ponto em que parou. */
            randomCalls: List<Long> = emptyList(),
        ): List<SeatPlayer> = playersForTable(config, gameSeed, mapOf(humanSeat to human), botFactory, randomCalls)

        /** Como [playersFor], com um humano em cada assento de [humans] (§16, multijogador) e bots nos demais. */
        fun playersForTable(
            config: GameConfig,
            gameSeed: Long,
            humans: Map<Seat, HumanPlayer>,
            botFactory: (Seat, Random) -> BotPlayer = { _, random -> createBot(config.difficulty, random) },
            randomCalls: List<Long> = emptyList(),
        ): List<SeatPlayer> = config.mode.seats.map { seat ->
            humans[seat] ?: run {
                val random = CountingRandom(botSeed(gameSeed, seat.index), randomCalls.getOrElse(seat.index) { 0L })
                BotSeatPlayer(botFactory(seat, random), random)
            }
        }
    }
}

/** Jogo salvo a retomar: o `Match` e os eventos públicos da partida atual, em ordem. */
data class RestoredGame(
    val match: Match,
    val events: List<PublicEvent>,
    val botRandomCalls: List<Long> = emptyList(),
    /** Nome do jogador usado no sorteio dos personagens (§14.5); `null` = jogo salvo antigo (vale o do perfil). */
    val playerName: String? = null,
    /** §17.4 boosters de cada assento na partida em andamento (já debitados) e reações usadas. */
    val tableBoosters: com.gtranca.engine.TableBoosters = com.gtranca.engine.TableBoosters(),
)

/** O que salvar: o jogo completo e os eventos públicos da partida atual (para reconstruir a memória dos bots). */
data class SaveSnapshot(val match: Match, val events: List<PublicEvent>, val botRandomCalls: List<Long> = emptyList())

