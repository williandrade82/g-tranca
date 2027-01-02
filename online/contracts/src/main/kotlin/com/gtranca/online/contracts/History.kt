package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/** Resultado de um humano num jogo online terminado (§18.10). */
@Serializable
enum class MatchOutcome { VITORIA, DERROTA, SEM_RESULTADO }

/**
 * Um lugar da mesa no resumo do jogo (§18.10). Humano com conta: [accountId] e [name]. Convidado: os dois `null` e sem
 * [robot]. Robo que JA COMECOU o jogo: [robot]/[robotLevel]; o que assumiu o lugar de quem saiu nao aparece (o lugar
 * continua do humano, com [abandoned]).
 */
@Serializable
data class MatchResultSeat(
    val side: Int,
    val accountId: String? = null,
    val name: String? = null,
    val robot: BotProfile? = null,
    val robotLevel: BotLevel? = null,
    /** So de humano. */
    val outcome: MatchOutcome? = null,
    val abandoned: Boolean = false,
    /** So de humano: canastras limpas do lado dele nas partidas terminadas (§18.12). */
    val cleanCanastas: Int = 0,
)

/**
 * game -> lobby (§18.10): resumo de UM jogo online terminado. Idempotente por [matchId], unico por jogo (o id da mesa se
 * repete entre jogos). Sem cartas nem jogadas. [seats] na ordem dos assentos.
 */
@Serializable
data class MatchResultReport(
    val matchId: String,
    val tableId: String,
    val startedMs: Long,
    val endedMs: Long,
    val rules: TableRules,
    val reason: GameEndReason,
    /** Total do jogo por lado (§13), so das partidas ja terminadas. */
    val scores: List<Int>,
    val rounds: Int,
    val winnerSide: Int? = null,
    val seats: List<MatchResultSeat>,
)

/** Totais permanentes da conta (§18.10). [games] = [wins] + [losses]; os abandonos ja estao em [losses]. */
@Serializable
data class MatchHistoryTotals(
    val games: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val abandons: Int = 0,
)

/** Quem mais estava no jogo. Convidado: [name] e [robot] `null`. Nunca traz o id da conta. */
@Serializable
data class MatchHistoryPlayer(
    val name: String? = null,
    /** Nome do perfil do robo ([BotProfile]) como texto: um robo novo nao pode quebrar a lista num app antigo (§18.8). */
    val robot: String? = null,
    val abandoned: Boolean = false,
)

/** Um jogo do historico, visto pela propria conta. */
@Serializable
data class MatchHistoryGame(
    val matchId: String,
    val endedMs: Long,
    val durationMs: Long,
    val mode: TableMode,
    val targetScore: Int,
    val outcome: MatchOutcome,
    val abandoned: Boolean = false,
    val myScore: Int,
    val otherScore: Int,
    val partner: MatchHistoryPlayer? = null,
    val opponents: List<MatchHistoryPlayer> = emptyList(),
)

/** GET /api/lobby/history/me: do mais recente para o mais antigo. [next] vai em `?cursor=` para pedir mais; `null` = acabou. */
@Serializable
data class MatchHistoryView(
    val totals: MatchHistoryTotals = MatchHistoryTotals(),
    val games: List<MatchHistoryGame> = emptyList(),
    val next: String? = null,
)
