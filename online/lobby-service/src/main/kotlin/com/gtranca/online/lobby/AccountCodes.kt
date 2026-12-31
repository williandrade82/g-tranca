package com.gtranca.online.lobby

import com.gtranca.online.contracts.ADMIN_API_VERSION
import com.gtranca.online.contracts.ADMIN_API_VERSION_HEADER
import com.gtranca.online.contracts.ADMIN_SECRET_HEADER
import com.gtranca.online.contracts.AccountCodeAvailability
import com.gtranca.online.contracts.AccountCodePurpose
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.SendAccountCodeRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.sql.DataSource
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

/** Onde ficam os codigos (§18.1). Cada operacao e atomica: dois pedidos juntos nunca usam o mesmo codigo nem somam tentativas a mais. */
interface AccountCodeStore {
    /** Substitui o codigo anterior da mesma conta e finalidade. */
    fun save(accountId: String, purpose: AccountCodePurpose, hash: String, expiresMs: Long, nowMs: Long)

    /** Gasta uma tentativa e devolve o hash guardado; `null` = nao ha codigo valido com tentativas sobrando. */
    fun attempt(accountId: String, purpose: AccountCodePurpose, nowMs: Long): String?

    /** Apaga o codigo; `false` = outro pedido ja o usou (ou ele foi substituido). */
    fun consume(accountId: String, purpose: AccountCodePurpose, hash: String): Boolean

    fun clear(accountId: String, purpose: AccountCodePurpose)
}

/** Sem banco (desenvolvimento e testes). */
class InMemoryAccountCodeStore : AccountCodeStore {
    private class Entry(val hash: String, val expiresMs: Long, var attempts: Int = 0)

    private val codes = HashMap<Pair<String, AccountCodePurpose>, Entry>()

    @Synchronized
    override fun save(accountId: String, purpose: AccountCodePurpose, hash: String, expiresMs: Long, nowMs: Long) {
        codes.values.removeIf { it.expiresMs <= nowMs }
        codes[accountId to purpose] = Entry(hash, expiresMs)
    }

    @Synchronized
    override fun attempt(accountId: String, purpose: AccountCodePurpose, nowMs: Long): String? {
        val e = codes[accountId to purpose]?.takeIf { it.expiresMs > nowMs && it.attempts < AccountLimits.CODE_ATTEMPTS } ?: return null
        e.attempts++
        return e.hash
    }

    @Synchronized
    override fun consume(accountId: String, purpose: AccountCodePurpose, hash: String): Boolean =
        codes[accountId to purpose]?.hash == hash && codes.remove(accountId to purpose) != null

    @Synchronized
    override fun clear(accountId: String, purpose: AccountCodePurpose) {
        codes.remove(accountId to purpose)
    }
}

class PostgresAccountCodeStore(private val db: DataSource) : AccountCodeStore {
    private fun exec(sql: String, vararg args: Any): Int = db.connection.use { c ->
        c.prepareStatement(sql).use { st ->
            args.forEachIndexed { i, a -> st.setObject(i + 1, a) }
            st.executeUpdate()
        }
    }

    override fun save(accountId: String, purpose: AccountCodePurpose, hash: String, expiresMs: Long, nowMs: Long) {
        exec("DELETE FROM lobby.codigo_conta WHERE expira_ms <= ?", nowMs)
        exec(
            "INSERT INTO lobby.codigo_conta (conta_id, finalidade, codigo_hash, expira_ms) VALUES (?, ?, ?, ?) ON CONFLICT (conta_id, finalidade) " +
                "DO UPDATE SET codigo_hash = EXCLUDED.codigo_hash, expira_ms = EXCLUDED.expira_ms, tentativas = 0",
            accountId, purpose.name, hash, expiresMs,
        )
    }

    override fun attempt(accountId: String, purpose: AccountCodePurpose, nowMs: Long): String? = db.connection.use { c ->
        c.prepareStatement(
            "UPDATE lobby.codigo_conta SET tentativas = tentativas + 1 WHERE conta_id = ? AND finalidade = ? AND expira_ms > ? " +
                "AND tentativas < ${AccountLimits.CODE_ATTEMPTS} RETURNING codigo_hash",
        ).use { st ->
            st.setString(1, accountId)
            st.setString(2, purpose.name)
            st.setLong(3, nowMs)
            st.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
        }
    }

    override fun consume(accountId: String, purpose: AccountCodePurpose, hash: String): Boolean =
        exec("DELETE FROM lobby.codigo_conta WHERE conta_id = ? AND finalidade = ? AND codigo_hash = ?", accountId, purpose.name, hash) == 1

    override fun clear(accountId: String, purpose: AccountCodePurpose) {
        exec("DELETE FROM lobby.codigo_conta WHERE conta_id = ? AND finalidade = ?", accountId, purpose.name)
    }
}

/**
 * Codigos de 6 numeros da conta (§18.1): 15 minutos, um uso, 5 tentativas. Um hash comum de 6 numeros se descobre testando
 * todos; por isso o hash leva uma chave ([secret]) que nao esta no banco.
 */
class AccountCodes(
    private val store: AccountCodeStore,
    secret: String?,
    private val clock: () -> Long,
) {
    private val random = SecureRandom()
    private val key = SecretKeySpec(
        MessageDigest.getInstance("SHA-256").digest(secret?.let { "gtranca-codigo-conta-v1|$it".toByteArray() } ?: ByteArray(32).also(random::nextBytes)),
        "HmacSHA256",
    )

    fun issue(accountId: String, purpose: AccountCodePurpose): String {
        val code = "%0${AccountLimits.CODE_DIGITS}d".format(random.nextInt(1_000_000))
        val now = clock()
        store.save(accountId, purpose, hash(accountId, purpose, code), now + AccountLimits.CODE_TTL_MINUTES * 60_000L, now)
        return code
    }

    /** `true` = o codigo vale e foi gasto agora. */
    fun redeem(accountId: String, purpose: AccountCodePurpose, code: String): Boolean {
        val stored = store.attempt(accountId, purpose, clock()) ?: return false
        val matches = MessageDigest.isEqual(stored.toByteArray(), hash(accountId, purpose, code.trim()).toByteArray())
        return matches && store.consume(accountId, purpose, stored)
    }

    /** A senha mudou por outro caminho: um codigo de recuperacao pedido antes deixa de valer. */
    fun cancelRecovery(accountId: String) = store.clear(accountId, AccountCodePurpose.RECUPERAR_SENHA)

    private fun hash(accountId: String, purpose: AccountCodePurpose, code: String): String =
        Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal("$accountId|$purpose|$code".toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Quanto cada e-mail e cada casa podem pedir (§18.1). Vale igual para e-mail sem conta: a recusa nao revela nada. */
class CodeRequestLimiter(clock: () -> Long) {
    private val perIp = RateLimiter(10, 3_600_000L, clock)
    private val perEmail = listOf(RateLimiter(1, 60_000L, clock), RateLimiter(5, 3_600_000L, clock), RateLimiter(10, 24 * 3_600_000L, clock))

    fun check(ip: String, email: String, purpose: AccountCodePurpose) {
        // Na ordem: um pedido recusado pelo limite do minuto nao gasta o da hora nem o do dia.
        if (!perIp.allow(ip) || !perEmail.all { it.allow("$purpose:$email") }) {
            lobbyError(ErrorCode.LIMITE_DE_TAXA, "Você pediu códigos demais. Aguarde um pouco e tente de novo.", 429)
        }
    }
}

/** Quem entrega o codigo por e-mail (§18.7): o admin-api, dono do servidor SMTP e do limite de 24 horas. */
interface AccountCodeMailer {
    /** Da para enviar agora? Perguntado antes de olhar se a conta existe. */
    suspend fun available(): Boolean

    /** `true` = entregue ao servidor de e-mail. Nunca lanca (menos cancelamento). */
    suspend fun send(email: String, purpose: AccountCodePurpose, code: String): Boolean
}

class HttpAccountCodeMailer(baseUrl: String, private val secret: String) : AccountCodeMailer {
    private val url = "${baseUrl.trimEnd('/')}/internal/email/code"
    private val log = LoggerFactory.getLogger("lobby.codes")
    private val client by lazy {
        HttpClient(CIO) {
            install(HttpTimeout) {
                requestTimeoutMillis = 3_000
                connectTimeoutMillis = 2_000
            }
        }
    }

    private fun HttpRequestBuilder.auth() {
        header(ADMIN_SECRET_HEADER, secret)
        header(ADMIN_API_VERSION_HEADER, ADMIN_API_VERSION)
    }

    override suspend fun available(): Boolean = attempt("disponibilidade") {
        val r = client.get(url) { auth() }
        r.status.value == 200 && OnlineJson.decodeFromString(AccountCodeAvailability.serializer(), r.bodyAsText()).available
    }

    override suspend fun send(email: String, purpose: AccountCodePurpose, code: String): Boolean = attempt("envio") {
        val r = client.post(url) {
            auth()
            timeout { requestTimeoutMillis = 60_000 } // conectar ao servidor de e-mail e entregar
            contentType(ContentType.Application.Json)
            setBody(OnlineJson.encodeToString(SendAccountCodeRequest.serializer(), SendAccountCodeRequest(email, purpose, code)))
        }
        if (r.status.value != 200) log.warn("codigo de conta nao enviado: admin-api respondeu {}", r.status.value)
        r.status.value == 200
    }

    private suspend fun attempt(what: String, block: suspend () -> Boolean): Boolean = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // So o tipo: a mensagem nao pode levar o endereco nem o codigo para o log.
        log.warn("admin-api inacessivel ({} do codigo de conta): {}", what, e::class.simpleName)
        false
    }
}
