package com.gtranca.online.lobby

import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.CreateTableRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.ORIGINAL_ROBOTS
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PlaceRobotRequest
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableView
import io.kotest.matchers.collections.shouldBeUnique
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpMethod.Companion.Get
import io.ktor.http.HttpMethod.Companion.Post
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

/** §18.8: o app antigo (versao 4, quatro robos) e o novo (versao 5, oito robos) no mesmo servidor. */
class LobbyCompatTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val newcomers = BotProfile.entries - ORIGINAL_ROBOTS.toSet()

    private inner class App(private val http: HttpClient, val version: Int, val me: GuestIdentity) {
        suspend fun call(method: HttpMethod, path: String, body: String? = null) = http.call(version, method, path, me.token, body)
        suspend fun table(method: HttpMethod, path: String, body: String? = null): TableView {
            val text = call(method, path, body).bodyAsText()
            if (version == 4) newcomers.forEach { text shouldNotContain it.name }
            return json.decodeFromString(text)
        }
    }

    private suspend fun HttpClient.call(version: Int, method: HttpMethod, path: String, token: String?, body: String?): HttpResponse =
        request("/api/lobby/$path") {
            this.method = method
            header(PROTOCOL_HEADER, version)
            if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
            if (body != null) setBody(body)
        }

    private suspend fun ApplicationTestBuilder.app(version: Int, name: String): App {
        val r = client.call(version, Post, "guests", null, """{"name":"$name"}""")
        r.status shouldBe HttpStatusCode.Created
        return App(client, version, json.decodeFromString(r.bodyAsText()))
    }

    private fun server(deps: LobbyDeps = LobbyDeps(), block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { lobbyModule(deps) }
        block()
    }

    private suspend fun App.newTable() = table(Post, "tables", json.encodeToString(CreateTableRequest(TableRules(TableMode.DUPLAS, "{}"))))
    private fun robot(seat: Int, profile: BotProfile) = json.encodeToString(PlaceRobotRequest(seat, profile))
    private fun TableView.robots() = seats.mapNotNull { it.profile }


    @Test
    fun `18_8 sorteio com alguem no app antigo so usa os originais`() = server {
        val old = app(4, "Ana")
        repeat(8) {
            val t = old.newTable()
            val filled = old.table(Post, "tables/${t.id}/robots")
            filled.robots() shouldHaveSize 3
            filled.robots().all { it in ORIGINAL_ROBOTS } shouldBe true
        }
    }

    @Test
    fun `18_8 sorteio so com o app novo usa os oito`() = server {
        val seen = mutableSetOf<BotProfile>()
        val new = app(5, "Ana")
        repeat(12) {
            seen += new.table(Post, "tables/${new.newTable().id}/robots").robots()
        }
        seen.any { it in newcomers } shouldBe true
    }

    @Test
    fun `18_8 app antigo entra em mesa com robos novos, eles viram originais para todos e escolher outro novo e recusado`() = server {
        val new = app(5, "Ana")
        val old = app(4, "Beto")
        val t = new.newTable()
        new.table(Post, "tables/${t.id}/robot", robot(1, BotProfile.CIENTISTA)).robots() shouldBe listOf(BotProfile.CIENTISTA)

        // De fora, a lista do app antigo mostra um original no lugar; a do novo mostra a Cientista.
        old.call(Get, "tables").bodyAsText().let { text -> newcomers.forEach { text shouldNotContain it.name } }
        new.call(Get, "tables").bodyAsText() shouldContain "CIENTISTA"

        old.table(Post, "tables/${t.id}/join", """{"seat":2}""")
        val both = new.table(Get, "tables/${t.id}")
        both.robots() shouldHaveSize 1
        both.robots().single() shouldBe old.table(Get, "tables/${t.id}").robots().single()
        both.robots().all { it in ORIGINAL_ROBOTS } shouldBe true

        val refused = new.call(Post, "tables/${t.id}/robot", robot(3, BotProfile.ROQUEIRA))
        refused.status shouldBe HttpStatusCode.Conflict
        json.decodeFromString<ApiError>(refused.bodyAsText()).code shouldBe ErrorCode.ROBO_INDISPONIVEL

        // O do app antigo saiu: os novos voltam a valer.
        old.table(Post, "tables/${t.id}/leave")
        new.table(Post, "tables/${t.id}/robot", robot(3, BotProfile.ROQUEIRA)).robots().shouldBeUnique()
    }

    @Test
    fun `18_2 e 18_8 a versao antiga aceita tambem exige a assinatura do aplicativo`() = server(LobbyDeps(appKey = "chave")) {
        for (version in listOf(4, 5)) {
            val r = client.call(version, Post, "guests", null, """{"name":"Ana"}""")
            r.status shouldBe HttpStatusCode.Unauthorized
            json.decodeFromString<ApiError>(r.bodyAsText()).code shouldBe ErrorCode.APP_NAO_RECONHECIDO
        }
    }
}
