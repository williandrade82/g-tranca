package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.ai.Difficulty
import com.gtranca.engine.play
import com.gtranca.engine.viewFor
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.dealGuessMortoRange
import com.gtranca.engine.model.dealGuessMortoTarget
import com.gtranca.game.GameConfig
import com.gtranca.game.GameSnapshot
import com.gtranca.game.Stage
import com.gtranca.online.client.OnlineClient
import com.gtranca.online.client.OnlineEndpoint
import com.gtranca.online.contracts.ClientMessage
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineSeatView
import com.gtranca.online.contracts.PlayAction
import com.gtranca.online.contracts.SeatInfo
import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.SeatUpdate
import com.gtranca.online.contracts.ServerMessage
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableStage
import com.gtranca.online.contracts.Welcome
import com.gtranca.ui.game.GameViewModel
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.webSocket
import io.ktor.server.websocket.WebSockets as ServerWebSockets
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test

/**
 * §3.6 (02/12/2026, achado do usuário confirmado mesmo depois do commit e0ce27c): mesa ONLINE só com robôs (nenhum
 * outro humano), o jogador erra o palpite do MORTO — o indicador "fecha e abre", voltando a animar, em vez de
 * mostrar o selo ✓/✗. Em individual (2 assentos), `DealGuess.mortoDealerSeat` é sempre o `firstSeat` (ver
 * `core-engine` `DealGuess.kt`): quem acaba de errar o morto é, na MESMA mensagem do servidor (`guessDealRange` do
 * morto já faz `distributeAfterDealGuess` + `beginTurn` numa única `RoundEngine`, `RoundEngine.kt`), quem abre a
 * partida — o `SeatUpdate` de resolução chega com `humanLegal` da etapa de compra preenchido de novo, no mesmo
 * instante em que `dealGuess.morto` deixa de ser `null`.
 *
 * Ao contrário dos testes anteriores (`DealGuessViewModelTest`'s `OnlineRefreshDriver`), que usam um `TableDriver`
 * simplificado, este exercita o [OnlineTableDriver] e o [com.gtranca.multiplayer.SnapshotPacer] DE VERDADE, ligados a
 * um servidor WebSocket real (Ktor, `testApplication`) com tempo e threads reais — nenhum valor é "pulado" por um
 * `StateFlow` conflado dentro de um teste de tempo virtual: aqui a conflação (se houver) é a de verdade.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineDealGuessMortoIntegrationTest {

    /**
     * Usa um jogo local de verdade (motor `RoundEngine`, via [GameViewModel] sem `externalDriver`) para achar uma
     * semente em que o assento 0 é `mortoDealerSeat` (e portanto `firstSeat`, §3.6) e colher as duas vistas que o
     * SERVIDOR mandaria: [asking] (pedindo o palpite do morto) e [resolved] (palpite errado já resolvido, com
     * `humanLegal` da compra preenchido de novo, tudo na MESMA ação do motor). Roda em tempo virtual (rápido); o
     * driver com o servidor de verdade (tempo real) é montado depois, à parte.
     */
    private fun deriveWrongMortoGuessFixtures(): Triple<GameSnapshot, GameSnapshot, Int> {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            var found: Triple<GameSnapshot, GameSnapshot, Int>? = null
            runTest(dispatcher) {
                for (seed in 1L..300L) {
                    val vm = GameViewModel(
                        GameConfig(GameMode.INDIVIDUAL, Difficulty.FACIL, 3000),
                        gameSeed = seed,
                        computeDispatcher = dispatcher,
                        botDelayMillis = 0,
                        swapAnimationMillis = 0,
                        animationMillis = 0,
                    )
                    advanceUntilIdle()
                    val view = vm.uiState.value.snapshot.view
                    if (view.dealGuess?.mortoDealerSeat != Seat(0)) continue
                    val asking = vm.uiState.value.snapshot
                    val range = dealGuessMortoRange()
                    val target = dealGuessMortoTarget(view.rules)
                    val wrong = if (target + 1 <= range.last) target + 1 else target - 1
                    vm.onGuessDealNumber(wrong)
                    advanceUntilIdle()
                    val resolved = vm.uiState.value.snapshot
                    if (resolved.view.dealGuess?.morto?.correct == false) {
                        found = Triple(asking, resolved, wrong)
                        break
                    }
                }
            }
            return found ?: error("Nenhuma semente com o assento 0 sendo mortoDealerSeat (erro no morto) em 300 tentativas")
        } finally {
            Dispatchers.resetMain()
        }
    }

    /** Inverso de [OnlineSeatView.toSnapshot] (mesmos campos, servidor → cliente): o que o servidor mandaria
     * para reproduzir este [GameSnapshot] na tela. */
    private fun GameSnapshot.toOnlineSeatView(version: Long): OnlineSeatView {
        val v = view
        return OnlineSeatView(
            version = version,
            roundNumber = roundNumber,
            stage = when (stage) {
                Stage.PLAYING -> TableStage.PLAYING
                Stage.ROUND_OVER -> TableStage.ROUND_OVER
                Stage.GAME_OVER -> TableStage.GAME_OVER
            },
            totals = totals,
            winner = winner,
            history = null,
            mode = v.mode,
            seat = v.seat,
            side = v.side,
            currentSeat = v.currentSeat,
            firstSeat = v.firstSeat,
            phase = v.phase,
            result = v.result,
            hand = v.hand,
            handSizes = v.handSizes,
            discardPile = v.discardPile,
            stockSize = v.stockSize,
            mortoStatus = v.mortoStatus,
            mortoSizes = v.mortoSizes,
            redThrees = v.redThrees,
            tables = v.tables,
            redThreeLog = v.redThreeLog,
            turnsBegun = v.turnsBegun,
            unsettledMortoSeats = v.unsettledMortoSeats,
            turnEvents = turnEvents,
            thinkingSeat = thinkingSeat,
            legal = humanLegal,
            // §18.4 sem relógio de vez: evita tocar `android.os.SystemClock` (indisponível num teste JVM puro).
            turn = null,
            dealGuess = v.dealGuess,
            turnRedThrees = turnRedThrees,
            turnRedThreeAfter = turnRedThreeAfter,
            shuffleCount = v.shuffleCount,
            dealStyle = v.dealStyle,
        )
    }

    /** Servidor WebSocket de teste (tempo real): manda [welcome] + a vista [asking]; ao receber a 1ª [PlayAction],
     * responde IMEDIATAMENTE (sem atraso nenhum entre elas) com cada vista de [afterGuess], em ordem — a ação do
     * motor que resolve o morto (§3.6, `RoundEngine.guessDealRange`) e, se a próxima vez for de um robô, a(s)
     * jogada(s) dele logo depois (rajada de verdade, sem suspensão nenhuma entre os `send`). */
    private fun runFakeServer(
        welcome: Welcome,
        asking: OnlineSeatView,
        afterGuess: List<OnlineSeatView>,
        block: suspend CoroutineScope.(OnlineClient) -> Unit,
    ) = testApplication {
        application {
            install(ServerWebSockets)
            routing {
                webSocket("/ws/match/{id}") {
                    send(Frame.Text(OnlineJson.encodeToString(ServerMessage.serializer(), welcome)))
                    send(Frame.Text(OnlineJson.encodeToString(ServerMessage.serializer(), SeatUpdate(null, asking))))
                    for (frame in incoming) {
                        if (frame !is Frame.Text) continue
                        val message = OnlineJson.decodeFromString(ClientMessage.serializer(), frame.readText())
                        if (message is PlayAction) {
                            for (view in afterGuess) send(Frame.Text(OnlineJson.encodeToString(ServerMessage.serializer(), SeatUpdate(null, view))))
                        }
                    }
                }
            }
        }
        val http = createClient { install(WebSockets) }
        val client = OnlineClient(OnlineEndpoint.parse("localhost", cleartext = true)!!, http)
        withContext(Dispatchers.Default) { block(client) }
    }

    /**
     * Mesma ideia de [deriveWrongMortoGuessFixtures], mas também exige que a mão do assento 0, ao abrir a própria
     * vez (depois do morto resolvido), já tenha um 3 vermelho para trocar sozinho (`ownSwapPending`) — o cenário
     * mais complexo de `DealGuessViewModelTest`'s `humanDealerWithStartSwapGame`: a reação do palpite do morto e o
     * aviso "Baixar 3 vermelho" do início da vez nascem juntos, na MESMA ação do motor (`RoundEngine.beginTurn`
     * dentro do `GuessDealRange` do morto). Sonda com um palpite exato antes (sem decidir o resultado do teste) e,
     * achando a corrida, reconstrói a MESMA semente do zero para jogar com o palpite ERRADO de verdade.
     */
    private fun deriveWrongMortoGuessWithRedThreeFixtures(): Triple<GameSnapshot, GameSnapshot, Int> {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            var found: Triple<GameSnapshot, GameSnapshot, Int>? = null
            runTest(dispatcher) {
                fun newProbe(seed: Long) = GameViewModel(
                    GameConfig(GameMode.INDIVIDUAL, Difficulty.FACIL, 3000),
                    gameSeed = seed,
                    computeDispatcher = dispatcher,
                    botDelayMillis = 0,
                    swapAnimationMillis = 0,
                    animationMillis = 0,
                )
                for (seed in 1L..500L) {
                    val probe = newProbe(seed)
                    advanceUntilIdle()
                    val probeView = probe.uiState.value.snapshot.view
                    if (probeView.dealGuess?.mortoDealerSeat != Seat(0)) continue
                    probe.onGuessDealNumber(dealGuessMortoTarget(probeView.rules))
                    advanceUntilIdle()
                    if (!probe.uiState.value.ownSwapPending) continue

                    val vm = newProbe(seed)
                    advanceUntilIdle()
                    val view = vm.uiState.value.snapshot.view
                    val asking = vm.uiState.value.snapshot
                    val range = dealGuessMortoRange()
                    val target = dealGuessMortoTarget(view.rules)
                    val wrong = if (target + 1 <= range.last) target + 1 else target - 1
                    vm.onGuessDealNumber(wrong)
                    advanceUntilIdle()
                    val resolved = vm.uiState.value.snapshot
                    if (resolved.view.dealGuess?.morto?.correct == false && vm.uiState.value.ownSwapPending) {
                        found = Triple(asking, resolved, wrong)
                        break
                    }
                }
            }
            return found ?: error("Nenhuma semente com morto+3 vermelho no inicio da vez em 500 tentativas")
        } finally {
            Dispatchers.resetMain()
        }
    }

    /**
     * Liga o [OnlineTableDriver] de verdade ao [client], manda o palpite [wrong] e confere que [GameUiState.
     * dealGuessPrompt][com.gtranca.ui.game.GameUiState.dealGuessPrompt] nunca fica `null` antes de o selo de erro
     * aparecer (o sintoma relatado: a tela "fecha e abre", voltando a animar o indicador).
     */
    private suspend fun assertModalNeverClosesBeforeResolution(client: OnlineClient, wrong: Int) {
        // Dispatcher real (não virtual), de uma só linha de execução — a mesma semântica de Dispatchers.Main no
        // Android, mas com tempo de verdade: o OnlineTableDriver e o GameViewModel precisam coordenar entre si
        // exatamente como em produção (ambos usam Dispatchers.Main.immediate).
        Dispatchers.setMain(Dispatchers.Default.limitedParallelism(1))
        try {
            // §3.6 em produção, a Compose UI chama GameViewModel.onGuessDealNumber/lê uiState SEMPRE na Main thread
            // (a mesma de viewModelScope/Dispatchers.Main.immediate) — withContext aqui garante o mesmo confinamento
            // nesta chamada direta ao vm (sem isto, o teste chamava onGuessDealNumber de outra thread/dispatcher e
            // corria de verdade contra o próprio collector do ViewModel, um artefato do teste, não de produção).
            withContext(Dispatchers.Main.immediate) {
                withTimeout(30_000) {
                    val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
                    val session = client.matchSession("tok", "ABC234")
                    val driverDeferred = mainScope.async { OnlineTableDriver.connect(session, mainScope, onFailure = {}) }
                    val driver = withTimeout(10_000) { driverDeferred.await() } ?: error("conexão falhou")
                    val vm = GameViewModel(
                        driver.config,
                        gameSeed = 1,
                        externalDriver = driver,
                        multiplayer = true,
                        animationMillis = 0,
                    )
                    withTimeout(10_000) {
                        while (vm.uiState.value.dealGuessPrompt == null) delay(5)
                    }
                    vm.onGuessDealNumber(wrong).shouldBeTrue()

                    var sawClosedPromptBeforeResolution = false
                    var resolvedSeen = false
                    val deadline = System.currentTimeMillis() + 10_000
                    while (System.currentTimeMillis() < deadline && !resolvedSeen) {
                        val state = vm.uiState.value
                        if (state.dealGuessPrompt == null) sawClosedPromptBeforeResolution = true
                        val result = state.dealGuessModalResult
                        if (result != null && !result.correct) resolvedSeen = true
                        delay(5)
                    }
                    resolvedSeen.shouldBeTrue()
                    sawClosedPromptBeforeResolution.shouldBeFalse()
                    mainScope.cancel()
                    // O ViewModel também: uma espera dele viva depois do resetMain acorda sem Main e derruba o teste às vezes.
                    vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                }
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun welcomeFor(asking: GameSnapshot): Welcome {
        val duplas = asking.view.mode == GameMode.DUPLAS
        val rules = TableRules(if (duplas) TableMode.DUPLAS else TableMode.INDIVIDUAL, "{}", targetScore = 3000)
        val seats = if (duplas) {
            listOf(
                SeatInfo(0, SeatKind.HUMANO, "Ana"), SeatInfo(1, SeatKind.ROBO, "Bolt"),
                SeatInfo(2, SeatKind.ROBO, "Domino"), SeatInfo(3, SeatKind.ROBO, "Zen"),
            )
        } else {
            listOf(SeatInfo(0, SeatKind.HUMANO, "Ana"), SeatInfo(1, SeatKind.ROBO, "Bolt"))
        }
        return Welcome(
            protocolVersion = ONLINE_PROTOCOL_VERSION,
            tableId = "ABC234",
            you = Seat(0),
            table = rules,
            ruleSet = asking.view.rules,
            seats = seats,
            lastSeq = 0,
        )
    }

    @Test
    fun `§3_6 02_12 erro no palpite do morto com OnlineTableDriver e SnapshotPacer de verdade nunca reabre o indicador`() {
        val (asking, resolved, wrong) = deriveWrongMortoGuessFixtures()
        val welcome = welcomeFor(asking)
        val askingView = asking.toOnlineSeatView(version = 1)
        val resolvedView = resolved.toOnlineSeatView(version = 2)
        runFakeServer(welcome, askingView, listOf(resolvedView)) { client -> assertModalNeverClosesBeforeResolution(client, wrong) }
    }

    @Test
    fun `§3_6 02_12 erro no morto com 3 vermelho do inicio da vez junto nao reabre o indicador`() {
        val (asking, resolved, wrong) = deriveWrongMortoGuessWithRedThreeFixtures()
        val welcome = welcomeFor(asking)
        val askingView = asking.toOnlineSeatView(version = 1)
        val resolvedView = resolved.toOnlineSeatView(version = 2)
        runFakeServer(welcome, askingView, listOf(resolvedView)) { client -> assertModalNeverClosesBeforeResolution(client, wrong) }
    }

    /** [view] no formato que o servidor mandaria (campos que este teste não usa ficam vazios/zerados). */
    private fun onlineSeatViewOf(view: com.gtranca.engine.PlayerView, version: Long, roundNumber: Int, totals: List<Int>, legal: List<com.gtranca.engine.Action> = emptyList()): OnlineSeatView =
        OnlineSeatView(
            version = version, roundNumber = roundNumber, stage = TableStage.PLAYING, totals = totals,
            mode = view.mode, seat = view.seat, side = view.side, currentSeat = view.currentSeat, firstSeat = view.firstSeat,
            phase = view.phase, result = view.result, hand = view.hand, handSizes = view.handSizes, discardPile = view.discardPile,
            stockSize = view.stockSize, mortoStatus = view.mortoStatus, mortoSizes = view.mortoSizes, redThrees = view.redThrees,
            tables = view.tables, redThreeLog = view.redThreeLog, turnsBegun = view.turnsBegun,
            unsettledMortoSeats = view.unsettledMortoSeats, legal = legal, dealGuess = view.dealGuess,
            shuffleCount = view.shuffleCount, dealStyle = view.dealStyle,
        )

    /**
     * Em DUPLAS (4 assentos), `DealGuess.dealerSeat`/`mortoDealerSeat`/`RoundState.firstSeat` são sempre três
     * assentos DIFERENTES (`core-engine` `DealGuess.kt`) — ao contrário de individual (2 assentos, testes acima),
     * aqui quem acaba de errar o morto NÃO é quem abre a partida: é a vez de outro assento, sempre um robô nesta
     * mesa ("só com robôs"). No servidor de verdade (`online/game-service` `MatchSession.scheduleAuto`/`botMove`),
     * o robô joga sozinho depois de `GameConfig.botDelayMs` (1,2 s por padrão, mas configurável por variável de
     * ambiente — ex. um ambiente de desenvolvimento com o valor reduzido): esta é a RAJADA de verdade que as
     * hipóteses 4/5 cogitavam — duas mensagens do servidor (a resolução do morto e, logo depois, a jogada do robô)
     * sem nenhum atraso real entre elas (como manda [runFakeServer]: um `send` depois do outro, sem suspensão).
     *
     * Dirige o motor (`core-engine`) direto, sem `GameController`/coroutines: cada `match.play(...)` é UM passo
     * síncrono — a mesma granularidade de UMA mensagem do servidor, sem risco de um `StateFlow`/`runCurrent()`
     * "pular" um passo intermediário (achado ao tentar a mesma coisa com `GameViewModel`: `advanceTimeBy`+
     * `runCurrent()` processam várias jogadas de robô de uma vez, sem chance de ler o estado entre elas).
     */
    private fun deriveDuplasWrongMortoGuessWithBotNextFixtures(): Triple<OnlineSeatView, OnlineSeatView, OnlineSeatView> {
        for (seed in 1L..300L) {
            var match = com.gtranca.engine.startMatch(GameMode.DUPLAS, 3000, kotlin.random.Random(seed))
            val dealGuess = match.currentRound.dealGuess ?: continue
            if (dealGuess.mortoDealerSeat != Seat(0)) continue
            // Palpite da mão (de outro assento, sempre certo: não importa pra este teste).
            val handSeat = dealGuess.dealerSeat
            val handTarget = com.gtranca.engine.model.dealGuessHandTarget(match.mode, match.rules)
            match = match.play(handSeat, com.gtranca.engine.model.dealGuessAction(handTarget))

            val askingRound = match.currentRound
            val askingLegal = com.gtranca.engine.RoundEngine.legalActions(askingRound, Seat(0), match.rules)
            val askingView = askingRound.viewFor(Seat(0), match.rules)
            val range = dealGuessMortoRange()
            val target = dealGuessMortoTarget(match.rules)
            val wrong = if (target + 1 <= range.last) target + 1 else target - 1
            match = match.play(Seat(0), com.gtranca.engine.model.dealGuessAction(wrong))
            val resolvedRound = match.currentRound
            if (resolvedRound.dealGuess?.morto?.correct != false) continue
            val botSeat = resolvedRound.currentSeat
            if (botSeat == Seat(0)) continue // a hipótese só interessa se for a vez de outro assento (um robô).
            val resolvedView = resolvedRound.viewFor(Seat(0), match.rules)

            val botLegal = com.gtranca.engine.RoundEngine.legalActions(resolvedRound, botSeat, match.rules)
            val bot = com.gtranca.ai.createBot(Difficulty.FACIL, kotlin.random.Random(seed + 1))
            val botAction = bot.chooseAction(resolvedRound.viewFor(botSeat, match.rules), botLegal)
            match = match.play(botSeat, botAction)
            val afterBotMoveView = match.currentRound.viewFor(Seat(0), match.rules)

            return Triple(
                onlineSeatViewOf(askingView, 1, match.roundNumber, match.totals, legal = askingLegal),
                onlineSeatViewOf(resolvedView, 2, match.roundNumber, match.totals),
                onlineSeatViewOf(afterBotMoveView, 3, match.roundNumber, match.totals),
            )
        }
        error("Nenhuma semente duplas com robo jogando logo depois do morto errado em 300 tentativas")
    }

    @Test
    fun `§3_6 02_12 duplas erro no morto seguido na rajada pela jogada do robo nao reabre o indicador`() {
        val (askingView, resolvedView, afterBotMoveView) = deriveDuplasWrongMortoGuessWithBotNextFixtures()
        val range = dealGuessMortoRange()
        val target = dealGuessMortoTarget(RuleSetDefault)
        val wrong = if (target + 1 <= range.last) target + 1 else target - 1
        val welcome = Welcome(
            protocolVersion = ONLINE_PROTOCOL_VERSION,
            tableId = "ABC234",
            you = Seat(0),
            table = TableRules(TableMode.DUPLAS, "{}", targetScore = 3000),
            ruleSet = RuleSetDefault,
            seats = listOf(
                SeatInfo(0, SeatKind.HUMANO, "Ana"), SeatInfo(1, SeatKind.ROBO, "Bolt"),
                SeatInfo(2, SeatKind.ROBO, "Domino"), SeatInfo(3, SeatKind.ROBO, "Zen"),
            ),
            lastSeq = 0,
        )
        runFakeServer(welcome, askingView, listOf(resolvedView, afterBotMoveView)) { client ->
            assertModalNeverClosesBeforeResolution(client, wrong)
        }
    }
}

private val RuleSetDefault = com.gtranca.engine.RuleSet.DEFAULT
