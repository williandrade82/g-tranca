package com.gtranca.online.lobby

import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.PreviewTesterDto
import com.gtranca.online.contracts.PreviewTesterLimits
import com.gtranca.online.contracts.PreviewTesterStatus
import java.sql.ResultSet
import java.sql.SQLException
import javax.sql.DataSource

/**
 * Inscricoes de testadores do teste fechado da Google Play (pedido de 21/12/2026). A pagina publica
 * `www.funnyandplay.com.br/testadores` grava nome completo e e-mail; o console de gerenciamento lista, filtra por
 * situacao e edita. Nao tem relacao com as contas do jogo: nao cria conta, nao loga ninguem.
 */
interface PreviewTesterStore {
    sealed interface UpdateResult {
        data class Updated(val tester: PreviewTesterDto, val statusChanged: Boolean) : UpdateResult
        data object NotFound : UpdateResult
        data object EmailTaken : UpdateResult
    }

    /**
     * Grava uma inscricao nova em [PreviewTesterStatus.PENDENTE]. E-mail ja inscrito nao muda nada (nem o nome,
     * nem a situacao): devolve `false`. A rota publica responde igual nos dois casos, para nao revelar quem ja
     * se inscreveu.
     */
    fun signUp(name: String, email: String, nowMs: Long): Boolean

    /** Mais recente primeiro. [status] `null` = todas. Devolve o total do filtro e a pagina. */
    fun list(status: PreviewTesterStatus?, limit: Int, offset: Int): Pair<Int, List<PreviewTesterDto>>

    /** Quantidade por situacao, sem filtro; situacao sem ninguem aparece com 0. */
    fun counts(): Map<PreviewTesterStatus, Int>

    fun update(id: Long, name: String, email: String, status: PreviewTesterStatus, nowMs: Long): UpdateResult
}

/** Sem banco (desenvolvimento e testes): perde tudo ao reiniciar, como o resto do lobby sem DB_URL. */
class InMemoryPreviewTesterStore : PreviewTesterStore {
    private val rows = LinkedHashMap<Long, PreviewTesterDto>()
    private var nextId = 1L

    @Synchronized
    override fun signUp(name: String, email: String, nowMs: Long): Boolean {
        if (rows.values.any { it.email == email }) return false
        val id = nextId++
        rows[id] = PreviewTesterDto(id, name, email, PreviewTesterStatus.PENDENTE, nowMs, nowMs)
        return true
    }

    @Synchronized
    override fun list(status: PreviewTesterStatus?, limit: Int, offset: Int): Pair<Int, List<PreviewTesterDto>> {
        val all = rows.values.filter { status == null || it.status == status }
            .sortedWith(compareByDescending<PreviewTesterDto> { it.createdMs }.thenByDescending { it.id })
        return all.size to all.drop(offset).take(limit)
    }

    @Synchronized
    override fun counts(): Map<PreviewTesterStatus, Int> =
        PreviewTesterStatus.entries.associateWith { s -> rows.values.count { it.status == s } }

    @Synchronized
    override fun update(id: Long, name: String, email: String, status: PreviewTesterStatus, nowMs: Long): PreviewTesterStore.UpdateResult {
        val current = rows[id] ?: return PreviewTesterStore.UpdateResult.NotFound
        if (rows.values.any { it.id != id && it.email == email }) return PreviewTesterStore.UpdateResult.EmailTaken
        val updated = current.copy(name = name, email = email, status = status, updatedMs = nowMs)
        rows[id] = updated
        return PreviewTesterStore.UpdateResult.Updated(updated, statusChanged = status != current.status)
    }
}

class PostgresPreviewTesterStore(private val db: DataSource) : PreviewTesterStore {
    private val columns = "id, nome_completo, email, situacao, inscrito_em, atualizado_em"

    private fun ResultSet.toDto() = PreviewTesterDto(
        id = getLong(1),
        name = getString(2),
        email = getString(3),
        status = PreviewTesterStatus.valueOf(getString(4)),
        createdMs = getLong(5),
        updatedMs = getLong(6),
    )

    override fun signUp(name: String, email: String, nowMs: Long): Boolean = db.connection.use { c ->
        c.prepareStatement(
            "INSERT INTO lobby.previewtesters (nome_completo, email, situacao, inscrito_em, atualizado_em) " +
                "VALUES (?, ?, 'PENDENTE', ?, ?) ON CONFLICT (email) DO NOTHING",
        ).use { st ->
            st.setString(1, name)
            st.setString(2, email)
            st.setLong(3, nowMs)
            st.setLong(4, nowMs)
            st.executeUpdate() == 1
        }
    }

    override fun list(status: PreviewTesterStatus?, limit: Int, offset: Int): Pair<Int, List<PreviewTesterDto>> =
        db.connection.use { c ->
            val where = if (status != null) " WHERE situacao = ?" else ""
            val total = c.prepareStatement("SELECT count(*) FROM lobby.previewtesters$where").use { st ->
                if (status != null) st.setString(1, status.name)
                st.executeQuery().use { rs -> rs.next(); rs.getInt(1) }
            }
            val page = c.prepareStatement(
                "SELECT $columns FROM lobby.previewtesters$where ORDER BY inscrito_em DESC, id DESC LIMIT ? OFFSET ?",
            ).use { st ->
                var i = 1
                if (status != null) st.setString(i++, status.name)
                st.setInt(i++, limit)
                st.setInt(i, offset)
                st.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.toDto()) } }
            }
            total to page
        }

    override fun counts(): Map<PreviewTesterStatus, Int> = db.connection.use { c ->
        val found = c.prepareStatement("SELECT situacao, count(*) FROM lobby.previewtesters GROUP BY situacao").use { st ->
            st.executeQuery().use { rs -> buildMap { while (rs.next()) put(PreviewTesterStatus.valueOf(rs.getString(1)), rs.getInt(2)) } }
        }
        PreviewTesterStatus.entries.associateWith { found[it] ?: 0 }
    }

    override fun update(id: Long, name: String, email: String, status: PreviewTesterStatus, nowMs: Long): PreviewTesterStore.UpdateResult =
        db.connection.use { c ->
            try {
                c.prepareStatement(
                    // `antes` trava a linha e guarda a situacao anterior: dois cliques juntos nao viram dois eventos.
                    "WITH antes AS (SELECT id AS antes_id, situacao AS antes_situacao FROM lobby.previewtesters WHERE id = ? FOR UPDATE) " +
                        "UPDATE lobby.previewtesters SET nome_completo = ?, email = ?, situacao = ?, atualizado_em = ? " +
                        "FROM antes WHERE id = antes_id RETURNING $columns, antes_situacao",
                ).use { st ->
                    st.setLong(1, id)
                    st.setString(2, name)
                    st.setString(3, email)
                    st.setString(4, status.name)
                    st.setLong(5, nowMs)
                    st.executeQuery().use { rs ->
                        if (rs.next()) {
                            PreviewTesterStore.UpdateResult.Updated(rs.toDto(), statusChanged = rs.getString(7) != status.name)
                        } else {
                            PreviewTesterStore.UpdateResult.NotFound
                        }
                    }
                }
            } catch (e: SQLException) {
                // 23505 = unique_violation: o e-mail novo ja pertence a outra inscricao.
                if (e.sqlState == "23505") PreviewTesterStore.UpdateResult.EmailTaken else throw e
            }
        }
}

/**
 * Nome completo da inscricao: sem caracteres de controle, espacos repetidos viram um so, de
 * [PreviewTesterLimits.MIN_NAME] a [PreviewTesterLimits.MAX_NAME] caracteres. Erro 400 em pt-BR se nao vale.
 */
fun normalizePreviewTesterName(raw: String): String {
    val name = raw.filterNot { it.isISOControl() }.trim().replace(Regex("\\s+"), " ")
    if (name.length < PreviewTesterLimits.MIN_NAME || name.length > PreviewTesterLimits.MAX_NAME) {
        lobbyError(
            ErrorCode.REQUISICAO_INVALIDA,
            "Informe o nome completo (${PreviewTesterLimits.MIN_NAME} a ${PreviewTesterLimits.MAX_NAME} caracteres).",
            400,
        )
    }
    return name
}

/** E-mail da inscricao, normalizado como o das contas ([normalizeEmail]). Erro 400 em pt-BR se nao vale. */
fun normalizePreviewTesterEmail(raw: String): String =
    normalizeEmail(raw) ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Informe um e-mail válido.", 400)
