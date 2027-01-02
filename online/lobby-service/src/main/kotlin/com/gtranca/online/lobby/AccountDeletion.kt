package com.gtranca.online.lobby

import java.sql.Connection
import javax.sql.DataSource

/** §18.1 "Excluir a conta": apaga do banco do lobby tudo que e da conta. Repetir nao muda nada. */
fun interface AccountEraser {
    /** [emails]: os enderecos da conta, para os avisos por e-mail que ainda nao sairam (§18.7). */
    fun erase(accountId: String, emails: Set<String>)
}

/** Tudo ou nada, numa transacao so: nunca sobra meia conta. As mesas ([LobbyService.releaseAccount]) saem antes. */
class PostgresAccountEraser(private val db: DataSource) : AccountEraser {
    override fun erase(accountId: String, emails: Set<String>) = db.connection.use { c ->
        c.autoCommit = false
        try {
            eraseHistory(c, accountId)
            BY_ACCOUNT.forEach { c.update(it, accountId) }
            c.update("DELETE FROM lobby.pedido_amizade WHERE de_conta = ? OR para_conta = ?", accountId, accountId)
            c.update("DELETE FROM lobby.amizade WHERE conta_a = ? OR conta_b = ?", accountId, accountId)
            c.update("DELETE FROM lobby.jogador_bloqueado WHERE de_conta = ? OR conta = ?", accountId, accountId)
            // A inscricao de testador e um consentimento a parte: os avisos dela continuam.
            emails.forEach { c.update("DELETE FROM lobby.evento_email WHERE email = ? AND tipo NOT LIKE 'TESTADOR%'", it) }
            c.commit()
        } catch (e: Throwable) {
            c.rollback()
            throw e
        } finally {
            c.autoCommit = true
        }
    }

    /** §18.10: no historico dos outros fica "Jogador removido"; o jogo que ninguem mais ve sai inteiro. */
    private fun eraseHistory(c: Connection, accountId: String) {
        val games = c.prepareStatement(
            "UPDATE lobby.jogo_online_assento SET conta_id = NULL, nome = ? WHERE conta_id = ? RETURNING jogo_id",
        ).use { st ->
            st.setString(1, REMOVED_PLAYER)
            st.setString(2, accountId)
            st.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString(1)) } }
        }
        c.prepareStatement(
            "DELETE FROM lobby.jogo_online j WHERE j.id = ANY (?) AND NOT EXISTS " +
                "(SELECT 1 FROM lobby.jogo_online_assento a WHERE a.jogo_id = j.id AND a.conta_id IS NOT NULL)",
        ).use { st ->
            st.setArray(1, c.createArrayOf("text", games.toTypedArray()))
            st.executeUpdate()
        }
    }

    private fun Connection.update(sql: String, vararg args: String) = prepareStatement(sql).use { st ->
        args.forEachIndexed { i, a -> st.setString(i + 1, a) }
        st.executeUpdate()
    }

    private companion object {
        val BY_ACCOUNT = listOf(
            "jogo_online_total" to "conta_id", "xp_online" to "conta_id", "xp_online_jogo" to "conta_id", "codigo_amigo" to "conta_id",
            "recente_oculto" to "conta_id", "missao_recebida" to "conta_id", "aparelho_aviso" to "conta_id", "aviso_escolha" to "conta_id",
            "codigo_conta" to "conta_id", "foto" to "convidado_id", "convidado" to "id", "conta_google" to "conta_id", "conta_email" to "id",
        ).map { (table, column) -> "DELETE FROM lobby.$table WHERE $column = ?" }
    }
}

/** §18.10: o nome de quem excluiu a conta, no historico dos outros. */
const val REMOVED_PLAYER = "Jogador removido"
