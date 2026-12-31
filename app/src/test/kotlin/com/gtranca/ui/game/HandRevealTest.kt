package com.gtranca.ui.game

import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.floats.shouldBeGreaterThanOrEqual
import io.kotest.matchers.floats.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** §11.3 mãos reveladas no fim da partida (docs/telas-app.md 3.12.1): virada das cartas e disposição da mão ampliada. */
class HandRevealTest {

    @Test
    fun `as cartas viram uma depois da outra e todas terminam abertas`() {
        for (count in listOf(1, 2, 11, 40)) {
            (0 until count).forEach { HandReveal.angle(it, count, 0f) shouldBe 0f }
            (0 until count).forEach { HandReveal.angle(it, count, HandReveal.span(count) + 0.001f) shouldBe 180f }
            val middle = (0 until count).map { HandReveal.angle(it, count, HandReveal.span(count) / 2) }
            middle shouldBe middle.sortedDescending()
            HandReveal.span(count) shouldBeLessThanOrEqual 5.001f
        }
        HandReveal.span(0) shouldBe 0f
    }

    private fun layout(count: Int, width: Float, height: Float) =
        HandReveal.layout(count, width, height, cardWidth = 48f, cardHeight = 70f, gap = 4f, minStepX = 26f, minStepY = 36f)

    @Test
    fun `a mao ampliada cabe na largura e deixa o canto de toda carta a vista`() {
        for (width in listOf(280f, 320f, 371f, 600f)) for (count in 1..60) withClue("$count cartas em $width dp") {
            val result = layout(count, width, 420f)
            result.slots.size shouldBe count
            result.width shouldBeLessThanOrEqual width + 0.01f
            result.slots.forEach { it.x shouldBeGreaterThanOrEqual -0.01f; (it.x + 48f) shouldBeLessThanOrEqual width + 0.01f }
            result.slots.zipWithNext { a, b ->
                if (a.y == b.y) (b.x - a.x) shouldBeGreaterThanOrEqual 25.99f else (b.y - a.y) shouldBeGreaterThanOrEqual 35.99f
            }
            if (count <= 40) result.height shouldBeLessThanOrEqual 420.01f
        }
    }

    @Test
    fun `poucas cartas ficam lado a lado, sem sobreposicao`() {
        val result = layout(6, 320f, 420f)
        result.slots.map { it.y }.toSet() shouldBe setOf(0f)
        result.slots.zipWithNext { a, b -> (b.x - a.x) shouldBeGreaterThanOrEqual 48f }
        layout(0, 320f, 420f).slots.shouldBeEmpty()
    }
}
