package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.NoticeFields
import com.gtranca.online.contracts.NoticeLimits
import com.gtranca.online.contracts.NoticeSettings
import com.gtranca.online.contracts.NoticeTypes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.sql.Connection
import javax.sql.DataSource

/** Aparelhos e escolhas dos avisos (§18.13). As chamadas bloqueiam (banco). */
interface NoticeStore {
    /** O aparelho passa a ser desta conta; ficam so os [MAX_DEVICES] usados por ultimo. */
    fun register(accountId: String, token: String, nowMs: Long)
    fun remove(accountId: String, token: String)

    /** O Google disse que o codigo nao existe mais. */
    fun removeDead(token: String)
    fun removeAll(accountId: String)
    fun devices(accountId: String): List<String>
    fun settings(accountId: String): NoticeSettings
    fun setSettings(accountId: String, settings: NoticeSettings)

    /**
     * Separa quem recebe o lembrete de [day] e ja o marca como enviado (uma vez por dia, mesmo reiniciando): contas vistas
     * pela ultima vez em [seen], com o lembrete ligado. Devolve conta e codigo do aparelho.
     */
    fun claimReminders(day: String, seen: TimeSpan): List<Pair<String, String>>
    fun purge(beforeMs: Long): Int

    companion object {
        const val MAX_DEVICES = 5
    }
}

/** Sem banco (desenvolvimento e testes). */
class InMemoryNoticeStore : NoticeStore {
    private class Device(val account: String, val seenMs: Long, var reminded: String?)
    private val devices = LinkedHashMap<String, Device>()
    private val choices = HashMap<String, NoticeSettings>()

    @Synchronized
    override fun register(accountId: String, token: String, nowMs: Long) {
        devices[token] = Device(accountId, nowMs, devices[token]?.takeIf { it.account == accountId }?.reminded)
        devices.entries.filter { it.value.account == accountId }.sortedByDescending { it.value.seenMs }
            .drop(NoticeStore.MAX_DEVICES).forEach { devices.remove(it.key) }
    }

    @Synchronized
    override fun remove(accountId: String, token: String) {
        if (devices[token]?.account == accountId) devices.remove(token)
    }

    @Synchronized
    override fun removeDead(token: String) {
        devices.remove(token)
    }

    @Synchronized
    override fun removeAll(accountId: String) {
        devices.values.removeIf { it.account == accountId }
    }

    @Synchronized
    override fun devices(accountId: String) = devices.filterValues { it.account == accountId }.keys.toList()

    @Synchronized
    override fun settings(accountId: String) = choices[accountId] ?: NoticeSettings()

    @Synchronized
    override fun setSettings(accountId: String, settings: NoticeSettings) {
        choices[accountId] = settings
    }

    @Synchronized
    override fun claimReminders(day: String, seen: TimeSpan): List<Pair<String, String>> {
        val lastSeen = devices.values.groupBy { it.account }.mapValues { (_, d) -> d.maxOf { it.seenMs } }
        return devices.filterValues { d -> d.reminded != day && lastSeen.getValue(d.account) in seen && settings(d.account).reminder }
            .map { (token, d) -> d.reminded = day; d.account to token }
    }

    @Synchronized
    override fun purge(beforeMs: Long): Int = devices.size.also { devices.values.removeIf { it.seenMs < beforeMs } } - devices.size
}

class PostgresNoticeStore(private val db: DataSource) : NoticeStore {
    override fun register(accountId: String, token: String, nowMs: Long): Unit = db.connection.use { c ->
        c.update(
            "INSERT INTO lobby.aparelho_aviso AS a (codigo, conta_id, visto_ms) VALUES (?, ?, ?) ON CONFLICT (codigo) DO UPDATE SET " +
                "conta_id = EXCLUDED.conta_id, visto_ms = EXCLUDED.visto_ms, " +
                "lembrete_dia = CASE WHEN a.conta_id = EXCLUDED.conta_id THEN a.lembrete_dia END",
            token, accountId, nowMs,
        )
        c.update(
            "DELETE FROM lobby.aparelho_aviso WHERE codigo IN " +
                "(SELECT codigo FROM lobby.aparelho_aviso WHERE conta_id = ? ORDER BY visto_ms DESC OFFSET ${NoticeStore.MAX_DEVICES})",
            accountId,
        )
    }

    override fun remove(accountId: String, token: String): Unit = db.connection.use { c ->
        c.update("DELETE FROM lobby.aparelho_aviso WHERE codigo = ? AND conta_id = ?", token, accountId)
    }

    override fun removeDead(token: String): Unit = db.connection.use { c -> c.update("DELETE FROM lobby.aparelho_aviso WHERE codigo = ?", token) }

    override fun removeAll(accountId: String): Unit = db.connection.use { c -> c.update("DELETE FROM lobby.aparelho_aviso WHERE conta_id = ?", accountId) }

    override fun devices(accountId: String): List<String> = db.connection.use { c ->
        c.prepareStatement("SELECT codigo FROM lobby.aparelho_aviso WHERE conta_id = ? ORDER BY visto_ms").use { st ->
            st.setString(1, accountId)
            st.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }
    }

    override fun settings(accountId: String): NoticeSettings = db.connection.use { c ->
        c.prepareStatement("SELECT convites, pedidos, lembrete FROM lobby.aviso_escolha WHERE conta_id = ?").use { st ->
            st.setString(1, accountId)
            st.executeQuery().use { rs -> if (rs.next()) NoticeSettings(rs.getBoolean(1), rs.getBoolean(2), rs.getBoolean(3)) else NoticeSettings() }
        }
    }

    override fun setSettings(accountId: String, settings: NoticeSettings): Unit = db.connection.use { c ->
        c.update(
            "INSERT INTO lobby.aviso_escolha (conta_id, convites, pedidos, lembrete) VALUES (?, ?, ?, ?) ON CONFLICT (conta_id) DO UPDATE SET " +
                "convites = EXCLUDED.convites, pedidos = EXCLUDED.pedidos, lembrete = EXCLUDED.lembrete",
            accountId, settings.invites, settings.requests, settings.reminder,
        )
    }

    override fun claimReminders(day: String, seen: TimeSpan): List<Pair<String, String>> = db.connection.use { c ->
        c.prepareStatement(
            "UPDATE lobby.aparelho_aviso a SET lembrete_dia = ? WHERE a.lembrete_dia IS DISTINCT FROM ? AND a.conta_id IN " +
                "(SELECT conta_id FROM lobby.aparelho_aviso GROUP BY conta_id HAVING max(visto_ms) >= ? AND max(visto_ms) < ?) " +
                "AND NOT EXISTS (SELECT 1 FROM lobby.aviso_escolha e WHERE e.conta_id = a.conta_id AND NOT e.lembrete) RETURNING a.conta_id, a.codigo",
        ).use { st ->
            st.setString(1, day)
            st.setString(2, day)
            st.setLong(3, seen.fromMs)
            st.setLong(4, seen.toMs)
            st.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1) to rs.getString(2)) } }
        }
    }

    override fun purge(beforeMs: Long): Int = db.connection.use { c ->
        c.prepareStatement("DELETE FROM lobby.aparelho_aviso WHERE visto_ms < ?").use { st ->
            st.setLong(1, beforeMs)
            st.executeUpdate()
        }
    }

    private fun Connection.update(sql: String, vararg args: Any) = prepareStatement(sql).use { st ->
        args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
        st.executeUpdate()
        Unit
    }
}

/** O que aconteceu com uma mensagem. [GONE] = o aparelho nao existe mais e sai do registro. */
enum class PushResult { SENT, GONE, FAILED }

/** Entrega uma mensagem a um aparelho. So lanca [CancellationException]. */
fun interface PushSender {
    suspend fun send(token: String, data: Map<String, String>, ttlSeconds: Long, urgent: Boolean): PushResult
}

/** Avisos no celular (§18.13): quem recebe, quando e quantos. Falha de envio nunca atrapalha a acao que gerou o aviso. */
class Notices(
    private val store: NoticeStore,
    /** `null` = sem Firebase configurado: registros e escolhas funcionam, nada e enviado. */
    private val sender: PushSender?,
    private val reminderCoins: Long,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val invitePace = RateLimiter(1, INVITE_PACE_MS, clock)
    private val requestPace = RateLimiter(1, DAY_MS, clock)
    private val daily = RateLimiter(PER_DAY, DAY_MS, clock)

    private fun requireAccount(accountId: String) {
        if (!AccountLimits.isAccountId(accountId)) lobbyError(ErrorCode.SEM_PERMISSAO, "Crie uma conta para receber avisos.", 403)
    }

    private fun checkToken(token: String) {
        if (token.isBlank() || token.length > NoticeLimits.MAX_TOKEN || token.any { it.isWhitespace() || it.isISOControl() }) {
            lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Aparelho inválido.", 400)
        }
    }

    suspend fun register(accountId: String, token: String): NoticeSettings {
        requireAccount(accountId)
        checkToken(token)
        return withContext(Dispatchers.IO) {
            store.register(accountId, token, clock())
            store.settings(accountId)
        }
    }

    suspend fun unregister(accountId: String, token: String) = withContext(Dispatchers.IO) { store.remove(accountId, token) }

    suspend fun setSettings(accountId: String, settings: NoticeSettings): NoticeSettings {
        requireAccount(accountId)
        withContext(Dispatchers.IO) { store.setSettings(accountId, settings) }
        return settings
    }

    /** As sessoes da conta foram encerradas: um aparelho de fora nao pode continuar recebendo. Nao derruba quem chamou. */
    suspend fun forgetDevices(accountId: String) {
        try {
            withContext(Dispatchers.IO) { store.removeAll(accountId) }
        } catch (e: java.sql.SQLException) {
            log.warn("aparelhos da conta nao apagados: {}", e.toString())
        }
    }

    suspend fun tableInvite(from: String, fromName: String, to: String) =
        notify(to, NoticeTypes.TABLE_INVITE, mapOf(NoticeFields.NAME to fromName), INVITE_TTL_S, { it.invites }) { invitePace.allow("$from>$to") }

    suspend fun friendRequest(from: String, fromName: String, to: String) =
        notify(to, NoticeTypes.FRIEND_REQUEST, mapOf(NoticeFields.NAME to fromName), REQUEST_TTL_S, { it.requests }) { requestPace.allow("$from>$to") }

    private suspend fun notify(
        to: String, type: String, data: Map<String, String>, ttlSeconds: Long, wanted: (NoticeSettings) -> Boolean, pace: () -> Boolean,
    ) = guarded {
        if (sender == null) return@guarded
        val devices = withContext(Dispatchers.IO) { if (wanted(store.settings(to))) store.devices(to) else emptyList() }
        if (devices.isEmpty() || !pace() || !daily.allow(to)) return@guarded
        devices.forEach { deliver(it, to, type, data, ttlSeconds, urgent = true) }
    }

    /** Chamado de tempos em tempos: das 19 h as 20 h de Brasilia, envia o lembrete a quem ainda nao o recebeu hoje. */
    suspend fun remind() = guarded {
        if (sender == null) return@guarded
        val now = clock()
        val today = LevelRules.dayOf(now)
        if ((now - today.fromMs) / HOUR_MS != REMINDER_HOUR) return@guarded
        val seen = TimeSpan(LevelRules.dayOf(now, REMINDER_DAYS).fromMs, today.fromMs)
        withContext(Dispatchers.IO) { store.claimReminders(LevelRules.dateOf(now).toString(), seen) }.forEach { (account, token) ->
            deliver(token, account, NoticeTypes.DAILY_REMINDER, mapOf(NoticeFields.COINS to reminderCoins.toString()), REMINDER_TTL_S, urgent = false)
        }
    }

    fun purgeOld(): Int = store.purge(clock() - KEEP_MS)

    private suspend fun deliver(token: String, account: String, type: String, data: Map<String, String>, ttlSeconds: Long, urgent: Boolean) {
        val result = sender?.send(token, data + mapOf(NoticeFields.TYPE to type, NoticeFields.ACCOUNT to account), ttlSeconds, urgent)
        if (result == PushResult.GONE) withContext(Dispatchers.IO) { store.removeDead(token) }
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("aviso nao enviado: {}", e.toString())
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger("lobby.notices")!!
        const val HOUR_MS = 3_600_000L
        const val DAY_MS = 24 * HOUR_MS
        const val INVITE_PACE_MS = 5 * 60_000L
        const val PER_DAY = 20
        const val REMINDER_HOUR = 19L
        const val REMINDER_DAYS = 7L
        const val INVITE_TTL_S = 600L
        const val REQUEST_TTL_S = 86_400L
        const val REMINDER_TTL_S = 3 * 3_600L
        const val KEEP_MS = 60 * DAY_MS
    }
}
