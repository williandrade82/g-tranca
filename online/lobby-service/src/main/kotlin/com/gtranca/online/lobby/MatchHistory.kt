package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.LobbyLimits
import com.gtranca.online.contracts.MatchHistoryGame
import com.gtranca.online.contracts.MatchHistoryPlayer
import com.gtranca.online.contracts.MatchHistoryTotals
import com.gtranca.online.contracts.MatchHistoryView
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TogetherView
import kotlinx.serialization.json.Json
import java.sql.Connection
import javax.sql.DataSource

/** Ponto da lista a partir do qual vem os jogos mais antigos (fim do jogo, desempatado pelo id). */
data class HistoryCursor(val endedMs: Long, val matchId: String) {
    override fun toString(): String = "$endedMs~$matchId"

    companion object {
        fun parse(text: String): HistoryCursor? {
            val ms = text.substringBefore('~', "").toLongOrNull() ?: return null
            return HistoryCursor(ms, text.substringAfter('~'))
        }
    }
}

/** §18.11: o que o nivel e o ranking mostram de uma conta. */
data class Standing(
    val points: Long = 0,
    val week: Int = 0,
    val lastWeek: Int = 0,
    val totals: MatchHistoryTotals = MatchHistoryTotals(),
)

/** §18.12: um jogo que a conta levou ate o fim: as canastras limpas do lado dela e as outras contas que tambem ficaram. */
data class MissionGame(val endedMs: Long, val cleanCanastas: Int, val others: Set<String>)

/** Onde o historico dos jogos online e gravado (§18.10), com os pontos de experiencia de cada jogo (§18.11). */
interface MatchHistoryStore {
    /** Grava o jogo e soma os totais, tudo ou nada. `false` = esse jogo ja estava gravado; nada muda. */
    fun record(report: MatchResultReport): Boolean

    fun totals(accountId: String): MatchHistoryTotals

    /** Uma entrada por conta pedida, mesmo sem jogo nenhum. */
    fun standings(accountIds: Collection<String>, week: TimeSpan, lastWeek: TimeSpan): Map<String, Standing>

    /** §18.11: os jogos com resultado para as duas contas, vistos por [accountId]. */
    fun together(accountId: String, friendId: String): TogetherView

    /** §18.9: as outras contas dos jogos de [accountId] terminados desde [sinceMs], com o fim do ultimo; a mais recente primeiro. */
    fun recentPlayers(accountId: String, sinceMs: Long): List<Pair<String, Long>>

    /** §18.12: os jogos da conta terminados em [span], com resultado, sem abandono dela e com pelo menos [minMs] de duracao. */
    fun missionGames(accountId: String, span: TimeSpan, minMs: Long): List<MissionGame>

    /** Os jogos da conta, do mais recente para o mais antigo, depois de [after]. */
    fun games(accountId: String, limit: Int, after: HistoryCursor?): List<MatchHistoryGame>

    /** §18.14: troca o nome da conta em todos os jogos. */
    fun rename(accountId: String, name: String)

    /** Apaga o detalhe dos jogos terminados antes de [endedBeforeMs]; os totais ficam. */
    fun purge(endedBeforeMs: Long): Int
}

/** O jogo como a conta do assento [mine] o ve: o proprio lado primeiro, sem id de ninguem. */
private fun gameView(
    matchId: String, startedMs: Long, endedMs: Long, mode: TableMode, targetScore: Int, scores: List<Int>,
    seats: List<MatchResultSeat>, mine: Int,
): MatchHistoryGame {
    val me = seats[mine]
    fun MatchResultSeat.player() = MatchHistoryPlayer(name, robot?.name, abandoned)
    return MatchHistoryGame(
        matchId = matchId, endedMs = endedMs, durationMs = endedMs - startedMs, mode = mode, targetScore = targetScore,
        outcome = me.outcome ?: MatchOutcome.SEM_RESULTADO, abandoned = me.abandoned,
        myScore = scores[me.side], otherScore = scores[1 - me.side],
        partner = seats.filterIndexed { i, s -> i != mine && s.side == me.side }.firstOrNull()?.player(),
        opponents = seats.filter { it.side != me.side }.map { it.player() },
    )
}

/** Os lugares das contas que ja [gone] (excluidas, §18.1) ficam sem dono. */
private fun MatchResultReport.withoutAccounts(gone: (String) -> Boolean): MatchResultReport =
    copy(seats = seats.map { s -> if (s.accountId?.let(gone) == true) s.copy(accountId = null, name = REMOVED_PLAYER) else s })

/** Sem banco (desenvolvimento e testes). */
class InMemoryMatchHistoryStore : MatchHistoryStore, AccountEraser {
    private val reports = LinkedHashMap<String, MatchResultReport>()
    private val totals = HashMap<String, MatchHistoryTotals>()
    private val points = HashMap<String, Long>()
    private val gamePoints = HashMap<String, Map<String, Int>>()

    private fun pointsIn(accountId: String, span: TimeSpan): Map<MatchResultReport, Int> = reports.values.filter { it.endedMs in span }
        .mapNotNull { r -> gamePoints[r.matchId]?.get(accountId)?.let { r to it } }.toMap()

    @Synchronized
    override fun record(report: MatchResultReport): Boolean {
        if (report.matchId in reports) return false
        val scored = LevelRules.score(report) { account, rival ->
            val day = pointsIn(account, LevelRules.dayOf(report.endedMs)).keys
            DayGames(
                day.size,
                if (rival == null) 0 else day.count { r ->
                    r.rules.mode == TableMode.INDIVIDUAL &&
                        r.seats.any { it.robot == null && it.accountId == rival.accountId && it.accountId != account }
                },
            )
        }
        reports[report.matchId] = report
        gamePoints[report.matchId] = scored
        scored.forEach { (account, p) -> points.merge(account, p.toLong(), Long::plus) }
        report.seats.forEach { s ->
            val account = s.accountId ?: return@forEach
            val t = totals[account] ?: MatchHistoryTotals()
            val win = if (s.outcome == MatchOutcome.VITORIA) 1 else 0
            val loss = if (s.outcome == MatchOutcome.DERROTA) 1 else 0
            val left = if (loss == 1 && s.abandoned) 1 else 0
            totals[account] = MatchHistoryTotals(t.games + win + loss, t.wins + win, t.losses + loss, t.abandons + left)
        }
        return true
    }

    @Synchronized
    override fun totals(accountId: String): MatchHistoryTotals = totals[accountId] ?: MatchHistoryTotals()

    @Synchronized
    override fun standings(accountIds: Collection<String>, week: TimeSpan, lastWeek: TimeSpan): Map<String, Standing> =
        accountIds.associateWith { id ->
            Standing(points[id] ?: 0, pointsIn(id, week).values.sum(), pointsIn(id, lastWeek).values.sum(), totals(id))
        }

    @Synchronized
    override fun together(accountId: String, friendId: String): TogetherView {
        fun MatchResultReport.seatOf(id: String) =
            seats.firstOrNull { it.accountId == id && it.outcome != null && it.outcome != MatchOutcome.SEM_RESULTADO }
        val pairs = reports.values.mapNotNull { r -> r.seatOf(accountId)?.let { me -> r.seatOf(friendId)?.let { me to it } } }
        val (duo, versus) = pairs.partition { (me, friend) -> me.side == friend.side }
        fun MatchResultSeat.won() = outcome == MatchOutcome.VITORIA
        return TogetherView(
            myWins = versus.count { it.first.won() }, friendWins = versus.count { it.second.won() }, versusGames = versus.size,
            duoGames = duo.size, duoWins = duo.count { it.first.won() && it.second.won() },
        )
    }

    @Synchronized
    override fun recentPlayers(accountId: String, sinceMs: Long): List<Pair<String, Long>> =
        reports.values.filter { r -> r.endedMs >= sinceMs && r.seats.any { it.accountId == accountId } }
            .flatMap { r -> r.seats.mapNotNull { s -> s.accountId?.takeIf { it != accountId }?.let { it to r.endedMs } } }
            .groupBy({ it.first }, { it.second }).map { (id, ends) -> id to ends.max() }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })

    @Synchronized
    override fun missionGames(accountId: String, span: TimeSpan, minMs: Long): List<MissionGame> {
        fun MatchResultSeat.stayed() = accountId != null && !abandoned && (outcome == MatchOutcome.VITORIA || outcome == MatchOutcome.DERROTA)
        return reports.values.filter { it.endedMs in span && it.endedMs - it.startedMs >= minMs }.mapNotNull { r ->
            val stayed = r.seats.filter { it.stayed() }
            stayed.firstOrNull { it.accountId == accountId }?.let { me ->
                MissionGame(r.endedMs, me.cleanCanastas, stayed.mapNotNull { it.accountId }.toSet() - accountId)
            }
        }
    }

    @Synchronized
    override fun games(accountId: String, limit: Int, after: HistoryCursor?): List<MatchHistoryGame> =
        reports.values
            .filter { r -> r.seats.any { it.accountId == accountId } }
            .sortedWith(compareByDescending<MatchResultReport> { it.endedMs }.thenByDescending { it.matchId })
            .filter { after == null || it.endedMs < after.endedMs || (it.endedMs == after.endedMs && it.matchId < after.matchId) }
            .take(limit)
            .map { r ->
                gameView(
                    r.matchId, r.startedMs, r.endedMs, r.rules.mode, r.rules.targetScore, r.scores, r.seats,
                    r.seats.indexOfFirst { it.accountId == accountId },
                )
            }

    @Synchronized
    override fun purge(endedBeforeMs: Long): Int {
        val old = reports.values.filter { it.endedMs < endedBeforeMs }.map { it.matchId }
        old.forEach(reports::remove)
        old.forEach(gamePoints::remove)
        return old.size
    }

    @Synchronized
    override fun rename(accountId: String, name: String) =
        reports.replaceAll { _, r -> r.copy(seats = r.seats.map { if (it.accountId == accountId) it.copy(name = name) else it }) }

    /** O mesmo que [PostgresAccountEraser] faz com o historico. */
    @Synchronized
    override fun erase(accountId: String, emails: Set<String>) {
        totals.remove(accountId)
        points.remove(accountId)
        gamePoints.replaceAll { _, p -> p - accountId }
        reports.replaceAll { _, r -> r.withoutAccounts { it == accountId } }
        reports.values.removeIf { r -> r.seats.all { it.accountId == null } }
    }
}

class PostgresMatchHistoryStore(private val db: DataSource) : MatchHistoryStore {
    private val json = Json { encodeDefaults = true }

    // Um de cada vez: dois jogos da mesma conta terminando juntos nao podem ser os dois "o primeiro do dia" (§18.11).
    @Synchronized
    override fun record(report: MatchResultReport): Boolean = db.connection.use { c ->
        c.autoCommit = false
        try {
            val new = insertGame(c, report)
            if (new) {
                val points = LevelRules.score(report) { account, rival -> today(c, account, rival, report.endedMs) }
                insertSeats(c, report, points)
                addTotals(c, report, points)
            }
            c.commit()
            new
        } catch (e: Throwable) {
            c.rollback()
            throw e
        } finally {
            c.autoCommit = true
        }
    }

    private fun insertGame(c: Connection, r: MatchResultReport): Boolean = c.prepareStatement(
        "INSERT INTO lobby.jogo_online (id, mesa_id, inicio_ms, fim_ms, modo, alvo, regras, motivo, lado_vencedor, placar_0, placar_1, partidas) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING",
    ).use { st ->
        st.setString(1, r.matchId)
        st.setString(2, r.tableId)
        st.setLong(3, r.startedMs)
        st.setLong(4, r.endedMs)
        st.setString(5, r.rules.mode.name)
        st.setInt(6, r.rules.targetScore)
        st.setString(7, json.encodeToString(com.gtranca.online.contracts.TableRules.serializer(), r.rules))
        st.setString(8, r.reason.name)
        st.setObject(9, r.winnerSide)
        st.setInt(10, r.scores[0])
        st.setInt(11, r.scores[1])
        st.setInt(12, r.rounds)
        st.executeUpdate() == 1
    }

    private fun today(c: Connection, accountId: String, rival: Rival?, endedMs: Long): DayGames = c.prepareStatement(
        "SELECT count(*), count(*) FILTER (WHERE j.modo = ? AND EXISTS (SELECT 1 FROM lobby.jogo_online_assento o " +
            "WHERE o.jogo_id = a.jogo_id AND o.assento <> a.assento AND o.robo IS NULL AND o.conta_id IS NOT DISTINCT FROM ?)) " +
            "FROM lobby.jogo_online_assento a JOIN lobby.jogo_online j ON j.id = a.jogo_id " +
            "WHERE a.conta_id = ? AND a.pontos > 0 AND j.fim_ms >= ? AND j.fim_ms < ?",
    ).use { st ->
        val day = LevelRules.dayOf(endedMs)
        st.setString(1, TableMode.INDIVIDUAL.name)
        st.setString(2, rival?.accountId)
        st.setString(3, accountId)
        st.setLong(4, day.fromMs)
        st.setLong(5, day.toMs)
        st.executeQuery().use { rs ->
            rs.next()
            DayGames(rs.getInt(1), if (rival == null) 0 else rs.getInt(2))
        }
    }

    private fun insertSeats(c: Connection, r: MatchResultReport, points: Map<String, Int>) = c.prepareStatement(
        "INSERT INTO lobby.jogo_online_assento (jogo_id, assento, lado, conta_id, nome, robo, robo_nivel, resultado, abandonou, pontos, canastras_limpas) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
    ).use { st ->
        r.seats.forEachIndexed { i, s ->
            st.setString(1, r.matchId)
            st.setInt(2, i)
            st.setInt(3, s.side)
            st.setString(4, s.accountId)
            st.setString(5, s.name)
            st.setString(6, s.robot?.name)
            st.setString(7, s.robotLevel?.name)
            st.setString(8, s.outcome?.name)
            st.setBoolean(9, s.abandoned)
            st.setInt(10, points[s.accountId] ?: 0)
            st.setInt(11, s.cleanCanastas)
            st.addBatch()
        }
        st.executeBatch()
        Unit
    }

    private fun addTotals(c: Connection, r: MatchResultReport, points: Map<String, Int>) = c.prepareStatement(
        "INSERT INTO lobby.jogo_online_total AS t (conta_id, vitorias, derrotas, abandonos, pontos) VALUES (?, ?, ?, ?, ?) " +
            "ON CONFLICT (conta_id) DO UPDATE SET vitorias = t.vitorias + EXCLUDED.vitorias, " +
            "derrotas = t.derrotas + EXCLUDED.derrotas, abandonos = t.abandonos + EXCLUDED.abandonos, pontos = t.pontos + EXCLUDED.pontos",
    ).use { st ->
        // Em ordem de conta: dois jogos terminando juntos com as mesmas contas nao travam um ao outro.
        r.seats.filter { it.accountId != null && it.outcome != null && it.outcome != MatchOutcome.SEM_RESULTADO }
            .sortedBy { it.accountId }
            .forEach { s ->
                val lost = s.outcome == MatchOutcome.DERROTA
                st.setString(1, s.accountId)
                st.setInt(2, if (lost) 0 else 1)
                st.setInt(3, if (lost) 1 else 0)
                st.setInt(4, if (lost && s.abandoned) 1 else 0)
                st.setInt(5, points[s.accountId] ?: 0)
                st.executeUpdate()
            }
    }

    override fun totals(accountId: String): MatchHistoryTotals = db.connection.use { c ->
        c.prepareStatement("SELECT vitorias, derrotas, abandonos FROM lobby.jogo_online_total WHERE conta_id = ?").use { st ->
            st.setString(1, accountId)
            st.executeQuery().use { rs ->
                if (!rs.next()) MatchHistoryTotals()
                else MatchHistoryTotals(rs.getInt(1) + rs.getInt(2), rs.getInt(1), rs.getInt(2), rs.getInt(3))
            }
        }
    }

    override fun standings(accountIds: Collection<String>, week: TimeSpan, lastWeek: TimeSpan): Map<String, Standing> = db.connection.use { c ->
        val found = c.prepareStatement(
            "SELECT t.conta_id, t.pontos, t.vitorias, t.derrotas, t.abandonos, COALESCE(s.atual, 0), COALESCE(s.passada, 0) " +
                "FROM lobby.jogo_online_total t LEFT JOIN (SELECT a.conta_id, sum(a.pontos) FILTER (WHERE j.fim_ms >= ?) AS atual, " +
                "sum(a.pontos) FILTER (WHERE j.fim_ms < ?) AS passada FROM lobby.jogo_online_assento a JOIN lobby.jogo_online j ON j.id = a.jogo_id " +
                "WHERE a.conta_id = ANY (?) AND j.fim_ms >= ? AND j.fim_ms < ? GROUP BY a.conta_id) s ON s.conta_id = t.conta_id " +
                "WHERE t.conta_id = ANY (?)",
        ).use { st ->
            val ids = c.createArrayOf("text", accountIds.toTypedArray())
            st.setLong(1, week.fromMs)
            st.setLong(2, week.fromMs) // a semana passada termina onde a atual comeca
            st.setArray(3, ids)
            st.setLong(4, lastWeek.fromMs)
            st.setLong(5, week.toMs)
            st.setArray(6, ids)
            st.executeQuery().use { rs ->
                buildMap {
                    while (rs.next()) {
                        val wins = rs.getInt(3)
                        val losses = rs.getInt(4)
                        val totals = MatchHistoryTotals(wins + losses, wins, losses, rs.getInt(5))
                        put(rs.getString(1), Standing(rs.getLong(2), rs.getInt(6), rs.getInt(7), totals))
                    }
                }
            }
        }
        accountIds.associateWith { found[it] ?: Standing() }
    }

    override fun together(accountId: String, friendId: String): TogetherView = db.connection.use { c ->
        c.prepareStatement(
            "SELECT count(*) FILTER (WHERE e.lado <> o.lado AND e.resultado = 'VITORIA'), " +
                "count(*) FILTER (WHERE e.lado <> o.lado AND o.resultado = 'VITORIA'), count(*) FILTER (WHERE e.lado <> o.lado), " +
                "count(*) FILTER (WHERE e.lado = o.lado), " +
                "count(*) FILTER (WHERE e.lado = o.lado AND e.resultado = 'VITORIA' AND o.resultado = 'VITORIA') " +
                "FROM lobby.jogo_online_assento e JOIN lobby.jogo_online_assento o ON o.jogo_id = e.jogo_id " +
                "WHERE e.conta_id = ? AND o.conta_id = ? AND e.resultado IN ('VITORIA', 'DERROTA') AND o.resultado IN ('VITORIA', 'DERROTA')",
        ).use { st ->
            st.setString(1, accountId)
            st.setString(2, friendId)
            st.executeQuery().use { rs ->
                rs.next()
                TogetherView(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5))
            }
        }
    }

    override fun recentPlayers(accountId: String, sinceMs: Long): List<Pair<String, Long>> = db.connection.use { c ->
        c.prepareStatement(
            "SELECT o.conta_id, max(j.fim_ms) FROM lobby.jogo_online_assento e JOIN lobby.jogo_online j ON j.id = e.jogo_id " +
                "JOIN lobby.jogo_online_assento o ON o.jogo_id = e.jogo_id AND o.conta_id <> e.conta_id " +
                "WHERE e.conta_id = ? AND j.fim_ms >= ? GROUP BY o.conta_id ORDER BY 2 DESC, 1",
        ).use { st ->
            st.setString(1, accountId)
            st.setLong(2, sinceMs)
            st.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1) to rs.getLong(2)) } }
        }
    }

    override fun missionGames(accountId: String, span: TimeSpan, minMs: Long): List<MissionGame> = db.connection.use { c ->
        c.prepareStatement(
            "SELECT j.fim_ms, e.canastras_limpas, array_remove(array_agg(o.conta_id), NULL) FROM lobby.jogo_online_assento e " +
                "JOIN lobby.jogo_online j ON j.id = e.jogo_id LEFT JOIN lobby.jogo_online_assento o ON o.jogo_id = e.jogo_id " +
                "AND o.assento <> e.assento AND NOT o.abandonou AND o.resultado IN ('VITORIA', 'DERROTA') " +
                "WHERE e.conta_id = ? AND NOT e.abandonou AND e.resultado IN ('VITORIA', 'DERROTA') " +
                "AND j.fim_ms >= ? AND j.fim_ms < ? AND j.fim_ms - j.inicio_ms >= ? GROUP BY j.id, j.fim_ms, e.canastras_limpas",
        ).use { st ->
            st.setString(1, accountId)
            st.setLong(2, span.fromMs)
            st.setLong(3, span.toMs)
            st.setLong(4, minMs)
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        val others = (rs.getArray(3).array as Array<*>).map { it as String }.toSet()
                        add(MissionGame(rs.getLong(1), rs.getInt(2), others))
                    }
                }
            }
        }
    }

    private class GameRow(val id: String, val startedMs: Long, val endedMs: Long, val mode: TableMode, val target: Int, val scores: List<Int>)

    override fun games(accountId: String, limit: Int, after: HistoryCursor?): List<MatchHistoryGame> = db.connection.use { c ->
        val rows = c.prepareStatement(
            "SELECT j.id, j.inicio_ms, j.fim_ms, j.modo, j.alvo, j.placar_0, j.placar_1 FROM lobby.jogo_online j " +
                "WHERE j.id IN (SELECT jogo_id FROM lobby.jogo_online_assento WHERE conta_id = ?) " +
                (if (after != null) "AND (j.fim_ms, j.id COLLATE \"C\") < (?, ?) " else "") +
                "ORDER BY j.fim_ms DESC, j.id COLLATE \"C\" DESC LIMIT ?",
        ).use { st ->
            var n = 1
            st.setString(n++, accountId)
            if (after != null) {
                st.setLong(n++, after.endedMs)
                st.setString(n++, after.matchId)
            }
            st.setInt(n, limit)
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(
                            GameRow(
                                rs.getString(1), rs.getLong(2), rs.getLong(3), TableMode.valueOf(rs.getString(4)), rs.getInt(5),
                                listOf(rs.getInt(6), rs.getInt(7)),
                            ),
                        )
                    }
                }
            }
        }
        if (rows.isEmpty()) return@use emptyList()
        val seats = seatsOf(c, rows.map { it.id })
        rows.map { g ->
            val s = seats.getValue(g.id)
            gameView(g.id, g.startedMs, g.endedMs, g.mode, g.target, g.scores, s, s.indexOfFirst { it.accountId == accountId })
        }
    }

    private fun seatsOf(c: Connection, ids: List<String>): Map<String, List<MatchResultSeat>> = c.prepareStatement(
        "SELECT jogo_id, lado, conta_id, nome, robo, resultado, abandonou FROM lobby.jogo_online_assento " +
            "WHERE jogo_id = ANY (?) ORDER BY jogo_id, assento",
    ).use { st ->
        st.setArray(1, c.createArrayOf("text", ids.toTypedArray()))
        st.executeQuery().use { rs ->
            val out = HashMap<String, MutableList<MatchResultSeat>>()
            while (rs.next()) {
                out.getOrPut(rs.getString(1)) { mutableListOf() } += MatchResultSeat(
                    side = rs.getInt(2), accountId = rs.getString(3), name = rs.getString(4),
                    robot = rs.getString(5)?.let { com.gtranca.online.contracts.BotProfile.valueOf(it) },
                    outcome = rs.getString(6)?.let(MatchOutcome::valueOf), abandoned = rs.getBoolean(7),
                )
            }
            out
        }
    }

    override fun rename(accountId: String, name: String): Unit = db.connection.use { c ->
        c.prepareStatement("UPDATE lobby.jogo_online_assento SET nome = ? WHERE conta_id = ?").use { st ->
            st.setString(1, name)
            st.setString(2, accountId)
            st.executeUpdate()
        }
    }

    override fun purge(endedBeforeMs: Long): Int = db.connection.use { c ->
        c.prepareStatement("DELETE FROM lobby.jogo_online WHERE fim_ms < ?").use { st ->
            st.setLong(1, endedBeforeMs)
            st.executeUpdate()
        }
    }
}

/** Historico dos jogos online (§18.10): quem apura e o game-service; aqui so se confere, grava e mostra ao dono. */
class MatchHistory(
    private val store: MatchHistoryStore,
    /** A conta ainda existe? O resumo pode chegar depois de ela ter sido excluida (§18.1): quem desistiu nao espera o fim do jogo. */
    private val exists: (String) -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis,
) {

    fun record(report: MatchResultReport) {
        fun bad(text: String): Nothing = lobbyError(ErrorCode.REQUISICAO_INVALIDA, text, 400)
        if (report.matchId.isBlank() || report.matchId.length > MAX_ID) bad("Jogo sem identificador.")
        if (report.tableId.length > MAX_ID) bad("Mesa inválida.")
        if (report.scores.size != 2 || report.winnerSide.let { it != null && it !in 0..1 }) bad("Placar inválido.")
        if (report.seats.size != report.rules.mode.seats || report.seats.any { it.side !in 0..1 }) bad("Lugares inválidos.")
        if (report.rules.rulesJson.length > LobbyLimits.MAX_RULES_JSON) bad("Regras grandes demais.")
        if (report.endedMs < report.startedMs) bad("Horário inválido.")
        if (report.seats.any { it.cleanCanastas < 0 }) bad("Canastras inválidas.")
        val accounts = report.seats.mapNotNull { it.accountId }
        if (accounts.any { !AccountLimits.isAccountId(it) } || accounts.toSet().size != accounts.size) bad("Conta inválida.")
        val known = report.withoutAccounts { !exists(it) }
        if (known.seats.all { it.accountId == null }) return // so convidados: nao ha historico de ninguem para guardar
        store.record(known)
    }

    fun of(accountId: String, cursor: String?): MatchHistoryView {
        if (!AccountLimits.isAccountId(accountId)) {
            lobbyError(ErrorCode.SEM_PERMISSAO, "Crie uma conta para guardar os seus jogos online.", 403)
        }
        val after = cursor?.let { HistoryCursor.parse(it) ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Página inválida.", 400) }
        val games = store.games(accountId, PAGE + 1, after)
        val page = games.take(PAGE)
        return MatchHistoryView(
            store.totals(accountId), page,
            next = if (games.size > PAGE) page.last().let { HistoryCursor(it.endedMs, it.matchId).toString() } else null,
        )
    }

    /** §18.11: pontos, semana e vitorias de cada conta, com a semana do relogio do servidor. */
    fun standings(accountIds: Collection<String>): Map<String, Standing> = clock().let { now ->
        store.standings(accountIds, LevelRules.weekOf(now), LevelRules.weekOf(now, back = 1))
    }

    /** §18.11: os jogos entre a conta e um amigo; quem chama confere a amizade. */
    fun together(accountId: String, friendId: String): TogetherView = store.together(accountId, friendId)

    /** §18.9 "Jogou com voce ha pouco"; quem chama tira quem nao pode aparecer. */
    fun recentPlayers(accountId: String): List<Pair<String, Long>> = store.recentPlayers(accountId, clock() - RECENT_MS)

    fun purgeOld(): Int = store.purge(clock() - KEEP_MS)

    companion object {
        const val PAGE = 20
        const val RECENT_MS = 7L * 24 * 3_600_000L

        /** 12 meses de detalhe (§18.10); os totais ficam. */
        const val KEEP_MS = 365L * 24 * 3_600_000L
        const val PURGE_EVERY_MS = 6 * 3_600_000L
        private const val MAX_ID = 100
    }
}
