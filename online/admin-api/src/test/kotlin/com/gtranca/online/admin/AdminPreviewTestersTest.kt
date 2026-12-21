package com.gtranca.online.admin

import com.gtranca.online.contracts.AdminPreviewTestersPage
import com.gtranca.online.contracts.AdminUpdatePreviewTesterRequest
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.PreviewTesterDto
import com.gtranca.online.contracts.PreviewTesterStatus
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import javax.sql.DataSource
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/** Tela Testadores (pedido de 21/12/2026): inscricoes do teste fechado, agregadas do lobby-service. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminPreviewTestersTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val pg = EmbeddedPostgres.start()
    private val db: DataSource = pg.postgresDatabase.also { Database.migrate(it) }

    @BeforeEach
    fun clean() {
        db.connection.use { it.createStatement().execute("DROP SCHEMA IF EXISTS admin CASCADE") }
        Database.migrate(db)
    }

    @AfterAll
    fun stop() = pg.close()

    private fun deps(lobbyAdmin: LobbyAdminGateway? = null) =
        AdminDeps(store = TeamStore(db, passwordCost = 4), sessions = SessionStore(db), ipLimitPerMinute = 1_000, lobbyAdmin = lobbyAdmin)

    private suspend fun HttpClient.login(email: String, password: String): HttpResponse =
        post("/admin/login") { setBody(json.encodeToString(LoginRequest.serializer(), LoginRequest(email, password))) }

    /** Cadastra o administrador semente e mais um membro com [role], devolve o token do membro novo. */
    private suspend fun HttpClient.loginAs(d: AdminDeps, role: Role): String {
        d.store.seedFirstAdmin("admin@exemplo.com", "segredo123")
        val adminToken = json.decodeFromString(LoginResponse.serializer(), login("admin@exemplo.com", "segredo123").bodyAsText()).token
        post("/admin/team") {
            header("Authorization", "Bearer $adminToken")
            setBody(json.encodeToString(CreateMemberRequest.serializer(), CreateMemberRequest("membro@exemplo.com", "segredo123", role, "cadastro para o teste")))
        }
        return json.decodeFromString(LoginResponse.serializer(), login("membro@exemplo.com", "segredo123").bodyAsText()).token
    }

    private fun auditRows(action: String): List<Map<String, String?>> = db.connection.use { c ->
        c.prepareStatement("SELECT ator_email, acao, alvo_id, motivo, detalhe FROM admin.auditoria WHERE acao = ?").use { st ->
            st.setString(1, action)
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(mapOf("ator_email" to rs.getString(1), "acao" to rs.getString(2), "alvo_id" to rs.getString(3), "motivo" to rs.getString(4), "detalhe" to rs.getString(5)))
                    }
                }
            }
        }
    }

    private val counts = mapOf(
        PreviewTesterStatus.PENDENTE to 2, PreviewTesterStatus.CADASTRADO to 1,
        PreviewTesterStatus.VERIFICAR to 0, PreviewTesterStatus.EXCLUIDO to 0,
    )

    private fun tester(id: Long = 7, status: PreviewTesterStatus = PreviewTesterStatus.PENDENTE) =
        PreviewTesterDto(id, "Maria da Silva", "maria@exemplo.com", status, 1_000L, 1_000L)

    private fun updateBody(name: String = "Maria S.", email: String = "maria@exemplo.com", status: String = "CADASTRADO", extra: String = "") =
        """{"name":"$name","email":"$email","status":"$status"$extra}"""

    @Test
    fun `sem token da 401 e leitor nao edita`() = testApplication {
        val lobbyAdmin = object : FakeLobbyAdminGateway() {
            override suspend fun previewTesters(status: PreviewTesterStatus?, limit: Int, offset: Int) =
                AdminPreviewTestersPage(1, counts, listOf(tester()))
        }
        val d = deps(lobbyAdmin)
        application { adminModule(d) }
        client.get("/admin/preview-testers").status.value shouldBe 401
        val token = client.loginAs(d, Role.LEITOR)
        client.get("/admin/preview-testers") { header("Authorization", "Bearer $token") }.status.value shouldBe 200
        val r = client.put("/admin/preview-testers/7") { header("Authorization", "Bearer $token"); setBody(updateBody()) }
        r.status.value shouldBe 403
        json.decodeFromString(ApiError.serializer(), r.bodyAsText()).code shouldBe ErrorCode.SEM_PERMISSAO
    }

    @Test
    fun `lista repassa o filtro e devolve os contadores de todas as situacoes`() = testApplication {
        var received: PreviewTesterStatus? = null
        val lobbyAdmin = object : FakeLobbyAdminGateway() {
            override suspend fun previewTesters(status: PreviewTesterStatus?, limit: Int, offset: Int): AdminPreviewTestersPage {
                received = status
                return AdminPreviewTestersPage(1, counts, listOf(tester(status = PreviewTesterStatus.CADASTRADO)))
            }
        }
        val d = deps(lobbyAdmin)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.LEITOR)
        val r = client.get("/admin/preview-testers?status=CADASTRADO") { header("Authorization", "Bearer $token") }
        r.status.value shouldBe 200
        val body = json.decodeFromString(PreviewTestersPageResponse.serializer(), r.bodyAsText())
        received shouldBe PreviewTesterStatus.CADASTRADO
        body.total shouldBe 1
        body.counts shouldBe counts
        body.items.single().status shouldBe PreviewTesterStatus.CADASTRADO
        client.get("/admin/preview-testers?status=QUALQUER") { header("Authorization", "Bearer $token") }.status.value shouldBe 400
    }

    @Test
    fun `operador edita, o e-mail chega normalizado e a auditoria registra`() = testApplication {
        var sent: AdminUpdatePreviewTesterRequest? = null
        val lobbyAdmin = object : FakeLobbyAdminGateway() {
            override suspend fun updatePreviewTester(id: Long, request: AdminUpdatePreviewTesterRequest): PreviewTesterUpdate {
                sent = request
                return PreviewTesterUpdate.Updated(PreviewTesterDto(id, request.name, request.email, request.status, 1_000L, 2_000L))
            }
        }
        val d = deps(lobbyAdmin)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)
        val r = client.put("/admin/preview-testers/7") {
            header("Authorization", "Bearer $token")
            setBody(updateBody(name = "  Maria   S. ", email = " MARIA@Exemplo.com", extra = ""","operationId":"op-1""""))
        }
        r.status.value shouldBe 200
        sent shouldBe AdminUpdatePreviewTesterRequest("Maria S.", "maria@exemplo.com", PreviewTesterStatus.CADASTRADO)
        val rows = auditRows("EDITAR_TESTADOR")
        rows.size shouldBe 1
        rows.single()["alvo_id"] shouldBe "7"
        rows.single()["detalhe"] shouldBe "situação: CADASTRADO"
    }

    @Test
    fun `dados invalidos dao 400 sem chamar o lobby, e-mail de outra inscricao 409, inexistente 404`() = testApplication {
        val lobbyAdmin = object : FakeLobbyAdminGateway() {
            override suspend fun updatePreviewTester(id: Long, request: AdminUpdatePreviewTesterRequest): PreviewTesterUpdate =
                if (id == 404L) PreviewTesterUpdate.NotFound else PreviewTesterUpdate.EmailTaken
        }
        val d = deps(lobbyAdmin)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)
        suspend fun put(id: String, body: String) = client.put("/admin/preview-testers/$id") { header("Authorization", "Bearer $token"); setBody(body) }
        put("7", updateBody(name = "Al")).status.value shouldBe 400
        put("7", updateBody(email = "sem-arroba")).status.value shouldBe 400
        put("7", updateBody(status = "OUTRO")).status.value shouldBe 400
        put("abc", updateBody()).status.value shouldBe 400
        put("7", updateBody()).status.value shouldBe 409
        put("404", updateBody()).status.value shouldBe 404
        auditRows("EDITAR_TESTADOR").size shouldBe 0
    }

    @Test
    fun `lobby fora do ar da 503`() = testApplication {
        val lobbyAdmin = object : FakeLobbyAdminGateway() {
            override suspend fun previewTesters(status: PreviewTesterStatus?, limit: Int, offset: Int): AdminPreviewTestersPage =
                throw LobbyAdminGatewayException("fora do ar")
        }
        val d = deps(lobbyAdmin)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.LEITOR)
        client.get("/admin/preview-testers") { header("Authorization", "Bearer $token") }.status.value shouldBe 503
    }
}
