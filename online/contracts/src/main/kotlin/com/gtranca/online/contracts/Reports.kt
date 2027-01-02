package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/** §18.14: termos de uso do jogo online. Mudanca importante no texto (online/site, termos-de-uso.html) soma 1 aqui. */
object TermsOfUse {
    const val VERSION = 1
}

/** PUT /api/lobby/terms: o jogador aceitou esta versao dos termos. Repetir nao muda nada. */
@Serializable
data class AcceptTermsRequest(val version: Int)

/** Resposta de PUT /api/lobby/terms: o que a equipe apagou deste jogador e ele ainda nao trocou (§18.14). */
@Serializable
data class ConductView(val nameRemoved: Boolean = false, val photoRemoved: Boolean = false)

/** Motivo da denuncia (§18.14). */
@Serializable
enum class ReportReason { NOME, FOTO, COMPORTAMENTO, OUTRO }

object ReportLimits {
    const val MAX_TEXT = 300
}

/** POST /api/lobby/reports: denuncia o jogador [playerId] (conta ou convidado), que precisa ter sido encontrado no jogo. */
@Serializable
data class ReportPlayerRequest(val playerId: String, val reason: ReportReason, val text: String = "")
