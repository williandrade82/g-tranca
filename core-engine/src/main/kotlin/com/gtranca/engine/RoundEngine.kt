package com.gtranca.engine

import com.gtranca.engine.model.ActionError
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Guess
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RedThreeLaid
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.RuleError
import com.gtranca.engine.model.RuleResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideTable
import com.gtranca.engine.model.DEAL_GUESS_FIXED_START
import com.gtranca.engine.model.dealGuessHandRange
import com.gtranca.engine.model.dealGuessHandTarget
import com.gtranca.engine.model.dealGuessMortoRange
import com.gtranca.engine.model.dealGuessMortoTarget

/**
 * Máquina de estados da partida (§4.3, §5, §6.5, §8–§11). Funções puras sobre [RoundState].
 *
 * [validate], [apply] e [legalActions] compartilham a mesma lógica ([step]): uma ação é válida
 * se e somente se [step] produz um novo estado.
 *
 * Efeitos automáticos (não são ações):
 * - §3.5 / §6.5 início da vez (antes da compra): os 3 vermelhos da mão do assento (distribuição ou morto indireto) vão
 *   para a mesa do lado e são repostos do monte, em cadeia ([beginTurn]); nada é trocado na distribuição nem fora da vez;
 * - §6.5 / §9.4 3 vermelho que entra na mão durante a vez (compra, morto direto, reposição) vai para a mesa do lado e é
 *   reposto do monte, em cadeia, na hora;
 * - §10.1 monte vazio quando é preciso comprar (compra ou reposição): o primeiro morto disponível
 *   (menor índice) vira monte; sem monte nem morto, a reposição de 3 vermelho não acontece;
 * - §9.2 / §9.3 ficar sem cartas com o lado sem morto e morto disponível: o jogador pega o primeiro
 *   morto disponível. No morto indireto (descarte da última carta) o morto vai para a mão já no
 *   descarte, mas a vez passa: o jogador só joga com ele na sua próxima vez;
 * - §11 ficar sem cartas com o lado já tendo morto e ao menos uma canastra: batida;
 * - §8 / §11.2 se, após a compra, o jogador ficou com 1 carta (3 vermelho sem reposição) e não
 *   pode bater descartando-a, a partida termina sem vencedor;
 * - §10.2 / §11.2 no início da vez (depois da troca dos 3 vermelhos), se o jogador não pode comprar (monte vazio, nenhum morto
 *   disponível) nem pegar o lixo, a partida termina sem vencedor.
 */
object RoundEngine {

    /** Valida [action] do [seat] no [state], devolvendo o motivo da recusa. */
    fun validate(state: RoundState, seat: Seat, action: Action, rules: RuleSet = RuleSet.DEFAULT): RuleResult<Unit> =
        when (val result = step(state, seat, action, rules)) {
            is RuleResult.Ok -> RuleResult.Ok(Unit)
            is RuleResult.Failure -> result
        }

    /** Aplica [action]. Lança [IllegalArgumentException] se ela for inválida (ver [validate]). */
    fun apply(state: RoundState, seat: Seat, action: Action, rules: RuleSet = RuleSet.DEFAULT): RoundState =
        step(state, seat, action, rules).getOrThrow()

    /**
     * Ações válidas do [seat], **completas a menos de cartas idênticas**: toda ação aceita por [validate]
     * está na lista, ou está uma equivalente que difere só pela cópia do baralho de alguma carta
     * (mesmo valor e naipe). Cada classe aparece uma vez, com cartas representativas.
     *
     * Inclui, conforme a fase: [Action.DrawFromStock], [Action.DeclineDraw] (§10.2), todos os planos de
     * [Action.TakeDiscardPile] (§5.1); todos os [Action.CreateMeld] e [Action.AddToMeld] (de qualquer
     * tamanho) e todos os [Action.Discard]. Ver [LegalActions] para a enumeração.
     */
    fun legalActions(state: RoundState, seat: Seat, rules: RuleSet = RuleSet.DEFAULT): List<Action> =
        LegalActions.generate(state, seat, rules)

    /** Núcleo único de validação e transição. */
    internal fun step(state: RoundState, seat: Seat, action: Action, rules: RuleSet): RuleResult<RoundState> {
        if (state.phase == Phase.FINISHED) return fail(ActionError.ROUND_FINISHED)
        if (seat != state.currentSeat) return fail(ActionError.NOT_YOUR_TURN)
        val isGuessPhase = state.phase == Phase.DEAL_GUESS_HAND || state.phase == Phase.DEAL_GUESS_MORTO
        // §3.6 só se joga GuessDealRange nas fases de palpite, e só se joga outra coisa fora delas: o palpite
        // pendente precisa ser resolvido antes de comprar, baixar ou descartar.
        if (isGuessPhase != (action is Action.GuessDealRange)) return fail(ActionError.NOT_GUESS_PHASE)
        val result = when (action) {
            Action.DrawFromStock -> drawFromStock(state, seat, rules)
            Action.DeclineDraw -> declineDraw(state, rules)
            is Action.TakeDiscardPile -> takeDiscardPile(state, seat, action.plan, rules)
            is Action.CreateMeld -> meldFromHand(state, seat, action.cards, rules) { it.createMeld(action.cards, rules) }
            is Action.AddToMeld ->
                meldFromHand(state, seat, action.cards, rules) { it.addToMeld(action.meldId, action.cards, rules) }
            is Action.Discard -> discard(state, seat, action.card, rules)
            is Action.GuessDealRange -> guessDealRange(state, seat, action.start, action.end, rules)
            Action.BurnOpeningAttempt -> burnOpeningAttempt(state, seat, rules)
        }
        return result
    }

    // ---------- ações ----------

    /** §4.3 etapa 1; §10.1 morto vira monte; §6.5 3 vermelho comprado. */
    private fun drawFromStock(state: RoundState, seat: Seat, rules: RuleSet): RuleResult<RoundState> {
        if (state.phase != Phase.AWAITING_DRAW) return fail(ActionError.ALREADY_DREW)
        val (afterDraw, card) = drawOne(state, rules)
        if (card == null) return fail(ActionError.STOCK_EXHAUSTED)
        val drawn = afterDraw.withHand(seat, afterDraw.handOf(seat) + card).copy(phase = Phase.PLAYING)
        val settled = settleRedThrees(drawn, seat, atTurnStart = false, rules)
        // §8 última carta sem reposição: só acontece se um 3 vermelho comprado ficou sem reposição
        // (a mão nunca começa a vez vazia). Sem poder bater descartando essa carta: fim sem vencedor (§11.2).
        if (settled.handOf(seat).size == 1 && !canGoOut(settled, seat, rules)) {
            return RuleResult.Ok(settled.finish(RoundResult.NoWinner))
        }
        return RuleResult.Ok(settled)
    }

    /** §10.2 recusar a compra com monte vazio e sem morto disponível: fim sem vencedor. */
    private fun declineDraw(state: RoundState, rules: RuleSet): RuleResult<RoundState> {
        if (state.phase != Phase.AWAITING_DRAW) return fail(ActionError.ALREADY_DREW)
        if (!cannotDraw(state, rules)) return fail(ActionError.DECLINE_NOT_ALLOWED)
        return RuleResult.Ok(state.finish(RoundResult.NoWinner))
    }

    /** §5.1 / §5.2 pegar o lixo levando o topo à mesa conforme o [plan]; §5.4 vale também com coringa no topo. */
    private fun takeDiscardPile(state: RoundState, seat: Seat, plan: DiscardPlan, rules: RuleSet): RuleResult<RoundState> {
        if (state.phase != Phase.AWAITING_DRAW) return fail(ActionError.ALREADY_DREW)
        val top = state.discardTop ?: return fail(ActionError.DISCARD_PILE_EMPTY) // §5.5
        if (top.isBlackThree) return fail(ActionError.DISCARD_PILE_LOCKED) // §5.3
        val hand = state.handOf(seat)
        val handCards = when (plan) {
            is DiscardPlan.NewMeld -> plan.handCards
            is DiscardPlan.AddToMeld -> plan.handCards
        }
        if (!hand.containsAll(handCards)) return fail(ActionError.CARD_NOT_IN_HAND)
        val side = state.mode.sideOf(seat)
        val table = state.tableOf(side)
        val newTable = when (plan) {
            is DiscardPlan.NewMeld -> {
                if (handCards.size < 2) return fail(ActionError.DISCARD_TOP_NEEDS_TWO_HAND_CARDS)
                table.createMeld(handCards + top, rules)
            }
            is DiscardPlan.AddToMeld -> {
                // §5.1 / §5.4 / §14.2 `discardPickupRequiresSingleOrigin`: acréscimo só sozinho, sem misturar com a mão.
                if (rules.discardPickupRequiresSingleOrigin && handCards.isNotEmpty()) {
                    return fail(ActionError.DISCARD_ADD_MUST_NOT_MIX_HAND)
                }
                table.addToMeld(plan.meldId, handCards + top, rules)
            }
        }
        val updatedTable = when (newTable) {
            is RuleResult.Failure -> return newTable
            is RuleResult.Ok -> newTable.value
        }
        val newHand = hand - handCards.toSet() + state.discardPile.dropLast(1) // §5.2
        // §6.7 guarda a pilha como estava antes de pegá-la, sempre (só é lida se a regra estiver ligada).
        val taken = resolveOpening(
            state.withHand(seat, newHand).withTable(side, updatedTable)
                .copy(discardPile = emptyList(), phase = Phase.PLAYING, openingDiscardPickup = state.discardPile),
            side,
            rules,
        )
        keepCardsError(taken, seat, rules)?.let { return fail(it) }
        return resolveEmptyHand(taken, seat, rules, direct = true)
    }

    /** §4.3 etapa 2: baixar conjunto novo ou acrescentar, com cartas da mão. */
    private inline fun meldFromHand(
        state: RoundState,
        seat: Seat,
        cards: List<Card>,
        rules: RuleSet,
        operation: (SideTable) -> RuleResult<SideTable>,
    ): RuleResult<RoundState> {
        if (state.phase != Phase.PLAYING) return fail(ActionError.MUST_DRAW_FIRST)
        val hand = state.handOf(seat)
        if (!hand.containsAll(cards)) return fail(ActionError.CARD_NOT_IN_HAND)
        val side = state.mode.sideOf(seat)
        val table = when (val result = operation(state.tableOf(side))) {
            is RuleResult.Failure -> return result
            is RuleResult.Ok -> result.value
        }
        val melded = resolveOpening(state.withHand(seat, hand - cards.toSet()).withTable(side, table), side, rules)
        keepCardsError(melded, seat, rules)?.let { return fail(it) }
        return resolveEmptyHand(melded, seat, rules, direct = true)
    }

    /**
     * §8 descarte; §9.3 morto indireto; §11 batida descartando a última carta; §6.7 trava só depois que o
     * lado já tentou baixar algo nesta jogada (achado de 19/12/2026): sem nenhum conjunto novo na mesa do
     * lado, descartar é sempre livre, mesmo com [RoundState.openingPending]. Enquanto [RoundState.openingPending]
     * for `true`, a mesa do lado é 0 (nada tentado ainda) ou está estruturalmente abaixo do valor exigido (tentativa
     * em andamento) — nunca igual ou acima, porque [resolveOpening] já teria zerado [RoundState.openingPending] —
     * então basta checar "tentou baixar algo" (`melded > 0`).
     */
    private fun discard(state: RoundState, seat: Seat, card: Card, rules: RuleSet): RuleResult<RoundState> {
        if (state.phase != Phase.PLAYING) return fail(ActionError.MUST_DRAW_FIRST)
        val hand = state.handOf(seat)
        if (card !in hand) return fail(ActionError.CARD_NOT_IN_HAND)
        if (card.isRedThree) return fail(ActionError.CANNOT_DISCARD_RED_THREE)
        if (rules.openWithMinCardsPastHalfScore) {
            val side = state.mode.sideOf(seat)
            if (state.openingPending[side.index]) {
                val melded = state.tableOf(side).melds.sumOf { it.meld.cards.size }
                if (melded > 0) return fail(ActionError.MUST_OPEN_OR_BURN_BEFORE_DISCARD)
            }
        }
        val discarded = state.withHand(seat, hand - card).copy(discardPile = state.discardPile + card)
        val resolved = when (val result = resolveEmptyHand(discarded, seat, rules, direct = false)) {
            is RuleResult.Failure -> return result
            is RuleResult.Ok -> result.value
        }
        if (resolved.phase == Phase.FINISHED) return RuleResult.Ok(resolved)
        return RuleResult.Ok(passTurn(resolved, seat, rules))
    }

    /**
     * §3.6 resolve o palpite da mão ([Phase.DEAL_GUESS_HAND]) ou do morto ([Phase.DEAL_GUESS_MORTO]). Desde o
     * ajuste de 14/11/2026 (toque único), o motor só aceita o formato fixo de [com.gtranca.engine.model.dealGuessAction]:
     * `start == `[DEAL_GUESS_FIXED_START]` (1) e `end - start` (o número escolhido) dentro da faixa fixa do papel/
     * modo ([dealGuessHandRange] / [dealGuessMortoRange]) — qualquer outro par é recusado, mesmo que estivesse
     * dentro do baralho inteiro de antes. O palpite da mão passa a vez para quem palpita o morto; o do morto
     * resolve, e então começa de verdade a vez do [RoundState.firstSeat] ([beginTurn], §3.5) — nenhuma carta
     * troca de lugar neste passo.
     */
    private fun guessDealRange(state: RoundState, seat: Seat, start: Int, end: Int, rules: RuleSet): RuleResult<RoundState> {
        val guess = state.dealGuess ?: return fail(ActionError.NOT_GUESS_PHASE)
        val range = when (state.phase) {
            Phase.DEAL_GUESS_HAND -> dealGuessHandRange(state.mode)
            Phase.DEAL_GUESS_MORTO -> {
                guess.hand ?: return fail(ActionError.NOT_GUESS_PHASE)
                dealGuessMortoRange()
            }
            else -> return fail(ActionError.NOT_GUESS_PHASE)
        }
        if (start != DEAL_GUESS_FIXED_START) return fail(ActionError.GUESS_RANGE_OUT_OF_BOUNDS)
        val number = end - start
        if (number !in range) return fail(ActionError.GUESS_RANGE_OUT_OF_BOUNDS)
        return when (state.phase) {
            Phase.DEAL_GUESS_HAND -> {
                val target = dealGuessHandTarget(state.mode, rules)
                val resolved = Guess(start, end, number == target)
                RuleResult.Ok(
                    state.copy(
                        dealGuess = guess.copy(hand = resolved),
                        phase = Phase.DEAL_GUESS_MORTO,
                        currentSeat = guess.mortoDealerSeat,
                    ),
                )
            }
            Phase.DEAL_GUESS_MORTO -> {
                val target = dealGuessMortoTarget(rules)
                val resolved = Guess(start, end, number == target)
                val guessResolved = guess.copy(morto = resolved)
                // §3.6 só agora, com os dois palpites resolvidos, a distribuição de verdade acontece
                val distributed = distributeAfterDealGuess(state, guessResolved, rules)
                val afterGuess = distributed.copy(
                    dealGuess = guessResolved,
                    phase = Phase.AWAITING_DRAW,
                    currentSeat = state.firstSeat,
                )
                RuleResult.Ok(beginTurn(afterGuess, state.firstSeat, rules))
            }
        }
    }

    /**
     * §6.7 / §14.2 `openWithMinCardsPastHalfScore`: desiste da tentativa de abertura em andamento do lado do [seat].
     * Desfaz os conjuntos novos baixados nesta tentativa (voltam à mão) e, se a etapa 1 desta jogada foi pegar o
     * lixo ([RoundState.openingDiscardPickup] não nulo), devolve a pilha exatamente como estava antes (a jogada
     * volta a [Phase.AWAITING_DRAW]); se foi comprar do monte, só desfaz os conjuntos (a jogada continua em
     * [Phase.PLAYING], a compra já feita não volta). Soma [RuleSet.openingMinCardsBurnStep] ao valor exigido do
     * lado nesta partida e marca [RoundState.openingBurnedThisTurn] (informativo; a partir de 19/12/2026 o gate do
     * descarte não depende mais dele, só de a mesa do lado estar vazia). Só é legal havendo algo pra desfazer: sem
     * nenhum conjunto novo baixado nesta jogada, "queimar" não se aplica (ver [discard]).
     */
    private fun burnOpeningAttempt(state: RoundState, seat: Seat, rules: RuleSet): RuleResult<RoundState> {
        if (!rules.openWithMinCardsPastHalfScore) return fail(ActionError.BURN_NOT_ALLOWED)
        if (state.phase != Phase.PLAYING) return fail(ActionError.BURN_NOT_ALLOWED)
        val side = state.mode.sideOf(seat)
        if (!state.openingPending[side.index]) return fail(ActionError.BURN_NOT_ALLOWED)
        val table = state.tableOf(side)
        val meldedThisTurn = table.allCards()
        if (meldedThisTurn.isEmpty()) return fail(ActionError.BURN_NOT_ALLOWED)
        val pickup = state.openingDiscardPickup
        val restoredHand = state.handOf(seat) + meldedThisTurn
        val newHand = if (pickup != null) restoredHand - pickup else restoredHand
        val newDiscardPile = pickup ?: state.discardPile
        val newPhase = if (pickup != null) Phase.AWAITING_DRAW else state.phase
        val burned = state
            .withHand(seat, newHand)
            .withTable(side, SideTable())
            .copy(
                discardPile = newDiscardPile,
                openingMinCards = state.openingMinCards.replaceAt(side.index, state.openingMinCards[side.index] + rules.openingMinCardsBurnStep),
                openingBurnedThisTurn = true,
                openingDiscardPickup = null,
                phase = newPhase,
            )
        return RuleResult.Ok(burned)
    }

    /**
     * §6.7 / §14.2 `openWithMinCardsPastHalfScore`: depois de baixar/acrescentar ou pegar o lixo, se o [side] ainda
     * não abriu esta partida e a soma das cartas na sua mesa já atingiu o valor exigido, marca a partida como aberta
     * para o lado (dali em diante joga normal, inclusive podendo acrescentar).
     */
    private fun resolveOpening(state: RoundState, side: Side, rules: RuleSet): RoundState {
        if (!rules.openWithMinCardsPastHalfScore || !state.openingPending[side.index]) return state
        val melded = state.tableOf(side).melds.sumOf { it.meld.cards.size }
        if (melded < state.openingMinCards[side.index]) return state
        return state.copy(openingPending = state.openingPending.replaceAt(side.index, false))
    }

    // ---------- efeitos automáticos ----------

    /**
     * §8 / §9 / §11 se a mão do [seat] ficou vazia: morto (lado sem morto e morto disponível, §9.2/§9.3), batida (lado
     * com canastra que já pegou o morto ou que não tem mais morto disponível, §9.5/§11.1) ou jogada inválida.
     */
    private fun resolveEmptyHand(state: RoundState, seat: Seat, rules: RuleSet, direct: Boolean): RuleResult<RoundState> {
        if (state.handOf(seat).isNotEmpty()) return RuleResult.Ok(state)
        val side = state.mode.sideOf(seat)
        if (state.hasTakenMorto(side)) {
            return if (canGoOut(state, seat, rules)) {
                RuleResult.Ok(state.finish(RoundResult.GoOut(side, seat))) // §11.1
            } else {
                fail(ActionError.NO_CANASTA_TO_GO_OUT)
            }
        }
        val index = state.firstAvailableMorto()
        if (index == null) {
            // §9.5 sem morto disponível o lado pode bater sem ter pego o morto, se tiver canastra; sem ela, não fica sem cartas.
            return if (canGoOut(state, seat, rules)) {
                RuleResult.Ok(state.finish(RoundResult.GoOut(side, seat)))
            } else {
                fail(ActionError.NO_MORTO_AVAILABLE)
            }
        }
        val withMorto = state
            .withHand(seat, state.mortos[index])
            .copy(
                mortos = state.mortos.replaceAt(index, emptyList()),
                mortoStatus = state.mortoStatus.replaceAt(index, MortoStatus.Taken(side, seat)),
            )
        // §9.4 morto direto: os 3 vermelhos do morto são trocados na hora; morto indireto (descarte da última carta): ficam
        // na mão e só são trocados no início da próxima vez (beginTurn). O assento fica marcado, qualquer que seja o morto.
        if (direct) return RuleResult.Ok(settleRedThrees(withMorto, seat, atTurnStart = false, rules))
        return RuleResult.Ok(withMorto.copy(unsettledMortoSeats = withMorto.unsettledMortoSeats + seat))
    }

    /**
     * §8 manter cartas para descartar: depois de baixar, acrescentar ou pegar o lixo, sobrar exatamente
     * 1 carta só é válido se ficar sem cartas for permitido (morto ou batida); senão, devem sobrar 2.
     */
    private fun keepCardsError(state: RoundState, seat: Seat, rules: RuleSet): ActionError? =
        if (state.handOf(seat).size == 1 && !canEmptyHand(state, seat, rules)) ActionError.MUST_KEEP_CARD_TO_DISCARD else null

    /** §8 ficar sem cartas é permitido: resulta em pegar o morto (§9) ou em batida (§11.1, §9.5). */
    private fun canEmptyHand(state: RoundState, seat: Seat, rules: RuleSet): Boolean {
        val side = state.mode.sideOf(seat)
        return if (!state.hasTakenMorto(side) && state.firstAvailableMorto() != null) true else canGoOut(state, seat, rules)
    }

    /**
     * §11.1 o lado do [seat] tem ao menos uma canastra na mesa e já pegou o morto ou não tem mais morto disponível
     * (§9.5: sem morto disponível, bate-se sem ter pego o morto).
     */
    private fun canGoOut(state: RoundState, seat: Seat, rules: RuleSet): Boolean {
        val side = state.mode.sideOf(seat)
        val mortoResolved = state.hasTakenMorto(side) || state.firstAvailableMorto() == null
        return mortoResolved && state.tableOf(side).melds.any { it.meld.allowsGoOut(rules) }
    }

    /** §4.2 passa a vez; o início da vez do próximo jogador troca os 3 vermelhos da mão dele (§3.5, [beginTurn]). */
    private fun passTurn(state: RoundState, seat: Seat, rules: RuleSet): RoundState {
        val nextSeat = state.mode.nextSeat(seat)
        // §10 o monte acabou nesta jogada: o morto vira monte com o fim dela, antes da vez do próximo.
        val stocked = mortoToStockIfEmpty(state, rules)
        return beginTurn(stocked.copy(currentSeat = nextSeat, phase = Phase.AWAITING_DRAW), nextSeat, rules)
    }

    /**
     * §3.5 / §4.3 início da vez do [seat] (já é o [RoundState.currentSeat], em [Phase.AWAITING_DRAW]), **antes da compra**:
     * conta o início de vez ([RoundState.turnsBegun]), tira a marca de morto indireto do assento (§9.4) e baixa todos os
     * 3 vermelhos da mão, repostos na hora do monte em cadeia (§6.5, com §10 para monte vazio), com `atTurnStart = true`.
     * Só depois confere §10.2 / §11.2: se o assento não pode comprar (monte vazio, nenhum morto disponível) nem pegar o
     * lixo, a partida termina sem vencedor.
     */
    internal fun beginTurn(state: RoundState, seat: Seat, rules: RuleSet): RoundState {
        val begun = state.copy(
            turnsBegun = state.turnsBegun + 1,
            unsettledMortoSeats = state.unsettledMortoSeats - seat,
            // §6.7 reseta o rastreamento da jogada anterior: cada jogada começa sem pegar o lixo e sem ter queimado.
            openingDiscardPickup = null,
            openingBurnedThisTurn = false,
        )
        // §10 monte esvaziado pelas reposições do início da vez: o morto vira monte antes da compra.
        val next = mortoToStockIfEmpty(settleRedThrees(begun, seat, atTurnStart = true, rules), rules)
        if (cannotDraw(next, rules) && !LegalActions.canTakeDiscardPile(next, seat, rules)) {
            return next.finish(RoundResult.NoWinner)
        }
        return next
    }

    /**
     * §6.5 baixa cada 3 vermelho da mão do [seat] e repõe do monte, em cadeia. Cada 3 vermelho baixado entra
     * no registro público [RoundState.redThreeLog] (§3.5 / §6.5) com o [seat] e `atTurnStart` conforme o momento.
     */
    private fun settleRedThrees(state: RoundState, seat: Seat, atTurnStart: Boolean, rules: RuleSet): RoundState {
        var current = state
        val side = current.mode.sideOf(seat)
        val replacements = mutableSetOf<Card>()
        while (true) {
            val redThree = current.handOf(seat).firstOrNull { it.isRedThree } ?: return current
            current = current
                .withHand(seat, current.handOf(seat) - redThree)
                .copy(
                    redThrees = current.redThrees.replaceAt(side.index, current.redThreesOf(side) + redThree),
                    redThreeLog = current.redThreeLog + RedThreeLaid(seat, redThree, atTurnStart = atTurnStart, chained = redThree in replacements),
                )
            val (afterDraw, replacement) = drawOne(current, rules)
            if (replacement != null) replacements += replacement
            current = if (replacement == null) afterDraw else afterDraw.withHand(seat, afterDraw.handOf(seat) + replacement)
        }
    }

    /**
     * Tira a carta do topo do monte; §10.1 com monte vazio, o primeiro morto disponível vira monte (só se o perfil
     * permitir, `mortoBecomesStock`, §14.2).
     */
    private fun drawOne(state: RoundState, rules: RuleSet): Pair<RoundState, Card?> {
        var current = state
        if (current.stock.isEmpty() && rules.mortoBecomesStock) {
            val index = current.firstAvailableMorto() ?: return current to null
            current = current.copy(
                stock = current.mortos[index],
                mortos = current.mortos.replaceAt(index, emptyList()),
                mortoStatus = current.mortoStatus.replaceAt(index, MortoStatus.BecameStock),
            )
        }
        if (current.stock.isEmpty()) return current to null
        return current.copy(stock = current.stock.drop(1)) to current.stock.first()
    }

    /** §10 com o monte vazio e `mortoBecomesStock`, o primeiro morto disponível vira o novo monte (senão, nada muda). */
    private fun mortoToStockIfEmpty(state: RoundState, rules: RuleSet): RoundState {
        if (state.stock.isNotEmpty() || !rules.mortoBecomesStock) return state
        val index = state.firstAvailableMorto() ?: return state
        return state.copy(
            stock = state.mortos[index],
            mortos = state.mortos.replaceAt(index, emptyList()),
            mortoStatus = state.mortoStatus.replaceAt(index, MortoStatus.BecameStock),
        )
    }

    /** §10.2 não há como comprar: monte vazio e nenhum morto que possa virar monte (`mortoBecomesStock`, §14.2). */
    private fun cannotDraw(state: RoundState, rules: RuleSet): Boolean =
        state.stock.isEmpty() && (!rules.mortoBecomesStock || state.firstAvailableMorto() == null)

    // ---------- utilitários ----------

    private fun fail(error: RuleError): RuleResult<Nothing> = RuleResult.Failure(error)

    private fun RoundState.finish(result: RoundResult): RoundState = copy(phase = Phase.FINISHED, result = result)

    private fun RoundState.withHand(seat: Seat, hand: List<Card>): RoundState =
        copy(hands = hands.replaceAt(seat.index, hand))

    private fun RoundState.withTable(side: Side, table: SideTable): RoundState =
        copy(tables = tables.replaceAt(side.index, table))

    private fun <T> List<T>.replaceAt(index: Int, value: T): List<T> = mapIndexed { i, old -> if (i == index) value else old }
}
