package com.gtranca.ai

import com.gtranca.engine.PublicEvent
import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.PlayerView
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Deck
import com.gtranca.engine.model.Meld
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.RuleResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.Suit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random

/**
 * Qualidade de uma jogada, pela régua interna do [MediumBot] ([MediumBot.evaluate]): XP de desempenho (ver
 * `docs/plano-xp.md`), independente de vencer ou perder a partida.
 *
 * @property quality 0..100, normalizada entre [worstScore] e [bestScore].
 * @property chosenScore pontuação da ação escolhida.
 * @property bestScore melhor pontuação entre as ações legais.
 * @property worstScore pior pontuação entre as ações legais.
 */
data class MoveQuality(
    val quality: Double,
    val chosenScore: Double,
    val bestScore: Double,
    val worstScore: Double,
)

/**
 * Bot de dificuldade **Médio** (padrão, §14): heurísticas com pesos ([MediumWeights]).
 *
 * 1. **Pegar o lixo** (§5): compara o valor do lixo (cartas que vêm para a mão, §5.2, mais o conjunto
 *    baixado com o topo) com o de comprar do monte. Gastar coringa da mão e sujar conjunto ou canastra
 *    limpa custam; com coringa no topo (§5.4) o custo depende de onde ele vai: num conjunto novo,
 *    num conjunto limpo ou numa canastra limpa (que vira suja, −100, §7.2). Um lixo grande compensa.
 * 2. **Baixar** (§4.3 etapa 2): leva cartas à mesa (ritmo para o morto, §9), com bônus por formar
 *    canastra (limpa > suja; a primeira do lado é condição para bater, §11.1) e um bônus grande por
 *    esvaziar a mão (morto direto, §9.2, ou batida, §11.1) ou ficar com 1 carta para descartá-la
 *    (morto indireto, §9.3, ou batida). Sujar canastra limpa (§6.3/§7.3) só vale a pena quando ajuda
 *    a fechar a mão (pegar o morto ou bater, o que também impede o adversário de pontuar mais). Gastar
 *    coringa da mão tem custo, menor quando forma a primeira canastra, quando o lado já pode bater ou
 *    quando o adversário está perto de bater (coringa na mão vale −10, §12.2).
 *    O 3 preto só fica de reserva com a mão grande e enquanto o lado ainda não pode bater.
 * 3. **Descartar** (§8): minimiza (utilidade de manter a carta) + (risco de alimentar o próximo
 *    jogador, que é sempre adversário, §4.2). O risco é a chance estimada de ele levar a carta à mesa
 *    (§5.1: cabe na mesa dele, ou forma conjunto com cartas que ele sabidamente tem, pegas do lixo,
 *    ou com cartas ocultas, por probabilidade) vezes o valor do lixo para ele. O 3 preto trava o lixo
 *    (§5.3, risco zero): é guardado enquanto o lixo vale pouco e descartado quando o lixo fica valioso.
 *    Cooperação em duplas: cartas que cabem nos conjuntos do lado (inclusive os do parceiro, §6.4),
 *    sobretudo as que fecham canastra, têm utilidade alta e não são descartadas.
 *
 * 0. **Distribuição certeira** (§3.6/§14.5), antes da 1ª vez: acerta a largura do palpite com
 *    probabilidade [MEDIUM_DEAL_GUESS_ACCURACY] (15%, [chooseDealGuess]).
 *
 * A memória ([PublicHistory]) vem só de [observe] e é zerada em [onNewRound]. Cada assento tem a
 * sua instância. Só escolhe entre as ações recebidas; nunca valida regras (usa [Meld.add] apenas
 * para estimar se uma carta serve num conjunto já na mesa).
 */
class MediumBot(
    private val random: Random,
    internal val weights: MediumWeights = MediumWeights(),
) : BotPlayer {

    private val history = PublicHistory()

    override fun observe(event: PublicEvent) = history.record(event)

    override fun onNewRound() = history.clear()

    override fun chooseAction(view: PlayerView, legal: List<Action>): Action {
        require(legal.isNotEmpty()) { "Sem ações legais" }
        val chosen = when (view.phase) {
            Phase.DEAL_GUESS_HAND, Phase.DEAL_GUESS_MORTO ->
                chooseDealGuess(view, legal, random, MEDIUM_DEAL_GUESS_ACCURACY)
            // §14.5 estratégia: crescer a sequência da mesa em vez de abrir outra encostada
            Phase.AWAITING_DRAW -> chooseDraw(view, legal.preferringToGrowSequences(view))
            Phase.PLAYING -> choosePlaying(view, legal.preferringToGrowSequences(view))
            Phase.FINISHED -> null
        }
        return chosen ?: legal.first()
    }

    /**
     * §4.3 etapas 2/3 numa jogada em [Phase.PLAYING]: baixar e descartar, com cuidado extra quando a regra
     * §6.7 trava o lado na abertura (achado de 19/12/2026: sem essa checagem, o bot ficava preso num ciclo
     * de baixar um conjunto que nunca fecha o valor exigido e queimar a tentativa, pra sempre — a mão não
     * muda, [chooseMeld] é determinístico e escolhe de novo o mesmo conjunto). Com [openingLock] ([lock]):
     * - sem nenhuma combinação de [Action.CreateMeld] capaz de fechar o valor que falta: nunca tenta
     *   baixar — descarta de graça se o lado ainda não tentou nada nesta jogada (§6.7, livre nesse caso),
     *   ou queima a tentativa (em vez de continuar insistindo) se já tinha começado;
     * - com alguma combinação possível: a escolha normal do Médio ([chooseMeld]), mas restrita só às
     *   baixas que fazem parte dela, pra nunca gastar cartas fora do plano que fecha a abertura.
     * Fora da trava (regra desligada, lado já abriu, ou sem exigência pendente), o fluxo é o de sempre.
     */
    private fun choosePlaying(view: PlayerView, legal: List<Action>): Action? {
        val lock = openingLock(view, legal)
        if (lock != null) {
            if (lock.feasibleMelds.isEmpty()) {
                return if (lock.alreadyMelded == 0) {
                    chooseDiscard(view, legal)
                } else {
                    legal.firstOrNull { it == Action.BurnOpeningAttempt } ?: chooseDiscard(view, legal)
                }
            }
            val ctx = Context(view)
            return lock.feasibleMelds.maxBy { meldScore(ctx, it.cards, target = null) }
        }
        return chooseMeld(view, legal) ?: chooseDiscard(view, legal) ?: chooseMeld(view, legal, force = true)
    }

    // §6.7 OpeningLock/openingLock/findDisjointPlan/feasibleOpeningPlan/candidateNewMelds: extraídos para
    // OpeningGate.kt (compartilhados com o EasyBot, achado do rules-auditor de 19/12/2026 — o Fácil tinha
    // a mesma falha estrutural, só mascarada pela válvula de escape probabilística do mistakeRate).

    /**
     * Qualidade (0..100) de [chosen] entre as [legal] ações de [view], na mesma régua interna que o Médio usa para
     * decidir ([takeScore]/[meldScore]/[discardCost], invertido para o descarte, e [MediumWeights.drawValue]/0.0
     * para comprar/recusar): `(pontuação de [chosen] − pior) / (melhor − pior) × 100`, entre 0 e 100.
     *
     * `null` quando não há avaliação de habilidade possível: fases fora da V1 do XP de desempenho
     * ([Phase.DEAL_GUESS_HAND]/[Phase.DEAL_GUESS_MORTO], pontaria sobre quantidade oculta; [Phase.FINISHED], sem
     * decisão) ou decisão forçada (todas as [legal] empatadas — só havia uma escolha real).
     *
     * Não muda nenhuma decisão de bot: só lê a mesma régua que [chooseAction] já usa, para qualquer ação legal,
     * não apenas a escolhida por este bot.
     */
    fun evaluate(view: PlayerView, legal: List<Action>, chosen: Action): MoveQuality? {
        require(chosen in legal) { "chosen deve estar em legal" }
        if (view.phase == Phase.DEAL_GUESS_HAND || view.phase == Phase.DEAL_GUESS_MORTO || view.phase == Phase.FINISHED) {
            return null
        }
        if (legal.size <= 1) return null
        val ctx = Context(view)
        val scored = legal.map { it to actionScore(view, ctx, legal, it) }
        val best = scored.maxOf { it.second }
        val worst = scored.minOf { it.second }
        if (best == worst) return null
        val chosenScore = scored.first { it.first == chosen }.second
        val quality = ((chosenScore - worst) / (best - worst) * 100.0).coerceIn(0.0, 100.0)
        return MoveQuality(quality = quality, chosenScore = chosenScore, bestScore = best, worstScore = worst)
    }

    /** Pontuação de [action] entre as [legal] da [view], na escala de [MediumWeights], para [evaluate]. */
    private fun actionScore(view: PlayerView, ctx: Context, legal: List<Action>, action: Action): Double = when (action) {
        Action.DrawFromStock -> weights.drawValue
        Action.DeclineDraw -> 0.0
        is Action.TakeDiscardPile -> takeScore(view, action.plan)
        is Action.CreateMeld -> meldScore(ctx, action.cards, target = null)
        is Action.AddToMeld -> meldScore(ctx, action.cards, target = ctx.ownMeld(action.meldId.value))
        is Action.Discard -> -discardCost(ctx, action.card)
        // §3.6 fora da V1: evaluate já devolve null antes de pontuar nas fases de palpite.
        is Action.GuessDealRange -> 0.0
        // §6.7 "queimar a jogada": achado de 19/12/2026 — antes um placeholder neutro (0.0), que deixava o
        // bot "escolher" queimar só por sobrar como única opção no fallback de chooseAction, sem nenhuma
        // decisão própria (e, combinado com chooseMeld sem noção de §6.7, causava um ciclo infinito de
        // baixar-e-queimar). Agora: tão ruim quanto o melhor descarte quando é a única saída legal (não
        // dava mais pra completar a abertura com a mão atual), e pior que qualquer baixa de verdade
        // quando ainda dava (nesse caso [choosePlaying] nem deveria ter deixado chegar aqui).
        Action.BurnOpeningAttempt -> burnScore(view, ctx, legal)
    }

    /** Pontuação de [Action.BurnOpeningAttempt] para [actionScore] (ver o comentário ali). */
    private fun burnScore(view: PlayerView, ctx: Context, legal: List<Action>): Double {
        val lock = openingLock(view, legal) ?: return Double.NEGATIVE_INFINITY
        if (lock.feasibleMelds.isNotEmpty()) return weights.burnWhileFeasiblePenalty
        val discards = legal.filterIsInstance<Action.Discard>()
        return if (discards.isNotEmpty()) discards.maxOf { -discardCost(ctx, it.card) } else 0.0
    }

    /**
     * Ações candidatas para a busca do bot Difícil: as melhores de [allLegal] segundo esta heurística, na ordem
     * de preferência do Médio (a primeira é a que ele escolheria, a menos de desempates no descarte).
     *
     * - Início da jogada: a escolha do Médio, comprar do monte ou recusar (§10.2), quando legais, e os
     *   [perKind] melhores planos de pegar o lixo (§5.1).
     * - Durante a jogada: os [perKind] melhores conjuntos/acréscimos e os [perKind] melhores descartes; se o
     *   Médio baixaria, as baixas vêm primeiro, senão os descartes.
     *
     * Devolve sempre elementos de [allLegal] (não vazia se [allLegal] não for). Não usa o RNG.
     */
    internal fun rankedCandidates(view: PlayerView, allLegal: List<Action>, perKind: Int): List<Action> {
        // §14.5 estratégia: a busca do Difícil também parte de crescer a sequência da mesa
        val legal = allLegal.preferringToGrowSequences(view)
        if (legal.size <= 1) return legal
        val result = LinkedHashSet<Action>()
        when (view.phase) {
            // §3.6 o palpite da distribuição certeira não entra na busca do Difícil (ver HardBot.chooseAction):
            // é resolvido direto por sorteio, fora da árvore. Nunca chega aqui; sem candidatas, cai no `ifEmpty`.
            Phase.DEAL_GUESS_HAND, Phase.DEAL_GUESS_MORTO -> Unit
            Phase.AWAITING_DRAW -> {
                chooseDraw(view, legal)?.let(result::add)
                legal.filter { it == Action.DrawFromStock || it == Action.DeclineDraw }.forEach(result::add)
                // §6.7 achado de 19/12/2026: mesma trava de [chooseDraw] — uma candidata de pegar o lixo que
                // não permite completar a abertura nunca entra aqui, nem como desafiante para a busca do
                // Difícil (senão ela poderia vencer a preferida do Médio por "vantagem" na árvore e virar a
                // escolha de verdade, reabrindo o mesmo ciclo de baixar-e-queimar que [chooseDraw] evita).
                val openingRequired = openingRequiredAtDraw(view)
                legal.filterIsInstance<Action.TakeDiscardPile>()
                    .filter { openingRequired == null || canOpenAfterTake(view, it.plan, openingRequired) }
                    .map { it to takeScore(view, it.plan) }
                    .sortedByDescending { it.second }
                    .take(perKind)
                    .forEach { result += it.first }
            }
            Phase.PLAYING -> {
                val ctx = Context(view)
                // §6.7 com o lado travado na abertura, as candidatas de baixa ficam restritas à combinação
                // que fecha o valor exigido (ver [choosePlaying]/[openingLock]); sem nenhuma, a busca do
                // Difícil nem deveria considerar baixar — e, se já tinha começado, a queimada entra na
                // frente de tudo, igual à escolha do Médio.
                val lock = openingLock(view, legal)
                val meldCandidates: List<Action> = when {
                    lock == null -> legal.filter { it is Action.CreateMeld || it is Action.AddToMeld }
                    lock.feasibleMelds.isNotEmpty() -> lock.feasibleMelds.toList()
                    else -> {
                        if (lock.alreadyMelded > 0) legal.firstOrNull { it == Action.BurnOpeningAttempt }?.let(result::add)
                        emptyList()
                    }
                }
                val melds = meldCandidates.mapNotNull { action ->
                    when (action) {
                        is Action.CreateMeld -> action to meldScore(ctx, action.cards, target = null)
                        is Action.AddToMeld -> ctx.ownMeld(action.meldId.value)?.let { action to meldScore(ctx, action.cards, it) }
                        else -> null
                    }
                }.sortedByDescending { it.second }.take(perKind)
                val discards = legal.filterIsInstance<Action.Discard>()
                    .map { it to discardCost(ctx, it.card) }
                    .sortedBy { it.second }
                    .take(perKind)
                    .map { it.first }
                val wouldMeld = melds.isNotEmpty() && (discards.isEmpty() || melds.first().second >= weights.meldThreshold)
                if (wouldMeld) {
                    melds.forEach { result += it.first }
                    result += discards
                } else {
                    result += discards
                    melds.forEach { result += it.first }
                }
            }
            Phase.FINISHED -> Unit
        }
        return result.toList().ifEmpty { legal }
    }

    // =====================================================================================
    // Etapa 1: monte ou lixo
    // =====================================================================================

    private fun chooseDraw(view: PlayerView, legal: List<Action>): Action? {
        val takes = legal.filterIsInstance<Action.TakeDiscardPile>()
        val draw = legal.firstOrNull { it == Action.DrawFromStock }
        val decline = legal.firstOrNull { it == Action.DeclineDraw }
        // §6.7 achado de 19/12/2026: pegar o lixo também "baixa algo" — o topo (e as cartas da mão do plano)
        // viram um conjunto novo na hora (§5.1) —, então sofre da mesma trava que baixar da mão: só vale a
        // pena quando dá pra completar a exigência (este conjunto mais o que sobra alcançável na mão
        // resultante, [canOpenAfterTake]); senão, a mesma mão/lixo seria escolhida de novo a cada queimada,
        // e um ciclo de pegar-o-lixo + queimar nunca andaria (ver `OpeningLock`/[choosePlaying] acima).
        val openingRequired = openingRequiredAtDraw(view)
        val viableTakes = if (openingRequired == null) takes else takes.filter { canOpenAfterTake(view, it.plan, openingRequired) }
        if (viableTakes.isEmpty()) return draw ?: decline
        val best = viableTakes.map { it to takeScore(view, it.plan) }.maxBy { it.second }
        return when {
            draw != null -> if (best.second > weights.drawValue) best.first else draw
            // §10.2 sem monte nem morto: pegar o lixo mantém a partida viva; recusar a encerra sem vencedor.
            decline != null && best.second <= 0.0 && !sideHasMorto(view) -> decline
            else -> best.first
        }
    }

    // §6.7 openingRequiredAtDraw/canOpenAfterTake: ver OpeningGate.kt (compartilhados com o EasyBot).

    /** Valor de pegar o lixo com o [plan] (§5.1, §5.2), na escala de [MediumWeights]. */
    internal fun takeScore(view: PlayerView, plan: DiscardPlan): Double {
        val top = view.discardTop ?: return Double.NEGATIVE_INFINITY
        val gained = view.discardPile.dropLast(1)
        val ctx = Context(view)
        var score = gained.sumOf { gainValue(ctx, it) }
        // risco de ficar com o lixo na mão se o adversário bater em seguida (§12.2)
        score -= ctx.threat * weights.handPenaltyRisk * gained.size
        // estilo agressivo: o lixo que eu levo é material que o adversário não terá
        score += weights.denyPile * gained.size

        val handCards: List<Card>
        val target: Meld?
        when (plan) {
            is DiscardPlan.NewMeld -> { handCards = plan.handCards; target = null }
            is DiscardPlan.AddToMeld -> { handCards = plan.handCards; target = ctx.ownMeld(plan.meldId.value) }
        }
        val added = handCards + top
        val resultSize = (target?.cards?.size ?: 0) + added.size
        val resultHasWild = (target?.hasWild ?: false) || added.any { it.isWild }
        score += handCards.size * weights.cardToTable + weights.gainNatural // o topo vai direto à mesa
        score += canastaBonus(ctx, before = target?.cards?.size ?: 0, after = resultSize, dirty = resultHasWild)
        if (handCards.any { it.isWild }) score -= weights.wildUse
        if (top.isWild) {
            // §5.4 coringa do topo: onde ele vai decide o custo
            score -= when {
                target == null -> weights.wildTopNewMeld
                target.isCleanCanasta() -> weights.dirtyCleanCanasta // §6.3/§7.3 a canastra limpa vira suja
                else -> weights.wildTopDirtiesMeld
            }
        } else if (target != null && target.isCleanCanasta() && handCards.any { it.isWild }) {
            score -= weights.dirtyCleanCanasta
        }
        return score
    }

    /** Valor, para mim, de uma carta que vem do lixo para a mão. */
    private fun gainValue(ctx: Context, card: Card): Double = when {
        card.isWild -> weights.gainWild
        card.isBlackThree -> weights.gainBlackThree
        else -> {
            val synergy = ctx.view.hand.any { it.rank == card.rank && !it.isWild } ||
                ctx.view.hand.any { it.suit == card.suit && !it.isWild && !it.rank.isThree && abs(it.rank.ordinal - card.rank.ordinal) == 1 } ||
                ctx.fitsOwnMeld(card)
            weights.gainNatural + if (synergy) weights.gainSynergy else 0.0
        }
    }

    /** §9.1 o lado do jogador já pegou um morto (condição de batida, §11.1). */
    private fun sideHasMorto(view: PlayerView): Boolean = view.mortoStatus.any { (it as? MortoStatus.Taken)?.side == view.side }

    // =====================================================================================
    // Etapa 2: baixar
    // =====================================================================================

    private fun chooseMeld(view: PlayerView, legal: List<Action>, force: Boolean = false): Action? {
        val ctx = Context(view)
        val scored = legal.mapNotNull { action ->
            when (action) {
                is Action.CreateMeld -> action to meldScore(ctx, action.cards, target = null)
                is Action.AddToMeld -> {
                    val target = ctx.ownMeld(action.meldId.value) ?: return@mapNotNull null
                    action to meldScore(ctx, action.cards, target)
                }
                else -> null
            }
        }
        if (scored.isEmpty()) return null
        val best = scored.maxBy { it.second }
        return if (force || best.second >= weights.meldThreshold) best.first else null
    }

    /** Valor de baixar [cards] da mão, num conjunto novo ([target] nulo) ou acrescentando a [target]. */
    internal fun meldScore(ctx: Context, cards: List<Card>, target: Meld?): Double {
        val view = ctx.view
        val before = target?.cards?.size ?: 0
        val after = before + cards.size
        val usesWild = cards.any { it.isWild }
        val dirty = usesWild || (target?.hasWild ?: false)
        val formsCanasta = before < CANASTA_SIZE && after >= CANASTA_SIZE
        val remaining = view.hand.size - cards.size
        // §8 o motor (legalActions) só oferece baixas que deixam 0 ou 1 carta na mão quando ficar sem
        // cartas leva ao morto (§9.2/§9.3) ou à batida (§11.1); senão, exige ao menos 2. Para uma ação
        // legal, portanto, sobrar no máximo 1 carta já significa fechar a mão: o bot não refaz a regra.
        val closesHand = remaining <= 1

        var score = cards.size * weights.cardToTable
        // §6.4 os conjuntos são do lado (inclusive os do parceiro): juntar às cartas já baixadas aproxima a canastra (§7);
        // espalhar em conjuntos iguais, não.
        if (usesWild) {
            // coringa: gastá-lo segue o custo próprio abaixo (guardar o coringa continua valendo)
        } else if (target != null) {
            score += weights.addToMeldBonus
        } else if (ctx.ownMelds.any { it.add(cards) is RuleResult.Ok }) {
            score -= weights.duplicateMeldPenalty
        }
        if (!usesWild && after < CANASTA_SIZE) score += after * weights.canastaProgress
        score += canastaBonus(ctx, before, after, dirty)
        if (remaining == 0) score += weights.emptyHand else if (closesHand) score += weights.oneCardLeft
        if (usesWild && !closesHand) {
            // coringa para formar a primeira canastra (condição para bater, §11.1) é bem gasto — salvo quando
            // bater exige canastra limpa (§14.2): aí a suja não abre a batida;
            // perto do fim, coringa na mão é só penalidade (−10, §12.2)
            val factor = when {
                formsCanasta && !ctx.sideHasCanasta && !view.rules.goOutRequiresCleanCanasta -> 0.25
                ctx.canGoOut -> weights.wildUseGoingOutFactor
                else -> 1.0
            }
            score -= weights.wildUse * factor * (1.0 - ctx.threat)
        }
        if (usesWild && target != null && target.isCleanCanasta(view.rules) && !closesHand) {
            score -= weights.dirtyCleanCanasta // §6.3/§7.3 sujar a canastra limpa custa 100 (§7.2)
        }
        return score
    }

    private fun canastaBonus(ctx: Context, before: Int, after: Int, dirty: Boolean): Double {
        if (before >= CANASTA_SIZE || after < CANASTA_SIZE) return 0.0
        val base = if (dirty) weights.dirtyCanastaBonus else weights.cleanCanastaBonus
        // §11.1 / §14.2 com bater exigindo canastra limpa, a primeira limpa também abre a batida.
        if (ctx.sideHasCanasta) {
            val firstClean = !dirty && ctx.view.rules.goOutRequiresCleanCanasta && !ctx.sideHasGoOutCanasta
            return if (firstClean) base + weights.firstCanastaBonus else base
        }
        // §12.1 a primeira canastra vira os 3 vermelhos do lado de −100 para +100.
        val redThrees = ctx.view.redThrees.getOrNull(ctx.ownSide.index)?.size ?: 0
        return base + weights.firstCanastaBonus + redThrees * weights.redThreeSwing
    }

    // =====================================================================================
    // Etapa 3: descartar
    // =====================================================================================

    private fun chooseDiscard(view: PlayerView, legal: List<Action>): Action? {
        val discards = legal.filterIsInstance<Action.Discard>()
        if (discards.isEmpty()) return null
        val ctx = Context(view)
        val scored = discards.map { it to discardCost(ctx, it.card) }
        val best = scored.minOf { it.second }
        return scored.filter { it.second <= best + weights.discardTieMargin }.map { it.first }.random(random)
    }

    /** Custo de descartar [card]: utilidade de mantê-la + risco de alimentar o próximo adversário. */
    internal fun discardCost(ctx: Context, card: Card): Double = keepValue(ctx, card) + feedRisk(ctx, card)

    /** Utilidade de manter [card] na mão. */
    internal fun keepValue(ctx: Context, card: Card): Double {
        if (card.isWild) return weights.wildKeep
        if (card.isBlackThree) {
            // §5.3 reserva para travar o lixo depois; perto de pegar o morto ou de bater, só atrapalha
            // §12.2 / §14.2 com penalidade alta (ex.: −100 na Paulista) o risco de ficar com ele na mão não compensa
            val cheap = ctx.view.rules.handBlackThreePoints >= RuleSet.CLASSICA.handBlackThreePoints
            val reserve = cheap && !ctx.canGoOut && ctx.view.hand.size >= weights.blackThreeReserveMinHand
            return if (reserve) weights.blackThreeReserve else weights.blackThreeDump
        }
        val others = ctx.view.hand.toMutableList().apply { remove(card) }.filter { !it.isWild && !it.rank.isThree }
        var value = minOf(others.count { it.rank == card.rank }, 2) * weights.pair
        val neighborRanks = others.filter { it.suit == card.suit }.map { it.rank }.distinct()
        for (rank in neighborRanks) {
            when (abs(rank.ordinal - card.rank.ordinal)) {
                1 -> value += weights.neighbor
                2 -> value += weights.nearNeighbor
            }
        }
        // §6.4 os conjuntos são do lado: em duplas, inclui os do parceiro
        val fitting = ctx.ownMelds.filter { it.add(listOf(card)) is RuleResult.Ok }
        if (fitting.isNotEmpty()) {
            value += weights.fitsOwnMeld
            if (fitting.any { it.cards.size == CANASTA_SIZE - 1 }) value += weights.completesOwnCanasta
        }
        if (card.rank >= Rank.JACK) value -= weights.highCardPenalty // §12.2 −10 contra −8
        return value
    }

    /**
     * Risco de alimentar o próximo jogador (sempre adversário, §4.2) ao descartar [card]: chance de ele
     * poder pegar o lixo com [card] no topo (§5.1) vezes o valor do lixo para ele.
     */
    internal fun feedRisk(ctx: Context, card: Card): Double {
        val probability = takeProbability(ctx, card)
        if (probability <= 0.0) return 0.0
        return probability * pileValueForOpponent(ctx, card)
    }

    /** Chance estimada de o próximo jogador levar [card] do topo do lixo à mesa (§5.1, §5.3, §5.4). */
    internal fun takeProbability(ctx: Context, card: Card): Double {
        if (card.isBlackThree) return 0.0 // §5.3 3 preto no topo trava o lixo
        if (card.isWild) return weights.wildTakeProbability // §5.4
        if (ctx.opponentMelds.any { it.add(listOf(card)) is RuleResult.Ok }) return 1.0 // §5.1 acréscimo
        val next = ctx.nextSeat
        val known = history.knownHand(next)
        val pWild = ctx.pHas(known.count { it.isWild }, ctx.unseenWilds)

        // grupo: 2 naturais do número (ou 1 + coringa) na mão do próximo
        val knownRank = known.count { it.rank == card.rank }
        val unseenRank = Suit.entries.sumOf { ctx.unseenCopies(card.rank, it) }
        val dist = (0..unseenRank).map { k -> binomial(unseenRank, k, ctx.q) }
        fun pCount(atLeast: Int): Double = (0..unseenRank).filter { knownRank + it >= atLeast }.sumOf { dist[it] }
        var pGroup = pCount(2) + (pCount(1) - pCount(2)) * pWild
        if (history.discardsOf(next).any { it.rank == card.rank }) pGroup *= weights.discardedRankDiscount

        // sequência do naipe: 2 vizinhas, ou 1 vizinha (até 2 passos) + coringa
        fun has(offset: Int): Double {
            val ordinal = card.rank.ordinal + offset
            if (ordinal < Rank.FOUR.ordinal || ordinal > Rank.ACE.ordinal) return 0.0
            val rank = Rank.entries[ordinal]
            return ctx.pHas(known.count { it.rank == rank && it.suit == card.suit }, ctx.unseenCopies(rank, card.suit))
        }
        val pairs = listOf(-2 to -1, -1 to 1, 1 to 2)
        val pTwoNeighbors = 1.0 - pairs.fold(1.0) { acc, (a, b) -> acc * (1.0 - has(a) * has(b)) }
        val pOneNeighbor = 1.0 - listOf(-2, -1, 1, 2).fold(1.0) { acc, o -> acc * (1.0 - has(o)) }
        val pSequence = 1.0 - (1.0 - pTwoNeighbors) * (1.0 - pWild * pOneNeighbor)

        // §5.1 o topo vai a uma sequência dele na mesa junto com a carta do buraco (ou um coringa) da mão dele.
        val pBridge = weights.bridgeTakeFactor * ctx.opponentMelds.maxOfOrNull { meld -> bridgeProbability(ctx, meld, card, known, pWild) }.let { it ?: 0.0 }

        val pNew = 1.0 - (1.0 - pGroup.coerceIn(0.0, 1.0)) * (1.0 - pSequence.coerceIn(0.0, 1.0))
        return 1.0 - (1.0 - pNew) * (1.0 - pBridge.coerceIn(0.0, 1.0))
    }

    /**
     * Chance de o próximo levar [card] à sequência [meld] do lado dele com uma carta da mão: falta exatamente um
     * valor entre a ponta da sequência e [card] (a natural desse valor, ou um coringa se a sequência não tem).
     */
    private fun bridgeProbability(ctx: Context, meld: Meld, card: Card, known: List<Card>, pWild: Double): Double {
        val kind = meld.kind as? com.gtranca.engine.model.MeldKind.Sequence ?: return 0.0
        if (kind.suit != card.suit) return 0.0
        val gapRank = when (card.rank.ordinal) {
            meld.highRank.ordinal + 2 -> meld.highRank.ordinal + 1
            meld.lowRank.ordinal - 2 -> meld.lowRank.ordinal - 1
            else -> return 0.0
        }
        val rank = Rank.entries.getOrNull(gapRank) ?: return 0.0
        if (rank.isWild || rank.isThree) return 0.0
        val pNatural = ctx.pHas(known.count { it.rank == rank && it.suit == card.suit }, ctx.unseenCopies(rank, card.suit))
        val pWithWild = if (meld.hasWild) 0.0 else pWild
        return 1.0 - (1.0 - pNatural) * (1.0 - pWithWild)
    }

    /** Valor, para o adversário, do lixo com [card] no topo (§5.2: ele leva todas as cartas). */
    private fun pileValueForOpponent(ctx: Context, card: Card): Double {
        val pile = ctx.view.discardPile + card
        val value = weights.feedBase + pile.sumOf { c ->
            when {
                c.isWild -> weights.oppWild
                c.rank.isThree -> 0.0
                else -> weights.oppNatural + if (ctx.opponentMelds.any { it.add(listOf(c)) is RuleResult.Ok }) weights.oppFitsMeld else 0.0
            }
        }
        return value * (1.0 + weights.threatFeedMultiplier * ctx.threat)
    }

    // =====================================================================================
    // Contexto derivado da vista (e só dela + histórico público)
    // =====================================================================================

    internal inner class Context(val view: PlayerView) {
        val ownSide: Side = view.side
        val opponentSide: Side = Side(1 - ownSide.index)
        val ownMelds: List<Meld> = view.tables[ownSide.index].melds.map { it.meld }
        val opponentMelds: List<Meld> = view.tables[opponentSide.index].melds.map { it.meld }
        val sideHasMorto: Boolean = view.mortoStatus.any { (it as? MortoStatus.Taken)?.side == ownSide }
        val sideHasCanasta: Boolean = ownMelds.any { it.isCanasta(view.rules) }

        /** §11.1 / §14.2 o lado tem a canastra exigida para bater (só a limpa com `goOutRequiresCleanCanasta`). */
        val sideHasGoOutCanasta: Boolean = ownMelds.any { it.allowsGoOut(view.rules) }

        /** §9.5 sem morto disponível, bate-se sem ter pego o morto. */
        val noMortoLeft: Boolean = view.mortoStatus.none { it == MortoStatus.Available }

        /** §11.1 o lado já cumpre morto (ou não há mais morto, §9.5) e canastra: basta esvaziar a mão para bater. */
        val canGoOut: Boolean = (sideHasMorto || noMortoLeft) && sideHasGoOutCanasta

        /** §4.2 o próximo no sentido anti-horário é sempre adversário (em duplas, os parceiros ficam opostos). */
        val nextSeat: Seat = view.mode.nextSeat(view.seat)

        /**
         * Ameaça de o adversário bater logo (0..1): lado com morto (§9) e canastra (§11.1) e mão pequena.
         */
        val threat: Double = run {
            val oppHasMorto = view.mortoStatus.any { (it as? MortoStatus.Taken)?.side == opponentSide }
            // §9.5 sem morto disponível, o adversário também pode bater sem ter pego o morto.
            val oppMayGoOut = oppHasMorto || noMortoLeft
            val oppHasCanasta = opponentMelds.any { it.allowsGoOut(view.rules) }
            val oppMinHand = view.mode.seats.filter { view.mode.sideOf(it) == opponentSide }.minOf { view.handSizes[it.index] }
            var t = 0.0
            if (oppHasMorto) t += 0.4
            // Heurística (não é regra): só soma pelo risco de batida de quem pode bater e tem canastra, ou mão pequena com morto.
            if (oppMayGoOut && oppHasCanasta) t += 0.3
            if (oppMayGoOut && oppMinHand <= 4 && (oppHasMorto || oppHasCanasta)) t += 0.3
            t
        }

        private val visible: List<Card> = view.hand + view.discardPile + view.redThrees.flatten() +
            view.tables.flatMap { it.allCards() } +
            view.mode.seats.filter { it != view.seat }.flatMap { history.knownHand(it) }

        private val visibleCount: Map<Pair<Rank, Suit>, Int> = visible.groupingBy { it.rank to it.suit }.eachCount()

        /** Cartas ainda ocultas (mãos alheias, monte e mortos), sem contar as sabidas. */
        private val unseenTotal: Int = (Deck.size(view.rules) - visible.size).coerceAtLeast(1)

        /** Chance de uma carta oculta qualquer estar na parte desconhecida da mão do próximo jogador. */
        val q: Double = run {
            val unknownInNextHand = (view.handSizes[nextSeat.index] - history.knownHand(nextSeat).size).coerceAtLeast(0)
            (unknownInNextHand.toDouble() / unseenTotal).coerceIn(0.0, 1.0)
        }

        fun unseenCopies(rank: Rank, suit: Suit): Int = (COPIES - (visibleCount[rank to suit] ?: 0)).coerceAtLeast(0)

        val unseenWilds: Int = Suit.entries.sumOf { unseenCopies(Rank.TWO, it) }

        /** Chance de o próximo ter ao menos uma carta de uma classe com [known] cópias sabidas e [unseen] ocultas. */
        fun pHas(known: Int, unseen: Int): Double = if (known > 0) 1.0 else 1.0 - (1.0 - q).pow(unseen)

        fun ownMeld(id: Int): Meld? = view.tables[ownSide.index].melds.firstOrNull { it.id.value == id }?.meld

        fun fitsOwnMeld(card: Card): Boolean = ownMelds.any { it.add(listOf(card)) is RuleResult.Ok }
    }

    companion object {
        private val CANASTA_SIZE = RuleSet.DEFAULT.minCanastaSize
        private const val COPIES = 2 // §1 dois baralhos
        // §6.7 OPENING_MIN_CARDS_FALLBACK/MAX_OPENING_CANDIDATES/SEQUENCE_RANKS: ver OpeningGate.kt.

        private fun binomial(n: Int, k: Int, p: Double): Double {
            var c = 1.0
            for (i in 0 until k) c = c * (n - i) / (i + 1)
            return c * p.pow(k) * (1 - p).pow(n - k)
        }
    }
}
