package com.gtranca.game

import com.gtranca.data.MatchRecord
import com.gtranca.data.XpDecision

/** Uma jogada real do humano (a vez inteira): as [XpDecision] com o mesmo [roundNumber]/[turnNumber], na ordem em
 * que aconteceram (`docs/plano-xp.md`, Extensão 2). */
data class XpTurn(val roundNumber: Int, val turnNumber: Int, val decisions: List<XpDecision>)

/** Agrupa [MatchRecord.decisions] em jogadas reais, preservando a ordem (`docs/plano-xp.md`, Extensão 2: a lista de
 * jogadas do modal "Jogadas do jogo" e a navegação "jogada anterior/próxima" vêm daqui). */
fun MatchRecord.turns(): List<XpTurn> =
    decisions.groupBy { it.roundNumber to it.turnNumber }
        .map { (key, group) -> XpTurn(key.first, key.second, group) }
