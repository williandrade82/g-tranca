package com.gtranca.online.client

import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.AddFriendRequest
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.FriendCodeView
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.CreateTableRequest
import com.gtranca.online.contracts.EmailLoginRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PlaceRobotRequest
import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.SeatView
import com.gtranca.online.contracts.TableInviteRequest
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableState
import com.gtranca.online.contracts.TableView
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.io.IOException

class OnlineClientTest {
    private val rules = TableRules(TableMode.DUPLAS, "{}", targetScore = 200)
    private val table = TableView(
        id = "ABC234", hostId = "g1", hostName = "Ana", state = TableState.ABERTA, rules = rules,
        seats = listOf(SeatView(0, SeatKind.HUMANO, "g1", "Ana"), SeatView(1, SeatKind.VAGO)),
    )
    private val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): OnlineClient {
        val http = OnlineClient.newHttpClient(MockEngine(handler))
        return OnlineClient(OnlineEndpoint.parse("192.0.2.1:8080", cleartext = true)!!, http)
    }

    private fun MockRequestHandleScope.error(status: HttpStatusCode, code: ErrorCode, message: String = "x") =
        respond(OnlineJson.encodeToString(ApiError.serializer(), ApiError(code, message)), status, json)

    // §18.1
    @Test
    fun `cria o convidado com a versao do protocolo e sem token`() = runBlocking<Unit> {
        var seen: HttpRequestData? = null
        var body = ""
        val c = client { req ->
            seen = req
            body = String(req.body.toByteArray())
            respond(OnlineJson.encodeToString(GuestIdentity.serializer(), GuestIdentity("g1", "Ana", "tok")), HttpStatusCode.Created, json)
        }
        val guest = c.createGuest("Ana")
        guest.token shouldBe "tok"
        seen!!.url.toString() shouldBe "http://192.0.2.1:8080/api/lobby/guests"
        seen!!.method shouldBe HttpMethod.Post
        seen!!.headers["X-Protocol-Version"] shouldBe ONLINE_PROTOCOL_VERSION.toString()
        seen!!.headers[HttpHeaders.Authorization] shouldBe null
        OnlineJson.decodeFromString(CreateGuestRequest.serializer(), body).name shouldBe "Ana"
    }

    // §18.1 (mudanca de 02/11/2026)
    @Test
    fun `registerEmail manda email, senha, nome e o token do convidado para accounts_email_register`() = runBlocking<Unit> {
        var seen: HttpRequestData? = null
        var body = ""
        val c = client { req ->
            seen = req
            body = String(req.body.toByteArray())
            respond(
                OnlineJson.encodeToString(AccountLogin.serializer(), AccountLogin("E_1", "Ana", "tok2", kind = AccountKind.EMAIL)),
                HttpStatusCode.Created, json,
            )
        }
        val acc = c.registerEmail("ana@exemplo.com", "segredo123", "Ana", "guest-tok")
        acc.kind shouldBe AccountKind.EMAIL
        acc.token shouldBe "tok2"
        seen!!.url.encodedPath shouldBe "/api/lobby/accounts/email/register"
        seen!!.method shouldBe HttpMethod.Post
        val sent = OnlineJson.decodeFromString(EmailRegisterRequest.serializer(), body)
        sent.email shouldBe "ana@exemplo.com"
        sent.password shouldBe "segredo123"
        sent.name shouldBe "Ana"
        sent.guestToken shouldBe "guest-tok"
    }

    // §18.1
    @Test
    fun `loginGoogle manda o token, o convidado e a escolha do jogador`() = runBlocking<Unit> {
        val bodies = mutableListOf<String>()
        val c = client { req ->
            req.url.encodedPath shouldBe "/api/lobby/accounts/google"
            bodies += String(req.body.toByteArray())
            respond("""{"id":"G_1","name":"Ana","token":"tok"}""", HttpStatusCode.OK, json)
        }
        c.loginGoogle("jwt", "guest-tok").id shouldBe "G_1"
        c.loginGoogle("jwt", null, password = "segredo1")
        c.loginGoogle("jwt", null, separate = true)
        bodies.map { OnlineJson.decodeFromString(com.gtranca.online.contracts.GoogleLoginRequest.serializer(), it) } shouldBe listOf(
            com.gtranca.online.contracts.GoogleLoginRequest("jwt", "guest-tok"),
            com.gtranca.online.contracts.GoogleLoginRequest("jwt", password = "segredo1"),
            com.gtranca.online.contracts.GoogleLoginRequest("jwt", separate = true),
        )
    }

    @Test
    fun `loginEmail manda email, senha e o token do convidado para accounts_email_login`() = runBlocking<Unit> {
        var body = ""
        val c = client { req ->
            body = String(req.body.toByteArray())
            respond(
                OnlineJson.encodeToString(AccountLogin.serializer(), AccountLogin("E_1", "Ana", "tok3", kind = AccountKind.EMAIL)),
                HttpStatusCode.OK, json,
            )
        }
        c.loginEmail("ana@exemplo.com", "segredo123", null).id shouldBe "E_1"
        val sent = OnlineJson.decodeFromString(EmailLoginRequest.serializer(), body)
        sent.email shouldBe "ana@exemplo.com"
        sent.password shouldBe "segredo123"
        sent.guestToken shouldBe null
    }

    // §18.1: e-mail ja cadastrado chega com o codigo, para a tela mostrar o texto certo.
    @Test
    fun `registerEmail com e-mail ja cadastrado chega com EMAIL_JA_CADASTRADO`() = runBlocking<Unit> {
        val c = client { error(HttpStatusCode.Conflict, ErrorCode.EMAIL_JA_CADASTRADO, "Esse e-mail já tem uma conta.") }
        val e = shouldThrow<OnlineException> { c.registerEmail("ana@exemplo.com", "segredo123", null, null) }
        e.code shouldBe ErrorCode.EMAIL_JA_CADASTRADO
    }

    // §18.2 so o aplicativo oficial
    @Test
    fun `com a chave do app cada pedido leva horario e assinatura que o servidor confere`() = runBlocking<Unit> {
        var seen: HttpRequestData? = null
        val http = OnlineClient.newHttpClient(
            MockEngine { req ->
                seen = req
                respond(OnlineJson.encodeToString(TableView.serializer(), table), HttpStatusCode.OK, json)
            },
        )
        val c = OnlineClient(OnlineEndpoint.parse("192.0.2.1:8080", cleartext = true)!!, http, appKey = "chave", clock = { 1_000_000L })
        c.table("tok", "ABC234")
        val h = seen!!.headers
        h[com.gtranca.online.contracts.AppSignature.TIME_HEADER] shouldBe "1000000"
        com.gtranca.online.contracts.AppSignature.verify(
            "chave", "GET", "/api/lobby/tables/ABC234", h[com.gtranca.online.contracts.AppSignature.TIME_HEADER],
            h[com.gtranca.online.contracts.AppSignature.SIGNATURE_HEADER], "tok", 1_000_000L,
        ) shouldBe true
        com.gtranca.online.contracts.AppSignature.verify(
            "outra", "GET", "/api/lobby/tables/ABC234", h[com.gtranca.online.contracts.AppSignature.TIME_HEADER],
            h[com.gtranca.online.contracts.AppSignature.SIGNATURE_HEADER], "tok", 1_000_000L,
        ) shouldBe false
    }

    // §18.2
    @Test
    fun `cria a mesa com o token e as regras e consulta pelo id`() = runBlocking<Unit> {
        val seen = mutableListOf<HttpRequestData>()
        var body = ""
        val c = client { req ->
            seen += req
            if (req.method == HttpMethod.Post) body = String(req.body.toByteArray())
            respond(OnlineJson.encodeToString(TableView.serializer(), table), HttpStatusCode.OK, json)
        }
        c.createTable("tok", rules).id shouldBe "ABC234"
        c.table("tok", "abc234").hostName shouldBe "Ana"
        OnlineJson.decodeFromString(CreateTableRequest.serializer(), body).rules shouldBe rules
        seen[0].headers[HttpHeaders.Authorization] shouldBe "Bearer tok"
        seen[1].url.encodedPath shouldBe "/api/lobby/tables/ABC234"
    }

    // §18.2
    @Test
    fun `entrar, sair, robo, remover, iniciar e encerrar usam as rotas do lobby`() = runBlocking<Unit> {
        val calls = mutableListOf<String>()
        val c = client { req ->
            calls += "${req.method.value} ${req.url.encodedPath}"
            respond(OnlineJson.encodeToString(TableView.serializer(), table), HttpStatusCode.OK, json)
        }
        c.join("t", "ABC234", null)
        c.leave("t", "ABC234")
        c.seatRobot("t", "ABC234", 2)
        c.removeHuman("t", "ABC234", 1)
        c.start("t", "ABC234")
        c.close("t", "ABC234")
        calls shouldBe listOf(
            "POST /api/lobby/tables/ABC234/join",
            "POST /api/lobby/tables/ABC234/leave",
            "POST /api/lobby/tables/ABC234/seats/2/robot",
            "POST /api/lobby/tables/ABC234/seats/1/remove",
            "POST /api/lobby/tables/ABC234/start",
            "DELETE /api/lobby/tables/ABC234",
        )
    }

    // §18.2 pedido 20/12/2026
    @Test
    fun `placeRobot usa a rota robot com o lugar e o personagem escolhidos`() = runBlocking<Unit> {
        var body: String? = null
        val c = client { req ->
            body = String(req.body.toByteArray())
            respond(OnlineJson.encodeToString(TableView.serializer(), table), HttpStatusCode.OK, json)
        }
        c.placeRobot("t", "ABC234", 1, BotProfile.ATLETA)
        OnlineJson.decodeFromString(PlaceRobotRequest.serializer(), body!!) shouldBe PlaceRobotRequest(1, BotProfile.ATLETA)
    }

    // §18.8
    @Test
    fun `426 vira UPDATE_APP`() = runBlocking<Unit> {
        val c = client { error(HttpStatusCode.UpgradeRequired, ErrorCode.VERSAO_INCOMPATIVEL, "Atualize o aplicativo") }
        val e = shouldThrow<OnlineException> { c.createGuest("Ana") }
        e.kind shouldBe OnlineErrorKind.UPDATE_APP
        e.status shouldBe 426
    }

    // §18.8
    @Test
    fun `503 de versao vira MAINTENANCE`() = runBlocking<Unit> {
        val c = client { error(HttpStatusCode.ServiceUnavailable, ErrorCode.VERSAO_INCOMPATIVEL, "Servidor em manutenção") }
        shouldThrow<OnlineException> { c.createGuest("Ana") }.kind shouldBe OnlineErrorKind.MAINTENANCE
    }

    // §18.2
    @Test
    fun `recusas do lobby chegam com o codigo`() = runBlocking<Unit> {
        val c = client { error(HttpStatusCode.NotFound, ErrorCode.MESA_INEXISTENTE) }
        val e = shouldThrow<OnlineException> { c.table("t", "ABC234") }
        e.kind shouldBe OnlineErrorKind.API
        e.code shouldBe ErrorCode.MESA_INEXISTENTE
    }

    // §18.1
    @Test
    fun `401 vira UNAUTHENTICATED`() = runBlocking<Unit> {
        val c = client { error(HttpStatusCode.Unauthorized, ErrorCode.NAO_AUTENTICADO) }
        shouldThrow<OnlineException> { c.table("t", "ABC234") }.kind shouldBe OnlineErrorKind.UNAUTHENTICATED
    }

    // §18.1 sair da conta
    @Test
    fun `sair encerra a sessao do token na rota do lobby`() = runBlocking<Unit> {
        val calls = mutableListOf<Triple<String, String, String?>>()
        val c = client { req ->
            calls += Triple(req.method.value, req.url.encodedPath, req.headers["Authorization"])
            respond(OnlineJson.encodeToString(com.gtranca.online.contracts.Health.serializer(), com.gtranca.online.contracts.Health()), HttpStatusCode.OK, json)
        }
        c.endSession("tok")
        calls shouldBe listOf(Triple("DELETE", "/api/lobby/session", "Bearer tok"))
    }

    // §18.1
    @Test
    fun `codigos e senha usam as rotas certas, com token so onde ha conta aberta`() = runBlocking<Unit> {
        val calls = mutableListOf<Triple<String, String, String?>>()
        val c = client { req ->
            calls += Triple(req.method.value, req.url.encodedPath.removePrefix("/api/lobby/accounts/email/"), req.headers["Authorization"])
            val view = req.url.encodedPath.endsWith("/me") || req.url.encodedPath.endsWith("/confirm")
            respond(if (view) """{"email":"a@x.com","confirmed":true}""" else "{}", HttpStatusCode.OK, json)
        }
        c.requestPasswordCode("a@x.com")
        c.resetPassword("a@x.com", "123456", "segredo")
        c.emailAccount("tok").confirmed shouldBe true
        c.requestEmailConfirmation("tok")
        c.confirmEmail("tok", "123456").email shouldBe "a@x.com"
        c.changePassword("tok", "antiga", "novinha")
        c.deleteAccount("tok", password = "novinha")
        calls shouldBe listOf(
            Triple("POST", "recover", null), Triple("POST", "reset", null), Triple("GET", "me", "Bearer tok"),
            Triple("POST", "confirm/request", "Bearer tok"), Triple("POST", "confirm", "Bearer tok"), Triple("POST", "password", "Bearer tok"),
            Triple("POST", "/api/lobby/accounts/delete", "Bearer tok"),
        )
    }

    @Test
    fun `sem rede vira NETWORK e retryable`() = runBlocking<Unit> {
        val c = client { throw IOException("sem rota") }
        val e = shouldThrow<OnlineException> { c.createGuest("Ana") }
        e.kind shouldBe OnlineErrorKind.NETWORK
        e.retryable shouldBe true
    }

    @Test
    fun `resposta que nao e do jogo vira NETWORK e 502 de proxy vira MAINTENANCE`() = runBlocking<Unit> {
        val html = client { respond("<html>oi</html>", HttpStatusCode.OK) }
        shouldThrow<OnlineException> { html.createGuest("Ana") }.kind shouldBe OnlineErrorKind.NETWORK
        val bad = client { respond("Bad Gateway", HttpStatusCode.BadGateway) }
        shouldThrow<OnlineException> { bad.createGuest("Ana") }.kind shouldBe OnlineErrorKind.MAINTENANCE
    }

    // §18.9
    @Test
    fun `amigos usam as rotas de friends do lobby`() = runBlocking<Unit> {
        val calls = mutableListOf<Triple<String, String, String>>()
        val c = client { req ->
            val body = String(req.body.toByteArray())
            calls += Triple(req.method.value, req.url.encodedPath, body)
            when {
                req.url.encodedPath.endsWith("/code") -> respond(OnlineJson.encodeToString(FriendCodeView.serializer(), FriendCodeView("AB234C")), HttpStatusCode.OK, json)
                req.url.encodedPath == "/api/lobby/friends" -> respond(OnlineJson.encodeToString(FriendsOverview.serializer(), FriendsOverview()), HttpStatusCode.OK, json)
                req.url.encodedPath.endsWith("/invites") || req.url.encodedPath.contains("/invites/") ->
                    respond(OnlineJson.encodeToString(TableView.serializer(), table), HttpStatusCode.OK, json)
                else -> respond(OnlineJson.encodeToString(com.gtranca.online.contracts.Health.serializer(), com.gtranca.online.contracts.Health()), HttpStatusCode.OK, json)
            }
        }
        c.friendCode("t").code shouldBe "AB234C"
        c.friendsOverview("t") shouldBe FriendsOverview()
        c.addFriendByCode("t", "AB234C")
        c.acceptFriendRequest("t", "r1")
        c.rejectFriendRequest("t", "r2")
        c.removeFriend("t", "E_beto")
        c.inviteFriendToTable("t", "ABC234", 1, "E_beto")
        c.acceptTableInvite("t", "i1")

        calls.map { it.first to it.second } shouldBe listOf(
            "GET" to "/api/lobby/friends/code",
            "GET" to "/api/lobby/friends",
            "POST" to "/api/lobby/friends/requests",
            "POST" to "/api/lobby/friends/requests/r1/accept",
            "POST" to "/api/lobby/friends/requests/r2/reject",
            "DELETE" to "/api/lobby/friends/E_beto",
            "POST" to "/api/lobby/tables/ABC234/invites",
            "POST" to "/api/lobby/friends/invites/i1/accept",
        )
        OnlineJson.decodeFromString(AddFriendRequest.serializer(), calls[2].third).code shouldBe "AB234C"
        OnlineJson.decodeFromString(TableInviteRequest.serializer(), calls[6].third) shouldBe TableInviteRequest(1, "E_beto")
    }

    // Fase 5 (docs/plano-xp.md)
    @Test
    fun `xp online usa as rotas de xp do lobby`() = runBlocking<Unit> {
        val calls = mutableListOf<Pair<String, String>>()
        val c = client { req ->
            calls += req.method.value to req.url.encodedPath
            when {
                req.url.encodedPath == "/api/lobby/xp/me" -> respond(
                    OnlineJson.encodeToString(com.gtranca.online.contracts.XpLevelView.serializer(), com.gtranca.online.contracts.XpLevelView(80.0, 90.0, 2)),
                    HttpStatusCode.OK, json,
                )
                req.url.encodedPath == "/api/lobby/xp/ranking" -> respond(
                    OnlineJson.encodeToString(
                        com.gtranca.online.contracts.XpRankingView.serializer(),
                        com.gtranca.online.contracts.XpRankingView(com.gtranca.online.contracts.XpRankingEntry("g1", "Ana", 80.0, 90.0, 2)),
                    ),
                    HttpStatusCode.OK, json,
                )
                else -> error("rota inesperada: ${req.url.encodedPath}")
            }
        }
        c.xpLevel("t") shouldBe com.gtranca.online.contracts.XpLevelView(80.0, 90.0, 2)
        c.xpRanking("t").me.accountId shouldBe "g1"
        calls shouldBe listOf("GET" to "/api/lobby/xp/me", "GET" to "/api/lobby/xp/ranking")
    }

    // §18.10: a assinatura do app cobre o endereço com a página pedida, como o servidor confere (`request.uri`).
    @Test
    fun `historico pede a pagina pelo cursor`() = runBlocking<Unit> {
        val calls = mutableListOf<String>()
        val c = client { req ->
            calls += req.url.encodedPathAndQuery
            respond("""{"totals":{"games":2,"wins":1,"losses":1},"games":[],"next":"5~j1","novo":1}""", HttpStatusCode.OK, json)
        }
        c.matchHistory("t").next shouldBe "5~j1"
        c.matchHistory("t", "5~ABC-xp-1z").totals.wins shouldBe 1
        calls shouldBe listOf("/api/lobby/history/me", "/api/lobby/history/me?cursor=5~ABC-xp-1z")
    }

    @Test
    fun `18_13 avisos, registrar, apagar e escolher`() = runBlocking<Unit> {
        val calls = mutableListOf<String>()
        val c = client { req ->
            calls += "${req.method.value} ${req.url.encodedPath}"
            respond("{\"invites\":false,\"outro\":1}", HttpStatusCode.OK, json)
        }
        c.registerDevice("t", "cel") shouldBe com.gtranca.online.contracts.NoticeSettings(invites = false)
        c.removeDevice("t", "cel")
        c.setNoticeSettings("t", com.gtranca.online.contracts.NoticeSettings()).invites shouldBe false
        calls shouldBe listOf("PUT /api/lobby/notices/device", "POST /api/lobby/notices/device/remove", "PUT /api/lobby/notices/settings")
    }

    @Test
    fun `18_12 missoes, ler e receber`() = runBlocking<Unit> {
        val calls = mutableListOf<String>()
        val c = client { req ->
            calls += "${req.method.value} ${req.url.encodedPath}"
            respond("{\"missions\":[{\"id\":\"NOVA\",\"period\":\"D1\",\"weekly\":false,\"progress\":0,\"target\":1,\"outro\":1}]}", HttpStatusCode.OK, json)
        }
        c.missions("t").missions.single().id shouldBe "NOVA"
        c.claimMission("t", "NOVA", "D1").missions.size shouldBe 1
        calls shouldBe listOf("GET /api/lobby/missions", "POST /api/lobby/missions/claim")
    }

    @Test
    fun `18_14 denunciar e aceitar os termos`() = runBlocking<Unit> {
        val calls = mutableListOf<String>()
        val c = client { req ->
            calls += "${req.method.value} ${req.url.encodedPath} ${(req.body as io.ktor.http.content.TextContent).text}"
            respond(if (req.url.encodedPath.endsWith("terms")) "{\"nameRemoved\":true,\"novo\":1}" else "{}", HttpStatusCode.OK, json)
        }
        c.reportPlayer("t", com.gtranca.online.contracts.ReportPlayerRequest("E_1", com.gtranca.online.contracts.ReportReason.FOTO, "x"))
        c.acceptTerms("t", 1) shouldBe com.gtranca.online.contracts.ConductView(nameRemoved = true)
        calls shouldBe listOf(
            "POST /api/lobby/reports {\"playerId\":\"E_1\",\"reason\":\"FOTO\",\"text\":\"x\"}",
            "PUT /api/lobby/terms {\"version\":1}",
        )
    }

    // §18 disponibilidade (pedido 19/12/2026, corrigido 20/12/2026): GET /api/lobby/health, sem cabeçalho de
    // protocolo nem assinatura (o lobby-service isenta esta rota do interceptor, Main.kt). Sob /api/lobby e não
    // /health puro porque o ingress/proxy só repassam /m e /api/lobby — um /health direto sempre batia 404.
    @Test
    fun `health responde true com 2xx dentro do tempo`() = runBlocking<Unit> {
        var seen: HttpRequestData? = null
        val c = client { req ->
            seen = req
            respond("", HttpStatusCode.OK)
        }
        c.health(timeoutMs = 1_000) shouldBe true
        seen!!.url.toString() shouldBe "http://192.0.2.1:8080/api/lobby/health"
        seen!!.method shouldBe HttpMethod.Get
        seen!!.headers[HttpHeaders.Authorization] shouldBe null
        seen!!.headers["X-Protocol-Version"] shouldBe null
    }

    @Test
    fun `health responde false fora da faixa 2xx`() = runBlocking<Unit> {
        val c = client { respond("", HttpStatusCode.ServiceUnavailable) }
        c.health(timeoutMs = 1_000) shouldBe false
    }

    @Test
    fun `health responde false ao estourar o tempo limite`() = runBlocking<Unit> {
        val c = client { req ->
            kotlinx.coroutines.delay(500)
            respond("", HttpStatusCode.OK)
        }
        c.health(timeoutMs = 50) shouldBe false
    }

    @Test
    fun `health responde false com falha de rede`() = runBlocking<Unit> {
        val c = client { throw IOException("sem rede") }
        c.health(timeoutMs = 1_000) shouldBe false
    }
}
