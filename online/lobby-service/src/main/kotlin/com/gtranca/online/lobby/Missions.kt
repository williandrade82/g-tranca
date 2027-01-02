package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.MissionIds
import com.gtranca.online.contracts.MissionView
import com.gtranca.online.contracts.MissionsView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

/** §18.12: a tabela das missoes. Mudar um valor aqui nao exige app novo. */
enum class Mission(val id: String, val weekly: Boolean, val target: Int, val coins: Long = 0, val boosters: Int = 0) {
    FINISH_GAME(MissionIds.FINISH_GAME, weekly = false, target = 1, coins = 100),
    PLAY_WITH_FRIEND(MissionIds.PLAY_WITH_FRIEND, weekly = true, target = 2, boosters = 10),
    CLEAN_CANASTAS(MissionIds.CLEAN_CANASTAS, weekly = true, target = 3, coins = 200),
}

data class MissionClaim(val mission: String, val period: String)

/** O que cada conta ja recebeu, so para mostrar: quem impede pagar duas vezes e o livro-razao da economia. */
interface MissionClaimStore {
    fun of(accountId: String): Set<MissionClaim>
    fun add(accountId: String, claim: MissionClaim, atMs: Long)
    fun purge(beforeMs: Long): Int
}

/** Sem banco (desenvolvimento e testes). */
class InMemoryMissionClaimStore : MissionClaimStore {
    private val claims = ConcurrentHashMap<Pair<String, MissionClaim>, Long>()
    override fun of(accountId: String) = claims.keys.filter { it.first == accountId }.map { it.second }.toSet()
    override fun add(accountId: String, claim: MissionClaim, atMs: Long) {
        claims.putIfAbsent(accountId to claim, atMs)
    }
    override fun purge(beforeMs: Long): Int = claims.entries.filter { it.value < beforeMs }.onEach { claims.remove(it.key) }.size
}

class PostgresMissionClaimStore(private val db: DataSource) : MissionClaimStore {
    override fun of(accountId: String): Set<MissionClaim> = db.connection.use { c ->
        c.prepareStatement("SELECT missao, periodo FROM lobby.missao_recebida WHERE conta_id = ?").use { st ->
            st.setString(1, accountId)
            st.executeQuery().use { rs -> buildSet { while (rs.next()) add(MissionClaim(rs.getString(1), rs.getString(2))) } }
        }
    }

    override fun add(accountId: String, claim: MissionClaim, atMs: Long): Unit = db.connection.use { c ->
        c.prepareStatement("INSERT INTO lobby.missao_recebida (conta_id, missao, periodo, recebida_ms) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING").use { st ->
            st.setString(1, accountId)
            st.setString(2, claim.mission)
            st.setString(3, claim.period)
            st.setLong(4, atMs)
            st.executeUpdate()
        }
    }

    override fun purge(beforeMs: Long): Int = db.connection.use { c ->
        c.prepareStatement("DELETE FROM lobby.missao_recebida WHERE recebida_ms < ?").use { st ->
            st.setLong(1, beforeMs)
            st.executeUpdate()
        }
    }
}

/** Credita na economia, uma vez por [key]. Lanca [EconomyGatewayException] se ela nao confirmou. */
fun interface MissionPayer {
    suspend fun pay(accountId: String, key: String, coins: Long, boosterId: String?, quantity: Int)
}

/** Missoes (§18.12): o progresso sai do historico que o servidor apurou; a recompensa, da economia. */
class Missions(
    private val history: MatchHistoryStore,
    private val claims: MissionClaimStore,
    /** `null` = sem economia (desenvolvimento): as missoes aparecem, mas nao pagam. */
    private val payer: MissionPayer?,
    private val friendsOf: (String) -> Collection<String>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Bloqueia (banco). */
    fun of(accountId: String): MissionsView {
        if (!AccountLimits.isAccountId(accountId)) {
            lobbyError(ErrorCode.SEM_PERMISSAO, "Crie uma conta para ter missões.", 403)
        }
        val now = clock()
        // A semana passada inteira cobre tambem o dia de ontem.
        val games = history.missionGames(accountId, TimeSpan(LevelRules.weekOf(now, back = 1).fromMs, LevelRules.dayOf(now).toMs), LevelRules.MIN_DURATION_MS)
        val friends = friendsOf(accountId).toSet()
        val claimed = claims.of(accountId)
        fun view(mission: Mission, back: Long): MissionView {
            val span = if (mission.weekly) LevelRules.weekOf(now, back) else LevelRules.dayOf(now, back)
            val period = (if (mission.weekly) "S" else "D") + LevelRules.dateOf(span.fromMs)
            val inSpan = games.filter { it.endedMs in span }
            val done = when (mission) {
                Mission.FINISH_GAME -> inSpan.size
                Mission.PLAY_WITH_FRIEND -> inSpan.count { g -> g.others.any { it in friends } }
                Mission.CLEAN_CANASTAS -> inSpan.sumOf { it.cleanCanastas }
            }
            val paid = MissionClaim(mission.id, period) in claimed
            return MissionView(
                mission.id, period, mission.weekly,
                // Recebida fica completa mesmo que a amizade que contou tenha sido desfeita.
                progress = if (paid) mission.target else done.coerceAtMost(mission.target),
                target = mission.target, coins = mission.coins,
                boosterId = if (mission.boosters > 0) boosterFor(accountId, period) else null, boosters = mission.boosters,
                claimed = paid, past = back > 0,
            )
        }
        val open = Mission.entries.map { view(it, 1) }.filter { !it.claimed && it.progress >= it.target }
        return MissionsView(open + Mission.entries.map { view(it, 0) })
    }

    suspend fun claim(accountId: String, id: String, period: String): MissionsView {
        val before = withContext(Dispatchers.IO) { of(accountId) }
        val mission = before.missions.firstOrNull { it.id == id && it.period == period }
        if (mission == null) {
            // A do periodo anterior some da lista ao ser recebida: repetir o pedido dela tambem da certo.
            if (withContext(Dispatchers.IO) { MissionClaim(id, period) in claims.of(accountId) }) return before
            lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Essa missão já acabou.", 409)
        }
        if (mission.claimed) return before
        if (mission.progress < mission.target) lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Essa missão ainda não foi cumprida.", 409)
        val unavailable = "Não foi possível entregar a recompensa agora. Tente de novo."
        val pay = payer ?: lobbyError(ErrorCode.SERVICO_INDISPONIVEL, unavailable, 503)
        try {
            pay.pay(accountId, "$id-$period", mission.coins, mission.boosterId, mission.boosters)
        } catch (e: EconomyGatewayException) {
            lobbyError(ErrorCode.SERVICO_INDISPONIVEL, unavailable, 503)
        }
        return withContext(Dispatchers.IO) {
            claims.add(accountId, MissionClaim(id, period), clock())
            of(accountId)
        }
    }

    fun purgeOld(): Int = claims.purge(clock() - KEEP_MS)

    /** O sorteio (§18.12) e fixo por conta e semana: o jogador ve o tipo antes e repetir o pedido nao o troca. */
    private fun boosterFor(accountId: String, period: String): String = BOOSTERS[Math.floorMod("$accountId/$period".hashCode(), BOOSTERS.size)]

    private companion object {
        /** O catalogo de §17.1 (o lobby nao depende do motor; a economia recusa id fora do catalogo). */
        val BOOSTERS = listOf("b1", "b2", "b3", "b4")

        /** Bem mais que as duas semanas em que uma missao aparece. */
        const val KEEP_MS = 60L * 24 * 3_600_000L
    }
}
