package com.gtranca.online.lobby

import com.gtranca.online.contracts.ADMIN_API_VERSION
import com.gtranca.online.contracts.ADMIN_API_VERSION_HEADER
import com.gtranca.online.contracts.ADMIN_SECRET_HEADER
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.AdminResetPasswordResponse
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.EmailLoginRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.INTERNAL_SECRET_HEADER
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.TableListView
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

/**
 * §18.7: acao "Redefinir senha" do console de gerenciamento, pelo id da conta - etapa 1 (lobby-service +
 * contratos; a tela do admin-web e outra etapa). Reset: gera senha temporaria nova E revoga as sessoes vivas da
 * conta na mesma chamada (corrige o risco (5) registrado em docs/seguranca-pendencias.md em 02/11/2026).
 */
class LobbyAdminResetPasswordTest {
    private val json = Json { ignoreUnknownKeys = true }
    private var now = 1_800_000_000_000L
    private val internalSecret = "segredo-interno"
    private val adminSecret = "segredo-admin"

    private fun deps() = LobbyDeps(
        clock = { now },
        internalSecret = internalSecret,
        adminSecret = adminSecret,
        emailPasswordCost = 4,
        walletLinker = { _, _ -> false },
        guestCreationPerMinute = 1_000,
        ipLimitPerMinute = 1_000,
    )

    private suspend fun HttpClient.call(method: HttpMethod, path: String, token: String? = null, body: String? = null): HttpResponse =
        request(path) {
            this.method = method
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
            if (body != null) setBody(body)
        }

    private suspend fun HttpClient.guest(name: String): GuestIdentity =
        json.decodeFromString(call(HttpMethod.Post, "/api/lobby/guests", body = json.encodeToString(CreateGuestRequest(name))).bodyAsText())

    private suspend fun HttpClient.register(email: String, name: String): AccountLogin = json.decodeFromString(
        call(
            HttpMethod.Post, "/api/lobby/accounts/email/register",
            body = json.encodeToString(EmailRegisterRequest.serializer(), EmailRegisterRequest(email, "segredo123", name)),
        ).bodyAsText(),
    )

    private suspend fun HttpClient.loginRaw(email: String, password: String): HttpResponse = call(
        HttpMethod.Post, "/api/lobby/accounts/email/login",
        body = json.encodeToString(EmailLoginRequest.serializer(), EmailLoginRequest(email, password)),
    )

    private suspend fun HttpClient.admin(path: String, body: String? = null, secretHeader: String? = ADMIN_SECRET_HEADER): HttpResponse = request(path) {
        method = if (body != null) HttpMethod.Post else HttpMethod.Get
        if (secretHeader != null) header(secretHeader, adminSecret)
        header(ADMIN_API_VERSION_HEADER, ADMIN_API_VERSION)
        if (body != null) setBody(body)
    }

    private suspend fun HttpResponse.error(): ErrorCode = json.decodeFromString<ApiError>(bodyAsText()).code

    @Test
    fun `18_7 redefinir senha gera senha temporaria nova que funciona para login, e a antiga deixa de valer`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.register("ana@exemplo.com", "Ana")

        val reset = client.admin("/internal/admin/accounts/${ana.id}/reset-password", body = "{}")
        reset.status shouldBe HttpStatusCode.OK
        val temp = json.decodeFromString<AdminResetPasswordResponse>(reset.bodyAsText()).temporaryPassword
        temp shouldNotBe "segredo123"

        // A senha antiga nao funciona mais.
        client.loginRaw("ana@exemplo.com", "segredo123").status shouldBe HttpStatusCode.Unauthorized
        // A senha temporaria nova funciona.
        client.loginRaw("ana@exemplo.com", temp).status shouldBe HttpStatusCode.OK
    }

    @Test
    fun `18_7 redefinir senha revoga as sessoes vivas da conta na mesma chamada`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.register("ana@exemplo.com", "Ana")

        // O token emitido no cadastro esta vivo e funciona antes do reset.
        client.call(HttpMethod.Get, "/api/lobby/tables", ana.token).status shouldBe HttpStatusCode.OK

        val reset = client.admin("/internal/admin/accounts/${ana.id}/reset-password", body = "{}")
        val body = json.decodeFromString<AdminResetPasswordResponse>(reset.bodyAsText())
        body.sessionsRevoked shouldBe 1

        // O token antigo (de antes do reset) nao vale mais.
        client.call(HttpMethod.Get, "/api/lobby/tables", ana.token).status shouldBe HttpStatusCode.Unauthorized

        // Repetir sem sessao viva nenhuma devolve 0, nunca erro.
        val again = client.admin("/internal/admin/accounts/${ana.id}/reset-password", body = "{}")
        json.decodeFromString<AdminResetPasswordResponse>(again.bodyAsText()).sessionsRevoked shouldBe 0
    }

    @Test
    fun `18_7 redefinir senha de id inexistente da 404`() = testApplication {
        application { lobbyModule(deps()) }
        val missing = client.admin("/internal/admin/accounts/ninguem-existe/reset-password", body = "{}")
        missing.status shouldBe HttpStatusCode.NotFound
        missing.error() shouldBe ErrorCode.REQUISICAO_INVALIDA
    }

    @Test
    fun `18_7 redefinir senha de conta convidado (sem senha) da 404, nao erro`() = testApplication {
        application { lobbyModule(deps()) }
        val beto = client.guest("Beto")

        val response = client.admin("/internal/admin/accounts/${beto.id}/reset-password", body = "{}")
        response.status shouldBe HttpStatusCode.NotFound
        response.error() shouldBe ErrorCode.REQUISICAO_INVALIDA
    }

    @Test
    fun `18_7 a rota nova so aceita o segredo do admin, nunca o servico a servico`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.register("ana@exemplo.com", "Ana")

        val semSegredo = client.post("/internal/admin/accounts/${ana.id}/reset-password") { setBody("{}") }
        semSegredo.status shouldBe HttpStatusCode.Unauthorized

        val comSegredoServico = client.post("/internal/admin/accounts/${ana.id}/reset-password") {
            header(INTERNAL_SECRET_HEADER, internalSecret)
            setBody("{}")
        }
        comSegredoServico.status shouldBe HttpStatusCode.Unauthorized

        // O vazamento de verdade: o VALOR do segredo do admin no cabecalho servico a servico tambem nao vale aqui.
        val valorAdminNoCabecalhoErrado = client.request("/internal/admin/accounts/${ana.id}/reset-password") {
            method = HttpMethod.Post
            header(INTERNAL_SECRET_HEADER, adminSecret)
            setBody("{}")
        }
        valorAdminNoCabecalhoErrado.status shouldBe HttpStatusCode.Unauthorized
    }
}
