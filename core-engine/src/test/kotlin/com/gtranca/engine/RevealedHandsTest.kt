package com.gtranca.engine

import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.cards
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

/** §11.3 / §14.2 `revealHandsOnGoOut`: as mãos dos outros entram na vista só depois do fim da partida. */
class RevealedHandsTest {

    private val on = RuleSet.DEFAULT.copy(revealHandsOnGoOut = true)

    /** Duplas; o assento 1 está a um descarte de bater (§11.1: canastra na mesa e morto pego). */
    private fun table(hand1: String = "KS") = round(GameMode.DUPLAS) {
        hand(0, "5H 6H")
        hand(1, hand1)
        hand(2, "9H 2D 3S")
        hand(3, "7D")
        stock("8C 8D' 9S'")
        discard("4S")
        morto(1, "4C 5C 6C")
        mortoTaken(0, side = 1)
        meld(1, "4D 5D 6D 7D' 8D 9D TD")
        current = 1
        phase = Phase.PLAYING
    }

    private fun RoundState.views(rules: RuleSet) = mode.seats.map { viewFor(it, rules) }

    @Test
    fun `antes do fim da partida ninguem recebe a mao de ninguem, mesmo com a regra ligada`() {
        // §11.3, §16.4: a vista é a mesma de sempre até o fim da partida
        val before = table()
        before.views(on).forEach { it.revealedHands.shouldBeEmpty() }
        val text = Json.encodeToString(PlayerView.serializer(), before.viewFor(Seat(0), on))
        listOf("KS", "9H", "2D", "3S", "7D").forEach { text shouldNotContain "\"$it\"" }
    }

    @Test
    fun `depois da batida cada um ve as maos dos outros, sem a propria, o monte nem os mortos`() {
        // §11.1 bate descartando a última carta; §11.3 parceiro e adversários são revelados
        val after = table().act(1, discardCard("KS"))
        after.result shouldBe RoundResult.GoOut(Side(1), Seat(1))
        after.viewFor(Seat(0), on).revealedHands shouldBe listOf(emptyList(), emptyList(), cards("9H 2D 3S"), cards("7D"))
        after.viewFor(Seat(2), on).revealedHands shouldBe listOf(cards("5H 6H"), emptyList(), emptyList(), cards("7D"))
        after.views(on).forEach { view ->
            val text = Json.encodeToString(PlayerView.serializer(), view)
            (after.stock + after.mortos.flatten()).forEach { text shouldNotContain "\"$it\"" }
        }
    }

    @Test
    fun `com a regra desligada a batida nao revela nada`() {
        // §11.3 base: não
        RuleSet.HOUSE.forEach { it.revealHandsOnGoOut shouldBe false }
        table().act(1, discardCard("KS")).views(RuleSet.DEFAULT).forEach { it.revealedHands.shouldBeEmpty() }
    }

    @Test
    fun `fim sem vencedor tambem revela as maos, so com a regra ligada`() {
        // §10, §11.2 monte esgotado, sem morto, e ninguém bate; §11.3 todas as mãos são reveladas
        val before = round(GameMode.DUPLAS) {
            hand(0, "5H 6H")
            hand(1, "KS")
            hand(2, "9H 2D 3S")
            hand(3, "7D")
            stock("")
            discard("4S")
            mortoTaken(0, side = 0)
            mortoTaken(1, side = 1)
            current = 1
            phase = Phase.AWAITING_DRAW
        }
        before.views(on).forEach { it.revealedHands.shouldBeEmpty() }
        val after = before.act(1, Action.DeclineDraw)
        after.result shouldBe RoundResult.NoWinner
        after.viewFor(Seat(0), on).revealedHands shouldBe listOf(emptyList(), cards("KS"), cards("9H 2D 3S"), cards("7D"))
        after.viewFor(Seat(1), on).revealedHands shouldBe listOf(cards("5H 6H"), emptyList(), cards("9H 2D 3S"), cards("7D"))
        after.views(RuleSet.DEFAULT).forEach { it.revealedHands.shouldBeEmpty() }
    }

    @Test
    fun `a regra nao muda jogadas nem pontos`() {
        // §11.3 é só informação de fim de partida
        val state = table("KS 6S")
        RoundEngine.legalActions(state, Seat(1), on) shouldBe RoundEngine.legalActions(state, Seat(1), RuleSet.DEFAULT)
        val after = table().act(1, discardCard("KS"))
        scoreRound(after, on) shouldBe scoreRound(after, RuleSet.DEFAULT)
    }

    @Test
    fun `o valor das maos reveladas soma a parcela das cartas na mao da pontuacao`() {
        // §12.2: 9 (−8), coringa (−10), 3 preto (−5); §17.11
        handPoints(cards("9H 2D 3S")) shouldBe -23
        handPoints(emptyList()) shouldBe 0
        handPoints(cards("3S 3H"), on.copy(handBlackThreePoints = -100)) shouldBe -105
        val after = table().act(1, discardCard("KS"))
        scoreRound(after, on).forEach { score ->
            after.mode.seatsOf(score.side).sumOf { handPoints(after.handOf(it), on) } shouldBe score.hand.points
        }
    }
}
