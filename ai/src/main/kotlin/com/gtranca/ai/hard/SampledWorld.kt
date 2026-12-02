package com.gtranca.ai.hard

import com.gtranca.engine.PlayerView
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.scoreRound
import com.gtranca.engine.tableCardPoints

/*
 * Utilitários sobre estados SORTEADOS (determinizações). Todo RoundState deste pacote vem de
 * `PlayerView.determinize` ou de `RoundEngine.apply` sobre um estado assim: nunca é o estado real da partida.
 */

/**
 * Vista do assento [seat] num estado sorteado: o que esse jogador enxergaria naquele mundo hipotético
 * (sua mão sorteada, o lixo, as mesas e os tamanhos). Cada política da simulação recebe só a sua vista,
 * então nenhuma delas usa as cartas ocultas das outras.
 *
 * Sem cópias defensivas, de propósito: (1) o estado é um mundo sorteado, descartado ao fim da iteração, e
 * nunca o estado real da partida; (2) as listas do [RoundState] são imutáveis (o motor só cria estados novos)
 * e quem recebe esta vista são só as políticas internas da simulação (o Médio), que não fazem cast para
 * listas mutáveis; (3) esta função roda a cada ação simulada, e copiar mãos, lixo e mesas ali teria custo
 * sem benefício. A vista real entregue aos bots continua vindo do motor, com cópias defensivas.
 */
internal fun RoundState.sampledView(seat: Seat, rules: RuleSet = RuleSet.DEFAULT): PlayerView = PlayerView(
    mode = mode,
    seat = seat,
    side = mode.sideOf(seat),
    currentSeat = currentSeat,
    firstSeat = firstSeat,
    phase = phase,
    result = result,
    hand = handOf(seat),
    handSizes = hands.map { it.size },
    discardPile = discardPile,
    stockSize = stock.size,
    mortoStatus = mortoStatus,
    mortoSizes = mortos.map { it.size },
    redThrees = redThrees,
    tables = tables,
    redThreeLog = redThreeLog,
    turnsBegun = turnsBegun, // §3.5 público: quem ainda não começou pode ter 3 vermelho na mão
    unsettledMortoSeats = unsettledMortoSeats, // §9.4 público
    rules = rules, // §14.4 público
    dealGuess = dealGuess, // §3.6 público (sem carta nenhuma; o Difícil resolve essa fase fora do ISMCTS, então
    // nunca aparece numa simulação, mas o campo é copiado para esta vista bater com a vista real do motor)
    shuffleCount = shuffleCount, // §1 público, mesmo motivo do dealGuess acima
    dealStyle = dealStyle, // §3.1 público, mesmo motivo do dealGuess acima
)

/**
 * Avaliação de um estado sorteado do ponto de vista de um lado: recompensa em [0, 1] baseada na diferença
 * de pontuação da partida (§12) entre o lado e o adversário.
 *
 * - Partida encerrada: a pontuação exata ([scoreRound], §12.1/§12.2).
 * - Em andamento (corte de profundidade): **heurística, não é regra do §12.** Estima o placar se a partida
 *   acabasse agora, com um pouco de potencial. Parte exata (como o motor, §12.1): 3 vermelhos (±100),
 *   canastras e o valor de cada carta na mesa ([tableCardPoints]: 3 vermelho +5, 4 a 10 +8, J/Q/K/A +10,
 *   coringa +10); morto não pego, −100 (§12.2). Cartas na mão por uma fração da penalidade de §12.2 (ainda
 *   podem ser baixadas). Os demais termos são só estimativa de potencial e NÃO existem na pontuação: cada
 *   conjunto que ainda não é canastra ganha um bônus de progresso pelo tamanho (mantido além do valor das
 *   cartas, porque é ele que puxa o conjunto até a canastra, cujo bônus de §12.1 só vem na 7ª carta), e o lado
 *   que já pode bater (morto e canastra, §11.1) ganha um bônus.
 */
internal object Evaluation {
    private const val CLEAN_MELD_PROGRESS = 25.0
    private const val DIRTY_MELD_PROGRESS = 15.0
    private const val HAND_PENALTY_WEIGHT = 0.6
    private const val READY_TO_GO_OUT_BONUS = 60.0

    /** `0,5 + diferença / (2 × scale)`, limitada a [0, 1]: linear, para a média estimar a diferença esperada. */
    fun reward(state: RoundState, side: Side, scale: Double, rules: RuleSet = RuleSet.DEFAULT): Double =
        (0.5 + scoreDiff(state, side, rules) / (2 * scale)).coerceIn(0.0, 1.0)

    /** Diferença de pontos (lado [side] menos o adversário), exata ou estimada. */
    fun scoreDiff(state: RoundState, side: Side, rules: RuleSet = RuleSet.DEFAULT): Double {
        val opponent = Side(1 - side.index)
        if (state.phase == Phase.FINISHED) {
            val scores = scoreRound(state, rules)
            return (scores[side.index].total - scores[opponent.index].total).toDouble()
        }
        return estimate(state, side, rules) - estimate(state, opponent, rules)
    }

    private fun estimate(state: RoundState, side: Side, rules: RuleSet): Double {
        var value = 0.0
        var hasCanasta = false
        var canGoOutCanasta = false
        for (tableMeld in state.tableOf(side).melds) {
            val meld = tableMeld.meld
            when {
                meld.isCleanCanasta(rules) -> { value += rules.cleanCanastaPoints; hasCanasta = true }
                meld.isDirtyCanasta(rules) -> { value += rules.dirtyCanastaPoints; hasCanasta = true }
                // Potencial (não é regra): só para conjuntos que ainda não são canastra.
                else -> value += (meld.cards.size - 2) * if (meld.hasWild) DIRTY_MELD_PROGRESS else CLEAN_MELD_PROGRESS
            }
            // §11.1 / §14.2 canastra que permite bater (só a limpa com goOutRequiresCleanCanasta)
            if (meld.allowsGoOut(rules)) canGoOutCanasta = true
        }
        // §12.1 cartas na mesa (todas, canastras ou não, e os 3 vermelhos baixados): exato como o motor.
        value += tableCardPoints(state, side, rules).points
        // §12.1 o 3 vermelho vale +100 só com canastra do lado; sem ela, −100.
        val redThreePoints = if (hasCanasta) rules.redThreePoints else rules.redThreeWithoutCanastaPoints
        value += state.redThreesOf(side).size * redThreePoints
        val hasMorto = state.hasTakenMorto(side)
        if (!hasMorto) value += rules.mortoNotTakenPoints
        // §9.5 sem morto disponível, o lado também pode bater sem ter pego o morto.
        val mayGoOut = hasMorto || state.firstAvailableMorto() == null
        if (mayGoOut && canGoOutCanasta) value += READY_TO_GO_OUT_BONUS
        val handPenalty = state.mode.seatsOf(side).sumOf { seat -> state.handOf(seat).sumOf { cardPenalty(it, rules) } }
        return value + HAND_PENALTY_WEIGHT * handPenalty
    }

    /** §12.2 penalidade de uma carta na mão (negativa). */
    private fun cardPenalty(card: Card, rules: RuleSet): Int = when {
        card.rank.isThree -> if (card.isRedThree) rules.handRedThreePoints else rules.handBlackThreePoints
        card.isWild -> rules.handWildPoints
        card.rank in Rank.FOUR..Rank.TEN -> rules.handFourToTenPoints
        else -> rules.handFaceCardOrAcePoints
    }
}
