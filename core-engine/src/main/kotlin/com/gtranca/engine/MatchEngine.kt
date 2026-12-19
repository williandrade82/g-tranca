package com.gtranca.engine

import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Match
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundRecord
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import kotlin.random.Random

/**
 * Inicia o jogo (§2, §14): sorteia a semente do jogo com [random] e distribui a 1ª partida.
 * [targetScore] deve ser um inteiro positivo (padrão 3000); fica fixo durante o jogo.
 *
 * Reprodutibilidade: o [random] só é usado para obter a semente do jogo ([Match.seed]); cada partida
 * de índice i é distribuída com [roundRandom] (seed, i). Assim, mesma semente ⇒ mesmo jogo, e um
 * jogo salvo em JSON continua reprodutível sem guardar o estado interno do RNG.
 */
fun startMatch(
    mode: GameMode,
    targetScore: Int? = null,
    random: Random,
    rules: RuleSet = RuleSet.DEFAULT,
    firstSeat: Seat? = null,
): Match {
    // §14 a mesa pode ajustar a pontuação-alvo do perfil; o jogo guarda a cópia das regras com o alvo usado (§14.4).
    val target = targetScore ?: rules.targetScore
    require(target > 0) { "Pontuação-alvo deve ser um inteiro positivo: $target" }
    val seed = random.nextLong()
    // §6.7 jogo novo: nenhum lado cruzou a metade ainda (história vazia), então nenhum lado precisa abrir.
    val round = withOpeningState(dealRound(mode, roundRandom(seed, 0), rules, firstSeat), emptyList(), rules, target)
    return Match(
        mode = mode,
        targetScore = target,
        seed = seed,
        totals = List(mode.sideCount) { 0 },
        history = emptyList(),
        currentRound = round,
        rules = rules.copy(targetScore = target),
    )
}

/** Aplica uma ação na partida atual via [RoundEngine.apply] (lança se inválida). */
fun Match.play(seat: Seat, action: Action, rules: RuleSet = this.rules): Match =
    copy(currentRound = RoundEngine.apply(currentRound, seat, action, rules))

/**
 * Encerra a partida atual (já em [Phase.FINISHED]): pontua (§12), acumula os totais e registra o
 * detalhamento no histórico. §13: se algum lado tiver total ≥ alvo, vence o de maior total; empate
 * no maior total ⇒ o jogo continua com nova partida.
 */
fun Match.finishRound(rules: RuleSet = this.rules): Match {
    require(currentRound.phase == Phase.FINISHED) { "A partida atual ainda não terminou" }
    require(!currentRoundRecorded) { "A partida atual já foi registrada" }
    val scores = scoreRound(currentRound, rules)
    val newTotals = totals.mapIndexed { i, total -> total + scores[i].total }
    val record = RoundRecord(number = history.size + 1, result = currentRound.result!!, scores = scores)
    return copy(
        totals = newTotals,
        history = history + record,
        currentRoundRecorded = true,
        winner = matchWinner(newTotals, targetScore),
    )
}

/**
 * Distribui a próxima partida (§3). §4.1 ela é iniciada pelo jogador seguinte (§4.2) ao que iniciou
 * a partida anterior.
 */
fun Match.startNextRound(rules: RuleSet = this.rules): Match {
    require(isAwaitingNextRound) { "Só se inicia nova partida depois de registrar a atual e com o jogo em andamento" }
    val firstSeat = mode.nextSeat(currentRound.firstSeat)
    val round = withOpeningState(dealRound(mode, roundRandom(seed, history.size), rules, firstSeat), history, rules, targetScore)
    return copy(
        currentRound = round,
        currentRoundRecorded = false,
    )
}

/**
 * §6.7 / §14.2 `openWithMinCardsPastHalfScore`: marca em [RoundState.openingPending] os lados que já precisam abrir
 * esta partida nova e reinicia [RoundState.openingMinCards] em [RuleSet.openingMinCardsBase]. Um lado precisa abrir
 * assim que sua pontuação total do jogo **em algum momento** atingiu metade da pontuação-alvo (arredondando para
 * cima): uma vez cruzada, vale "a partir da próxima partida... até o fim do jogo", mesmo que o total caia de novo
 * abaixo da metade depois — por isso o cálculo olha para o **máximo** das somas parciais de [history], não só para
 * o total mais recente.
 */
private fun withOpeningState(round: RoundState, history: List<RoundRecord>, rules: RuleSet, targetScore: Int): RoundState {
    val sideCount = round.mode.sideCount
    val pending = if (!rules.openWithMinCardsPastHalfScore) {
        List(sideCount) { false }
    } else {
        val half = (targetScore + 1) / 2 // ceil(targetScore / 2.0)
        val running = IntArray(sideCount)
        val everReached = BooleanArray(sideCount)
        for (record in history) {
            record.scores.forEachIndexed { i, score -> running[i] += score.total }
            for (i in running.indices) if (running[i] >= half) everReached[i] = true
        }
        everReached.toList()
    }
    return round.copy(openingPending = pending, openingMinCards = List(sideCount) { rules.openingMinCardsBase })
}

/** §13 vencedor do jogo, ou `null` se ninguém atingiu o alvo ou há empate no maior total. */
private fun matchWinner(totals: List<Int>, targetScore: Int): Side? {
    if (totals.none { it >= targetScore }) return null
    val best = totals.max()
    val leaders = totals.indices.filter { totals[it] == best }
    return if (leaders.size == 1) Side(leaders.single()) else null
}

/**
 * RNG da partida de índice [roundIndex] (0 = primeira) do jogo de semente [matchSeed]:
 * `Random(matchSeed + roundIndex * 0x9E3779B97F4A7C15)` (constante de Fibonacci para espalhar as sementes).
 */
internal fun roundRandom(matchSeed: Long, roundIndex: Int): Random = Random(matchSeed + roundIndex * GOLDEN_GAMMA)

private const val GOLDEN_GAMMA: Long = -0x61c8864680b583ebL
