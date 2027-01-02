package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/** GET /api/lobby/missions (§18.12): as missoes de hoje e da semana e, se houver, as do periodo anterior ainda a receber. */
@Serializable
data class MissionsView(val missions: List<MissionView> = emptyList())

/**
 * Uma missao num periodo. [id] e texto, e nao enum: uma missao nova nao pode quebrar o app antigo, que so a ignora (§18.8).
 * [period] vai e volta sem o app interpretar.
 */
@Serializable
data class MissionView(
    val id: String,
    val period: String,
    val weekly: Boolean,
    val progress: Int,
    val target: Int,
    val coins: Long = 0,
    val boosterId: String? = null,
    val boosters: Int = 0,
    val claimed: Boolean = false,
    /** De ontem ou da semana passada: ja acabou, falta so receber. */
    val past: Boolean = false,
)

object MissionIds {
    const val FINISH_GAME = "TERMINAR_JOGO"
    const val PLAY_WITH_FRIEND = "JOGAR_COM_AMIGO"
    const val CLEAN_CANASTAS = "CANASTRAS_LIMPAS"
}

/** POST /api/lobby/missions/claim: recebe a recompensa; repetir nao paga de novo. Responde a [MissionsView] atualizada. */
@Serializable
data class ClaimMissionRequest(val id: String, val period: String)
