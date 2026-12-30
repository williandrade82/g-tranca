package com.gtranca.ai

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.PlayerView
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Meld
import com.gtranca.engine.model.MeldId
import com.gtranca.engine.model.MeldKind
import com.gtranca.engine.model.RuleResult

/**
 * §14.5 "sequências encostadas": estratégia dos robôs, **não regra** (§6.4 permite as duas jogadas). Tira das
 * candidatas a sequência nova cujas cartas cabem numa sequência que o lado já tem: crescer a existente aproxima a
 * canastra (§7), espalhar não. A sequência nova continua candidata quando:
 * - acrescentar sujaria uma canastra limpa ou mudaria a situação do coringa da existente (§6.3);
 * - ela já nasce canastra (§7.1);
 * - nenhum acréscimo à existente está entre as ações. Com `discardPickupRequiresSingleOrigin` (§5.1) basta o topo
 *   poder ser acrescentado sozinho: as cartas da mão entram em seguida, na mesma jogada;
 * - o lado ainda precisa abrir a partida (§6.7): aí contam os conjuntos novos que fecham o valor ([openingLock]).
 *
 * Nunca devolve uma lista vazia: só tira uma ação se algum acréscimo à mesma sequência continua nela.
 */
internal fun List<Action>.preferringToGrowSequences(view: PlayerView): List<Action> {
    if (view.rules.openWithMinCardsPastHalfScore && view.openingPending.getOrNull(view.side.index) == true) return this
    val sequences = view.tables[view.side.index].melds.filter { it.meld.kind is MeldKind.Sequence }
    if (sequences.isEmpty()) return this
    val growable: Set<MeldId> = mapNotNullTo(HashSet()) { action ->
        when (action) {
            is Action.AddToMeld -> action.meldId
            is Action.TakeDiscardPile -> (action.plan as? DiscardPlan.AddToMeld)?.meldId
            else -> null
        }
    }
    val targets = sequences.filter { it.id in growable }.map { it.meld }
    if (targets.isEmpty()) return this
    val top = view.discardTop
    return filterNot { action ->
        val cards = when (action) {
            is Action.CreateMeld -> action.cards
            is Action.TakeDiscardPile -> (action.plan as? DiscardPlan.NewMeld)?.let { it.handCards + listOfNotNull(top) }
            else -> null
        }
        cards != null && targets.any { continues(cards, it, view.rules) }
    }
}

/** As [cards] (um conjunto novo válido) formam uma sequência que cabe em [existing] sem custo para ela. */
private fun continues(cards: List<Card>, existing: Meld, rules: RuleSet): Boolean {
    if (cards.size >= rules.minCanastaSize) return false
    val suit = (existing.kind as MeldKind.Sequence).suit
    if (cards.any { !it.isWild && it.suit != suit }) return false
    if (existing.isCleanCanasta(rules) && cards.any { it.isWild }) return false
    // Um grupo do mesmo naipe (cópias dos dois baralhos) repete o número e não cabe na sequência.
    val joined = (existing.add(cards, rules) as? RuleResult.Ok)?.value ?: return false
    return !existing.hasWild || joined.wildState == existing.wildState
}
