package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/**
 * Versao do protocolo online (§18.8). Sobe quando app e servidor deixam de se entender.
 * 2 (etapa 1.3c): relogio de jogada na vista (`turn`), `endReason`, `reason` em `SeatsChanged` e a mensagem `closed`.
 * 3 (30/10/2026): mesas mantidas pelo servidor (§18.2): lista de mesas, anfitriao = 1o a entrar, Entregar a mesa,
 * 15 minutos de jogada e assinatura do aplicativo.
 * 4 (etapa 2.5, §17.3/§18.3): seletor de boosters online no inicio do jogo (`boosterPrompt`, `selectBoosters`,
 * `boostersConfirmed`, `boosterConfirmFailed`), `choosingBoosters` em `SeatInfo` e `BOOSTERS_CHOSEN` em `SeatChange`.
 * game-service e o APK precisam subir juntos (app antigo nao entende as mensagens novas; servidor antigo nao as envia).
 * Sem subir a versao (25/11/2026, §17.8): reacoes online (`react`, `reactionShown`, `seatReactions`, `reactionsUsed`);
 * app antigo ignora mensagens desconhecidas; o app novo so envia `react` com o b3, que servidor antigo nunca confirma.
 * Sem subir a versao (30/11/2026, §1): `OnlineSeatView.shuffleCount` (aviso "Embaralhamos XX vezes as cartas.",
 * docs/telas-app.md 3.8.2) — mesmo raciocinio das reacoes: so cosmetico, padrao 1 e nunca quebra nada; servidor ou
 * app desatualizado so mostram o numero errado (ou nao mostram nada), nunca travam nem recusam a mesa.
 * Sem subir a versao (01/12/2026, §3.1/§3.2): `OnlineSeatView.dealStyle` (estilo de distribuicao sorteado por
 * partida; §3.6 agora o usa pra decidir o corte real, mas isso roda sempre no servidor — a mao de cada assento ja
 * chega certa por `hand`/`handSizes`) — mesmo raciocinio do `shuffleCount`: so cosmetico pro lado que recebe,
 * padrao ONE_BY_ONE e nunca quebra nada; servidor ou app desatualizado so anima a distribuicao no estilo errado.
 * Sem subir a versao (30/12/2026, §11.3): `OnlineSeatView.revealedHands` (maos reveladas depois do fim da partida): app antigo
 * ignora o campo; servidor antigo nunca o manda e a mesa final continua com as maos viradas.
 * 5 (28/12/2026, §14.5): quatro perfis de robo novos em `BotProfile` (CIENTISTA, COLECIONADORA, ROQUEIRA, MISTERIOSA). Um
 * app antigo nao decodifica esses valores; o servidor aceita os dois ([MIN_ONLINE_PROTOCOL_VERSION]) e nunca os envia a
 * quem fala a 4 (ver `Compat.kt`). O servidor sobe ANTES do APK.
 */
const val ONLINE_PROTOCOL_VERSION: Int = 5

/** §18.8: a versao mais antiga que o servidor ainda aceita. */
const val MIN_ONLINE_PROTOCOL_VERSION: Int = 4

/** Resposta de GET /health. */
@Serializable
data class Health(val status: String = "UP")

/** Resposta de GET /info: quem e o servidor e que protocolo fala. */
@Serializable
data class ServerInfo(
    val service: String,
    val protocolVersion: Int = ONLINE_PROTOCOL_VERSION,
)

/** Resultado da checagem de versao feita pelo app/servidor (§18.8). */
sealed interface VersionCheck {
    data object Compatible : VersionCheck
    data class Incompatible(val message: String) : VersionCheck
}

/** Mensagens em pt-BR de §18.8. Do lado do servidor: aceita de [oldest] ate [local]. */
fun checkProtocolVersion(
    remote: Int,
    local: Int = ONLINE_PROTOCOL_VERSION,
    oldest: Int = MIN_ONLINE_PROTOCOL_VERSION,
): VersionCheck = when {
    remote in oldest..local -> VersionCheck.Compatible
    remote < oldest -> VersionCheck.Incompatible("Atualize o aplicativo")
    else -> VersionCheck.Incompatible("Servidor em manutenção")
}
