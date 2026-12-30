package com.gtranca.engine

import com.gtranca.engine.model.ActionError
import com.gtranca.engine.model.MeldError
import com.gtranca.engine.model.MeldId
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.WildState
import com.gtranca.engine.model.cards
import com.gtranca.engine.model.shouldBeOk
import com.gtranca.engine.model.shouldFailWith
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DiscardPileTest {

    @Test
    fun `lixo vazio nao pode ser pego`() {
        // §5.5 não é possível pegar o lixo vazio
        val s = round { hand(0, "7S 7D KS") }
        s.check(0, takeNew("7S 7D")) shouldFailWith ActionError.DISCARD_PILE_EMPTY
    }

    @Test
    fun `pegar o lixo formando conjunto novo com o topo e 2 cartas da mao`() {
        // §5.1 novo conjunto com o topo + 2 cartas da mão; §5.2 demais cartas vão para a mão
        val s = round {
            hand(0, "7S 7D KS")
            discard("4C 9H 7H")
        }.act(0, takeNew("7S 7D"))
        s.table(0).meld(MeldId(0))!!.cards shouldContainExactlyInAnyOrder cards("7S 7D 7H")
        s.hand(0) shouldContainExactlyInAnyOrder cards("KS 4C 9H")
        s.discardPile.shouldBeEmpty()
        s.phase shouldBe Phase.PLAYING
    }

    @Test
    fun `pegar o lixo usando coringa da mao`() {
        // §5.1 um coringa da mão pode ser usado
        val s = round {
            hand(0, "7S 2C KS")
            discard("7H")
        }
        s.check(0, takeNew("7S 2C")).shouldBeOk()
    }

    @Test
    fun `conjunto novo exige pelo menos 2 cartas da mao`() {
        // §5.1 pelo menos 2 cartas da própria mão
        val s = round {
            hand(0, "7S KS")
            discard("7D 7H")
        }
        s.check(0, takeNew("7S")) shouldFailWith ActionError.DISCARD_TOP_NEEDS_TWO_HAND_CARDS
    }

    @Test
    fun `o topo nao se combina com as demais cartas do lixo`() {
        // §5.1 a carta do topo não pode ser combinada com as demais cartas do lixo
        val s = round {
            hand(0, "7S KS QS")
            discard("7D 7H")
        }
        s.check(0, takeNew("7S 7D")) shouldFailWith ActionError.CARD_NOT_IN_HAND
    }

    @Test
    fun `pegar o lixo acrescentando o topo sozinho a conjunto do lado`() {
        // §5.1 acrescentar o topo a conjunto do seu lado
        val s = round {
            hand(0, "KS QD")
            meld(0, "4H 5H 6H")
            discard("9C 7H")
        }.act(0, takeAdd(0))
        s.table(0).meld(MeldId(0))!!.cards shouldContainExactly cards("4H 5H 6H 7H")
        s.hand(0) shouldContainExactlyInAnyOrder cards("KS QD 9C")
    }

    @Test
    fun `pegar o lixo acrescentando topo e coringa da mao a canastra limpa`() {
        // §5.1 + §6.3 topo J♥ e coringa da mão entram na canastra limpa 4..10♥ (7 cartas, §7.1), que fica suja
        val s = round {
            hand(0, "2C KS QD")
            meld(0, "4H 5H 6H 7H 8H 9H TH")
            discard("JH")
        }.act(0, takeAdd(0, "2C"))
        s.table(0).meld(MeldId(0))!!.isDirtyCanasta() shouldBe true
        s.hand(0) shouldContainExactlyInAnyOrder cards("KS QD")
    }

    @Test
    fun `pegar o lixo formando sequencia com coringa ao lado de canastra limpa`() {
        // §5.1 + §6.4 J♥ do topo + Q♥ e coringa da mão como conjunto separado
        val s = round {
            hand(0, "QH 2C KS")
            meld(0, "4H 5H 6H 7H 8H 9H TH")
            discard("JH")
        }.act(0, takeNew("QH 2C"))
        s.table(0).melds.size shouldBe 2
        s.table(0).meld(MeldId(0))!!.isCleanCanasta() shouldBe true
    }

    @Test
    fun `pegar o lixo acrescentando o topo junto com cartas da mao`() {
        // §5.1 ex.: com 4-5-6♥ na mesa e 8♥ no topo, acrescenta 7♥ da mão e o 8♥ juntos
        val s = round {
            hand(0, "7H KS QD")
            meld(0, "4H 5H 6H")
            discard("8H")
        }
        s.check(0, takeAdd(0)) shouldFailWith MeldError.NOT_CONSECUTIVE
        val after = s.act(0, takeAdd(0, "7H"))
        after.table(0).meld(MeldId(0))!!.cards shouldContainExactly cards("4H 5H 6H 7H 8H")
        after.hand(0) shouldContainExactlyInAnyOrder cards("KS QD")
    }

    @Test
    fun `nao se acrescenta o topo a conjunto do outro lado`() {
        // §5.1 conjunto do SEU lado
        val s = round {
            hand(0, "KS QD")
            meld(1, "4H 5H 6H")
            discard("7H")
        }
        s.check(0, takeAdd(0)) shouldFailWith MeldError.MELD_NOT_FOUND
    }

    @Test
    fun `pegar o lixo formando sequencia nova encostada na da mesa`() {
        // §5.1 + §6.4 7-8-9♥ pode ser conjunto novo ou acréscimo a 4-5-6♥: o jogador escolhe
        val s = round {
            hand(0, "8H 9H KS")
            meld(0, "4H 5H 6H")
            discard("7H")
        }
        s.act(0, takeNew("8H 9H")).table(0).melds.size shouldBe 2
        s.act(0, takeAdd(0, "8H 9H")).table(0).melds.size shouldBe 1
    }

    @Test
    fun `pegar o lixo formando sequencia nova ao lado de canastra do mesmo naipe`() {
        // §5.1 + §6.4 relato de um testador (30/12/2026): 7..K♦ na mesa, 4♦ 5♦ na mão e 6♦ no topo
        for (canasta in listOf("7D 8D 9D TD JD QD KD", "7D 8D 2S TD JD QD KD")) {
            for (rules in RuleSet.HOUSE) {
                val s = round {
                    hand(0, "4D 5D 2C KS QS JH")
                    meld(0, canasta)
                    discard("9C 6D")
                }
                val legal = LegalActions.generate(s, Seat(0), rules).takeNewPlans()
                legal shouldContain cards("4D 5D").toSet() // sem gastar o coringa
                legal shouldContain cards("4D 5D 2C").toSet()
                val after = RoundEngine.apply(s, Seat(0), takeNew("4D 5D"), rules)
                after.table(0).meld(MeldId(0))!!.cards shouldContainExactlyInAnyOrder cards(canasta)
                after.table(0).meld(MeldId(1))!!.cards shouldContainExactly cards("4D 5D 6D")
            }
        }
    }

    @Test
    fun `sem misturar origens ainda da para pegar o lixo com sequencia nova encostada`() {
        // §5.1 / §14.2 na Super Tranca, 4♦ no topo com 5♦-6♦ na mão e 7..K♦ na mesa: só o conjunto novo serve
        val s = round {
            hand(0, "5D 6D KS QS JH")
            meld(0, "7D 8D 9D TD JD QD KD")
            discard("4D")
        }
        val legal = LegalActions.generate(s, Seat(0), RuleSet.SUPER_TRANCA)
        legal.takeNewPlans() shouldContain cards("5D 6D").toSet()
        legal.takeAddPlans().shouldBeEmpty()
    }

    @Test
    fun `pegar o lixo abrindo segundo grupo do mesmo numero`() {
        // §6.4 mais de um grupo do mesmo número é permitido
        val s = round {
            hand(0, "7S 7D KS")
            meld(0, "7C 7C' 7S'")
            discard("7H")
        }.act(0, takeNew("7S 7D"))
        s.table(0).melds.size shouldBe 2
    }

    @Test
    fun `cartas recebidas do lixo podem ser usadas na mesma jogada`() {
        // §5.2 as demais cartas podem ser usadas normalmente na mesma jogada
        val s = round {
            hand(0, "7S 7D KS")
            discard("9C 9D 9H 7H")
        }.act(0, takeNew("7S 7D"))
        val after = s.act(0, create("9C 9D 9H"))
        after.hand(0) shouldContainExactly cards("KS")
    }

    @Test
    fun `pegar o lixo depois de comprar e proibido`() {
        // §4.3 etapa 1: comprar OU pegar o lixo
        val s = round {
            hand(0, "7S 7D KS")
            discard("7H")
        }.act(0, Action.DrawFromStock)
        s.check(0, takeNew("7S 7D")) shouldFailWith ActionError.ALREADY_DREW
    }

    @Test
    fun `comprar do monte depois de pegar o lixo e proibido`() {
        // §4.3 etapa 1: alternativas exclusivas, uma única vez
        val s = round {
            hand(0, "7S 7D KS")
            discard("9C 7H")
        }.act(0, takeNew("7S 7D"))
        s.check(0, Action.DrawFromStock) shouldFailWith ActionError.ALREADY_DREW
    }

    @Test
    fun `3 preto no topo trava o lixo so para o proximo jogador`() {
        // §5.3 / §6.6 3 preto descartado trava o lixo para o próximo jogador
        val s = round {
            hand(0, "3S JS JC QD")
            hand(1, "8C 8D JH")
            stock("4H 5S 6S")
            discard("8H")
            phase = Phase.PLAYING
        }.act(0, discardCard("3S"))
        s.discardPile.last() shouldBe c("3S")
        s.check(1, takeNew("8C 8D")) shouldFailWith ActionError.DISCARD_PILE_LOCKED
        s.legalActions(1).filterIsInstance<Action.TakeDiscardPile>().shouldBeEmpty()

        // o próximo compra do monte e descarta; o jogador seguinte pode pegar, e o 3 preto vai para a mão
        val next = s.act(1, Action.DrawFromStock).act(1, discardCard("JH"))
        next.discardPile shouldContainExactly cards("8H 3S JH")
        val taken = next.act(0, takeNew("JS JC"))
        taken.hand(0) shouldContainExactlyInAnyOrder cards("QD 8H 3S")
    }

    @Test
    fun `coringa no topo acrescentado a conjunto sem coringa leva todo o lixo`() {
        // §5.4 coringa no topo pode ser pego; §5.2 as demais cartas do lixo vão para a mão
        val s = round {
            hand(0, "KS QD")
            meld(0, "4H 5H 6H")
            discard("9C 7H 2C")
        }.act(0, takeAdd(0))
        val meld = s.table(0).meld(MeldId(0))!!
        meld.cards shouldContainExactlyInAnyOrder cards("4H 5H 6H 2C")
        meld.wildState shouldBe WildState.Loose
        s.hand(0) shouldContainExactlyInAnyOrder cards("KS QD 9C 7H")
        s.discardPile.shouldBeEmpty()
    }

    @Test
    fun `coringa no topo forma conjunto novo com 2 naturais da mao`() {
        // §5.4 + §5.1 conjunto novo: coringa do topo + pelo menos 2 naturais da mão
        val seq = round {
            hand(0, "5H 6H KS")
            discard("4C 2C")
        }.act(0, takeNew("5H 6H"))
        seq.table(0).melds.single().meld.cards shouldContainExactlyInAnyOrder cards("5H 6H 2C")
        seq.hand(0) shouldContainExactlyInAnyOrder cards("KS 4C")
        val group = round {
            hand(0, "KS KD 5H")
            discard("2C")
        }.act(0, takeNew("KS KD"))
        group.table(0).melds.single().meld.cards shouldContainExactlyInAnyOrder cards("KS KD 2C")
    }

    @Test
    fun `coringa no topo suja canastra limpa se o jogador escolher`() {
        // §5.4 + §6.3 o coringa do topo pode entrar na canastra limpa, que passa a ser suja
        val s = round {
            hand(0, "KS QD")
            meld(0, "4H 5H 6H 7H 8H 9H TH")
            discard("TS 2C")
        }.act(0, takeAdd(0))
        s.table(0).meld(MeldId(0))!!.isDirtyCanasta() shouldBe true
        s.hand(0) shouldContainExactlyInAnyOrder cards("KS QD TS")
    }

    @Test
    fun `coringa no topo ao lado de canastra limpa pode formar conjunto separado ou suja-la`() {
        // §5.4 + §6.4 J♥-Q♥ da mão com o coringa do topo, separado ou na canastra limpa 4..10♥
        val s = round {
            hand(0, "JH QH KS")
            meld(0, "4H 5H 6H 7H 8H 9H TH")
            discard("2C")
        }
        val separate = s.act(0, takeNew("JH QH"))
        separate.table(0).melds.size shouldBe 2
        separate.table(0).meld(MeldId(0))!!.isCleanCanasta() shouldBe true
        s.act(0, takeAdd(0, "JH QH")).table(0).meld(MeldId(0))!!.isDirtyCanasta() shouldBe true
    }

    @Test
    fun `discardPickupRequiresSingleOrigin proibe misturar topo com cartas da mao no acrescimo`() {
        // §5.1 / §5.4 / §14.2 com o parâmetro em sim, o acréscimo do topo só pode ser sozinho
        val single = RuleSet.DEFAULT.copy(discardPickupRequiresSingleOrigin = true)
        val s = round {
            hand(0, "7H KS QD")
            meld(0, "4H 5H 6H")
            discard("8H")
        }
        s.check(0, takeAdd(0, "7H")).shouldBeOk() // base: continua permitido
        RoundEngine.validate(s, Seat(0), takeAdd(0, "7H"), single) shouldFailWith ActionError.DISCARD_ADD_MUST_NOT_MIX_HAND
        // sozinho (sem carta da mão) continua proibido pela própria regra de sequência (buraco sem coringa)
        RoundEngine.validate(s, Seat(0), takeAdd(0), single) shouldFailWith MeldError.NOT_CONSECUTIVE
        // não aparece em legalActions com a regra ligada
        LegalActions.generate(s, Seat(0), single).takeAddPlans() shouldNotContain (0 to cards("7H").toSet())
        LegalActions.generate(s, Seat(0), RuleSet.DEFAULT).takeAddPlans() shouldContain (0 to cards("7H").toSet())
    }

    @Test
    fun `discardPickupRequiresSingleOrigin nao afeta conjunto novo nem coringa no topo sozinho`() {
        // §5.4 com coringa no topo, o acréscimo sozinho continua permitido
        val single = RuleSet.DEFAULT.copy(discardPickupRequiresSingleOrigin = true)
        val s = round {
            hand(0, "KS QD")
            meld(0, "4H 5H 6H")
            discard("9C 2C")
        }
        RoundEngine.validate(s, Seat(0), takeAdd(0), single).shouldBeOk()
        // conjunto novo com o topo + cartas da mão continua permitido (não é acréscimo)
        val fresh = round {
            hand(0, "7S 7D KS")
            discard("4C 9H 7H")
        }
        RoundEngine.validate(fresh, Seat(0), takeNew("7S 7D"), single).shouldBeOk()
    }

    @Test
    fun `coringa no topo respeita as regras de coringa`() {
        // §5.4 + §6.3 máx. 1 coringa por conjunto; §5.1 conjunto novo exige 2 cartas da mão
        val s = round {
            hand(0, "5H 6H 2S KS")
            meld(0, "7S 2D 9S")
            discard("4C 2C")
        }
        s.check(0, takeAdd(0)) shouldFailWith MeldError.TOO_MANY_WILDS
        s.check(0, takeNew("5H 2S")) shouldFailWith MeldError.TOO_MANY_WILDS
        s.check(0, takeNew("5H")) shouldFailWith ActionError.DISCARD_TOP_NEEDS_TWO_HAND_CARDS
    }
}
