package com.gtranca.engine

import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Meld
import com.gtranca.engine.model.MeldKind
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.RuleResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Suit
import com.gtranca.engine.model.dealGuessAction
import com.gtranca.engine.model.dealGuessHandRange
import com.gtranca.engine.model.dealGuessMortoRange

/**
 * Enumeração COMPLETA, a menos de cartas idênticas, das ações válidas (ver [RoundEngine.legalActions]).
 *
 * As cartas da mão são agrupadas em classes de equivalência (valor + naipe; as duas cópias do baralho
 * são intercambiáveis para todas as regras). Para cada classe de jogada, os candidatos são gerados de
 * forma estrutural, sem percorrer subconjuntos da mão:
 * - grupo: quantas naturais de cada naipe daquele número (0..cópias na mão) + coringa opcional;
 * - sequência: faixa de valores (4..Ás) de um naipe, com no máximo um buraco preenchido por coringa,
 *   ou sem buraco e com coringa opcional (coringa solto ou sem posição, §6.3);
 * - acréscimo/plano de lixo: idem, com o resultado contendo o conjunto existente (e o topo do lixo);
 * - coringa no topo do lixo (§5.4): ele ocupa a vaga do coringa, e a mão entra só com naturais.
 * Cada candidato é então conferido por [RoundEngine.step]; só os aceitos são devolvidos.
 *
 * §3.6 nas fases de palpite da distribuição certeira ([Phase.DEAL_GUESS_HAND] / [Phase.DEAL_GUESS_MORTO]), a única
 * classe de ação é [Action.GuessDealRange]: como o resultado (acerto ou erro) só depende do **número escolhido**
 * (`end - start`, com `start` sempre 1, toque único desde 14/11/2026), a equivalência de classe aqui é "mesmo
 * número" (em vez de "mesma cópia do baralho"), representada por um candidato [dealGuessAction] por número
 * possível na faixa fixa do papel/modo ([dealGuessHandRange] / [dealGuessMortoRange]).
 */
internal object LegalActions {

    private val SEQUENCE_RANKS: List<Rank> = Rank.entries.filter { it >= Rank.FOUR }

    fun generate(state: RoundState, seat: Seat, rules: RuleSet): List<Action> {
        if (state.phase == Phase.FINISHED || seat != state.currentSeat) return emptyList()
        val candidates: Sequence<Action> = when (state.phase) {
            Phase.DEAL_GUESS_HAND -> dealGuessCandidates(dealGuessHandRange(state.mode))
            Phase.DEAL_GUESS_MORTO -> dealGuessCandidates(dealGuessMortoRange())
            Phase.AWAITING_DRAW ->
                sequenceOf(Action.DrawFromStock, Action.DeclineDraw) + discardPileCandidates(state, seat)
            Phase.PLAYING ->
                createCandidates(state, seat) + addCandidates(state, seat) + discardCandidates(state, seat) +
                    sequenceOf(Action.BurnOpeningAttempt) // §6.7, filtrado pela checagem abaixo
            Phase.FINISHED -> emptySequence()
        }
        val fast = FastCheck(state, seat, rules)
        return candidates.distinct().filter { fast.isValid(it) }.toList()
    }

    /**
     * Mesma lista de [generate], validando cada candidato por [RoundEngine.step] (montando o estado seguinte). Mais lenta;
     * mantida como referência para o teste de equivalência do atalho [FastCheck].
     */
    fun generateReference(state: RoundState, seat: Seat, rules: RuleSet): List<Action> {
        if (state.phase == Phase.FINISHED || seat != state.currentSeat) return emptyList()
        val candidates: Sequence<Action> = when (state.phase) {
            Phase.DEAL_GUESS_HAND -> dealGuessCandidates(dealGuessHandRange(state.mode))
            Phase.DEAL_GUESS_MORTO -> dealGuessCandidates(dealGuessMortoRange())
            Phase.AWAITING_DRAW ->
                sequenceOf(Action.DrawFromStock, Action.DeclineDraw) + discardPileCandidates(state, seat)
            Phase.PLAYING ->
                createCandidates(state, seat) + addCandidates(state, seat) + discardCandidates(state, seat) +
                    sequenceOf(Action.BurnOpeningAttempt) // §6.7, filtrado pela checagem abaixo
            Phase.FINISHED -> emptySequence()
        }
        return candidates.distinct().filter { isValid(state, seat, it, rules) }.toList()
    }

    /** §3.6 um [dealGuessAction] por número possível na faixa fixa do papel/modo; ver KDoc da classe. */
    private fun dealGuessCandidates(range: IntRange): Sequence<Action> =
        range.asSequence().map { number -> dealGuessAction(number) }

    /**
     * Validação rápida dos candidatos de baixar, acrescentar e pegar o lixo, com o mesmo resultado de [RoundEngine.step]
     * sem montar o estado seguinte. Os candidatos já vêm da mão do [seat] e da fase certa (ver os geradores), então
     * sobram só: o conjunto ser válido na mesa (§6) e a regra de manter carta para descartar / ficar sem cartas
     * (§8, §9, §11.1, §9.5). As demais ações (comprar, recusar, descartar) passam pelo [RoundEngine.step].
     */
    private class FastCheck(private val state: RoundState, private val seat: Seat, private val rules: RuleSet) {
        private val side = state.mode.sideOf(seat)
        private val table = state.tableOf(side)
        private val handSize = state.handOf(seat).size
        private val tookMorto = state.hasTakenMorto(side)
        private val mortoAvailable = state.firstAvailableMorto() != null

        fun isValid(action: Action): Boolean {
            val (result, leftInHand) = when (action) {
                is Action.CreateMeld -> table.createMeld(action.cards, rules) to handSize - action.cards.size
                is Action.AddToMeld -> table.addToMeld(action.meldId, action.cards, rules) to handSize - action.cards.size
                is Action.TakeDiscardPile -> {
                    val top = state.discardTop ?: return false
                    val rest = state.discardPile.size - 1
                    when (val plan = action.plan) {
                        is DiscardPlan.NewMeld -> table.createMeld(plan.handCards + top, rules) to handSize - plan.handCards.size + rest
                        is DiscardPlan.AddToMeld -> {
                            // §5.1 / §5.4 / §14.2 `discardPickupRequiresSingleOrigin`: mesma checagem de RoundEngine.takeDiscardPile.
                            if (rules.discardPickupRequiresSingleOrigin && plan.handCards.isNotEmpty()) return false
                            table.addToMeld(plan.meldId, plan.handCards + top, rules) to handSize - plan.handCards.size + rest
                        }
                    }
                }
                else -> return isValid(state, seat, action, rules)
            }
            val newTable = (result as? RuleResult.Ok)?.value ?: return false
            if (leftInHand >= 2) return true
            // §8/§9/§11.1/§9.5 ficar com 1 ou 0 cartas: só se isso levar ao morto ou à batida.
            if (!tookMorto && mortoAvailable) return true
            // §11.1 / §14.2 confere a mesa resultante: um coringa pode sujar a única canastra limpa.
            val hasCanasta = newTable.melds.any { it.meld.allowsGoOut(rules) }
            return (tookMorto || !mortoAvailable) && hasCanasta
        }
    }

    /** §10.2 existe algum plano válido para pegar o lixo (verificação exata). */
    fun canTakeDiscardPile(state: RoundState, seat: Seat, rules: RuleSet): Boolean =
        discardPileCandidates(state, seat).any { isValid(state, seat, it, rules) }

    private fun isValid(state: RoundState, seat: Seat, action: Action, rules: RuleSet): Boolean =
        RoundEngine.step(state, seat, action, rules) is RuleResult.Ok

    // ---------- índice da mão ----------

    /** Mão agrupada por classe (valor + naipe); coringas por naipe. */
    private class HandIndex(hand: List<Card>) {
        private val byClass: Map<Pair<Rank, Suit>, List<Card>> =
            hand.filter { !it.isWild }.groupBy { it.rank to it.suit }

        /** Opções de coringa: nenhum, ou um representante de cada naipe de coringa presente. */
        val wildOptions: List<Card?> = listOf<Card?>(null) + hand.filter { it.isWild }.distinctBy { it.suit }

        val realWilds: List<Card> = wildOptions.filterNotNull()

        fun natural(rank: Rank, suit: Suit): Card? = byClass[rank to suit]?.first()

        /** Todas as escolhas de naturais do número [rank] (por naipe, 0..cópias), inclusive a vazia. */
        fun groupChoices(rank: Rank): List<List<Card>> =
            Suit.entries.fold(listOf(emptyList())) { acc, suit ->
                val copies = byClass[rank to suit].orEmpty()
                acc.flatMap { partial -> (0..copies.size).map { n -> partial + copies.take(n) } }
            }

        fun naturalRanks(): Set<Rank> = byClass.keys.map { it.first }.toSet()

        /** Valores naturais presentes de cada naipe, como máscara de bits (bit = `Rank.ordinal`). */
        private val suitMasks: IntArray = IntArray(Suit.entries.size).also { masks ->
            byClass.keys.forEach { (rank, suit) -> masks[suit.ordinal] = masks[suit.ordinal] or (1 shl rank.ordinal) }
        }

        /** A mão tem todas as naturais de [mask] no [suit] (teste barato antes de montar listas). */
        fun covers(suit: Suit, mask: Int): Boolean = suitMasks[suit.ordinal] and mask == mask
    }

    // ---------- sequências: faixas com no máximo um buraco ----------

    /**
     * Faixas de valores (4..Ás) e buraco opcional. Para cada uma, devolve os valores naturais necessários
     * (a faixa sem o buraco) e se o coringa é obrigatório (há buraco).
     */
    private class SeqRange(val ranks: List<Rank>, val needsWild: Boolean) {
        val mask: Int = ranks.fold(0) { m, r -> m or (1 shl r.ordinal) }
        operator fun component1() = ranks
        operator fun component2() = needsWild
    }

    /** Todas as faixas, calculadas uma vez (a ordem é a da enumeração original: a lista de jogadas não muda). */
    private val RANGES: List<SeqRange> = buildList {
        for (low in SEQUENCE_RANKS.indices) {
            for (high in low until SEQUENCE_RANKS.size) {
                val range = SEQUENCE_RANKS.subList(low, high + 1).toList()
                add(SeqRange(range, false))
                for (gap in range.drop(1).dropLast(1)) add(SeqRange(range.filter { it != gap }, true))
            }
        }
    }

    private fun ranges(): Sequence<SeqRange> = RANGES.asSequence()

    /** Naturais do [suit] para os [ranks]; `null` se algum faltar na mão. */
    private fun HandIndex.naturalsFor(ranks: List<Rank>, suit: Suit): List<Card>? =
        ranks.map { natural(it, suit) ?: return null }

    /** Como [naturalsFor], mas descarta antes pela máscara ([extraMask] = valores que não vêm da mão). */
    private fun HandIndex.naturalsFor(range: SeqRange, suit: Suit, extraMask: Int = 0): List<Card>? {
        if (!covers(suit, range.mask and extraMask.inv())) return null
        return naturalsFor(range.ranks.filter { (1 shl it.ordinal) and extraMask == 0 }, suit)
    }

    private fun HandIndex.wildsFor(needsWild: Boolean): List<Card?> = if (needsWild) realWilds else wildOptions

    // ---------- pegar o lixo (§5.1) ----------

    private fun discardPileCandidates(state: RoundState, seat: Seat): Sequence<Action> = sequence {
        val top = state.discardTop ?: return@sequence
        if (top.rank.isThree) return@sequence
        val index = HandIndex(state.handOf(seat))
        if (top.isWild) {
            yieldAll(wildTopCandidates(state, seat, index))
            return@sequence
        }

        // conjunto novo: grupo do número do topo
        for (choice in index.groupChoices(top.rank)) {
            for (wild in index.wildOptions) {
                val handCards = choice + listOfNotNull(wild)
                if (handCards.size >= 2) yield(Action.TakeDiscardPile(DiscardPlan.NewMeld(handCards)))
            }
        }
        // conjunto novo: sequência do naipe do topo contendo o topo (natural)
        val topBit = 1 shl top.rank.ordinal
        for (range in RANGES) {
            if (range.mask and topBit == 0) continue
            val needsWild = range.needsWild
            val fromHand = index.naturalsFor(range, top.suit, topBit) ?: continue
            for (wild in index.wildsFor(needsWild)) {
                val handCards = fromHand + listOfNotNull(wild)
                if (handCards.size >= 2) yield(Action.TakeDiscardPile(DiscardPlan.NewMeld(handCards)))
            }
        }
        // acréscimo do topo (com ou sem cartas da mão) a conjunto do lado
        for (tableMeld in state.tableOf(state.mode.sideOf(seat)).melds) {
            for (handCards in additions(tableMeld.meld, index, extra = top)) {
                yield(Action.TakeDiscardPile(DiscardPlan.AddToMeld(tableMeld.id, handCards)))
            }
        }
    }

    /**
     * §5.4 coringa no topo: ele é o único coringa do conjunto (§6.3), então as cartas da mão são só
     * naturais. Conjunto novo com ≥2 naturais da mão (grupo ou sequência); acréscimo a conjunto sem coringa.
     */
    private fun wildTopCandidates(state: RoundState, seat: Seat, index: HandIndex): Sequence<Action> = sequence {
        for (rank in index.naturalRanks()) {
            if (rank.isThree) continue
            for (choice in index.groupChoices(rank)) {
                if (choice.size >= 2) yield(Action.TakeDiscardPile(DiscardPlan.NewMeld(choice)))
            }
        }
        for (suit in Suit.entries) {
            for (range in RANGES) {
                val naturals = index.naturalsFor(range, suit) ?: continue
                if (naturals.size >= 2) yield(Action.TakeDiscardPile(DiscardPlan.NewMeld(naturals)))
            }
        }
        for (tableMeld in state.tableOf(state.mode.sideOf(seat)).melds) {
            val meld = tableMeld.meld
            if (meld.hasWild) continue
            val handChoices: Sequence<List<Card>> = when (val kind = meld.kind) {
                is MeldKind.Group -> index.groupChoices(kind.rank).asSequence()
                is MeldKind.Sequence -> {
                    val existing = meld.cards.map { it.rank }.toSet()
                    val existingMask = existing.fold(0) { m, r -> m or (1 shl r.ordinal) }
                    ranges().mapNotNull { range ->
                        if (range.mask and existingMask == existingMask) index.naturalsFor(range, kind.suit, existingMask) else null
                    }
                }
            }
            for (handCards in handChoices) yield(Action.TakeDiscardPile(DiscardPlan.AddToMeld(tableMeld.id, handCards)))
        }
    }

    // ---------- jogada (§4.3 etapas 2 e 3) ----------

    private fun createCandidates(state: RoundState, seat: Seat): Sequence<Action> = sequence {
        val index = HandIndex(state.handOf(seat))
        for (rank in index.naturalRanks()) {
            if (rank.isWild || rank.isThree) continue
            for (choice in index.groupChoices(rank)) {
                for (wild in index.wildOptions) {
                    val cards = choice + listOfNotNull(wild)
                    if (cards.size >= 3) yield(Action.CreateMeld(cards))
                }
            }
        }
        for (suit in Suit.entries) {
            for (range in RANGES) {
                val needsWild = range.needsWild
                val naturals = index.naturalsFor(range, suit) ?: continue
                for (wild in index.wildsFor(needsWild)) {
                    val cards = naturals + listOfNotNull(wild)
                    if (cards.size >= 3) yield(Action.CreateMeld(cards))
                }
            }
        }
    }

    private fun addCandidates(state: RoundState, seat: Seat): Sequence<Action> = sequence {
        val index = HandIndex(state.handOf(seat))
        for (tableMeld in state.tableOf(state.mode.sideOf(seat)).melds) {
            for (cards in additions(tableMeld.meld, index, extra = null)) {
                if (cards.isNotEmpty()) yield(Action.AddToMeld(tableMeld.id, cards))
            }
        }
    }

    private fun discardCandidates(state: RoundState, seat: Seat): Sequence<Action> =
        state.handOf(seat).distinctBy { it.rank to it.suit }.asSequence().map { Action.Discard(it) }

    /**
     * Cartas da mão que podem ser acrescentadas a [meld], junto com [extra] (o topo do lixo) se houver.
     * Devolve só as cartas da mão (o [extra] é implícito).
     */
    private fun additions(meld: Meld, index: HandIndex, extra: Card?): Sequence<List<Card>> = sequence {
        when (val kind = meld.kind) {
            is MeldKind.Group -> {
                if (extra != null && extra.rank != kind.rank) return@sequence
                for (choice in index.groupChoices(kind.rank)) {
                    for (wild in index.wildOptions) yield(choice + listOfNotNull(wild))
                }
            }
            is MeldKind.Sequence -> {
                if (extra != null && extra.suit != kind.suit) return@sequence
                val existing = meld.cards.filterNot { it.isWild }.map { it.rank }.toSet()
                val existingMask = existing.fold(0) { m, r -> m or (1 shl r.ordinal) }
                val extraBit = extra?.let { 1 shl it.rank.ordinal } ?: 0
                for (range in RANGES) {
                    val needsWild = range.needsWild
                    if (range.mask and existingMask != existingMask) continue
                    if (extra != null && (range.mask and existingMask.inv()) and extraBit == 0) continue
                    val fromHand = index.naturalsFor(range, kind.suit, existingMask or extraBit) ?: continue
                    val wildChoices: List<Card?> = when {
                        meld.hasWild -> listOf(null) // o coringa do conjunto cobre o buraco ou corre
                        needsWild -> index.realWilds
                        else -> index.wildOptions
                    }
                    for (wild in wildChoices) yield(fromHand + listOfNotNull(wild))
                }
            }
        }
    }
}
