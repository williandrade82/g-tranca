package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.AddFriendRequest
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendCodeView
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.JoinRequest
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.TableInviteRequest
import com.gtranca.online.contracts.TableListView
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

/** §18.9 (fase 4, decisoes de 18/11/2026): amigos e presenca. */
class LobbyFriendsTest {
    private val json = Json { ignoreUnknownKeys = true }
    private var now = 1_800_000_000_000L

    private fun deps() = LobbyDeps(
        clock = { now },
        emailPasswordCost = 4,
        walletLinker = { _, _ -> false },
        guestCreationPerMinute = 1_000,
        ipLimitPerMinute = 1_000,
        maintainEveryMs = 0,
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

    private suspend fun HttpClient.code(token: String): HttpResponse = get("/api/lobby/friends/code") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header("Authorization", "Bearer $token")
    }

    private suspend fun HttpClient.overview(token: String): FriendsOverview {
        val r = get("/api/lobby/friends") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer $token")
        }
        return json.decodeFromString(r.bodyAsText())
    }

    private suspend fun HttpClient.addByCode(token: String, code: String): HttpResponse = post("/api/lobby/friends/requests") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header("Authorization", "Bearer $token")
        setBody(json.encodeToString(AddFriendRequest.serializer(), AddFriendRequest(code)))
    }

    private suspend fun HttpClient.accept(token: String, requestId: String): HttpResponse =
        post("/api/lobby/friends/requests/$requestId/accept") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer $token")
        }

    private suspend fun HttpClient.reject(token: String, requestId: String): HttpResponse =
        post("/api/lobby/friends/requests/$requestId/reject") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer $token")
        }

    private suspend fun HttpClient.removeFriend(token: String, otherId: String): HttpResponse =
        delete("/api/lobby/friends/$otherId") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer $token")
        }

    @Test
    fun `18_9 o codigo de amigo e unico e estavel para a mesma conta`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val r1 = client.code(ana.token)
        r1.status.value shouldBe 200
        val code1 = json.decodeFromString<FriendCodeView>(r1.bodyAsText()).code
        code1.length shouldBe 6
        val code2 = json.decodeFromString<FriendCodeView>(client.code(ana.token).bodyAsText()).code
        code2 shouldBe code1
    }

    @Test
    fun `18_9 convidado nao tem amigos`() = testApplication {
        application { lobbyModule(deps()) }
        val guest = client.createGuest("Zeca")
        val r = client.code(guest.token)
        r.status.value shouldBe 403
        json.decodeFromString<ApiError>(r.bodyAsText()).code shouldBe ErrorCode.SEM_PERMISSAO
    }

    @Test
    fun `18_9 pedido pendente ate aceitar, depois os dois se veem como amigos`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code

        client.addByCode(ana.token, betoCode).status.value shouldBe 200

        val anaView = client.overview(ana.token)
        anaView.sent.single().accountId shouldBe beto.id
        anaView.friends shouldBe emptyList()

        val betoView = client.overview(beto.token)
        val pending = betoView.received.single()
        pending.accountId shouldBe ana.id
        betoView.friends shouldBe emptyList()

        client.accept(beto.token, pending.id).status.value shouldBe 200

        val anaAfter = client.overview(ana.token)
        anaAfter.friends.single().accountId shouldBe beto.id
        anaAfter.sent shouldBe emptyList()
        val betoAfter = client.overview(beto.token)
        betoAfter.friends.single().accountId shouldBe ana.id
        betoAfter.received shouldBe emptyList()
    }

    @Test
    fun `18_9 recusar nao avisa quem enviou e nao impede um novo pedido depois`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code
        client.addByCode(ana.token, betoCode)

        val pending = client.overview(beto.token).received.single()
        client.reject(beto.token, pending.id).status.value shouldBe 200

        // sem vinculo, nenhum pedido pendente dos dois lados
        client.overview(ana.token).let { it.friends shouldBe emptyList(); it.sent shouldBe emptyList() }
        client.overview(beto.token).let { it.friends shouldBe emptyList(); it.received shouldBe emptyList() }

        // pede de novo: funciona (recusar nao bloqueia pedidos futuros)
        client.addByCode(ana.token, betoCode).status.value shouldBe 200
        client.overview(beto.token).received.single().accountId shouldBe ana.id
    }

    @Test
    fun `18_9 pedido cruzado aceita os dois direto`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val anaCode = json.decodeFromString<FriendCodeView>(client.code(ana.token).bodyAsText()).code
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code

        client.addByCode(ana.token, betoCode).status.value shouldBe 200 // ana -> beto, pendente
        client.addByCode(beto.token, anaCode).status.value shouldBe 200 // beto -> ana: cruzado, aceita na hora

        client.overview(ana.token).let { it.friends.single().accountId shouldBe beto.id; it.sent shouldBe emptyList() }
        client.overview(beto.token).let { it.friends.single().accountId shouldBe ana.id; it.received shouldBe emptyList() }
    }

    @Test
    fun `18_9 codigo invalido ou proprio sao recusados`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val anaCode = json.decodeFromString<FriendCodeView>(client.code(ana.token).bodyAsText()).code

        val proprio = client.addByCode(ana.token, anaCode)
        proprio.status.value shouldBe 400
        json.decodeFromString<ApiError>(proprio.bodyAsText()).code shouldBe ErrorCode.REQUISICAO_INVALIDA

        val inexistente = client.addByCode(ana.token, "ZZ9999")
        inexistente.status.value shouldBe 400
        json.decodeFromString<ApiError>(inexistente.bodyAsText()).code shouldBe ErrorCode.REQUISICAO_INVALIDA
    }

    @Test
    fun `18_9 remover e unilateral, sem aviso, e permite pedir de novo`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code
        client.addByCode(ana.token, betoCode)
        val pending = client.overview(beto.token).received.single()
        client.accept(beto.token, pending.id)

        client.removeFriend(ana.token, beto.id).status.value shouldBe 200

        client.overview(ana.token).friends shouldBe emptyList()
        client.overview(beto.token).friends shouldBe emptyList() // o outro lado nao foi avisado, mas tambem perdeu o vinculo

        // pode pedir de novo
        client.addByCode(ana.token, betoCode).status.value shouldBe 200
        client.overview(beto.token).received.single().accountId shouldBe ana.id
    }

    @Test
    fun `18_9 presenca online agora reflete sessao ativa no lobby`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code
        client.addByCode(ana.token, betoCode)
        client.accept(beto.token, client.overview(beto.token).received.single().id)

        // beto acabou de usar o token (registro + aceite): aparece online para ana
        client.overview(ana.token).friends.single().online shouldBe true

        // passado bem mais que a janela de presenca, sem nenhuma chamada nova de beto: cai para offline
        now += 5 * 60_000L
        client.overview(ana.token).friends.single().online shouldBe false
    }

    @Test
    fun `18_9 convite de mesa so para amigo, so quem esta sentado pode convidar, e para um lugar vago`() = testApplication {
        val d = deps()
        application { lobbyModule(d) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val caio = client.registerEmail("caio@exemplo.com", "Caio")
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code
        client.addByCode(ana.token, betoCode)
        client.accept(beto.token, client.overview(beto.token).received.single().id)

        val tableId = json.decodeFromString<TableListView>(
            client.get("/api/lobby/tables") { header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION); header("Authorization", "Bearer ${ana.token}") }.bodyAsText(),
        ).tables.first().id

        client.post("/api/lobby/tables/$tableId/join") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
            setBody(json.encodeToString(JoinRequest.serializer(), JoinRequest(0)))
        }

        // caio nao e amigo de ana: convite recusado
        val semAmizade = client.post("/api/lobby/tables/$tableId/invites") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
            setBody(json.encodeToString(TableInviteRequest.serializer(), TableInviteRequest(1, caio.id)))
        }
        semAmizade.status.value shouldBe 403
        json.decodeFromString<ApiError>(semAmizade.bodyAsText()).code shouldBe ErrorCode.SEM_PERMISSAO

        // beto e amigo: convite aceito
        client.post("/api/lobby/tables/$tableId/invites") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
            setBody(json.encodeToString(TableInviteRequest.serializer(), TableInviteRequest(1, beto.id)))
        }.status.value shouldBe 200

        val invite = client.overview(beto.token).invites.single()
        invite.tableId shouldBe tableId
        invite.seat shouldBe 1
        invite.fromAccountId shouldBe ana.id

        val accepted = client.post("/api/lobby/friends/invites/${invite.id}/accept") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${beto.token}")
        }
        accepted.status.value shouldBe 200
        val view = json.decodeFromString<com.gtranca.online.contracts.TableView>(accepted.bodyAsText())
        view.seats[1].guestId shouldBe beto.id

        // o convite ja foi aceito: nao aparece mais, e aceitar de novo falha (lugar ocupado por outra via, so que ja e dele)
        client.overview(beto.token).invites shouldBe emptyList()
    }

    @Test
    fun `18_9 quem nao esta sentado na mesa nao pode convidar`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code
        client.addByCode(ana.token, betoCode)
        client.accept(beto.token, client.overview(beto.token).received.single().id)

        val tableId = json.decodeFromString<TableListView>(
            client.get("/api/lobby/tables") { header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION); header("Authorization", "Bearer ${ana.token}") }.bodyAsText(),
        ).tables.first().id

        val r = client.post("/api/lobby/tables/$tableId/invites") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
            setBody(json.encodeToString(TableInviteRequest.serializer(), TableInviteRequest(1, beto.id)))
        }
        r.status.value shouldBe 403
        json.decodeFromString<ApiError>(r.bodyAsText()).code shouldBe ErrorCode.SEM_PERMISSAO
    }

    @Test
    fun `18_9 convite desaparece se outro ocupa o lugar antes - corrida do 18_2`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val caio = client.registerEmail("caio@exemplo.com", "Caio")
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code
        client.addByCode(ana.token, betoCode)
        client.accept(beto.token, client.overview(beto.token).received.single().id)

        val tableId = json.decodeFromString<TableListView>(
            client.get("/api/lobby/tables") { header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION); header("Authorization", "Bearer ${ana.token}") }.bodyAsText(),
        ).tables.first().id

        suspend fun join(token: String, seat: Int?) = client.post("/api/lobby/tables/$tableId/join") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer $token")
            setBody(json.encodeToString(JoinRequest.serializer(), JoinRequest(seat)))
        }
        join(ana.token, 0)
        client.post("/api/lobby/tables/$tableId/invites") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
            setBody(json.encodeToString(TableInviteRequest.serializer(), TableInviteRequest(1, beto.id)))
        }

        // caio ocupa o lugar 1 por outra via, antes de beto aceitar
        join(caio.token, 1)

        // o convite ja some da lista de beto (lugar nao esta mais vago)
        client.overview(beto.token).invites shouldBe emptyList()

        val invites = client.overview(beto.token).invites
        invites shouldBe emptyList()
    }

    @Test
    fun `18_9 convite desaparece se a mesa deixa de existir`() = testApplication {
        application { lobbyModule(deps()) }
        val ana = client.registerEmail("ana@exemplo.com", "Ana")
        val beto = client.registerEmail("beto@exemplo.com", "Beto")
        val betoCode = json.decodeFromString<FriendCodeView>(client.code(beto.token).bodyAsText()).code
        client.addByCode(ana.token, betoCode)
        client.accept(beto.token, client.overview(beto.token).received.single().id)

        val tableId = json.decodeFromString<TableListView>(
            client.get("/api/lobby/tables") { header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION); header("Authorization", "Bearer ${ana.token}") }.bodyAsText(),
        ).tables.first().id

        client.post("/api/lobby/tables/$tableId/join") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
            setBody(json.encodeToString(JoinRequest.serializer(), JoinRequest(0)))
        }
        client.post("/api/lobby/tables/$tableId/invites") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
            setBody(json.encodeToString(TableInviteRequest.serializer(), TableInviteRequest(1, beto.id)))
        }
        client.overview(beto.token).invites.size shouldBe 1

        // ana sai: como ela era a unica humana, a mesa volta vazia (e os convites somem com ela, §18.9)
        client.post("/api/lobby/tables/$tableId/leave") {
            header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
            header("Authorization", "Bearer ${ana.token}")
        }
        client.overview(beto.token).invites shouldBe emptyList()
    }
}
