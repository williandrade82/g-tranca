package com.gtranca.online.lobby

import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PlayerName
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableRules
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.server.testing.testApplication
import org.junit.jupiter.api.Test

/** §18.1 "Nome" (31/12/2026): um nome só, no aparelho e no servidor. */
class LobbyNameTest {
    private var now = 1_000_000L
    private val deps = LobbyDeps(clock = { now }, emailPasswordCost = 4, guestCreationPerMinute = 1_000)

    private suspend fun HttpClient.rename(token: String?, name: String) = put("/api/lobby/guests/me/name") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
        setBody(OnlineJson.encodeToString(PlayerName.serializer(), PlayerName(name)))
    }

    private suspend fun HttpResponse.name() = bodyAsText().let { io.kotest.assertions.withClue(it) { status.value shouldBe 200 }; OnlineJson.decodeFromString<PlayerName>(it).name }
    private suspend fun HttpResponse.code() = OnlineJson.decodeFromString<ApiError>(bodyAsText()).code

    private fun account(email: String, name: String): Pair<String, String> {
        val (id, _) = deps.emailAccounts.register(email, "segredo1", name)
        return id to deps.guests.createSession(id, name).token
    }

    @Test
    fun `18_1 o nome novo vale em todos os aparelhos da conta e para os amigos`() {
        val (ana, phone) = account("ana@example.com", "Ana")
        val tablet = deps.guests.createSession(ana, "Ana").token
        val (bia, biaToken) = account("bia@example.com", "Bia")
        deps.friends.request(bia, ana)
        testApplication {
            application { lobbyModule(deps) }
            client.rename(phone, "  Ana\tPaula de Souza Lima Pereira ").name() shouldBe "AnaPaula de Souza Lima P" // mesma limpeza do cadastro
            deps.guests.authenticate(tablet)!!.name shouldBe "AnaPaula de Souza Lima P"
            deps.emailAccounts.nameOf(ana) shouldBe "AnaPaula de Souza Lima P"
            val overview = client.get("/api/lobby/friends") {
                header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
                header(HttpHeaders.Authorization, "Bearer $biaToken")
            }
            OnlineJson.decodeFromString<FriendsOverview>(overview.bodyAsText()).sent.single().name shouldBe "AnaPaula de Souza Lima P"
            deps.emailAccounts.nameOf(bia) shouldBe "Bia"
        }
    }

    @Test
    fun `18_1 quem ja esta sentado continua com o nome de antes, e a proxima mesa usa o novo`() {
        val token = deps.guests.create("Ana").token
        testApplication {
            application { lobbyModule(deps) }
            val table = deps.service.createTable(deps.guests.authenticate(token)!!, TableRules(TableMode.DUPLAS, "{}"))
            client.rename(token, "Paula").name() shouldBe "Paula"
            val me = deps.guests.authenticate(token)!!
            deps.service.get(deps.guests.authenticate(token)!!, table.id).seats.first().name shouldBe "Ana"
            deps.service.leave(me, table.id)
            deps.service.createTable(me, TableRules(TableMode.DUPLAS, "{}")).seats.first().name shouldBe "Paula"
        }
    }

    @Test
    fun `18_1 nome vazio, sem login e mais de 10 trocas por hora sao recusados`() {
        val token = deps.guests.create("Ana").token
        testApplication {
            application { lobbyModule(deps) }
            client.rename(token, " \t ").code() shouldBe ErrorCode.REQUISICAO_INVALIDA
            client.rename(null, "Bia").status.value shouldBe 401
            repeat(10) { client.rename(token, "Ana$it").name() }
            client.rename(token, "Outra").code() shouldBe ErrorCode.LIMITE_DE_TAXA
            client.rename(token, "Ana9").name() shouldBe "Ana9" // repetir o atual nao e troca
            now += 3_600_000
            client.rename(token, "Outra").name() shouldBe "Outra"
        }
    }
}
