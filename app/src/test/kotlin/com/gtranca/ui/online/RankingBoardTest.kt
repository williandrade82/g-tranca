package com.gtranca.ui.online

import com.gtranca.online.contracts.XpRankingEntry
import com.gtranca.online.contracts.XpRankingView
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** §18.11 as três listas do ranking entre amigos e o pódio (docs/telas-app.md 3.21b). */
class RankingBoardTest {
    private fun entry(
        id: String, week: Int = 0, last: Int = 0, games: Int = 0, wins: Int = 0, stars: Int? = null, hard: Double? = null, medium: Double? = null,
    ) = XpRankingEntry(id, id, medium, hard, stars, level = 1, weekPoints = week, lastWeekPoints = last, games = games, wins = wins)

    private fun view(me: XpRankingEntry, vararg friends: XpRankingEntry) = XpRankingView(me, friends.toList())
    private fun List<RankingRow>.places() = map { it.entry.accountId to it.position }

    @Test
    fun `18_11 semana junta voce e os amigos, empate divide a posicao e sem pontos fica no fim`() {
        val rows = view(entry("eu", week = 90), entry("zeca"), entry("beto", week = 120), entry("caio", week = 90), entry("davi", week = 10), entry("bia"))
            .rows(RankingTab.WEEK)
        rows.places() shouldBe listOf("beto" to 1, "caio" to 2, "eu" to 2, "davi" to 4, "bia" to null, "zeca" to null)
        rows.single { it.isMe }.entry.accountId shouldBe "eu"
    }

    @Test
    fun `18_11 desempenho vai por estrelas, dificil e medio`() {
        view(
            entry("eu", stars = 2, medium = 80.0), entry("a", stars = 1, hard = 90.0), entry("b", stars = 3, hard = 96.0),
            entry("c", stars = 2, hard = 70.0), entry("d"),
        ).rows(RankingTab.PERFORMANCE).places() shouldBe listOf("b" to 1, "c" to 2, "eu" to 3, "a" to 4, "d" to null)
    }

    @Test
    fun `18_11 vitorias desempatam por menos jogos e quem so perdeu tem posicao`() {
        view(entry("eu", games = 8, wins = 4), entry("a", games = 5, wins = 4), entry("b", games = 3), entry("c"))
            .rows(RankingTab.WINS).places() shouldBe listOf("a" to 1, "eu" to 2, "b" to 3, "c" to null)
    }

    @Test
    fun `18_11 o podio mostra os tres primeiros que pontuaram na semana passada`() {
        view(entry("eu", last = 50), entry("a", last = 90), entry("b", last = 10), entry("c", last = 5), entry("d")).podium()
            .places() shouldBe listOf("a" to 1, "eu" to 2, "b" to 3)
        view(entry("eu", week = 50)).podium() shouldBe emptyList()
    }

    @Test
    fun `18_11 percentual so a partir de 10 jogos`() {
        entry("a", games = 9, wins = 9).winPercent shouldBe null
        entry("a", games = 10, wins = 7).winPercent shouldBe 70
    }
}
