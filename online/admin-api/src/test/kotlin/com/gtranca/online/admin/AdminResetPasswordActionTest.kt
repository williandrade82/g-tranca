package com.gtranca.online.admin

import com.gtranca.online.contracts.AdminResetPasswordResponse
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.ErrorCode
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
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

/**
 * Sec18.7 "Redefinir senha": operador+, motivo obrigatorio, so para conta de E-MAIL. Foco especial: a senha
 * temporaria NUNCA fica gravada em `admin.auditoria` (nem em `resultado`, nem em `detalhe`) - ver KDoc da rota
 * em `Main.kt` para o porque isto foge do padrao de idempotencia-com-resposta das rotas vizinhas.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminResetPasswordActionTest {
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

    private suspend fun HttpClient.loginAs(d: AdminDeps, role: Role): String {
        d.store.seedFirstAdmin("admin@exemplo.com", "segredo123")
        val adminToken = json.decodeFromString(LoginResponse.serializer(), login("admin@exemplo.com", "segredo123").bodyAsText()).token
        post("/admin/team") {
            header("Authorization", "Bearer $adminToken")
            setBody(json.encodeToString(CreateMemberRequest.serializer(), CreateMemberRequest("membro@exemplo.com", "segredo123", role, "cadastro para o teste")))
        }
        return json.decodeFromString(LoginResponse.serializer(), login("membro@exemplo.com", "segredo123").bodyAsText()).token
    }

    /** Linhas inteiras de admin.auditoria (todas as colunas texto), para confirmar que a senha nunca aparece nelas. */
    private fun auditRowsRaw(action: String): List<Map<String, String?>> = db.connection.use { c ->
        c.prepareStatement("SELECT operacao_id, motivo, detalhe, resultado FROM admin.auditoria WHERE acao = ?").use { st ->
            st.setString(1, action)
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        add(mapOf("operacao_id" to rs.getString(1), "motivo" to rs.getString(2), "detalhe" to rs.getString(3), "resultado" to rs.getString(4)))
                    }
                }
            }
        }
    }

    private fun fakeLobby(onReset: (String) -> AdminResetPasswordResponse? = { _ -> AdminResetPasswordResponse("senha-temp-ABC123", 2) }) =
        object : FakeLobbyAdminGateway() {
            override suspend fun resetPassword(id: String): AdminResetPasswordResponse? = onReset(id)
        }

    @Test
    fun `18_7 sem token da 401`() = testApplication {
        application { adminModule(deps()) }
        client.post("/admin/accounts/G_1/reset-password") { setBody("""{"reason":"teste"}""") }.status.value shouldBe 401
    }

    @Test
    fun `18_7 leitor nao pode redefinir senha`() = testApplication {
        val d = deps(lobbyAdmin = fakeLobby())
        application { adminModule(d) }
        val leitorToken = client.loginAs(d, Role.LEITOR)

        val r = client.post("/admin/accounts/G_1/reset-password") {
            header("Authorization", "Bearer $leitorToken")
            setBody(json.encodeToString(AccountActionRequest.serializer(), AccountActionRequest("teste")))
        }
        r.status.value shouldBe 403
        json.decodeFromString(ApiError.serializer(), r.bodyAsText()).code shouldBe ErrorCode.SEM_PERMISSAO
    }

    @Test
    fun `18_7 operador redefine a senha, recebe a senha temporaria e a contagem de sessoes encerradas`() = testApplication {
        var chamou: String? = null
        val d = deps(lobbyAdmin = fakeLobby(onReset = { id -> chamou = id; AdminResetPasswordResponse("senha-temp-XYZ789", 3) }))
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)

        val r = client.post("/admin/accounts/G_1/reset-password") {
            header("Authorization", "Bearer $token")
            setBody(json.encodeToString(AccountActionRequest.serializer(), AccountActionRequest("suporte: usuario esqueceu a senha")))
        }
        r.status.value shouldBe 200
        chamou shouldBe "G_1"
        val body = json.decodeFromString(AdminResetPasswordResponse.serializer(), r.bodyAsText())
        body.temporaryPassword shouldBe "senha-temp-XYZ789"
        body.sessionsRevoked shouldBe 3
    }

    @Test
    fun `18_7 redefinir senha sem motivo da 400, nunca chama o lobby-service`() = testApplication {
        var chamado = false
        val d = deps(lobbyAdmin = fakeLobby(onReset = { _ -> chamado = true; AdminResetPasswordResponse("x", 0) }))
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)

        val r = client.post("/admin/accounts/G_1/reset-password") {
            header("Authorization", "Bearer $token")
            setBody(json.encodeToString(AccountActionRequest.serializer(), AccountActionRequest("")))
        }
        r.status.value shouldBe 400
        chamado shouldBe false
    }

    @Test
    fun `18_7 conta inexistente ou sem senha (Google ou convidado) da 404`() = testApplication {
        val d = deps(lobbyAdmin = fakeLobby(onReset = { _ -> null }))
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)

        val r = client.post("/admin/accounts/G_1/reset-password") {
            header("Authorization", "Bearer $token")
            setBody(json.encodeToString(AccountActionRequest.serializer(), AccountActionRequest("motivo valido")))
        }
        r.status.value shouldBe 404
        json.decodeFromString(ApiError.serializer(), r.bodyAsText()).code shouldBe ErrorCode.REQUISICAO_INVALIDA
    }

    @Test
    fun `18_7 lobby-service fora do ar da 503, e nao grava auditoria`() = testApplication {
        val lobbyAdmin = object : FakeLobbyAdminGateway() {
            override suspend fun resetPassword(id: String): AdminResetPasswordResponse? = throw LobbyAdminGatewayException("timeout")
        }
        val d = deps(lobbyAdmin = lobbyAdmin)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)

        val r = client.post("/admin/accounts/G_1/reset-password") {
            header("Authorization", "Bearer $token")
            setBody(json.encodeToString(AccountActionRequest.serializer(), AccountActionRequest("motivo valido")))
        }
        r.status.value shouldBe 503
        auditRowsRaw("REDEFINIR_SENHA_CONTA") shouldBe emptyList()
    }

    @Test
    fun `18_7 a senha temporaria NUNCA aparece em admin auditoria (nem resultado, nem detalhe, nem motivo)`() = testApplication {
        val senhaSecreta = "senha-temp-NUNCA-SALVA-9f8e7d"
        val d = deps(lobbyAdmin = fakeLobby(onReset = { _ -> AdminResetPasswordResponse(senhaSecreta, 1) }))
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)

        val r = client.post("/admin/accounts/G_1/reset-password") {
            header("Authorization", "Bearer $token")
            setBody(json.encodeToString(AccountActionRequest.serializer(), AccountActionRequest("suporte: troca de senha", operationId = "op-reset-1")))
        }
        r.status.value shouldBe 200
        // A senha aparece na RESPOSTA ao operador (isso e esperado, e a unica vez que ela e mostrada)...
        r.bodyAsText() shouldBe json.encodeToString(AdminResetPasswordResponse.serializer(), AdminResetPasswordResponse(senhaSecreta, 1))

        // ...mas nunca na linha gravada em admin.auditoria: nenhuma coluna de texto contem a senha.
        val rows = auditRowsRaw("REDEFINIR_SENHA_CONTA")
        rows.size shouldBe 1
        val row = rows.first()
        row["motivo"]?.shouldNotContain(senhaSecreta)
        row["detalhe"]?.shouldNotContain(senhaSecreta)
        row["resultado"] shouldBe null
        row["detalhe"] shouldBe "sessões encerradas: 1"

        // Confere a tabela inteira (todas as colunas texto), para nao deixar escapar uma coluna nova no futuro.
        val raw = db.connection.use { c ->
            c.prepareStatement("SELECT * FROM admin.auditoria WHERE acao = 'REDEFINIR_SENHA_CONTA'").use { st ->
                st.executeQuery().use { rs ->
                    val meta = rs.metaData
                    buildList {
                        while (rs.next()) {
                            add((1..meta.columnCount).joinToString("|") { i -> rs.getString(i).orEmpty() })
                        }
                    }
                }
            }
        }
        raw.forEach { it shouldNotContain senhaSecreta }
    }

    @Test
    fun `18_7 operationId repetido chama o lobby-service de NOVO e pode gerar senha diferente (nao e idempotente pelo valor)`() = testApplication {
        var chamadas = 0
        val lobbyAdmin = object : FakeLobbyAdminGateway() {
            override suspend fun resetPassword(id: String): AdminResetPasswordResponse? {
                chamadas++
                return AdminResetPasswordResponse("senha-$chamadas", chamadas)
            }
        }
        val d = deps(lobbyAdmin = lobbyAdmin)
        application { adminModule(d) }
        val token = client.loginAs(d, Role.OPERADOR)

        val respostas = (1..2).map {
            val r = client.post("/admin/accounts/G_1/reset-password") {
                header("Authorization", "Bearer $token")
                setBody(json.encodeToString(AccountActionRequest.serializer(), AccountActionRequest("motivo valido", operationId = "op-reset-repetido")))
            }
            json.decodeFromString(AdminResetPasswordResponse.serializer(), r.bodyAsText()).temporaryPassword
        }
        // Critico: ao contrario de /block e /revoke-sessions, o MESMO operationId chama o gateway as DUAS vezes
        // (decisao deliberada, ver KDoc em Main.kt): nunca cacheia a senha no AuditLog.
        chamadas shouldBe 2
        respostas shouldBe listOf("senha-1", "senha-2")
    }
}
