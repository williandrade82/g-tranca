package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/** §18.5 economia online: contratos JSON do economy-service (rotas publicas /economy/...). */

/**
 * Carteira e inventario da conta. [lastDailyClaim] em dias desde a epoca (nulo = nunca resgatou). [migratedLocal] =
 * a conta trouxe a carteira do aparelho ANTES de 06/12/2026 (§18.6): o recurso foi removido (sem rota, sem botao no
 * app), entao hoje este campo e so historico — nenhuma conta nova fica `true` por ele.
 */
@Serializable
data class EconomyStateDto(
    val balance: Long,
    val inventory: Map<String, Int>,
    val lastDailyClaim: Long? = null,
    val migratedLocal: Boolean = false,
)

/**
 * POST /economy/{guestId}/daily: o dia de hoje no fuso do jogador, em dias desde a epoca (§14.6). So informativo: o
 * SERVIDOR decide pelo proprio relogio (UTC) se o resgate e liberado, nunca por este valor (adiantar o relogio do
 * aparelho nao libera o resgate de novo).
 */
@Serializable
data class DailyClaimRequest(val today: Long)

/** POST /economy/{guestId}/buy: oferta da loja (§17.10) e chave do pedido (repetir a chave nao cobra de novo). */
@Serializable
data class BuyRequest(val offerIndex: Int, val key: String)

/**
 * Uma oferta da loja (§17.10) com o preco e a quantidade ATUAIS (o default do `:core-engine`, ou o override do
 * administrador se houver, §18.7) — o MESMO valor que `EconomyStore.buy` cobra/credita de verdade. [boosterId] e
 * fixo (catalogo); so [price] e [quantity] podem ter override.
 */
@Serializable
data class ShopOfferDto(val index: Int, val boosterId: String, val price: Long, val quantity: Long)

/**
 * GET /economy/shop-config (§17.10/§14.6): o preco/quantidade atual de cada oferta e o ganho diario atual — a
 * MESMA fonte de `EconomyStore.buy`/`claimDaily` (nunca `Shop.OFFERS`/`Coins.DAILY_GAIN` isolados do app). Rota
 * PUBLICA (sem o segredo do console, §18.7): e informacao que qualquer jogador autenticado ja veria ao comprar ou
 * resgatar, so adiantada; nunca tem historico nem a origem (default/override) — isso e so da tela do operador
 * (`AdminShopConfigDto`, `online/contracts/Admin.kt`).
 */
@Serializable
data class ShopConfigDto(val offers: List<ShopOfferDto>, val dailyGain: Long)

/**
 * GET/POST /economy/{guestId}/boosters-marcados (§17.2/§18.5): a marcação ATUAL do próximo jogo online, guardada na
 * CONTA (nunca no aparelho) — até [EconomyLimits.MAX_LOADOUT] ids distintos do catálogo; lista vazia é um estado
 * válido ("nenhum marcado"), nunca erro. [boosterIds] pode conter um id de quantidade 0 (a mesma regra da marcação
 * local, §17.2: continua marcado, só não pode ser pré-selecionado — quem lê filtra os de quantidade 0, não aqui).
 */
@Serializable
data class BoosterLoadoutDto(val boosterIds: List<String>)

/**
 * POST /economy/{guestId}/boosters-marcados: substitui a marcação anterior (nunca soma) pelos [boosterIds]
 * informados; lista vazia desmarca tudo. O servidor recusa (REQUISICAO_INVALIDA) mais de
 * [EconomyLimits.MAX_LOADOUT] ids distintos ou um id fora do catálogo.
 */
@Serializable
data class SetBoosterLoadoutRequest(val boosterIds: List<String>)

@Serializable
enum class EconomyErrorCode {
    SALDO_INSUFICIENTE, JA_RESGATADO, OFERTA_INEXISTENTE, CONTA_INEXISTENTE, REQUISICAO_INVALIDA, APP_NAO_RECONHECIDO,

    /** Sem token do jogador, token invalido (401) ou de outro jogador (403). */
    NAO_AUTENTICADO, SEM_PERMISSAO,

    /** Nao foi possivel conferir o token agora (lobby fora do ar). */
    INDISPONIVEL,

    /** Liquidacao de uma aposta que nao foi retida (§14.6: nunca se ganha sem apostar). */
    APOSTA_INEXISTENTE,
}

@Serializable
data class EconomyError(val code: EconomyErrorCode, val message: String)

object EconomyLimits {
    const val MAX_BODY_BYTES = 4 * 1024
    const val MAX_KEY = 64
    const val MAX_GUEST_ID = 64

    /** §18.7 "ajustar saldo ou booster": o motivo digitado pelo operador. */
    const val MAX_ADJUST_REASON = 500

    /** §18.7: chave de idempotencia do ajuste, gerada por quem chama (admin-api). */
    const val MAX_OPERATION_ID = 128

    /** §18.7: paginacao das listas administrativas (livro-razao, migracoes). */
    const val MAX_ADMIN_PAGE_LIMIT = 100

    /** §17.2/§18.5: ids distintos marcados para o proximo jogo (o mesmo `Loadout.MAX` do `:core-engine`). */
    const val MAX_LOADOUT = 3
}

// ------------------------------------------------------------------------------------------------ interno (2.3)

/**
 * game -> economy, POST /internal/economy/bets/{betId}/hold: retem [amount] de cada conta (§18.2, aposta retida ao
 * iniciar). [betId] e unico por jogo (o id da mesa se repete). Idempotente: repetir nao retem de novo.
 */
@Serializable
data class BetHoldRequest(val amount: Long, val accounts: List<String>)

/** Quem teve a aposta retida e quem nao tinha saldo (§14.6: esse joga sem aposta, nada debitado nem pago). */
@Serializable
data class BetHoldResponse(val held: List<String>, val notHeld: List<String> = emptyList())

@Serializable
enum class PayoutKind { PREMIO, DEVOLUCAO, PERDA }

/** O que cada conta recebe ao liquidar: [amount] = parte do premio, a aposta devolvida ou 0 (perdeu a aposta). */
@Serializable
data class BetPayout(val accountId: String, val kind: PayoutKind, val amount: Long)

/** game -> economy, POST /internal/economy/bets/{betId}/settle. Idempotente: aposta ja LIQUIDADA nao muda. */
@Serializable
data class BetSettleRequest(val payouts: List<BetPayout>)

@Serializable
data class BetSettleResponse(val settled: Int, val alreadySettled: Int)

/**
 * game -> economy, POST /internal/economy/matches/{matchId}/seats/{seat}/boosters: debita 1 de cada booster de
 * [boosterIds] (ate 3, §17.2) do inventario online de [accountId], no inicio do jogo [matchId] (§17.3/§18.3). Cada
 * booster e independente: o que nao tiver estoque fica de fora, nunca interrompe os demais. Idempotente por
 * (contaId, matchId, assento, boosterId): repetir a chamada (rede falhou depois de debitar) nao debita de novo.
 */
@Serializable
data class BoosterDebitRequest(val accountId: String, val boosterIds: List<String>)

/**
 * lobby -> economy, POST /internal/economy/accounts/{accountId}/reward (§18.12): credita a recompensa de uma missao.
 * Idempotente por [key], unica por missao e periodo.
 */
@Serializable
data class RewardRequest(val key: String, val coins: Long = 0, val boosterId: String? = null, val quantity: Int = 0)

/** Os boosters realmente debitados (os demais ficaram de fora por falta de estoque, §17.3). */
@Serializable
data class BoosterDebitResponse(val applied: List<String>)
