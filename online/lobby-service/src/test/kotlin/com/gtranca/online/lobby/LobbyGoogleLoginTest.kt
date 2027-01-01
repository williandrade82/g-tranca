package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GoogleLoginRequest
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.PROTOCOL_HEADER
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64

/** §18.1 login Google (plano 2.6) com chaves de teste (JWKS falso). */
class LobbyGoogleLoginTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val clientId = "765029986627-teste.apps.googleusercontent.com"
    private val now = 1_800_000_000_000L
    private val key = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val otherKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val b64 = Base64.getUrlEncoder().withoutPadding()

    private fun unsigned(bytes: ByteArray) = bytes.dropWhile { it == 0.toByte() }.toByteArray()

    private val jwksText = buildJsonObject {
        put(
            "keys",
            buildJsonArray {
                add(
                    buildJsonObject {
                        val pub = key.public as RSAPublicKey
                        put("kty", "RSA")
                        put("kid", "k1")
                        put("alg", "RS256")
                        put("n", b64.encodeToString(unsigned(pub.modulus.toByteArray())))
                        put("e", b64.encodeToString(unsigned(pub.publicExponent.toByteArray())))
                    },
                )
            },
        )
    }.toString()
    private val verifier = GoogleIdTokenVerifier(clientId, { parseJwks(jwksText) }, clock = { now })

    private fun token(
        aud: String = clientId,
        iss: String = "https://accounts.google.com",
        expSec: Long = now / 1000 + 600,
        sub: String = "1234567890",
        signer: PrivateKey = key.private,
        kid: String = "k1",
        email: String? = null,
        verified: Boolean = true,
        hd: String? = null,
    ): String {
        val header = b64.encodeToString("{\"alg\":\"RS256\",\"kid\":\"$kid\",\"typ\":\"JWT\"}".toByteArray())
        val claims = b64.encodeToString(
            ("{\"iss\":\"$iss\",\"aud\":\"$aud\",\"sub\":\"$sub\",\"exp\":$expSec,\"name\":\"Ana Souza\"," +
                "\"picture\":\"https://lh3.googleusercontent.com/a/x\"" +
                (email?.let { ",\"email\":\"$it\",\"email_verified\":$verified" } ?: "") + (hd?.let { ",\"hd\":\"$it\"" } ?: "") + "}").toByteArray(),
        )
        val sig = Signature.getInstance("SHA256withRSA").run {
            initSign(signer)
            update("$header.$claims".toByteArray())
            sign()
        }
        return "$header.$claims.${b64.encodeToString(sig)}"
    }

    @Test
    fun `18_1 token valido e aceito e da um id estavel derivado do sub`() = runBlocking {
        val u = verifier.verify(token())
        u.email shouldBe null
        u.accountId shouldStartWith "G_"
        verifier.verify(token()).accountId shouldBe u.accountId
        (verifier.verify(token(sub = "outro")).accountId == u.accountId) shouldBe false
    }

    @Test
    fun `18_1 aud errada, emissor errado, expirado, assinatura invalida e kid desconhecido sao recusados`() = runBlocking {
        listOf(
            token(aud = "outro-app"),
            token(iss = "https://evil.example"),
            token(expSec = now / 1000 - 3600),
            token(signer = otherKey.private),
            token(kid = "k9"),
            token().dropLast(6) + "AAAAAA",
            "lixo",
        ).forEach { t -> shouldThrow<InvalidIdTokenException> { verifier.verify(t) } }
    }

    private suspend fun HttpClient.login(body: GoogleLoginRequest): HttpResponse = post("/api/lobby/accounts/google") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        setBody(json.encodeToString(GoogleLoginRequest.serializer(), body))
    }

    @Test
    fun `18_1 conta do Google so se exclui com o mesmo Google, e depois recomeca do zero`() {
        val deps = LobbyDeps(clock = { now }, google = verifier, guestCreationPerMinute = 1_000)
        testApplication {
            application { lobbyModule(deps) }
            val ana = json.decodeFromString<AccountLogin>(client.login(GoogleLoginRequest(token(), name = "Ana")).bodyAsText())
            suspend fun erase(idToken: String) = client.post("/api/lobby/accounts/delete") {
                header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                header(HttpHeaders.Authorization, "Bearer ${ana.token}")
                setBody("{\"idToken\":\"$idToken\"}")
            }
            suspend fun HttpResponse.code() = json.decodeFromString<ApiError>(bodyAsText()).code
            erase(token(sub = "outro")).code() shouldBe ErrorCode.SEM_PERMISSAO
            val expired = erase(token(expSec = now / 1000 - 3600))
            expired.status.value shouldBe 400 // nunca 401
            expired.code() shouldBe ErrorCode.LOGIN_INDISPONIVEL
            deps.accountExists(ana.id) shouldBe true
            erase(token()).status.value shouldBe 200
            deps.accountExists(ana.id) shouldBe false
            deps.guests.authenticate(ana.token) shouldBe null
            json.decodeFromString<AccountLogin>(client.login(GoogleLoginRequest(token(), name = "Nova")).bodyAsText()).name shouldBe "Nova"
        }
    }

    @Test
    fun `18_5 login com o token do convidado vincula a carteira uma vez e o token da conta vale no lobby`() {
        val calls = mutableListOf<Pair<String, String?>>()
        val adopted = mutableSetOf<String>()
        val deps = LobbyDeps(
            clock = { now },
            google = verifier,
            walletLinker = { acc, guest ->
                calls += acc to guest
                guest != null && adopted.add(acc)
            },
        )
        val jpeg = Base64.getEncoder().encodeToString(byteArrayOf(-1, -40, -1, 0))
        testApplication {
            application { lobbyModule(deps) }
            val guest = json.decodeFromString<GuestIdentity>(
                client.post("/api/lobby/guests") {
                    header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                    setBody(json.encodeToString(CreateGuestRequest.serializer(), CreateGuestRequest("Ana")))
                }.bodyAsText(),
            )
            val first = client.login(GoogleLoginRequest(token(), guest.token))
            first.status.value shouldBe 200
            val acc = json.decodeFromString<AccountLogin>(first.bodyAsText())
            acc.kind shouldBe AccountKind.GOOGLE
            acc.walletFromGuest shouldBe true
            // §18.1: o nome e o do jogo; o nome e a foto do Google nao entram
            acc.name shouldBe "Ana"
            acc.pictureUrl shouldBe null
            calls.single() shouldBe (acc.id to guest.id)
            // vinculo repetido: mesma conta, nada migra de novo
            val again = json.decodeFromString<AccountLogin>(client.login(GoogleLoginRequest(token(), guest.token)).bodyAsText())
            again.id shouldBe acc.id
            again.walletFromGuest shouldBe false
            // o token da conta vale como o do convidado (foto da conta)
            client.put("/api/lobby/guests/me/photo") {
                header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                header(HttpHeaders.Authorization, "Bearer ${acc.token}")
                setBody("{\"photoBase64\":\"$jpeg\"}")
            }.status.value shouldBe 200
            deps.guests.photo(acc.id) shouldBe jpeg
        }
    }

    @Test
    fun `18_1 e-mail do Google so vale verificado e so e garantido no Gmail ou em organizacao`() = runBlocking {
        verifier.verify(token(email = "Ana@Gmail.com")).let { it.email to it.emailGuaranteed } shouldBe ("ana@gmail.com" to true)
        verifier.verify(token(email = "ana@empresa.com", hd = "empresa.com")).emailGuaranteed shouldBe true
        verifier.verify(token(email = "ana@outro.com")).let { it.email to it.emailGuaranteed } shouldBe ("ana@outro.com" to false)
        verifier.verify(token(email = "ana@evilgmail.com")).emailGuaranteed shouldBe false
        verifier.verify(token(email = "ana@gmail.com", verified = false)).let { it.email to it.emailGuaranteed } shouldBe (null to false)
    }

    private val links = object : GoogleLinkPersistence {
        val saved = mutableListOf<GoogleLink>()
        override fun loadAll() = saved.toList()
        override fun insert(link: GoogleLink) = saved.none { it.key == link.key }.also { if (it) saved += link }
        override fun rename(key: String, name: String) = saved.replaceAll { if (it.key == key) it.copy(name = name) else it }
    }

    private fun joinDeps() = LobbyDeps(
        clock = { now }, google = verifier, emailPasswordCost = 4, guestCreationPerMinute = 1_000, googleLinkPersistence = links,
        walletLinker = { _, _ -> false }, adminSecret = "adm",
    )

    private suspend fun HttpResponse.account() = json.decodeFromString<AccountLogin>(bodyAsText()).also { status.value shouldBe 200 }
    private suspend fun HttpResponse.code() = json.decodeFromString<ApiError>(bodyAsText()).code

    private suspend fun HttpClient.me(token: String) = get("/api/lobby/accounts/email/me") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header(HttpHeaders.Authorization, "Bearer $token")
    }

    @Test
    fun `18_1 e-mail confirmado e garantido une sozinho, com a mesma conta`() {
        val deps = joinDeps()
        val (id, _) = deps.emailAccounts.register("ana@gmail.com", "segredo1", "Ana")
        deps.emailAccounts.confirmEmail(id)
        testApplication {
            application { lobbyModule(deps) }
            val acc = client.login(GoogleLoginRequest(token(email = "ana@gmail.com"))).account()
            acc.id shouldBe id
            acc.kind shouldBe AccountKind.EMAIL
            acc.name shouldBe "Ana"
            json.decodeFromString<EmailAccountView>(client.me(acc.token).bodyAsText()) shouldBe EmailAccountView("ana@gmail.com", true, google = true, password = true, name = "Ana")
        }
        // o vinculo sobrevive ao reinicio
        GoogleAccountRegistry(links).isLinked(id) shouldBe true
    }

    @Test
    fun `18_1 conta sem confirmar ou e-mail sem garantia nunca une sem a senha`() {
        val deps = joinDeps()
        val (pending, _) = deps.emailAccounts.register("ana@gmail.com", "segredo1", "Ana")
        val (other, _) = deps.emailAccounts.register("bia@outro.com", "segredo2", "Bia")
        deps.emailAccounts.confirmEmail(other)
        testApplication {
            application { lobbyModule(deps) }
            for (t in listOf(token(sub = "1", email = "ana@gmail.com"), token(sub = "2", email = "bia@outro.com"))) {
                val r = client.login(GoogleLoginRequest(t))
                r.status.value shouldBe 409
                r.code() shouldBe ErrorCode.EMAIL_JA_CADASTRADO
            }
            links.saved shouldBe emptyList()
            // senha errada nao une; a certa une e confirma o e-mail
            client.login(GoogleLoginRequest(token(sub = "1", email = "ana@gmail.com"), password = "errada1")).code() shouldBe ErrorCode.SENHA_INCORRETA
            deps.emailAccounts.byId(pending)!!.confirmed shouldBe false
            client.login(GoogleLoginRequest(token(sub = "1", email = "ana@gmail.com"), password = "segredo1")).account().id shouldBe pending
            deps.emailAccounts.byId(pending)!!.confirmed shouldBe true
            // da proxima vez, so o Google basta
            client.login(GoogleLoginRequest(token(sub = "1", email = "ana@gmail.com"))).account().id shouldBe pending
        }
    }

    @Test
    fun `18_1 senha errada ao juntar conta no mesmo limite do login`() {
        val deps = joinDeps()
        deps.emailAccounts.register("ana@gmail.com", "segredo1", "Ana")
        testApplication {
            application { lobbyModule(deps) }
            repeat(5) { client.login(GoogleLoginRequest(token(email = "ana@gmail.com"), password = "errada1")) }
            client.login(GoogleLoginRequest(token(email = "ana@gmail.com"), password = "segredo1")).code() shouldBe ErrorCode.LOGIN_BLOQUEADO
        }
    }

    @Test
    fun `18_1 conta separada continua separada, mesmo com o outro e-mail confirmado depois`() {
        val deps = joinDeps()
        val (emailId, _) = deps.emailAccounts.register("ana@gmail.com", "segredo1", "Ana")
        testApplication {
            application { lobbyModule(deps) }
            val t = token(email = "ana@gmail.com")
            val mine = client.login(GoogleLoginRequest(t, separate = true, name = "Ana G")).account() // o nome do Perfil
            mine.name shouldBe "Ana G"
            mine.kind shouldBe AccountKind.GOOGLE
            deps.emailAccounts.confirmEmail(emailId)
            client.login(GoogleLoginRequest(t)).account().id shouldBe mine.id
            // conta do Google: sem senha, com e-mail confirmado, e com amigos (§18.9)
            json.decodeFromString<EmailAccountView>(client.me(mine.token).bodyAsText()) shouldBe EmailAccountView("ana@gmail.com", true, google = true, password = false, name = "Ana G")
            deps.friends.codeOf(mine.id).length shouldBe 6
            deps.adminAccounts.detail(mine.id)!!.let { it.kind to it.email } shouldBe (AccountKind.GOOGLE to "ana@gmail.com")
        }
    }

    @Test
    fun `18_1 cadastro recusa e-mail que ja entra com o Google e conta bloqueada nao entra nem une`() {
        val deps = joinDeps()
        val (blocked, _) = deps.emailAccounts.register("bia@gmail.com", "segredo1", "Bia")
        deps.emailAccounts.confirmEmail(blocked)
        deps.accountBlocks.block(blocked, null)
        testApplication {
            application { lobbyModule(deps) }
            client.login(GoogleLoginRequest(token(email = "ana@gmail.com"))).account()
            val r = client.post("/api/lobby/accounts/email/register") {
                header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                setBody("{\"email\":\"Ana@gmail.com\",\"password\":\"segredo1\"}")
            }
            r.status.value shouldBe 409
            r.code() shouldBe ErrorCode.EMAIL_JA_CADASTRADO
            client.login(GoogleLoginRequest(token(sub = "b", email = "bia@gmail.com"))).code() shouldBe ErrorCode.CONTA_BLOQUEADA
            links.saved.none { it.accountId == blocked } shouldBe true
        }
    }

    @Test
    fun `18_1 token recusado responde 401, sem verificador 503 e economia fora do ar 503`() {
        testApplication {
            application { lobbyModule(LobbyDeps(clock = { now }, google = verifier, walletLinker = { _, _ -> false })) }
            val r = client.login(GoogleLoginRequest(token(aud = "x")))
            r.status.value shouldBe 401
            json.decodeFromString<ApiError>(r.bodyAsText()).code shouldBe ErrorCode.NAO_AUTENTICADO
        }
        testApplication {
            application { lobbyModule(LobbyDeps(clock = { now })) }
            json.decodeFromString<ApiError>(client.login(GoogleLoginRequest(token())).bodyAsText()).code shouldBe ErrorCode.LOGIN_INDISPONIVEL
        }
        testApplication {
            application {
                lobbyModule(LobbyDeps(clock = { now }, google = verifier, walletLinker = { _, _ -> throw EconomyGatewayException("fora") }))
            }
            client.login(GoogleLoginRequest(token())).status.value shouldBe 503
        }
    }
}
