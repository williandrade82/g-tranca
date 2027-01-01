package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/**
 * game -> lobby (Fase 5, docs/plano-xp.md): notas de desempenho (0..100) das decisoes do assento humano de um
 * Jogo online que terminou ([matchId], UNICO por jogo, nunca o id da mesma mesa que hospeda jogos sucessivos -
 * ver `MatchSession.xpMatchId`), pela regua do Medio ([medium]) e do Dificil ([hard], `:ai`,
 * `MediumBot.evaluate`/`HardBot.evaluate`) - a mesma formula do app local (`XpRepository.kt`, `:data`),
 * recalculada aqui porque o servidor nunca confia no cliente (§18.3). So decisoes avaliaveis entram (V1 da
 * formula); cada lista pode vir vazia (jogo so com decisoes forcadas numa das reguas, ou a avaliacao do Dificil
 * ainda em segundo plano - caso raro). A conta é a da URL (`/internal/xp/accounts/{id}/report`), não um campo
 * aqui. Idempotente por (conta, [matchId]) no lobby: reenviar o mesmo jogo (nova tentativa de rede) não conta
 * duas vezes na média móvel.
 */
@Serializable
data class XpMatchReportRequest(
    val matchId: String,
    val medium: List<Double> = emptyList(),
    val hard: List<Double> = emptyList(),
)

/**
 * GET /api/lobby/xp/me (Fase 5): nível de desempenho da PRÓPRIA conta no SERVIDOR (só Jogos online, verificados
 * pelo game-service) - um dado DIFERENTE e SEPARADO do nível local do aparelho (`:data`, `XpRepository.kt`); os
 * dois NUNCA se somam (decisão do usuário, 01/12/2026, "Fronteira de confiança" em `docs/plano-xp.md`). `null`
 * nos três campos = a conta nunca teve uma decisão avaliável reportada ainda.
 */
@Serializable
data class XpLevelView(
    val mediumLevel: Double? = null,
    val hardLevel: Double? = null,
    /** Mesma regra de `XpState.stars` (`:data`); `null` sem XP nenhuma ainda (os dois níveis nulos). */
    val stars: Int? = null,
    /** §18.11: nível por experiência, diferente das estrelas. `null` = servidor de versão anterior. */
    val progress: PlayerLevelView? = null,
)

/** §18.11: [level] começa em 1 e só sobe; faltam [levelSize] - [intoLevel] pontos para o próximo. */
@Serializable
data class PlayerLevelView(val level: Int, val points: Long, val intoLevel: Int, val levelSize: Int)

/** Uma linha do ranking entre amigos (§18.11), só com dados do SERVIDOR, nunca os locais. */
@Serializable
data class XpRankingEntry(
    val accountId: String,
    val name: String,
    val mediumLevel: Double? = null,
    val hardLevel: Double? = null,
    val stars: Int? = null,
    val photoUrl: String? = null,
    /** `null` = servidor de versão anterior. */
    val level: Int? = null,
    val weekPoints: Int = 0,
    val lastWeekPoints: Int = 0,
    /** Jogos com resultado (§18.10); inclui os [wins]. */
    val games: Int = 0,
    val wins: Int = 0,
)

/** §18.11: jogos entre a própria conta e um amigo nos últimos 12 meses, só os que tiveram resultado para os dois. */
@Serializable
data class TogetherView(
    /** Em lados opostos. */
    val myWins: Int = 0,
    val friendWins: Int = 0,
    val versusGames: Int = 0,
    /** Do mesmo lado; [duoWins] = os dois venceram. */
    val duoGames: Int = 0,
    val duoWins: Int = 0,
)

/** GET /api/lobby/friends/{id} (§18.11, telas-app 3.21f): a página de um amigo. */
@Serializable
data class FriendPageView(
    val friend: XpRankingEntry,
    val online: Boolean = false,
    val together: TogetherView = TogetherView(),
    val playing: Boolean = false,
)

/**
 * GET /api/lobby/xp/ranking (Fase 5, telas-app 3.21a "Amigos"): a própria conta ([me], para comparação - não
 * repetida dentro de [friends]) e os amigos, já ordenados pelo nível do SERVIDOR (estrelas, depois Difícil,
 * depois Médio; sem XP nenhuma por último).
 */
@Serializable
data class XpRankingView(
    val me: XpRankingEntry,
    val friends: List<XpRankingEntry> = emptyList(),
)
