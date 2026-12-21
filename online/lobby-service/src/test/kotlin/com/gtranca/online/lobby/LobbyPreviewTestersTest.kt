package com.gtranca.online.lobby

import com.gtranca.online.contracts.ADMIN_API_VERSION
import com.gtranca.online.contracts.ADMIN_API_VERSION_HEADER
import com.gtranca.online.contracts.ADMIN_SECRET_HEADER
import com.gtranca.online.contracts.AdminPreviewTestersPage
import com.gtranca.online.contracts.AdminUpdatePreviewTesterRequest
import com.gtranca.online.contracts.PreviewTesterDto
import com.gtranca.online.contracts.PreviewTesterStatus
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.formUrlEncode
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

/** Inscricao de testadores do teste fechado (pedido de 21/12/2026): pagina publica do site + tela da console. */
class LobbyPreviewTestersTest {
    private val json = Json { ignoreUnknownKeys = true }
    private var now = 1_800_000_000_000L
    private val adminSecret = "segredo-admin"
    private val site = "https://www.funnyandplay.com.br"

    private fun deps(store: PreviewTesterStore = InMemoryPreviewTesterStore(), perIp: Int = 50) = LobbyDeps(
        clock = { now },
        internalSecret = "segredo-interno",
        adminSecret = adminSecret,
        ipLimitPerMinute = 1_000,
        previewTesters = store,
        previewSignupPerIpPerHour = perIp,
        // Com a chave do app ligada, para provar que a rota publica nao pede assinatura.
        appKey = "chave-do-app",
    )

    private suspend fun HttpClient.signUp(
        nome: String = "Maria da Silva",
        email: String = "maria@exemplo.com",
        consentimento: String? = "sim",
        isca: String? = null,
        origin: String? = site,
    ): HttpResponse = request("/api/lobby/preview-testers") {
        method = HttpMethod.Post
        if (origin != null) header(HttpHeaders.Origin, origin)
        contentType(ContentType.Application.FormUrlEncoded)
        val fields = buildList {
            add("nome" to nome)
            add("email" to email)
            consentimento?.let { add("consentimento" to it) }
            isca?.let { add("site" to it) }
        }
        setBody(fields.formUrlEncode())
    }

    private suspend fun HttpClient.admin(method: HttpMethod, path: String, body: String? = null, secret: String = adminSecret): HttpResponse =
        request(path) {
            this.method = method
            header(ADMIN_SECRET_HEADER, secret)
            header(ADMIN_API_VERSION_HEADER, ADMIN_API_VERSION)
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }

    private suspend fun HttpClient.page(query: String = ""): AdminPreviewTestersPage =
        json.decodeFromString(admin(HttpMethod.Get, "/internal/admin/preview-testers$query").bodyAsText())

    @Test
    fun `inscricao nova fica PENDENTE e a resposta libera o CORS so para o site`() = testApplication {
        application { lobbyModule(deps()) }
        val r = client.signUp(nome = "  Maria   da Silva ", email = " Maria@Exemplo.com ")
        r.status shouldBe HttpStatusCode.OK
        r.headers[HttpHeaders.AccessControlAllowOrigin] shouldBe site

        val page = client.page()
        page.total shouldBe 1
        page.testers.single().name shouldBe "Maria da Silva"
        page.testers.single().email shouldBe "maria@exemplo.com"
        page.testers.single().status shouldBe PreviewTesterStatus.PENDENTE
        page.counts[PreviewTesterStatus.PENDENTE] shouldBe 1
        page.counts[PreviewTesterStatus.EXCLUIDO] shouldBe 0
    }

    @Test
    fun `e-mail repetido responde igual e nao muda a inscricao`() = testApplication {
        application { lobbyModule(deps()) }
        client.signUp(nome = "Maria da Silva").status shouldBe HttpStatusCode.OK
        client.signUp(nome = "Outra Pessoa", email = "MARIA@exemplo.com").status shouldBe HttpStatusCode.OK
        client.page().testers.map { it.name } shouldContainExactly listOf("Maria da Silva")
    }

    @Test
    fun `origem de outro site e recusada, sem Origin (curl) passa`() = testApplication {
        application { lobbyModule(deps()) }
        client.signUp(origin = "https://malicioso.exemplo").status shouldBe HttpStatusCode.Forbidden
        val semOrigem = client.signUp(origin = null)
        semOrigem.status shouldBe HttpStatusCode.OK
        semOrigem.headers[HttpHeaders.AccessControlAllowOrigin] shouldBe null
    }

    @Test
    fun `campo-isca preenchido finge sucesso e nao grava`() = testApplication {
        application { lobbyModule(deps()) }
        client.signUp(isca = "http://spam").status shouldBe HttpStatusCode.OK
        client.page().total shouldBe 0
    }

    @Test
    fun `sem consentimento, nome curto ou e-mail invalido da 400`() = testApplication {
        application { lobbyModule(deps()) }
        client.signUp(consentimento = null).status shouldBe HttpStatusCode.BadRequest
        client.signUp(nome = "Al").status shouldBe HttpStatusCode.BadRequest
        client.signUp(nome = "x".repeat(101)).status shouldBe HttpStatusCode.BadRequest
        client.signUp(email = "sem-arroba").status shouldBe HttpStatusCode.BadRequest
        client.page().total shouldBe 0
    }

    @Test
    fun `limite por IP por hora`() = testApplication {
        application { lobbyModule(deps(perIp = 2)) }
        client.signUp(email = "a@exemplo.com").status shouldBe HttpStatusCode.OK
        client.signUp(email = "b@exemplo.com").status shouldBe HttpStatusCode.OK
        val r = client.signUp(email = "c@exemplo.com")
        r.status shouldBe HttpStatusCode.TooManyRequests
        r.headers[HttpHeaders.RetryAfter] shouldBe "3600"
        now += 3_600_000L
        client.signUp(email = "c@exemplo.com").status shouldBe HttpStatusCode.OK
    }

    @Test
    fun `console filtra por situacao e os cartoes contam todas`() = testApplication {
        application { lobbyModule(deps()) }
        listOf("a", "b", "c").forEach { client.signUp(email = "$it@exemplo.com"); now += 1_000 }
        val c = client.page().testers.first { it.email == "c@exemplo.com" }
        client.admin(
            HttpMethod.Put, "/internal/admin/preview-testers/${c.id}",
            json.encodeToString(AdminUpdatePreviewTesterRequest.serializer(), AdminUpdatePreviewTesterRequest(c.name, c.email, PreviewTesterStatus.CADASTRADO)),
        ).status shouldBe HttpStatusCode.OK

        val todos = client.page()
        todos.testers.map { it.email } shouldContainExactly listOf("c@exemplo.com", "b@exemplo.com", "a@exemplo.com")
        val cadastrados = client.page("?status=CADASTRADO")
        cadastrados.total shouldBe 1
        cadastrados.testers.single().email shouldBe "c@exemplo.com"
        cadastrados.counts[PreviewTesterStatus.PENDENTE] shouldBe 2
        cadastrados.counts[PreviewTesterStatus.CADASTRADO] shouldBe 1
        client.admin(HttpMethod.Get, "/internal/admin/preview-testers?status=OUTRA").status shouldBe HttpStatusCode.BadRequest
    }

    @Test
    fun `editar troca nome, e-mail e situacao, recusa e-mail de outra inscricao e id inexistente`() = testApplication {
        application { lobbyModule(deps()) }
        client.signUp(email = "a@exemplo.com")
        client.signUp(email = "b@exemplo.com")
        val a = client.page().testers.first { it.email == "a@exemplo.com" }
        fun body(name: String, email: String, status: PreviewTesterStatus) =
            json.encodeToString(AdminUpdatePreviewTesterRequest.serializer(), AdminUpdatePreviewTesterRequest(name, email, status))

        val ok = client.admin(HttpMethod.Put, "/internal/admin/preview-testers/${a.id}", body("Ana Souza", "ANA@exemplo.com", PreviewTesterStatus.VERIFICAR))
        ok.status shouldBe HttpStatusCode.OK
        val edited = json.decodeFromString<PreviewTesterDto>(ok.bodyAsText())
        edited.name shouldBe "Ana Souza"
        edited.email shouldBe "ana@exemplo.com"
        edited.status shouldBe PreviewTesterStatus.VERIFICAR

        client.admin(HttpMethod.Put, "/internal/admin/preview-testers/${a.id}", body("Ana", "b@exemplo.com", PreviewTesterStatus.EXCLUIDO))
            .status shouldBe HttpStatusCode.Conflict
        client.admin(HttpMethod.Put, "/internal/admin/preview-testers/999", body("Ana", "z@exemplo.com", PreviewTesterStatus.EXCLUIDO))
            .status shouldBe HttpStatusCode.NotFound
        client.admin(HttpMethod.Put, "/internal/admin/preview-testers/${a.id}", body("Ana", "invalido", PreviewTesterStatus.EXCLUIDO))
            .status shouldBe HttpStatusCode.BadRequest
    }

    @Test
    fun `rotas da console exigem o segredo do admin`() = testApplication {
        application { lobbyModule(deps()) }
        client.admin(HttpMethod.Get, "/internal/admin/preview-testers", secret = "errado").status shouldBe HttpStatusCode.Unauthorized
    }
}
