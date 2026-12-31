package com.gtranca.ui.game

import com.gtranca.engine.model.Card
import com.gtranca.game.HandOrder
import com.gtranca.game.HandSort

/**
 * §11.3 mãos reveladas no fim da partida (docs/telas-app.md 3.12.1): tempos da virada das cartas e a disposição da mão
 * ampliada. Lógica pura (sem Android), testável na JVM.
 */
object HandReveal {
    /** Atraso entre uma carta e a seguinte, em fração da duração da virada de uma carta. */
    private const val STAGGER = 0.2f

    /** A virada da mão inteira nunca passa de tantas viradas de uma carta (mãos enormes viram mais juntas). */
    private const val MAX_SPAN = 5f

    /** Ordem em que as cartas aparecem abertas: por naipe e valor (a ordem em que o jogador as tinha não importa). */
    fun ordered(hand: List<Card>): List<Card> = HandOrder.sort(hand, HandSort.BY_SUIT)

    private fun stagger(count: Int): Float =
        if (count <= 1) 0f else minOf(STAGGER, (MAX_SPAN - 1f) / (count - 1))

    /** Duração da virada de [count] cartas, em viradas de uma carta (1 = só uma). */
    fun span(count: Int): Float = if (count <= 0) 0f else 1f + stagger(count) * (count - 1)

    /** Ângulo (0 = verso, 180 = aberta) da carta [index] de [count] no instante [time], em viradas de uma carta. */
    fun angle(index: Int, count: Int, time: Float): Float =
        ((time - stagger(count) * index).coerceIn(0f, 1f)) * 180f

    /** Lugar de uma carta na mão ampliada (canto superior esquerdo, na mesma unidade das medidas recebidas). */
    data class Slot(val x: Float, val y: Float)

    /** Mão ampliada: o lugar de cada carta, na ordem, e o tamanho total ocupado. */
    data class Layout(val slots: List<Slot>, val width: Float, val height: Float)

    /**
     * Dispõe [count] cartas de [cardWidth] × [cardHeight] em linhas centralizadas dentro de [maxWidth] × [maxHeight]:
     * lado a lado enquanto couberem e, com mais cartas, sobrepostas na horizontal até deixar à vista só [minStepX] de
     * cada uma e, por fim, também as linhas, até [minStepY]: o canto com valor e naipe continua sempre visível.
     */
    fun layout(
        count: Int, maxWidth: Float, maxHeight: Float, cardWidth: Float, cardHeight: Float,
        gap: Float, minStepX: Float, minStepY: Float,
    ): Layout {
        if (count <= 0) return Layout(emptyList(), 0f, 0f)
        fun perRow(step: Float) = (((maxWidth - cardWidth) / step).toInt() + 1).coerceAtLeast(1)
        fun rows(columns: Int) = (count + columns - 1) / columns
        fun height(rows: Int, step: Float) = cardHeight + step * (rows - 1)
        val loose = perRow(cardWidth + gap)
        val tight = perRow(minStepX).coerceAtLeast(loose)
        val columns = (loose..tight).firstOrNull { height(rows(it), cardHeight + gap) <= maxHeight } ?: tight
        val rowCount = rows(columns)
        val stepX = if (columns <= 1) 0f else minOf(cardWidth + gap, (maxWidth - cardWidth) / (columns - 1))
        val stepY = if (rowCount <= 1) 0f else ((maxHeight - cardHeight) / (rowCount - 1)).coerceIn(minStepY, cardHeight + gap)
        val width = cardWidth + stepX * (minOf(count, columns) - 1)
        val slots = List(count) { i ->
            val row = i / columns
            val inRow = minOf(columns, count - row * columns)
            val left = (width - (cardWidth + stepX * (inRow - 1))) / 2f
            Slot(left + stepX * (i % columns), stepY * row)
        }
        return Layout(slots, width, height(rowCount, stepY))
    }
}
