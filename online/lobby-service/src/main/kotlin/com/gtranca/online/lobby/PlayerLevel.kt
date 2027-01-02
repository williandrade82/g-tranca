package com.gtranca.online.lobby

import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.PlayerLevelView
import com.gtranca.online.contracts.TableMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Os jogos que a conta ja pontuou no dia: [scored] no total e [sameRival] no individual contra a mesma pessoa. */
data class DayGames(val scored: Int = 0, val sameRival: Int = 0)

/** Jogo individual contra outro humano. [accountId] `null` = convidado (contam todos como uma pessoa so). */
data class Rival(val accountId: String?)

/** §18.11: a tabela do nivel por experiencia. Mudar um valor aqui nao exige app novo. */
object LevelRules {
    private const val FINISH = 50
    private const val WIN = 30
    private const val PER_HUMAN = 10
    private const val FIRST_OF_DAY = 20
    const val PER_DAY = 10
    private const val FULL_PER_RIVAL = 3
    const val MIN_DURATION_MS = 5 * 60_000L
    private const val FULL_TARGET = 1_000
    private const val FIRST_LEVEL = 100
    private const val LEVEL_STEP = 50

    private val zone = ZoneId.of("America/Sao_Paulo")

    /** Pontos de cada conta neste jogo. [today] diz o que ela ja pontuou no dia em que o jogo terminou, sem contar este. */
    fun score(report: MatchResultReport, today: (accountId: String, rival: Rival?) -> DayGames): Map<String, Int> {
        if (report.endedMs - report.startedMs < MIN_DURATION_MS) return emptyMap()
        val out = HashMap<String, Int>()
        report.seats.forEachIndexed { i, me ->
            val account = me.accountId ?: return@forEachIndexed
            if (me.abandoned || (me.outcome != MatchOutcome.VITORIA && me.outcome != MatchOutcome.DERROTA)) return@forEachIndexed
            val humans = report.seats.filterIndexed { n, s -> n != i && s.robot == null }
            val rival = humans.firstOrNull()?.takeIf { report.rules.mode == TableMode.INDIVIDUAL }?.let { Rival(it.accountId) }
            val day = today(account, rival)
            if (day.scored >= PER_DAY) return@forEachIndexed
            var points = FINISH + PER_HUMAN * humans.count { !it.abandoned }
            if (me.outcome == MatchOutcome.VITORIA) points += WIN
            if (day.scored == 0) points += FIRST_OF_DAY
            if (report.rules.targetScore < FULL_TARGET) points = half(points)
            if (humans.isEmpty()) points = half(points)
            if (rival != null && day.sameRival >= FULL_PER_RIVAL) points = half(points)
            out[account] = points
        }
        return out
    }

    private fun half(points: Int) = (points + 1) / 2

    fun progress(points: Long): PlayerLevelView {
        var level = 1
        var left = points
        var size = FIRST_LEVEL
        while (left >= size) {
            left -= size
            level++
            size += LEVEL_STEP
        }
        return PlayerLevelView(level, points, left.toInt(), size)
    }

    /** O dia (horario de Brasilia) em que cai [ms], de inicio inclusivo a fim exclusivo; [back] = quantos dias antes dele. */
    fun dayOf(ms: Long, back: Long = 0): TimeSpan = dateOf(ms).minusDays(back).let { TimeSpan(startOf(it), startOf(it.plusDays(1))) }

    /** A semana de segunda a domingo em que cai [ms]; [back] = quantas semanas antes dela. */
    fun weekOf(ms: Long, back: Long = 0): TimeSpan {
        val monday = dateOf(ms).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(back)
        return TimeSpan(startOf(monday), startOf(monday.plusWeeks(1)))
    }

    fun dateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun startOf(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()
}

/** De [fromMs] inclusivo a [toMs] exclusivo. */
data class TimeSpan(val fromMs: Long, val toMs: Long) {
    operator fun contains(ms: Long) = ms in fromMs until toMs
}
