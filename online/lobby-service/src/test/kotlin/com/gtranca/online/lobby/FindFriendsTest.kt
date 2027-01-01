package com.gtranca.online.lobby

import com.gtranca.online.contracts.AddFriendRequest
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.BlockPlayerRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendPageView
import com.gtranca.online.contracts.FriendSettings
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.GameEndReason
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.RecentPlayersView
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.Test

/** §18.9 (01/01/2027): jogou com voce ha pouco, bloquear jogador, "em partida" e o limite de pedidos. */
class FindFriendsTest {
    private var now = 1_800_000_000_000L
    private val d = LobbyDeps(clock = { now }, emailPasswordCost = 4, guestCreationPerMinute = 1_000, ipLimitPerMinute = 10_000, tokenLimitPerMinute = 10_000, maintainEveryMs = 0)

    private class Player(val id: String, val name: String, val token: String) {
        val guest get() = Guest(id, name)
    }

    private fun account(name: String): Player {
        val (id, _) = d.emailAccounts.register("${name.lowercase()}@example.com", "segredo1", name)
        return Player(id, name, d.guests.createSession(id, name).token)
    }

    private suspend fun HttpClient.send(p: Player, verb: HttpMethod, path: String, body: String? = null): HttpResponse = request("/api/lobby/friends$path") {
        method = verb
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header(HttpHeaders.Authorization, "Bearer ${p.token}")
        body?.let { setBody(it) }
    }

    private suspend fun HttpClient.overview(p: Player): FriendsOverview = OnlineJson.decodeFromString(send(p, HttpMethod.Get, "").bodyAsText())
    private suspend fun HttpClient.recent(p: Player) =
        OnlineJson.decodeFromString<RecentPlayersView>(send(p, HttpMethod.Get, "/recent").bodyAsText()).players.map { it.name }

    private suspend fun HttpClient.add(p: Player, code: String = "", id: String? = null) =
        send(p, HttpMethod.Post, "/requests", OnlineJson.encodeToString(AddFriendRequest.serializer(), AddFriendRequest(code, id)))

    private suspend fun HttpClient.block(p: Player, target: Player) =
        send(p, HttpMethod.Post, "/blocks", OnlineJson.encodeToString(BlockPlayerRequest.serializer(), BlockPlayerRequest(target.id)))

    private suspend fun HttpResponse.code() = OnlineJson.decodeFromString<ApiError>(bodyAsText()).code

    private var games = 0
    private fun played(a: Player, b: Player) = d.history.record(
        MatchResultReport(
            "j${games++}", "ABC234", now - 600_000, now, TableRules(TableMode.INDIVIDUAL, "{}"), GameEndReason.PONTUACAO, listOf(1500, 900), 1, 0,
            listOf(
                MatchResultSeat(0, accountId = a.id, name = a.name, outcome = MatchOutcome.VITORIA),
                MatchResultSeat(1, accountId = b.id, name = b.name, outcome = MatchOutcome.DERROTA),
            ),
        ),
    )

    private fun friends(a: Player, b: Player) {
        d.friends.request(a.id, b.id)
        d.friends.accept(b.id, d.friends.receivedRequests(b.id).single().id)
    }

    @Test
    fun `18_9 recentes - adiciona sem codigo, e some com pedido pendente, amizade, bloqueio ou escolha de nao aparecer`() = testApplication {
        application { lobbyModule(d) }
        val ana = account("Ana")
        val (beto, caio, davi) = listOf("Beto", "Caio", "Davi").map { account(it) }
        listOf(beto, caio, davi).forEach { now += 1_000; played(ana, it) }
        client.recent(ana) shouldBe listOf("Davi", "Caio", "Beto")

        client.add(ana, id = beto.id).status.value shouldBe 200
        client.recent(ana) shouldBe listOf("Davi", "Caio")
        client.recent(beto) shouldBe emptyList() // ja tem o pedido da Ana para responder
        client.overview(beto).received.single().accountId shouldBe ana.id

        client.block(caio, ana).status.value shouldBe 200
        client.recent(ana) shouldBe listOf("Davi")
        client.recent(caio) shouldBe emptyList()

        client.overview(davi).listedInRecent shouldBe true
        client.send(davi, HttpMethod.Put, "/settings", OnlineJson.encodeToString(FriendSettings.serializer(), FriendSettings(false))).status.value shouldBe 200
        client.overview(davi).listedInRecent shouldBe false
        client.recent(ana) shouldBe emptyList()
        client.recent(davi) shouldBe listOf("Ana") // nao aparecer nao tira a lista dele
    }

    @Test
    fun `18_9 sem codigo, so quem esta na lista dos recentes pode ser pedido`() = testApplication {
        application { lobbyModule(d) }
        val (ana, beto) = listOf("Ana", "Beto").map { account(it) }
        client.add(ana, id = beto.id).code() shouldBe ErrorCode.REQUISICAO_INVALIDA
        client.overview(beto).received shouldBe emptyList()
        played(ana, beto)
        now += MatchHistory.RECENT_MS + 1
        d.guests.createSession(ana.id, "Ana").token.let { Player(ana.id, "Ana", it) }.let { later ->
            client.recent(later) shouldBe emptyList()
            client.add(later, id = beto.id).code() shouldBe ErrorCode.REQUISICAO_INVALIDA
        }
    }

    @Test
    fun `18_9 bloquear desfaz a amizade e os convites, e o pedido do bloqueado nao chega`() = testApplication {
        application { lobbyModule(d) }
        val (ana, beto) = listOf("Ana", "Beto").map { account(it) }
        friends(ana, beto)
        val table = d.service.createTable(beto.guest, TableRules(TableMode.DUPLAS, "{}"))
        d.service.sendInvite(beto.guest, table.id, 1, ana.id, "Ana")
        client.overview(ana).invites.size shouldBe 1

        client.block(ana, beto).status.value shouldBe 200
        client.overview(ana).run {
            friends shouldBe emptyList()
            invites shouldBe emptyList()
            blocked.single().name shouldBe "Beto"
        }
        client.overview(beto).run {
            friends shouldBe emptyList()
            blocked shouldBe emptyList() // ele nao fica sabendo
        }

        client.add(beto, d.friends.codeOf(ana.id)).status.value shouldBe 200
        client.overview(beto).sent.single().name shouldBe "Ana"
        client.overview(ana).received shouldBe emptyList()
        // pedir a amizade de quem voce bloqueou: antes, desbloquear
        client.add(ana, d.friends.codeOf(beto.id)).code() shouldBe ErrorCode.JOGADOR_BLOQUEADO

        client.send(ana, HttpMethod.Delete, "/blocks/${beto.id}").status.value shouldBe 200
        client.overview(ana).run { blocked shouldBe emptyList(); received shouldBe emptyList() } // o pedido antigo nao volta
        client.add(beto, d.friends.codeOf(ana.id)).status.value shouldBe 200
        client.overview(ana).received.single().name shouldBe "Beto"
    }

    @Test
    fun `18_9 nao se bloqueia a si mesmo, nem conta que nao existe, nem como convidado`() = testApplication {
        application { lobbyModule(d) }
        val ana = account("Ana")
        client.block(ana, ana).code() shouldBe ErrorCode.REQUISICAO_INVALIDA
        client.block(ana, Player("E_ninguem", "", "")).status.value shouldBe 404
        val guest = d.guests.create("Zeca")
        client.block(Player(guest.id, "Zeca", guest.token), ana).code() shouldBe ErrorCode.SEM_PERMISSAO
        repeat(FriendRegistry.MAX_BLOCKED) { d.friends.block(ana.id, "E_$it") }
        shouldThrow<LobbyException> { d.friends.block(ana.id, "E_mais") }
    }

    @Test
    fun `18_9 em partida so enquanto conectado ao jogo`() = testApplication {
        application { lobbyModule(d) }
        val (ana, beto) = listOf("Ana", "Beto").map { account(it) }
        friends(ana, beto)
        client.overview(ana).friends.single().playing shouldBe false
        val table = d.service.createTable(beto.guest, TableRules(TableMode.DUPLAS, "{}"))
        client.overview(ana).friends.single().playing shouldBe false // sentado, mas o jogo nao comecou
        d.service.beginStart(beto.guest, table.id)
        d.service.commitStart(table.id)
        client.overview(ana).friends.single().run { online shouldBe true; playing shouldBe true }
        OnlineJson.decodeFromString<FriendPageView>(client.send(ana, HttpMethod.Get, "/${beto.id}").bodyAsText()).playing shouldBe true
        d.service.presence(table.id, emptySet(), emptySet())
        client.overview(ana).friends.single().playing shouldBe false
    }

    @Test
    fun `18_9 no maximo 20 pedidos de amizade por hora, certos ou errados`() = testApplication {
        application { lobbyModule(d) }
        val (ana, beto) = listOf("Ana", "Beto").map { account(it) }
        repeat(20) { client.add(ana, "ZZ9999").code() shouldBe ErrorCode.REQUISICAO_INVALIDA }
        client.add(ana, d.friends.codeOf(beto.id)).code() shouldBe ErrorCode.LIMITE_DE_TAXA
        client.add(beto, d.friends.codeOf(ana.id)).status.value shouldBe 200 // o limite e de cada um
        now += 3_600_000L
        client.add(ana, d.friends.codeOf(beto.id)).status.value shouldBe 200
    }
}
