package com.gtranca.engine

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

/** §17.4 os boosters ficam no assento da mesa (e vão com o jogo salvo e com o anfitrião), não em quem senta nele. */
class TableBoostersTest {
    @Test
    fun `§17_4 assento sem escolha nao tem boosters nem reacoes`() {
        val table = TableBoosters()
        table.of(2) shouldBe SeatBoosters()
        table.of(2).confirmedFor(1) shouldBe false
        table.of(2).reactionsLeft shouldBe 0
    }

    @Test
    fun `§17_4 confirmar guarda os boosters no assento, ate 3 e sem repetir`() {
        val table = TableBoosters().confirm(1, listOf("b1", "b1", "b2", "b3", "bx"), round = 1)
        table.of(1).boosters shouldBe listOf("b1", "b2", "b3")
        table.of(1).confirmedFor(1) shouldBe true
        table.of(0) shouldBe SeatBoosters() // os outros assentos não mudam
    }

    @Test
    fun `§17_3 11_12 confirmar semeia everUsed com o que foi debitado`() {
        val table = TableBoosters().confirm(1, listOf("b1", "b2"), round = 1)
        table.of(1).everUsed shouldBe setOf("b1", "b2")
    }

    @Test
    fun `§17_3 11_12 update troca os boosters sem reiniciar round nem reactionsUsed`() {
        var table = TableBoosters().confirm(0, listOf(BoosterCatalog.REACTIONS, "b1"), round = 2).useReaction(0, round = 2)!!
        table.of(0).reactionsUsed shouldBe 1
        table = table.update(0, listOf("b1")) // tira o b3
        table.of(0).boosters shouldBe listOf("b1")
        table.of(0).round shouldBe 2
        table.of(0).reactionsUsed shouldBe 1 // nao reinicia so por trocar a lista
        table.of(0).everUsed shouldBe setOf(BoosterCatalog.REACTIONS, "b1") // nunca esquece o que ja foi pago
    }

    @Test
    fun `§17_3 11_12 update recoloca um id que ja estava em everUsed sem perde-lo da uniao`() {
        var table = TableBoosters().confirm(0, listOf("b1"), round = 1)
        table = table.update(0, emptyList()) // remove tudo
        table.of(0).boosters shouldBe emptyList()
        table.of(0).everUsed shouldBe setOf("b1") // continua "ja pago", mesmo sem estar equipado agora
        table = table.update(0, listOf("b1")) // recoloca
        table.of(0).boosters shouldBe listOf("b1")
        table.of(0).everUsed shouldBe setOf("b1")
    }

    @Test
    fun `§17_8 as reacoes sao do assento - 3 usos e o quarto e recusado`() {
        var table = TableBoosters.single(0, listOf("b3"))
        table.of(0).reactionsLeft shouldBe 3
        repeat(3) { table = table.useReaction(0, round = 1)!! }
        table.of(0).reactionsLeft shouldBe 0
        table.useReaction(0) shouldBe null
    }

    @Test
    fun `§17_8 sem o b3 no assento nao ha reacao`() {
        TableBoosters.single(0, listOf("b1")).useReaction(0) shouldBe null
        TableBoosters().useReaction(3) shouldBe null
    }

    @Test
    fun `§17_4 quem assume o assento segue com os boosters e os usos que sobraram`() {
        // o ocupante A usou 2 reações; ao sair, o assento guarda 1; o ocupante B herda o estado do assento
        var table = TableBoosters.single(2, listOf("b1", "b3"), round = 4)
        repeat(2) { table = table.useReaction(2, round = 4)!! }
        val inherited = table.forRound(2, 4)
        inherited.boosters shouldBe listOf("b1", "b3")
        inherited.reactionsLeft shouldBe 1
        inherited.confirmedFor(4) shouldBe true
    }

    @Test
    fun `§17_4 o assento de robo que herdou de um humano guarda o booster para o proximo humano`() {
        // o humano do assento 1 escolheu e saiu; o assento virou robô: o estado continua no assento
        val table = TableBoosters.single(1, listOf("b2"), round = 1)
        table.forRound(1, 1).boosters shouldBe listOf("b2")
        // outro humano entra no lugar do robô: lê o mesmo estado
        table.with(1, table.of(1)).forRound(1, 1).boosters shouldBe listOf("b2")
    }

    @Test
    fun `§17_4 vai e volta pelo JSON do jogo salvo ou do anfitriao`() {
        var table = TableBoosters.single(0, listOf("b3", "b2")).confirm(3, listOf("b1"), round = 1)
        table = table.useReaction(0)!!
        val json = Json { encodeDefaults = true }
        json.decodeFromString(TableBoosters.serializer(), json.encodeToString(TableBoosters.serializer(), table)) shouldBe table
    }

    // §17.3 (30/10/2026) a escolha do início do jogo vale em todas as partidas seguintes, sem novo seletor
    @Test
    fun `17_3 a escolha do inicio vale nas partidas seguintes e a partida nova so zera as reacoes`() {
        val t = TableBoosters().confirm(0, listOf(BoosterCatalog.REACTIONS, "b1"), round = 1).useReaction(0)!!
        t.of(0).reactionsUsed shouldBe 1
        val next = t.newRound()
        next.of(0).boosters shouldBe listOf(BoosterCatalog.REACTIONS, "b1")
        next.of(0).reactionsUsed shouldBe 0
        next.of(0).confirmedFor(2) shouldBe true
        next.forRound(0, 3).boosters shouldBe listOf(BoosterCatalog.REACTIONS, "b1")
        next.useReaction(0, round = 2) shouldNotBe null
    }

    // §17.3 quem ainda nao escolheu continua sem boosters ate escolher
    @Test
    fun `17_3 assento sem escolha continua vazio e quem escolhe depois vale dali em diante`() {
        val t = TableBoosters().confirm(1, listOf("b2"), round = 3)
        t.forRound(0, 3) shouldBe SeatBoosters()
        t.of(1).confirmedFor(2) shouldBe false
        t.of(1).confirmedFor(4) shouldBe true
    }
}
