package com.gtranca.game

import com.gtranca.engine.model.HandPenalty
import com.gtranca.engine.model.RoundRecord
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.ScoreLine
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideScore
import com.gtranca.engine.model.TableCards
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Achado do usuário (27/11/2026): nas Informações do jogo, durante a 2ª/3ª partida online, o histórico aparecia
 * vazio ("Nenhuma partida terminou ainda") mesmo com partida(s) já pontuada(s) — o protocolo só reenvia o
 * histórico cheio em algumas vistas (`null` nas demais, "igual ao de antes"), e o código tratava `null` como
 * "esvaziou" em vez de "mantém o que já tinha".
 */
class NetworkHistoryTest {

    private fun zeroScore(side: Side) = SideScore(
        side, redThrees = ScoreLine.ZERO, cleanCanastas = ScoreLine.ZERO, dirtyCanastas = ScoreLine.ZERO,
        goOut = 0, mortoNotTaken = 0,
        hand = HandPenalty(ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO, ScoreLine.ZERO),
        tableCards = TableCards.ZERO,
    )

    private fun record(number: Int) = RoundRecord(number, RoundResult.GoOut(Side(0), Seat(0)), listOf(zeroScore(Side(0)), zeroScore(Side(1))))

    @Test
    fun `vista sem historico (null) mantem o ultimo ja recebido`() {
        val previous = listOf(record(1))
        resolveNetworkHistory(previous, incoming = null) shouldBe previous
    }

    @Test
    fun `vista com historico novo substitui o anterior`() {
        val previous = listOf(record(1))
        val next = listOf(record(1), record(2))
        resolveNetworkHistory(previous, incoming = next) shouldBe next
    }

    @Test
    fun `vista com historico vazio de verdade (inicio do jogo) nao vira o anterior`() {
        resolveNetworkHistory(previous = listOf(record(1)), incoming = emptyList()) shouldBe emptyList()
    }
}
