package com.gtranca.online.lobby

import com.gtranca.online.contracts.PlayerEventDto
import com.gtranca.online.contracts.PlayerEventType
import com.gtranca.online.contracts.PreviewTesterStatus
import javax.sql.DataSource

/**
 * Fila de eventos para os gatilhos de e-mail (§18.7, 29/12/2026). O lobby so conta o que aconteceu; quem decide se sai
 * e-mail e o admin-api, que le com [pending] e confirma com [ack] (a confirmacao apaga o evento).
 */
interface PlayerEventStore {
    fun record(type: PlayerEventType, email: String, name: String, nowMs: Long)
    fun pending(limit: Int): List<PlayerEventDto>
    fun ack(ids: List<Long>)

    companion object {
        /** Sem ninguem lendo (console fora do ar), o endereco nao fica guardado para sempre. */
        const val KEEP_MS = 7L * 24 * 3_600_000L
    }
}

/** Evento de quem mudou para [status]; `null` = situacao sem gatilho (Excluido nunca recebe e-mail). */
fun testerEvent(status: PreviewTesterStatus): PlayerEventType? = when (status) {
    PreviewTesterStatus.PENDENTE -> PlayerEventType.TESTADOR_PENDENTE
    PreviewTesterStatus.CADASTRADO -> PlayerEventType.TESTADOR_CADASTRADO
    PreviewTesterStatus.VERIFICAR -> PlayerEventType.TESTADOR_VERIFICAR
    PreviewTesterStatus.EXCLUIDO -> null
}

/** Sem banco (desenvolvimento e testes). */
class InMemoryPlayerEventStore : PlayerEventStore {
    private val events = ArrayList<PlayerEventDto>()
    private var nextId = System.currentTimeMillis() // o id nunca repete entre reinicios: o admin-api o usa para nao duplicar

    @Synchronized
    override fun record(type: PlayerEventType, email: String, name: String, nowMs: Long) {
        events.removeAll { it.whenMs < nowMs - PlayerEventStore.KEEP_MS }
        events += PlayerEventDto(nextId++, type, email, name, nowMs)
    }

    @Synchronized
    override fun pending(limit: Int): List<PlayerEventDto> = events.take(limit)

    @Synchronized
    override fun ack(ids: List<Long>) {
        events.removeAll { it.id in ids }
    }
}

class PostgresPlayerEventStore(private val db: DataSource) : PlayerEventStore {
    override fun record(type: PlayerEventType, email: String, name: String, nowMs: Long) = db.connection.use { c ->
        c.prepareStatement("DELETE FROM lobby.evento_email WHERE quando_ms < ?").use { st ->
            st.setLong(1, nowMs - PlayerEventStore.KEEP_MS)
            st.executeUpdate()
        }
        c.prepareStatement("INSERT INTO lobby.evento_email (tipo, email, nome, quando_ms) VALUES (?, ?, ?, ?)").use { st ->
            st.setString(1, type.name)
            st.setString(2, email)
            st.setString(3, name)
            st.setLong(4, nowMs)
            st.executeUpdate()
        }
        Unit
    }

    override fun pending(limit: Int): List<PlayerEventDto> = db.connection.use { c ->
        c.prepareStatement("SELECT id, tipo, email, nome, quando_ms FROM lobby.evento_email ORDER BY id LIMIT ?").use { st ->
            st.setInt(1, limit)
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(PlayerEventDto(rs.getLong(1), PlayerEventType.valueOf(rs.getString(2)), rs.getString(3), rs.getString(4), rs.getLong(5)))
                    }
                }
            }
        }
    }

    override fun ack(ids: List<Long>) = db.connection.use { c ->
        c.prepareStatement("DELETE FROM lobby.evento_email WHERE id = ANY (?)").use { st ->
            st.setArray(1, c.createArrayOf("bigint", ids.toTypedArray()))
            st.executeUpdate()
        }
        Unit
    }
}
