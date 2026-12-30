package com.gtranca.online.lobby

import com.gtranca.online.contracts.ADMIN_API_VERSION
import com.gtranca.online.contracts.ADMIN_API_VERSION_HEADER
import com.gtranca.online.contracts.ADMIN_SECRET_HEADER
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.AckPlayerEventsRequest
import com.gtranca.online.contracts.AdminUpdatePreviewTesterRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PlayerEventDto
import com.gtranca.online.contracts.PlayerEventType
import com.gtranca.online.contracts.PlayerEventsResponse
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
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/** §18.7 "Gatilhos de envio": o que vira evento, contra o Postgres de verdade. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LobbyPlayerEventsTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }
    private var now = 1_800_000_000_000L

    @AfterAll
    fun stop() = pg.close()

    @BeforeEach
    fun clean() {
        db.connection.use { it.createStatement().execute("TRUNCATE lobby.evento_email, lobby.previewtesters") }
    }

    private fun deps() = LobbyDeps(
        clock = { now }, adminSecret = "segredo-admin", emailPasswordCost = 4, walletLinker = { _, _ -> false },
        previewTesters = PostgresPreviewTesterStore(db), events = PostgresPlayerEventStore(db),
    )

    private suspend fun HttpClient.admin(method: HttpMethod, path: String, body: String? = null, secret: String = "segredo-admin"): HttpResponse =
        request(path) {
            this.method = method
            header(ADMIN_SECRET_HEADER, secret)
            header(ADMIN_API_VERSION_HEADER, ADMIN_API_VERSION)
            body?.let { setBody(it) }
        }

    private suspend fun HttpClient.events(): List<PlayerEventDto> =
        json.decodeFromString<PlayerEventsResponse>(admin(HttpMethod.Get, "/internal/admin/events").bodyAsText()).events

    @Test
    fun `testador - inscricao e mudanca de situacao, sem repetir quando nada mudou`() = testApplication {
        application { lobbyModule(deps()) }
        repeat(2) {
            client.request("/api/lobby/preview-testers") {
                method = HttpMethod.Post
                contentType(ContentType.Application.FormUrlEncoded)
                setBody("nome=Maria+Silva&email=maria%40x.com&consentimento=sim")
            }.status.value shouldBe 200
        }
        val id = PostgresPreviewTesterStore(db).list(null, 1, 0).second.single().id
        suspend fun edit(name: String, status: PreviewTesterStatus) = client.admin(
            HttpMethod.Put, "/internal/admin/preview-testers/$id", json.encodeToString(AdminUpdatePreviewTesterRequest(name, "maria@x.com", status)),
        ).status.value shouldBe 200
        edit("Maria S.", PreviewTesterStatus.PENDENTE) // so o nome: nao e evento
        edit("Maria S.", PreviewTesterStatus.CADASTRADO)
        edit("Maria S.", PreviewTesterStatus.CADASTRADO)
        edit("Maria S.", PreviewTesterStatus.VERIFICAR)
        edit("Maria S.", PreviewTesterStatus.EXCLUIDO) // sem gatilho
        edit("Maria S.", PreviewTesterStatus.PENDENTE)
        val events = client.events()
        events.map { it.type } shouldContainExactly listOf(
            PlayerEventType.TESTADOR_INSCRITO, PlayerEventType.TESTADOR_CADASTRADO, PlayerEventType.TESTADOR_VERIFICAR, PlayerEventType.TESTADOR_PENDENTE,
        )
        events[1].run { email shouldBe "maria@x.com"; name shouldBe "Maria S."; whenMs shouldBe now }

        // Confirmar apaga; repetir a confirmacao nao e erro.
        val ack = json.encodeToString(AckPlayerEventsRequest(events.take(3).map { it.id }))
        repeat(2) { client.admin(HttpMethod.Post, "/internal/admin/events/ack", ack).status.value shouldBe 200 }
        client.events().map { it.type } shouldContainExactly listOf(PlayerEventType.TESTADOR_PENDENTE)
    }

    @Test
    fun `conta - criada, bloqueada, desbloqueada e senha redefinida`() = testApplication {
        application { lobbyModule(deps()) }
        val login: AccountLogin = json.decodeFromString(
            client.request("/api/lobby/accounts/email/register") {
                method = HttpMethod.Post
                header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                setBody(json.encodeToString(EmailRegisterRequest(" Ana@X.com ", "segredo123", "Ana")))
            }.bodyAsText(),
        )
        repeat(2) { client.admin(HttpMethod.Post, "/internal/admin/accounts/${login.id}/block", "{}").status.value shouldBe 200 }
        repeat(2) { client.admin(HttpMethod.Post, "/internal/admin/accounts/${login.id}/unblock").status.value shouldBe 200 }
        client.admin(HttpMethod.Post, "/internal/admin/accounts/${login.id}/reset-password").status.value shouldBe 200
        // Convidado nao tem e-mail: bloquear nao vira evento.
        client.admin(HttpMethod.Post, "/internal/admin/accounts/convidado-qualquer/block", "{}").status.value shouldBe 200
        val events = client.events()
        events.map { it.type } shouldContainExactly listOf(
            PlayerEventType.CONTA_CRIADA, PlayerEventType.CONTA_BLOQUEADA, PlayerEventType.CONTA_DESBLOQUEADA, PlayerEventType.SENHA_REDEFINIDA,
        )
        events.map { it.email }.toSet() shouldBe setOf("ana@x.com")
    }

    @Test
    fun `sem o segredo do console nao le nem confirma, e evento nao lido some em 7 dias`() = testApplication {
        application { lobbyModule(deps()) }
        val store = PostgresPlayerEventStore(db)
        store.record(PlayerEventType.CONTA_CRIADA, "velha@x.com", "V", now)
        client.admin(HttpMethod.Get, "/internal/admin/events", secret = "errado").status.value shouldBe 401
        client.admin(HttpMethod.Post, "/internal/admin/events/ack", """{"ids":[1]}""", secret = "errado").status.value shouldBe 401
        store.record(PlayerEventType.CONTA_CRIADA, "nova@x.com", "N", now + 8L * 24 * 3_600_000L)
        store.pending(10).map { it.email } shouldContainExactly listOf("nova@x.com")
    }
}
