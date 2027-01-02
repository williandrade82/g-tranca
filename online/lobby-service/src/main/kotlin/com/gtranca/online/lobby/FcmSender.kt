package com.gtranca.online.lobby

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.parameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.io.File
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** A chave da conta de servico do Firebase. Nunca vai para log: [toString] nao a mostra. */
class FcmCredentials(val projectId: String, val email: String, val key: PrivateKey) {
    override fun toString() = "FcmCredentials($projectId)"

    companion object {
        /** Lanca se o arquivo nao for de conta de servico; a mensagem nunca traz o conteudo. */
        fun read(file: File): FcmCredentials = try {
            val o = Json.parseToJsonElement(file.readText()).jsonObject
            fun text(name: String) = o.getValue(name).jsonPrimitive.content
            val der = Base64.getMimeDecoder().decode(text("private_key").lines().filterNot { it.startsWith("-----") }.joinToString(""))
            FcmCredentials(text("project_id"), text("client_email"), KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der)))
        } catch (e: Exception) {
            throw IllegalArgumentException("arquivo de conta de servico invalido (${e::class.simpleName})")
        }
    }
}

/**
 * Entrega pelo Firebase Cloud Messaging (HTTP v1). A mensagem leva so dados: quem monta e mostra o aviso e o app, que tambem
 * o descarta se estiver aberto ou em outra conta.
 */
class FcmSender(
    private val credentials: FcmCredentials,
    private val client: HttpClient = HttpClient(CIO) {
        install(HttpTimeout) {
            requestTimeoutMillis = 10_000
            connectTimeoutMillis = 5_000
        }
    },
    private val clock: () -> Long = System::currentTimeMillis,
) : PushSender {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private var accessToken: String? = null
    private var expiresMs = 0L

    override suspend fun send(token: String, data: Map<String, String>, ttlSeconds: Long, urgent: Boolean): PushResult = try {
        val response = client.post("https://fcm.googleapis.com/v1/projects/${credentials.projectId}/messages:send") {
            header(HttpHeaders.Authorization, "Bearer ${access()}")
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    putJsonObject("message") {
                        put("token", token)
                        putJsonObject("data") { data.forEach { (k, v) -> put(k, v) } }
                        putJsonObject("android") {
                            put("priority", if (urgent) "HIGH" else "NORMAL")
                            put("ttl", "${ttlSeconds}s")
                        }
                    }
                }.toString(),
            )
        }
        when {
            response.status.value == 200 -> PushResult.SENT
            response.status.value == 404 && "UNREGISTERED" in response.bodyAsText() -> PushResult.GONE
            else -> {
                if (response.status.value == 401) mutex.withLock { accessToken = null }
                log.warn("Firebase recusou um aviso: HTTP {}", response.status.value)
                PushResult.FAILED
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("aviso nao entregue ao Firebase: {}", e::class.simpleName)
        PushResult.FAILED
    }

    /** O acesso do Google vale cerca de 1 h; outro so perto de vencer. */
    private suspend fun access(): String = mutex.withLock {
        accessToken?.takeIf { clock() < expiresMs } ?: run {
            val now = clock()
            val response = client.submitForm(
                TOKEN_URL,
                parameters {
                    append("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer")
                    append("assertion", assertion(now / 1000))
                },
            )
            check(response.status.value == 200) { "HTTP ${response.status.value}" }
            val body = json.parseToJsonElement(response.bodyAsText()).jsonObject
            expiresMs = now + ((body["expires_in"]?.jsonPrimitive?.longOrNull ?: 3_600L) - 60) * 1000
            checkNotNull(body["access_token"]?.jsonPrimitive?.contentOrNull).also { accessToken = it }
        }
    }

    private fun assertion(nowSeconds: Long): String {
        val url = Base64.getUrlEncoder().withoutPadding()
        val claims = buildJsonObject {
            put("iss", credentials.email)
            put("scope", "https://www.googleapis.com/auth/firebase.messaging")
            put("aud", TOKEN_URL)
            put("iat", nowSeconds)
            put("exp", nowSeconds + 3_600)
        }.toString()
        val unsigned = url.encodeToString("""{"alg":"RS256","typ":"JWT"}""".toByteArray()) + "." + url.encodeToString(claims.toByteArray())
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(credentials.key)
            update(unsigned.toByteArray())
            sign()
        }
        return unsigned + "." + url.encodeToString(signature)
    }

    private companion object {
        const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        val log = LoggerFactory.getLogger("lobby.notices")!!
    }
}
