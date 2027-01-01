package com.gtranca.online.lobby

import com.gtranca.online.contracts.ErrorCode
import javax.sql.DataSource

/**
 * O Google como jeito de entrar numa conta (§18.1). [key] e derivada do identificador do Google ([GoogleUser.accountId]);
 * [accountId] e a conta que ele abre: a propria [key], quando foi criada por ele, ou uma conta de e-mail ligada a ele.
 */
data class GoogleLink(val key: String, val accountId: String, val email: String?, val name: String, val createdMs: Long) {
    /** A conta foi criada pelo Google (nao tem senha). */
    val ownsAccount: Boolean get() = key == accountId
}

interface GoogleLinkPersistence {
    fun loadAll(): List<GoogleLink>

    /** `false` = essa conta Google ja tinha vinculo; nada foi inserido. */
    fun insert(link: GoogleLink): Boolean

    /** §18.1 "Nome": o jogador da conta [key] trocou de nome. */
    fun rename(key: String, name: String)
}

class PostgresGoogleLinkPersistence(private val db: DataSource) : GoogleLinkPersistence {
    override fun loadAll(): List<GoogleLink> = db.connection.use { c ->
        c.prepareStatement("SELECT chave, conta_id, email, nome, criada_ms FROM lobby.conta_google").executeQuery().use { rs ->
            buildList { while (rs.next()) add(GoogleLink(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5))) }
        }
    }

    override fun insert(link: GoogleLink): Boolean = db.connection.use { c ->
        c.prepareStatement(
            "INSERT INTO lobby.conta_google (chave, conta_id, email, nome, criada_ms) VALUES (?, ?, ?, ?, ?) ON CONFLICT (chave) DO NOTHING",
        ).use { st ->
            st.setString(1, link.key)
            st.setString(2, link.accountId)
            st.setString(3, link.email)
            st.setString(4, link.name)
            st.setLong(5, link.createdMs)
            st.executeUpdate() == 1
        }
    }

    override fun rename(key: String, name: String): Unit = db.connection.use { c ->
        c.prepareStatement("UPDATE lobby.conta_google SET nome = ? WHERE chave = ?").use { st ->
            st.setString(1, name)
            st.setString(2, key)
            st.executeUpdate()
        }
    }
}

/** Vinculos do Google: cache em memoria, com copia duravel quando ha [persistence] (como o resto do lobby). */
class GoogleAccountRegistry(
    private val persistence: GoogleLinkPersistence? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val byKey = HashMap<String, GoogleLink>()

    init {
        persistence?.loadAll()?.forEach { byKey[it.key] = it }
    }

    @Synchronized
    fun find(key: String): GoogleLink? = byKey[key]

    /** Liga o Google a [accountId]. Quem ja tinha vinculo continua com ele: duas contas nunca se juntam (§18.1). */
    @Synchronized
    fun link(user: GoogleUser, accountId: String, name: String): GoogleLink {
        byKey[user.accountId]?.let { return it }
        val link = GoogleLink(user.accountId, accountId, user.email, name, clock())
        if (persistence?.insert(link) == false) {
            lobbyError(ErrorCode.LOGIN_INDISPONIVEL, "Não foi possível entrar agora. Tente de novo.", 503)
        }
        byKey[link.key] = link
        return link
    }

    /** A conta criada pelo Google com este id, ou `null` (convidado, conta de e-mail ou inexistente). */
    @Synchronized
    fun account(id: String): GoogleLink? = byKey[id]?.takeIf { it.ownsAccount }

    /** §18.1 "Nome": [name] ja limpo por [accountName]. Id de outro tipo de conta: nada a fazer. */
    @Synchronized
    fun rename(id: String, name: String) {
        val link = account(id) ?: return
        persistence?.rename(link.key, name)
        byKey[link.key] = link.copy(name = name)
    }

    /** §18.1 "Excluir a conta": so a memoria; o banco e com o [AccountEraser]. */
    @Synchronized
    fun forget(accountId: String) {
        byKey.values.removeIf { it.accountId == accountId }
    }

    /** O e-mail do Google ligado a esta conta, se ele o garantiu. */
    @Synchronized
    fun emailOf(accountId: String): String? = byKey.values.firstOrNull { it.accountId == accountId }?.email

    /** O Google entra nesta conta? */
    @Synchronized
    fun isLinked(accountId: String): Boolean = byKey.values.any { it.accountId == accountId }

    /** Existe conta criada pelo Google com este e-mail (ja normalizado)? */
    @Synchronized
    fun hasAccountWith(email: String): Boolean = byKey.values.any { it.ownsAccount && it.email == email }

    /** As contas criadas pelo Google, para o console de gerenciamento (§18.7). */
    @Synchronized
    fun accounts(): List<GoogleLink> = byKey.values.filter { it.ownsAccount }
}
