package com.gtranca.online.lobby

import com.gtranca.online.contracts.ADMIN_API_VERSION
import com.gtranca.online.contracts.ADMIN_API_VERSION_HEADER
import com.gtranca.online.contracts.ADMIN_SECRET_HEADER
import com.gtranca.online.contracts.AcceptTermsRequest
import com.gtranca.online.contracts.AdminDecideReportRequest
import com.gtranca.online.contracts.AdminReportsPage
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.ConductView
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GameEndReason
import com.gtranca.online.contracts.GuestPhoto
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PlayerName
import com.gtranca.online.contracts.ReportOutcome
import com.gtranca.online.contracts.ReportPlayerRequest
import com.gtranca.online.contracts.ReportReason
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TermsOfUse
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import java.util.Base64

/** §18.14: termos de uso, denuncia de jogador e o que a equipe decide. As mesmas regras na memoria e no Postgres. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReportsTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }
    private fun jpeg(n: Int) = Base64.getEncoder().encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), n.toByte()))
    private val rules = TableRules(TableMode.DUPLAS, "{}")
    private val day = 24 * 3_600_000L

    @AfterAll
    fun stop() = pg.close()

    private class Player(val id: String, val name: String, val token: String) {
        val guest get() = Guest(id, name)
    }

    private inner class Bench(postgres: Boolean) {
        var now = 1_800_000_000_000L
        val d = LobbyDeps(
            clock = { now }, emailPasswordCost = 4, guestCreationPerMinute = 1_000, ipLimitPerMinute = 10_000, tokenLimitPerMinute = 10_000, maintainEveryMs = 0,
            adminSecret = "segredo", reportStore = if (postgres) PostgresReportStore(db) else InMemoryReportStore(),
            historyStore = if (postgres) PostgresMatchHistoryStore(db) else InMemoryMatchHistoryStore(),
            emailAccountPersistence = if (postgres) PostgresEmailAccountPersistence(db) else null,
        )

        fun account(name: String): Player {
            val (id, _) = d.emailAccounts.register("${name.lowercase()}@example.com", "segredo1", name)
            return Player(id, name, d.guests.createSession(id, name).token)
        }

        fun guest(name: String) = d.guests.create(name).let { Player(it.id, name, it.token) }

        private var games = 0
        fun played(a: Player, b: Player) = d.history.record(
            MatchResultReport(
                "j${games++}", "ABC234", now - 600_000, now, TableRules(TableMode.INDIVIDUAL, "{}"), GameEndReason.PONTUACAO, listOf(1500, 900), 1, 0,
                listOf(
                    MatchResultSeat(0, accountId = a.id, name = a.name, outcome = MatchOutcome.VITORIA),
                    MatchResultSeat(1, accountId = b.id, name = b.name, outcome = MatchOutcome.DERROTA),
                ),
            ),
        )
    }

    private fun both(name: String, block: suspend ApplicationTestBuilder.(Bench) -> Unit) = listOf(false, true).map { postgres ->
        DynamicTest.dynamicTest("$name (${if (postgres) "postgres" else "memoria"})") {
            if (postgres) {
                db.connection.use {
                    it.createStatement().execute("TRUNCATE lobby.denuncia, lobby.conteudo_apagado, lobby.termos_aceite, lobby.jogo_online, lobby.jogo_online_assento, lobby.conta_email")
                }
            }
            val b = Bench(postgres)
            testApplication {
                application { lobbyModule(b.d) }
                block(b)
            }
        }
    }

    private suspend fun HttpClient.send(p: Player, verb: HttpMethod, path: String, body: String? = null): HttpResponse = request("/api/lobby/$path") {
        method = verb
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header(HttpHeaders.Authorization, "Bearer ${p.token}")
        body?.let { setBody(it) }
    }

    private suspend fun HttpClient.report(p: Player, id: String, reason: ReportReason = ReportReason.NOME, text: String = "") =
        send(p, HttpMethod.Post, "reports", OnlineJson.encodeToString(ReportPlayerRequest.serializer(), ReportPlayerRequest(id, reason, text)))

    private suspend fun HttpClient.terms(p: Player, version: Int = TermsOfUse.VERSION) =
        send(p, HttpMethod.Put, "terms", OnlineJson.encodeToString(AcceptTermsRequest.serializer(), AcceptTermsRequest(version)))

    private suspend fun HttpClient.conduct(p: Player): ConductView = OnlineJson.decodeFromString(terms(p).bodyAsText())

    private suspend fun HttpClient.rename(p: Player, name: String): String =
        OnlineJson.decodeFromString<PlayerName>(
            send(p, HttpMethod.Put, "guests/me/name", OnlineJson.encodeToString(PlayerName.serializer(), PlayerName(name))).bodyAsText(),
        ).name

    private suspend fun HttpClient.photo(p: Player, photo: String?) =
        send(p, HttpMethod.Put, "guests/me/photo", OnlineJson.encodeToString(GuestPhoto.serializer(), GuestPhoto(photo))).status.value

    private suspend fun HttpClient.queue(status: String = "ESPERANDO", query: String = ""): AdminReportsPage = OnlineJson.decodeFromString(
        request("/internal/admin/reports?status=$status$query") { header(ADMIN_SECRET_HEADER, "segredo"); header(ADMIN_API_VERSION_HEADER, ADMIN_API_VERSION) }.bodyAsText(),
    )

    private suspend fun HttpClient.decide(id: Long, outcome: ReportOutcome): HttpResponse = request("/internal/admin/reports/$id/decide") {
        method = HttpMethod.Post
        header(ADMIN_SECRET_HEADER, "segredo"); header(ADMIN_API_VERSION_HEADER, ADMIN_API_VERSION)
        setBody(OnlineJson.encodeToString(AdminDecideReportRequest.serializer(), AdminDecideReportRequest(outcome, "motivo do teste")))
    }

    private suspend fun HttpResponse.code() = OnlineJson.decodeFromString<ApiError>(bodyAsText()).code

    @TestFactory
    fun `18_14 so se denuncia quem foi encontrado no jogo`() = both("encontro") { b ->
        val ana = b.account("Ana")
        val stranger = b.account("Beto")
        client.report(ana, stranger.id).code() shouldBe ErrorCode.SEM_PERMISSAO
        client.report(ana, ana.id).code() shouldBe ErrorCode.SEM_PERMISSAO
        client.report(ana, "E_ninguem").code() shouldBe ErrorCode.SEM_PERMISSAO
        client.queue().total shouldBe 0
        b.now += 3_600_000

        // mesma mesa, mesmo sendo convidados
        val (zeca, duda) = listOf("Zeca", "Duda").map { b.guest(it) }
        val table = b.d.service.createTable(duda.guest, rules)
        b.d.service.join(zeca.guest, table.id, 1)
        client.report(zeca, duda.id).status.value shouldBe 200
        // jogou ha pouco
        val recent = b.account("Caio")
        b.played(ana, recent)
        client.report(ana, recent.id).status.value shouldBe 200
        // amigo, e pedido recebido
        val friend = b.account("Davi")
        b.d.friends.request(friend.id, ana.id)
        client.report(ana, friend.id).status.value shouldBe 200
        client.queue().reports.map { it.playerName } shouldBe listOf("Duda", "Caio", "Davi")
        b.d.reportStore.decide(client.queue().reports.last().id, ReportOutcome(), b.now)
        b.d.friends.accept(ana.id, b.d.friends.receivedRequests(ana.id).single().id)
        client.report(ana, friend.id).status.value shouldBe 200
        client.queue().waiting shouldBe 3
    }

    @TestFactory
    fun `18_14 guarda a copia do nome e da foto, uma esperando por par, no maximo 5 por hora`() = both("copia") { b ->
        val (ana, beto, caio) = listOf("Ana", "Beto", "Caio").map { b.account(it) }
        b.played(ana, beto)
        b.played(caio, beto)
        client.photo(beto, jpeg(1)) shouldBe 200
        client.report(ana, beto.id, ReportReason.FOTO, "  feio\u0007\nmesmo ").status.value shouldBe 200
        client.rename(beto, "Santo") shouldBe "Santo"
        client.photo(beto, null) shouldBe 200
        client.report(ana, beto.id, ReportReason.OUTRO).status.value shouldBe 200 // repetir responde igual e nao cria outra
        client.report(caio, beto.id).status.value shouldBe 200
        val page = client.queue()
        page.total shouldBe 2
        page.reports.first().run {
            playerName shouldBe "Beto"
            photoBase64 shouldBe jpeg(1)
            text shouldBe "feio\nmesmo"
            reason shouldBe ReportReason.FOTO
            reporterName shouldBe "Ana"
            currentName shouldBe "Santo"
            hasPhoto shouldBe false
            otherOpen shouldBe 1
        }
        client.queue(query = "&limit=1&offset=1").reports.single().reporterName shouldBe "Caio"
        client.report(ana, beto.id, text = "x".repeat(301)).code() shouldBe ErrorCode.REQUISICAO_INVALIDA
        repeat(3) { client.report(ana, beto.id).status.value shouldBe 200 }
        client.report(ana, beto.id).code() shouldBe ErrorCode.LIMITE_DE_TAXA
        b.now += 3_600_000
        client.report(ana, beto.id).status.value shouldBe 200
    }

    @TestFactory
    fun `18_14 apagar o nome vale em todo lugar e o mesmo nome nao volta`() = both("nome") { b ->
        val (ana, beto) = listOf("Ana", "Nome Feio").map { b.account(it.replace(" ", "")).let { p -> b.d.rename(p.id, it); Player(p.id, it, p.token) } }
        b.played(ana, beto)
        val table = b.d.service.createTable(beto.guest, rules)
        client.report(ana, beto.id)
        val id = client.queue().reports.single().id
        client.decide(id, ReportOutcome(nameRemoved = true)).status.value shouldBe 200

        b.d.emailAccounts.nameOf(beto.id) shouldBe "Jogador"
        b.d.service.adminTable(table.id).seats.mapNotNull { it.name } shouldBe listOf("Jogador")
        b.d.history.of(ana.id, null).games.single().opponents.single().name shouldBe "Jogador"
        client.conduct(beto) shouldBe ConductView(nameRemoved = true)
        // O app manda o nome do Perfil de novo a cada abertura: nem volta, nem gasta o limite de trocas.
        repeat(30) { client.rename(beto, "Nome Feio") shouldBe "Jogador" }
        client.rename(beto, "NOME  feio!") shouldBe "Jogador"
        client.rename(beto, "Bonito") shouldBe "Bonito"
        client.conduct(beto) shouldBe ConductView()
        client.rename(beto, "Nome Feio") shouldBe "Bonito"
        client.rename(ana, "Nome Feio") shouldBe "Nome Feio" // so vale para quem teve o nome apagado

        // Repetir a decisao nao muda nada; outra decisao e recusada.
        client.decide(id, ReportOutcome(nameRemoved = true)).status.value shouldBe 200
        b.d.emailAccounts.nameOf(beto.id) shouldBe "Bonito"
        client.decide(id, ReportOutcome()).status.value shouldBe 409
        client.decide(999_999, ReportOutcome()).status.value shouldBe 404
        client.queue().waiting shouldBe 0
        client.queue("DECIDIDA").reports.single().outcome shouldBe ReportOutcome(nameRemoved = true)
    }

    @TestFactory
    fun `18_14 apagar a foto da copia e a atual, e bloquear a conta`() = both("foto") { b ->
        val (ana, beto) = listOf("Ana", "Beto").map { b.account(it) }
        b.played(ana, beto)
        client.photo(beto, jpeg(1))
        client.report(ana, beto.id, ReportReason.FOTO)
        client.photo(beto, jpeg(2))
        client.decide(client.queue().reports.single().id, ReportOutcome(photoRemoved = true, blocked = true)).status.value shouldBe 200
        b.d.guests.photo(beto.id) shouldBe null
        b.d.accountBlocks.isBlocked(beto.id) shouldBe true
        b.d.emailAccounts.nameOf(beto.id) shouldBe "Beto"
        listOf(jpeg(1), jpeg(2)).forEach { client.photo(beto, it) shouldBe 200; b.d.guests.photo(beto.id) shouldBe null }
        client.conduct(beto) shouldBe ConductView(photoRemoved = true)
        client.photo(beto, jpeg(3))
        b.d.guests.photo(beto.id) shouldBe jpeg(3)
        client.conduct(beto) shouldBe ConductView()
    }

    @TestFactory
    fun `18_14 arquivar nao muda nada, e a decidida some em 90 dias`() = both("prazo") { b ->
        val (ana, beto, caio) = listOf("Ana", "Beto", "Caio").map { b.account(it) }
        listOf(beto, caio).forEach { b.played(ana, it); client.report(ana, it.id) }
        client.decide(client.queue().reports.first().id, ReportOutcome()).status.value shouldBe 200
        b.d.emailAccounts.nameOf(beto.id) shouldBe "Beto"
        client.conduct(beto) shouldBe ConductView()
        b.now += 90 * day
        b.d.reports.purgeOld() shouldBe 0
        b.now += 1
        b.d.reports.purgeOld() shouldBe 1
        client.queue("DECIDIDA").total shouldBe 0
        client.queue().reports.single().playerName shouldBe "Caio" // a que espera nao vence
    }

    @TestFactory
    fun `18_1 excluir a conta apaga as denuncias contra ela e tira o nome das que ela fez`() = both("excluir") { b ->
        val (ana, beto, caio) = listOf("Ana", "Beto", "Caio").map { b.account(it) }
        b.played(ana, beto)
        b.played(ana, caio)
        client.report(beto, ana.id)
        client.report(ana, caio.id)
        b.d.deleteAccount(ana.id)
        client.queue().reports.single().run {
            playerName shouldBe "Caio"
            reporterId shouldBe null
            reporterName shouldBe "Jogador removido"
        }
    }

    @TestFactory
    fun `18_14 aceite dos termos vale para convidado e conta, so de versao que existe`() = both("termos") { b ->
        listOf(b.account("Ana"), b.guest("Zeca")).forEach { client.conduct(it) shouldBe ConductView() }
        client.terms(b.guest("Duda"), 0).code() shouldBe ErrorCode.REQUISICAO_INVALIDA
        client.terms(b.guest("Duda"), TermsOfUse.VERSION + 1).code() shouldBe ErrorCode.REQUISICAO_INVALIDA
    }

    @TestFactory
    fun `18_14 a fila so abre com o segredo do console`() = both("segredo") { _ ->
        client.request("/internal/admin/reports?status=ESPERANDO").status.value shouldBe 401
        client.request("/internal/admin/reports/1/decide") { method = HttpMethod.Post; setBody("{}") }.status.value shouldBe 401
    }
}
