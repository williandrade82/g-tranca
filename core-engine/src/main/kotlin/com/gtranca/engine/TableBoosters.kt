package com.gtranca.engine

import kotlinx.serialization.Serializable

/**
 * §17.4 o que o **assento** tem de boosters na partida em andamento: os escolhidos (já debitados), as reações já usadas e a
 * partida a que isso vale. É do assento, não de quem senta nele.
 */
@Serializable
data class SeatBoosters(
    val boosters: List<String> = emptyList(),
    /** §17.8 reações já enviadas nesta partida. */
    val reactionsUsed: Int = 0,
    /**
     * §17.3 a partida (1, 2, ...) em que o seletor foi confirmado; 0 = nunca. A escolha vale dessa partida até o fim do jogo
     * (o seletor é só no início do jogo, ou ao ocupar um assento que ainda não escolheu).
     */
    val round: Int = 0,
    /**
     * §17.3 (11/12/2026) ids já debitados do inventário **nesta partida**, mesmo que não estejam mais em [boosters]
     * agora (tirou e pode recolocar de graça). Só cresce (união); default vazio = compatível com jogo salvo antigo.
     */
    val everUsed: Set<String> = emptySet(),
) {
    val reactionsLeft: Int get() = if (BoosterCatalog.REACTIONS in boosters) Reactions.remaining(reactionsUsed) else 0

    /** §17.3 o assento já escolheu os boosters que valem na partida [roundNumber] (nela ou numa partida anterior do jogo). */
    fun confirmedFor(roundNumber: Int): Boolean = round != 0 && round <= roundNumber
}

/**
 * §17.4 os boosters de cada assento da mesa na partida em andamento. Fica **na mesa**: é o que o jogo salvo ("Continuar") e o
 * anfitrião guardam por assento, para que quem entrar depois num assento siga com os boosters que ele realmente tem e com os
 * usos de reação que sobraram, sem descontar do inventário. Imutável.
 */
@Serializable
data class TableBoosters(val bySeat: Map<Int, SeatBoosters> = emptyMap()) {
    fun of(seat: Int): SeatBoosters = bySeat[seat] ?: SeatBoosters()

    /** O estado do [seat] **na partida [roundNumber]**: a escolha do início do jogo, se já feita (senão, vazio). */
    fun forRound(seat: Int, roundNumber: Int): SeatBoosters = of(seat).takeIf { it.confirmedFor(roundNumber) } ?: SeatBoosters()

    /** §17.3 o ocupante do [seat] confirmou o seletor da partida [round]: valem [boosters] (já debitados) e os usos de reação recomeçam. */
    fun confirm(seat: Int, boosters: List<String>, round: Int): TableBoosters {
        val applied = boosters.distinct().take(Loadout.MAX)
        return copy(bySeat = bySeat + (seat to SeatBoosters(applied, 0, round, everUsed = applied.toSet())))
    }

    /**
     * §17.3 (11/12/2026) o [seat] alterou os boosters **no meio do jogo** (depois da 1ª confirmação, pela ficha
     * "Seus boosters"): troca só [boosters]; nunca reinicia `round` nem `reactionsUsed` (tirar e repor o b3 não
     * pode resetar as reações já usadas) e nunca esquece um id já pago (`everUsed` só cresce).
     */
    fun update(seat: Int, boosters: List<String>): TableBoosters {
        val current = of(seat)
        val applied = boosters.distinct().take(Loadout.MAX)
        return copy(bySeat = bySeat + (seat to current.copy(boosters = applied, everUsed = current.everUsed + applied)))
    }

    /** §17.8 o [seat] enviou uma reação (na partida [round], se informada); `null` se não pode (sem o b3, sem usos ou outra partida). */
    fun useReaction(seat: Int, round: Int? = null): TableBoosters? {
        val current = of(seat)
        if (round != null && !current.confirmedFor(round)) return null
        if (!Reactions.canUse(current.boosters, current.reactionsUsed)) return null
        return copy(bySeat = bySeat + (seat to current.copy(reactionsUsed = current.reactionsUsed + 1)))
    }

    /** Põe o estado já pronto de um assento (ex.: o recebido do anfitrião). */
    fun with(seat: Int, state: SeatBoosters): TableBoosters = copy(bySeat = bySeat + (seat to state))

    /** §17.3, §17.8 começa uma partida nova: os boosters continuam (valem o jogo todo); só os usos de reação recomeçam. */
    fun newRound(): TableBoosters = copy(bySeat = bySeat.mapValues { (_, s) -> s.copy(reactionsUsed = 0) })

    companion object {
        /** Mesa em que só o [seat] tem boosters, já confirmados na partida [round] (jogo contra robôs). */
        fun single(seat: Int, boosters: List<String>, round: Int = 1): TableBoosters = TableBoosters().confirm(seat, boosters, round)
    }
}
