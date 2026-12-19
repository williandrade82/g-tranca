package com.gtranca.ui.game

import com.gtranca.engine.PublicEvent
import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.RuleSet
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.DealGuess
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.RoundResult
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.Side
import com.gtranca.engine.model.bonusFor
import com.gtranca.engine.model.dealGuessSeats
import com.gtranca.game.GameSnapshot
import com.gtranca.game.RedThreeNotice
import com.gtranca.game.SeatRole
import com.gtranca.game.cardClass

/** Borda da mesa por onde uma leva da distribuição inicial entra, vinda de fora da tela (telas.md 3.8.1). */
enum class TableEdge { TOP, LEFT, RIGHT, BOTTOM }

/** Ponto lógico da mesa de onde sai ou aonde chega uma carta animada; a tela sabe onde cada um está. */
sealed interface AnimAnchor {
    data object Stock : AnimAnchor
    data object DiscardPile : AnimAnchor
    data class Morto(val index: Int) : AnimAnchor

    /**
     * Origem da distribuição inicial da partida (telas.md 3.8.1): fora da mesa, pela borda [edge] — o lado de quem
     * distribui aquela leva (mão ou morto), nunca o monte (`Stock`). A tela calcula o ponto geométrico a partir dos
     * limites da mesa ([TableBounds]); não corresponde a nenhum elemento já desenhado.
     */
    data class DealEntry(val edge: TableEdge) : AnimAnchor

    /** Limites visíveis da mesa (coordenadas da tela): referência para calcular o ponto de entrada de [DealEntry]. */
    data object TableBounds : AnimAnchor

    /** Outro assento (mão representada por cartas viradas). */
    data class SeatHand(val seat: Int) : AnimAnchor

    /** A pílula de outro assento (de onde sai a reação, §17.8). */
    data class SeatPill(val seat: Int) : AnimAnchor

    /** A mão do humano. */
    data object OwnHand : AnimAnchor

    /** Um conjunto na mesa do lado (§6.4); se ainda não estiver na tela, cai na área do lado. */
    data class Meld(val side: Int, val meldId: Int) : AnimAnchor

    /** Área de jogos do lado (alvo de reserva). */
    data class SideArea(val side: Int) : AnimAnchor

    /** Conjunto vazio ("Novo jogo") do lado, 16/11/2026: alvo de arrastar a seleção até a mesa para baixar. */
    data class NewMeldSlot(val side: Int) : AnimAnchor

    /** Área de 3 vermelhos do lado (§6.5). */
    data class RedThrees(val side: Int) : AnimAnchor

    // Posição exata de uma carta na tela (a tela resolve pelo [CardFlight.card]; sem ela, cai na âncora geral).
    /** Uma carta da mão do humano. */
    data class HandCard(val card: Card) : AnimAnchor

    /** Uma carta de um conjunto do lado. */
    data class MeldCard(val side: Int, val meldId: Int, val card: Card) : AnimAnchor

    /** Uma carta do lixo. */
    data class DiscardCard(val card: Card) : AnimAnchor

    /** Um 3 vermelho na área de 3 vermelhos do lado. */
    data class RedThreeCard(val side: Int, val card: Card) : AnimAnchor
}

/**
 * Uma carta voando de [from] a [to]. [card] `null` = carta virada (informação oculta: compra e reposição de outro
 * assento). [delayMillis] escalona várias cartas do mesmo movimento.
 */
data class CardFlight(
    val id: Long,
    val from: AnimAnchor,
    val to: AnimAnchor,
    val card: Card?,
    val delayMillis: Long = 0,
    /** Outras cartas da mão do humano que só aparecem quando este voo pousa (as do morto que não ganharam voo, §9). */
    val also: List<Card> = emptyList(),
    /** Última jogada da partida (a batida): voo em câmera lenta com a carta que cresce (docs/telas.md 3.9). */
    val finale: Boolean = false,
    /** Cartas que a contagem da mão do destino só deve incluir quando este voo pousar (o morto inteiro, no último voo). */
    val holds: Int = 0,
    /**
     * telas-app.md R13 (achado do usuário, 16/12/2026): posição absoluta (0-based) da jogada da vez
     * ([GameSnapshot.turnEvents]) a que este voo pertence, para o registro da pílula/diálogo revelar jogada a jogada
     * — não a vez inteira de uma vez só, que era o problema (`turnRevealCursor`). `null` para voos fora dessa
     * contagem: distribuição inicial ([TableAnimations.deal]) e qualquer outro que não venha de [derive] nem de
     * [redThreeSwap].
     */
    val turnEventIndex: Int? = null,
) {
    /** Quantas vezes o voo dura o normal. */
    val durationFactor: Float get() = if (finale) GoOutDrama.SLOWDOWN else 1f
}

/** §7 um conjunto virou canastra (limpa ou suja) neste instante: destaque curto. */
data class CanastaFlash(val id: Long, val side: Int, val meldId: Int, val clean: Boolean)

/**
 * §3.8.1/§3.8.2 (15/11/2026, pedido do usuário) qual verso (se algum) cobre as cartas da própria mão na mesa:
 * [GUESSING] enquanto o palpite da distribuição certeira (§3.6) ainda não resolveu os dois (mão e morto,
 * `GameUiState.isDealGuessing`) — achado do usuário em 19/11/2026: com a regra ligada a mão do motor já está
 * completa desde o início (o palpite não muda cartas), mas só o monte ficava escondido nessa fase
 * (`TableScreen.kt`, `state.isDealGuessing`); a própria mão aparecia cheia, reta, sem nenhuma animação, antes mesmo
 * do "Prepare-se!" e da distribuição de verdade começarem — não fazia sentido a distribuição "acontecer" depois já
 * com as cartas todas na mão. [DEALING] enquanto a distribuição inicial ainda está em andamento
 * (`GameUiState.dealPending`, "não é uma jogada nem precisa ser sincronizado pela rede: é só apresentação local" —
 * vira sozinho, sem toque, quando a distribuição termina); [HIDDEN] é o "Esconder cartas" do multijogador local
 * (`GameUiState.handHidden`, um toque do jogador). [GUESSING] e [DEALING] nunca coincidem na prática (o palpite
 * termina antes de `dealPending` ligar), mas [GUESSING] tem prioridade se algum dia coincidirem (ainda é cedo
 * demais pra mostrar qualquer coisa); [DEALING] continua com prioridade sobre [HIDDEN]. Pura (sem Compose),
 * testável na JVM — `CardFlow`, `TableScreen.kt`, só lê o resultado.
 */
internal enum class OwnHandCover { NONE, DEALING, GUESSING, HIDDEN }

/** Ver [OwnHandCover]. */
internal fun ownHandCover(dealPending: Boolean, handHidden: Boolean, dealGuessing: Boolean = false): OwnHandCover = when {
    dealGuessing -> OwnHandCover.GUESSING
    dealPending -> OwnHandCover.DEALING
    handHidden -> OwnHandCover.HIDDEN
    else -> OwnHandCover.NONE
}

/**
 * §3.6 (15/11/2026, pedido do usuário) selos PERMANENTES do resultado do palpite da distribuição certeira, por
 * assento, até o fim da PARTIDA — ao contrário da pílula/reação transitória (`dealGuessPills`, `GameViewModel`'s
 * `ownGuessReaction`/`partnerGuessReaction`, que somem sozinhas em segundos), [dealGuess] (`PlayerView.dealGuess`,
 * parte do `RoundState`) só muda de novo na partida seguinte — nenhum estado novo precisa ser guardado na UI, só
 * ler direto o que o motor já manda.
 *
 * Um mesmo [seat] pode, em tese, acumular um selo pela mão (`dealGuess.dealerSeat`) e outro pelo morto
 * (`dealGuess.mortoDealerSeat`); na prática [dealGuessSeats] garante que os dois papéis caem sempre em assentos
 * diferentes (duplas ou individual), então nunca os dois juntos — a lista aceita até dois mesmo assim, sem custo
 * extra, caso essa garantia um dia mude. Cada etapa só entra na lista depois de resolvida (`hand`/`morto`
 * não-nulos); `null` (regra desligada) ou etapa ainda não resolvida: nenhum selo para ela.
 */
internal fun dealGuessBadges(dealGuess: DealGuess?, seat: Seat): List<Pair<DealGuessStage, Boolean>> {
    if (dealGuess == null) return emptyList()
    val badges = mutableListOf<Pair<DealGuessStage, Boolean>>()
    if (dealGuess.dealerSeat == seat) dealGuess.hand?.let { badges += DealGuessStage.HAND to it.correct }
    if (dealGuess.mortoDealerSeat == seat) dealGuess.morto?.let { badges += DealGuessStage.MORTO to it.correct }
    return badges
}

/**
 * §17.11 / §3.6 total ao vivo da barra de placar (booster "placar", `TableScoreBar`/`SideArea`) do [side]:
 * [tableTotal] ([com.gtranca.engine.tablePoints], o que já está na mesa) mais o bônus da distribuição certeira
 * já resolvido ([DealGuess.bonusFor]). O bônus conta desde o início da partida (antes de qualquer carta baixada,
 * §3.6 resolve antes da 1ª vez) e não depende de nenhuma animação de carta — some sempre, sem esperar nada
 * "pousar" na mesa. Zero se [dealGuess] for `null` (regra desligada, ou partida salva antiga) ou nenhum dos dois
 * palpites certos tiver caído neste lado.
 */
internal fun liveSideTotal(tableTotal: Int, dealGuess: DealGuess?, mode: GameMode, side: Side, rules: RuleSet): Int =
    tableTotal + dealGuess.bonusFor(mode, side, rules.dealGuessBonusPoints)

/**
 * Deriva as animações da mesa das diferenças entre dois snapshots e dos eventos públicos ([GameSnapshot.turnEvents]).
 * Nada de estado oculto: de outros assentos só cartas viradas ou cartas já públicas (descarte, lixo, conjuntos,
 * 3 vermelho). Puro (sem Android), testável na JVM.
 */
object TableAnimations {

    /** Espaço entre cartas do mesmo movimento (e entre as de um mesmo lote da distribuição). */
    const val STAGGER_MILLIS: Long = 70

    /** Tamanho do lote da distribuição no estilo [DealStyle.GROUPS_OF_THREE] (a última mão do jogador fecha menor). */
    const val DEAL_GROUP_SIZE: Int = 3

    /** Máximo de cartas animadas num movimento (o lixo pode ter muitas; as demais chegam sem voo). */
    const val MAX_CARDS_PER_MOVE: Int = 5

    private fun holder(seat: Seat, viewer: Seat): AnimAnchor =
        if (seat == viewer) AnimAnchor.OwnHand else AnimAnchor.SeatHand(seat.index)

    /** Folga entre as cartas que vão ao jogo e as do lixo que voam para a mão (pegar o lixo, §5.1). */
    const val MELD_LANDING_MILLIS = 250L

    /** Atraso do voo do morto: depois das cartas da jogada que o liberou. */
    const val MORTO_DELAY_MILLIS = 300L

    /** Duração de um voo quando quem chama não informa (a do jogo: GameViewModel.DEFAULT_ANIMATION_MILLIS). */
    const val DEFAULT_FLIGHT_MILLIS = 450L

    /**
     * Dois jeitos de animar a distribuição, espelhando o estilo real sorteado pelo motor (§3.1/§3.2,
     * `com.gtranca.engine.model.DealStyle`, `docs/telas-app.md` 3.8.1/3.8.2): `GROUPS_OF_THREE` para
     * `THREE_BY_THREE`, `WAVES` para `ONE_BY_ONE` (mapeamento em `GameViewModel`).
     */
    enum class DealStyle {
        /** Rodízio em lotes de [DEAL_GROUP_SIZE]: [DEAL_GROUP_SIZE] cartas para o 1º lugar, depois o 2º, o 3º... até
         * esvaziar todos (volta ao 1º lugar para o lote seguinte); o lote seguinte começa na metade do caminho do atual. */
        GROUPS_OF_THREE,

        /** Rodízio carta a carta: uma carta de cada lugar a cada leva (todos os lugares ainda com cartas, até 4 numa
         * mesa de duplas), voando juntas; a leva seguinte começa na metade do caminho da atual. */
        WAVES
    }

    /** Um "lugar" para onde a distribuição voa: um assento ou um morto, com quantas cartas ele recebe no total. */
    private class DealPlace(val anchor: AnimAnchor, val count: Int, val cardAt: (Int) -> Card?)

    /** Rodízio em lotes de [chunk] entre [places]: todo o lote do 1º lugar, depois o do 2º... até esvaziar todos. */
    private fun dealGroupsOf(places: List<DealPlace>, chunk: Int): List<List<Pair<AnimAnchor, Card?>>> {
        val remaining = IntArray(places.size) { places[it].count }
        val delivered = IntArray(places.size)
        val groups = mutableListOf<List<Pair<AnimAnchor, Card?>>>()
        while (remaining.any { it > 0 }) {
            places.forEachIndexed { p, place ->
                val take = minOf(chunk, remaining[p])
                if (take > 0) {
                    groups += (delivered[p] until delivered[p] + take).map { place.anchor to place.cardAt(it) }
                    delivered[p] += take
                    remaining[p] -= take
                }
            }
        }
        return groups
    }

    /** Rodízio carta a carta: cada leva é uma carta de cada lugar que ainda tiver, todas no mesmo lote. */
    private fun dealWaves(places: List<DealPlace>): List<List<Pair<AnimAnchor, Card?>>> {
        val rounds = places.maxOfOrNull { it.count } ?: 0
        return (0 until rounds).map { i -> places.filter { i < it.count }.map { it.anchor to it.cardAt(i) } }
    }

    private fun dealGroups(places: List<DealPlace>, style: DealStyle): List<List<Pair<AnimAnchor, Card?>>> = when (style) {
        DealStyle.GROUPS_OF_THREE -> dealGroupsOf(places, DEAL_GROUP_SIZE)
        DealStyle.WAVES -> dealWaves(places)
    }

    /**
     * Pior caso do tempo da distribuição entre os dois estilos em avaliação ([DealStyle]), para quem precisa de um
     * tempo de espera antes dela (multijogador, local ou online).
     */
    fun worstCaseDealMillis(seats: Int, handSize: Int, mortoCount: Int, mortoSize: Int, durationMillis: Long): Long {
        fun groupMillis(size: Int) = STAGGER_MILLIS * (size - 1) + durationMillis
        fun ceilDiv(a: Int, b: Int) = (a + b - 1) / b
        val groupsOfThree = (seats * ceilDiv(handSize, DEAL_GROUP_SIZE) + mortoCount * ceilDiv(mortoSize, DEAL_GROUP_SIZE)) * groupMillis(DEAL_GROUP_SIZE)
        val waves = handSize.toLong() * groupMillis(seats) + mortoSize.toLong() * groupMillis(mortoCount)
        // Mãos e (monte + mortos) correm em paralelo (R12, 25/11/2026); a soma continua sendo um teto seguro e
        // cobre o voo do monte.
        return maxOf(groupsOfThree, waves) + groupMillis(STOCK_DEAL_FLIGHTS)
    }

    /**
     * Distribuição do início da partida: primeiro os assentos (em ordem a partir de quem começa), depois os mortos,
     * sempre em **lotes** que voam juntos; o próximo lote começa quando o atual chega à metade do caminho (não
     * espera ele pousar — mais ágil sem perder a leitura de "lote por lote"), no estilo [style] — `GameViewModel`
     * sempre passa o estilo real da partida (§3.1/§3.2); o padrão sorteado aqui só vale para quem chama sem
     * informar, como os testes. As cartas do humano
     * voam abertas ([ownCards]: a mão visível); as dos outros assentos e dos mortos, viradas (informação oculta).
     */
    fun deal(
        snapshot: GameSnapshot,
        ownCards: List<Card>,
        nextId: () -> Long,
        durationMillis: Long = DEFAULT_FLIGHT_MILLIS,
        style: DealStyle = DealStyle.entries.random(),
    ): List<CardFlight> {
        val view = snapshot.view
        val viewer = snapshot.viewerSeat
        val order = view.mode.seatsInPlayOrder(view.firstSeat)
        val seatPlaces = order.map { seat ->
            val count = if (seat == viewer) ownCards.size else view.handSizes[seat.index]
            DealPlace(holder(seat, viewer), count) { i -> if (seat == viewer) ownCards[i] else null }
        }
        val mortoPlaces = view.mortoSizes.indices.map { m -> DealPlace(AnimAnchor.Morto(m), view.mortoSizes[m]) { null } }

        // As cartas entram de fora da mesa, pelo lado de quem distribui aquela leva (telas.md 3.8.1): a mão vem do
        // dealerSeat, cada morto do mortoDealerSeat (os dois mortos pelo mesmo lado) — nunca do monte.
        val (dealerSeat, mortoDealerSeat) = dealGuessSeats(view.mode, view.firstSeat)
        val seatEntry = AnimAnchor.DealEntry(dealEntryEdge(SeatRole.of(view.mode, dealerSeat, viewer)))
        val mortoEntry = AnimAnchor.DealEntry(dealEntryEdge(SeatRole.of(view.mode, mortoDealerSeat, viewer)))

        val flights = mutableListOf<CardFlight>()
        // telas-app.md 3.8.1 R12 (25/11/2026): duas frentes em paralelo, cada uma com o seu cursor — as mãos, e o
        // monte seguido dos mortos (do canto de quem distribui o morto). Cada carta para outro assento segura 1 na
        // contagem da pílula ([CardFlight.holds]) até pousar: a pílula começa vazia e cresce.
        fun emit(groups: List<List<Pair<AnimAnchor, Card?>>>, entry: AnimAnchor, start: Long): Long {
            var cursor = start
            groups.forEach { group ->
                group.forEachIndexed { i, (target, card) ->
                    val holds = if (target is AnimAnchor.SeatHand) 1 else 0
                    flights += CardFlight(nextId(), entry, target, card, cursor + STAGGER_MILLIS * i, holds = holds)
                }
                // O próximo lote já começa na metade do caminho do atual (não espera ele pousar): mais ágil sem perder
                // a leitura de "lote por lote", para os dois estilos, assentos e mortos.
                cursor += STAGGER_MILLIS * (group.size - 1) + durationMillis / 2
            }
            return cursor
        }
        emit(dealGroups(seatPlaces, style), seatEntry, 0L)
        val mortoStart = stockFlights(view.stockSize).let { shares ->
            shares.forEachIndexed { i, share ->
                flights += CardFlight(nextId(), mortoEntry, AnimAnchor.Stock, null, STAGGER_MILLIS * i, holds = share)
            }
            if (shares.isEmpty()) 0L else STAGGER_MILLIS * (shares.size - 1) + durationMillis / 2
        }
        emit(dealGroups(mortoPlaces, style), mortoEntry, mortoStart)
        return flights
    }

    /** Quantas cartas representativas voam até o monte na distribuição (telas-app.md 3.8.1 R12). */
    const val STOCK_DEAL_FLIGHTS: Int = 6

    /** Parte do monte que cada voo representativo soma ao pousar (a soma é [stockSize]). */
    internal fun stockFlights(stockSize: Int): List<Int> {
        val n = minOf(stockSize, STOCK_DEAL_FLIGHTS)
        return (0 until n).map { i -> stockSize / n + if (i < stockSize % n) 1 else 0 }
    }

    /** Borda da tela por onde entra a leva de quem distribui, do ponto de vista de quem vê a tela (telas.md 3.8.1):
     * parceiro ou único adversário = de cima; adversário à esquerda = da esquerda; à direita = da direita; o
     * próprio jogador (ele sorteado para distribuir) = de baixo, perto de onde fica a própria mão. */
    private fun dealEntryEdge(role: SeatRole): TableEdge = when (role) {
        SeatRole.PARTNER, SeatRole.OPPONENT -> TableEdge.TOP
        SeatRole.LEFT_OPPONENT -> TableEdge.LEFT
        SeatRole.RIGHT_OPPONENT -> TableEdge.RIGHT
        SeatRole.YOU -> TableEdge.BOTTOM
    }

    /** Eventos novos de cada assento entre [old] e [new], na mesma partida. */
    fun newEvents(old: GameSnapshot, new: GameSnapshot): List<PublicEvent> {
        if (old.roundNumber != new.roundNumber || old === new) return emptyList()
        return new.turnEvents.indices.flatMap { seat ->
            val before = old.turnEvents.getOrElse(seat) { emptyList() }
            val after = new.turnEvents[seat]
            when {
                after == before -> emptyList()
                after.size >= before.size && after.take(before.size) == before -> after.drop(before.size)
                else -> after // vez nova do assento: a lista recomeçou
            }
        }
    }

    /**
     * Voos e destaques de canastra de [old] para [new]. [hiddenFromView] são cartas da mão do humano ainda ocultas
     * (encenação de 3 vermelho): a compra que as trouxe voa virada.
     */
    fun derive(
        old: GameSnapshot,
        new: GameSnapshot,
        hiddenFromView: Set<Card>,
        /** A partida terminou com estas ações: os voos da última jogada viram a dramatização da batida. */
        goOut: Boolean = false,
        /** Duração de um voo (sem escala): os voos de cada evento começam quando os do anterior pousam (telas.md 3.8.1 R1). */
        durationMillis: Long = DEFAULT_FLIGHT_MILLIS,
        nextId: () -> Long,
    ): Pair<List<CardFlight>, List<CanastaFlash>> {
        val events = newEvents(old, new)
        if (events.isEmpty()) return emptyList<CardFlight>() to emptyList()
        val viewer = new.viewerSeat
        val mode = new.view.mode
        val flights = mutableListOf<CardFlight>()
        val gained = (new.view.hand.toSet() - old.view.hand.toSet()) - hiddenFromView
        // §6.5 3 vermelhos baixados nestas ações (públicos: estão no registro). Se a compra trouxe um 3 vermelho, a carta
        // que chega do monte é ele, aberto; a reposição chega depois, na encenação da troca (redThreeSwap). Assim a
        // compra não aparece duas vezes (antes: uma carta virada aqui e a reposição de novo na troca).
        val laidNow = new.view.redThreeLog.drop(old.view.redThreeLog.size).filter { !it.atTurnStart }

        val eventStarts = mutableListOf<Int>()
        // R13 (achado do usuário, 16/12/2026): posição absoluta de cada jogada em `new.turnEvents[seat]` (mesma
        // conta de `newEvents`: continua a vez de `old` se `new` só acrescentou no fim; senão a vez recomeçou do 0).
        // Guardada por posição em `events` ([turnIndexByEventPos]) para marcar também o voo do morto que a segue.
        val turnIndexCursor = mutableMapOf<Int, Int>()
        val turnIndexByEventPos = IntArray(events.size)
        events.forEachIndexed { e, event ->
            eventStarts += flights.size
            val from = holder(event.seat, viewer)
            val side = mode.sideOf(event.seat).index
            val seatIdx = event.seat.index
            val turnIdx = turnIndexCursor.getOrPut(seatIdx) {
                val beforeList = old.turnEvents.getOrElse(seatIdx) { emptyList() }
                val afterList = new.turnEvents.getOrElse(seatIdx) { emptyList() }
                if (afterList.size >= beforeList.size && afterList.take(beforeList.size) == beforeList) beforeList.size else 0
            }
            turnIndexCursor[seatIdx] = turnIdx + 1
            turnIndexByEventPos[e] = turnIdx
            val flightsBefore = flights.size
            when (val action = event.action) {
                Action.DrawFromStock -> {
                    // §10.1 se um morto virou monte agora, a carta sai dele.
                    val becameStock = new.view.mortoStatus.indices.firstOrNull { i ->
                        new.view.mortoStatus[i] == MortoStatus.BecameStock && old.view.mortoStatus.getOrNull(i) != MortoStatus.BecameStock
                    }
                    val source = becameStock?.let { AnimAnchor.Morto(it) } ?: AnimAnchor.Stock
                    val drawnRedThree = laidNow.firstOrNull { it.seat == event.seat }?.card
                    val card = drawnRedThree ?: if (event.seat == viewer) gained.singleOrNull() else null
                    flights += CardFlight(nextId(), source, from, card)
                }
                Action.DeclineDraw -> Unit
                is Action.Discard -> flights += CardFlight(nextId(), from, AnimAnchor.DiscardPile, action.card)
                is Action.TakeDiscardPile -> {
                    val target = when (val plan = action.plan) {
                        is DiscardPlan.AddToMeld -> AnimAnchor.Meld(side, plan.meldId.value)
                        is DiscardPlan.NewMeld -> meldFor(old, new, side, plan.handCards)
                    }
                    val handCards = when (val plan = action.plan) {
                        is DiscardPlan.AddToMeld -> plan.handCards
                        is DiscardPlan.NewMeld -> plan.handCards
                    }
                    // §5.1 o topo vai do lixo ao conjunto (o do evento; sem ele, derivado do conjunto) e as cartas da mão do
                    // plano vão junto da mão até lá. Só depois o resto do lixo voa para a mão.
                    val top = event.takenTop ?: takenTop(old, new, target, handCards)
                    top?.let { flights += CardFlight(nextId(), AnimAnchor.DiscardPile, target, it) }
                    val toMeld = handCards.take(MAX_CARDS_PER_MOVE)
                    toMeld.forEachIndexed { i, card ->
                        flights += CardFlight(nextId(), from, target, card, STAGGER_MILLIS * (i + 1))
                    }
                    val afterMeld = STAGGER_MILLIS * (toMeld.size + 1) + MELD_LANDING_MILLIS
                    event.takenFromDiscard.takeLast(MAX_CARDS_PER_MOVE).forEachIndexed { i, card ->
                        flights += CardFlight(nextId(), AnimAnchor.DiscardPile, from, card, afterMeld + STAGGER_MILLIS * i)
                    }
                }
                is Action.CreateMeld -> {
                    val target = meldFor(old, new, side, action.cards)
                    action.cards.take(MAX_CARDS_PER_MOVE).forEachIndexed { i, card ->
                        flights += CardFlight(nextId(), from, target, card, STAGGER_MILLIS * i)
                    }
                }
                is Action.AddToMeld -> action.cards.take(MAX_CARDS_PER_MOVE).forEachIndexed { i, card ->
                    flights += CardFlight(nextId(), from, AnimAnchor.Meld(side, action.meldId.value), card, STAGGER_MILLIS * i)
                }
                // §3.6 o palpite nunca aparece em `turnEvents` (GameController.recordEvent o descarta): sem voo.
                is Action.GuessDealRange -> Unit
                // §6.7 "queimar a jogada": desfaz baixas e devolve cartas do lixo sem animação própria (o novo
                // estado só aparece quando a jogada pousar); revisar com produto se merece um voo dedicado.
                Action.BurnOpeningAttempt -> Unit
            }
            for (i in flightsBefore until flights.size) flights[i] = flights[i].copy(turnEventIndex = turnIdx)
        }
        // Batida: as cartas que saem da mão na última ação voam em câmera lenta e crescendo (docs/telas.md 3.9).
        val goOutSeat = (new.view.result as? RoundResult.GoOut)?.seat
        val last = events.indexOfLast { it.seat == goOutSeat }
        if (goOut && goOutSeat != null && last >= 0) {
            // A última ação é a do assento que bateu (os eventos vêm agrupados por assento, não por tempo).
            val hand = holder(goOutSeat, viewer)
            val end = eventStarts.getOrElse(last + 1) { flights.size }
            for (i in eventStarts[last] until end) {
                val f = flights[i]
                if (f.from == hand) flights[i] = f.copy(finale = true, delayMillis = (f.delayMillis * GoOutDrama.SLOWDOWN).toLong())
            }
        }
        // §9 morto pego agora: as cartas voam viradas da pilha do morto até quem o pegou. Entram logo depois do evento
        // que esvaziou a mão (morto direto, §9.2, ou indireto pelo descarte, §9.3), antes dos eventos seguintes (telas.md R3, R4).
        val mortoGroups = mutableMapOf<Int, List<CardFlight>>() // índice do evento -> voos do morto (atrasos locais)
        new.view.mortoStatus.forEachIndexed { i, status ->
            val taken = status as? MortoStatus.Taken ?: return@forEachIndexed
            if (old.view.mortoStatus.getOrNull(i) != MortoStatus.Available) return@forEachIndexed
            val seat = taken.seat ?: events.lastOrNull { mode.sideOf(it.seat) == taken.side }?.seat ?: return@forEachIndexed
            val emptiedAt = emptyingEvent(old, events, seat) ?: return@forEachIndexed
            val count = old.view.mortoSizes.getOrElse(i) { 0 }.coerceAtMost(MAX_CARDS_PER_MOVE)
            // Para o humano as cartas voam abertas e ficam fora da mão até pousar (as que passam do limite de voos
            // aparecem junto com o último); dos outros assentos, viradas.
            val flown = flights.mapNotNull { it.card }.toSet()
            val own = if (seat == viewer) new.view.hand.filter { it in gained && it !in flown } else emptyList()
            mortoGroups[emptiedAt] = mortoGroups[emptiedAt].orEmpty() + List(count) { k ->
                CardFlight(
                    nextId(), AnimAnchor.Morto(i), holder(seat, viewer), own.getOrNull(k), STAGGER_MILLIS * k,
                    also = if (k == count - 1) own.drop(count) else emptyList(),
                    holds = if (k == count - 1) old.view.mortoSizes.getOrElse(i) { 0 } else 0,
                    // Mesma jogada que esvaziou a mão (R13): o registro espera o morto pousar junto, não só a jogada.
                    turnEventIndex = turnIndexByEventPos.getOrNull(emptiedAt),
                )
            }
        }
        // Encadeia os eventos: cada um começa quando o anterior (com o morto que ele pegou) terminou de pousar (R1, R2).
        val ordered = mutableListOf<CardFlight>()
        var cursor = 0L
        events.indices.forEach { e ->
            val end = if (e + 1 < eventStarts.size) eventStarts[e + 1] else flights.size
            val own = flights.subList(eventStarts[e], end).map { it.copy(delayMillis = it.delayMillis + cursor) }
            ordered += own
            var groupEnd = own.maxOfOrNull { it.delayMillis + (durationMillis * it.durationFactor).toLong() } ?: cursor
            mortoGroups[e]?.let { group ->
                val start = (own.maxOfOrNull { it.delayMillis } ?: cursor) + MORTO_DELAY_MILLIS
                val shifted = group.map { it.copy(delayMillis = it.delayMillis + start) }
                ordered += shifted
                groupEnd = maxOf(groupEnd, shifted.maxOf { it.delayMillis + (durationMillis * it.durationFactor).toLong() })
            }
            cursor = groupEnd
        }
        return ordered to canastaFlashes(old, new, nextId)
    }

    /**
     * Índice (em [events]) do evento de [seat] que deixou a mão dele vazia, contando a partir do tamanho de [old]
     * (pública: tamanhos de mão); `null` se ele não aparece nos eventos. Sem zerar na conta (ex.: reposições), vale o último.
     */
    private fun emptyingEvent(old: GameSnapshot, events: List<PublicEvent>, seat: Seat): Int? {
        var size = old.view.handSizes.getOrElse(seat.index) { 0 }
        var last: Int? = null
        events.forEachIndexed { index, event ->
            if (event.seat != seat) return@forEachIndexed
            last = index
            size += when (val action = event.action) {
                Action.DrawFromStock -> 1
                Action.DeclineDraw -> 0
                is Action.Discard -> -1
                is Action.CreateMeld -> -action.cards.size
                is Action.AddToMeld -> -action.cards.size
                is Action.TakeDiscardPile -> {
                    val handCards = when (val plan = action.plan) {
                        is DiscardPlan.AddToMeld -> plan.handCards
                        is DiscardPlan.NewMeld -> plan.handCards
                    }
                    event.takenFromDiscard.size - handCards.size
                }
                // §3.6 nunca aparece aqui (filtrado em `GameController.recordEvent`).
                is Action.GuessDealRange -> 0
                // §6.7 "queimar a jogada" nunca esvazia a mão (só a enche de volta): delta neutro.
                Action.BurnOpeningAttempt -> 0
            }
            if (size <= 0) return index
        }
        return last
    }

    /**
     * Topo do lixo levado ao conjunto [target] (§5.1): as cartas que entraram no conjunto, menos as da mão do plano
     * (por valor e naipe). `null` se não der para identificar uma só.
     */
    private fun takenTop(old: GameSnapshot, new: GameSnapshot, target: AnimAnchor, handCards: List<Card>): Card? {
        val meld = target as? AnimAnchor.Meld ?: return null
        val before = old.view.tables[meld.side].melds.firstOrNull { it.id.value == meld.meldId }?.meld?.cards.orEmpty()
        val after = new.view.tables[meld.side].melds.firstOrNull { it.id.value == meld.meldId }?.meld?.cards ?: return null
        val added = after.filter { it !in before }.toMutableList()
        for (card in handCards) added.firstOrNull { it.cardClass == card.cardClass }?.let { added.remove(it) }
        return added.singleOrNull()
    }

    /** Conjunto novo do lado que contém as cartas (por valor e naipe); se não achar, a área do lado. */
    private fun meldFor(old: GameSnapshot, new: GameSnapshot, side: Int, cards: List<Card>): AnimAnchor {
        val oldIds = old.view.tables[side].melds.map { it.id }.toSet()
        val created = new.view.tables[side].melds.filter { it.id !in oldIds }
        val classes = cards.map { it.cardClass }
        val match = created.lastOrNull { meld -> meld.meld.cards.map { it.cardClass }.containsAll(classes) } ?: created.lastOrNull()
        return match?.let { AnimAnchor.Meld(side, it.id.value) } ?: AnimAnchor.SideArea(side)
    }

    /** §7 conjuntos que viraram canastra entre os snapshots (inclusive os criados já com 6+ cartas). */
    fun canastaFlashes(old: GameSnapshot, new: GameSnapshot, nextId: () -> Long): List<CanastaFlash> {
        if (old.roundNumber != new.roundNumber) return emptyList()
        return new.view.tables.indices.flatMap { side ->
            val before = old.view.tables[side].melds.associateBy { it.id }
            new.view.tables[side].melds.mapNotNull { tableMeld ->
                val wasCanasta = before[tableMeld.id]?.meld?.isCanasta() == true
                if (tableMeld.meld.isCanasta() && !wasCanasta) {
                    CanastaFlash(nextId(), side, tableMeld.id.value, tableMeld.meld.isClean)
                } else {
                    null
                }
            }
        }
    }

    /** De onde vem a reposição de uma troca de 3 vermelho encenada (§6.5). */
    sealed interface Replacement {
        /** Sem voo de reposição (ex.: 3 vermelho que veio no morto, §9.4: as cartas do morto aparecem como novas). */
        data object None : Replacement

        /** [count] cartas viradas do monte até o assento (reposição de outro assento: oculta). */
        data class FaceDown(val count: Int = 1) : Replacement

        /** Cartas reveladas do monte até a mão do humano (a reposição dele, ou o próximo 3 vermelho da cadeia). */
        data class Revealed(val cards: List<Card>) : Replacement
    }

    /**
     * §6.5 troca de 3 vermelho encenada: o 3 vermelho vai de [fromMorto] (se veio no morto, §9.4) ou da mão de quem
     * trocou até a área de 3 vermelhos do lado, e a reposição chega do monte conforme [replacement].
     * [turnEventIndex] (R13, achado do usuário, 16/12/2026): a mesma posição de [RedThreeNotice.after] menos 1 —
     * o registro da vez só revela este 3 vermelho quando ele (e tudo antes dele) já pousou, do mesmo jeito que uma
     * jogada qualquer ([CardFlight.turnEventIndex], `derive`).
     */
    fun redThreeSwap(
        notice: RedThreeNotice,
        viewer: Seat,
        replacement: Replacement,
        nextId: () -> Long,
        fromMorto: Int? = null,
        turnEventIndex: Int? = null,
    ): List<CardFlight> {
        val holder = holder(notice.seat, viewer)
        val origin = fromMorto?.let { AnimAnchor.Morto(it) } ?: holder
        // Em lote (§3.5): cada carta sai um pouco depois da anterior, e as reposições começam depois da última que saiu.
        val flights = notice.cards.mapIndexed { i, card ->
            CardFlight(nextId(), origin, AnimAnchor.RedThrees(notice.side.index), card, STAGGER_MILLIS * i, turnEventIndex = turnEventIndex)
        }.toMutableList()
        val base = notice.cards.size + 1
        when (replacement) {
            Replacement.None -> Unit
            is Replacement.FaceDown -> repeat(replacement.count.coerceAtMost(MAX_CARDS_PER_MOVE)) { i ->
                flights += CardFlight(nextId(), AnimAnchor.Stock, holder, null, STAGGER_MILLIS * (base + i), turnEventIndex = turnEventIndex)
            }
            is Replacement.Revealed -> replacement.cards.take(MAX_CARDS_PER_MOVE).forEachIndexed { i, card ->
                flights += CardFlight(nextId(), AnimAnchor.Stock, holder, card, STAGGER_MILLIS * (base + i), turnEventIndex = turnEventIndex)
            }
        }
        return flights
    }
}

/**
 * telas-app.md 3.8.1 R12/3.8.2 (correção do usuário, 25/11/2026): durante o "Prepare-se!" ([GameUiState.opening]) e os
 * palpites do §3.6 ([GameUiState.isDealGuessing]) nenhuma carta da distribuição apareceu ainda — a própria mão fica
 * vazia (nem de costas) e cada carta só entra quando o voo dela pousa. Só apresentação: não toca em `legalActions`.
 */
internal val GameUiState.beforeDeal: Boolean get() = opening || isDealGuessing

/** Ver [beforeDeal]: tira a própria mão (e a seleção/realce dela) do estado enquanto a distribuição não começou. */
internal fun GameUiState.withoutCardsBeforeDeal(): GameUiState =
    if (beforeDeal) copy(hand = emptyList(), customHand = null, selected = emptyList(), highlighted = emptySet()) else this

/**
 * telas-app.md 3.8.1 R8 (achado do usuário, 26/11/2026): a troca de 3 vermelho do início da vez de um assento só
 * aparece no símbolo da **pílula** dele depois que a mão daquele assento já saiu de zero na tela — o mesmo gate que
 * R12 já usa para a contagem (`handSize` na pílula, zerado durante o palpite do §3.6 e crescendo conforme cada carta
 * da distribuição pousa, `heldBack`). Sem isso, a troca automática do início da 1ª vez da rodada (feita pelo motor
 * no mesmo instante em que ele distribui, bem antes de qualquer animação) aparecia na pílula do 1º jogador antes
 * mesmo do "Prepare-se!" ou da distribuição acontecerem na tela. [shownHandSize] é o valor já usado para a contagem
 * da pílula (`view.handSizes[seat] - heldBack`, zerado durante o palpite): reaproveitá-lo aqui garante que os dois
 * elementos da mesma pílula saem do zero juntos, sem duplicar a conta. No meio da partida (vez qualquer, mão desse
 * assento sempre > 0) isto nunca esconde nada: a troca continua aparecendo antes da compra, como em R8.
 */
internal fun showsTurnRedThreeBadge(shownHandSize: Int, turnReds: List<Card>): Boolean =
    turnReds.isNotEmpty() && shownHandSize > 0

/** telas-app.md 3.8: a partir de quantos jogos baixados somados dos dois lados os conjuntos passam a usar
 * [com.gtranca.ui.cards.CardSize.COMPACT] em vez de [com.gtranca.ui.cards.CardSize.SMALL] — pedido do usuário
 * (27/11/2026) para a mesa crescer mais devagar quando acumula muitos jogos. */
internal const val CompactMeldsThreshold = 8

/** [totalMelds] = soma dos jogos baixados dos dois lados (`view.tables.sumOf { it.melds.size }`). */
internal fun shouldCompactMelds(totalMelds: Int): Boolean = totalMelds >= CompactMeldsThreshold

/**
 * telas-app.md 3.8.1 R12: quantas cartas de cada morto ainda não pousaram ([notYetLanded] = voos no ar ou na fila).
 * Antes da distribuição ([beforeDeal]) os voos ainda nem existem (palpite) — o morto inteiro conta como pendente, e a
 * pilha começa vazia.
 */
internal fun mortoPendingOf(mortoSizes: List<Int>, beforeDeal: Boolean, notYetLanded: List<CardFlight>): Map<Int, Int> =
    if (beforeDeal) mortoSizes.withIndex().associate { (i, n) -> i to n }
    else notYetLanded.mapNotNull { (it.to as? AnimAnchor.Morto)?.index }.groupingBy { it }.eachCount()

/**
 * §3.5/§6.5 (achado do usuário, 16/12/2026): assentos com uma carta da distribuição ([AnimAnchor.DealEntry]) ainda a
 * caminho da própria mão — a troca de 3 vermelho do início da 1ª vez (`turnRedThrees`, já resolvida pelo motor antes
 * de qualquer voo começar) precisa esperar a mão daquele assento terminar de chegar, senão o naipe do 3 vermelho
 * aparece no registro antes mesmo da distribuição acabar na tela — a "previsão" que o usuário percebeu. Ao contrário
 * de [turnRevealCursor] (que ignora a distribuição de propósito: senão a pílula ficaria presa na partida anterior
 * durante toda a distribuição nova), este só vale para ela. Sozinha não basta — ver [dealBlockedSeats], quem chama.
 */
internal fun pendingDealSeats(notYetLanded: List<CardFlight>, viewer: Seat, seatCount: Int): Set<Int> =
    (0 until seatCount).filterTo(mutableSetOf()) { seatIndex ->
        val anchor: AnimAnchor = if (seatIndex == viewer.index) AnimAnchor.OwnHand else AnimAnchor.SeatHand(seatIndex)
        notYetLanded.any { it.from is AnimAnchor.DealEntry && it.to == anchor }
    }

/**
 * §3.5/§6.5 (achado do usuário, 17/12/2026): assentos cujo 3 vermelho do início da 1ª vez ainda não pode aparecer no
 * registro. Enquanto [dealDone] não vira (a distribuição inteira: mãos, monte e mortos dos dois lados, R12), TODOS os
 * assentos ficam bloqueados, mesmo os cuja própria mão já chegou por inteiro — esperar só a própria mão (via
 * [pendingDealSeats] sozinho) deixava o naipe vazar assim que a última carta dela pousasse, ainda com o monte/morto
 * de outro assento no ar e a encenação da troca (que só começa depois de [dealDone]) nem começada. Depois que
 * [dealDone] vira, [pendingDealSeats] continua de reforço (nenhum voo de distribuição deveria sobrar em
 * [notYetLanded] nesse ponto, mas garante mesmo numa borda de tempo onde um ainda não foi contabilizado como chegado).
 */
internal fun dealBlockedSeats(dealDone: Boolean, notYetLanded: List<CardFlight>, viewer: Seat, seatCount: Int): Set<Int> =
    if (!dealDone) (0 until seatCount).toSet() else pendingDealSeats(notYetLanded, viewer, seatCount)

/**
 * telas-app.md R13 (redesenhado, achado do usuário, 16/12/2026: "em alguns momentos" o registro só aparecia por
 * inteiro no final da vez, não acompanhando cada jogada — a trava anterior, por assento, só liberava a vez inteira
 * quando TODO voo pendente dela (inclusive os já enfileirados de jogadas seguintes) pousava). Por assento: a menor
 * [CardFlight.turnEventIndex] entre os voos ainda pendentes ([notYetLanded] = no ar ou na fila) que tocam a mão dele
 * (nunca os da distribuição inicial, de origem sempre [AnimAnchor.DealEntry] — senão a pílula ficaria presa na
 * partida anterior durante toda a distribuição nova); [Int.MAX_VALUE] sem nenhum (nada prende mais nada). O registro
 * da vez (pílula, diálogo) mostra só as jogadas com índice menor que o cursor do assento (`List.take`) — revela uma a
 * uma, assim que o voo dela pousa, mesmo com outra já enfileirada atrás.
 */
internal fun turnRevealCursor(notYetLanded: List<CardFlight>, viewer: Seat, seatCount: Int): List<Int> =
    (0 until seatCount).map { seatIndex ->
        val anchor: AnimAnchor = if (seatIndex == viewer.index) AnimAnchor.OwnHand else AnimAnchor.SeatHand(seatIndex)
        notYetLanded
            .asSequence()
            .filter { it.from !is AnimAnchor.DealEntry && (it.from == anchor || it.to == anchor) }
            .mapNotNull { it.turnEventIndex }
            .minOrNull() ?: Int.MAX_VALUE
    }

/**
 * §3.5/§6.5 (achado do usuário, vídeo, 17/12/2026): por assento, os 3 vermelhos da vez (carta + "depois de quantas
 * ações") que já podem aparecer no registro — [turnRedThrees]/[turnRedThreeAfter] (`GameSnapshot`) filtrados por
 * [turnRevealCursor] (igual às outras jogadas) **e** por [stagedRedThrees]: mesmo com `after - 1 < cursor` (nenhum
 * voo pendente, porque a encenação ainda nem foi criada — ainda na fila, `Local.swaps`, esperando confirmação ou o
 * ritmo "um de cada vez"), uma carta "staged" não aparece. Sem isto, assim que a vez do assento começasse, o naipe
 * aparecia no registro antes até do aviso/modal da troca, porque não havia voo nenhum pra travar o cursor ainda.
 * [dealBlockedSeats] continua por cima, bloqueando a vez inteira enquanto a distribuição não termina.
 */
internal fun resolvedTurnRedThrees(
    seatCount: Int,
    turnRedThrees: List<List<Card>>,
    turnRedThreeAfter: List<List<Int>>,
    dealBlockedSeats: Set<Int>,
    stagedRedThrees: Set<Card>,
    revealCursor: List<Int>,
): List<List<Pair<Card, Int>>> =
    (0 until seatCount).map { seat ->
        if (seat in dealBlockedSeats) emptyList()
        else turnRedThrees.getOrNull(seat).orEmpty().zip(turnRedThreeAfter.getOrNull(seat).orEmpty())
            .filter { (card, after) -> card !in stagedRedThrees && after - 1 < revealCursor[seat] }
    }
