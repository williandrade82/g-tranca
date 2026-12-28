package com.gtranca.online.contracts

import io.kotest.matchers.collections.shouldBeUnique
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class CompatTest {
    private val newcomers = BotProfile.entries - ORIGINAL_ROBOTS.toSet()

    private fun table(vararg robots: BotProfile?) = TableView(
        "ABC234", "g", "Ana", TableState.ABERTA, TableRules(TableMode.DUPLAS, "{}"),
        robots.mapIndexed { i, p -> if (p == null) SeatView(i, SeatKind.HUMANO, "g$i", "Ana") else SeatView(i, SeatKind.ROBO, profile = p, level = BotLevel.DIFICIL) },
    )

    @Test
    fun `18_8 nenhuma mesa possivel leva um robo novo ao app antigo, nem repete robo`() {
        val options = BotProfile.entries + null
        for (a in options) for (b in options) for (c in options) for (d in options) {
            val robots = listOf(a, b, c, d)
            if (robots.filterNotNull().let { it.size != it.toSet().size }) continue
            val seen = robots.knownRobots(4)
            seen.map { it == null } shouldBe robots.map { it == null }
            seen.filterNotNull().all { it in ORIGINAL_ROBOTS } shouldBe true
            seen.filterNotNull().shouldBeUnique()
            // quem ja era conhecido continua no mesmo lugar
            robots.forEachIndexed { i, p -> if (p in ORIGINAL_ROBOTS) seen[i] shouldBe p }
        }
    }

    @Test
    fun `18_8 a lista de mesas do app antigo nao cita robo novo e a do novo nao muda`() {
        val list = TableListView(1, listOf(table(null, BotProfile.CIENTISTA, BotProfile.JOVEM, BotProfile.MISTERIOSA)))
        val old = Json.encodeToString(list.forProtocol(4))
        newcomers.forEach { old shouldNotContain it.name }
        list.forProtocol(4).tables.single().protocolVersion shouldBe 4
        list.forProtocol(5) shouldBe list
    }
}
