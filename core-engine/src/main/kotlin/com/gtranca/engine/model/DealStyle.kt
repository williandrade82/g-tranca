package com.gtranca.engine.model

import kotlinx.serialization.Serializable

/**
 * §3.1 / §3.2 estilo de distribuição, sorteado uma vez por partida com a mesma semente da partida (reprodutível),
 * 50% de chance para cada um (01/12/2026): vale tanto para a mão (revezando entre os jogadores, a partir de
 * `firstSeat`, sentido anti-horário, §4.2) quanto para os mortos (revezando entre os 2 mortos). É público: a
 * tela de distribuição anima exatamente esse estilo (`docs/telas-app.md` 3.8.1).
 *
 * - [ONE_BY_ONE]: uma carta por vez, revezando entre os destinatários.
 * - [THREE_BY_THREE]: lotes de até 3 cartas por vez; o último lote de um destinatário pode ter menos de 3,
 *   se o restante não for múltiplo de 3.
 */
@Serializable
enum class DealStyle {
    ONE_BY_ONE,
    THREE_BY_THREE,
}

/**
 * §3.1 / §3.2 / §3.6 ordem completa de destinatários (índice 0 até [recipients] − 1) para as [total] posições de
 * uma distribuição no [style] dado: a posição `i` cabe ao destinatário `dealRecipients(...)[i]`. Pura, sem cartas:
 * quem a usa mapeia o índice do destinatário para o assento (mão, §3.1) ou o morto (§3.2) de verdade.
 *
 * [DealStyle.THREE_BY_THREE] reveza em **rodadas**: em cada rodada, todo destinatário recebe o mesmo tamanho de
 * lote (até 3; o último lote de cada destinatário pode ter menos, se [total] / [recipients] não for múltiplo de
 * 3, §3.1/§3.2) — nunca um destinatário "sorteado" ao acaso para ficar com o lote curto. Isso é o que preserva a
 * mesma quantidade final para cada destinatário (os chamadores só usam [total] divisível por [recipients]: p.ex.
 * 44 cartas da mão entre 4 assentos, ou 22 cartas do morto entre os 2 mortos).
 */
fun dealRecipients(style: DealStyle, recipients: Int, total: Int): List<Int> = when (style) {
    DealStyle.ONE_BY_ONE -> List(total) { it % recipients }
    DealStyle.THREE_BY_THREE -> {
        require(total % recipients == 0) {
            "THREE_BY_THREE espera total ($total) múltiplo de recipients ($recipients), para revezar em rodadas iguais"
        }
        val quota = total / recipients
        val result = ArrayList<Int>(total)
        var remaining = quota
        while (remaining > 0) {
            val batch = minOf(3, remaining)
            for (recipient in 0 until recipients) repeat(batch) { result += recipient }
            remaining -= batch
        }
        result
    }
}
