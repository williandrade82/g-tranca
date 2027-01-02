package com.gtranca.online.admin

import com.gtranca.online.contracts.AdminDecideReportRequest
import com.gtranca.online.contracts.AdminReportsPage
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.ReportDto
import com.gtranca.online.contracts.ReportOutcome
import com.gtranca.online.contracts.ReportReason
import com.gtranca.online.contracts.ReportStatus
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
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

/** Sec18.14: fila de denuncias no console. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminReportsTest {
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

    private val report = ReportDto(7, 1_000L, "E_beto", "Beto", "/9j/", ReportReason.FOTO, "feia", "E_ana", "Ana", "Beto", hasPhoto = true)

    private class Lobby(private val report: ReportDto) : FakeLobbyAdminGateway() {
        val decided = mutableListOf<Pair<Long, AdminDecideReportRequest>>()
        var asked: Triple<ReportStatus, Int, Int>? = null
        var answer: ReportDecision = ReportDecision.Done("E_beto")
        override suspend fun reports(status: ReportStatus, limit: Int, offset: Int): AdminReportsPage {
            asked = Triple(status, limit, offset)
            return AdminReportsPage(1, 1, listOf(report))
        }
        override suspend fun decideReport(id: Long, request: AdminDecideReportRequest): ReportDecision {
            decided += id to request
            return answer
        }
    }

    private suspend fun HttpClient.decide(token: String, body: String) =
        post("/admin/reports/7/decide") { header("Authorization", "Bearer $token"); setBody(body) }

    @Test
    fun `18_14 leitor ve a fila e nao decide`() = testApplication {
        val lobby = Lobby(report)
        val d = deps(lobby)
        application { adminModule(d) }
        client.get("/admin/reports").status.value shouldBe 401
        val token = client.loginAs(d, Role.LEITOR)
        val r = client.get("/admin/reports?status=DECIDIDA&offset=20") { header("Authorization", "Bearer $token") }
        json.decodeFromString(ReportsPageResponse.serializer(), r.bodyAsText()).run { items shouldBe listOf(report); waiting shouldBe 1 }
        lobby.asked shouldBe Triple(ReportStatus.DECIDIDA, 20, 20)
        client.get("/admin/reports?status=XIS") { header("Authorization", "Bearer $token") }.status.value shouldBe 400
        client.decide(token, """{"reason":"nome ofensivo"}""").status.value shouldBe 403
        lobby.decided.size shouldBe 0
    }

    @Test
    fun `18_14 operador decide com motivo, uma vez, e fica na auditoria`() = testApplication {
        val lobby = Lobby(report)
        val d = deps(lobby)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)
        client.decide(token, """{"removePhoto":true,"reason":""}""").status.value shouldBe 400
        val body = """{"removePhoto":true,"block":true,"reason":"foto impropria","operationId":"op1"}"""
        repeat(2) { client.decide(token, body).status.value shouldBe 200 }
        lobby.decided shouldBe listOf(7L to AdminDecideReportRequest(ReportOutcome(photoRemoved = true, blocked = true), "foto impropria"))
        auditRows("DECIDIR_DENUNCIA").single().run {
            this["alvo_id"] shouldBe "E_beto"
            this["motivo"] shouldBe "foto impropria"
            this["detalhe"] shouldBe "denúncia 7: foto apagada, conta bloqueada"
        }
        client.decide(token, """{"reason":"nada de errado","operationId":"op2"}""").status.value shouldBe 200
        auditRows("DECIDIR_DENUNCIA").map { it["detalhe"] } shouldBe listOf("denúncia 7: foto apagada, conta bloqueada", "denúncia 7: arquivada")
    }

    @Test
    fun `18_14 decidida por outra pessoa, inexistente ou lobby fora nao entra na auditoria`() = testApplication {
        val lobby = Lobby(report)
        val d = deps(lobby)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)
        val body = """{"reason":"nada de errado"}"""
        lobby.answer = ReportDecision.AlreadyDecided
        client.decide(token, body).status.value shouldBe 409
        lobby.answer = ReportDecision.NotFound
        client.decide(token, body).status.value shouldBe 404
        auditRows("DECIDIR_DENUNCIA").size shouldBe 0
    }

    @Test
    fun `18_14 sem o lobby a tela diz que esta fora`() = testApplication {
        val d = deps(null)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)
        val r = client.get("/admin/reports") { header("Authorization", "Bearer $token") }
        r.status.value shouldBe 503
        json.decodeFromString(ApiError.serializer(), r.bodyAsText()).code shouldBe ErrorCode.SERVICO_INDISPONIVEL
    }
}
