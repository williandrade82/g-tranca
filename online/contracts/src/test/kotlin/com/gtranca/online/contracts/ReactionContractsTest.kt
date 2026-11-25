package com.gtranca.online.contracts

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class ReactionContractsTest {
    @Test
    fun `17_8 reacao do cliente e do servidor vao e voltam em JSON com o tipo`() {
        val c: ClientMessage = SendReaction(7, 2, "clap")
        val text = OnlineJson.encodeToString(ClientMessage.serializer(), c)
        text shouldContain "\"type\":\"react\""
        OnlineJson.decodeFromString(ClientMessage.serializer(), text) shouldBe c
        for (m in listOf<ServerMessage>(ReactionShown(1, "chicken"), SeatReactions(2, 3))) {
            OnlineJson.decodeFromString(ServerMessage.serializer(), OnlineJson.encodeToString(ServerMessage.serializer(), m)) shouldBe m
        }
    }

    @Test
    fun `17_8 BoostersConfirmed antigo, sem reactionsUsed, vale zero usos`() {
        val old = """{"type":"boostersConfirmed","boosters":["b3"]}"""
        OnlineJson.decodeFromString(ServerMessage.serializer(), old) shouldBe BoostersConfirmed(listOf("b3"), 0)
    }
}
