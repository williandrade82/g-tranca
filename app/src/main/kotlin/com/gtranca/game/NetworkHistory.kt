package com.gtranca.game

import com.gtranca.engine.model.RoundRecord

/**
 * Resolve o histórico de partidas (§12) de uma vista de rede (online, §18.3, ou multijogador local, §16.4): o
 * protocolo só reenvia a lista cheia em algumas vistas (Welcome/1ª vista, fim de partida, fim de jogo) — `null`
 * nas demais significa "igual à última enviada", nunca "esvaziou". Achado do usuário (27/11/2026): usar
 * `incoming.orEmpty()` direto perdia o histórico já visto a cada vista do meio da partida, mostrando "Nenhuma
 * partida terminou ainda" nas Informações do jogo mesmo com partidas já pontuadas.
 */
internal fun resolveNetworkHistory(previous: List<RoundRecord>, incoming: List<RoundRecord>?): List<RoundRecord> = incoming ?: previous
