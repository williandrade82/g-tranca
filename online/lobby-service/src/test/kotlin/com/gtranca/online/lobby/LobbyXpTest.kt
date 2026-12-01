package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.AddFriendRequest
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendCodeView
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.INTERNAL_SECRET_HEADER
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.XpLevelView
import com.gtranca.online.contracts.XpMatchReportRequest
import com.gtranca.online.contracts.XpRankingView
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

/** Fase 5 (docs/plano-xp.md): rota interna de relato de XP e as rotas publicas de nivel/ranking. */
class LobbyXpTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val secret = "segredo-de-teste"

    private fun deps() = LobbyDeps(
        internalSecret = secret, emailPasswordCost = 4, walletLinker = { _, _ -> false },
        guestCreationPerMinute = 1_000, ipLimitPerMinute = 1_000, maintainEveryMs = 0,
    )

    private suspend fun HttpClient.registerEmail(email: String, name: String): AccountLogin {
        val r = post("/api/lobby/accounts/email/register") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            setBody(json.encodeToString(EmailRegisterRequest.serializer(), EmailRegisterRequest(email, "segredo123", name)))
        }
        return json.decodeFromString(r.bodyAsText())
    }

    private suspend fun HttpClient.createGuest(name: String): GuestIdentity {
        val r = post("/api/lobby/guests") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            setBody(json.encodeToString(CreateGuestRequest.serializer(), CreateGuestRequest(name)))
        }
        return json.decodeFromString(r.bodyAsText())
    }

    private suspend fun HttpClient.reportXp(accountId: String, matchId: String, medium: List<Double>, hard: List<Double> = emptyList(), secretHeader: String? = secret): HttpResponse =
        post("/internal/xp/accounts/$accountId/report") {
            if (secretHeader != null) header(INTERNAL_SECRET_HEADER, secretHeader)
            setBody(json.encodeToString(XpMatchReportRequest.serializer(), XpMatchReportRequest(matchId, medium, hard)))
        }

    private suspend fun HttpClient.me(token: String): HttpResponse = get("/api/lobby/xp/me") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header("Authorization", "Bearer $token")
    }

    private suspend fun HttpClient.ranking(token: String): HttpResponse = get("/api/lobby/xp/ranking") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header("Authorization", "Bearer $token")
    }

    private suspend fun HttpClient.code(token: String): String {
        val r = get("/api/lobby/friends/code") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer $token")
        }
        return json.decodeFromString<FriendCodeView>(r.bodyAsText()).code
    }

    private suspend fun HttpClient.addByCode(token: String, code: String): HttpResponse = post("/api/lobby/friends/requests") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header("Authorization", "Bearer $token")
        setBody(json.encodeToString(AddFriendRequest.serializer(), AddFriendRequest(code)))
    }

    private suspend fun HttpClient.overview(token: String): com.gtranca.online.contracts.FriendsOverview {
        val r = get("/api/lobby/friends") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer $token")
        }
        return json.decodeFromString(r.bodyAsText())
    }

    private suspend fun HttpClient.acceptFriend(token: String, requestId: String): HttpResponse =
        post("/api/lobby/friends/requests/$requestId/accept") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer $token")
        }

    @Test
    fun `fase5 relato interno sem o segredo configurado no servidor fica fechado`() = testApplication {
        application { lobbyModule(LobbyDeps(internalSecret = null, maintainEveryMs = 0)) }
        client.reportXp("E_ana", "jogo1", listOf(80.0), secretHeader = null).status.value shouldBe 503
    }

    @Test
    fun `fase5 relato interno sem o header do segredo e recusado quando o servidor exige um`() = testApplication {
        application { lobbyModule(deps()) }
        client.reportXp("E_ana", "jogo1", listOf(80.0), secretHeader = null).status.value shouldBe 401
    }

    @Test
    fun `fase5 relato interno recusa segredo errado e aceita o certo, nivel aparece em me`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")

        val errado = client.reportXp(ana.id, "jogo1", listOf(80.0), secretHeader = "chave-errada")
        errado.status.value shouldBe 401

        client.reportXp(ana.id, "jogo1", listOf(80.0), listOf(90.0)).status.value shouldBe 200

        val view = json.decodeFromString<XpLevelView>(client.me(ana.token).bodyAsText())
        view.mediumLevel shouldBe 80.0
        view.hardLevel shouldBe 90.0
    }

    @Test
    fun `fase5 relato repetido do mesmo jogo nao conta duas vezes na media`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        client.reportXp(ana.id, "jogo1", listOf(100.0)).status.value shouldBe 200
        client.reportXp(ana.id, "jogo1", listOf(0.0)).status.value shouldBe 200 // mesmo matchId: ignorado

        json.decodeFromString<XpLevelView>(client.me(ana.token).bodyAsText()).mediumLevel shouldBe 100.0
    }

    @Test
    fun `fase5 convidado nao tem nivel nem ranking - exige conta por e-mail`() = testApplication {
        application { lobbyModule(deps()) }
        val guest = client.createGuest("Zeca")

        val me = client.me(guest.token)
        me.status.value shouldBe 403
        json.decodeFromString<ApiError>(me.bodyAsText()).code shouldBe ErrorCode.SEM_PERMISSAO

        val ranking = client.ranking(guest.token)
        ranking.status.value shouldBe 403
    }

    @Test
    fun `fase5 ranking entre amigos ordena por estrelas, depois dificil, depois medio, nunca pelo nivel local`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val caio = client.registerEmail("caio@exemplo.com", "Caio")
        val betoCode = client.code(beto.token)
        val caioCode = client.code(caio.token)
        client.addByCode(ana.token, betoCode)
        client.acceptFriend(beto.token, client.overview(beto.token).received.single().id)
        client.addByCode(ana.token, caioCode)
        client.acceptFriend(caio.token, client.overview(caio.token).received.single().id)

        // beto: 3 estrelas (dificil > 95); caio: 2 estrelas (medio > 75, sem dificil); ana (eu): sem XP nenhuma
        client.reportXp(beto.id, "j1", listOf(50.0), listOf(96.0))
        client.reportXp(caio.id, "j1", listOf(80.0))

        val view = json.decodeFromString<XpRankingView>(client.ranking(ana.token).bodyAsText())
        view.me.accountId shouldBe ana.id
        view.me.stars shouldBe null
        view.friends.map { it.accountId } shouldBe listOf(beto.id, caio.id)
        view.friends[0].stars shouldBe 3
        view.friends[1].stars shouldBe 2
    }
}
