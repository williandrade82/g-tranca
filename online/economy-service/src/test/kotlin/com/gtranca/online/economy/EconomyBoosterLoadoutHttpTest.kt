package com.gtranca.online.economy

import com.gtranca.online.contracts.AppSignature
import com.gtranca.online.contracts.BoosterLoadoutDto
import com.gtranca.online.contracts.EconomyError
import com.gtranca.online.contracts.EconomyErrorCode
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/** §17.2/§18.5 (06/12/2026): rotas públicas GET/POST /economy/{guestId}/boosters-marcados. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EconomyBoosterLoadoutHttpTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { Database.migrate(it) }
    private val key = "chave-teste"
    private val now = 1_800_000_000_000L
    private val json = Json { ignoreUnknownKeys = true }
    private val tokens = mapOf("tok-g1" to "g1", "tok-g2" to "g2")

    @BeforeEach
    fun clean() {
        db.connection.use { it.createStatement().execute("TRUNCATE aposta, lancamento, inventario, carteira, conta CASCADE") }
    }

    @AfterAll
    fun stop() = pg.close()

    private fun app(block: suspend HttpClient.() -> Unit) = testApplication {
        application {
            economyModule(
                EconomyDeps(
                    EconomyStore(db, clock = { now }), key, clock = { now },
                    guests = GuestResolver { t -> tokens[t] },
                ),
            )
        }
        client.block()
    }

    private fun tokenFor(path: String) = "tok-" + path.removePrefix("/economy/").substringBefore('/')

    private suspend fun HttpClient.signedGet(path: String, token: String? = tokenFor(path)) = get(path) {
        header(AppSignature.TIME_HEADER, now.toString())
        header(AppSignature.SIGNATURE_HEADER, AppSignature.sign(key, "GET", path, now, token))
        token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
    }

    private suspend fun HttpClient.signedPost(path: String, body: String, token: String? = tokenFor(path)) = post(path) {
        header(AppSignature.TIME_HEADER, now.toString())
        header(AppSignature.SIGNATURE_HEADER, AppSignature.sign(key, "POST", path, now, token))
        token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun HttpResponse.loadout() = json.decodeFromString<BoosterLoadoutDto>(bodyAsText())
    private suspend fun HttpResponse.error() = json.decodeFromString<EconomyError>(bodyAsText())

    @Test
    fun `18_5 ler a marcacao de uma conta sem nenhuma marcacao feita retorna vazio`() = app {
        signedGet("/economy/g1/boosters-marcados").loadout().boosterIds shouldBe emptyList()
    }

    @Test
    fun `17_2 marcar e ler de volta, substituindo a marcacao anterior`() = app {
        val first = signedPost("/economy/g1/boosters-marcados", """{"boosterIds":["b1","b3"]}""")
        first.status shouldBe HttpStatusCode.OK
        first.loadout().boosterIds shouldBe listOf("b1", "b3")
        signedGet("/economy/g1/boosters-marcados").loadout().boosterIds shouldBe listOf("b1", "b3")

        signedPost("/economy/g1/boosters-marcados", """{"boosterIds":["b4"]}""").loadout().boosterIds shouldBe listOf("b4")
        signedGet("/economy/g1/boosters-marcados").loadout().boosterIds shouldBe listOf("b4")
    }

    @Test
    fun `17_2 mais de 3 ids distintos e recusado com 400`() = app {
        val r = signedPost("/economy/g1/boosters-marcados", """{"boosterIds":["b1","b2","b3","b4"]}""")
        r.status shouldBe HttpStatusCode.BadRequest
        r.error().code shouldBe EconomyErrorCode.REQUISICAO_INVALIDA
    }

    @Test
    fun `17_2 id fora do catalogo e recusado com 400`() = app {
        val r = signedPost("/economy/g1/boosters-marcados", """{"boosterIds":["b1","moedas"]}""")
        r.status shouldBe HttpStatusCode.BadRequest
        r.error().code shouldBe EconomyErrorCode.REQUISICAO_INVALIDA
    }

    @Test
    fun `18_1 so o proprio jogador le ou grava a propria marcacao`() = app {
        signedGet("/economy/g1/boosters-marcados", token = null).status shouldBe HttpStatusCode.Unauthorized
        val other = signedGet("/economy/g1/boosters-marcados", token = "tok-g2")
        other.status shouldBe HttpStatusCode.Forbidden
        other.error().code shouldBe EconomyErrorCode.SEM_PERMISSAO
        signedPost("/economy/g1/boosters-marcados", """{"boosterIds":["b1"]}""", token = "tok-g2").status shouldBe HttpStatusCode.Forbidden
    }
}
