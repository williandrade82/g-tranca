package com.gtranca.game

import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.MeldId
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.RuleError
import com.gtranca.engine.model.Suit

/** Classe de uma carta: valor e naipe. As duas cópias (`deck` 0/1) são equivalentes para todas as regras. */
data class CardClass(val rank: Rank, val suit: Suit)

val Card.cardClass: CardClass get() = CardClass(rank, suit)

/** Multiconjunto de classes (valor, naipe) das cartas. */
fun List<Card>.classCounts(): Map<CardClass, Int> = groupingBy { it.cardClass }.eachCount()

/** O que o humano quer fazer com a seleção atual. */
sealed interface PlayIntent {
    /** Comprar do monte. */
    data object Draw : PlayIntent

    /** §10.2 recusar a compra (a interface pede confirmação antes). */
    data object DeclineDraw : PlayIntent

    /** Pegar o lixo levando o topo à mesa com as cartas selecionadas. */
    data object TakeDiscardPile : PlayIntent

    /**
     * "Baixar": com uma única possibilidade (conjunto novo ou acréscimo a um conjunto do lado), aplica-a; com mais
     * de uma, o humano escolhe entre elas (nada automático).
     */
    data object CreateMeld : PlayIntent

    /** Baixar as cartas selecionadas só como conjunto novo (toque no conjunto vazio da mesa); nunca um acréscimo. */
    data object NewMeld : PlayIntent

    /** Acrescentar as cartas selecionadas ao conjunto [meldId] do lado. */
    data class AddToMeld(val meldId: MeldId) : PlayIntent

    /** Descartar a carta selecionada. */
    data object Discard : PlayIntent

    /** §6.7 "Queimar jogada" (`Action.BurnOpeningAttempt`): desiste da tentativa de abertura em andamento. */
    data object BurnOpeningAttempt : PlayIntent
}

/** Resultado de casar a intenção e a seleção do humano com as ações legais. */
sealed interface Resolution {
    /** Uma única ação de `legal` corresponde: aplicar exatamente esta. */
    data class Play(val action: Action) : Resolution

    /** Mais de um plano para pegar o lixo corresponde à seleção: o humano escolhe. */
    data class ChoosePlan(val options: List<Action.TakeDiscardPile>) : Resolution

    /**
     * Há planos para pegar o lixo, mas a indicação (jogo da mesa e/ou cartas da mão) não casa com nenhum, ou não houve
     * indicação ([indicated] falso). [reason] vem de `RoundEngine.validate`; [options] são todos os planos legais, para
     * "Ver opções".
     */
    data class TakeMistake(val indicated: Boolean, val reason: RuleError?, val options: List<Action.TakeDiscardPile>) : Resolution

    /** Nenhuma ação corresponde; [reason] vem de `RoundEngine.validate` (`null` se o motor não apontou motivo). */
    data class Rejected(val reason: RuleError?) : Resolution

    /** Para descartar, a seleção deve ter exatamente uma carta. */
    data object SelectOneCardToDiscard : Resolution

    /** "Baixar" com mais de uma possibilidade (conjunto novo e/ou acréscimos): o humano escolhe entre [options]. */
    data class ChooseMeld(val options: List<Action>) : Resolution
}

/**
 * Casa a seleção do humano com `RoundEngine.legalActions`, a única fonte de jogadas válidas.
 *
 * `legalActions` lista cada classe de jogada uma vez, com cartas representativas; a seleção casa com uma
 * ação quando o **multiconjunto de (valor, naipe)** das cartas da mão coincide, nunca pela carta física.
 * A ação aplicada é a de `legal`. Sem correspondência, o motivo vem de `explain` (`RoundEngine.validate`
 * aplicado à jogada montada com as cartas físicas selecionadas).
 */
object HumanTurnResolver {

    /** Cartas da mão usadas pela ação (sem o topo do lixo). */
    fun handCardsOf(action: Action): List<Card> = when (action) {
        is Action.CreateMeld -> action.cards
        is Action.AddToMeld -> action.cards
        is Action.TakeDiscardPile -> when (val plan = action.plan) {
            is DiscardPlan.NewMeld -> plan.handCards
            is DiscardPlan.AddToMeld -> plan.handCards
        }
        is Action.Discard -> listOf(action.card)
        Action.DrawFromStock, Action.DeclineDraw -> emptyList()
        // §3.6 o palpite da distribuição certeira não usa cartas da mão (não é seleção de cartas).
        is Action.GuessDealRange -> emptyList()
        // §6.7 "queimar a jogada" não usa cartas da mão (desfaz jogadas já feitas, devolve cartas do lixo).
        Action.BurnOpeningAttempt -> emptyList()
    }

    /** "Baixar" tem efeito: a [selection] forma um conjunto novo ou completa algum conjunto do lado em [legal]. */
    fun canMeld(legal: List<Action>, selection: List<Card>): Boolean {
        if (selection.isEmpty()) return false
        val wanted = selection.classCounts()
        return legal.any { (it is Action.CreateMeld || it is Action.AddToMeld) && handCardsOf(it).classCounts() == wanted }
    }

    /** Jogos do lado que recebem todas as cartas da [selection] de uma vez (destaque na mesa). */
    fun addTargets(legal: List<Action>, selection: List<Card>): Set<MeldId> {
        if (selection.isEmpty()) return emptySet()
        val wanted = selection.classCounts()
        return legal.filterIsInstance<Action.AddToMeld>().filter { it.cards.classCounts() == wanted }.map { it.meldId }.toSet()
    }

    /** A [selection] forma um conjunto novo legal (conjunto vazio na mesa). */
    fun canCreateNew(legal: List<Action>, selection: List<Card>): Boolean {
        if (selection.isEmpty()) return false
        val wanted = selection.classCounts()
        return legal.any { it is Action.CreateMeld && it.cards.classCounts() == wanted }
    }

    fun resolve(
        intent: PlayIntent,
        selection: List<Card>,
        legal: List<Action>,
        /** Jogo do próprio lado indicado na mesa para receber o topo do lixo (só vale para pegar o lixo). */
        targetMeld: MeldId? = null,
        explain: (Action) -> RuleError?,
    ): Resolution {
        val wanted = selection.classCounts()
        fun sameCards(action: Action) = handCardsOf(action).classCounts() == wanted
        fun reject(candidate: Action) = Resolution.Rejected(explain(candidate))

        return when (intent) {
            PlayIntent.Draw ->
                if (Action.DrawFromStock in legal) Resolution.Play(Action.DrawFromStock) else reject(Action.DrawFromStock)
            PlayIntent.DeclineDraw ->
                if (Action.DeclineDraw in legal) Resolution.Play(Action.DeclineDraw) else reject(Action.DeclineDraw)
            PlayIntent.TakeDiscardPile -> {
                val all = legal.filterIsInstance<Action.TakeDiscardPile>()
                val candidate = Action.TakeDiscardPile(
                    if (targetMeld != null) DiscardPlan.AddToMeld(targetMeld, selection) else DiscardPlan.NewMeld(selection),
                )
                val sorted = all.sortedBy { handCardsOf(it).size }
                when {
                    // Nenhum plano legal (ex.: §5.3 3 preto no topo): a recusa comum explica o motivo.
                    all.isEmpty() -> reject(candidate)
                    // §5.1 sem indicação: com um único plano no total, não há o que escolher (pedido do usuário, 10/11/2026);
                    // com mais de um, não há intenção expressa e nada é executado (jogadas não se desfazem).
                    selection.isEmpty() && targetMeld == null ->
                        if (all.size == 1) Resolution.Play(all.single()) else Resolution.TakeMistake(false, null, sorted)
                    else -> {
                        // O plano que usa exatamente essas cartas da mão (e o jogo indicado, se houver) expressa a intenção.
                        val options = all.filter { action ->
                            sameCards(action) && (targetMeld == null || (action.plan as? DiscardPlan.AddToMeld)?.meldId == targetMeld)
                        }
                        when (options.size) {
                            0 -> Resolution.TakeMistake(true, explain(candidate), sorted)
                            1 -> Resolution.Play(options.single())
                            else -> Resolution.ChoosePlan(options)
                        }
                    }
                }
            }
            PlayIntent.CreateMeld -> {
                val options = listOfNotNull(legal.firstOrNull { it is Action.CreateMeld && sameCards(it) }) +
                    legal.filter { it is Action.AddToMeld && sameCards(it) }.distinctBy { (it as Action.AddToMeld).meldId }
                when (options.size) {
                    0 -> reject(Action.CreateMeld(selection))
                    1 -> Resolution.Play(options.single())
                    else -> Resolution.ChooseMeld(options)
                }
            }
            PlayIntent.NewMeld ->
                legal.firstOrNull { it is Action.CreateMeld && sameCards(it) }
                    ?.let(Resolution::Play)
                    ?: reject(Action.CreateMeld(selection))
            is PlayIntent.AddToMeld ->
                legal.firstOrNull { it is Action.AddToMeld && it.meldId == intent.meldId && sameCards(it) }
                    ?.let(Resolution::Play)
                    ?: reject(Action.AddToMeld(intent.meldId, selection))
            PlayIntent.Discard -> {
                val card = selection.singleOrNull() ?: return Resolution.SelectOneCardToDiscard
                legal.firstOrNull { it is Action.Discard && it.card.cardClass == card.cardClass }
                    ?.let(Resolution::Play)
                    ?: reject(Action.Discard(card))
            }
            // §6.7 sem cartas envolvidas: só confere se está em `legal` (igual a `DeclineDraw`/`DrawFromStock`).
            PlayIntent.BurnOpeningAttempt ->
                if (Action.BurnOpeningAttempt in legal) Resolution.Play(Action.BurnOpeningAttempt) else reject(Action.BurnOpeningAttempt)
        }
    }

    /**
     * Quantas cópias de cada classe ainda podem ser destacadas na mão: para cada jogada de baixar, acrescentar ou
     * pegar o lixo em `legal` compatível com a [selection] (cujas cartas cabem, com multiplicidade, na jogada), as
     * cópias que ela usa além das já selecionadas (contagem na ação − contagem na seleção); o máximo entre as
     * jogadas. Assim a 2ª cópia de uma carta já selecionada só é destacada se alguma jogada usa as duas. O
     * descarte fica de fora: qualquer carta (exceto 3 vermelho) pode ser descartada e destacaria a mão toda.
     */
    fun highlightCounts(legal: List<Action>, selection: List<Card>): Map<CardClass, Int> {
        val wanted = selection.classCounts()
        val result = mutableMapOf<CardClass, Int>()
        for (action in legal) {
            if (action !is Action.CreateMeld && action !is Action.AddToMeld && action !is Action.TakeDiscardPile) continue
            val counts = handCardsOf(action).classCounts()
            if (!wanted.all { (cls, n) -> (counts[cls] ?: 0) >= n }) continue
            for ((cls, n) in counts) {
                val extra = n - (wanted[cls] ?: 0)
                if (extra > (result[cls] ?: 0)) result[cls] = extra
            }
        }
        return result
    }

    /**
     * Cartas físicas da [hand] a destacar: para cada classe, até [highlightCounts] cópias ainda não selecionadas,
     * na ordem da mão.
     */
    fun highlightedCards(hand: List<Card>, legal: List<Action>, selection: List<Card>): Set<Card> {
        val remaining = highlightCounts(legal, selection).toMutableMap()
        val selected = selection.toSet()
        return hand.filter { card ->
            if (card in selected) return@filter false
            val left = remaining[card.cardClass] ?: 0
            if (left > 0) remaining[card.cardClass] = left - 1
            left > 0
        }.toSet()
    }
}
