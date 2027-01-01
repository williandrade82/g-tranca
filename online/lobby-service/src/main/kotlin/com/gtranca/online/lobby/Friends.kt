package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.TableId
import java.security.SecureRandom
import javax.sql.DataSource
import kotlin.random.Random

/** Onde os codigos de amigo sao gravados (§18.9, mesmo esquema do resto do lobby). */
interface FriendCodePersistence {
    data class StoredCode(val accountId: String, val code: String)

    fun loadAll(): List<StoredCode>

    /** `false` = o codigo ja esta em uso (por outra conta, gravado por outro pod); nada foi inserido. */
    fun insert(code: StoredCode): Boolean
}

class PostgresFriendCodePersistence(private val db: DataSource) : FriendCodePersistence {
    override fun loadAll(): List<FriendCodePersistence.StoredCode> = db.connection.use { c ->
        c.prepareStatement("SELECT conta_id, codigo FROM lobby.codigo_amigo").executeQuery().use { rs ->
            buildList { while (rs.next()) add(FriendCodePersistence.StoredCode(rs.getString(1), rs.getString(2))) }
        }
    }

    override fun insert(code: FriendCodePersistence.StoredCode): Boolean = db.connection.use { c ->
        c.prepareStatement("INSERT INTO lobby.codigo_amigo (conta_id, codigo) VALUES (?, ?) ON CONFLICT DO NOTHING").use { st ->
            st.setString(1, code.accountId)
            st.setString(2, code.code)
            st.executeUpdate() == 1
        }
    }
}

/** Onde os pedidos e as amizades sao gravados (§18.9). */
interface FriendshipPersistence {
    data class StoredRequest(val id: String, val from: String, val to: String, val createdMs: Long)
    data class StoredFriendship(val a: String, val b: String, val createdMs: Long)

    fun loadRequests(): List<StoredRequest>
    fun loadFriendships(): List<StoredFriendship>

    /** `false` = ja existe um pedido igual (mesmo remetente/destinatario); nada foi inserido. */
    fun insertRequest(request: StoredRequest): Boolean
    fun deleteRequest(id: String)

    /** `false` = corrida: outro pod ja gravou esta amizade; o chamador trata como sucesso (idempotente). */
    fun insertFriendship(friendship: StoredFriendship): Boolean
    fun deleteFriendship(a: String, b: String)
}

class PostgresFriendshipPersistence(private val db: DataSource) : FriendshipPersistence {
    override fun loadRequests(): List<FriendshipPersistence.StoredRequest> = db.connection.use { c ->
        c.prepareStatement("SELECT id, de_conta, para_conta, criado_em FROM lobby.pedido_amizade").executeQuery().use { rs ->
            buildList { while (rs.next()) add(FriendshipPersistence.StoredRequest(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4))) }
        }
    }

    override fun loadFriendships(): List<FriendshipPersistence.StoredFriendship> = db.connection.use { c ->
        c.prepareStatement("SELECT conta_a, conta_b, criada_em FROM lobby.amizade").executeQuery().use { rs ->
            buildList { while (rs.next()) add(FriendshipPersistence.StoredFriendship(rs.getString(1), rs.getString(2), rs.getLong(3))) }
        }
    }

    override fun insertRequest(request: FriendshipPersistence.StoredRequest): Boolean = db.connection.use { c ->
        c.prepareStatement(
            "INSERT INTO lobby.pedido_amizade (id, de_conta, para_conta, criado_em) VALUES (?, ?, ?, ?) " +
                "ON CONFLICT (de_conta, para_conta) DO NOTHING",
        ).use { st ->
            st.setString(1, request.id)
            st.setString(2, request.from)
            st.setString(3, request.to)
            st.setLong(4, request.createdMs)
            st.executeUpdate() == 1
        }
    }

    override fun deleteRequest(id: String) {
        db.connection.use { c -> c.prepareStatement("DELETE FROM lobby.pedido_amizade WHERE id = ?").use { st -> st.setString(1, id); st.executeUpdate() } }
    }

    override fun insertFriendship(friendship: FriendshipPersistence.StoredFriendship): Boolean = db.connection.use { c ->
        c.prepareStatement("INSERT INTO lobby.amizade (conta_a, conta_b, criada_em) VALUES (?, ?, ?) ON CONFLICT DO NOTHING").use { st ->
            st.setString(1, friendship.a)
            st.setString(2, friendship.b)
            st.setLong(3, friendship.createdMs)
            st.executeUpdate() == 1
        }
    }

    override fun deleteFriendship(a: String, b: String) {
        db.connection.use { c ->
            c.prepareStatement("DELETE FROM lobby.amizade WHERE conta_a = ? AND conta_b = ?").use { st ->
                st.setString(1, a)
                st.setString(2, b)
                st.executeUpdate()
            }
        }
    }
}

/**
 * Amigos e presenca (§18.9, fase 4): codigo de amigo, pedidos pendentes e amizades aceitas. So conta (Google ou
 * e-mail) tem amigos; o convidado e recusado por [requireAccount].
 *
 * Cache em memoria, com copia duravel quando ha persistencia (plano 2.4, mesmo esquema do resto do lobby); sem
 * ela, so memoria (desenvolvimento e testes rapidos).
 *
 * DECISAO (sem secao propria no definition.md, implementacao): o codigo de uma conta e gerado na 1a LEITURA
 * (lazy), nao na criacao da conta - assim toda conta criada antes desta funcionalidade tambem ganha um codigo
 * na primeira vez que o Perfil o mostrar, sem precisar de uma migracao/backfill em lote.
 *
 * DECISAO (idem): um pedido de amizade cruzado (B ja tinha pedido para A; A agora pede para B) aceita os dois
 * direto, em vez de guardar dois pedidos pendentes em sentidos opostos entre as mesmas contas - evita um estado
 * confuso ("pedido enviado" e "pedido recebido" da mesma pessoa ao mesmo tempo) que o definition.md nao cobre.
 */
class FriendRegistry(
    private val codePersistence: FriendCodePersistence? = null,
    private val friendshipPersistence: FriendshipPersistence? = null,
    private val random: Random = Random.Default,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val codeByAccount = HashMap<String, String>()
    private val accountByCode = HashMap<String, String>()

    private class Request(val id: String, val from: String, val to: String, val createdMs: Long)

    private val requestsById = HashMap<String, Request>()
    private val requestIdByPair = HashMap<Pair<String, String>, String>()

    private val friendsOf = HashMap<String, MutableSet<String>>()
    private val secure = SecureRandom()

    init {
        codePersistence?.loadAll()?.forEach { stored ->
            codeByAccount[stored.accountId] = stored.code
            accountByCode[stored.code] = stored.accountId
        }
        friendshipPersistence?.loadRequests()?.forEach { stored ->
            val request = Request(stored.id, stored.from, stored.to, stored.createdMs)
            requestsById[stored.id] = request
            requestIdByPair[stored.from to stored.to] = stored.id
        }
        friendshipPersistence?.loadFriendships()?.forEach { link(it.a, it.b) }
    }

    /** §18.9: so conta (nao convidado) tem amigos. */
    fun requireAccount(accountId: String) {
        if (!AccountLimits.isAccountId(accountId)) {
            lobbyError(ErrorCode.SEM_PERMISSAO, "Essa conta não tem amigos.", 403)
        }
    }

    /** O codigo de [accountId] (gerado agora, se ainda nao tiver um - ver decisao na doc da classe). */
    @Synchronized
    fun codeOf(accountId: String): String {
        requireAccount(accountId)
        codeByAccount[accountId]?.let { return it }
        repeat(MAX_CODE_ATTEMPTS) {
            val candidate = TableId.generate(random)
            if (accountByCode.containsKey(candidate)) return@repeat
            val stored = FriendCodePersistence.StoredCode(accountId, candidate)
            if (codePersistence?.insert(stored) == false) return@repeat // corrida: outro pod gravou esse codigo antes
            codeByAccount[accountId] = candidate
            accountByCode[candidate] = accountId
            return candidate
        }
        error("Não foi possível gerar um código de amigo único depois de $MAX_CODE_ATTEMPTS tentativas.")
    }

    /** A conta titular de [code], ou `null` se o codigo nao existe. */
    @Synchronized
    fun accountOfCode(code: String): String? = TableId.normalize(code)?.let { accountByCode[it] }

    @Synchronized
    fun isFriend(a: String, b: String): Boolean = friendsOf[a]?.contains(b) == true

    @Synchronized
    fun friendsOf(accountId: String): Set<String> = friendsOf[accountId]?.toSet().orEmpty()

    data class RequestInfo(val id: String, val otherAccountId: String)

    @Synchronized
    fun receivedRequests(accountId: String): List<RequestInfo> =
        requestsById.values.filter { it.to == accountId }.map { RequestInfo(it.id, it.from) }

    @Synchronized
    fun sentRequests(accountId: String): List<RequestInfo> =
        requestsById.values.filter { it.from == accountId }.map { RequestInfo(it.id, it.to) }

    /**
     * §18.9: [from] pede amizade para [to]. Ja amigos ou pedido ja pendente: idempotente (nada muda). Pedido
     * cruzado (ver decisao na doc da classe): aceita os dois agora, sem criar um pedido pendente novo.
     */
    @Synchronized
    fun request(from: String, to: String) {
        requireAccount(from)
        if (from == to) lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Esse código é o seu.", 400)
        if (isFriend(from, to)) return
        if (requestIdByPair.containsKey(from to to)) return
        requestIdByPair[to to from]?.let { reverseId ->
            acceptLocked(reverseId)
            return
        }
        val id = randomId()
        val now = clock()
        val stored = FriendshipPersistence.StoredRequest(id, from, to, now)
        if (friendshipPersistence?.insertRequest(stored) == false) return // corrida: outro pod ja criou este pedido
        requestsById[id] = Request(id, from, to, now)
        requestIdByPair[from to to] = id
    }

    /** Aceitar (§18.9): so quem recebeu o pedido pode aceitar. */
    @Synchronized
    fun accept(accountId: String, requestId: String) {
        val request = requestsById[requestId] ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Pedido não encontrado.", 404)
        if (request.to != accountId) lobbyError(ErrorCode.SEM_PERMISSAO, "Esse pedido não é seu.", 403)
        acceptLocked(requestId)
    }

    private fun acceptLocked(requestId: String) {
        val request = requestsById[requestId] ?: return
        removeRequestLocked(request)
        if (!isFriend(request.from, request.to)) {
            val (a, b) = canonical(request.from, request.to)
            friendshipPersistence?.insertFriendship(FriendshipPersistence.StoredFriendship(a, b, clock()))
            link(request.from, request.to)
        }
    }

    /** Recusar (§18.9): apaga o pedido sem avisar quem enviou; nao impede um novo pedido depois. */
    @Synchronized
    fun reject(accountId: String, requestId: String) {
        val request = requestsById[requestId] ?: lobbyError(ErrorCode.REQUISICAO_INVALIDA, "Pedido não encontrado.", 404)
        if (request.to != accountId) lobbyError(ErrorCode.SEM_PERMISSAO, "Esse pedido não é seu.", 403)
        removeRequestLocked(request)
    }

    private fun removeRequestLocked(request: Request) {
        requestsById.remove(request.id)
        requestIdByPair.remove(request.from to request.to)
        friendshipPersistence?.deleteRequest(request.id)
    }

    /** Remover (§18.9): acao unilateral e sem aviso ao outro lado; qualquer um pode pedir de novo depois. */
    @Synchronized
    fun remove(accountId: String, otherAccountId: String) {
        if (!isFriend(accountId, otherAccountId)) return // idempotente
        unlink(accountId, otherAccountId)
        val (a, b) = canonical(accountId, otherAccountId)
        friendshipPersistence?.deleteFriendship(a, b)
    }

    /** §18.1 "Excluir a conta": so a memoria; o banco e com o [AccountEraser]. */
    @Synchronized
    fun forget(accountId: String) {
        codeByAccount.remove(accountId)?.let(accountByCode::remove)
        requestsById.values.filter { it.from == accountId || it.to == accountId }.forEach {
            requestsById.remove(it.id)
            requestIdByPair.remove(it.from to it.to)
        }
        friendsOf.remove(accountId)?.forEach { friendsOf[it]?.remove(accountId) }
    }

    private fun link(a: String, b: String) {
        friendsOf.getOrPut(a) { linkedSetOf() }.add(b)
        friendsOf.getOrPut(b) { linkedSetOf() }.add(a)
    }

    private fun unlink(a: String, b: String) {
        friendsOf[a]?.remove(b)
        friendsOf[b]?.remove(a)
    }

    private fun canonical(a: String, b: String) = if (a < b) a to b else b to a

    private fun randomId(): String {
        val bytes = ByteArray(16)
        secure.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_CODE_ATTEMPTS = 50
    }
}
