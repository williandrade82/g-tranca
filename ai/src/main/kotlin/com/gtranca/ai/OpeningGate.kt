package com.gtranca.ai

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.PlayerView
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Meld
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.RuleResult
import com.gtranca.engine.model.Suit

/**
 * §6.7 baixada mínima após metade da pontuação (`RuleSet.openWithMinCardsPastHalfScore`): utilitários
 * compartilhados entre [MediumBot] e [EasyBot] para nunca tentar uma abertura que a mão atual não tem como
 * fechar — sem essa checagem, o bot ficava preso num ciclo de baixar um conjunto que nunca fecha o valor
 * exigido e queimar a tentativa, pra sempre (a mão não muda e a escolha, determinística, repete o mesmo
 * conjunto). Achado de 19/12/2026 no [MediumBot] (gravação de tela); o [EasyBot] tinha a mesma falha
 * estrutural, mascarada por sua válvula de escape probabilística (`mistakeRate`/`PlayStyle.easyMeldSkip`,
 * achado do `rules-auditor` no mesmo dia) — uma distribuição geométrica sem teto garantido, não uma defesa.
 *
 * [openingLock] é o ponto de entrada: diz se a regra está em jogo para o lado da [PlayerView] nesta jogada e,
 * se estiver, qual combinação de [Action.CreateMeld] (cartas disjuntas entre si) fecha o que falta — vazia
 * quando a mão atual não permite completar, caso em que o chamador nunca deve tentar baixar.
 */

/** §6.7 valor padrão de [PlayerView.openingMinCards] (igual ao do motor) se a lista vier curta. */
internal const val OPENING_MIN_CARDS_FALLBACK = 7

/** §6.7 teto defensivo de candidatos em [findDisjointPlan] (mãos degeneradas com muitas classes de
 * conjunto possível não devem explodir a busca exaustiva). */
internal const val MAX_OPENING_CANDIDATES = 24

/** §6.2 valores de sequência (exclui o coringa e os 3), na ordem natural, para [candidateNewMelds]. */
internal val OPENING_SEQUENCE_RANKS: List<Rank> = Rank.entries.filterNot { it.isWild || it.isThree }

/**
 * §6.7 situação da trava de abertura do lado da [view], nesta jogada: `null` quando a regra não está em
 * jogo — desligada, lado já abriu a partida, ou o valor exigido já foi alcançado (não deveria acontecer: o
 * motor já teria liberado [PlayerView.openingPending] assim que a soma bastasse).
 *
 * @property alreadyMelded soma das cartas que o lado já baixou nesta tentativa (0 se ainda não tentou nada;
 *   §6.7, a mesa do lado é sempre 0 ou parcial enquanto a abertura está pendente).
 * @property feasibleMelds combinação de [Action.CreateMeld] de `legal`, com cartas disjuntas entre si, que
 *   fecha o que falta ([feasibleOpeningPlan]); vazio quando a mão atual não permite completar.
 */
internal data class OpeningLock(val alreadyMelded: Int, val feasibleMelds: Set<Action.CreateMeld>)

internal fun openingLock(view: PlayerView, legal: List<Action>): OpeningLock? {
    if (!view.rules.openWithMinCardsPastHalfScore) return null
    val sideIndex = view.side.index
    if (view.openingPending.getOrNull(sideIndex) != true) return null
    val alreadyMelded = view.tables.getOrNull(sideIndex)?.melds?.sumOf { it.meld.cards.size } ?: 0
    val required = (view.openingMinCards.getOrNull(sideIndex) ?: OPENING_MIN_CARDS_FALLBACK) - alreadyMelded
    if (required <= 0) return null
    val plan = feasibleOpeningPlan(legal.filterIsInstance<Action.CreateMeld>(), required) ?: emptySet()
    return OpeningLock(alreadyMelded, plan)
}

/**
 * §6.7 a maior combinação de [candidates] ([Action.CreateMeld], cartas disjuntas entre si — nenhuma carta
 * repetida entre dois conjuntos escolhidos) que soma pelo menos [target] cartas, ou `null` se nenhuma
 * combinação alcança (ver [findDisjointPlan]).
 */
internal fun feasibleOpeningPlan(candidates: List<Action.CreateMeld>, target: Int): Set<Action.CreateMeld>? =
    findDisjointPlan(candidates, target) { it.cards }?.toSet()

/**
 * §6.7 a maior combinação de [candidates] (cada uma identificada por [cardsOf], com cartas disjuntas entre
 * si — nenhuma carta repetida entre dois conjuntos escolhidos) que soma pelo menos [target] cartas, ou
 * `null` se nenhuma combinação alcança. Busca exaustiva com poda (corta um ramo assim que ele não pode mais
 * alcançar [target] com o que resta) e um teto defensivo de candidatos ([MAX_OPENING_CANDIDATES]) para mãos
 * degeneradas com muitas classes de conjunto possíveis — a mão de um jogador é pequena, então o espaço de
 * combinações reais também é. Para na primeira combinação que fecha (não busca a ótima: só importa existir
 * uma, e a ordem — da maior candidata pra menor — já tende a achar rápido).
 */
internal fun <T> findDisjointPlan(candidates: List<T>, target: Int, cardsOf: (T) -> List<Card>): List<T>? {
    if (target <= 0) return emptyList()
    val pruned = candidates.sortedByDescending { cardsOf(it).size }.take(MAX_OPENING_CANDIDATES)
    var found: List<T>? = null
    fun dfs(index: Int, used: Set<Card>, chosen: List<T>, sum: Int) {
        if (found != null || sum >= target) {
            if (found == null) found = chosen
            return
        }
        if (index == pruned.size) return
        var remainingMax = 0
        for (i in index until pruned.size) remainingMax += cardsOf(pruned[i]).size
        if (sum + remainingMax < target) return
        val candidate = pruned[index]
        val candidateCards = cardsOf(candidate)
        if (candidateCards.none { it in used }) {
            dfs(index + 1, used + candidateCards, chosen + candidate, sum + candidateCards.size)
            if (found != null) return
        }
        dfs(index + 1, used, chosen, sum)
    }
    dfs(0, emptySet(), emptyList(), 0)
    return found
}

/**
 * §6.7 conjuntos novos (grupo ou sequência) que [cards] permitiria formar, úteis só para estimar se dá para
 * completar a abertura depois de pegar o lixo ([canOpenAfterTake], já que nesse momento ainda não há
 * [Action.CreateMeld] em `legal`, só em [com.gtranca.engine.model.Phase.PLAYING]) — não é uma lista
 * exaustiva de toda jogada possível (não tenta, por exemplo, todo subconjunto de naturais do mesmo valor; só
 * o grupo inteiro e sem a 1ª carta, com e sem coringa), mas cada candidata é validada de verdade por
 * [Meld.create], então nunca superestima o que [cards] alcança — só pode subestimar (ficar mais cauteloso
 * que o necessário).
 */
internal fun candidateNewMelds(cards: List<Card>, rules: RuleSet): List<List<Card>> {
    val result = mutableListOf<List<Card>>()
    fun tryAdd(candidate: List<Card>) {
        if (candidate.size >= rules.minMeldSize && Meld.create(candidate, rules) is RuleResult.Ok) result += candidate
    }
    val wilds = cards.filter { it.isWild }
    for (naturals in cards.filter { !it.isWild && !it.rank.isThree }.groupBy { it.rank }.values) {
        tryAdd(naturals)
        if (naturals.size > 1) tryAdd(naturals.drop(1))
        if (wilds.isNotEmpty()) {
            tryAdd(naturals + wilds.take(1))
            if (naturals.size > 1) tryAdd(naturals.drop(1) + wilds.take(1))
        }
    }
    for (suit in Suit.entries) {
        val bySuitRank = cards.filter { it.suit == suit && !it.isWild && !it.rank.isThree }.groupBy { it.rank }
        for (lowIndex in OPENING_SEQUENCE_RANKS.indices) {
            for (highIndex in lowIndex until OPENING_SEQUENCE_RANKS.size) {
                val window = OPENING_SEQUENCE_RANKS.subList(lowIndex, highIndex + 1)
                if (window.size < rules.minMeldSize) continue
                val exact = window.map { bySuitRank[it]?.firstOrNull() }
                if (exact.all { it != null }) tryAdd(exact.filterNotNull())
                if (wilds.isEmpty()) continue
                for (gapIndex in 1 until window.size - 1) {
                    val withoutGap = window.filterIndexed { i, _ -> i != gapIndex }
                    val naturals = withoutGap.map { bySuitRank[it]?.firstOrNull() }
                    if (naturals.all { it != null }) tryAdd(naturals.filterNotNull() + wilds.take(1))
                }
            }
        }
    }
    return result
}

/** §6.7 valor exigido para abrir, só enquanto a trava se aplica nesta compra (a mesa do lado é sempre vazia
 * em [com.gtranca.engine.model.Phase.AWAITING_DRAW] enquanto pendente: ou ainda não tentou, ou já teria
 * completado ou queimado na jogada anterior); `null` fora da trava (regra desligada, lado já abriu, ou sem
 * exigência pendente). */
internal fun openingRequiredAtDraw(view: PlayerView): Int? {
    if (!view.rules.openWithMinCardsPastHalfScore) return null
    val sideIndex = view.side.index
    if (view.openingPending.getOrNull(sideIndex) != true) return null
    return view.openingMinCards.getOrNull(sideIndex) ?: OPENING_MIN_CARDS_FALLBACK
}

/**
 * §6.7 pegando o lixo com [plan], dá para completar a abertura ([required])? O conjunto criado na hora
 * (cartas do [plan] mais o topo, §5.1) pode já bastar sozinho; senão, soma ao que ainda é alcançável na mão
 * resultante (a mão menos as cartas do plano, mais as cartas do lixo abaixo do topo que vêm junto, §5.2 —
 * elas também podem virar conjuntos novos separados). Sempre `false` para [DiscardPlan.AddToMeld]: antes de
 * abrir a mesa do lado está vazia (§6.7), então esse plano não deveria nem ser legal aqui.
 */
internal fun canOpenAfterTake(view: PlayerView, plan: DiscardPlan, required: Int): Boolean {
    val top = view.discardTop ?: return false
    val handCards = (plan as? DiscardPlan.NewMeld)?.handCards ?: return false
    val createdSize = handCards.size + 1
    if (createdSize >= required) return true
    val gained = view.discardPile.dropLast(1)
    val remainingHand = (view.hand - handCards.toSet()) + gained
    val candidates = candidateNewMelds(remainingHand, view.rules)
    return findDisjointPlan(candidates, required - createdSize) { it } != null
}
