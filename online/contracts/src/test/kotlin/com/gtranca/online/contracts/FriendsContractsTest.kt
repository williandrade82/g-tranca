package com.gtranca.online.contracts

import io.kotest.matchers.shouldBe
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

/** §18.9: amigos e presenca (fase 4). */
class FriendsContractsTest {
    @Test
    fun `18_9 codigo de amigo usa o mesmo alfabeto e tamanho do id da mesa`() {
        FriendCode.LENGTH shouldBe TableId.LENGTH
        FriendCode.ALPHABET shouldBe TableId.ALPHABET
        FriendCode.normalize(" ab234c ") shouldBe "AB234C"
        FriendCode.normalize("curto") shouldBe null
    }

    @Test
    fun `18_9 FriendsOverview vai e volta em JSON`() {
        val overview = FriendsOverview(
            received = listOf(FriendRequestView("r1", "E_b", "Beto")),
            sent = listOf(FriendRequestView("r2", "E_c", "Caio")),
            friends = listOf(FriendView("E_d", "Duda", photoUrl = "/api/lobby/guests/E_d/photo?v=1", online = true)),
            invites = listOf(TableInviteView("i1", "ABC234", "Mesa Ipanema", 2, "E_e", "Eva")),
        )
        Json.decodeFromString<FriendsOverview>(Json.encodeToString(overview)) shouldBe overview
    }

    @Test
    fun `18_9 FriendsOverview vazio tem listas vazias por padrao`() {
        FriendsOverview() shouldBe FriendsOverview(emptyList(), emptyList(), emptyList(), emptyList())
    }
}
