package com.gtranca.ui.game

import com.gtranca.ai.Difficulty
import com.gtranca.ai.createBot
import com.gtranca.engine.Action
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.PlayerView
import com.gtranca.engine.model.RuleResult
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.Suit
import com.gtranca.engine.model.DealGuess
import com.gtranca.engine.model.Guess
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.RedThreeLaid
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideTable
import com.gtranca.game.RedThreeNotice
import com.gtranca.game.BotSeatPlayer
import com.gtranca.game.GameConfig
import com.gtranca.game.GameController
import com.gtranca.game.GameSnapshot
import com.gtranca.game.NO_DEAL_GUESS
import com.gtranca.game.Stage
import com.gtranca.game.botSeed
import com.gtranca.game.cardClass
import androidx.compose.ui.geometry.Rect
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Animações da mesa derivadas dos snapshots: nunca revelam informação oculta. */
@OptIn(ExperimentalCoroutinesApi::class)
class TableAnimationsTest {

    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `§3_3 §5_6 §6_4 voos de um jogo inteiro so mostram cartas publicas e vao aos lugares certos`() = runTest(dispatcher) {
        val mode = GameMode.DUPLAS
        val seed = 21L
        val controller = GameController(
            GameConfig(mode, Difficulty.MEDIO, targetScore = 1000, rules = NO_DEAL_GUESS), seed,
            mode.seats.map { BotSeatPlayer(createBot(Difficulty.MEDIO, Random(botSeed(seed, it.index)))) },
            // Pausa de 1 ms: o laço suspende a cada jogada e o coletor vê cada snapshot (o StateFlow é conflado).
            computeDispatcher = dispatcher, botDelayMillis = 1,
        )
        val snapshots = mutableListOf<GameSnapshot>()
        val collector = launch { controller.state.collect { snapshots += it } }
        controller.run()
        collector.cancel()
        var id = 0L
        val kinds = mutableSetOf<String>()
        var flashes = 0
        snapshots.zipWithNext().forEach { (old, new) ->
            if (new.stage != Stage.PLAYING) return@forEach
            val (flights, flash) = TableAnimations.derive(old, new, emptySet()) { ++id }
            val events = TableAnimations.newEvents(old, new)
            flashes += flash.size
            flash.forEach { f ->
                val meld = new.view.tables[f.side].melds.first { it.id.value == f.meldId }.meld
                meld.isCanasta() shouldBe true
                meld.isClean shouldBe f.clean
            }
            for (flight in flights) {
                when {
                    // §3.3 compra: carta do monte nunca aparece para outro assento (o assento 0 é a vista), exceto o
                    // 3 vermelho comprado, que é público ao ser baixado (§6.5, registro).
                    (flight.from == AnimAnchor.Stock || flight.from is AnimAnchor.Morto) && flight.to is AnimAnchor.SeatHand -> {
                        val card = flight.card
                        if (card != null) {
                            card.isRedThree shouldBe true
                            (card in new.view.redThreeLog.map { it.card }) shouldBe true
                        }
                        kinds += "compra"
                    }
                    flight.to == AnimAnchor.DiscardPile -> {
                        // §8 o descarte é público: a carta é a do evento.
                        val discards = events.mapNotNull { (it.action as? Action.Discard)?.card }
                        (flight.card in discards) shouldBe true
                        kinds += "descarte"
                    }
                    flight.to is AnimAnchor.Meld -> {
                        // §6.4 o conjunto de destino existe na mesa do lado depois da ação.
                        val target = flight.to as AnimAnchor.Meld
                        new.view.tables[target.side].melds.any { it.id.value == target.meldId } shouldBe true
                        flight.card.shouldNotBeNull()
                        kinds += if (flight.from == AnimAnchor.DiscardPile) "topo do lixo" else "baixa"
                    }
                    flight.from == AnimAnchor.DiscardPile -> {
                        // §5.2/§5.6 o resto do lixo é público.
                        val taken = events.flatMap { it.takenFromDiscard }
                        (flight.card in taken) shouldBe true
                        kinds += "lixo"
                    }
                }
            }
        }
        kinds shouldBe setOf("compra", "descarte", "baixa", "topo do lixo", "lixo")
        (flashes > 0) shouldBe true
    }

    @Test
    fun `§4_3 compra do humano voa do monte para a mao com a carta comprada e a animacao some sozinha`() = runTest(dispatcher) {
        val vm = GameViewModel(
            GameConfig(GameMode.INDIVIDUAL, Difficulty.FACIL, 3000, rules = NO_DEAL_GUESS), gameSeed = 3, computeDispatcher = dispatcher,
            botDelayMillis = 0, swapAnimationMillis = 0, animationMillis = 400,
        )
        advanceUntilIdle()
        while (vm.uiState.value.reveal != null) {
            vm.onRevealConfirmed()
            advanceUntilIdle()
        }
        vm.uiState.value.awaitingDraw shouldBe true
        vm.onDraw()
        runCurrent()
        val state = vm.uiState.value
        val draw = state.flights.firstOrNull { it.to == AnimAnchor.OwnHand && it.from == AnimAnchor.Stock }.shouldNotBeNull()
        // Semente 3: a compra não traz 3 vermelho; a carta voa aberta e é a nova da mão.
        state.reveal shouldBe null
        draw.card shouldBe state.newCards.single()
        state.animationMillis shouldBe 400
        advanceTimeBy(2_000)
        runCurrent()
        vm.uiState.value.flights.none { it.id == draw.id } shouldBe true
    }

    @Test
    fun `animacoes desligadas nao geram voos`() = runTest(dispatcher) {
        val vm = GameViewModel(
            GameConfig(GameMode.INDIVIDUAL, Difficulty.FACIL, 3000, rules = NO_DEAL_GUESS), gameSeed = 3, computeDispatcher = dispatcher,
            botDelayMillis = 0, swapAnimationMillis = 0, animationMillis = 0,
        )
        advanceUntilIdle()
        while (vm.uiState.value.reveal != null) {
            vm.onRevealConfirmed()
            advanceUntilIdle()
        }
        vm.onDraw()
        runCurrent()
        vm.uiState.value.flights shouldBe emptyList()
        vm.uiState.value.snapshot.turnEvents[0].shouldNotBeEmpty()
    }

    // ---------- snapshots montados à mão ----------

    private fun c(text: String) = Card.parse(text)

    private fun view(
        hand: List<Card>,
        mortoStatus: List<MortoStatus> = listOf(MortoStatus.Available, MortoStatus.Available),
        redThreeLog: List<RedThreeLaid> = emptyList(),
    ) =
        PlayerView(
            mode = GameMode.DUPLAS, seat = Seat(0), side = Side(0), currentSeat = Seat(0), firstSeat = Seat(0),
            phase = Phase.PLAYING, result = null, hand = hand, handSizes = listOf(hand.size, 9, 9, 9),
            discardPile = listOf(c("5S")), stockSize = 30, mortoStatus = mortoStatus, mortoSizes = listOf(11, 11),
            redThrees = List(2) { side -> redThreeLog.filter { it.seat.index % 2 == side }.map { it.card } },
            tables = listOf(SideTable(), SideTable()), redThreeLog = redThreeLog,
        )

    private fun snapshot(view: PlayerView, events: List<List<PublicEvent>>, viewerSeat: Seat = Seat(0)) = GameSnapshot(
        GameConfig(GameMode.DUPLAS, Difficulty.MEDIO, 3000), viewerSeat, view, 1, listOf(0, 0), emptyList(), Stage.PLAYING,
        null, emptyList(), null, events,
    )

    @Test
    fun `§6_5 compra que trouxe 3 vermelho mostra o proprio 3 vermelho chegando, uma vez so`() {
        // §6.5 quem compra um 3 vermelho recebe do monte o 3 vermelho (público ao ser baixado) e, na troca, a
        // reposição. A compra anima o 3 vermelho aberto; a reposição só voa depois, na encenação da troca
        // (redThreeSwap). Antes, uma carta virada voava aqui e a reposição voava de novo na troca: o humano via
        // duas cartas chegando por uma compra.
        val hand = listOf(c("4S"), c("7H"))
        val old = snapshot(view(hand), List(4) { emptyList() })
        val replacement = c("KD")
        val laid = RedThreeLaid(Seat(0), c("3H"), atTurnStart = false)
        val new = snapshot(
            view(hand + replacement, redThreeLog = listOf(laid)),
            listOf(listOf(PublicEvent(Seat(0), Action.DrawFromStock))) + List(3) { emptyList() },
        )
        var id = 0L
        // Reposição oculta (encenação em curso): voa só o 3 vermelho comprado, aberto, até a mão.
        val (flights, _) = TableAnimations.derive(old, new, setOf(replacement)) { ++id }
        flights.single().card shouldBe c("3H")
        flights.single().from shouldBe AnimAnchor.Stock
        flights.single().to shouldBe AnimAnchor.OwnHand
        // Compra comum (sem 3 vermelho), sem nada oculto: voa a carta comprada.
        val plain = snapshot(view(hand + replacement), listOf(listOf(PublicEvent(Seat(0), Action.DrawFromStock))) + List(3) { emptyList() })
        TableAnimations.derive(old, plain, emptySet()) { ++id }.first.single().card shouldBe replacement
    }

    @Test
    fun `§6_5 compra de outro assento que trouxe 3 vermelho mostra o 3 vermelho e nunca a reposicao`() {
        val hand = listOf(c("4S"), c("7H"))
        val old = snapshot(view(hand), List(4) { emptyList() })
        val laid = RedThreeLaid(Seat(1), c("3D"), atTurnStart = false)
        val new = snapshot(
            view(hand, redThreeLog = listOf(laid)),
            listOf(emptyList<PublicEvent>(), listOf(PublicEvent(Seat(1), Action.DrawFromStock))) + List(2) { emptyList() },
        )
        var id = 0L
        val flight = TableAnimations.derive(old, new, emptySet()) { ++id }.first.single()
        flight.card shouldBe c("3D")
        flight.from shouldBe AnimAnchor.Stock
    }

    @Test
    fun `conflacao - eventos de dois assentos num so snapshot geram os voos dos dois`() {
        val hand = listOf(c("4S"), c("7H"))
        val old = snapshot(view(hand), List(4) { emptyList() })
        val events = listOf(
            emptyList(),
            listOf(PublicEvent(Seat(1), Action.DrawFromStock), PublicEvent(Seat(1), Action.Discard(c("9C")))),
            listOf(PublicEvent(Seat(2), Action.DrawFromStock)),
            emptyList(),
        )
        val new = snapshot(view(hand), events)
        var id = 0L
        val (flights, _) = TableAnimations.derive(old, new, emptySet()) { ++id }
        flights.count { it.from == AnimAnchor.Stock && it.to == AnimAnchor.SeatHand(1) && it.card == null } shouldBe 1
        flights.count { it.from == AnimAnchor.SeatHand(1) && it.to == AnimAnchor.DiscardPile && it.card == c("9C") } shouldBe 1
        flights.count { it.from == AnimAnchor.Stock && it.to == AnimAnchor.SeatHand(2) && it.card == null } shouldBe 1
        flights.size shouldBe 3
    }

    @Test
    fun `§6_5 §9_4 voos da troca de 3 vermelho - virada de outro assento, revelada do humano, do morto sem reposicao`() {
        var id = 0L
        val other = RedThreeNotice(1, Side(1), Seat(1), listOf(c("3H")), atTurnStart = false)
        val fromOther = TableAnimations.redThreeSwap(other, Seat(0), TableAnimations.Replacement.FaceDown(1), { ++id })
        fromOther[0] shouldBe CardFlight(fromOther[0].id, AnimAnchor.SeatHand(1), AnimAnchor.RedThrees(1), c("3H"))
        fromOther[1].from shouldBe AnimAnchor.Stock
        fromOther[1].to shouldBe AnimAnchor.SeatHand(1)
        fromOther[1].card shouldBe null

        val own = RedThreeNotice(2, Side(0), Seat(0), listOf(c("3D")), atTurnStart = false)
        val revealed = TableAnimations.redThreeSwap(own, Seat(0), TableAnimations.Replacement.Revealed(listOf(c("QS"))), { ++id })
        revealed[0].from shouldBe AnimAnchor.OwnHand
        revealed[1] shouldBe CardFlight(revealed[1].id, AnimAnchor.Stock, AnimAnchor.OwnHand, c("QS"), revealed[1].delayMillis)

        val morto = TableAnimations.redThreeSwap(own, Seat(0), TableAnimations.Replacement.None, { ++id }, fromMorto = 1)
        morto.single().from shouldBe AnimAnchor.Morto(1)
        morto.single().to shouldBe AnimAnchor.RedThrees(0)
    }

    @Test
    fun `§3_5 troca em lote - 3 vermelhos saem juntos, a segunda um pouco depois, e as reposicoes depois, tambem escalonadas`() {
        var id = 0L
        // o humano (assento 0) baixa dois de uma vez, com duas reposições reveladas
        val own = RedThreeNotice(1, Side(0), Seat(0), listOf(c("3H"), c("3D")), atTurnStart = true)
        val mine = TableAnimations.redThreeSwap(own, Seat(0), TableAnimations.Replacement.Revealed(listOf(c("QS"), c("7C"))), { ++id })
        mine.size shouldBe 4
        mine.take(2).forEach { it.from shouldBe AnimAnchor.OwnHand; it.to shouldBe AnimAnchor.RedThrees(0) }
        mine.drop(2).forEach { it.from shouldBe AnimAnchor.Stock; it.to shouldBe AnimAnchor.OwnHand }
        (mine[1].delayMillis > mine[0].delayMillis) shouldBe true // a segunda carta sai um pouco depois da primeira
        (mine[3].delayMillis > mine[2].delayMillis) shouldBe true // e a segunda reposição também
        (mine[2].delayMillis > mine[1].delayMillis) shouldBe true // as reposições vêm depois dos 3 vermelhos
        // um robô (assento 1): reposições viradas, uma por 3 vermelho
        val bot = RedThreeNotice(2, Side(1), Seat(1), listOf(c("3H"), c("3D")), atTurnStart = true)
        val theirs = TableAnimations.redThreeSwap(bot, Seat(0), TableAnimations.Replacement.FaceDown(2), { ++id })
        theirs.size shouldBe 4
        theirs.drop(2).forEach { it.from shouldBe AnimAnchor.Stock; it.to shouldBe AnimAnchor.SeatHand(1); it.card shouldBe null }
        (theirs[3].delayMillis > theirs[2].delayMillis) shouldBe true
        // do morto: os 3 vermelhos saem do morto e as reposições vêm do monte, também escalonados
        val fromMorto = TableAnimations.redThreeSwap(own, Seat(0), TableAnimations.Replacement.Revealed(listOf(c("QS"), c("7C"))), { ++id }, fromMorto = 0)
        fromMorto.take(2).forEach { it.from shouldBe AnimAnchor.Morto(0) }
        fromMorto.drop(2).forEach { it.from shouldBe AnimAnchor.Stock }
        (fromMorto[1].delayMillis > fromMorto[0].delayMillis) shouldBe true
    }

    @Test
    fun `escala do sistema - expiracao acompanha a escala e escala 0 nao gera voos`() = runTest(dispatcher) {
        val vm = GameViewModel(
            GameConfig(GameMode.INDIVIDUAL, Difficulty.FACIL, 3000, rules = NO_DEAL_GUESS), gameSeed = 3, computeDispatcher = dispatcher,
            botDelayMillis = 0, swapAnimationMillis = 0, animationMillis = 400,
        )
        advanceUntilIdle()
        while (vm.uiState.value.reveal != null) {
            vm.onRevealConfirmed()
            advanceUntilIdle()
        }
        vm.uiState.value.awaitingDraw shouldBe true
        vm.onAnimationScaleChanged(2f)
        runCurrent()
        vm.uiState.value.animationMillis shouldBe 800
        vm.onDraw()
        runCurrent()
        val draw = vm.uiState.value.flights.single { it.from == AnimAnchor.Stock && it.to == AnimAnchor.OwnHand }
        // Com escala 2, o voo dura 800 ms: ainda está lá depois de 2 × 400 (a expiração antiga, sem escala).
        advanceTimeBy(1_000)
        runCurrent()
        vm.uiState.value.flights.any { it.id == draw.id } shouldBe true
        advanceTimeBy(2_000)
        runCurrent()
        vm.uiState.value.flights.none { it.id == draw.id } shouldBe true

        // "Remover animações": escala 0, nenhum voo.
        vm.onAnimationScaleChanged(0f)
        runCurrent()
        vm.uiState.value.animationMillis shouldBe 0
        val discard = vm.uiState.value.snapshot.humanLegal.filterIsInstance<Action.Discard>().first()
        vm.onCardClick(vm.uiState.value.hand.first { it.cardClass == discard.card.cardClass })
        vm.onDiscard()
        advanceUntilIdle()
        vm.uiState.value.flights shouldBe emptyList()
    }

    @Test
    fun `§7 destaque de canastra expira (o pulso nao fica preso)`() = runTest(dispatcher) {
        // Jogo só de bots: acha um destaque de canastra e confere que ele some do estado depois da duração.
        // Com a canastra de 7 cartas (§7.1) nem toda semente fecha uma: procura uma que feche.
        var vm = GameViewModel(
            GameConfig(GameMode.INDIVIDUAL, Difficulty.MEDIO, 3000, rules = NO_DEAL_GUESS), gameSeed = 1, computeDispatcher = dispatcher,
            botDelayMillis = 0, swapAnimationMillis = 0, animationMillis = 300,
        )
        var seen = false
        var seed = 1L
        var guard = 0
        while (!seen && seed <= 40) {
            if (vm.uiState.value.snapshot.stage != Stage.PLAYING || guard++ >= 3_000) {
                seed++
                guard = 0
                vm = GameViewModel(
                    GameConfig(GameMode.INDIVIDUAL, Difficulty.MEDIO, 3000, rules = NO_DEAL_GUESS), gameSeed = seed, computeDispatcher = dispatcher,
                    botDelayMillis = 0, swapAnimationMillis = 0, animationMillis = 300,
                )
                continue
            }
            val state = vm.uiState.value
            when {
                state.reveal != null -> vm.onRevealConfirmed()
                state.awaitingDraw -> vm.onDraw()
                state.playing -> {
                    val legal = state.snapshot.humanLegal
                    val meld = legal.filterIsInstance<Action.CreateMeld>().firstOrNull { state.hand.size - it.cards.size >= 2 }
                    val meldCards = meld?.let { pickPhysical(state.hand, it.cards) }
                    if (meld != null && meldCards != null) {
                        meldCards.forEach(vm::onCardClick)
                        vm.onCreateMeld()
                    } else {
                        val add = legal.filterIsInstance<Action.AddToMeld>().firstOrNull { state.hand.size - it.cards.size >= 2 }
                        val addCards = add?.let { pickPhysical(state.hand, it.cards) }
                        if (add != null && addCards != null) {
                            addCards.forEach(vm::onCardClick)
                            vm.onAddToMeld(add.meldId)
                        } else {
                            val discard = legal.filterIsInstance<Action.Discard>().first()
                            vm.onCardClick(state.hand.first { it.cardClass == discard.card.cardClass })
                            vm.onDiscard()
                        }
                    }
                }
            }
            runCurrent()
            seen = vm.uiState.value.canastaFlashes.isNotEmpty()
            if (!seen) advanceTimeBy(1_000)
        }
        seen shouldBe true
        advanceTimeBy(300L * 2 + 1_000)
        runCurrent()
        vm.uiState.value.canastaFlashes shouldBe emptyList()
    }

    @Test
    fun `§5_1 pegar o lixo com snapshot pulado - topo vem do conjunto e as cartas da mao do plano voam junto`() {
        val hand = listOf(c("8C"), c("8D"), c("4S"), c("7H"))
        // O snapshot anterior visto ainda mostrava outro topo (5♠): houve descartes no meio que não foram vistos.
        val old = snapshot(view(hand), List(4) { emptyList() })
        val meld = (SideTable().createMeld(listOf(c("8C"), c("8D"), c("8H'"))) as RuleResult.Ok).value
        val plan = DiscardPlan.NewMeld(listOf(c("8C"), c("8D")))
        val event = PublicEvent(Seat(0), Action.TakeDiscardPile(plan), takenFromDiscard = listOf(c("5S"), c("QS")))
        val newView = view(listOf(c("4S"), c("7H"), c("5S"), c("QS"))).copy(tables = listOf(meld, SideTable()), discardPile = emptyList())
        val new = snapshot(newView, listOf(listOf(event)) + List(3) { emptyList() })
        var id = 0L
        val (flights, _) = TableAnimations.derive(old, new, emptySet()) { ++id }
        val target = AnimAnchor.Meld(0, meld.melds.single().id.value)
        flights.single { it.from == AnimAnchor.DiscardPile && it.to == target }.card shouldBe c("8H'")
        flights.filter { it.from == AnimAnchor.OwnHand && it.to == target }.map { it.card } shouldBe listOf(c("8C"), c("8D"))
        flights.filter { it.from == AnimAnchor.DiscardPile && it.to == AnimAnchor.OwnHand }.map { it.card } shouldBe listOf(c("5S"), c("QS"))
    }

    @Test
    fun `§5_1 pegar o lixo so para acrescentar o topo a um jogo da mesa - o topo voa do lixo ao jogo e depois o resto do lixo voa para a mao`() {
        val hand = listOf(c("9S"), c("7H"))
        val meld = (SideTable().createMeld(listOf(c("4H"), c("4D"), c("4S"))) as RuleResult.Ok).value
        val meldId = meld.melds.single().id
        val withTop = (meld.addToMeld(meldId, listOf(c("4C"))) as RuleResult.Ok).value
        val event = PublicEvent(
            Seat(0), Action.TakeDiscardPile(DiscardPlan.AddToMeld(meldId, emptyList())),
            takenFromDiscard = listOf(c("5S"), c("QS")), takenTop = c("4C"),
        )
        val oldWithMeld = snapshot(view(hand).copy(tables = listOf(meld, SideTable())), List(4) { emptyList() })
        val newView = view(listOf(c("9S"), c("7H"), c("5S"), c("QS"))).copy(tables = listOf(withTop, SideTable()), discardPile = emptyList())
        val new = snapshot(newView, listOf(listOf(event)) + List(3) { emptyList() })
        var id = 0L
        val (flights, _) = TableAnimations.derive(oldWithMeld, new, emptySet()) { ++id }
        val target = AnimAnchor.Meld(0, meldId.value)
        val top = flights.single { it.from == AnimAnchor.DiscardPile && it.to == target }
        top.card shouldBe c("4C")
        val toHand = flights.filter { it.from == AnimAnchor.DiscardPile && it.to == AnimAnchor.OwnHand }
        toHand.map { it.card } shouldBe listOf(c("5S"), c("QS"))
        // O resto do lixo só voa para a mão depois do voo do topo ao jogo.
        (toHand.minOf { it.delayMillis } > top.delayMillis) shouldBe true
    }

    @Test
    fun `§4_3 §6_5 troca de 3 vermelho do bot anima antes do descarte dele`() = runTest(dispatcher) {
        val bot = AnimAnchor.SeatHand(1)
        var checked = false
        seeds@ for (seed in 1L..150L) {
            val vm = GameViewModel(
                GameConfig(GameMode.INDIVIDUAL, Difficulty.FACIL, 1_000_000, rules = NO_DEAL_GUESS), gameSeed = seed, computeDispatcher = dispatcher,
                botDelayMillis = 0, swapAnimationMillis = 1_000, animationMillis = 300,
            )
            // Voos na ordem em que aparecem na tela.
            val shown = mutableListOf<CardFlight>()
            val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.uiState.collect { state -> state.flights.forEach { f -> if (shown.none { it.id == f.id }) shown += f } }
            }
            repeat(40) {
                advanceUntilIdle()
                val state = vm.uiState.value
                if (state.snapshot.stage != Stage.PLAYING) return@repeat
                when {
                    state.reveal != null -> vm.onRevealConfirmed()
                    state.awaitingDraw -> vm.onDraw()
                    state.playing -> {
                        val discard = state.snapshot.humanLegal.filterIsInstance<Action.Discard>().first()
                        vm.onCardClick(state.hand.first { it.cardClass == discard.card.cardClass })
                        vm.onDiscard()
                    }
                }
                advanceUntilIdle()
                // Troca do bot durante a partida: o 3 vermelho dele indo à área de 3 vermelhos, já encenado.
                val midGame = vm.uiState.value.snapshot.view.redThreeLog.filter { !it.atTurnStart && it.seat == Seat(1) }.map { it.card }
                val swap = shown.indexOfFirst { it.from == bot && it.to == AnimAnchor.RedThrees(1) && it.card in midGame }
                val discardAfter = shown.indexOfLast { it.from == bot && it.to == AnimAnchor.DiscardPile }
                if (swap >= 0 && discardAfter > swap) {
                    // A compra que trouxe o 3 vermelho é o último voo do monte para o bot antes da troca; entre ela e
                    // a troca não há descarte do bot: o descarte vem depois.
                    val draw = shown.subList(0, swap).indexOfLast { it.to == bot && (it.from == AnimAnchor.Stock || it.from is AnimAnchor.Morto) }
                    (draw >= 0) shouldBe true
                    shown.subList(draw, swap).none { it.from == bot && it.to == AnimAnchor.DiscardPile } shouldBe true
                    checked = true
                    collector.cancel()
                    break@seeds
                }
            }
            collector.cancel()
        }
        checked shouldBe true
    }

    /** Cartas físicas da [hand] (sem repetir) com as classes de [wanted]; `null` se faltar alguma. */
    private fun pickPhysical(hand: List<Card>, wanted: List<Card>): List<Card>? {
        val free = hand.toMutableList()
        return wanted.map { w -> free.firstOrNull { it.cardClass == w.cardClass }?.also { free.remove(it) } ?: return null }
    }

    @Test
    fun `distribuicao - estilo lotes de 3 - rodizio em lotes entre os assentos, depois os mortos por completo no mesmo estilo`() {
        val hand = listOf(c("4S"), c("7H"), c("KD"))
        val view = view(hand).copy(handSizes = listOf(3, 3, 3, 3)) // mortoSizes padrão de view(): 11 e 11.
        var id = 0L
        val dur = TableAnimations.DEFAULT_FLIGHT_MILLIS
        val flights = TableAnimations.deal(
            snapshot(view, List(4) { emptyList() }), hand, { id++ }, style = TableAnimations.DealStyle.GROUPS_OF_THREE,
        )

        // 4 assentos × 3 cartas + 2 mortos × 11 cartas: os mortos são distribuídos por completo, não só 1 carta.
        flights.size shouldBe 4 * 3 + TableAnimations.STOCK_DEAL_FLIGHTS + 2 * 11
        // §3.8.1 entram de fora da mesa, nunca do monte: view() tem firstSeat 0, logo dealerSeat é o assento 3
        // (anterior a quem começa, §4.2), visto do assento 0 (viewer) como LEFT_OPPONENT; mortoDealerSeat é o 2
        // (anterior ao anterior), PARTNER.
        flights.take(12).all { it.from == AnimAnchor.DealEntry(TableEdge.LEFT) } shouldBe true
        flights.drop(12).all { it.from == AnimAnchor.DealEntry(TableEdge.TOP) } shouldBe true
        // telas-app.md 3.8.1 R12 (25/11/2026): o monte vem do canto de quem distribui o morto, antes dos mortos.
        val stockFlights = flights.filter { it.to == AnimAnchor.Stock }
        stockFlights.size shouldBe TableAnimations.STOCK_DEAL_FLIGHTS
        stockFlights.sumOf { it.holds } shouldBe 30
        // Cada carta para outro assento segura 1 na pílula até pousar (a pílula começa vazia).
        flights.filter { it.to is AnimAnchor.SeatHand }.all { it.holds == 1 } shouldBe true
        // Lote de 3 para cada assento, em rodízio a partir de quem começa.
        flights.take(12).map { it.to } shouldBe listOf(
            AnimAnchor.OwnHand, AnimAnchor.OwnHand, AnimAnchor.OwnHand,
            AnimAnchor.SeatHand(1), AnimAnchor.SeatHand(1), AnimAnchor.SeatHand(1),
            AnimAnchor.SeatHand(2), AnimAnchor.SeatHand(2), AnimAnchor.SeatHand(2),
            AnimAnchor.SeatHand(3), AnimAnchor.SeatHand(3), AnimAnchor.SeatHand(3),
        )
        // Depois, os mortos no mesmo rodízio de lotes de 3 (3 para o 1º, 3 para o 2º, e por aí vai) até esvaziar os 11 de cada um.
        val mortoFlights = flights.filter { it.to is AnimAnchor.Morto }
        mortoFlights.size shouldBe 22
        mortoFlights.take(6).map { it.to } shouldBe listOf(
            AnimAnchor.Morto(0), AnimAnchor.Morto(0), AnimAnchor.Morto(0),
            AnimAnchor.Morto(1), AnimAnchor.Morto(1), AnimAnchor.Morto(1),
        )
        mortoFlights.count { it.to == AnimAnchor.Morto(0) } shouldBe 11
        mortoFlights.count { it.to == AnimAnchor.Morto(1) } shouldBe 11
        // Só as cartas do humano voam abertas, na ordem da mão; as dos outros assentos e dos mortos, viradas.
        flights.filter { it.to == AnimAnchor.OwnHand }.map { it.card } shouldBe hand
        flights.filter { it.to != AnimAnchor.OwnHand }.all { it.card == null } shouldBe true
        // O lote do assento 1 só começa quando o do humano chega à metade do caminho (3ª carta + metade da duração do voo).
        val seat1Start = flights.first { it.to == AnimAnchor.SeatHand(1) }.delayMillis
        val ownLast = flights.filter { it.to == AnimAnchor.OwnHand }.maxOf { it.delayMillis }
        (seat1Start >= ownLast + dur / 2) shouldBe true
        // R12: mãos e (monte + mortos) correm em paralelo; os mortos começam quando o monte chega à metade do caminho.
        stockFlights.first().delayMillis shouldBe 0L
        val seat3Last = flights.filter { it.to == AnimAnchor.SeatHand(3) }.maxOf { it.delayMillis }
        (mortoFlights.first().delayMillis < seat3Last) shouldBe true
        mortoFlights.first().delayMillis shouldBe stockFlights.maxOf { it.delayMillis } + dur / 2
        flights.map { it.id }.toSet().size shouldBe flights.size
    }

    @Test
    fun `distribuicao - estilo levas - uma carta por assento por leva, depois os mortos por completo no mesmo estilo`() {
        val hand = listOf(c("4S"), c("7H"), c("KD"))
        val view = view(hand).copy(handSizes = listOf(3, 3, 3, 3)) // mortoSizes padrão de view(): 11 e 11.
        var id = 0L
        val dur = TableAnimations.DEFAULT_FLIGHT_MILLIS
        val flights = TableAnimations.deal(
            snapshot(view, List(4) { emptyList() }), hand, { id++ }, style = TableAnimations.DealStyle.WAVES,
        )

        // 4 assentos × 3 cartas + 2 mortos × 11 cartas: os mortos são distribuídos por completo, não só 1 carta.
        flights.size shouldBe 4 * 3 + TableAnimations.STOCK_DEAL_FLIGHTS + 2 * 11
        // §3.8.1 entram de fora da mesa (mesmos papéis do teste de lotes de 3 acima: dealerSeat 3 = LEFT, mortoDealerSeat 2 = TOP).
        flights.take(12).all { it.from == AnimAnchor.DealEntry(TableEdge.LEFT) } shouldBe true
        flights.drop(12).all { it.from == AnimAnchor.DealEntry(TableEdge.TOP) } shouldBe true
        // telas-app.md 3.8.1 R12 (25/11/2026): o monte vem do canto de quem distribui o morto, antes dos mortos.
        val stockFlights = flights.filter { it.to == AnimAnchor.Stock }
        stockFlights.size shouldBe TableAnimations.STOCK_DEAL_FLIGHTS
        stockFlights.sumOf { it.holds } shouldBe 30
        // Cada carta para outro assento segura 1 na pílula até pousar (a pílula começa vazia).
        flights.filter { it.to is AnimAnchor.SeatHand }.all { it.holds == 1 } shouldBe true
        // Rodízio a partir de quem começa: você, assento 1, 2, 3, e de novo (3 levas, a mão é de 3 cartas).
        flights.take(12).map { it.to } shouldBe List(3) {
            listOf(AnimAnchor.OwnHand, AnimAnchor.SeatHand(1), AnimAnchor.SeatHand(2), AnimAnchor.SeatHand(3))
        }.flatten()
        // Depois, os mortos em levas de 1 carta cada (11 levas, os 11 de cada morto).
        val mortoFlights = flights.filter { it.to is AnimAnchor.Morto }
        mortoFlights.size shouldBe 22
        mortoFlights.take(4).map { it.to } shouldBe listOf(AnimAnchor.Morto(0), AnimAnchor.Morto(1), AnimAnchor.Morto(0), AnimAnchor.Morto(1))
        flights.filter { it.to == AnimAnchor.OwnHand }.map { it.card } shouldBe hand
        flights.filter { it.to != AnimAnchor.OwnHand }.all { it.card == null } shouldBe true
        // A leva seguinte (2ª dos assentos) só começa quando a 1ª leva chega à metade do caminho.
        val wave1End = flights.take(4).maxOf { it.delayMillis }
        val wave2Start = flights[4].delayMillis
        (wave2Start >= wave1End + dur / 2) shouldBe true
        // R12: os mortos não esperam as mãos (paralelo), só o voo do monte chegar à metade do caminho.
        val lastSeatWaveEnd = flights.take(12).maxOf { it.delayMillis }
        (mortoFlights.first().delayMillis < lastSeatWaveEnd) shouldBe true
        mortoFlights.first().delayMillis shouldBe stockFlights.maxOf { it.delayMillis } + dur / 2
        flights.map { it.id }.toSet().size shouldBe flights.size
    }

    @Test
    fun `telas_md 3_8_1 distribuicao inicial entra de fora da mesa pelo lado de quem distribui, nunca do monte`() {
        // §3.6 dealerSeat é o anterior a firstSeat (§4.2) e mortoDealerSeat o anterior a esse. A direção na tela é
        // o papel de quem distribui visto do assento que vê a tela (SeatRole.of): parceiro/único adversário = de
        // cima, à esquerda = da esquerda, à direita = da direita, o próprio = de baixo. Os pares abaixo (firstSeat,
        // hand edge, morto edge) são fixos, calculados à mão a partir de SeatRole.of (não recalculados aqui com a
        // mesma função da produção: um swap de (seat, viewer) no código não seria detectado se o teste repetisse a conta).
        val hand = listOf(c("4S"), c("7H"), c("KD"))

        // Duplas, viewer sempre o assento 0: varre os 4 valores de firstSeat, cobrindo os 4 papéis possíveis de
        // dealerSeat/mortoDealerSeat, inclusive o próprio viewer sorteado para distribuir (firstSeat 1 e 2).
        data class DuplasCase(val firstSeat: Seat, val handEdge: TableEdge, val mortoEdge: TableEdge)
        listOf(
            DuplasCase(Seat(0), TableEdge.LEFT, TableEdge.TOP), // dealerSeat 3 (LEFT_OPPONENT), mortoDealerSeat 2 (PARTNER)
            DuplasCase(Seat(1), TableEdge.BOTTOM, TableEdge.LEFT), // dealerSeat 0 (YOU), mortoDealerSeat 3 (LEFT_OPPONENT)
            DuplasCase(Seat(2), TableEdge.RIGHT, TableEdge.BOTTOM), // dealerSeat 1 (RIGHT_OPPONENT), mortoDealerSeat 0 (YOU)
            DuplasCase(Seat(3), TableEdge.TOP, TableEdge.RIGHT), // dealerSeat 2 (PARTNER), mortoDealerSeat 1 (RIGHT_OPPONENT)
        ).forEach { case ->
            val v = view(hand).copy(firstSeat = case.firstSeat, handSizes = listOf(3, 3, 3, 3))
            var id = 0L
            val flights = TableAnimations.deal(snapshot(v, List(4) { emptyList() }), hand, { id++ })
            flights.none { it.from == AnimAnchor.Stock } shouldBe true
            // R12 (25/11/2026): o voo até o monte sai do mesmo canto dos mortos.
            flights.filter { it.to == AnimAnchor.Stock }.all { it.from == AnimAnchor.DealEntry(case.mortoEdge) } shouldBe true
            flights.filter { it.to == AnimAnchor.OwnHand || it.to is AnimAnchor.SeatHand }
                .all { it.from == AnimAnchor.DealEntry(case.handEdge) } shouldBe true
            flights.filter { it.to is AnimAnchor.Morto }.all { it.from == AnimAnchor.DealEntry(case.mortoEdge) } shouldBe true
        }

        // Individual: só 2 assentos; dealerSeat é o OUTRO assento (nunca quem abre a partida) e mortoDealerSeat
        // volta a ser o próprio firstSeat (§3.6) — a mão e os mortos entram de lados diferentes, viewer = Seat(0).
        data class IndividualCase(val firstSeat: Seat, val handEdge: TableEdge, val mortoEdge: TableEdge)
        listOf(
            IndividualCase(Seat(0), TableEdge.TOP, TableEdge.BOTTOM), // dealerSeat 1 (OPPONENT), mortoDealerSeat 0 (YOU)
            IndividualCase(Seat(1), TableEdge.BOTTOM, TableEdge.TOP), // dealerSeat 0 (YOU), mortoDealerSeat 1 (OPPONENT)
        ).forEach { case ->
            val v = view(hand).copy(mode = GameMode.INDIVIDUAL, firstSeat = case.firstSeat, handSizes = listOf(3, 3))
            var id = 0L
            val flights = TableAnimations.deal(snapshot(v, List(2) { emptyList() }), hand, { id++ })
            flights.filter { it.to == AnimAnchor.OwnHand || it.to is AnimAnchor.SeatHand }
                .all { it.from == AnimAnchor.DealEntry(case.handEdge) } shouldBe true
            flights.filter { it.to is AnimAnchor.Morto }.all { it.from == AnimAnchor.DealEntry(case.mortoEdge) } shouldBe true
        }

        // O viewer também pode não ser o assento 0 (duplas): com firstSeat 0, dealerSeat é 3 e mortoDealerSeat é 2;
        // vistos do assento 2 (viewer), 3 é RIGHT_OPPONENT (da direita) e 2 é o próprio viewer (YOU, de baixo).
        val vOtherViewer = view(hand).copy(firstSeat = Seat(0), handSizes = listOf(3, 3, 3, 3))
        var id2 = 0L
        val flights2 = TableAnimations.deal(snapshot(vOtherViewer, List(4) { emptyList() }, viewerSeat = Seat(2)), hand, { id2++ })
        // A própria mão do viewer (assento 2, que não é quem distribui aqui) entra do mesmo lado que as dos outros:
        // a mão inteira (todos os assentos) tem uma única entrada, a direção de dealerSeat.
        flights2.filter { it.to == AnimAnchor.OwnHand || it.to is AnimAnchor.SeatHand }
            .all { it.from == AnimAnchor.DealEntry(TableEdge.RIGHT) } shouldBe true
        flights2.filter { it.to is AnimAnchor.Morto }.all { it.from == AnimAnchor.DealEntry(TableEdge.BOTTOM) } shouldBe true
    }

    @Test
    fun `§9 morto pego - as cartas voam viradas do morto ate o assento que o pegou`() {
        val hand = listOf(c("4S"), c("7H"))
        val old = snapshot(view(hand), List(4) { emptyList() })
        val taken = view(hand).copy(mortoStatus = listOf(MortoStatus.Available, MortoStatus.Taken(Side(1))))
        val new = snapshot(taken, listOf(emptyList<PublicEvent>(), listOf(PublicEvent(Seat(1), Action.Discard(c("9C"))))) + List(2) { emptyList() })
        var id = 0L
        val (flights, _) = TableAnimations.derive(old, new, emptySet()) { id++ }

        val morto = flights.filter { it.from == AnimAnchor.Morto(1) }
        morto.isNotEmpty() shouldBe true
        morto.all { it.to == AnimAnchor.SeatHand(1) && it.card == null } shouldBe true
        // Depois do descarte que o liberou.
        morto.minOf { it.delayMillis } shouldBe TableAnimations.MORTO_DELAY_MILLIS
    }

    // ---- telas.md 3.8.1 Regras de sequência das animações ----

    private val dur = TableAnimations.DEFAULT_FLIGHT_MILLIS

    private fun partnerView(partnerHand: Int, taken: Boolean) = view(listOf(c("4S"), c("7H"))).copy(
        handSizes = listOf(2, 9, partnerHand, 9),
        mortoStatus = listOf(if (taken) MortoStatus.Taken(Side(0), Seat(2)) else MortoStatus.Available, MortoStatus.Available),
    )

    @Test
    fun `telas R3 morto direto do parceiro sobe antes do descarte seguinte, mesmo no mesmo trecho`() {
        // §9.2 o parceiro (assento 2) baixa as 3 últimas cartas, pega o morto e descarta: tudo chega junto num trecho só.
        val old = snapshot(partnerView(3, taken = false), List(4) { emptyList() })
        val events = List(4) { emptyList<PublicEvent>() }.toMutableList()
        events[2] = listOf(
            PublicEvent(Seat(2), Action.CreateMeld(listOf(c("5H"), c("5D"), c("5C")))),
            PublicEvent(Seat(2), Action.Discard(c("9C"))),
        )
        val new = snapshot(partnerView(11, taken = true), events)
        var id = 0L
        val (flights, _) = TableAnimations.derive(old, new, emptySet()) { ++id }
        val morto = flights.filter { it.from is AnimAnchor.Morto }
        val meld = flights.filter { it.from == AnimAnchor.SeatHand(2) && it.to != AnimAnchor.DiscardPile }
        val discard = flights.single { it.to == AnimAnchor.DiscardPile }
        morto.all { it.to == AnimAnchor.SeatHand(2) } shouldBe true
        // R3: o morto começa depois das cartas da baixa e o descarte só depois de o morto pousar.
        morto.minOf { it.delayMillis } shouldBe meld.maxOf { it.delayMillis } + TableAnimations.MORTO_DELAY_MILLIS
        (discard.delayMillis >= morto.maxOf { it.delayMillis } + dur) shouldBe true
    }

    @Test
    fun `telas R4 morto indireto do parceiro sobe depois do descarte que esvaziou a mao`() {
        // §9.3 o parceiro descarta a última carta e pega o morto.
        val old = snapshot(partnerView(1, taken = false), List(4) { emptyList() })
        val events = List(4) { emptyList<PublicEvent>() }.toMutableList()
        events[2] = listOf(PublicEvent(Seat(2), Action.Discard(c("9C"))))
        val new = snapshot(partnerView(11, taken = true), events)
        var id = 0L
        val (flights, _) = TableAnimations.derive(old, new, emptySet()) { ++id }
        val discard = flights.single { it.to == AnimAnchor.DiscardPile }
        val morto = flights.filter { it.from is AnimAnchor.Morto }
        morto.shouldNotBeEmpty()
        (morto.minOf { it.delayMillis } > discard.delayMillis) shouldBe true
    }

    @Test
    fun `telas R1 eventos de um mesmo trecho comecam so quando o anterior pousou, na ordem do historico`() {
        val old = snapshot(view(listOf(c("4S"), c("7H"))), List(4) { emptyList() })
        val events = List(4) { emptyList<PublicEvent>() }.toMutableList()
        events[1] = listOf(PublicEvent(Seat(1), Action.DrawFromStock), PublicEvent(Seat(1), Action.Discard(c("9C"))))
        events[2] = listOf(PublicEvent(Seat(2), Action.DrawFromStock))
        val new = snapshot(view(listOf(c("4S"), c("7H"))), events)
        var id = 0L
        val (flights, _) = TableAnimations.derive(old, new, emptySet()) { ++id }
        flights.size shouldBe 3
        // a ordem da lista é a do histórico e cada voo começa depois de o anterior pousar
        flights.zipWithNext().forEach { (a, b) -> (b.delayMillis >= a.delayMillis + dur) shouldBe true }
    }

    /**
     * §3.8.1 R12 (correção de 15/11/2026, bug relatado pelo usuário): a origem do voo da distribuição do PRÓPRIO
     * jogador (`TableEdge.BOTTOM`) sai perto do topo de [AnimAnchor.OwnHand] (a própria mão), não do fundo da tela
     * inteira ([AnimAnchor.TableBounds], que inclui a barra de comandos) — ver [dealEntryOrigin].
     */
    @Test
    fun `§3_8_1 R12 BOTTOM usa o topo da propria mao, nao o fundo da tela inteira`() {
        val tableBounds = Rect(0f, 0f, 360f, 800f)
        val ownHandBounds = Rect(0f, 500f, 360f, 580f)
        val margin = 40f

        val origin = dealEntryOrigin(TableEdge.BOTTOM, tableBounds, ownHandBounds, margin).shouldNotBeNull()

        // Perto do topo da mão (margem para fora, ou seja, ainda mais para cima) — nunca perto do fundo da tela.
        origin.center.y shouldBe (ownHandBounds.top - margin)
        origin.center.x shouldBe ownHandBounds.center.x
        (origin.center.y < tableBounds.bottom - margin) shouldBe true
    }

    /** Sem [AnimAnchor.OwnHand] ainda medido (1º quadro): cai no cálculo antigo ([dealEntryPoint] com [TableBounds]), rede de segurança. */
    @Test
    fun `§3_8_1 R12 BOTTOM sem a propria mao medida ainda cai no calculo antigo (TableBounds)`() {
        val tableBounds = Rect(0f, 0f, 360f, 800f)
        val margin = 40f

        val origin = dealEntryOrigin(TableEdge.BOTTOM, tableBounds, null, margin).shouldNotBeNull()

        origin shouldBe dealEntryPoint(tableBounds, TableEdge.BOTTOM, margin)
    }

    /** Os outros três lados (TOP/LEFT/RIGHT) não têm o mesmo bug: continuam ancorados em [TableBounds], sem olhar [AnimAnchor.OwnHand]. */
    @Test
    fun `§3_8_1 R12 TOP LEFT RIGHT continuam ancorados no TableBounds, ignorando a propria mao`() {
        val tableBounds = Rect(0f, 0f, 360f, 800f)
        val ownHandBounds = Rect(0f, 500f, 360f, 580f)
        val margin = 40f

        listOf(TableEdge.TOP, TableEdge.LEFT, TableEdge.RIGHT).forEach { edge ->
            dealEntryOrigin(edge, tableBounds, ownHandBounds, margin) shouldBe dealEntryPoint(tableBounds, edge, margin)
        }
    }

    /** Sem nenhum dos dois retângulos medidos ainda: nenhum ponto de origem (nunca quebra, a carta só espera). */
    @Test
    fun `§3_8_1 R12 sem nenhum retangulo medido, dealEntryOrigin devolve null`() {
        dealEntryOrigin(TableEdge.BOTTOM, null, null, 40f).shouldBeNull()
    }

    /**
     * §3.8.1/§3.8.2 (15/11/2026): [OwnHandCover.DEALING] (distribuição em andamento) tem prioridade sobre
     * [OwnHandCover.HIDDEN] ("Esconder cartas" do multijogador) quando os dois valem ao mesmo tempo.
     */
    @Test
    fun `§3_8_1 §3_8_2 ownHandCover prioriza DEALING sobre HIDDEN`() {
        ownHandCover(dealPending = true, handHidden = true) shouldBe OwnHandCover.DEALING
        ownHandCover(dealPending = true, handHidden = false) shouldBe OwnHandCover.DEALING
        ownHandCover(dealPending = false, handHidden = true) shouldBe OwnHandCover.HIDDEN
        ownHandCover(dealPending = false, handHidden = false) shouldBe OwnHandCover.NONE
    }

    /**
     * §3.8.1 R8 (achado do usuário, 26/11/2026): a troca de 3 vermelho do início da vez só aparece no símbolo da
     * pílula depois que a mão daquele assento já saiu de zero na tela (mesmo gate de R12 para a contagem) —
     * mesmo que o motor já tenha feito a troca (`turnReds` não-vazio) antes disso.
     */
    @Test
    fun `§3_8_1 R8 showsTurnRedThreeBadge espera a mao do assento sair de zero`() {
        val turnReds = listOf(c("3H"))
        // Abertura da rodada (Prepare-se!, palpite do §3.6 ou cartas ainda no ar para este assento): escondido.
        showsTurnRedThreeBadge(shownHandSize = 0, turnReds) shouldBe false
        // A mão daquele assento já recebeu ao menos 1 carta na tela: aparece.
        showsTurnRedThreeBadge(shownHandSize = 1, turnReds) shouldBe true
        showsTurnRedThreeBadge(shownHandSize = 11, turnReds) shouldBe true
        // Sem troca nenhuma registrada, nunca aparece, mesmo com a mão cheia.
        showsTurnRedThreeBadge(shownHandSize = 11, emptyList()) shouldBe false
    }

    /** telas-app.md 3.8 (27/11/2026): os jogos só encolhem a partir da soma de 8 jogos dos dois lados. */
    @Test
    fun `§3_8 shouldCompactMelds so a partir do limite`() {
        shouldCompactMelds(0) shouldBe false
        shouldCompactMelds(7) shouldBe false
        shouldCompactMelds(8) shouldBe true
        shouldCompactMelds(20) shouldBe true
    }

    /**
     * §3.6 (19/11/2026, achado do usuário): enquanto o palpite da distribuição certeira não resolveu, a mão não
     * deve aparecer — mesma prioridade máxima de [OwnHandCover.DEALING]/[OwnHandCover.HIDDEN].
     */
    @Test
    fun `§3_6 ownHandCover prioriza GUESSING sobre DEALING e HIDDEN`() {
        ownHandCover(dealPending = false, handHidden = false, dealGuessing = true) shouldBe OwnHandCover.GUESSING
        ownHandCover(dealPending = true, handHidden = false, dealGuessing = true) shouldBe OwnHandCover.GUESSING
        ownHandCover(dealPending = false, handHidden = true, dealGuessing = true) shouldBe OwnHandCover.GUESSING
        ownHandCover(dealPending = false, handHidden = false, dealGuessing = false) shouldBe OwnHandCover.NONE
    }

    /**
     * §3.6 (15/11/2026, pedido do usuário) selos permanentes por assento: [dealGuessBadges] só devolve a etapa
     * (mão/morto) cujo [seat] é mesmo o `dealerSeat`/`mortoDealerSeat` correspondente, e só depois de resolvida.
     */
    @Test
    fun `§3_6 dealGuessBadges devolve so a etapa do assento, ja resolvida`() {
        val dealGuess = DealGuess(dealerSeat = Seat(1), mortoDealerSeat = Seat(2), hand = Guess(0, 44, true), morto = null)

        dealGuessBadges(dealGuess, Seat(1)) shouldBe listOf(DealGuessStage.HAND to true)
        // mortoDealerSeat ainda não resolveu o morto (`morto == null`): nenhum selo pra ele ainda.
        dealGuessBadges(dealGuess, Seat(2)) shouldBe emptyList()
        // Um terceiro assento (nem dealerSeat nem mortoDealerSeat): nenhum selo.
        dealGuessBadges(dealGuess, Seat(0)) shouldBe emptyList()
    }

    /** Sem a regra ligada (`dealGuess == null`, `PlayerView.dealGuess` padrão): nenhum selo para ninguém. */
    @Test
    fun `§3_6 dealGuessBadges devolve lista vazia sem a regra ligada`() {
        dealGuessBadges(null, Seat(0)) shouldBe emptyList()
    }

    /**
     * Em duplas ou individual, [dealGuessSeats] garante que `dealerSeat` e `mortoDealerSeat` nunca coincidem — mas
     * [dealGuessBadges] aceita os dois mesmo assim (até dois selos no mesmo assento), sem custo extra, caso essa
     * garantia um dia mude: prova direta, construindo um `DealGuess` artificial com os dois papéis no MESMO assento
     * (nunca ocorre de verdade, só pra provar que o código aceita).
     */
    @Test
    fun `§3_6 dealGuessBadges aceita, em tese, os dois selos no mesmo assento`() {
        val dealGuess = DealGuess(dealerSeat = Seat(0), mortoDealerSeat = Seat(0), hand = Guess(0, 44, true), morto = Guess(0, 22, false))

        dealGuessBadges(dealGuess, Seat(0)) shouldBe listOf(DealGuessStage.HAND to true, DealGuessStage.MORTO to false)
    }

    /**
     * §17.11 / §3.6 [liveSideTotal] soma o bônus da distribuição certeira ao total da mesa, mesmo com a mesa
     * ainda vazia (0): o bônus se resolve antes da 1ª vez da partida, não depende de nenhuma carta baixada.
     */
    @Test
    fun `§3_6 §17_11 liveSideTotal soma 100 por acerto mesmo com a mesa vazia`() {
        val dealGuess = DealGuess(
            dealerSeat = Seat(3),
            mortoDealerSeat = Seat(2),
            hand = Guess(1, 45, correct = true),
            morto = Guess(1, 23, correct = true),
        )
        // lado 1 (assento 3) acertou a mão: +100 em cima do total (0) da mesa vazia.
        liveSideTotal(0, dealGuess, GameMode.DUPLAS, GameMode.DUPLAS.sideOf(Seat(3)), RuleSet.DEFAULT) shouldBe 100
        // lado 0 (assento 2) acertou o morto: +100.
        liveSideTotal(0, dealGuess, GameMode.DUPLAS, GameMode.DUPLAS.sideOf(Seat(2)), RuleSet.DEFAULT) shouldBe 100
        // Em cima de um total da mesa que já tem -100 de morto não pego, acertar o palpite zera a conta.
        liveSideTotal(-100, dealGuess, GameMode.DUPLAS, GameMode.DUPLAS.sideOf(Seat(3)), RuleSet.DEFAULT) shouldBe 0
    }

    @Test
    fun `§3_6 §17_11 liveSideTotal soma 200 quando os dois acertos ja resolvidos caem no mesmo lado`() {
        // Estado hipotético, não alcançável por dealGuessSeats (dealerSeat e mortoDealerSeat ficam sempre em
        // lados opostos, §12.1, docs/rules-traceability.md §12.1 "distribuição certeira") — mesmo DealGuess
        // montado à mão do par em DealGuessTest ("os dois acertos do mesmo lado somam 200"), aqui só pra provar
        // que liveSideTotal soma os dois bônus corretamente, sem depender de dealGuessSeats pra validar a soma.
        val dealGuess = DealGuess(
            dealerSeat = Seat(0),
            mortoDealerSeat = Seat(2),
            hand = Guess(1, 45, correct = true),
            morto = Guess(1, 23, correct = true),
        )
        liveSideTotal(0, dealGuess, GameMode.DUPLAS, Side(0), RuleSet.DEFAULT) shouldBe 200
    }

    @Test
    fun `§3_6 §17_11 liveSideTotal nao soma nada sem acerto, sem dealGuess ou com o parametro desligado`() {
        // Sem a regra ligada (dealGuess null, PlayerView.dealGuess padrão): nenhum bônus.
        liveSideTotal(0, null, GameMode.INDIVIDUAL, Side(0), RuleSet.DEFAULT) shouldBe 0
        // Palpite errado: nenhum bônus para o lado dele.
        val miss = DealGuess(dealerSeat = Seat(1), mortoDealerSeat = Seat(0), hand = Guess(1, 23, correct = false))
        liveSideTotal(0, miss, GameMode.INDIVIDUAL, Side(1), RuleSet.DEFAULT) shouldBe 0
        // rules.dealGuessBonusPoints = 0 (equivalente a desligado): nenhum bônus mesmo com acerto.
        val hit = DealGuess(dealerSeat = Seat(1), mortoDealerSeat = Seat(0), hand = Guess(1, 23, correct = true))
        liveSideTotal(0, hit, GameMode.INDIVIDUAL, Side(1), RuleSet.DEFAULT.copy(dealGuessBonusPoints = 0)) shouldBe 0
        // O total da mesa sempre passa adiante, sem bônus nenhum.
        liveSideTotal(-100, null, GameMode.INDIVIDUAL, Side(0), RuleSet.DEFAULT) shouldBe -100
    }

    /**
     * telas-app.md R13 (redesenhado, achado do usuário, 16/12/2026): o cursor de um assento é a menor
     * [CardFlight.turnEventIndex] entre os voos pendentes que tocam a mão dele; [Int.MAX_VALUE] sem nenhum.
     */
    @Test
    fun `R13 turnRevealCursor acha a menor jogada pendente da mao do assento, proprio e dos outros`() {
        val viewer = Seat(0)
        val draw = CardFlight(1, AnimAnchor.Stock, AnimAnchor.OwnHand, null, turnEventIndex = 0)
        val discard = CardFlight(2, AnimAnchor.SeatHand(2), AnimAnchor.DiscardPile, null, turnEventIndex = 2)
        turnRevealCursor(listOf(draw), viewer, seatCount = 4) shouldBe listOf(0, Int.MAX_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
        turnRevealCursor(listOf(discard), viewer, seatCount = 4) shouldBe listOf(Int.MAX_VALUE, Int.MAX_VALUE, 2, Int.MAX_VALUE)
        turnRevealCursor(emptyList(), viewer, seatCount = 4) shouldBe List(4) { Int.MAX_VALUE }
        // Duas jogadas pendentes do mesmo assento: o cursor é a MENOR (a jogada seguinte já está na fila, mas a
        // vez só revela a 1ª quando ela mesma pousar — não trava tudo até a última).
        val meld = CardFlight(3, AnimAnchor.OwnHand, AnimAnchor.Meld(0, 1), null, turnEventIndex = 1)
        turnRevealCursor(listOf(draw, meld), viewer, seatCount = 4)[0] shouldBe 0
    }

    @Test
    fun `R13 turnRevealCursor ignora voos da distribuicao inicial (DealEntry) e voos sem turnEventIndex`() {
        val viewer = Seat(0)
        val dealFlight = CardFlight(1, AnimAnchor.DealEntry(TableEdge.BOTTOM), AnimAnchor.OwnHand, null)
        turnRevealCursor(listOf(dealFlight), viewer, seatCount = 4) shouldBe List(4) { Int.MAX_VALUE }
        val untagged = CardFlight(2, AnimAnchor.Stock, AnimAnchor.OwnHand, null) // turnEventIndex nulo (ex.: reposição de 3 vermelho sem tag)
        turnRevealCursor(listOf(untagged), viewer, seatCount = 4) shouldBe List(4) { Int.MAX_VALUE }
    }

    /**
     * §3.5/§6.5 (achado do usuário, 16/12/2026): ao contrário de [turnRevealCursor] (que ignora voos da
     * distribuição de propósito), [pendingDealSeats] só acha os assentos com uma carta da distribuição ainda a
     * caminho da própria mão — usado para travar o naipe do 3 vermelho do início da 1ª vez até a mão terminar de
     * chegar na tela.
     */
    @Test
    fun `R13 pendingDealSeats acha o assento com uma carta da distribuicao ainda a caminho da mao, proprio e dos outros`() {
        val viewer = Seat(0)
        val dealToOwn = CardFlight(1, AnimAnchor.DealEntry(TableEdge.BOTTOM), AnimAnchor.OwnHand, null)
        val dealToOther = CardFlight(2, AnimAnchor.DealEntry(TableEdge.TOP), AnimAnchor.SeatHand(2), null)
        val dealToMorto = CardFlight(3, AnimAnchor.DealEntry(TableEdge.LEFT), AnimAnchor.Morto(0), null)
        val realDraw = CardFlight(4, AnimAnchor.Stock, AnimAnchor.OwnHand, null)
        pendingDealSeats(listOf(dealToOwn), viewer, seatCount = 4) shouldBe setOf(0)
        pendingDealSeats(listOf(dealToOther), viewer, seatCount = 4) shouldBe setOf(2)
        pendingDealSeats(listOf(dealToOwn, dealToOther), viewer, seatCount = 4) shouldBe setOf(0, 2)
        // Nem a distribuição que vai para o morto, nem uma compra de verdade (fora da distribuição): nenhum assento.
        pendingDealSeats(listOf(dealToMorto), viewer, seatCount = 4) shouldBe emptySet()
        pendingDealSeats(listOf(realDraw), viewer, seatCount = 4) shouldBe emptySet()
        pendingDealSeats(emptyList(), viewer, seatCount = 4) shouldBe emptySet()
    }

    /**
     * §3.5/§6.5 (achado do usuário, 17/12/2026, vídeo): a própria mão terminando de chegar não bastava — se o
     * monte/morto de outro assento ainda estiver no ar, [pendingDealSeats] sozinho já libera o 3 vermelho do início
     * da vez, mesmo com a distribuição (e a própria encenação da troca) ainda em andamento. [dealBlockedSeats] trava
     * todos os assentos enquanto `dealDone` for `false`, mesmo sem nenhum voo pendente para a própria mão.
     */
    @Test
    fun `R13 dealBlockedSeats trava todos os assentos ate a distribuicao inteira terminar, mesmo com a propria mao ja completa`() {
        val viewer = Seat(0)
        // A própria mão já chegou por inteiro (nada pendente), mas o morto de outro assento ainda está no ar.
        val mortoStillFlying = CardFlight(1, AnimAnchor.DealEntry(TableEdge.LEFT), AnimAnchor.Morto(0), null)
        dealBlockedSeats(dealDone = false, notYetLanded = listOf(mortoStillFlying), viewer, seatCount = 4) shouldBe (0 until 4).toSet()
        dealBlockedSeats(dealDone = false, notYetLanded = emptyList(), viewer, seatCount = 4) shouldBe (0 until 4).toSet()
        // Distribuição inteira terminada: volta a valer só pendingDealSeats (aqui, nada pendente -> ninguém travado).
        dealBlockedSeats(dealDone = true, notYetLanded = emptyList(), viewer, seatCount = 4) shouldBe emptySet()
        val dealToOwn = CardFlight(2, AnimAnchor.DealEntry(TableEdge.BOTTOM), AnimAnchor.OwnHand, null)
        dealBlockedSeats(dealDone = true, notYetLanded = listOf(dealToOwn), viewer, seatCount = 4) shouldBe setOf(0)
    }

    /**
     * §3.5/§6.5 (achado do usuário, vídeo, 17/12/2026): o 2º a jogar recebeu um 3 vermelho do início da vez na
     * distribuição (`after = 0`); assim que a vez dele chega (distribuição já terminou, `dealBlockedSeats` vazio),
     * a encenação da troca ainda nem foi criada (sem confirmação/aviso ainda) — nenhum voo pendente, então
     * [turnRevealCursor] sozinho dá [Int.MAX_VALUE] e deixaria passar (`-1 < MAX_VALUE`). [resolvedTurnRedThrees]
     * tem que travar mesmo assim enquanto a carta estiver em [stagedRedThrees] (`GameViewModel.build`, `Local.swaps`).
     */
    @Test
    fun `R13 resolvedTurnRedThrees trava o 3 vermelho ainda em fila (staged), mesmo sem voo pendente travando o cursor`() {
        val redThree = c("3H")
        val turnRedThrees = listOf(listOf(redThree), emptyList(), emptyList(), emptyList())
        val turnRedThreeAfter = listOf(listOf(0), emptyList<Int>(), emptyList(), emptyList())
        val noCursor = List(4) { Int.MAX_VALUE } // nenhum voo pendente: a troca ainda nem foi encenada
        // Ainda na fila (staged): trava, mesmo com o cursor liberando (MAX_VALUE).
        resolvedTurnRedThrees(4, turnRedThrees, turnRedThreeAfter, emptySet(), setOf(redThree), noCursor) shouldBe
            listOf(emptyList(), emptyList(), emptyList(), emptyList())
        // Já saiu da fila (a encenação começou): aparece.
        resolvedTurnRedThrees(4, turnRedThrees, turnRedThreeAfter, emptySet(), emptySet(), noCursor) shouldBe
            listOf(listOf(redThree to 0), emptyList(), emptyList(), emptyList())
        // Bloqueio da distribuição continua por cima, mesmo sem nada staged.
        resolvedTurnRedThrees(4, turnRedThrees, turnRedThreeAfter, setOf(0), emptySet(), noCursor) shouldBe
            listOf(emptyList(), emptyList(), emptyList(), emptyList())
    }

    /**
     * telas-app.md R13 (achado do usuário, 16/12/2026): cada jogada da vez ganha a posição absoluta dela em
     * `new.turnEvents[seat]` ([CardFlight.turnEventIndex]) — a 2ª ação da MESMA vez (ex.: baixar depois de comprar)
     * não herda o índice da 1ª, para o registro revelar cada uma assim que o voo dela pousa, sem esperar a vez inteira.
     */
    @Test
    fun `R13 derive marca cada voo com a posicao absoluta da jogada dele na vez, nao a vez inteira`() {
        val hand = listOf(c("4S"), c("7H"), c("8H"))
        val old = snapshot(view(hand), List(4) { emptyList() })
        // Mesma vez do assento 0: compra (ação 0) seguida de descarte (ação 1).
        val new = snapshot(
            view(hand.drop(1) + c("2C")),
            listOf(
                listOf(PublicEvent(Seat(0), Action.DrawFromStock), PublicEvent(Seat(0), Action.Discard(c("4S")))),
                emptyList(), emptyList(), emptyList(),
            ),
        )
        var id = 0L
        val (flights, _) = TableAnimations.derive(old, new, emptySet()) { ++id }
        flights.first { it.from == AnimAnchor.Stock && it.to == AnimAnchor.OwnHand }.turnEventIndex shouldBe 0
        flights.first { it.to == AnimAnchor.DiscardPile }.turnEventIndex shouldBe 1
    }

    @Test
    fun `R13 derive recomeca o indice do zero quando a vez do assento reiniciou`() {
        val hand = listOf(c("4S"), c("7H"))
        // A vez anterior do assento 0 já tinha 2 ações registradas; a vez nova dele recomeça a lista do zero.
        val old = snapshot(view(hand), listOf(List(2) { PublicEvent(Seat(0), Action.DeclineDraw) }) + List(3) { emptyList() })
        val new = snapshot(
            view(hand + c("2C")),
            listOf(listOf(PublicEvent(Seat(0), Action.DrawFromStock))) + List(3) { emptyList() },
        )
        var id = 0L
        val (flights, _) = TableAnimations.derive(old, new, emptySet()) { ++id }
        flights.single().turnEventIndex shouldBe 0
    }

    /** §6.5 ver [TableAnimations.redThreeSwap]: a encenação da troca também recebe o índice (para revelar junto da jogada que a causou). */
    @Test
    fun `R13 redThreeSwap marca todos os voos dela (3 vermelho e reposicao) com o turnEventIndex informado`() {
        var id = 0L
        val own = RedThreeNotice(1, Side(0), Seat(0), listOf(c("3D")), atTurnStart = false, after = 1)
        val flights = TableAnimations.redThreeSwap(own, Seat(0), TableAnimations.Replacement.Revealed(listOf(c("QS"))), { ++id }, turnEventIndex = own.after - 1)
        flights.all { it.turnEventIndex == 0 } shouldBe true
        // Sem informar (como antes desta mudança): continua nulo.
        TableAnimations.redThreeSwap(own, Seat(0), TableAnimations.Replacement.None, { ++id }).all { it.turnEventIndex == null } shouldBe true
    }
}

class StockDealSharesTest {
    @org.junit.jupiter.api.Test
    fun `telas-app 3_8_1 R12 partes do monte somam o total e nunca passam de STOCK_DEAL_FLIGHTS voos`() {
        listOf(0, 1, 5, 6, 7, 38, 60).forEach { n ->
            val shares = TableAnimations.stockFlights(n)
            shares.sum() shouldBe n
            (shares.size <= TableAnimations.STOCK_DEAL_FLIGHTS) shouldBe true
            shares.all { it > 0 } shouldBe true
        }
    }
}
