package com.gtranca.ui.stats

import com.gtranca.data.XpDecision
import com.gtranca.engine.Action
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.Rank
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Suit
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Extensão 10 (`docs/plano-xp.md`, 30/11/2026): nota do jogador por Jogo (Médio e Difícil) e o detalhe dos dois
 * níveis acumulados, abaixo das estrelas do painel de XP — pedido do usuário para ver os números, não só o resumo.
 */
class StatsXpFormattingTest {

    private val someCard = Card(Rank.SEVEN, Suit.HEARTS)

    private fun decision(quality: Double?, hardQuality: Double? = null) = XpDecision(
        roundNumber = 1,
        turnNumber = 1,
        hand = listOf(someCard),
        action = Action.Discard(someCard),
        events = listOf(PublicEvent(Seat(0), Action.Discard(someCard))),
        quality = quality,
        hardQuality = hardQuality,
    )

    @Test
    fun `formatXpLevel arredonda e mostra traco sem nivel`() {
        formatXpLevel(80.6) shouldBe "81"
        formatXpLevel(null) shouldBe "—"
    }

    @Test
    fun `formatMatchNote tira a media so das decisoes pontuadas pela metrica`() {
        val decisions = listOf(decision(quality = 10.0, hardQuality = null), decision(quality = 90.0, hardQuality = 40.0), decision(quality = null, hardQuality = 60.0))
        formatMatchNote(decisions) { it.quality } shouldBe "50" // (10+90)/2
        formatMatchNote(decisions) { it.hardQuality } shouldBe "50" // (40+60)/2
    }

    @Test
    fun `formatMatchNote sem nenhuma decisao pontuada por aquela metrica mostra traco`() {
        val decisions = listOf(decision(quality = null, hardQuality = null))
        formatMatchNote(decisions) { it.quality } shouldBe "—"
        formatMatchNote(emptyList()) { it.quality } shouldBe "—"
    }
}
