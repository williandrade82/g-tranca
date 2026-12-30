package com.gtranca.engine.model

import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class SideTableTest {

    private fun table(vararg melds: String): SideTable =
        melds.fold(SideTable()) { t, text -> t.createMeld(cards(text)).shouldBeOk() }

    @Test
    fun `conjuntos criados recebem identificadores estaveis`() {
        // §6.4 o jogador indica o conjunto de destino → cada conjunto tem um id
        val t = table("4H 5H 6H", "7S 7C 7D")
        t.melds.map { it.id } shouldContainExactly listOf(MeldId(0), MeldId(1))
        val after = t.addToMeld(MeldId(0), cards("7H")).shouldBeOk()
        after.melds.map { it.id } shouldContainExactly listOf(MeldId(0), MeldId(1))
        after.meld(MeldId(0))!!.cards shouldContainExactly cards("4H 5H 6H 7H")
        after.createMeld(cards("KD KS KC")).shouldBeOk().melds.last().id shouldBe MeldId(2)
    }

    @Test
    fun `criacao invalida propaga o erro do conjunto`() {
        // §6.2 regras do conjunto valem na mesa
        SideTable().createMeld(cards("3S 3C 3S'")) shouldFailWith MeldError.CONTAINS_THREE
    }

    @Test
    fun `mais de um grupo do mesmo numero por lado`() {
        // §6.4 o lado pode ter vários grupos do mesmo número, mesmo que as cartas coubessem no existente
        val t = table("7H 7S 7C")
        val two = t.createMeld(cards("7D 7H' 7S'")).shouldBeOk()
        two.melds shouldHaveSize 2
        two.createMeld(cards("7C' 7D' 2C")).shouldBeOk().melds shouldHaveSize 3
    }

    @Test
    fun `segundo grupo permite baixar coringa quando o primeiro ja tem coringa`() {
        // §6.4 estratégia: 7-7-2 na mesa e 7-7-2 na mão → segundo grupo de 7
        val t = table("7H 7S 2C")
        t.addToMeld(MeldId(0), cards("2D")) shouldFailWith MeldError.TOO_MANY_WILDS
        t.createMeld(cards("7C 7D 2D")).shouldBeOk().melds shouldHaveSize 2
    }

    @Test
    fun `grupo e sequencia com o mesmo numero convivem`() {
        // §6.4 grupos e sequências com o mesmo número convivem
        table("7H 7S 7C", "6D 7D 8D").melds shouldHaveSize 2
    }

    @Test
    fun `nova sequencia encostada em outra do mesmo naipe e permitida`() {
        // §6.4 com 4-5-6♥ na mesa, 7-8-9♥ pode ser conjunto novo; e pela ponta de baixo também
        table("4H 5H 6H").createMeld(cards("7H 8H 9H")).shouldBeOk().melds shouldHaveSize 2
        table("7H 8H 9H").createMeld(cards("4H 5H 6H")).shouldBeOk().melds shouldHaveSize 2
        // §6.4 a existente não muda: as sequências nunca se unem
        val t = table("4H 5H 6H").createMeld(cards("7H 8H 9H")).shouldBeOk()
        t.meld(MeldId(0))!!.cards shouldContainExactly cards("4H 5H 6H")
        t.meld(MeldId(1))!!.cards shouldContainExactly cards("7H 8H 9H")
    }

    @Test
    fun `nova sequencia encostada em canastra e permitida`() {
        // §6.4 relato de um testador (30/12/2026): 4-5-6♦ ao lado da canastra 7..K♦, limpa ou suja
        table("7D 8D 9D TD JD QD KD").createMeld(cards("4D 5D 6D")).shouldBeOk().melds shouldHaveSize 2
        table("7D 8D 2S TD JD QD KD").createMeld(cards("4D 5D 6D")).shouldBeOk().melds shouldHaveSize 2
        table("7D 8D 9D TD JD QD KD 2S").createMeld(cards("4D 5D 6D")).shouldBeOk().melds shouldHaveSize 2
        // §6.4 pela ponta de cima
        table("4H 5H 6H 7H 8H 9H TH").createMeld(cards("JH QH KH")).shouldBeOk().melds shouldHaveSize 2
    }

    @Test
    fun `nova sequencia com buraco ou sobreposta em relacao a existente e permitida`() {
        // §6.4 falta o 7; e o 2º baralho repete números
        table("4H 5H 6H").createMeld(cards("8H 9H TH")).shouldBeOk().melds shouldHaveSize 2
        table("4H 5H 6H").createMeld(cards("5H' 6H' 7H'")).shouldBeOk().melds shouldHaveSize 2
        table("4H 5H 6H").createMeld(cards("6H' 7H 8H")).shouldBeOk().melds shouldHaveSize 2
    }

    @Test
    fun `nova sequencia com coringa ao lado de outra do mesmo naipe e permitida`() {
        // §6.4 com ou sem coringa, limpa ou suja, canastra ou não
        table("4H 5H 6H").createMeld(cards("8H 9H 2C")).shouldBeOk().melds shouldHaveSize 2
        table("4H 5H 6H 7H 8H 9H TH").createMeld(cards("JH QH 2C")).shouldBeOk().melds shouldHaveSize 2
        table("4H 5H 6H 2C").createMeld(cards("7H 8H 9H")).shouldBeOk().melds shouldHaveSize 2
        table("5H 2C 7H").createMeld(cards("8H 9H TH")).shouldBeOk().melds shouldHaveSize 2
        table("4H 2S 6H 7H 8H 9H").createMeld(cards("TH JH 2C")).shouldBeOk().melds shouldHaveSize 2
    }

    @Test
    fun `cartas com coringa podem sujar a canastra limpa se o jogador escolher`() {
        // §6.3 / §6.4 a alternativa à sequência separada: acrescentar à canastra, que fica suja
        val t = table("4H 5H 6H 7H 8H 9H TH").addToMeld(MeldId(0), cards("JH QH 2C")).shouldBeOk()
        t.meld(MeldId(0))!!.isDirtyCanasta().shouldBeTrue()
    }

    @Test
    fun `carta que serve a duas sequencias entra na escolhida sem uni-las`() {
        // §6.4 sequências nunca se unem; o jogador escolhe o destino
        val t = table("4H 5H 6H", "8H 9H TH")
        val first = t.addToMeld(MeldId(0), cards("7H")).shouldBeOk()
        first.melds shouldHaveSize 2
        first.meld(MeldId(0))!!.cards shouldContainExactly cards("4H 5H 6H 7H")
        first.meld(MeldId(1))!!.cards shouldContainExactly cards("8H 9H TH")

        val second = t.addToMeld(MeldId(1), cards("7H")).shouldBeOk()
        second.melds shouldHaveSize 2
        second.meld(MeldId(0))!!.cards shouldContainExactly cards("4H 5H 6H")
        second.meld(MeldId(1))!!.cards shouldContainExactly cards("7H 8H 9H TH")
    }

    @Test
    fun `acrescimo invalido ou em conjunto inexistente nao altera a mesa`() {
        // §6.4 destino indicado deve existir; regras de §6 valem no acréscimo
        val t = table("4H 5H 6H")
        t.addToMeld(MeldId(9), cards("7H")) shouldFailWith MeldError.MELD_NOT_FOUND
        t.addToMeld(MeldId(0), cards("7S")) shouldFailWith MeldError.WRONG_SUIT
        t.meld(MeldId(0))!!.cards shouldContainExactly cards("4H 5H 6H")
    }

    @Test
    fun `todas as cartas da mesa`() {
        table("4H 5H 6H", "7S 7C 2D").allCards() shouldHaveSize 6
    }
}
