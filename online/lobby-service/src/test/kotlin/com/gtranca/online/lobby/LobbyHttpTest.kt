package com.gtranca.online.lobby

import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.CreateTableRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.MIN_ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PlaceRobotRequest
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.TableListView
import com.gtranca.online.contracts.TableState
import com.gtranca.online.contracts.TableView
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
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class LobbyHttpTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val rules = TableRules(TableMode.INDIVIDUAL, "{}")

    private suspend fun HttpClient.call(
        method: HttpMethod,
        path: String,
        token: String? = null,
        body: String? = null,
        version: Int? = ONLINE_PROTOCOL_VERSION,
    ): HttpResponse = request(path) {
        this.method = method
        if (version != null) header(PROTOCOL_HEADER, version)
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
        if (body != null) setBody(body)
    }

    private suspend fun HttpClient.guest(name: String): GuestIdentity =
        json.decodeFromString(call(HttpMethod.Post, "/api/lobby/guests", body = json.encodeToString(CreateGuestRequest(name))).bodyAsText())

    /** §18.2: o jogador entra na mesa aberta do servidor (nao cria mesa). */
    private suspend fun HttpClient.serverTable(token: String): TableView {
        val list = json.decodeFromString<TableListView>(call(HttpMethod.Get, "/api/lobby/tables", token).bodyAsText())
        val id = list.tables.first { it.state == TableState.ABERTA && it.seats.any { s -> s.kind == SeatKind.VAGO } }.id
        return json.decodeFromString(call(HttpMethod.Post, "/api/lobby/tables/$id/join", token, "{}").bodyAsText())
    }

    private suspend fun HttpResponse.error(): ErrorCode = json.decodeFromString<ApiError>(bodyAsText()).code

    private fun withApp(deps: LobbyDeps = LobbyDeps(), block: suspend ApplicationTestBuilder.() -> Unit) =
        testApplication {
            application { lobbyModule(deps) }
            block()
        }

    @Test
    fun `18_2 fluxo completo convidado cria mesa, outro entra, anfitriao inicia`() = withApp {
        val ana = client.guest("Ana")
        val beto = client.guest("Beto")
        val t = client.serverTable(ana.token)
        client.call(HttpMethod.Get, "/api/lobby/tables/${t.id}", beto.token).status shouldBe HttpStatusCode.OK
        val joined = client.call(HttpMethod.Post, "/api/lobby/tables/${t.id}/join", beto.token, "{}")
        joined.status shouldBe HttpStatusCode.OK
        client.call(HttpMethod.Post, "/api/lobby/tables/${t.id}/start", beto.token).status shouldBe HttpStatusCode.Forbidden
        val started = client.call(HttpMethod.Post, "/api/lobby/tables/${t.id}/start", ana.token)
        json.decodeFromString<TableView>(started.bodyAsText()).state shouldBe TableState.EM_JOGO
    }

    @Test
    fun `18_2 o anfitriao inicia com lugares vagos e eles viram robos`() = withApp {
        val ana = client.guest("Ana")
        val t = client.serverTable(ana.token)
        val r = client.call(HttpMethod.Post, "/api/lobby/tables/${t.id}/start", ana.token)
        r.status shouldBe HttpStatusCode.OK
        json.decodeFromString<TableView>(r.bodyAsText()).seats.count { it.kind == SeatKind.ROBO } shouldBe 3
    }

    @Test
    fun `18_2 a lista mostra as mesas do servidor e os jogadores online`() = withApp {
        val ana = client.guest("Ana")
        client.serverTable(ana.token)
        val list = json.decodeFromString<TableListView>(client.call(HttpMethod.Get, "/api/lobby/tables", ana.token).bodyAsText())
        list.onlinePlayers shouldBe 1
        list.tables.first().seats.count { it.name == "Ana" } shouldBe 1
    }

    @Test
    fun `18_2 09_12_2026 o jogador cria a propria mesa pela rota HTTP`() = withApp {
        val ana = client.guest("Ana")
        val created = client.call(HttpMethod.Post, "/api/lobby/tables", ana.token, json.encodeToString(CreateTableRequest(rules)))
        created.status shouldBe HttpStatusCode.Created
        val t = json.decodeFromString<TableView>(created.bodyAsText())
        t.state shouldBe TableState.ABERTA
        t.hostId shouldBe ana.id
        t.rules shouldBe rules
        t.seats.first().kind shouldBe SeatKind.HUMANO
    }

    @Test
    fun `18_2 pedido 20_12_2026 anfitriao escolhe um robo especifico para um lugar vago`() = withApp {
        val ana = client.guest("Ana")
        val t = client.serverTable(ana.token)
        val place = client.call(
            HttpMethod.Post, "/api/lobby/tables/${t.id}/robot", ana.token,
            json.encodeToString(PlaceRobotRequest(1, BotProfile.ATLETA)),
        )
        place.status shouldBe HttpStatusCode.OK
        val placed = json.decodeFromString<TableView>(place.bodyAsText())
        placed.seats[1].kind shouldBe SeatKind.ROBO
        placed.seats[1].profile shouldBe BotProfile.ATLETA

        // Lugar ja ocupado (pelo robo que acabou de entrar): recusa, o robo tocado nao entra.
        val occupied = client.call(
            HttpMethod.Post, "/api/lobby/tables/${t.id}/robot", ana.token,
            json.encodeToString(PlaceRobotRequest(1, BotProfile.JOVEM)),
        )
        occupied.status shouldBe HttpStatusCode.Conflict
        occupied.error() shouldBe ErrorCode.MESA_CHEIA

        // O mesmo robo nao senta duas vezes na mesma mesa.
        val dup = client.call(
            HttpMethod.Post, "/api/lobby/tables/${t.id}/robot", ana.token,
            json.encodeToString(PlaceRobotRequest(2, BotProfile.ATLETA)),
        )
        dup.status shouldBe HttpStatusCode.Conflict
        dup.error() shouldBe ErrorCode.LUGAR_INVALIDO

        // So o anfitriao escolhe o robo.
        val beto = client.guest("Beto")
        val notHost = client.call(
            HttpMethod.Post, "/api/lobby/tables/${t.id}/robot", beto.token,
            json.encodeToString(PlaceRobotRequest(2, BotProfile.JOVEM)),
        )
        notHost.status shouldBe HttpStatusCode.Forbidden
    }

    @Test
    fun `18_2 o anfitriao entrega a mesa do servidor`() = withApp {
        val ana = client.guest("Ana")
        val beto = client.guest("Beto")
        val t = client.serverTable(ana.token)
        val b = json.decodeFromString<TableView>(client.call(HttpMethod.Post, "/api/lobby/tables/${t.id}/join", beto.token, "{}").bodyAsText())
            .seats.first { it.name == "Beto" }.index
        val r = client.call(HttpMethod.Post, "/api/lobby/tables/${t.id}/host", ana.token, """{"seat":$b}""")
        json.decodeFromString<TableView>(r.bodyAsText()).hostId shouldBe beto.id
    }

    @Test
    fun `18_8 versao ausente ou diferente e recusada com mensagem em pt-BR`() = withApp {
        val old = client.call(HttpMethod.Post, "/api/lobby/guests", body = """{"name":"A"}""", version = MIN_ONLINE_PROTOCOL_VERSION - 1)
        old.status shouldBe HttpStatusCode.UpgradeRequired
        json.decodeFromString<ApiError>(old.bodyAsText()).message shouldBe "Atualize o aplicativo"
        val newer = client.call(HttpMethod.Post, "/api/lobby/guests", body = """{"name":"A"}""", version = ONLINE_PROTOCOL_VERSION + 1)
        json.decodeFromString<ApiError>(newer.bodyAsText()).message shouldBe "Servidor em manutenção"
        client.call(HttpMethod.Post, "/api/lobby/guests", body = """{"name":"A"}""", version = null).error() shouldBe ErrorCode.VERSAO_INCOMPATIVEL
    }

    @Test
    fun `18_2 sem token ou token falso nao acessa`() = withApp {
        client.call(HttpMethod.Post, "/api/lobby/tables", null, "{}").error() shouldBe ErrorCode.NAO_AUTENTICADO
        client.call(HttpMethod.Get, "/api/lobby/tables/ABCDEF", "falso").status shouldBe HttpStatusCode.Unauthorized
    }

    @Test
    fun `18_2 mesa inexistente devolve 404 tipado`() = withApp {
        val ana = client.guest("Ana")
        val r = client.call(HttpMethod.Get, "/api/lobby/tables/ZZZZZZ", ana.token)
        r.status shouldBe HttpStatusCode.NotFound
        r.error() shouldBe ErrorCode.MESA_INEXISTENTE
    }

    @Test
    fun `18_2 a mesa do servidor nao e encerrada antes do jogo`() = withApp {
        val ana = client.guest("Ana")
        val t = client.serverTable(ana.token)
        client.call(HttpMethod.Delete, "/api/lobby/tables/${t.id}", ana.token).error() shouldBe ErrorCode.SEM_PERMISSAO
    }

    @Test
    fun `seguranca corpo grande demais e recusado e corpo invalido da 400`() = withApp {
        val ana = client.guest("Ana")
        val big = client.call(HttpMethod.Post, "/api/lobby/tables/ABCDEF/join", ana.token, "x".repeat(40_000))
        big.status shouldBe HttpStatusCode.PayloadTooLarge
        client.call(HttpMethod.Post, "/api/lobby/tables/ABCDEF/host", ana.token, "{nao e json").status shouldBe HttpStatusCode.BadRequest
        client.call(HttpMethod.Post, "/api/lobby/guests", body = """{"name":""}""").status shouldBe HttpStatusCode.BadRequest
    }

    @Test
    fun `seguranca limite de taxa por IP responde 429`() = withApp(LobbyDeps(ipLimitPerMinute = 5, guestCreationPerMinute = 100)) {
        val statuses = (1..8).map { client.call(HttpMethod.Get, "/api/lobby/tables/ABCDEF", "x").status }
        statuses.last() shouldBe HttpStatusCode.TooManyRequests
        statuses.first() shouldBe HttpStatusCode.Unauthorized
    }

    @Test
    fun `18_2 no limite padrao uma casa com quatro celulares joga sem ser barrada, e cada jogador segue com 120 por minuto`() =
        withApp(LobbyDeps(clock = { 10_000_000L })) {
            val phones = (1..4).map { client.guest("Jogador $it").token }
            suspend fun list(token: String) = client.call(HttpMethod.Get, "/api/lobby/tables", token).status
            val perPhone = phones.map { t -> List(120) { list(t) } }
            perPhone.flatten().toSet() shouldBe setOf(HttpStatusCode.OK)
            list(phones.first()) shouldBe HttpStatusCode.TooManyRequests
        }

    @Test
    fun `seguranca criar convidados em rajada e limitado`() = withApp(LobbyDeps(guestCreationPerMinute = 3)) {
        val codes = (1..5).map { client.call(HttpMethod.Post, "/api/lobby/guests", body = """{"name":"A"}""").status.value }
        codes.take(3) shouldBe listOf(201, 201, 201)
        codes.last() shouldBe 429
    }

    @Test
    fun `18_2 sem convite nesta fase a pagina do convite nao existe`() = withApp {
        client.call(HttpMethod.Get, "/m/ABC234", version = null).status shouldBe HttpStatusCode.NotFound
    }

    @Test
    fun `18 pedido 20_12_2026 health sob api lobby responde 200 sem versao nem assinatura, mesmo com chave configurada`() {
        withApp(LobbyDeps(appKey = "chave")) {
            val r = client.call(HttpMethod.Get, "/api/lobby/health", version = null)
            r.status shouldBe HttpStatusCode.OK
        }
    }

    @Test
    fun `18_2 so o aplicativo oficial, pedido sem assinatura valida e recusado`() {
        var now = 10_000_000L
        withApp(LobbyDeps(appKey = "chave", clock = { now })) {
            fun signed(method: String, path: String, token: String?, at: Long = now): io.ktor.client.request.HttpRequestBuilder.() -> Unit = {
                header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
                header(com.gtranca.online.contracts.AppSignature.TIME_HEADER, at.toString())
                header(com.gtranca.online.contracts.AppSignature.SIGNATURE_HEADER, com.gtranca.online.contracts.AppSignature.sign("chave", method, path, at, token))
            }
            val unsigned = client.call(HttpMethod.Post, "/api/lobby/guests", body = """{"name":"Ana"}""")
            unsigned.status shouldBe HttpStatusCode.Unauthorized
            unsigned.error() shouldBe ErrorCode.APP_NAO_RECONHECIDO
            val ok = client.request("/api/lobby/guests") { method = HttpMethod.Post; signed("POST", "/api/lobby/guests", null)(); setBody("""{"name":"Ana"}""") }
            ok.status shouldBe HttpStatusCode.Created
            val ana = json.decodeFromString<GuestIdentity>(ok.bodyAsText())
            client.request("/api/lobby/tables") { method = HttpMethod.Get; signed("GET", "/api/lobby/tables", ana.token)() }.status shouldBe HttpStatusCode.OK
            // assinatura de outro caminho, de outro token ou velha demais nao vale
            client.request("/api/lobby/tables") { method = HttpMethod.Get; signed("GET", "/api/lobby/guests", ana.token)() }.status shouldBe HttpStatusCode.Unauthorized
            client.request("/api/lobby/tables") { method = HttpMethod.Get; signed("GET", "/api/lobby/tables", "outro")(); header(HttpHeaders.Authorization, "Bearer ${ana.token}") }.status shouldBe HttpStatusCode.Unauthorized
            client.request("/api/lobby/tables") { method = HttpMethod.Get; signed("GET", "/api/lobby/tables", ana.token, at = now - 5 * 60_000L - 1)() }.status shouldBe HttpStatusCode.Unauthorized
            // versao antiga recebe "Atualize o aplicativo" e nao "app nao reconhecido"
            client.call(HttpMethod.Get, "/api/lobby/tables", ana.token, version = MIN_ONLINE_PROTOCOL_VERSION - 1).error() shouldBe ErrorCode.VERSAO_INCOMPATIVEL
        }
    }

    @Test
    fun `18_2 o jogador envia a foto e os outros a baixam pelo caminho do lugar`() = withApp {
        val ana = client.guest("Ana")
        val beto = client.guest("Beto")
        val jpeg = java.util.Base64.getEncoder().encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2))
        client.call(HttpMethod.Put, "/api/lobby/guests/me/photo", ana.token, """{"photoBase64":"$jpeg"}""").status shouldBe HttpStatusCode.OK
        client.call(HttpMethod.Put, "/api/lobby/guests/me/photo", ana.token, """{"photoBase64":"bmFvIGUganBlZw=="}""").status shouldBe HttpStatusCode.BadRequest
        val t = client.serverTable(ana.token)
        val url = t.seats.first { it.name == "Ana" }.photoUrl!!
        val r = client.call(HttpMethod.Get, url.substringBefore('?'), beto.token)
        json.decodeFromString<com.gtranca.online.contracts.GuestPhoto>(r.bodyAsText()).photoBase64 shouldBe jpeg
        client.call(HttpMethod.Get, url.substringBefore('?'), null).status shouldBe HttpStatusCode.Unauthorized
    }

    /** O pior caso do app: 240 x 240 so de ruido, JPEG na qualidade 85 (`SharedPhoto.encode`). */
    private fun noisyPhoto(): ByteArray {
        val random = java.util.Random(7)
        val image = java.awt.image.BufferedImage(240, 240, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 240) for (y in 0 until 240) image.setRGB(x, y, random.nextInt(0x1000000))
        val out = java.io.ByteArrayOutputStream()
        val writer = javax.imageio.ImageIO.getImageWritersByFormatName("jpeg").next()
        val quality = writer.defaultWriteParam.apply {
            compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT
            compressionQuality = 0.85f
        }
        javax.imageio.ImageIO.createImageOutputStream(out).use {
            writer.output = it
            writer.write(null, javax.imageio.IIOImage(image, null, null), quality)
        }
        return out.toByteArray()
    }

    @Test
    fun `18_2 a foto mais detalhada que o app manda e aceita, e acima do limite e recusada`() = withApp {
        val ana = client.guest("Ana")
        suspend fun send(bytes: ByteArray) = client.call(
            HttpMethod.Put, "/api/lobby/guests/me/photo", ana.token,
            """{"photoBase64":"${java.util.Base64.getEncoder().encodeToString(bytes)}"}""",
        ).status
        val photo = noisyPhoto()
        println("foto de ruido: ${photo.size * 4 / 3} caracteres")
        send(photo) shouldBe HttpStatusCode.OK
        send(photo.copyOf(48 * 1024 + 300)) shouldBe HttpStatusCode.BadRequest // passa do limite da foto
        send(photo.copyOf(60 * 1024)) shouldBe HttpStatusCode.PayloadTooLarge
    }
}
