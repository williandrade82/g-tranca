package com.gtranca.online.game

import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.ClientMessage
import com.gtranca.online.contracts.CreateMatchRequest
import com.gtranca.online.contracts.INTERNAL_SECRET_HEADER
import com.gtranca.online.contracts.ORIGINAL_ROBOTS
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.PlayAction
import com.gtranca.online.contracts.ResolvedGuest
import com.gtranca.online.contracts.SeatSpec
import com.gtranca.online.contracts.ServerMessage
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TableStage
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test

class GameCompatTest {
    private val resolver = FakeResolver(mapOf("tok-ga" to ResolvedGuest("ga", "Ana"), "tok-gb" to ResolvedGuest("gb", "Beto")))

    @Test
    fun `18_8 app antigo e app novo jogam a mesma partida inteira, cada um com os robos que conhece`() = testApplication {
        val cfg = GameConfig(internalSecret = TEST_SECRET, botDelayMs = 0, roundPauseMs = 0, wsMessagesPerSecond = 1000, wsBurst = 1000)
        application { gameModule(testDeps(cfg, resolver)) }
        val request = CreateMatchRequest(
            "ABC234", rulesOf(TableMode.DUPLAS, 600),
            listOf(
                SeatSpec.Human("ga", "Ana"), SeatSpec.Robot(BotProfile.CIENTISTA, BotLevel.FACIL),
                SeatSpec.Human("gb", "Beto"), SeatSpec.Robot(BotProfile.JOVEM, BotLevel.FACIL),
            ),
            seed = 7,
        )
        createClient { }.post("/internal/matches") {
            header(INTERNAL_SECRET_HEADER, TEST_SECRET)
            contentType(ContentType.Application.Json)
            setBody(OnlineJson.encodeToString(CreateMatchRequest.serializer(), request))
        }.status shouldBe HttpStatusCode.Created

        val ws = createClient { install(WebSockets) }
        val newcomers = BotProfile.entries - ORIGINAL_ROBOTS.toSet()
        suspend fun play(brain: ClientBrain, token: String, version: Int) = ws.webSocket("/ws/match/ABC234", request = {
            header(PROTOCOL_HEADER, version.toString())
            header(HttpHeaders.Authorization, "Bearer $token")
        }) {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val text = frame.readText()
                if (version == 4) newcomers.forEach { text shouldNotContain "\"${it.name}\"" }
                brain.absorb(OnlineJson.decodeFromString(ServerMessage.serializer(), text))?.let {
                    send(Frame.Text(OnlineJson.encodeToString(ClientMessage.serializer(), PlayAction(++brain.seq, brain.view!!.version, it))))
                }
                if (brain.view?.stage == TableStage.GAME_OVER) break
            }
        }
        val old = ClientBrain("ga")
        val new = ClientBrain("gb")
        withTimeout(50_000) {
            coroutineScope { listOf(async { play(old, "tok-ga", 4) }, async { play(new, "tok-gb", 5) }).awaitAll() }
        }

        old.welcome!!.protocolVersion shouldBe 4
        old.welcome!!.seats.map { it.profile to it.name } shouldBe
            listOf(null to "Ana", BotProfile.SOBRIO to "Domino", null to "Beto", BotProfile.JOVEM to "Bolt")
        new.welcome!!.seats.map { it.name } shouldBe listOf("Ana", "Pixel", "Beto", "Bolt")
        old.view!!.totals shouldBe new.view!!.totals
        old.rejections.shouldBeEmpty()
        new.rejections.shouldBeEmpty()
    }
}
