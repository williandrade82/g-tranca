package com.gtranca.engine

import com.gtranca.engine.model.Card
import com.gtranca.engine.model.DealGuess
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.HandPenalty
import com.gtranca.engine.model.bonusFor
import com.gtranca.engine.model.Meld
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.ScoreLine
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideScore
import com.gtranca.engine.model.TableCards

/**
 * Pontuação de uma partida encerrada (§12), com detalhamento por lado (indexado por `Side.index`).
 * - §12.1 3 vermelhos (+100 cada se o lado tiver canastra, limpa ou suja; senão −100 cada, com ou sem
 *   vencedor), canastras limpas e sujas, batida (só o lado vencedor; nunca sem vencedor); depois, as cartas
 *   na mesa ([tableCardPoints]): cada carta de todos os conjuntos do lado e cada 3 vermelho baixado soma o seu
 *   valor (3 vermelho +5, 4 a 10 +8, J/Q/K/A +10, coringa +10), sempre.
 * - §12.2 morto não pego (inclusive o que virou monte) e cartas na mão de todos os jogadores do lado.
 * - §12.3 em duplas, os pontos dos parceiros são somados.
 *
 * Todos os valores vêm do [rules]. Lança [IllegalArgumentException] se a partida não terminou.
 */
fun scoreRound(state: RoundState, rules: RuleSet = RuleSet.DEFAULT): List<SideScore> {
    require(state.phase == Phase.FINISHED) { "Só se pontua partida encerrada" }
    val winner = (state.result as? RoundResult.GoOut)?.side
    return state.mode.sides.map { side ->
        val melds = state.tableOf(side).melds.map { it.meld }
        val clean = melds.count { it.isCleanCanasta(rules) }
        val dirty = melds.count { it.isDirtyCanasta(rules) }
        val redThrees = state.redThreesOf(side).size
        val redThreePoints = if (clean + dirty > 0) rules.redThreePoints else rules.redThreeWithoutCanastaPoints
        val handCards = state.mode.seatsOf(side).flatMap { state.handOf(it) }
        SideScore(
            side = side,
            redThrees = ScoreLine(redThrees, redThrees * redThreePoints),
            cleanCanastas = ScoreLine(clean, clean * rules.cleanCanastaPoints),
            dirtyCanastas = ScoreLine(dirty, dirty * rules.dirtyCanastaPoints),
            goOut = if (side == winner) rules.goOutPoints else 0,
            mortoNotTaken = if (state.hasTakenMorto(side)) 0 else rules.mortoNotTakenPoints,
            hand = handPenalty(handCards, rules),
            tableCards = tableCardPoints(state, side, rules),
            dealGuessBonus = dealGuessBonus(state, side, rules),
        )
    }
}

/**
 * §3.6 / §12.1 bônus da distribuição certeira para o [side]: `rules.dealGuessBonusPoints` por palpite certo (mão
 * ou morto) de quem palpitou e é deste lado. Zero se o parâmetro estiver desligado ([RoundState.dealGuess] é
 * `null` nesse caso) ou se nenhum dos dois palpites certos caiu neste lado. Delega em [bonusFor] (pura, pública),
 * para a interface poder refazer o mesmo cálculo a partir do [PlayerView.dealGuess] (ex.: o total ao vivo da
 * barra de placar, §17.11) sem reimplementar a regra.
 */
private fun dealGuessBonus(state: RoundState, side: Side, rules: RuleSet): Int =
    state.dealGuess.bonusFor(state.mode, side, rules.dealGuessBonusPoints)

/**
 * §12.1 valor das cartas na mesa do lado [side], por categoria: todas as cartas de todos os conjuntos do lado
 * (canastras ou não) e os 3 vermelhos baixados, com os valores positivos do [rules] (3 vermelho +5, 4 a 10 +8,
 * J/Q/K/A +10, coringa +10). Vale em qualquer momento da partida (com ou sem vencedor, com ou sem canastra);
 * conjuntos nunca têm 3 (§6.2), então não há 3 preto na mesa.
 */
fun tableCardPoints(state: RoundState, side: Side, rules: RuleSet = RuleSet.DEFAULT): TableCards =
    tableCardPoints(state.tableOf(side).melds.map { it.meld }, state.redThreesOf(side).size, rules)

/**
 * Mesmo [tableCardPoints], mas direto dos [melds] e da contagem de [redThrees] já filtrados (sem precisar do
 * [RoundState] inteiro) — os dois são sempre públicos (§6.4, §6.5), então a interface pode detalhar os pontos da
 * mesa ao vivo (ver [liveSideScore]) a partir só do que o [com.gtranca.engine.PlayerView] já expõe.
 */
fun tableCardPoints(melds: List<Meld>, redThrees: Int, rules: RuleSet = RuleSet.DEFAULT): TableCards {
    fun line(count: Int, points: Int) = ScoreLine(count, count * points)
    val meldCards = melds.flatMap { it.cards }
    return TableCards(
        redThrees = line(redThrees, rules.tableRedThreePoints),
        fourToTen = line(meldCards.count { it.rank in Rank.FOUR..Rank.TEN }, rules.tableFourToTenPoints),
        faceCardsAndAces = line(meldCards.count { it.rank in Rank.JACK..Rank.ACE }, rules.tableFaceCardOrAcePoints),
        wilds = line(meldCards.count { it.isWild }, rules.tableWildPoints),
    )
}

/**
 * §17.11 pontuação ao vivo de um lado, só com o que já é público durante a partida: cartas na mesa, 3 vermelhos
 * baixados (±100 conforme o lado já tenha canastra), morto pego (§9) e o bônus da distribuição certeira já
 * resolvido (§3.6) — nunca as cartas na mão de ninguém (sempre ocultas até o fim da partida, §12.2) nem a
 * batida (só existe quando a partida termina, por isso [SideScore.goOut] sempre zero aqui). Mesma fórmula de
 * [scoreRound] para as parcelas que ela compartilha; delega na interface poder detalhar ao vivo o booster
 * "placar" (§17.11) sem reimplementar a regra nem esperar o [RoundState.phase] virar [Phase.FINISHED] — os
 * parâmetros são exatamente o que [com.gtranca.engine.PlayerView] já expõe (`tables`, `redThrees`,
 * `hasTakenMorto`, `dealGuess`), nunca o [RoundState] completo.
 */
fun liveSideScore(melds: List<Meld>, redThrees: Int, mortoTaken: Boolean, dealGuess: DealGuess?, mode: GameMode, side: Side, rules: RuleSet = RuleSet.DEFAULT): SideScore {
    val clean = melds.count { it.isCleanCanasta(rules) }
    val dirty = melds.count { it.isDirtyCanasta(rules) }
    val redThreePoints = if (clean + dirty > 0) rules.redThreePoints else rules.redThreeWithoutCanastaPoints
    return SideScore(
        side = side,
        redThrees = ScoreLine(redThrees, redThrees * redThreePoints),
        cleanCanastas = ScoreLine(clean, clean * rules.cleanCanastaPoints),
        dirtyCanastas = ScoreLine(dirty, dirty * rules.dirtyCanastaPoints),
        goOut = 0,
        mortoNotTaken = if (mortoTaken) 0 else rules.mortoNotTakenPoints,
        hand = HandPenalty(ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO),
        tableCards = tableCardPoints(melds, redThrees, rules),
        dealGuessBonus = dealGuess.bonusFor(mode, side, rules.dealGuessBonusPoints),
    )
}

/**
 * §17.11 valor do conjunto [meld] na mesa, pela tabela do §12.1: bônus de canastra (limpa ou suja; nada se ainda não é
 * canastra) mais o valor de cada carta (4 a 10, J/Q/K/A, coringa). Ex.: canastra limpa 4 a 10 = 256.
 */
fun meldPoints(meld: Meld, rules: RuleSet = RuleSet.DEFAULT): Int {
    val bonus = when {
        meld.isCleanCanasta(rules) -> rules.cleanCanastaPoints
        meld.isDirtyCanasta(rules) -> rules.dirtyCanastaPoints
        else -> 0
    }
    return bonus + meld.cards.sumOf { card ->
        when {
            card.isWild -> rules.tableWildPoints
            card.rank in Rank.FOUR..Rank.TEN -> rules.tableFourToTenPoints
            card.rank in Rank.JACK..Rank.ACE -> rules.tableFaceCardOrAcePoints
            else -> 0
        }
    }
}

/**
 * §17.11 total da mesa de um lado, só com o que está nela: [melds] ([meldPoints]) e [redThrees] 3 vermelhos baixados
 * (+5 cada, mais ±100 conforme o lado já tenha canastra), mais o morto não pego (§12.2) enquanto [mortoTaken] é falso.
 * Sem batida nem cartas na mão: é a pontuação de [scoreRound] sem essas duas parcelas.
 */
fun tablePoints(melds: List<Meld>, redThrees: Int, mortoTaken: Boolean, rules: RuleSet = RuleSet.DEFAULT): Int {
    val hasCanasta = melds.any { it.isCleanCanasta(rules) || it.isDirtyCanasta(rules) }
    val perRedThree = rules.tableRedThreePoints + if (hasCanasta) rules.redThreePoints else rules.redThreeWithoutCanastaPoints
    val morto = if (mortoTaken) 0 else rules.mortoNotTakenPoints
    return melds.sumOf { meldPoints(it, rules) } + redThrees * perRedThree + morto
}

/** §12.2 / §17.11 valor (zero ou negativo) de uma mão no fim da partida: a parcela dela em [scoreRound]. */
fun handPoints(cards: List<Card>, rules: RuleSet = RuleSet.DEFAULT): Int = handPenalty(cards, rules).points

/** §12.2 penalidade das cartas na mão, por categoria. */
private fun handPenalty(cards: List<Card>, rules: RuleSet): HandPenalty {
    fun line(count: Int, points: Int) = ScoreLine(count, count * points)
    return HandPenalty(
        redThrees = line(cards.count { it.isRedThree }, rules.handRedThreePoints),
        blackThrees = line(cards.count { it.isBlackThree }, rules.handBlackThreePoints),
        fourToTen = line(cards.count { it.rank in Rank.FOUR..Rank.TEN }, rules.handFourToTenPoints),
        faceCardsAndAces = line(cards.count { it.rank in Rank.JACK..Rank.ACE }, rules.handFaceCardOrAcePoints),
        wilds = line(cards.count { it.isWild }, rules.handWildPoints),
    )
}
