package com.gtranca.online.lobby

import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.AddFriendRequest
import com.gtranca.online.contracts.ChangePasswordRequest
import com.gtranca.online.contracts.CreateTableRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.NoticeDevice
import com.gtranca.online.contracts.NoticeSettings
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.TableInviteRequest
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableView
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.header
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.time.OffsetDateTime
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList

/** §18.13: avisos no celular. As mesmas regras valem na memoria e no Postgres. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NoticesTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }

    @AfterAll
    fun stop() = pg.close()

    private data class Sent(val token: String, val data: Map<String, String>, val ttl: Long)

    private class Bench(val store: NoticeStore) {
        var now = at("2027-01-06T12:00")
        val sent = CopyOnWriteArrayList<Sent>()
        val gone = mutableSetOf<String>()
        val sender = PushSender { token, data, ttl, _ ->
            sent += Sent(token, data, ttl)
            if (token in gone) PushResult.GONE else PushResult.SENT
        }
        val notices = Notices(store, sender, 100, { now })
        fun run(block: suspend Notices.() -> Unit) = runBlocking { notices.block() }
        fun taken(): List<String> = sent.map { it.token }.also { sent.clear() }
    }

    private fun both(name: String, block: (Bench) -> Unit) = listOf(
        DynamicTest.dynamicTest("$name (memoria)") { block(Bench(InMemoryNoticeStore())) },
        DynamicTest.dynamicTest("$name (postgres)") {
            db.connection.use { it.createStatement().execute("TRUNCATE lobby.aparelho_aviso, lobby.aviso_escolha") }
            block(Bench(PostgresNoticeStore(db)))
        },
    )

    @TestFactory
    fun `18_13 convite e pedido chegam a todos os aparelhos, com o nome e a conta`() = both("envio") { b ->
        b.run { register("E_ana", "t1"); register("E_ana", "t2"); register("E_bia", "t3") }
        b.run { tableInvite("E_beto", "Beto", "E_ana") }
        b.sent.toList() shouldContainExactlyInAnyOrder listOf("t1", "t2").map { Sent(it, mapOf("tipo" to "CONVITE_MESA", "conta" to "E_ana", "nome" to "Beto"), 600) }
        b.sent.clear()
        b.run { friendRequest("E_caio", "Caio", "E_bia") }
        b.sent.toList() shouldBe listOf(Sent("t3", mapOf("tipo" to "PEDIDO_AMIZADE", "conta" to "E_bia", "nome" to "Caio"), 86_400))
    }

    @TestFactory
    fun `18_13 cada tipo tem a sua chave, ligada de inicio`() = both("chaves") { b ->
        b.run { register("E_ana", "t1") shouldBe NoticeSettings(true, true, true) }
        b.run { setSettings("E_ana", NoticeSettings(invites = false, requests = true, reminder = false)) }
        b.run { tableInvite("E_beto", "Beto", "E_ana"); friendRequest("E_beto", "Beto", "E_ana") }
        b.sent.map { it.data["tipo"] } shouldBe listOf("PEDIDO_AMIZADE")
        b.now = at("2027-01-07T19:10")
        b.sent.clear()
        b.run { remind() }
        b.sent.shouldBeEmpty()
        b.store.settings("E_ana") shouldBe NoticeSettings(invites = false, requests = true, reminder = false)
    }

    @TestFactory
    fun `18_13 um convite a cada 5 minutos, um pedido por dia e no maximo 20 avisos`() = both("limites") { b ->
        b.run { register("E_ana", "t1") }
        b.run { repeat(3) { tableInvite("E_beto", "Beto", "E_ana") }; tableInvite("E_caio", "Caio", "E_ana") }
        b.sent.map { it.data["nome"] } shouldBe listOf("Beto", "Caio")
        b.now += 5 * 60_000L
        b.run { tableInvite("E_beto", "Beto", "E_ana"); friendRequest("E_x", "X", "E_ana"); friendRequest("E_x", "X", "E_ana") }
        b.sent.size shouldBe 4
        b.run { repeat(40) { i -> friendRequest("E_$i", "N$i", "E_ana") } }
        b.sent.size shouldBe 20
    }

    @TestFactory
    fun `18_13 lembrete as 19 h, uma vez por dia, so para quem nao entrou hoje e por ate 7 dias`() = both("lembrete") { b ->
        b.run { register("E_ana", "ana"); register("E_bia", "bia-velho") }
        b.now = at("2027-01-07T10:00")
        b.run { register("E_bia", "bia-novo") } // entrou hoje por outro aparelho: nenhum dos dois recebe
        b.now = at("2027-01-07T18:59")
        b.run { remind() }
        b.sent.shouldBeEmpty()
        b.now = at("2027-01-07T19:00")
        b.run { remind(); remind() }
        b.sent.toList() shouldBe listOf(Sent("ana", mapOf("tipo" to "LEMBRETE", "conta" to "E_ana", "moedas" to "100"), 10_800))
        b.sent.clear()
        b.now = at("2027-01-07T20:00")
        b.run { remind() }
        b.sent.shouldBeEmpty()
        // ana foi vista no dia 6: o ultimo lembrete e o do dia 13
        b.now = at("2027-01-13T19:30")
        b.run { remind() }
        b.taken() shouldContainExactlyInAnyOrder listOf("ana", "bia-velho", "bia-novo")
        b.now = at("2027-01-14T19:30")
        b.run { remind() }
        b.taken() shouldContainExactlyInAnyOrder listOf("bia-velho", "bia-novo")
    }

    @TestFactory
    fun `18_13 o aparelho e de uma conta so, no maximo 5 por conta, e some quando o Google diz que acabou`() = both("aparelhos") { b ->
        b.run { register("E_ana", "t0"); register("E_bia", "t0") }
        b.store.devices("E_ana").shouldBeEmpty()
        b.run { unregister("E_ana", "t0") } // de outra conta: nao apaga
        b.store.devices("E_bia") shouldBe listOf("t0")
        (1..6).forEach { i -> b.now += 1_000; b.run { register("E_ana", "a$i") } }
        b.store.devices("E_ana") shouldContainExactlyInAnyOrder listOf("a2", "a3", "a4", "a5", "a6")
        b.gone += "a3"
        b.run { tableInvite("E_beto", "Beto", "E_ana") }
        b.store.devices("E_ana") shouldContainExactlyInAnyOrder listOf("a2", "a4", "a5", "a6")
        b.run { forgetDevices("E_ana") }
        b.store.devices("E_ana").shouldBeEmpty()
        b.now += 61L * 24 * 3_600_000
        b.notices.purgeOld() shouldBe 1
    }

    @Test
    fun `18_13 convidado nao recebe e codigo estranho e recusado`() {
        val b = Bench(InMemoryNoticeStore())
        b.run { shouldThrow<LobbyException> { register("convidado", "t") }.code shouldBe ErrorCode.SEM_PERMISSAO }
        b.run { shouldThrow<LobbyException> { register("E_ana", "a b") }.code shouldBe ErrorCode.REQUISICAO_INVALIDA }
        b.run { shouldThrow<LobbyException> { register("E_ana", "a".repeat(1_025)) }.code shouldBe ErrorCode.REQUISICAO_INVALIDA }
    }

    // ---------- pela API ----------

    private suspend fun HttpClient.ask(method: HttpMethod, path: String, token: String, body: String = ""): HttpResponse = request("/api/lobby/$path") {
        this.method = method
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header(HttpHeaders.Authorization, "Bearer $token")
        setBody(body)
    }

    private inline fun <reified T> T.json() = OnlineJson.encodeToString(kotlinx.serialization.serializer<T>(), this)

    private suspend fun until(check: () -> Boolean) = withTimeout(5_000) { while (!check()) delay(10) }

    @Test
    fun `18_13 pela API - convite e pedido avisam, bloqueado nao, e trocar a senha esquece os aparelhos`() {
        val b = Bench(InMemoryNoticeStore())
        val deps = LobbyDeps(emailPasswordCost = 4, maintainEveryMs = 0, guestCreationPerMinute = 1_000, noticeStore = b.store, pushSender = b.sender)
        fun account(name: String) = deps.emailAccounts.register("${name.lowercase()}@example.com", "segredo1", name).first.let { it to deps.guests.createSession(it, name).token }
        testApplication {
            application { lobbyModule(deps) }
            val (ana, anaToken) = account("Ana")
            val (beto, betoToken) = account("Beto")
            val guest = deps.guests.create("Zé").token
            client.ask(HttpMethod.Put, "notices/device", guest, NoticeDevice("x").json()).status shouldBe HttpStatusCode.Forbidden
            client.ask(HttpMethod.Put, "notices/device", anaToken, NoticeDevice("cel-ana").json()).bodyAsText() shouldBe """{"invites":true,"requests":true,"reminder":true}"""

            suspend fun ask() = client.ask(HttpMethod.Post, "friends/requests", betoToken, AddFriendRequest(deps.friends.codeOf(ana)).json()).status shouldBe HttpStatusCode.OK
            ask()
            until { b.sent.size == 1 }
            b.sent.single().data shouldBe mapOf("tipo" to "PEDIDO_AMIZADE", "conta" to ana, "nome" to "Beto")

            deps.friends.accept(ana, deps.friends.receivedRequests(ana).single().id)
            val table = OnlineJson.decodeFromString<TableView>(
                client.ask(HttpMethod.Post, "tables", betoToken, CreateTableRequest(rules = TableRules(TableMode.DUPLAS, "{}")).json()).bodyAsText(),
            )
            client.ask(HttpMethod.Post, "tables/${table.id}/invites", betoToken, TableInviteRequest(1, ana).json()).status shouldBe HttpStatusCode.OK
            until { b.sent.size == 2 }
            b.sent.last().data["tipo"] shouldBe "CONVITE_MESA"

            client.ask(HttpMethod.Post, "accounts/email/password", anaToken, ChangePasswordRequest("segredo1", "segredo2").json()).status shouldBe HttpStatusCode.OK
            b.store.devices(ana).shouldBeEmpty()
        }
        // Bloqueado: o pedido parece enviado, mas nem o aviso sai.
        val c = Bench(InMemoryNoticeStore())
        val deps2 = LobbyDeps(emailPasswordCost = 4, maintainEveryMs = 0, guestCreationPerMinute = 1_000, noticeStore = c.store, pushSender = c.sender)
        testApplication {
            application { lobbyModule(deps2) }
            val ana = deps2.emailAccounts.register("ana@example.com", "segredo1", "Ana").first
            val beto = deps2.emailAccounts.register("beto@example.com", "segredo1", "Beto").first
            c.store.register(ana, "cel-ana", 1)
            deps2.friends.block(ana, beto)
            client.ask(HttpMethod.Post, "friends/requests", deps2.guests.createSession(beto, "Beto").token, AddFriendRequest(deps2.friends.codeOf(ana)).json())
                .status shouldBe HttpStatusCode.OK
            delay(300)
            c.sent.shouldBeEmpty()
        }
    }

    // ---------- Firebase ----------

    @Test
    fun `o envio ao Firebase assina o pedido, reaproveita o acesso e reconhece aparelho que acabou`(@TempDir dir: File) {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(keys.private.encoded) + "\n-----END PRIVATE KEY-----\n"
        val file = File(dir, "conta.json").apply {
            writeText("""{"type":"service_account","project_id":"proj","client_email":"robo@proj","private_key":${Json.encodeToString(kotlinx.serialization.serializer<String>(), pem)}}""")
        }
        val credentials = FcmCredentials.read(file)
        credentials.toString() shouldNotContain "PRIVATE"
        shouldThrow<IllegalArgumentException> { FcmCredentials.read(File(dir, "nao-existe.json")) }

        var logins = 0
        val bodies = mutableListOf<String>()
        var now = 1_800_000_000_000
        testApplication {
            externalServices {
                hosts("https://oauth2.googleapis.com") {
                    routing {
                        post("/token") {
                            logins++
                            val jwt = call.receiveParameters()["assertion"]!!.split('.')
                            Signature.getInstance("SHA256withRSA").run {
                                initVerify(keys.public)
                                update("${jwt[0]}.${jwt[1]}".toByteArray())
                                verify(Base64.getUrlDecoder().decode(jwt[2]))
                            } shouldBe true
                            val claims = Json.parseToJsonElement(Base64.getUrlDecoder().decode(jwt[1]).decodeToString()).jsonObject
                            claims["iss"]!!.jsonPrimitive.content shouldBe "robo@proj"
                            claims["scope"]!!.jsonPrimitive.content shouldBe "https://www.googleapis.com/auth/firebase.messaging"
                            call.respondText("""{"access_token":"acesso$logins","expires_in":3600}""")
                        }
                    }
                }
                hosts("https://fcm.googleapis.com") {
                    routing {
                        post("/v1/projects/proj/messages:send") {
                            call.request.header(HttpHeaders.Authorization) shouldBe "Bearer acesso$logins"
                            val body = call.receiveText().also { bodies += it }
                            when {
                                "morto" in body -> call.respondText("""{"error":{"details":[{"errorCode":"UNREGISTERED"}]}}""", status = HttpStatusCode.NotFound)
                                "falha" in body -> call.respondText("x", status = HttpStatusCode.ServiceUnavailable)
                                else -> call.respondText("{}")
                            }
                        }
                    }
                }
            }
            val sender = FcmSender(credentials, client) { now }
            sender.send("vivo", mapOf("tipo" to "LEMBRETE"), 600, urgent = true) shouldBe PushResult.SENT
            sender.send("morto", emptyMap(), 600, urgent = false) shouldBe PushResult.GONE
            sender.send("falha", emptyMap(), 600, urgent = false) shouldBe PushResult.FAILED
            logins shouldBe 1
            now += 3_600_000
            sender.send("vivo", emptyMap(), 600, urgent = false) shouldBe PushResult.SENT
            logins shouldBe 2
        }
        bodies.first() shouldBe """{"message":{"token":"vivo","data":{"tipo":"LEMBRETE"},"android":{"priority":"HIGH","ttl":"600s"}}}"""
    }

    private companion object {
        fun at(local: String): Long = OffsetDateTime.parse("$local:00-03:00").toInstant().toEpochMilli()
    }
}
