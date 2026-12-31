package com.gtranca.engine

import com.gtranca.engine.model.Card
import com.gtranca.engine.model.DealGuess
import com.gtranca.engine.model.DealStyle
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.RedThreeLaid
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.RoundState
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.SideTable
import com.gtranca.engine.model.hasBegunFirstTurn
import kotlinx.serialization.Serializable

/**
 * O que o jogador sentado em [seat] enxerga da partida. É o que os bots recebem, nunca o
 * [RoundState] completo. Imutável.
 *
 * Fica de fora tudo o que é oculto: as mãos dos outros assentos (inclusive do parceiro, em duplas),
 * as cartas do monte (§3.3) e as dos mortos (§3.2). Deles só se conhecem os tamanhos.
 *
 * @property hand só a mão do próprio [seat].
 * @property handSizes tamanho da mão de cada assento, indexado por [Seat.index].
 * @property discardPile lixo completo, aberto a todos (§5.6); o último elemento é o topo.
 * @property stockSize número de cartas no monte.
 * @property mortoStatus situação de cada morto (§9.1, §10).
 * @property mortoSizes número de cartas de cada morto (0 se pego ou se virou monte).
 * @property redThrees 3 vermelhos baixados na mesa (§6.5), indexados por [Side.index].
 * @property tables conjuntos na mesa de cada lado (§6.4), indexados por [Side.index].
 * @property redThreeLog registro público (§3.5, §6.5) de quem baixou cada 3 vermelho, em ordem cronológica, igual
 *   ao [RoundState.redThreeLog]. Não contém as cartas de reposição (ocultas). Vazio por padrão (JSON antigo).
 * @property turnsBegun quantos inícios de vez já ocorreram na partida (§3.5), igual ao [RoundState.turnsBegun]; com [firstSeat] e
 *   o modo, dá para saber quais assentos já tiveram o início da vez ([hasBegunFirstTurn]). A mão de um assento que ainda
 *   não começou a primeira vez pode ter 3 vermelho (só trocado na vez do jogador). Padrão: todos já começaram (JSON antigo).
 * @property unsettledMortoSeats assentos que pegaram o morto indireto (§9.3) e ainda não tiveram o início da vez seguinte:
 *   a mão deles pode ter 3 vermelho do morto (§9.4). Igual ao [RoundState.unsettledMortoSeats] (público).
 * @property dealGuess §3.6 estado público do minijogo da distribuição certeira; igual ao [RoundState.dealGuess]
 *   (inteiramente público, sem carta nenhuma: nenhuma informação fica de fora).
 * @property shuffleCount §1 igual a [RoundState.shuffleCount]: quantas vezes o baralho foi embaralhado nesta
 *   partida. Público. Padrão 1 (JSON antigo, ou vista sem baralho sorteado de verdade).
 * @property dealStyle §3.1 / §3.2 igual a [RoundState.dealStyle]: estilo de distribuição sorteado nesta partida.
 *   Público. Padrão [com.gtranca.engine.model.DealStyle.ONE_BY_ONE] (JSON antigo).
 * @property openingPending §6.7 / §14.2 `openWithMinCardsPastHalfScore`, igual a [RoundState.openingPending]: por
 *   lado, se ele ainda não abriu esta partida. **Público** (informação do lado, não de um assento). Padrão: todos já
 *   abriram (JSON antigo ou regra desligada).
 * @property openingMinCards §6.7 igual a [RoundState.openingMinCards]: valor exigido para abrir, por lado (só relevante
 *   enquanto [openingPending] do lado). **Público.** Padrão 7 por lado (JSON antigo).
 * @property openingBurnedThisTurn §6.7 igual a [RoundState.openingBurnedThisTurn]: a jogada em andamento (de
 *   [currentSeat]) já queimou a tentativa de abertura. É sobre **a jogada atual**, não sobre um lado nem sobre o
 *   histórico da partida. Desde 19/12/2026 é só informativo, não condiciona mais se o descarte é legal (ver
 *   [RoundState.openingBurnedThisTurn]). Padrão `false` (JSON antigo).
 * @property revealedHands §11.3 / §14.2 `revealHandsOnGoOut`: as mãos dos **outros** assentos, por [Seat.index] (vazia
 *   no do próprio [seat], que já tem [hand]). Lista vazia enquanto não houver **batida** — durante a partida, no fim
 *   sem vencedor (§11.2) e sempre que a regra estiver desligada.
 */
@Serializable
data class PlayerView(
    val mode: GameMode,
    val seat: Seat,
    val side: Side,
    val currentSeat: Seat,
    val firstSeat: Seat,
    val phase: Phase,
    val result: RoundResult?,
    val hand: List<Card>,
    val handSizes: List<Int>,
    val discardPile: List<Card>,
    val stockSize: Int,
    val mortoStatus: List<MortoStatus>,
    val mortoSizes: List<Int>,
    val redThrees: List<List<Card>>,
    val tables: List<SideTable>,
    val redThreeLog: List<RedThreeLaid> = emptyList(),
    val turnsBegun: Int = mode.seatCount,
    val unsettledMortoSeats: List<Seat> = emptyList(),
    /** §14.4 perfil de regras da mesa (público: todos aceitaram as mesmas regras). JSON antigo: Clássica. */
    val rules: RuleSet = RuleSet.DEFAULT,
    val dealGuess: DealGuess? = null,
    val shuffleCount: Int = 1,
    val dealStyle: DealStyle = DealStyle.ONE_BY_ONE,
    val openingPending: List<Boolean> = List(mode.sideCount) { false },
    val openingMinCards: List<Int> = List(mode.sideCount) { 7 },
    val openingBurnedThisTurn: Boolean = false,
    val revealedHands: List<List<Card>> = emptyList(),
) {
    /** §3.5 o [seat] já teve o início da sua primeira vez nesta partida. */
    fun hasBegunFirstTurn(seat: Seat): Boolean = hasBegunFirstTurn(mode, firstSeat, turnsBegun, seat)

    /** §9 o lado [side] já pegou um morto (público, como em [RoundState.hasTakenMorto]). */
    fun hasTakenMorto(side: Side): Boolean = mortoStatus.any { (it as? MortoStatus.Taken)?.side == side }

    /** Topo do lixo (último elemento), ou `null` se vazio. */
    val discardTop: Card? get() = discardPile.lastOrNull()
}

/**
 * Projeção do estado para o jogador em [seat]: só a informação visível a ele na mesa.
 *
 * As listas são cópias defensivas (inclusive as aninhadas): quem recebe a vista não consegue
 * alterar o [RoundState] nem com cast para `MutableList`.
 */
fun RoundState.viewFor(seat: Seat, rules: RuleSet = RuleSet.DEFAULT): PlayerView = PlayerView(
    mode = mode,
    seat = seat,
    side = mode.sideOf(seat),
    currentSeat = currentSeat,
    firstSeat = firstSeat,
    phase = phase,
    result = result,
    hand = handOf(seat).toList(),
    handSizes = hands.map { it.size },
    discardPile = discardPile.toList(),
    stockSize = stock.size,
    mortoStatus = mortoStatus.toList(),
    mortoSizes = mortos.map { it.size },
    redThrees = redThrees.map { it.toList() },
    tables = tables.map { it.defensiveCopy() },
    redThreeLog = redThreeLog.toList(),
    turnsBegun = turnsBegun,
    unsettledMortoSeats = unsettledMortoSeats.toList(),
    rules = rules,
    dealGuess = dealGuess,
    shuffleCount = shuffleCount,
    dealStyle = dealStyle,
    openingPending = openingPending.toList(),
    openingMinCards = openingMinCards.toList(),
    openingBurnedThisTurn = openingBurnedThisTurn,
    revealedHands = revealedHandsFor(seat, rules),
)

/** §11.3 as mãos dos outros assentos, só depois da batida e com a regra ligada; vazia em qualquer outro caso. */
private fun RoundState.revealedHandsFor(viewer: Seat, rules: RuleSet): List<List<Card>> =
    if (rules.revealHandsOnGoOut && phase == Phase.FINISHED && result is RoundResult.GoOut) {
        mode.seats.map { if (it == viewer) emptyList() else handOf(it).toList() }
    } else {
        emptyList()
    }

/** Cópia de [SideTable] sem compartilhar nenhuma lista com o original. */
internal fun SideTable.defensiveCopy(): SideTable =
    copy(melds = melds.map { it.copy(meld = it.meld.copy(cards = it.meld.cards.toList())) })
