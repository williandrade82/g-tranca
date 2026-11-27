package com.gtranca.game

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.PlayerView
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Meld
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.RuleResult

/**
 * Ordem das sugestões ao pegar o descarte (só apresentação: quem escolhe é sempre o jogador).
 *
 * 1. Planos sem coringa antes dos com coringa.
 * 2. Dentro de cada grupo, o que mais pontuará no fim: o conjunto resultante estendido com as cartas que ficarão
 *    na mão (a mão restante mais o resto do descarte), contando pontos das cartas e a canastra que fecharia.
 * 3. Empate: o que mais pontua já ao baixar; depois, o que usa menos cartas da mão.
 */
object PlanRanking {

    fun rank(options: List<Action.TakeDiscardPile>, view: PlayerView, rules: RuleSet = view.rules): List<Action.TakeDiscardPile> {
        val top = view.discardPile.lastOrNull() ?: return options
        val rest = view.discardPile.dropLast(1)
        val scored = options.map { option ->
            val meld = resultingMeld(option.plan, top, view, rules)
            val handCards = HumanTurnResolver.handCardsOf(option)
            val remaining = view.hand.minusEach(handCards) + rest
            val potential = meld?.let { meldPoints(extend(it, remaining, rules), rules) } ?: Int.MIN_VALUE
            val now = meld?.let { meldPoints(it, rules) } ?: Int.MIN_VALUE
            Scored(option, meld?.hasWild ?: true, potential, now, handCards.size)
        }
        return scored.sortedWith(
            compareBy<Scored> { it.wild }
                .thenByDescending { it.potential }
                .thenByDescending { it.now }
                .thenBy { it.handCards },
        ).map { it.option }
    }

    /**
     * Ordem das opções de "Baixar" (só apresentação): a que mais acrescenta pontos à mesa primeiro (pontos do
     * conjunto depois da jogada menos os de antes, contando a canastra que fecha); empate: conjunto novo antes.
     */
    fun rankMelds(options: List<Action>, view: PlayerView, rules: RuleSet = view.rules): List<Action> =
        options.sortedWith(compareByDescending<Action> { meldGain(it, view, rules) }.thenBy { it !is Action.CreateMeld })

    /** Pontos que a jogada acrescenta à mesa do lado (`Int.MIN_VALUE` se o conjunto não se forma). */
    fun meldGain(action: Action, view: PlayerView, rules: RuleSet = view.rules): Int = when (action) {
        is Action.CreateMeld -> Meld.create(action.cards, rules).okOrNull()?.let { meldPoints(it, rules) }
        is Action.AddToMeld -> view.tables[view.side.index].meld(action.meldId)?.let { before ->
            before.add(action.cards, rules).okOrNull()?.let { meldPoints(it, rules) - meldPoints(before, rules) }
        }
        else -> null
    } ?: Int.MIN_VALUE

    /**
     * Grupo de apresentação no diálogo "Como usar o descarte?" (pedido do usuário, 27/11/2026), nesta ordem:
     * primeiro quem **fecha canastra** com a jogada (limpa antes de suja), depois quem **não usa nem já tem**
     * nenhum coringa, por fim o resto (conjunto já sujo, ou a jogada usa coringa da mão/descarte).
     */
    enum class DiscardPlanGroup { BECOMES_CLEAN_CANASTA, BECOMES_DIRTY_CANASTA, NO_WILD, HAS_WILD }

    /**
     * Um plano de pegar o lixo já calculado para o diálogo: [pointsBefore] é o valor atual do conjunto de destino
     * (0 para um jogo novo, que ainda não existe); [pointsAfter] é o valor **só desta jogada** (topo + cartas da
     * mão do plano, sem estender com o resto do lixo/mão como [rank] faz) — o "se o jogador fizer essa jogada".
     */
    data class DiscardPlanOption(val action: Action.TakeDiscardPile, val group: DiscardPlanGroup, val pointsBefore: Int, val pointsAfter: Int)

    /**
     * Planos de pegar o lixo agrupados e ordenados para o diálogo "Como usar o descarte?" (pedido do usuário,
     * 27/11/2026): ver [DiscardPlanGroup]; dentro de cada grupo, maior ganho de pontos ([pointsAfter] menos
     * [pointsBefore]) primeiro. Espera [options] já sem repetição (coringas equivalentes contam uma vez).
     */
    fun forDiscardDialog(options: List<Action.TakeDiscardPile>, view: PlayerView, rules: RuleSet = view.rules): List<DiscardPlanOption> {
        val top = view.discardPile.lastOrNull() ?: return emptyList()
        return options.map { option ->
            val plan = option.plan
            val existing = existingMeldOf(plan, view)
            val result = resultingMeld(plan, top, view, rules)
            val before = existing?.let { meldPoints(it, rules) } ?: 0
            val after = result?.let { meldPoints(it, rules) } ?: before
            val becameCanasta = result != null && result.isCanasta(rules) && existing?.isCanasta(rules) != true
            val group = when {
                becameCanasta && result.isCleanCanasta(rules) -> DiscardPlanGroup.BECOMES_CLEAN_CANASTA
                becameCanasta -> DiscardPlanGroup.BECOMES_DIRTY_CANASTA
                existing?.hasWild != true && result?.hasWild == false -> DiscardPlanGroup.NO_WILD
                else -> DiscardPlanGroup.HAS_WILD
            }
            DiscardPlanOption(option, group, before, after)
        }.sortedWith(compareBy<DiscardPlanOption> { it.group }.thenByDescending { it.pointsAfter - it.pointsBefore })
    }

    private fun existingMeldOf(plan: DiscardPlan, view: PlayerView): Meld? = when (plan) {
        is DiscardPlan.NewMeld -> null
        is DiscardPlan.AddToMeld -> view.tables[view.side.index].meld(plan.meldId)
    }

    private data class Scored(val option: Action.TakeDiscardPile, val wild: Boolean, val potential: Int, val now: Int, val handCards: Int)

    private fun resultingMeld(plan: DiscardPlan, top: Card, view: PlayerView, rules: RuleSet): Meld? = when (plan) {
        is DiscardPlan.NewMeld -> Meld.create(plan.handCards + top, rules).okOrNull()
        is DiscardPlan.AddToMeld -> view.tables[view.side.index].meld(plan.meldId)?.add(plan.handCards + top, rules)?.okOrNull()
    }

    /** Acrescenta, uma a uma, as cartas naturais de [cards] que cabem no conjunto (sem coringas: mantém limpo). */
    internal fun extend(meld: Meld, cards: List<Card>, rules: RuleSet): Meld {
        var current = meld
        val pool = cards.filter { !it.isWild && !it.rank.isThree }.toMutableList()
        var grew = true
        while (grew) {
            grew = false
            val iterator = pool.iterator()
            while (iterator.hasNext()) {
                val next = current.add(listOf(iterator.next()), rules).okOrNull() ?: continue
                current = next
                iterator.remove()
                grew = true
            }
        }
        return current
    }

    /** §12.1 pontos de um conjunto: cartas mais a canastra (limpa ou suja), se tiver. */
    internal fun meldPoints(meld: Meld, rules: RuleSet): Int {
        val cards = meld.cards.sumOf { card ->
            when {
                card.isWild -> rules.tableWildPoints
                card.rank in Rank.FOUR..Rank.TEN -> rules.tableFourToTenPoints
                else -> rules.tableFaceCardOrAcePoints
            }
        }
        val canasta = when {
            meld.isCleanCanasta(rules) -> rules.cleanCanastaPoints
            meld.isDirtyCanasta(rules) -> rules.dirtyCanastaPoints
            else -> 0
        }
        return cards + canasta
    }

    private fun <T> RuleResult<T>.okOrNull(): T? = (this as? RuleResult.Ok)?.value

    private fun List<Card>.minusEach(remove: List<Card>): List<Card> {
        val left = toMutableList()
        remove.forEach { left.remove(it) }
        return left
    }
}
