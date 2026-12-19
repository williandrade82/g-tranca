package com.gtranca.engine.model

/** Resultado de uma operação de regra: sucesso com valor ou falha com o motivo. */
sealed interface RuleResult<out T> {
    data class Ok<out T>(val value: T) : RuleResult<T>
    data class Failure(val error: RuleError) : RuleResult<Nothing>

    fun getOrNull(): T? = (this as? Ok)?.value
    fun errorOrNull(): RuleError? = (this as? Failure)?.error
    fun getOrThrow(): T = when (this) {
        is Ok -> value
        is Failure -> throw IllegalArgumentException("Jogada inválida: $error")
    }
}

/** Motivo de recusa: [MeldError] (conjuntos, §6–§7) ou [ActionError] (jogadas da partida). */
sealed interface RuleError

/** Motivos pelos quais uma ação da partida é recusada (§4, §5, §8–§11). */
enum class ActionError : RuleError {
    /** §11 a partida já terminou. */
    ROUND_FINISHED,
    /** §4.2 não é a vez deste jogador. */
    NOT_YOUR_TURN,
    /** §4.3 é preciso comprar (ou pegar o lixo) antes de baixar ou descartar. */
    MUST_DRAW_FIRST,
    /** §4.3 a compra (ou o lixo) já foi feita nesta jogada. */
    ALREADY_DREW,
    /** §10.2 monte vazio e nenhum morto disponível para virar monte. */
    STOCK_EXHAUSTED,
    /** §10.2 recusar a compra só é possível com monte vazio e sem morto disponível. */
    DECLINE_NOT_ALLOWED,
    /** §5.5 lixo vazio. */
    DISCARD_PILE_EMPTY,
    /** §5.3 3 preto no topo trava o lixo. */
    DISCARD_PILE_LOCKED,
    /** §5.1 conjunto novo com o topo exige pelo menos 2 cartas da mão. */
    DISCARD_TOP_NEEDS_TWO_HAND_CARDS,
    /** A carta indicada não está na mão do jogador. */
    CARD_NOT_IN_HAND,
    /** §6.5 / §8 3 vermelho não pode ser descartado. */
    CANNOT_DISCARD_RED_THREE,
    /** §8 / §9.5 ficaria sem cartas, mas o lado não tem morto e não há morto disponível. */
    NO_MORTO_AVAILABLE,
    /** §8 / §11.1 ficaria sem cartas com morto do lado, mas sem canastra: não pode bater. */
    NO_CANASTA_TO_GO_OUT,
    /**
     * §8 manter cartas para descartar: quando ficar sem cartas não é permitido, baixar, acrescentar
     * ou pegar o lixo deve deixar pelo menos 2 cartas na mão.
     */
    MUST_KEEP_CARD_TO_DISCARD,
    /**
     * §3.6 ação incompatível com a fase de palpite da distribuição certeira: [Action.GuessDealRange] fora de
     * [Phase.DEAL_GUESS_HAND] / [Phase.DEAL_GUESS_MORTO], ou qualquer outra ação **durante** uma dessas fases
     * (o palpite pendente precisa ser resolvido antes de comprar, baixar ou descartar).
     */
    NOT_GUESS_PHASE,
    /**
     * §3.6 palpite fora do formato fixo de toque único: `start != 1` ([DEAL_GUESS_FIXED_START]) ou o número
     * escolhido (`end - start`) fora da faixa fixa do papel/modo (`dealGuessHandRange`/`dealGuessMortoRange`).
     */
    GUESS_RANGE_OUT_OF_BOUNDS,
    /**
     * §5.1 / §5.4 / §14.2 `discardPickupRequiresSingleOrigin` ligado: o acréscimo do topo do lixo a um
     * conjunto do lado não pode vir combinado com cartas da própria mão na mesma jogada de pegar o lixo.
     */
    DISCARD_ADD_MUST_NOT_MIX_HAND,
    /**
     * §6.7 / §14.2 `openWithMinCardsPastHalfScore` ligado: o lado ainda não abriu a partida e **já baixou algum
     * conjunto novo nesta jogada** (tentativa em andamento, abaixo do valor exigido); descartar exige antes
     * completar o valor ou "queimar a jogada" ([Action.BurnOpeningAttempt]). Achado de 19/12/2026: sem nenhum
     * conjunto novo baixado nesta jogada (mesa do lado vazia), descartar é sempre livre, mesmo pendente.
     */
    MUST_OPEN_OR_BURN_BEFORE_DISCARD,
    /**
     * §6.7 "queimar a jogada" só é legal com `openWithMinCardsPastHalfScore` ligado, depois de comprar (ou
     * pegar o lixo) nesta jogada ([com.gtranca.engine.model.Phase.PLAYING]), com o lado ainda sem ter aberto a
     * partida, e **com algum conjunto novo já baixado nesta jogada** (achado de 19/12/2026: sem nada baixado,
     * não há o que desfazer).
     */
    BURN_NOT_ALLOWED,
}

/** Motivos pelos quais um conjunto não pode ser criado ou receber cartas (§6, §7). */
enum class MeldError : RuleError {
    /** §6.2 menos de 3 cartas. */
    TOO_FEW_CARDS,
    /** Acréscimo sem cartas. */
    NO_CARDS,
    /** A mesma carta física aparece duas vezes (ou já está no conjunto). */
    DUPLICATE_CARD,
    /** §6.2 nenhum 3 pode compor conjuntos. */
    CONTAINS_THREE,
    /** §6.3 mais de 1 coringa no conjunto (inclui "grupo de 2"). */
    TOO_MANY_WILDS,
    /** §6.3 / §14.2 o perfil não aceita coringa em conjuntos (`maxWildsPerMeld` = 0). */
    WILDS_NOT_ALLOWED,
    /** §6.1 / §14.2 o perfil não permite grupo desse número (`groupRanks`). */
    GROUP_RANK_NOT_ALLOWED,
    /** §6.1 as naturais não são do mesmo naipe nem do mesmo número. */
    NOT_A_SEQUENCE_OR_GROUP,
    /** §6.1 sequência com número repetido. */
    REPEATED_RANK,
    /** §6.1/§6.2 sequência não consecutiva (inclui tentativa de passar do Ás para baixo). */
    NOT_CONSECUTIVE,
    /** §6.1 carta de outro naipe acrescentada a uma sequência. */
    WRONG_SUIT,
    /** §6.1 carta de outro número acrescentada a um grupo. */
    WRONG_RANK,
    /** §6.4 nova sequência seria continuação de outra do mesmo naipe do lado. */
    CONTIGUOUS_SEQUENCE,
    /** §6.4 conjunto de destino não existe na mesa do lado. */
    MELD_NOT_FOUND,
}
