package com.gtranca.engine

import com.gtranca.engine.model.Card
import com.gtranca.engine.model.DealGuess
import com.gtranca.engine.model.DealStyle
import com.gtranca.engine.model.Deck
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Guess
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.SideTable
import com.gtranca.engine.model.dealGuessHandTarget
import com.gtranca.engine.model.dealGuessMortoTarget
import com.gtranca.engine.model.dealGuessSeats
import com.gtranca.engine.model.dealRecipients
import kotlin.random.Random

/**
 * Inicia uma partida: embaralha, repetindo o algoritmo uma quantidade sorteada de vezes ([Deck.shuffledRepeatedly],
 * §1; o resultado volta em [RoundState.shuffleCount]), sorteia o estilo de distribuição ([DealStyle], §3.1/§3.2,
 * resultado em [RoundState.dealStyle]), distribui as cartas (§3) e começa a vez do primeiro jogador (§3.5): os 3
 * vermelhos da mão dele são baixados e repostos antes da primeira compra. Os demais jogadores só trocam os seus
 * na sua vez. O primeiro jogador é [firstSeat] ou, se `null` (1ª partida do jogo, §4.1), sorteado com o mesmo
 * [random] — nessa ordem: embaralhar, sortear o estilo, depois sortear o primeiro jogador (se nulo).
 *
 * A mesma semente sempre produz o mesmo [RoundState].
 */
fun dealRound(
    mode: GameMode,
    random: Random,
    rules: RuleSet = RuleSet.DEFAULT,
    firstSeat: Seat? = null,
): RoundState {
    val (deck, shuffleCount) = Deck.shuffledRepeatedly(random, rules)
    val dealStyle = if (random.nextBoolean()) DealStyle.ONE_BY_ONE else DealStyle.THREE_BY_THREE
    val first = firstSeat ?: Seat(random.nextInt(mode.seatCount))
    return dealFromOrderedDeck(mode, deck, first, rules, dealStyle).copy(shuffleCount = shuffleCount)
}

/**
 * Distribui a partir de um baralho já ordenado, no estilo [dealStyle] (§3.1/§3.2): com `RuleSet.dealGuessBonusEnabled`
 * desligado, [distributeOrderedDeck] seguida de [RoundEngine.beginTurn] para [firstSeat] (§3.5: início da primeira
 * vez, antes da compra) — exatamente o fluxo de antes da regra do §3.6 existir.
 *
 * Ligado (§3.6, base): a distribuição de verdade **não acontece ainda**. O estado volta com [RoundState.hands] e
 * [RoundState.mortos] vazios (do tamanho certo), [RoundState.stock] com o baralho inteiro (ainda não distribuído),
 * [Phase.DEAL_GUESS_HAND] e [RoundState.currentSeat] no assento que palpita a mão ([dealGuessSeats]). A distribuição
 * de verdade só ocorre quando o palpite do morto resolve (ver `RoundEngine.guessDealRange` /
 * [distributeAfterDealGuess]), usando os dois números escolhidos para cortar o baralho (§3.6); só então
 * [RoundEngine.beginTurn] roda para o [firstSeat].
 */
internal fun dealFromOrderedDeck(
    mode: GameMode,
    deck: List<Card>,
    firstSeat: Seat,
    rules: RuleSet = RuleSet.DEFAULT,
    dealStyle: DealStyle = DealStyle.ONE_BY_ONE,
): RoundState {
    if (!rules.dealGuessBonusEnabled) {
        val dealt = distributeOrderedDeck(mode, deck, firstSeat, rules, dealStyle)
        return RoundEngine.beginTurn(dealt, firstSeat, rules)
    }
    requireValidDeck(deck, rules)
    mode.requireSeat(firstSeat)
    val (dealerSeat, mortoDealerSeat) = dealGuessSeats(mode, firstSeat)
    return RoundState(
        mode = mode,
        hands = List(mode.seatCount) { emptyList() },
        stock = deck,
        discardPile = emptyList(),
        mortos = List(rules.mortoCount) { emptyList() },
        redThrees = List(mode.sideCount) { emptyList() },
        tables = List(mode.sideCount) { SideTable() },
        firstSeat = firstSeat,
        currentSeat = dealerSeat,
        phase = Phase.DEAL_GUESS_HAND,
        turnsBegun = 0,
        dealGuess = DealGuess(dealerSeat, mortoDealerSeat),
        dealStyle = dealStyle,
    )
}

/** §1 valida o baralho recebido por [distributeOrderedDeck] / [dealFromOrderedDeck]: tamanho, sem repetição e sem coringa de fábrica. */
private fun requireValidDeck(deck: List<Card>, rules: RuleSet) {
    val size = Deck.size(rules) // §1 sem coringas, 96
    require(deck.size == size) { "Baralho deve ter $size cartas, tem ${deck.size}" }
    require(deck.toSet().size == size) { "Baralho com cartas repetidas" }
    require(rules.maxWildsPerMeld > 0 || deck.none { it.isWild }) { "Sem coringas (§1), o baralho não tem 2" }
}

/**
 * Distribuição pura a partir de um baralho já ordenado ([deck] índice 0 = primeira carta distribuída), no estilo
 * [dealStyle] (§3.1/§3.2). **Nada é trocado** (§3.5): os 3 vermelhos ficam na mão, o registro de 3 vermelhos
 * começa vazio e [RoundState.turnsBegun] vale 0.
 *
 * 1. §3.1 [RuleSet.cardsPerHand] cartas a cada jogador, no estilo sorteado, começando por [firstSeat]
 *    e seguindo o sentido anti-horário (§4.2).
 * 2. §3.2 os mortos, com as cartas seguintes distribuídas no mesmo estilo, alternando entre os dois mortos,
 *    até cada um ter [RuleSet.cardsPerMorto] cartas.
 * 3. §3.3 o restante forma o monte (60 no individual, 38 em duplas), na mesma ordem (índice 0 = topo).
 * 4. §3.4 lixo vazio.
 */
internal fun distributeOrderedDeck(
    mode: GameMode,
    deck: List<Card>,
    firstSeat: Seat,
    rules: RuleSet = RuleSet.DEFAULT,
    dealStyle: DealStyle = DealStyle.ONE_BY_ONE,
): RoundState {
    requireValidDeck(deck, rules)
    mode.requireSeat(firstSeat)

    val playOrder = mode.seatsInPlayOrder(firstSeat)
    val handCards = rules.cardsPerHand * mode.seatCount
    val hands = List(mode.seatCount) { mutableListOf<Card>() }
    val handRecipients = dealRecipients(dealStyle, mode.seatCount, handCards)
    deck.subList(0, handCards).forEachIndexed { i, card ->
        hands[playOrder[handRecipients[i]].index] += card
    }

    val mortoCards = rules.cardsPerMorto * rules.mortoCount
    val mortos = List(rules.mortoCount) { mutableListOf<Card>() }
    val mortoRecipients = dealRecipients(dealStyle, rules.mortoCount, mortoCards)
    deck.subList(handCards, handCards + mortoCards).forEachIndexed { i, card ->
        mortos[mortoRecipients[i]] += card
    }
    val stock = deck.subList(handCards + mortoCards, deck.size)

    return RoundState(
        mode = mode,
        hands = hands.map { it.toList() },
        stock = stock.toList(),
        discardPile = emptyList(),
        mortos = mortos.map { it.toList() },
        redThrees = List(mode.sideCount) { emptyList() },
        tables = List(mode.sideCount) { SideTable() },
        firstSeat = firstSeat,
        currentSeat = firstSeat,
        turnsBegun = 0,
        dealStyle = dealStyle,
    )
}

/**
 * §3.6 distribuição real de [state], a partir do baralho inteiro guardado em [RoundState.stock] (ver
 * [dealFromOrderedDeck]), usando os dois palpites já resolvidos em [guess] (`hand` e `morto`, não nulos): corta
 * o baralho pelas larguras escolhidas (`Guess.width`), com as correções do §3.6 que sempre preservam o resultado
 * final em [dealGuessHandTarget] cartas por mão e [dealGuessMortoTarget] cartas no total dos mortos.
 *
 * - **Mão** (`handN` = largura do palpite da mão): as primeiras `min(handN, handTarget)` cartas do baralho vão
 *   para a mão, no estilo [RoundState.dealStyle]; o cursor sempre avança por `handN` (erro pra mais **queima**
 *   o excedente: nunca chega à mão nem ao monte).
 * - **Morto** (`mortoN` = largura do palpite do morto, a partir de onde a mão parou): as próximas
 *   `min(mortoN, mortoTarget)` cartas vão para os mortos, alternando entre os dois; o cursor só avança por essa
 *   contagem (erro pra mais **não** é queimado: volta para o topo do monte restante).
 * - **Correções** (erro pra menos, em qualquer um dos dois papéis): tiram cartas do **fim** do monte restante,
 *   mão primeiro e depois morto, e completam exatamente as posições (e os destinatários) que a distribuição
 *   normal ocuparia a partir de onde cada papel parou.
 */
internal fun distributeAfterDealGuess(state: RoundState, guess: DealGuess, rules: RuleSet): RoundState {
    val mode = state.mode
    val handTarget = dealGuessHandTarget(mode, rules)
    val mortoTarget = dealGuessMortoTarget(rules)
    val handN = guess.hand!!.width
    val mortoN = guess.morto!!.width
    val deck = state.stock

    val handMainCount = minOf(handN, handTarget)
    val handMain = deck.subList(0, handMainCount)
    val cursorAfterHand = handN // sempre avança por handN (acerto, erro pra menos ou pra mais: no erro pra mais,
    // "queima" o excedente, que não vai nem pra mão nem pro monte)

    val mortoMainCount = minOf(mortoN, mortoTarget)
    val mortoMain = deck.subList(cursorAfterHand, cursorAfterHand + mortoMainCount)
    val cursorAfterMorto = cursorAfterHand + mortoMainCount // avança só pelo mortoMainCount: no erro pra mais do
    // morto, o excedente não é queimado, volta pro topo do monte restante

    var rawStock = deck.subList(cursorAfterMorto, deck.size)

    val handDeficit = handTarget - handMainCount
    val handPatch = if (handDeficit > 0) rawStock.takeLast(handDeficit) else emptyList()
    if (handDeficit > 0) rawStock = rawStock.dropLast(handDeficit)

    val mortoDeficit = mortoTarget - mortoMainCount
    val mortoPatch = if (mortoDeficit > 0) rawStock.takeLast(mortoDeficit) else emptyList()
    if (mortoDeficit > 0) rawStock = rawStock.dropLast(mortoDeficit)

    val finalStock = rawStock

    val playOrder = mode.seatsInPlayOrder(state.firstSeat)
    val handRecipients = dealRecipients(state.dealStyle, mode.seatCount, handTarget)
    val handCards = handMain + handPatch
    val hands = List(mode.seatCount) { mutableListOf<Card>() }
    handCards.forEachIndexed { i, card -> hands[playOrder[handRecipients[i]].index] += card }

    val mortoRecipients = dealRecipients(state.dealStyle, rules.mortoCount, mortoTarget)
    val mortoCards = mortoMain + mortoPatch
    val mortos = List(rules.mortoCount) { mutableListOf<Card>() }
    mortoCards.forEachIndexed { i, card -> mortos[mortoRecipients[i]] += card }

    return state.copy(
        hands = hands.map { it.toList() },
        mortos = mortos.map { it.toList() },
        stock = finalStock,
    )
}
