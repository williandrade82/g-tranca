package com.gtranca.ui.online

import com.gtranca.online.contracts.XpRankingEntry
import com.gtranca.online.contracts.XpRankingView

/** As listas do ranking entre amigos (§18.11, docs/telas-app.md 3.21b). */
enum class RankingTab { WEEK, PERFORMANCE, WINS }

/** [position] `null` = ainda não tem nada nesta aba. Empatados dividem a mesma posição. */
data class RankingRow(val entry: XpRankingEntry, val isMe: Boolean, val position: Int?)

private val byPerformance = compareBy<XpRankingEntry>({ it.stars ?: -1 }, { it.hardLevel ?: -1.0 }, { it.mediumLevel ?: -1.0 })

/** Quem está à frente é o maior; em Vitórias, com as mesmas vitórias vale quem precisou de menos jogos. */
private fun RankingTab.comparator(): Comparator<XpRankingEntry> = when (this) {
    RankingTab.WEEK -> compareBy { it.weekPoints }
    RankingTab.PERFORMANCE -> byPerformance
    RankingTab.WINS -> compareBy<XpRankingEntry> { it.wins }.thenByDescending { it.games }
}

private fun RankingTab.has(entry: XpRankingEntry): Boolean = when (this) {
    RankingTab.WEEK -> entry.weekPoints > 0
    RankingTab.PERFORMANCE -> entry.stars != null
    RankingTab.WINS -> entry.games > 0
}

/** Você e os amigos, na ordem da aba; quem não tem nada nela fica no fim. */
fun XpRankingView.rows(tab: RankingTab): List<RankingRow> {
    val (ranked, blank) = (friends + me).partition(tab::has)
    return ranked.place(me, tab.comparator()) + blank.sortedBy { it.name.lowercase() }.map { RankingRow(it, it === me, null) }
}

/** §18.11 os três primeiros da semana passada que pontuaram (podem ser mais, se houver empate). */
fun XpRankingView.podium(): List<RankingRow> =
    (friends + me).filter { it.lastWeekPoints > 0 }.place(me, compareBy { it.lastWeekPoints }).filter { it.position!! <= 3 }

private fun List<XpRankingEntry>.place(me: XpRankingEntry, order: Comparator<XpRankingEntry>): List<RankingRow> {
    val sorted = sortedWith(order.reversed().thenBy { it.name.lowercase() })
    return sorted.map { e -> RankingRow(e, e === me, sorted.indexOfFirst { order.compare(it, e) == 0 } + 1) }
}

/** Percentual de vitórias, só a partir de 10 jogos (§18.11). */
val XpRankingEntry.winPercent: Int? get() = if (games >= 10) wins * 100 / games else null
