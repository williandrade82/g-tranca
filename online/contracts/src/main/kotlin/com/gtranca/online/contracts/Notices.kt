package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/** Avisos no celular (§18.13). O texto de cada aviso e montado no app; por aqui passam so os dados. */
object NoticeTypes {
    const val TABLE_INVITE = "CONVITE_MESA"
    const val FRIEND_REQUEST = "PEDIDO_AMIZADE"
    const val DAILY_REMINDER = "LEMBRETE"
}

/** Campos da mensagem entregue pelo Firebase. */
object NoticeFields {
    const val TYPE = "tipo"

    /** De quem e o aviso: o app descarta o de outra conta (quem saiu sem rede, por exemplo). */
    const val ACCOUNT = "conta"
    const val NAME = "nome"
    const val COINS = "moedas"
}

/** PUT /api/lobby/notices/device registra o aparelho na conta; POST .../remove o apaga. */
@Serializable
data class NoticeDevice(val token: String)

/** Quais avisos a conta quer receber; valem para todos os aparelhos dela. */
@Serializable
data class NoticeSettings(val invites: Boolean = true, val requests: Boolean = true, val reminder: Boolean = true)

object NoticeLimits {
    const val MAX_TOKEN = 1_024
}
