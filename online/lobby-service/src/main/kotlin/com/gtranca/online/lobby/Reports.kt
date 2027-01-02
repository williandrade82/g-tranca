package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.ReportLimits
import com.gtranca.online.contracts.ReportOutcome
import com.gtranca.online.contracts.ReportReason
import com.gtranca.online.contracts.ReportStatus
import java.security.MessageDigest
import java.sql.Connection
import java.sql.ResultSet
import java.util.Locale
import javax.sql.DataSource

/** Uma denuncia como foi guardada (§18.14). */
data class Report(
    val id: Long,
    val createdMs: Long,
    val reporterId: String?,
    val reporterName: String,
    val playerId: String,
    val playerName: String,
    val photo: String?,
    val reason: ReportReason,
    val text: String,
    val decidedMs: Long? = null,
    val outcome: ReportOutcome? = null,
)

enum class RemovedContent { NOME, FOTO }

/** Denuncias, conteudo apagado pela equipe e aceite dos termos (§18.14). As chamadas bloqueiam (banco). */
interface ReportStore {
    /** `false` = este jogador ja tem uma denuncia esperando contra o mesmo. [Report.id] e ignorado. */
    fun add(report: Report): Boolean
    fun find(id: Long): Report?

    /** Esperando: da mais antiga para a mais nova; decididas: da decisao mais recente para a mais antiga. */
    fun list(status: ReportStatus, limit: Int, offset: Int): Pair<Int, List<Report>>
    fun waiting(): Int
    fun waitingAgainst(playerIds: Collection<String>): Map<String, Int>

    /** So decide quem ainda espera. */
    fun decide(id: Long, outcome: ReportOutcome, nowMs: Long)

    fun markRemoved(playerId: String, type: RemovedContent, digest: String, nowMs: Long)
    fun removed(playerId: String): Set<Pair<RemovedContent, String>>
    fun acceptTerms(playerId: String, version: Int, nowMs: Long)

    /** §18.1 "Excluir a conta". */
    fun erase(accountId: String)

    /** Decididas antes de [beforeMs]; e o que sobrou de convidados, que nao duram. */
    fun purge(beforeMs: Long): Int
}

/** Sem banco (desenvolvimento e testes). */
class InMemoryReportStore : ReportStore {
    private val reports = LinkedHashMap<Long, Report>()
    private val removed = HashMap<Triple<String, RemovedContent, String>, Long>()
    private val terms = HashMap<Pair<String, Int>, Long>()
    private var lastId = 0L

    @Synchronized
    override fun add(report: Report): Boolean {
        if (reports.values.any { it.decidedMs == null && it.reporterId == report.reporterId && it.playerId == report.playerId }) return false
        reports[++lastId] = report.copy(id = lastId)
        return true
    }

    @Synchronized
    override fun find(id: Long) = reports[id]

    @Synchronized
    override fun list(status: ReportStatus, limit: Int, offset: Int): Pair<Int, List<Report>> {
        val all = when (status) {
            ReportStatus.ESPERANDO -> reports.values.filter { it.decidedMs == null }.sortedBy { it.id }
            ReportStatus.DECIDIDA -> reports.values.filter { it.decidedMs != null }.sortedWith(compareByDescending<Report> { it.decidedMs }.thenByDescending { it.id })
        }
        return all.size to all.drop(offset).take(limit)
    }

    @Synchronized
    override fun waiting() = reports.values.count { it.decidedMs == null }

    @Synchronized
    override fun waitingAgainst(playerIds: Collection<String>) =
        reports.values.filter { it.decidedMs == null && it.playerId in playerIds }.groupingBy { it.playerId }.eachCount()

    @Synchronized
    override fun decide(id: Long, outcome: ReportOutcome, nowMs: Long) {
        reports.computeIfPresent(id) { _, r -> if (r.decidedMs == null) r.copy(decidedMs = nowMs, outcome = outcome) else r }
    }

    @Synchronized
    override fun markRemoved(playerId: String, type: RemovedContent, digest: String, nowMs: Long) {
        removed.putIfAbsent(Triple(playerId, type, digest), nowMs)
    }

    @Synchronized
    override fun removed(playerId: String) = removed.keys.filter { it.first == playerId }.map { it.second to it.third }.toSet()

    @Synchronized
    override fun acceptTerms(playerId: String, version: Int, nowMs: Long) {
        terms.putIfAbsent(playerId to version, nowMs)
    }

    @Synchronized
    override fun erase(accountId: String) {
        reports.values.removeIf { it.playerId == accountId }
        reports.replaceAll { _, r -> if (r.reporterId == accountId) r.copy(reporterId = null, reporterName = REMOVED_PLAYER) else r }
        removed.keys.removeIf { it.first == accountId }
        terms.keys.removeIf { it.first == accountId }
    }

    @Synchronized
    override fun purge(beforeMs: Long): Int {
        val before = reports.size
        reports.values.removeIf { (it.decidedMs ?: Long.MAX_VALUE) < beforeMs }
        removed.entries.removeIf { !AccountLimits.isAccountId(it.key.first) && it.value < beforeMs }
        terms.entries.removeIf { !AccountLimits.isAccountId(it.key.first) && it.value < beforeMs }
        return before - reports.size
    }
}

class PostgresReportStore(private val db: DataSource) : ReportStore {
    override fun add(report: Report): Boolean = db.connection.use { c ->
        c.update(
            "INSERT INTO lobby.denuncia (criada_ms, de_id, de_nome, jogador_id, jogador_nome, foto, motivo, texto) VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (de_id, jogador_id) WHERE decidida_ms IS NULL DO NOTHING",
            report.createdMs, report.reporterId, report.reporterName, report.playerId, report.playerName, report.photo, report.reason.name, report.text,
        ) == 1
    }

    override fun find(id: Long): Report? = db.connection.use { c -> c.query("$SELECT WHERE id = ?", id) { it.report() }.singleOrNull() }

    override fun list(status: ReportStatus, limit: Int, offset: Int): Pair<Int, List<Report>> = db.connection.use { c ->
        val (where, order) = when (status) {
            ReportStatus.ESPERANDO -> "decidida_ms IS NULL" to "id"
            ReportStatus.DECIDIDA -> "decidida_ms IS NOT NULL" to "decidida_ms DESC, id DESC"
        }
        c.query("SELECT count(*) FROM lobby.denuncia WHERE $where") { it.getInt(1) }.single() to
            c.query("$SELECT WHERE $where ORDER BY $order LIMIT ? OFFSET ?", limit, offset) { it.report() }
    }

    override fun waiting(): Int = db.connection.use { c -> c.query("SELECT count(*) FROM lobby.denuncia WHERE decidida_ms IS NULL") { it.getInt(1) }.single() }

    override fun waitingAgainst(playerIds: Collection<String>): Map<String, Int> = db.connection.use { c ->
        c.query(
            "SELECT jogador_id, count(*) FROM lobby.denuncia WHERE decidida_ms IS NULL AND jogador_id = ANY (?) GROUP BY jogador_id",
            c.createArrayOf("text", playerIds.toTypedArray()),
        ) { it.getString(1) to it.getInt(2) }.toMap()
    }

    override fun decide(id: Long, outcome: ReportOutcome, nowMs: Long): Unit = db.connection.use { c ->
        c.update(
            "UPDATE lobby.denuncia SET decidida_ms = ?, nome_apagado = ?, foto_apagada = ?, conta_bloqueada = ? WHERE id = ? AND decidida_ms IS NULL",
            nowMs, outcome.nameRemoved, outcome.photoRemoved, outcome.blocked, id,
        )
    }

    override fun markRemoved(playerId: String, type: RemovedContent, digest: String, nowMs: Long): Unit = db.connection.use { c ->
        c.update(
            "INSERT INTO lobby.conteudo_apagado (jogador_id, tipo, resumo, apagado_ms) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
            playerId, type.name, digest, nowMs,
        )
    }

    override fun removed(playerId: String): Set<Pair<RemovedContent, String>> = db.connection.use { c ->
        c.query("SELECT tipo, resumo FROM lobby.conteudo_apagado WHERE jogador_id = ?", playerId) { RemovedContent.valueOf(it.getString(1)) to it.getString(2) }.toSet()
    }

    override fun acceptTerms(playerId: String, version: Int, nowMs: Long): Unit = db.connection.use { c ->
        c.update("INSERT INTO lobby.termos_aceite (jogador_id, versao, aceito_ms) VALUES (?, ?, ?) ON CONFLICT DO NOTHING", playerId, version, nowMs)
    }

    override fun erase(accountId: String): Unit = db.connection.use { c ->
        c.update("DELETE FROM lobby.denuncia WHERE jogador_id = ?", accountId)
        c.update("UPDATE lobby.denuncia SET de_id = NULL, de_nome = ? WHERE de_id = ?", REMOVED_PLAYER, accountId)
        c.update("DELETE FROM lobby.conteudo_apagado WHERE jogador_id = ?", accountId)
        c.update("DELETE FROM lobby.termos_aceite WHERE jogador_id = ?", accountId)
    }

    override fun purge(beforeMs: Long): Int = db.connection.use { c ->
        c.update("DELETE FROM lobby.conteudo_apagado WHERE apagado_ms < ? AND $GUEST", beforeMs)
        c.update("DELETE FROM lobby.termos_aceite WHERE aceito_ms < ? AND $GUEST", beforeMs)
        c.update("DELETE FROM lobby.denuncia WHERE decidida_ms < ?", beforeMs)
    }

    private fun ResultSet.report(): Report {
        val decided = getLong("decidida_ms").takeUnless { wasNull() }
        return Report(
            getLong("id"), getLong("criada_ms"), getString("de_id"), getString("de_nome"), getString("jogador_id"), getString("jogador_nome"),
            getString("foto"), ReportReason.valueOf(getString("motivo")), getString("texto"), decided,
            decided?.let { ReportOutcome(getBoolean("nome_apagado"), getBoolean("foto_apagada"), getBoolean("conta_bloqueada")) },
        )
    }

    private fun Connection.update(sql: String, vararg args: Any?): Int = prepareStatement(sql).use { st ->
        args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
        st.executeUpdate()
    }

    private fun <T> Connection.query(sql: String, vararg args: Any?, row: (ResultSet) -> T): List<T> = prepareStatement(sql).use { st ->
        args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
        st.executeQuery().use { rs -> buildList { while (rs.next()) add(row(rs)) } }
    }

    private companion object {
        const val SELECT = "SELECT * FROM lobby.denuncia"
        const val GUEST = "left(jogador_id, 2) NOT IN ('${AccountLimits.EMAIL_ID_PREFIX}', '${AccountLimits.GOOGLE_ID_PREFIX}')"
    }
}

/** Regras das denuncias que nao dependem de quem esta na mesa (isso e com [LobbyDeps.report]). */
class Reports(private val store: ReportStore, private val clock: () -> Long = System::currentTimeMillis) {
    /** Texto livre vindo do app: sem caracteres de controle e dentro do limite. */
    fun cleanText(raw: String): String =
        raw.filterNot { it.isISOControl() && it != '\n' }.trim().also {
            if (it.length > ReportLimits.MAX_TEXT) lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Texto grande demais.", 400)
        }

    fun isRemovedName(playerId: String, name: String) = (RemovedContent.NOME to nameDigest(name)) in store.removed(playerId)
    fun isRemovedPhoto(playerId: String, photo: String) = (RemovedContent.FOTO to digest(photo.trim())) in store.removed(playerId)

    /** O que foi apagado, por tipo, para o aviso ao jogador. */
    fun removedTypes(playerId: String): Set<RemovedContent> = store.removed(playerId).map { it.first }.toSet()

    fun markNames(playerId: String, names: Collection<String>) =
        names.filter { it != DEFAULT_NAME }.forEach { store.markRemoved(playerId, RemovedContent.NOME, nameDigest(it), clock()) }

    fun markPhotos(playerId: String, photos: Collection<String>) =
        photos.forEach { store.markRemoved(playerId, RemovedContent.FOTO, digest(it.trim()), clock()) }

    fun purgeOld(): Int = store.purge(clock() - KEEP_MS)

    /** Maiusculas, espacos e acentos nao fazem um nome novo. */
    private fun nameDigest(name: String) = digest(
        java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFKD).filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT).ifEmpty { name.trim() },
    )

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        /** O nome de quem nao escolheu nenhum, e de quem teve o seu apagado. */
        const val DEFAULT_NAME = "Jogador"
        const val PER_HOUR = 5
        const val PER_IP_PER_HOUR = 20
        private const val KEEP_MS = 90L * 24 * 3_600_000
    }
}
