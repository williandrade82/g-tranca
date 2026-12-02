package com.gtranca.engine.model

import com.gtranca.engine.Action
import com.gtranca.engine.RuleSet
import kotlinx.serialization.Serializable

/**
 * §3.6 estado público do minijogo "distribuição certeira", antes da 1ª vez da partida. `null` quando
 * `RuleSet.dealGuessBonusEnabled` está desligado (o padrão também mantém legível o JSON salvo antes da regra existir).
 *
 * **Quem palpita** (§3.6): [dealerSeat] é o anterior (§4.2) a [RoundState.firstSeat]; [mortoDealerSeat] é o anterior
 * a [dealerSeat]. Em duplas (4 assentos) são três assentos distintos. Em individual (2 assentos), a dupla aplicação
 * do "anterior" alterna entre os dois únicos assentos: [dealerSeat] é o outro assento (não quem abre a partida) e
 * [mortoDealerSeat] volta a ser o próprio assento que abre a partida — os dois papéis ficam sempre em assentos
 * diferentes, assim como em duplas; ver [dealGuessSeats].
 *
 * @property hand palpite da mão (§3.1), ou `null` enquanto não resolvido.
 * @property morto palpite do morto (§3.2), ou `null` enquanto não resolvido (só existe depois do palpite da mão).
 */
@Serializable
data class DealGuess(
    val dealerSeat: Seat,
    val mortoDealerSeat: Seat,
    val hand: Guess? = null,
    val morto: Guess? = null,
)

/**
 * §3.6 um palpite resolvido: faixa `[start, end]` já normalizada (`start <= end`) numa barra de estágios, e se a
 * largura (`end - start`) acertou o alvo daquele papel (mão ou morto).
 */
@Serializable
data class Guess(val start: Int, val end: Int, val correct: Boolean) {
    init {
        require(start <= end) { "Palpite normalizado deve ter start <= end: $start..$end" }
    }

    /** §3.6 largura da faixa escolhida (fim − início). */
    val width: Int get() = end - start
}

/**
 * §3.6 assentos que palpitam (jogador 2 e jogador 3) a partir de [firstSeat]: o anterior a ele (§4.2) e o anterior
 * a esse. Em individual (2 assentos), aplicar "o anterior" duas vezes alterna entre os dois assentos: o primeiro
 * palpite (mão) cai no outro assento, e o segundo (morto) volta ao próprio [firstSeat] — os dois papéis ficam
 * sempre em assentos diferentes, assim como em duplas.
 */
fun dealGuessSeats(mode: GameMode, firstSeat: Seat): Pair<Seat, Seat> {
    mode.requireSeat(firstSeat)
    val dealerSeat = mode.previousSeat(firstSeat)
    return dealerSeat to mode.previousSeat(dealerSeat)
}

/**
 * §3.6 / §12.1 bônus do [side] pelos palpites certos (mão e/ou morto) que caíram nele: [points] por acerto (0, 1
 * ou 2 acertos). `this` nulo (regra desligada, ou partida salva antiga) sempre rende 0. Pura e sem depender do
 * motor (`RoundState`, interno): recebe só o [DealGuess] público ([PlayerView.dealGuess]), para a interface poder
 * refazer o mesmo cálculo que [com.gtranca.engine.scoreRound] já faz (ex.: o total ao vivo da barra de placar,
 * §17.11) sem reimplementar a regra. Delegada por `Scoring.scoreRound`, única dona do cálculo.
 */
fun DealGuess?.bonusFor(mode: GameMode, side: Side, points: Int): Int {
    if (this == null) return 0
    var bonus = 0
    if (hand?.correct == true && mode.sideOf(dealerSeat) == side) bonus += points
    if (morto?.correct == true && mode.sideOf(mortoDealerSeat) == side) bonus += points
    return bonus
}

/**
 * §3.6 quantas cartas foram queimadas (nunca chegam ao monte, somem da partida) por um erro pra mais no
 * palpite da mão: `0` enquanto os dois palpites não resolveram (ainda não distribuído de verdade, ver
 * [com.gtranca.engine.distributeAfterDealGuess]) e `0` com `this` nulo (regra desligada ou JSON antigo);
 * depois disso, fixo pelo resto da partida (a largura do palpite da mão nunca muda). Pura e sem depender do
 * motor: única dona da conta, usada tanto por [com.gtranca.engine.determinize] (o pool de cartas ocultas do
 * ISMCTS tem essa quantidade a menos) quanto por `sim/.../Simulator.burnedCardCount` (a invariante de total
 * de cartas da simulação).
 */
fun DealGuess?.burnedCount(mode: GameMode, rules: RuleSet): Int {
    val guess = this ?: return 0
    val hand = guess.hand ?: return 0
    if (guess.morto == null) return 0
    return maxOf(0, hand.width - dealGuessHandTarget(mode, rules))
}

/**
 * §3.6 faixa de números que a barra do palpite da mão oferece (ajuste de 14/11/2026): **35..55** em duplas,
 * **12..32** em individual — fixa, não depende mais do tamanho do baralho restante. O alvo de verdade
 * ([dealGuessHandTarget]) está sempre dentro dela (44 em duplas, 22 em individual).
 */
fun dealGuessHandRange(mode: GameMode): IntRange = if (mode == GameMode.DUPLAS) 35..55 else 12..32

/**
 * §3.6 alvo (largura certa) do palpite da mão: total de cartas distribuídas às mãos (§3.1) — `cardsPerHand`
 * vezes o número de assentos do [mode] (44 em duplas, 22 em individual, com os valores-padrão de [rules]).
 * Usado pelo motor ([com.gtranca.engine.RoundEngine]) e pelos robôs (`:ai`, §14.5) para saber se um palpite acertou.
 */
fun dealGuessHandTarget(mode: GameMode, rules: RuleSet): Int = rules.cardsPerHand * mode.seatCount

/**
 * §3.6 alvo (largura certa) do palpite do morto: total de cartas dos mortos (§3.2) — `cardsPerMorto` vezes
 * `mortoCount` (22 com os valores-padrão de [rules], em qualquer modo). Usado pelo motor e pelos robôs (§14.5).
 */
fun dealGuessMortoTarget(rules: RuleSet): Int = rules.cardsPerMorto * rules.mortoCount

/**
 * §3.6 faixa de números que a barra do palpite do morto oferece (ajuste de 14/11/2026): **12..32**, em
 * qualquer modo — fixa, não depende mais da largura escolhida no palpite da mão nem do baralho do perfil.
 * O alvo de verdade ([dealGuessMortoTarget]) está sempre dentro dela (22).
 */
fun dealGuessMortoRange(): IntRange = 12..32

/**
 * §3.6 (ajuste de toque único, 15/11/2026, pedido do usuário): o `start` fixo de todo [Action.GuessDealRange] do
 * minijogo de palpite, em qualquer papel ou modo — não é texto do `definition.md`, é só a constante de
 * implementação que fixa o "início" nesta mudança (a UI deixou de pedir dois toques, só um). O número escolhido
 * pelo jogador (dentro de [dealGuessHandRange] / [dealGuessMortoRange]) vira `end` somando esse fixo — ver
 * [dealGuessAction].
 */
const val DEAL_GUESS_FIXED_START: Int = 1

/**
 * §3.6 codifica o [number] escolhido pelo jogador (um único toque) como o [Action.GuessDealRange] de `start`
 * fixo ([DEAL_GUESS_FIXED_START]). Único jeito suportado de montar essa ação: `:ai` e a interface devem
 * chamar esta função, nunca construir [Action.GuessDealRange] à mão, para não errar o deslocamento de +1.
 */
fun dealGuessAction(number: Int): Action = Action.GuessDealRange(DEAL_GUESS_FIXED_START, DEAL_GUESS_FIXED_START + number)
