@file:OptIn(ExperimentalLayoutApi::class)

package com.gtranca.ui.game

import com.gtranca.ui.tour.tourTarget
import com.gtranca.ui.theme.Spacing
import com.gtranca.ui.theme.Corner
import com.gtranca.ui.sound.SoundButton

import com.gtranca.ui.sound.LocalSound
import com.gtranca.ui.sound.SoundEffect
import com.gtranca.ui.sound.SoundMap

import com.gtranca.ui.theme.GMessage
import com.gtranca.ui.theme.MessageIllustration
import com.gtranca.ui.theme.MessageTone
import com.gtranca.ui.theme.GSnack

import com.gtranca.ui.persona.PersonaAvatar

import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect

import androidx.annotation.StringRes
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.alpha

import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import com.gtranca.ui.theme.Elevation

import com.gtranca.ui.theme.Cinzel
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GCounterPill
import com.gtranca.ui.theme.GMedallion
import com.gtranca.ui.theme.GoldBrush
import com.gtranca.ui.theme.TabularNums
import com.gtranca.ui.theme.goldFrame
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.gtranca.engine.model.Meld
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.navigationBarsPadding
import com.gtranca.game.PlanRanking
import com.gtranca.game.HumanTurnResolver
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import kotlinx.coroutines.flow.first
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import android.annotation.SuppressLint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.roundToInt
import androidx.compose.ui.zIndex
import kotlin.math.sin
import com.gtranca.R
import com.gtranca.engine.Action
import com.gtranca.engine.DiscardPlan
import com.gtranca.engine.PlayerView
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.MeldId
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.paint
import com.gtranca.engine.model.MortoStatus
import com.gtranca.engine.model.Phase
import com.gtranca.engine.model.Seat
import com.gtranca.engine.model.TableMeld
import com.gtranca.game.HandOrder
import com.gtranca.game.HandSort
import com.gtranca.game.RedThreeNotice
import com.gtranca.game.SeatRole
import com.gtranca.ui.cards.CardBack
import com.gtranca.ui.cards.CardEmphasis
import com.gtranca.ui.cards.CardSize
import com.gtranca.ui.cards.PlayingCard
import com.gtranca.ui.cards.cardDescription
import com.gtranca.ui.cards.shortLabel
import com.gtranca.ui.theme.OnTable
import com.gtranca.ui.theme.TableAccent
import com.gtranca.ui.theme.TableGreen
import com.gtranca.ui.theme.TableGreenDark

/** Gestos da mesa, emitidos para o [GameViewModel]. */
interface TableEvents {
    /** §3.5 o último voo da distribuição pousou: o aviso e a troca de 3 vermelho podem começar. */
    fun onDealAnimationFinished() = Unit
    fun onCardClick(card: Card)

    /** Mesa multijogador: esconder ou mostrar as cartas da mão. */
    fun onToggleHideHand() = Unit

    /** §17.8 b3: o jogador enviou uma reação. */
    fun onReaction(reaction: com.gtranca.engine.Reaction) = Unit
    fun onClearSelection()
    fun onSortChange(sort: HandSort)
    fun onSpecialColumnToggle()

    /**
     * O jogador soltou o arrasto dentro da própria mão, nesta ordem (16/11/2026). A tela só chama isto num
     * drop válido (dentro da área da mão); soltar fora dela, ou a carta voltando pro mesmo lugar, não chama
     * nada — a comparação com a mão exibida (e o "nada muda" quando é igual) fica por conta de quem implementa.
     */
    fun onHandReorder(order: List<Card>) = Unit
    fun onDraw()
    fun onTakeDiscardPile()
    fun onDiscardPileClick()
    fun onCreateMeld()

    /** Toque no conjunto vazio da mesa: baixar a seleção só como conjunto novo. */
    fun onNewMeld() = onCreateMeld()
    fun onAddToMeld(meldId: MeldId)
    fun onDiscard()

    /** §6.7 "Queimar jogada" (`Action.BurnOpeningAttempt`): desiste da tentativa de abertura em andamento. */
    fun onBurnOpeningAttempt() = Unit
    fun onDeclineDraw()
    fun onConfirmDecline()
    fun onDismissDecline()
    fun onPlanChosen(action: Action.TakeDiscardPile)
    fun onDismissPlanChoice()

    /** §5.1 antes de comprar: indica (ou desmarca) o jogo do próprio lado que recebe o topo do lixo. */
    fun onMeldTarget(meldId: MeldId) = Unit

    /** Modal *Não dá para pegar assim*: "Ver opções" abre *Como usar o descarte?*; "Fechar" só fecha. */
    fun onTakeMistakeOptions() = Unit
    fun onDismissTakeMistake() = Unit
    fun onMeldChosen(action: Action)
    fun onDismissMeldChoice()
    fun onMessageShown()
    /** §1 (telas-app.md 3.8.2) a tela terminou de mostrar "Embaralhamos XX vezes as cartas." */
    fun onShuffleAnnounceShown() = Unit
    fun onRevealConfirmed()
    fun onResign()
    fun onConfirmResign()
    fun onDismissResign()

    /**
     * §3.6 (toque único, 15/11/2026) o jogador tocou a barra com o indicador no estágio [number]. Devolve se o
     * motor aceitou de verdade (`true`): um toque pode ser ignorado (fora da faixa naquele instante, corrida de
     * estado no multijogador/online, §16.8/§16.9) sem que a tela trave esperando um toque que nunca chegou ao
     * motor — [DealGuessModal] só "congela" a barra quando a devolução for `true`, senão deixa tocar de novo.
     */
    fun onGuessDealNumber(number: Int): Boolean = false
}

/** Texto claro para controles desabilitados sobre o verde (contraste ≥ 4,5:1 com o verde escuro e o da mesa). */

/** Largura de uma carta da mão mais o espaço entre cartas. */
private val HandCardSlot = CardSize.MEDIUM.width + 1.dp

/**
 * Mesa: desenhada só a partir da vista do humano ([PlayerView]); controles habilitados por `legalActions`.
 *
 * Layout em retrato (testado em 360dp): placar no topo; no meio, uma área com rolagem vertical (outros
 * assentos, jogos do outro lado, monte/mortos/lixo e os jogos do seu lado, nessa ordem); embaixo, fixas, a barra
 * de ações e a mão. A área do meio termina antes da barra (nada fica por baixo dela) e, no início da sua vez,
 * rola até o fim, deixando lixo e seus jogos logo acima dos botões.
 */
@Composable
fun TableScreen(
    state: GameUiState,
    events: TableEvents,
    modifier: Modifier = Modifier,
    /** Revisão da mesa final: no lugar da barra de ações, só "Continuar" (não há jogada possível). */
    onReviewContinue: (() -> Unit)? = null,
    /** §16 multijogador: ícone extra no cabeçalho (menu do anfitrião, 3.14). */
    headerExtra: (@Composable (close: () -> Unit) -> Unit)? = null,
    /** §16 assento do anfitrião (para as Informações do jogo); `null` fora do multijogador. */
    hostSeat: Seat? = null,
    /** §16.15 qualidade da conexão com o anfitrião (1 a 3), na pílula dele; só no convidado. */
    hostLinkQuality: Int? = null,
    /** docs/telas.md 3.9 banner de fim de partida minimizado, junto do "Seguir" da mesa final. */
    reviewBanner: (@Composable () -> Unit)? = null,
    /** docs/telas-app.md 3.8/3.21 (07/12/2026): a partida em curso é online (§18.3) — mostra o globo girando no
     * cabeçalho, ao lado de "Partida N · alvo X"; `false` para partidas locais (robôs ou multijogador §16). */
    online: Boolean = false,
    /** §17.2 (09/12/2026): item **Abrir Inventário** no menu Opções, filtrado nesta modalidade; `null` esconde o item. */
    onOpenInventory: (() -> Unit)? = null,
    /** §17.3 (11/12/2026): botão **Alterar boosters** na ficha *Seus boosters*; `null` esconde o botão. */
    onChangeBoosters: (() -> Unit)? = null,
    /** §11 (15/12/2026): camada do retrato de quem bateu crescendo até o centro, atrás dos fogos da batida
     * (`RoundEndOverlay`, composto como irmão desta mesa em `GameScreen`) — desenhada **dentro** da mesa para
     * poder resolver [AnimAnchor] (a pílula do assento ou a própria mão) em coordenadas da raiz; `null` fora da
     * dramatização da batida. */
    goOutWinnerOverlay: (@Composable ((AnimAnchor) -> Rect?) -> Unit)? = null,
    /** §11.3 (docs/telas-app.md 3.12.1): hora de virar as mãos dos outros jogadores na mesa final. Só tem efeito com
     * `view.revealedHands` preenchida (regra ligada na mesa e partida encerrada, com ou sem batida). */
    revealHands: Boolean = false,
) {
    CompositionLocalProvider(LocalHostSignal provides hostSeat?.takeIf { hostLinkQuality != null }?.let { it to hostLinkQuality!! }) {
    TableScreenContent(state, events, modifier, onReviewContinue, headerExtra, hostSeat, reviewBanner, online, onOpenInventory, onChangeBoosters, goOutWinnerOverlay, revealHands)
    }
}

/** §16, docs/telas.md 3.14 botão de Wi-Fi da mesa de jogo: o estado do Wi-Fi do jogo e o toque (cada mesa decide o que fazer). */
class TableWifi(val on: Boolean, val onToggle: () -> Unit)

/** §16 botão de Wi-Fi da mesa de jogo (na linha do saco de moedas); `null` = sem o botão. */
val LocalTableWifi = androidx.compose.runtime.compositionLocalOf<TableWifi?> { null }

/** §16.15 assento do anfitrião e a qualidade da conexão com ele (só no convidado). */
private val LocalHostSignal = androidx.compose.runtime.compositionLocalOf<Pair<Seat, Int>?> { null }

@Composable
private fun TableScreenContent(
    rawState: GameUiState,
    events: TableEvents,
    modifier: Modifier,
    onReviewContinue: (() -> Unit)?,
    headerExtra: (@Composable (close: () -> Unit) -> Unit)?,
    hostSeat: Seat?,
    reviewBanner: (@Composable () -> Unit)? = null,
    online: Boolean = false,
    onOpenInventory: (() -> Unit)? = null,
    onChangeBoosters: (() -> Unit)? = null,
    goOutWinnerOverlay: (@Composable ((AnimAnchor) -> Rect?) -> Unit)? = null,
    revealHands: Boolean = false,
) {
    // Voos que já chegaram: a carta aparece no destino só então (sai da origem, voa, aparece no destino).
    val arrived = remember { mutableStateMapOf<Long, Boolean>() }
    // Voos que ainda não pousaram (em voo ou na fila), usado tanto para R6 (cartas saindo do morto) quanto para
    // R12 (cartas chegando nele, na distribuição inicial — ver `mortoPending` abaixo) e R13 (ver `revealCursor`).
    val notYetLanded = rawState.flights.filter { arrived[it.id] != true } + rawState.queuedFlights
    val seatCount = rawState.snapshot.view.mode.seatCount
    val viewerSeat = rawState.snapshot.viewerSeat
    // telas-app.md R13 (redesenhado, achado do usuário, 16/12/2026: o registro só aparecia por inteiro no final da
    // vez em vez de acompanhar cada jogada — a trava antiga liberava a vez inteira só quando TUDO que estava
    // pendente para o assento, inclusive jogadas já enfileiradas atrás, tinha pousado). Cursor por assento: calculado
    // puro a cada quadro a partir de `notYetLanded` (sem precisar lembrar nada de um quadro para o outro).
    val revealCursor = turnRevealCursor(notYetLanded, viewerSeat, seatCount)
    val resolvedTurnEvents = (0 until seatCount).map { rawState.snapshot.shownTurnEvents(it).take(revealCursor[it]) }
    // Achado do usuário (16 e 17/12/2026): os 3 vermelhos baixados na vez usam o mesmo cursor (via
    // `RedThreeNotice.after`/`CardFlight.turnEventIndex`, ver `TableAnimations.redThreeSwap`), mais a distribuição
    // inteira (`dealBlockedSeats`, não só a própria mão).
    val dealBlockedSeats = dealBlockedSeats(!rawState.dealPending, notYetLanded, viewerSeat, seatCount)
    val resolvedRedThrees = resolvedTurnRedThrees(
        seatCount, rawState.snapshot.turnRedThrees, rawState.snapshot.turnRedThreeAfter,
        dealBlockedSeats, rawState.stagedRedThrees, revealCursor,
    )
    val resolvedTurnRedThrees = resolvedRedThrees.map { pairs -> pairs.map { it.first } }
    val resolvedTurnRedThreeAfter = resolvedRedThrees.map { pairs -> pairs.map { it.second } }
    // telas.md 3.8.1 R6: a pílula de quem pegou o morto só passa a contar as cartas dele quando elas pousam.
    val state = rawState.copy(
        heldBack = notYetLanded
            .filter { it.holds > 0 && it.to is AnimAnchor.SeatHand }
            .groupBy { (it.to as AnimAnchor.SeatHand).seat }
            .mapValues { (_, list) -> list.sumOf { it.holds } },
        // telas.md 3.8.1 R12 (achado do usuário, 19/11/2026): a pilha do morto só conta as cartas da distribuição
        // que já pousaram nele.
        // 25/11/2026: vazia também durante o "Prepare-se!" e os palpites do §3.6 (antes de existir voo).
        mortoPending = mortoPendingOf(rawState.snapshot.view.mortoSizes, rawState.beforeDeal, notYetLanded),
        // telas-app.md 3.8.1 R12 (25/11/2026): o monte começa vazio na distribuição e cresce conforme os voos pousam.
        stockPending = notYetLanded
            .filter { it.to == AnimAnchor.Stock && it.from is AnimAnchor.DealEntry }
            .sumOf { it.holds },
        lastTurnEvents = resolvedTurnEvents,
        lastTurnRedThrees = resolvedTurnRedThrees,
        lastTurnRedThreeAfter = resolvedTurnRedThreeAfter,
    )
    var showMatchInfo by rememberSaveable { mutableStateOf(false) }
    // §17.11 b4 Placar: modal próprio da barra do booster (ver `BoosterScoreboardDialog`), pedido do usuário
    // (19/11/2026) — sem o booster, a área equivalente (pílula "Nós × Eles") continua abrindo `showMatchInfo`.
    var showScoreboard by rememberSaveable { mutableStateOf(false) }
    // Som da vez: uma vez quando a vez passa a ser deste jogador (nunca na revisão da mesa final).
    val turnSound = LocalSound.current
    val turnGate = remember { com.gtranca.ui.sound.TurnSoundGate() }
    val turnNumber = state.snapshot.view.turnsBegun
    // §3.6 o palpite da distribuição certeira não é "a vez" de jogar (§4.3): sem o som nem o aviso de vez de sempre.
    val isHumanPlayTurn = state.isHumanTurn && !state.isDealGuessing
    LaunchedEffect(isHumanPlayTurn, state.snapshot.roundNumber, turnNumber) {
        if (onReviewContinue == null && turnGate.shouldPlay(isHumanPlayTurn, state.snapshot.roundNumber, turnNumber)) {
            turnSound.play(com.gtranca.ui.sound.SoundEffect.TURN)
        }
    }
    if (showMatchInfo) MatchInfoDialog(state.snapshot, state.personas, hostSeat) { showMatchInfo = false }
    if (showScoreboard) BoosterScoreboardDialog(state.snapshot, state.personas, state.animationMillis) { showScoreboard = false }
    val snapshot = state.snapshot
    val view = snapshot.view
    val snackbar = remember { SnackbarHostState() }
    // Jogada recusada: o Perfil escolhe entre nada, aviso discreto e modal que explica (docs/telas.md 3.6 e 4).
    val handling = state.message?.let { LocalRefusalSettings.current.alert.handling(it) }
    val refusal = state.message?.takeIf { handling == MessageHandling.MODAL }?.let { MoveRefusal.explain(it, view) }
    val messageText = state.message?.takeIf { handling == MessageHandling.SNACK }?.let { stringResource(it.messageRes()) }
    // Tocar no aviso discreto abre o modal que explica a mesma recusa.
    var snackRefusal by remember { mutableStateOf<RefusalContent?>(null) }
    var explainedRefusal by remember { mutableStateOf<RefusalContent?>(null) }
    // Altura (px, a partir do alto da tela) do último toque do jogador; negativa = ainda sem toque.
    var lastTouchY by remember { mutableStateOf(-1f) }
    // Altura em que o aviso aparece: fixada quando ele surge, para não fugir do dedo ao ser tocado.
    var snackY by remember { mutableStateOf(-1f) }
    LaunchedEffect(state.message) {
        if (messageText != null) {
            snackY = lastTouchY
            snackRefusal = state.message?.let { MoveRefusal.explain(it, view) }
            snackbar.showSnackbar(messageText)
            events.onMessageShown()
        } else if (handling == MessageHandling.HIDDEN) {
            events.onMessageShown()
        }
    }
    // §1 (telas-app.md 3.8.2) "Embaralhamos XX vezes as cartas.": mesmo aviso discreto da jogada recusada acima
    // (mesma barra, mesmo componente), sem toque nenhum ainda, então cai na posição padrão (fim da área, snackY < 0).
    var isShuffleSnack by remember { mutableStateOf(false) }
    val shuffleAnnounceText = state.shuffleAnnounce?.let { stringResource(R.string.shuffle_announce, it) }
    LaunchedEffect(state.shuffleAnnounce) {
        if (shuffleAnnounceText != null) {
            isShuffleSnack = true
            snackY = -1f
            snackbar.showSnackbar(shuffleAnnounceText)
            isShuffleSnack = false
            events.onShuffleAnnounceShown()
        }
    }
    var showDiscardPile by rememberSaveable { mutableStateOf(false) }
    var showLegend by rememberSaveable { mutableStateOf(false) }
    val sound = LocalSound.current
    // Canastra fechada: toca uma vez por destaque novo.
    var lastFlash by remember { mutableStateOf(0L) }
    LaunchedEffect(state.canastaFlashes) {
        val newest = state.canastaFlashes.maxOfOrNull { it.id } ?: return@LaunchedEffect
        if (newest > lastFlash) {
            lastFlash = newest
            sound.play(SoundEffect.CANASTA)
        }
    }
    var detailSeat by rememberSaveable { mutableStateOf<Int?>(null) }
    // Posições dos elementos da mesa, para as animações (cartas voando entre eles).
    val anchors = remember { mutableStateMapOf<AnimAnchor, Rect>() }
    val tableScroll = rememberScrollState()
    // Área visível da mesa (coordenadas da tela) e voos já liberados: um voo para os jogos de um lado só começa
    // depois que o destino está à vista (a mesa rola até ele, se preciso), para qualquer jogador.
    var tableViewport by remember { mutableStateOf<Rect?>(null) }
    val readyFlights = remember { mutableStateMapOf<Long, Boolean>() }
    val density = LocalDensity.current
    LaunchedEffect(state.flights.map { it.id }) {
        val fresh = state.flights.filter { readyFlights[it.id] != true }
        if (fresh.isEmpty()) return@LaunchedEffect
        // Batida de outro jogador (docs/telas.md 3.9): antes da última jogada a mesa sobe ao topo, mostrando todos os jogadores.
        val lookUp = fresh.any { it.finale && it.from != AnimAnchor.OwnHand }
        if (lookUp && tableScroll.value > 0) {
            try {
                tableScroll.animateScrollTo(0, androidx.compose.animation.core.tween(GO_OUT_LOOK_UP_MILLIS))
                kotlinx.coroutines.delay(80) // as posições dos destinos se atualizam depois da rolagem
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) throw e
            }
        }
        val viewport = tableViewport
        val targets = fresh.mapNotNull { flight -> anchors.tableTarget(flight.to) }
        // Na batida a câmera fica em cima; só desce se o destino estiver inteiro fora da área visível.
        val keepUp = lookUp && viewport != null && targets.any { it.bottom > viewport.top && it.top < viewport.bottom }
        if (viewport != null && targets.isNotEmpty() && !keepUp) {
            val margin = with(density) { 12.dp.toPx() }
            val top = targets.minOf { it.top }
            val bottom = targets.maxOf { it.bottom }
            val delta = when {
                bottom > viewport.bottom - margin -> bottom - viewport.bottom + margin
                top < viewport.top + margin -> top - viewport.top - margin
                else -> 0f
            }
            // Outra rolagem (ex.: a mesa se mantendo no fim quando a mão cresce com o morto) cancela esta; os voos
            // são liberados mesmo assim, senão expiram sem animar.
            if (delta != 0f) {
                try {
                    tableScroll.animateScrollBy(delta)
                } catch (e: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw e
                }
            }
        }
        fresh.forEach { readyFlights[it.id] = true }
        // Esquece os voos que já terminaram.
        val live = state.flights.map { it.id }.toSet()
        readyFlights.keys.retainAll(live)
    }
    val landing = if (state.animationMillis <= 0) emptySet() else
        (state.flights.filter { arrived[it.id] != true } + state.queuedFlights).flatMap { listOfNotNull(it.card) + it.also }.toSet()
    // §3.5 a distribuição só termina quando todos os seus voos pousaram na tela (não por cronômetro): então avisa.
    if (state.dealPending && state.dealFlightIds.isNotEmpty()) {
        val dealLanded = state.dealFlightIds.all { id -> arrived[id] == true || state.flights.none { it.id == id } }
        LaunchedEffect(dealLanded) { if (dealLanded) events.onDealAnimationFinished() }
    }
    // §11.3 mãos reveladas no fim da partida (docs/telas-app.md 3.12.1): a mesa sobe até as pílulas e as cartas viram no lugar.
    val revealing = revealHands && view.revealedHands.isNotEmpty()
    val revealClock = rememberHandRevealClock(revealing, view.revealedHands.maxOfOrNull { it.size } ?: 0, state.animationMillis)
    var expandedHand by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(revealing) { if (revealing) tableScroll.animateScrollTo(0) }
    val revealed = remember(revealing, view.revealedHands, expandedHand) {
        if (revealing) RevealedHands(view.revealedHands.map(HandReveal::ordered), revealClock, expandedHand) { expandedHand = it } else null
    }
    // Só no início da vez do humano (etapa de comprar): rola até o fim, com lixo e os jogos do lado à vista.
    LaunchedEffect(state.awaitingDraw) {
        if (state.awaitingDraw) tableScroll.animateScrollTo(tableScroll.maxValue)
    }
    // Se a mesa estava no fim e a área mudou de tamanho (ex.: a dica de acrescentar aumenta a barra de ações),
    // continua no fim: os jogos do lado seguem à vista sem rolar a cada jogada.
    LaunchedEffect(tableScroll) {
        var lastMax = tableScroll.maxValue
        snapshotFlow { tableScroll.maxValue }.collect { max ->
            if (max != lastMax && tableScroll.value >= lastMax - 4) tableScroll.scrollTo(max)
            lastMax = max
        }
    }

    // Tour guiado (docs/telas.md 3.16): sozinho só na 1ª vez em que é a vez do jogador, depois das animações iniciais.
    val tourReady = onReviewContinue == null && com.gtranca.ui.tour.Tours.tableReady(
        isHumanTurn = isHumanPlayTurn,
        dealPending = state.dealPending,
        animating = state.flights.isNotEmpty(),
        swapShowing = state.banner != null || state.reveal != null || state.ownSwapPending,
        endScreen = state.endScreen != null,
    )
    com.gtranca.ui.tour.TourHost(com.gtranca.ui.tour.Tours.TABLE, com.gtranca.ui.tour.Tours.tableSteps, autoStart = tourReady) { startTour ->
    Scaffold(
        modifier = modifier
            // Salão da tela inicial ao fundo (docs/telas-app.md 3.8), escurecido para o cabeçalho, as pílulas e a mão
            // continuarem legíveis; o feltro verde da mesa fica por cima. Parado: nada de animação contínua durante o jogo.
            .background(GColors.Midnight)
            .paint(
                androidx.compose.ui.res.painterResource(R.drawable.home_bg),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                alignment = Alignment.TopCenter,
            )
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to GColors.Midnight.copy(alpha = 0.62f),
                        0.3f to GColors.Midnight.copy(alpha = 0.5f),
                        0.6f to GColors.Midnight.copy(alpha = 0.8f),
                        1f to GColors.Midnight.copy(alpha = 0.9f),
                    ),
                )
            }
            .testTag("table-screen")
            // Registra a altura do último toque (sem consumir o evento) para o aviso discreto aparecer ali.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        event.changes.firstOrNull { it.pressed }?.let { lastTouchY = it.position.y }
                    }
                }
            },
        containerColor = Color.Transparent,
        // Sem a margem de baixo: a barra de ações cobre a área da navegação e põe o espaço dentro dela.
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    ) { padding ->
        val dragScope = rememberCoroutineScope()
        // A mesma lista/conjunto que `HandArea`/a mesa usam (abaixo) — não os de dentro de uma `CardFlow`
        // específica, que param de atualizar se aquela `CardFlow` for descartada no meio da espera (ver
        // `TableDragState.confirmDrop`).
        val currentHand by rememberUpdatedState(state.hand)
        val currentLanding by rememberUpdatedState(landing)
        val tableDrag = remember { TableDragState(dragScope, { currentHand }, { currentLanding }) }
        CompositionLocalProvider(LocalRevealedHands provides revealed, LocalAnchors provides anchors, LocalLanding provides landing, LocalTableDrag provides tableDrag, LocalTableViewport provides tableViewport) {
            var headerHeightPx by remember { mutableStateOf(0) }
            // Limites visíveis da mesa (telas.md 3.8.1): referência para o ponto de entrada da distribuição inicial
            // (AnimAnchor.DealEntry), fora desta área. Ocupa a tela toda até a barra de comandos (inclui a área de
            // ações debaixo da mão) — por isso TableEdge.BOTTOM (R12, o próprio jogador) usa AnimAnchor.OwnHand em
            // vez deste `Box`, perto da mão de verdade em vez do fundo da tela inteira (dealEntryOrigin, abaixo).
            Box(Modifier.fillMaxSize().padding(padding).anchor(AnimAnchor.TableBounds)) {
                Column(Modifier.fillMaxSize()) {
                    // A barra superior fica à frente das animações da mesa (docs/telas.md 3.8, camadas): mede-se a base dela para
                    // cortar os voos e os fogos ali, de modo que passem por baixo.
                    val headerBottom = LocalTableHeaderBottom.current
                    Box(Modifier.onGloballyPositioned { headerHeightPx = it.size.height; headerBottom?.value = it.positionInRoot().y + it.size.height }) {
                        Column {
                            Header(state, events, headerExtra, startTour, onMatchInfo = { showMatchInfo = true }, onLegend = { showLegend = true }, online = online, onOpenInventory = onOpenInventory)
                            // §17.11.1 barra de progressão do b4: fixa sob o cabeçalho, fora da rolagem da mesa (e, como
                            // ele, à frente dos voos e dos fogos).
                            // Com o b4, substitui a pílula "Nós × Eles" (§17.11.1) e, como ela, abre as informações do jogo.
                            if (com.gtranca.engine.BoosterCatalog.SCOREBOARD in state.boosters) {
                                TableScoreBar(
                                    state,
                                    Modifier.clickable(onClickLabel = stringResource(R.string.booster_scoreboard_open), role = Role.Button) { showScoreboard = true }
                                        .testTag("score").tourTarget("score"),
                                )
                            }
                        }
                    }
                    // Jogadores no alto e a mesa (monte, mortos, lixo e os jogos dos dois lados) rolam juntos: o feltro ocupa
                    // pelo menos o espaço livre e cresce com o conteúdo, nunca cortando cartas (telas baixas, fonte grande).
                    var seatsHeight by remember { mutableStateOf(0) }
                    // Altura (px) da barra fixa, pra deslizar de cima pra baixo (pedido do usuário, 27/11/2026):
                    // guardada fora do `if` que a mostra, senão o 1º quadro de cada entrada nasceria sem altura.
                    var pinnedBarHeightPx by remember { mutableFloatStateOf(0f) }
                    androidx.compose.foundation.layout.BoxWithConstraints(
                        Modifier.weight(1f).fillMaxWidth()
                            .onGloballyPositioned { tableViewport = Rect(it.positionInRoot(), it.size.toSize()) },
                    ) {
                    val available = maxHeight
                    Column(Modifier.fillMaxSize().verticalScroll(tableScroll).testTag("table-scroll")) {
                    Box(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp).tourTarget("seats")
                            .onGloballyPositioned { seatsHeight = it.size.height },
                    ) { SeatsPanel(state) { detailSeat = it } }
                    val feltMin = (available - with(LocalDensity.current) { seatsHeight.toDp() } - 4.dp).coerceAtLeast(0.dp)
                    // §17.11 b4 Placar: só com o b4 entre os boosters deste jogador.
                    val scoreboard = com.gtranca.engine.BoosterCatalog.SCOREBOARD in state.boosters
                    // telas-app.md 3.8 (pedido do usuário, 27/11/2026): com muitos jogos baixados a mesa cresce e
                    // passa a rolar bastante — os jogos encolhem na vertical a partir de um certo total.
                    val compactMelds = shouldCompactMelds(view.tables.sumOf { it.melds.size })
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = feltMin).padding(horizontal = 4.dp, vertical = 2.dp).feltTable()
                            .padding(horizontal = 5.dp, vertical = 6.dp).testTag("table-felt"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SideArea(
                            side = view.mode.sides.first { it != view.side }.index,
                            flashes = state.canastaFlashes,
                            animationMillis = state.animationMillis,
                            title = stringResource(meldsTitleRes(view.mode, own = false)),
                            melds = view.tables[view.mode.sides.first { it != view.side }.index].melds,
                            redThrees = state.redThrees[view.mode.sides.first { it != view.side }.index],
                            onMeldClick = null,
                            sideTag = "opponent",
                            scoreboard = scoreboard,
                            mortoTaken = view.hasTakenMorto(view.mode.sides.first { it != view.side }),
                            dealGuess = view.dealGuess,
                            mode = view.mode,
                            ownSide = view.side.index,
                            compact = compactMelds,
                            needsOpening = openingMinCardsFor(view, view.mode.sides.first { it != view.side }.index),
                        )
                        CenterArea(state, events, onShowDiscardPile = { showDiscardPile = true })
                        SideArea(
                            side = view.side.index,
                            flashes = state.canastaFlashes,
                            animationMillis = state.animationMillis,
                            title = stringResource(meldsTitleRes(view.mode, own = true)),
                            melds = view.tables[view.side.index].melds,
                            redThrees = state.redThrees[view.side.index],
                            onMeldClick = when {
                                state.playing -> events::onAddToMeld
                                state.awaitingDraw && state.canTakeDiscardPile -> events::onMeldTarget
                                else -> null
                            },
                            sideTag = "own",
                            targetMeld = state.targetMeld,
                            addable = state.addableMelds,
                            discardAddable = state.discardAddableMelds,
                            onNewMeld = if (state.canCreateNew) events::onNewMeld else null,
                            scoreboard = scoreboard,
                            mortoTaken = view.hasTakenMorto(view.side),
                            dealGuess = view.dealGuess,
                            mode = view.mode,
                            ownSide = view.side.index,
                            compact = compactMelds,
                            needsOpening = openingMinCardsFor(view, view.side.index),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    }
                    // telas-app.md 3.8 (pedido do usuário, 27/11/2026): as pílulas reais saíram da área visível (a
                    // mesa rolou ao menos a própria altura delas) — mostra uma barra fixa e compacta no topo, presa
                    // à tela, no lugar delas, deslizando de cima pra baixo (e de volta, ao sumir). `BoxWithConstraintsScope`
                    // não tem a sobrecarga de `AnimatedVisibility` (só Column/RowScope têm); por isso a animação é feita
                    // à mão, com `alpha` + `translationY`.
                    val pinnedProgress by animateFloatAsState(if (seatsHeight > 0 && tableScroll.value >= seatsHeight) 1f else 0f, label = "seats-pinned")
                    if (pinnedProgress > 0f) {
                        MinimizedSeatsBar(
                            state,
                            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                                .onGloballyPositioned { pinnedBarHeightPx = it.size.height.toFloat() }
                                .graphicsLayer {
                                    alpha = pinnedProgress
                                    translationY = (1f - pinnedProgress) * -pinnedBarHeightPx
                                },
                        ) { detailSeat = it }
                    }
                    }
                    HandArea(state, events, onChangeBoosters) { detailSeat = snapshot.viewerSeat.index }
                    // Comandos no ponto mais baixo da tela (o painel desce até a borda, sob a barra de navegação).
                    if (onReviewContinue != null) ReviewContinueBar(onReviewContinue, reviewBanner) else StatusAndActions(state, events)
                }
                Box(Modifier.fillMaxSize().drawWithContent { clipRect(top = headerHeightPx.toFloat()) { this@drawWithContent.drawContent() } }) {
                // §3.6 telas-app.md 3.8.2 (15/11/2026): composta ANTES do `FlightsLayer` (abaixo), de propósito —
                // sem `zIndex` nenhum, ela fica por baixo das cartas da distribuição quando elas passam pela mesma
                // área (a área de jogos do próprio lado), nunca as cobrindo. A reação do PRÓPRIO jogador
                // ([ownGuessReaction]) substitui a antiga tela cheia bloqueante; usa a mesma função da do parceiro
                // ([partnerGuessReaction]), só com [DealGuessSideReaction.own] diferente.
                if (onReviewContinue == null) {
                    val sideArea = anchors[AnimAnchor.SideArea(view.side.index)]
                    GuessSideReactionOverlay(state.ownGuessReaction, tableViewport, sideArea)
                    GuessSideReactionOverlay(state.partnerGuessReaction, tableViewport, sideArea)
                }
                FlightsLayer(
                    state.flights, anchors, state.animationMillis, { readyFlights[it] == true },
                    onTakeoff = tableDrag::takeoff,
                ) { id ->
                    arrived[id] = true
                    // O som acompanha a chegada da carta ao destino.
                    state.flights.firstOrNull { it.id == id }?.let(SoundMap::forFlight)?.let(sound::play)
                }
                TableDragOverlay(tableDrag)
                }
                // §11 (15/12/2026) o retrato de quem bateu, crescendo da pílula dele até o centro: por baixo dos fogos
                // (que são uma camada irmã desta mesa, em `GameScreen`, por cima de tudo) — aqui dentro porque é a
                // única camada que enxerga `anchors` (a posição da pílula na tela) para calcular a origem do voo.
                goOutWinnerOverlay?.invoke { key -> anchors[key] }
                // §11.3 a mão revelada em que o jogador tocou, ampliada sobre a mesa.
                expandedHand?.takeIf { revealing }?.let { index ->
                    val cards = revealed?.hands?.getOrNull(index).orEmpty()
                    val persona = state.personas.getOrNull(index)
                    val role = SeatRole.of(view.mode, Seat(index), snapshot.viewerSeat)
                    RevealedHandOverlay(
                        cards,
                        name = persona?.callName(view.mode, role) ?: stringResource(role.nameRes()),
                        seat = index,
                        points = revealedHandPoints(state, index),
                        origin = anchors[AnimAnchor.SeatHand(index)],
                        animationMillis = state.animationMillis,
                    ) { expandedHand = null }
                }
                // §17.8 a reação de qualquer assento, no meio da tela, saindo da pílula de quem a enviou (a própria, da mão).
                state.lastReaction?.let { reaction ->
                    val own = reaction.seat == snapshot.viewerSeat
                    ReactionCenterOverlay(reaction, (if (own) anchors[AnimAnchor.OwnHand] else anchors[AnimAnchor.SeatPill(reaction.seat.index)]), state.personas.getOrNull(reaction.seat.index))
                }
                // §3.5/§6.5 troca de 3 vermelho de outro assento: anúncio no meio da tela, que some sozinho.
                state.banner?.let { SwapAnnouncement(it, view.mode, snapshot.viewerSeat, state.personas.getOrNull(it.seat.index)) }
                // A troca do próprio jogador também é só um aviso (sem botões): fecha sozinho depois do tempo de leitura.
                state.reveal?.let { reveal ->
                    SwapAnnouncement(reveal.notice, view.mode, snapshot.viewerSeat, state.personas.getOrNull(reveal.notice.seat.index))
                    LaunchedEffect(reveal.notice.id) {
                        delay(state.swapNoticeMillis)
                        events.onRevealConfirmed()
                    }
                }
                // Aviso discreto: logo acima do último toque (o dedo não o cobre e fica longe da barra do Android);
                // sem toque ainda, no fim da área. Por cima de tudo, para poder ser tocado.
                val topInsetPx = with(LocalDensity.current) { padding.calculateTopPadding().toPx() }
                val gapPx = with(LocalDensity.current) { 24.dp.toPx() }
                Box(
                    Modifier.fillMaxSize().layout { measurable, constraints ->
                        // Ocupa a área toda (sem pegar toques) e posiciona só a faixa, que mede o próprio tamanho.
                        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                        val room = (constraints.maxHeight - placeable.height).coerceAtLeast(0)
                        val y = if (snackY < 0f) room else (snackY - topInsetPx - placeable.height - gapPx).toInt().coerceIn(0, room)
                        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, y) }
                    },
                ) {
                    SnackbarHost(snackbar, Modifier.fillMaxWidth()) { data ->
                        GSnack(
                            data.visuals.message,
                            onClick = snackRefusal?.let { content -> { explainedRefusal = content; data.dismiss() } },
                            illustration = if (isShuffleSnack) MessageIllustration.Cards else MessageIllustration.Warning,
                            tone = if (isShuffleSnack) MessageTone.Info else MessageTone.Warning,
                        )
                    }
                }
            }
        }
    }
    // "Prepare-se!" (docs/telas-app.md): 1,5 s sobre a mesa já montada, antes da distribuição da 1ª partida.
    if (state.opening) com.gtranca.ui.selection.GetReadyOverlay()
    // §3.6 minijogo "distribuição certeira" (telas-app.md 3.8.2): o modal de seleção, só na tela de quem palpita —
    // por cima de tudo o mais da mesa. As reações (própria e do parceiro) são compostas dentro da mesa, antes do
    // `FlightsLayer` (acima), para ficar atrás das cartas voando; nenhuma delas bloqueia o modal seguinte (15/11/2026).
    if (onReviewContinue == null) {
        state.dealGuessPrompt?.let { prompt ->
            DealGuessModal(prompt, state.dealGuessModalResult?.correct, state.dealGuessAwaitingServer, state.dealGuessTappedNumber, events::onGuessDealNumber)
        }
    }
    }

    if (showLegend) LegendDialog(view.rules, snapshot.config.targetScore) { showLegend = false }
    detailSeat?.let { index ->
        // Achado do usuário (16/12/2026): o diálogo de detalhe (aberto pela pílula ou, para a própria mão, por
        // `HandArea`) lia a vez direto do snapshot, sem o mesmo atraso da pílula até os voos pousarem — mostrava
        // jogadas (e o naipe de 3 vermelhos) ainda não animadas. Usa a mesma fonte travada da pílula.
        val shown = state.lastTurnEvents.getOrElse(index) { snapshot.shownTurnEvents(index) }
        var reds = state.lastTurnRedThrees.getOrElse(index) { snapshot.turnRedThrees.getOrNull(index).orEmpty() }
        var after = state.lastTurnRedThreeAfter.getOrElse(index) { snapshot.turnRedThreeAfter.getOrNull(index).orEmpty() }
        // A própria vez que acabou de começar (sem jogada nem troca): mostra a vez anterior do jogador.
        val events = if (shown.isEmpty() && reds.isEmpty() && index == snapshot.viewerSeat.index) snapshot.turnEvents.getOrNull(index).orEmpty() else shown
        if (shown.isEmpty() && events.isNotEmpty()) { reds = emptyList(); after = emptyList() }
        val report = LocalSeatReport.current(index)
        if (events.isEmpty() && reds.isEmpty() && report == null) {
            if (index == snapshot.viewerSeat.index) NoOwnPlayDialog { detailSeat = null } else detailSeat = null
        } else {
            val role = SeatRole.of(view.mode, Seat(index), snapshot.viewerSeat)
            val detailPersona = state.personas.getOrNull(index)
            SeatDetailDialog(
                detailPersona,
                if (index == snapshot.viewerSeat.index) stringResource(R.string.own_last_play_title)
                else detailPersona?.callName(view.mode, role) ?: stringResource(role.nameRes()),
                events,
                reds,
                after,
                onReport = report?.let { open -> { detailSeat = null; open() } },
            ) { detailSeat = null }
        }
    }
    if (showDiscardPile) DiscardPileDialog(view.discardPile) { showDiscardPile = false }
    refusal?.let { RefusalDialog(it, LocalRefusalSettings.current.set, events::onMessageShown) }
    explainedRefusal?.let { RefusalDialog(it, LocalRefusalSettings.current.set) { explainedRefusal = null } }
    state.takeMistake?.let { mistake ->
        GMessage(
            title = stringResource(R.string.take_mistake_title),
            text = if (mistake.indicated) stringResource(mistake.reason.messageRes()) + "\n\n" + stringResource(R.string.take_mistake_tip)
            else stringResource(R.string.take_mistake_no_indication),
            illustration = MessageIllustration.Question,
            tone = MessageTone.Warning,
            confirmText = stringResource(R.string.take_mistake_options),
            onConfirm = events::onTakeMistakeOptions,
            dismissText = stringResource(R.string.close),
            onDismiss = events::onDismissTakeMistake,
            onDismissRequest = events::onDismissTakeMistake,
            modifier = Modifier.testTag("take-mistake"),
            confirmTag = "take-mistake-options",
            dismissTag = "take-mistake-close",
        )
    }
    state.planChoice?.let { options -> PlanChoiceDialog(options, view, events) }
    state.meldChoice?.let { options -> MeldChoiceDialog(options, view, events) }
    if (state.confirmDecline) {
        GMessage(
            title = stringResource(R.string.decline_title),
            text = stringResource(R.string.decline_text),
            illustration = MessageIllustration.Question,
            tone = MessageTone.Warning,
            confirmText = stringResource(R.string.decline_confirm),
            onConfirm = events::onConfirmDecline,
            dismissText = stringResource(R.string.cancel),
            onDismiss = events::onDismissDecline,
            onDismissRequest = events::onDismissDecline,
        )
    }
}

/** Menu de opções da mesa (docs/telas.md 3.8): velocidade, símbolos, desistir e o menu do anfitrião (multijogador). */
@Composable
private fun OptionsMenu(events: TableEvents, extra: (@Composable (close: () -> Unit) -> Unit)?, onLegend: () -> Unit, onOpenInventory: (() -> Unit)? = null) {
    var open by remember { mutableStateOf(false) }
    val optionsText = stringResource(R.string.table_options)
    Box {
        Box(
            Modifier
                .size(48.dp)
                .clickable(onClickLabel = optionsText, role = Role.Button) { open = true }
                .semantics { contentDescription = optionsText }
                .testTag("table-options")
                .tourTarget("table-options"),
            contentAlignment = Alignment.Center,
        ) { com.gtranca.ui.theme.GearIcon(OnTable, size = 24.dp) }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val speed = com.gtranca.ui.speed.LocalSpeedSettings.current
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(if (speed.slow) R.string.menu_speed_slow else R.string.menu_speed_normal)) },
                leadingIcon = { com.gtranca.ui.theme.OptionGlyph(if (speed.slow) com.gtranca.ui.theme.OptionIcon.SLOW else com.gtranca.ui.theme.OptionIcon.FAST) },
                onClick = { speed.toggle() },
                modifier = Modifier.heightIn(min = 48.dp).testTag("speed-toggle"),
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.legend_button)) },
                leadingIcon = { com.gtranca.ui.theme.OptionGlyph(com.gtranca.ui.theme.OptionIcon.LEGEND) },
                onClick = { open = false; onLegend() },
                modifier = Modifier.heightIn(min = 48.dp).testTag("action-legend"),
            )
            // §17.2 (09/12/2026): Inventário filtrado na modalidade desta partida, sem sair do jogo.
            if (onOpenInventory != null) {
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(stringResource(R.string.inventory_title)) },
                    leadingIcon = { com.gtranca.ui.inventory.InventoryIcon(OnTable) },
                    onClick = { open = false; onOpenInventory() },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("action-inventory"),
                )
            }
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(stringResource(R.string.action_resign)) },
                leadingIcon = { com.gtranca.ui.theme.OptionGlyph(com.gtranca.ui.theme.OptionIcon.RESIGN) },
                onClick = { open = false; events.onResign() },
                modifier = Modifier.heightIn(min = 48.dp).testTag("action-resign"),
            )
            // §16 anfitrião: os itens do menu dele no mesmo menu (os diálogos ficam fora do menu).
            if (extra != null) {
                extra { open = false }
            }
        }
    }
}

@Composable
private fun Header(
    state: GameUiState,
    events: TableEvents,
    extra: (@Composable (close: () -> Unit) -> Unit)?,
    startTour: () -> Unit,
    onMatchInfo: () -> Unit,
    onLegend: () -> Unit,
    /** docs/telas-app.md 3.8/3.21 (07/12/2026): globo girando decorativo ao lado de "Partida N · alvo X", só na
     * partida online (§18.3) — a mesma tela serve partidas locais, que não o mostram. */
    online: Boolean = false,
    /** §17.2 (09/12/2026): item **Abrir Inventário** no menu Opções; `null` esconde o item. */
    onOpenInventory: (() -> Unit)? = null,
) {
    val snapshot = state.snapshot
    val view = snapshot.view
    val other = view.mode.sides.first { it != view.side }
    val resignText = stringResource(R.string.action_resign)
    val matchInfoText = stringResource(R.string.match_info_open)
    // Linha dos ícones (docs/telas.md 3.8): "Partida N · alvo X" à esquerda; à direita, todos no tamanho da engrenagem:
    // valor em jogo, saldo, Wi-Fi, tour, som e engrenagem. Embaixo, o placar.
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // O brasão do salão sobre "Partida N · alvo X" (cabe na altura dos ícones, sem aumentar o cabeçalho).
        Column(
            Modifier.weight(1f)
                .clickable(onClickLabel = matchInfoText, role = Role.Button, onClick = onMatchInfo)
                .testTag("match-info-open"),
        ) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(R.drawable.home_crest), null,
                Modifier.height(22.dp).aspectRatio(640f / 298f).testTag("header-crest"),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                com.gtranca.ui.theme.FitText(
                    stringResource(R.string.table_round, snapshot.roundNumber) + " · " + stringResource(R.string.table_target, snapshot.config.targetScore),
                    MaterialTheme.typography.labelMedium.copy(color = OnTable.copy(alpha = 0.85f)),
                    Modifier.weight(1f),
                    minFontSp = 8,
                )
                if (online) {
                    com.gtranca.ui.theme.AnimatedGlobe(size = 16.dp, modifier = Modifier.padding(start = 4.dp).testTag("online-title-globe"))
                }
            }
        }
        // §14.6, §16.13 total em jogo: a aposta de todos os assentos.
        val seats = view.mode.seatsInPlayOrder(snapshot.viewerSeat).size
        if (snapshot.config.stake > 0) {
            HeaderStat(R.drawable.money_stack_small, snapshot.config.stake * seats, stringResource(R.string.table_pot_desc, snapshot.config.stake * seats), "table-pot")
        }
        com.gtranca.ui.theme.LocalCoinBalance.current?.let { balance ->
            HeaderStat(R.drawable.coin_bag_small, balance, stringResource(R.string.coins_balance, balance), "coin-balance")
        }
        // §16, 3.14 botão de Wi-Fi, no tamanho da engrenagem.
        LocalTableWifi.current?.let { wifi -> TableWifiButton(wifi.on, wifi.onToggle) }
        com.gtranca.ui.tour.TourButton(startTour, OnTable)
        SoundButton(OnTable)
        // Opções (engrenagem): velocidade, legenda, Inventário, desistir e, no anfitrião, o menu dele; só o som fica fora.
        OptionsMenu(events, extra, onLegend, onOpenInventory)
    }
    // Com o b4, o placar do b4 (sob o cabeçalho) toma o lugar desta pílula (§17.11.1).
    if (com.gtranca.engine.BoosterCatalog.SCOREBOARD !in state.boosters) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier.weight(1f)
                .clickable(onClickLabel = matchInfoText, role = Role.Button, onClick = onMatchInfo),
        ) {
            Text(
                stringResource(
                    R.string.score_line,
                    shortSideName(view.mode, view.side, view.side),
                    plainPoints(snapshot.totals[view.side.index]),
                    plainPoints(snapshot.totals[other.index]),
                    shortSideName(view.mode, other, view.side),
                ),
                color = TableAccent,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = TabularNums),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .background(GColors.Midnight.copy(alpha = 0.7f), CircleShape)
                    .border(1.dp, GColors.Gold.copy(alpha = 0.6f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 1.dp)
                    .testTag("score").tourTarget("score"),
            )
        }
    }
    }
}

/** Ícone do cabeçalho no tamanho da engrenagem (48 dp, imagem de 24 dp) com o número embaixo. */
@Composable
private fun HeaderStat(icon: Int, value: Int, description: String, tag: String) {
    Column(
        Modifier
            .size(48.dp)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .testTag(tag)
            .tourTarget(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(icon), null, Modifier.size(24.dp))
        Text(
            value.toString(),
            color = GColors.Gold,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            lineHeight = 11.sp,
            maxLines = 1,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TabularNums),
        )
    }
}

/** §16, 3.14 Wi-Fi do jogo na mesa: o mesmo tamanho e estilo da engrenagem (riscado quando desligado). */
@Composable
private fun TableWifiButton(on: Boolean, onToggle: () -> Unit) {
    val description = stringResource(if (on) R.string.mp_wifi_on_desc else R.string.mp_wifi_off_desc)
    Box(
        Modifier
            .size(48.dp)
            .clickable(onClickLabel = description, role = Role.Switch, onClick = onToggle)
            .semantics { contentDescription = description }
            .testTag("table-wifi"),
        contentAlignment = Alignment.Center,
    ) { com.gtranca.ui.theme.WifiIcon(if (on) GColors.Gold else OnTable, crossed = !on, size = 24.dp) }
}

/**
 * Os outros assentos, lado a lado como se vê da mesa: adversário à esquerda, parceiro e adversário à direita (em
 * duplas; sem espaço, o parceiro fica numa linha e os adversários na de baixo). De cada um, a mão como cartas
 * viradas (nunca as cartas, nem as do parceiro), a quantidade, se está pensando e a última jogada em símbolos.
 */
@Composable
private fun SeatsPanel(state: GameUiState, onSeatClick: (Int) -> Unit) {
    val snapshot = state.snapshot
    val mode = snapshot.view.mode
    val others = otherSeatsLeftToRight(mode, snapshot.viewerSeat)
    if (mode != GameMode.DUPLAS) {
        others.forEach { SeatPill(state, it, Modifier.fillMaxWidth(), onSeatClick, minHeight = 64.dp) }
        return
    }
    val left = others[0]
    val partner = others[1]
    val right = others[2]
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 340.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                listOf(left, partner, right).forEach { SeatPill(state, it, Modifier.weight(1f), onSeatClick) }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SeatPill(state, partner, Modifier.fillMaxWidth(), onSeatClick)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SeatPill(state, left, Modifier.weight(1f), onSeatClick)
                    SeatPill(state, right, Modifier.weight(1f), onSeatClick)
                }
            }
        }
    }
}

@Composable
private fun SeatPill(state: GameUiState, seat: Seat, modifier: Modifier, onSeatClick: (Int) -> Unit, minHeight: Dp = 84.dp) {
    val snapshot = state.snapshot
    val view = snapshot.view
    val role = SeatRole.of(view.mode, seat, snapshot.viewerSeat)
    // §16.6 no multijogador a vez de um humano remoto também é destacada.
    val thinking = snapshot.thinkingSeat == seat ||
        (state.remoteTurns && snapshot.thinkingSeat == null && view.phase != Phase.FINISHED && view.currentSeat == seat)
    // telas-app.md 3.8.1 R12 (25/11/2026): a pílula começa em zero na distribuição (inclusive durante os palpites do
    // §3.6, antes de qualquer voo existir) e cresce conforme cada carta pousa (heldBack).
    val handSize = if (state.isDealGuessing) 0 else (view.handSizes[seat.index] - state.heldBack.getOrDefault(seat.index, 0)).coerceAtLeast(0)
    val handText = countText(R.plurals.opponent_hand, R.string.opponent_hand_zero, handSize)
    val countText = countText(R.plurals.card_count, R.string.card_count_zero, handSize)
    val thinkingText = stringResource(R.string.seat_thinking)
    // telas-app.md R13: atrasado até os voos da jogada pousarem (preenchido em `TableScreenContent`).
    val events = state.lastTurnEvents.getOrElse(seat.index) { snapshot.shownTurnEvents(seat.index) }
    // Achado do usuário (16/12/2026): mesmo atraso para os 3 vermelhos baixados na vez (ver `redThreePendingSeats`).
    val turnReds = state.lastTurnRedThrees.getOrElse(seat.index) { snapshot.turnRedThrees.getOrNull(seat.index).orEmpty() }
    val shape = RoundedCornerShape(Corner.sm)
    val detailHint = stringResource(R.string.seat_detail_hint)
    val canReport = LocalSeatReport.current(seat.index) != null // §18.14
    // §3.6 reação reduzida do palpite da distribuição certeira (telas-app.md 3.8.2): confete + borda dourada no acerto,
    // tremor curto no erro; também aparece no próprio aparelho (feedback geral, "não custa mostrar sempre").
    val dealGuessReaction = state.dealGuessPills[seat.index]
    val dealGuessShake = dealGuessShakeOffset(dealGuessReaction)
    Box(modifier) {
    Column(
        Modifier
            .heightIn(min = minHeight)
            .clip(shape)
            .clickable(enabled = events.isNotEmpty() || showsTurnRedThreeBadge(handSize, turnReds) || canReport, onClickLabel = detailHint, role = Role.Button) { onSeatClick(seat.index) }
            .background(GColors.Indigo.copy(alpha = if (thinking) 0.95f else 0.75f), shape)
            .border(
                if (thinking || dealGuessReaction?.correct == true) 2.dp else 1.dp,
                if (dealGuessReaction?.correct == true) GColors.Gold else if (thinking) TableAccent else GColors.Gold.copy(alpha = 0.3f),
                shape,
            )
            .graphicsLayer { translationX = dealGuessShake }
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .anchor(AnimAnchor.SeatPill(seat.index))
            .testTag("seat-${seat.index}"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            // §14.1, §14.5 avatar discreto e nome abreviado; o personagem já está na sua posição, então só o parceiro
            // leva legenda (sem personagem, o papel de sempre).
            val persona = state.personas.getOrNull(seat.index)
            if (persona != null) {
                GMedallion(Modifier.size(36.dp), active = thinking) { PersonaAvatar(persona, 30.dp, animate = state.animationMillis > 0, holdingCards = !thinking) }
            }
            Column(Modifier.weight(1f)) {
                if (persona != null) {
                    Text(
                        persona.shortName,
                        color = OnTable,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (persona != null && role == SeatRole.PARTNER) {
                    // Pílula estreita: o rótulo "Parceiro" diminui até caber (nunca "Parcei…").
                    com.gtranca.ui.theme.FitText(
                        stringResource(role.pillNameRes()),
                        MaterialTheme.typography.labelMedium.copy(color = TableAccent),
                        Modifier.testTag("seat-partner-label"),
                        minFontSp = 8,
                    )
                } else if (persona == null) {
                    Text(
                        stringResource(role.pillNameRes()),
                        color = OnTable,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            LocalHostSignal.current?.takeIf { it.first == seat }?.let { (_, bars) ->
                val signalText = androidx.compose.ui.res.pluralStringResource(R.plurals.host_signal, bars, bars)
                Box(Modifier.semantics { contentDescription = signalText }.testTag("host-signal")) {
                    com.gtranca.ui.theme.SignalIcon(bars, TableAccent, size = 16.dp)
                }
            }
            if (thinking) {
                CircularProgressIndicator(
                    Modifier.size(14.dp).semantics { contentDescription = thinkingText }.testTag("seat-thinking-${seat.index}"),
                    color = TableAccent,
                    strokeWidth = 2.dp,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // Mão representada: uma carta virada por carta, compactadas para caber na largura.
            // §11.3 depois do fim da partida, com a regra ligada: abertas no mesmo lugar, e um toque as amplia.
            val revealed = LocalRevealedHands.current
            val openHand = revealed?.hands?.getOrNull(seat.index).orEmpty()
            val handDescription = if (openHand.isEmpty()) handText else {
                val names = mutableListOf<String>()
                for (card in openHand) names += com.gtranca.ui.cards.cardDescription(card)
                stringResource(R.string.revealed_hand, names.joinToString(", "))
            }
            HiddenHand(
                handSize,
                seat.index,
                Modifier.weight(1f)
                    .then(
                        if (revealed == null || openHand.isEmpty()) Modifier
                        else Modifier.clickable(onClickLabel = stringResource(R.string.revealed_hand_expand), role = Role.Button) { revealed.onExpand(seat.index) },
                    )
                    .semantics { contentDescription = handDescription }.testTag("seat-hand-${seat.index}"),
            )
            GCounterPill(
                handSize.toString(),
                Modifier.semantics { contentDescription = countText }.testTag("seat-hand-size-${seat.index}"),
                icon = { CardsGlyph(TableAccent) },
            )
        }
        // §11.3, §17.11 com o b4, o valor da mão revelada logo abaixo das cartas.
        if (LocalRevealedHands.current != null) revealedHandPoints(state, seat.index)?.let { HandPointsLabel(it, seat.index) }
        val turnRedsAfter = state.lastTurnRedThreeAfter.getOrElse(seat.index) { snapshot.turnRedThreeAfter.getOrNull(seat.index).orEmpty() }
        // §3.5/3.8.1 R8 a troca de 3 vermelho do início da vez já aparece antes da compra — exceto na abertura da
        // rodada (achado do usuário, 26/11/2026): ali espera o mesmo gate de R12 (a mão daquele assento já saiu de
        // zero na tela), senão a troca automática do motor aparece antes mesmo da distribuição acontecer.
        if (events.isNotEmpty() || showsTurnRedThreeBadge(handSize, turnReds)) {
            LastTurnSymbols(events, Modifier.testTag("seat-last-turn-${seat.index}"), turnReds, turnRedsAfter)
        }
    }
    // §3.6 confete reduzido sobre a pílula, só no acerto (telas-app.md 3.8.2): reaproveita o padrão pequeno de CharacterPortrait.kt.
    if (dealGuessReaction?.correct == true) {
        com.gtranca.ui.persona.PoseEffectOverlay(
            com.gtranca.ui.persona.PoseEffect.CONFETTI,
            cycleMillis = 1200,
            modifier = Modifier.matchParentSize().clip(shape).testTag("deal-guess-pill-burst"),
        )
    }
    if (dealGuessReaction?.correct == false) {
        Box(Modifier.matchParentSize().testTag("deal-guess-pill-shake"))
    }
    // §3.6 (15/11/2026) selos permanentes do palpite (até o fim da partida, junto da reação transitória acima, não
    // no lugar dela) — no canto para não truncar o nome/mão numa pílula estreita (duplas, 360dp).
    DealGuessBadges(snapshot.view.dealGuess, seat, Modifier.align(Alignment.TopEnd).padding(2.dp))
    }
}

/**
 * Os outros assentos (sem o jogador) na mesma ordem visual esquerda → direita das pílulas (acima): em duplas,
 * adversário esquerdo, parceiro, adversário direito — a ordem de turno (`seatsInPlayOrder`) começa pelo adversário
 * direito (quem joga logo depois de você, §4.2), então não dá pra usá-la direto sem inverter esquerda e direita.
 */
private fun otherSeatsLeftToRight(mode: GameMode, viewerSeat: Seat): List<Seat> {
    val raw = mode.seatsInPlayOrder(viewerSeat).drop(1)
    if (mode != GameMode.DUPLAS) return raw
    val byRole = raw.associateBy { SeatRole.of(mode, it, viewerSeat) }
    return listOf(byRole.getValue(SeatRole.LEFT_OPPONENT), byRole.getValue(SeatRole.PARTNER), byRole.getValue(SeatRole.RIGHT_OPPONENT))
}

/**
 * Barra fixa e compacta (telas-app.md 3.8, pedido do usuário, 27/11/2026) com os mesmos outros assentos das
 * pílulas reais, resumidos: aparece sobre a mesa quando ela rola e as pílulas de verdade saem da área visível.
 */
@Composable
private fun MinimizedSeatsBar(state: GameUiState, modifier: Modifier = Modifier, onSeatClick: (Int) -> Unit) {
    val snapshot = state.snapshot
    val others = otherSeatsLeftToRight(snapshot.view.mode, snapshot.viewerSeat)
    Row(
        modifier
            .background(GColors.Indigo.copy(alpha = 0.95f))
            .border(1.dp, GColors.Gold.copy(alpha = 0.4f))
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag("seats-pinned"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        others.forEach { seat -> MinimizedSeatPill(state, seat, Modifier.weight(1f), onSeatClick) }
    }
}

/** Uma pílula de [MinimizedSeatsBar]: avatar, nome e contador — sem a mão representada nem os símbolos da vez. */
@Composable
private fun MinimizedSeatPill(state: GameUiState, seat: Seat, modifier: Modifier, onSeatClick: (Int) -> Unit) {
    val snapshot = state.snapshot
    val view = snapshot.view
    val role = SeatRole.of(view.mode, seat, snapshot.viewerSeat)
    val thinking = snapshot.thinkingSeat == seat ||
        (state.remoteTurns && snapshot.thinkingSeat == null && view.phase != Phase.FINISHED && view.currentSeat == seat)
    val handSize = if (state.isDealGuessing) 0 else (view.handSizes[seat.index] - state.heldBack.getOrDefault(seat.index, 0)).coerceAtLeast(0)
    val countText = countText(R.plurals.card_count, R.string.card_count_zero, handSize)
    val persona = state.personas.getOrNull(seat.index)
    val name = persona?.shortName ?: stringResource(role.pillNameRes())
    val detailHint = stringResource(R.string.seat_detail_hint)
    // Pedido do usuário (27/11/2026): fundo e borda próprios, mais escuros que a barra, pra separar visualmente
    // onde uma pílula acaba e a próxima começa (antes só o espaço entre elas, confuso com nome/foto à esquerda
    // e contador à direita).
    val shape = RoundedCornerShape(Corner.sm)
    Row(
        modifier
            .clip(shape)
            .background(GColors.Midnight.copy(alpha = 0.6f), shape)
            .border(1.dp, GColors.Gold.copy(alpha = 0.35f), shape)
            .clickable(onClickLabel = detailHint, role = Role.Button) { onSeatClick(seat.index) }
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .testTag("seat-pinned-${seat.index}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (persona != null) {
            GMedallion(Modifier.size(22.dp), active = thinking) { PersonaAvatar(persona, 18.dp, animate = false, holdingCards = !thinking) }
        }
        Text(
            name,
            color = OnTable,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (thinking) {
            CircularProgressIndicator(Modifier.size(10.dp), color = TableAccent, strokeWidth = 1.5.dp)
        }
        GCounterPill(
            handSize.toString(),
            Modifier.semantics { contentDescription = countText },
            icon = { CardsGlyph(TableAccent, glyphSize = 10.dp) },
        )
    }
}

/** §3.6 deslocamento horizontal (px) do tremor da pílula no erro do palpite (telas-app.md 3.8.2): curto, amortecido. */
@Composable
private fun dealGuessShakeOffset(reaction: DealGuessPillReaction?): Float {
    val offset = remember { androidx.compose.animation.core.Animatable(0f) }
    val amplitude = with(LocalDensity.current) { 6.dp.toPx() }
    LaunchedEffect(reaction?.id) {
        if (reaction != null && !reaction.correct) {
            offset.snapTo(0f)
            offset.animateTo(
                0f,
                animationSpec = androidx.compose.animation.core.keyframes {
                    durationMillis = 400
                    0f at 0
                    amplitude at 60
                    -amplitude at 140
                    (amplitude * 0.5f) at 220
                    (-amplitude * 0.5f) at 300
                    0f at 400
                },
            )
        }
    }
    return offset.value
}

/** Nome curto do assento para a pílula (cabe em um terço da largura). */
@StringRes
private fun SeatRole.pillNameRes(): Int = when (this) {
    SeatRole.LEFT_OPPONENT -> R.string.seat_left_short
    SeatRole.RIGHT_OPPONENT -> R.string.seat_right_short
    else -> nameRes()
}

/**
 * §11.3 mãos reveladas nesta mesa final, por assento ([hands]; vazia a do próprio jogador), o relógio da virada ([clock]) e a
 * que está ampliada ([expanded], que some da pílula enquanto isso).
 */
private class RevealedHands(val hands: List<List<Card>>, val clock: androidx.compose.runtime.State<Float>, val expanded: Int?, val onExpand: (Int) -> Unit)

private val LocalRevealedHands = androidx.compose.runtime.compositionLocalOf<RevealedHands?> { null }

/** §11.3, §17.11 valor (§12.2) da mão do assento [seat] depois do fim da partida: só com a regra ligada e o b4 no jogo do jogador. */
private fun revealedHandPoints(state: GameUiState, seat: Int): Int? {
    val view = state.snapshot.view
    if (view.revealedHands.isEmpty() || com.gtranca.engine.BoosterCatalog.SCOREBOARD !in state.boosters) return null
    val hand = if (seat == view.seat.index) view.hand else view.revealedHands.getOrNull(seat) ?: return null
    return com.gtranca.engine.handPoints(hand, view.rules)
}

/** [count] cartas viradas sobrepostas; o passo encolhe (até 2dp) para nunca passar da largura disponível. */
@Composable
private fun HiddenHand(count: Int, seat: Int, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.height(CardSize.TINY.height)) {
        if (count == 0) return@BoxWithConstraints
        val size = CardSize.TINY
        val step = if (count == 1) 0.dp else ((maxWidth - size.width) / (count - 1)).coerceIn(2.dp, 9.dp)
        // Altura fixa: a posição continua certa mesmo sem cartas dentro (§11.3, enquanto a mão está ampliada).
        Box(Modifier.width(size.width + step * (count - 1)).height(size.height).anchor(AnimAnchor.SeatHand(seat))) {
            val revealed = LocalRevealedHands.current
            val open = revealed?.hands?.getOrNull(seat).orEmpty()
            if (revealed == null || open.size != count) {
                repeat(count) { i -> CardBack(Modifier.offset(x = step * i), size = size, describe = false) }
            } else if (revealed.expanded != seat) {
                open.forEachIndexed { i, card -> FlippingCard(card, i, count, revealed.clock, Modifier.offset(x = step * i)) }
            }
        }
    }
}

/**
 * §6.7 / §14.2 `openWithMinCardsPastHalfScore`: valor exigido para o lado [side] abrir esta partida, só
 * enquanto ele ainda não abriu (`view.openingPending`); `null` sem a regra ligada ou já aberto.
 */
private fun openingMinCardsFor(view: PlayerView, side: Int): Int? =
    view.openingMinCards.getOrNull(side).takeIf { view.openingPending.getOrElse(side) { false } }

@Composable
private fun SideArea(
    side: Int,
    flashes: List<CanastaFlash>,
    animationMillis: Long,
    title: String,
    melds: List<TableMeld>,
    redThrees: List<Card>,
    onMeldClick: ((MeldId) -> Unit)?,
    sideTag: String,
    targetMeld: MeldId? = null,
    addable: Set<MeldId> = emptySet(),
    /** §17.6 b1 Green-LED: conjuntos que aceitariam o topo do lixo agora (ver `GameUiState.discardAddableMelds`) —
     * só o lado do próprio jogador recebe este destaque (só ele pode pegar o lixo). */
    discardAddable: Set<MeldId> = emptySet(),
    onNewMeld: (() -> Unit)? = null,
    scoreboard: Boolean = false,
    mortoTaken: Boolean = false,
    /** §3.6 bônus da distribuição certeira, somado ao total ao vivo deste lado (`view.dealGuess`/`view.mode`). */
    dealGuess: com.gtranca.engine.model.DealGuess?,
    mode: com.gtranca.engine.model.GameMode,
    /** O lado do próprio jogador (16/11/2026): só ele mostra o destaque de arrasto em cima — os ids de conjunto
     * se repetem entre os lados (cada um numera os seus a partir de 0), então sem isso o lado do adversário
     * também acenderia por coincidência de número. */
    ownSide: Int,
    /** telas-app.md 3.8 (27/11/2026): mesa com muitos jogos — encolhe os conjuntos na vertical (`shouldCompactMelds`). */
    compact: Boolean = false,
    /** §6.7 / §14.2 `openWithMinCardsPastHalfScore`: valor exigido para abrir, só enquanto este lado ainda não
     * abriu esta partida (`view.openingPending`); `null` sem a regra ou já aberto (telas-app.md 3.8.3). */
    needsOpening: Int? = null,
) {
    // Destaque pulsante dos jogos que recebem a seleção (e do conjunto vazio).
    val glow = if (addable.isEmpty() && onNewMeld == null) 0f else {
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "addable")
        t.animateFloat(0.35f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(600), androidx.compose.animation.core.RepeatMode.Reverse), label = "addable-glow").value
    }
    val rules = LocalTableRules.current
    val landing = LocalLanding.current
    // §17.11 o total só muda quando nada do lado está voando (a jogada pousou).
    val tableTotal = if (!scoreboard) null else settledValue(
        com.gtranca.engine.tablePoints(melds.map { it.meld }, redThrees.size, mortoTaken, rules),
        settled = melds.none { m -> m.meld.cards.any { it in landing } } && redThrees.none { it in landing },
    )
    // §3.6 o bônus da distribuição certeira já resolvido soma aqui fora, sem esperar nenhuma carta pousar.
    val total = tableTotal?.let { liveSideTotal(it, dealGuess, mode, com.gtranca.engine.model.Side(side), rules) }
    Column(
        Modifier.fillMaxWidth()
            .background(GColors.Midnight.copy(alpha = 0.28f), RoundedCornerShape(Corner.sm))
            .border(1.dp, GColors.Gold.copy(alpha = 0.3f), RoundedCornerShape(Corner.sm))
            .anchor(AnimAnchor.SideArea(side))
            .padding(horizontal = Spacing.sm, vertical = 4.dp)
            .testTag("side-$sideTag"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TableAccent, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
            // §6.7 lado que ainda não abriu esta partida (telas-app.md 3.8.3): pílula vermelha com o valor exigido.
            needsOpening?.let { minCards ->
                Text(
                    stringResource(R.string.opening_pending_badge, minCards),
                    Modifier.padding(end = 4.dp)
                        .background(GColors.Ruby.copy(alpha = 0.22f), RoundedCornerShape(50))
                        .border(1.dp, GColors.Ruby, RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 1.dp)
                        .testTag("opening-pending-$sideTag"),
                    color = GColors.Ruby,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
            // Alvo dos 3 vermelhos que chegam (§6.5), mesmo antes do primeiro.
            Spacer(Modifier.size(1.dp).anchor(AnimAnchor.RedThrees(side)))
            if (redThrees.isNotEmpty()) {
                Text(
                    stringResource(R.string.red_threes, redThrees.size),
                    color = OnTable,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(end = 4.dp),
                )
                Row(Modifier.testTag("red-threes-$sideTag")) {
                    redThrees.forEach { card ->
                        // Animação simples ao chegar à mesa (depois do "Baixar 3 vermelho").
                        val visible = remember(card) { MutableTransitionState(false).apply { targetState = true } }
                        AnimatedVisibility(visible, enter = fadeIn() + scaleIn(initialScale = 1.6f)) {
                            PlayingCard(
                                card,
                                Modifier.padding(start = 2.dp).anchor(AnimAnchor.RedThreeCard(side, card)).alpha(if (card in LocalLanding.current) 0f else 1f),
                                // telas-app.md 3.8 (pedido do usuário, 27/11/2026): encolhe junto com os jogos baixados.
                                size = if (compact) CardSize.COMPACT else CardSize.SMALL,
                            )
                        }
                    }
                }
            }
            total?.let { points ->
                Text(
                    signedPoints(points),
                    Modifier.padding(start = 6.dp)
                        .background(GColors.Midnight.copy(alpha = 0.7f), RoundedCornerShape(50))
                        .border(1.dp, GColors.Gold, RoundedCornerShape(50))
                        .padding(horizontal = 8.dp, vertical = 1.dp)
                        .testTag("table-score-$sideTag"),
                    color = if (points < 0) NegativePoints else GColors.Gold,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        // 16/11/2026: o arrasto até a mesa destaca mais forte o alvo que está por cima agora, além do brilho
        // pulsante de "alvo possível" (que já vale para qualquer um dos jeitos de baixar, tocar ou arrastar).
        // Só no lado do próprio jogador: ver o porquê em [ownSide].
        val ownDragPayload = if (side == ownSide) LocalTableDrag.current?.payload else null
        val hoveredTarget = ownDragPayload?.target
        // 17/11/2026 (pedido do usuário): com o arrasto ativo, o brilho pulsante comum (liga em TODOS os jogos
        // que aceitam a seleção) apaga — senão, no pico do pulso ele fica indistinguível do destaque de
        // `hovering`, e o jogador não sabe qual conjunto vai receber a solta se dois estiverem perto.
        val dragActive = ownDragPayload != null
        if (melds.isEmpty() && onNewMeld == null) {
            Text(stringResource(R.string.no_melds), color = OnTable, style = MaterialTheme.typography.bodySmall)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                melds.forEach { meld ->
                    val canAdd = meld.id in addable
                    MeldView(
                        side,
                        meld,
                        onMeldClick,
                        Modifier.anchor(AnimAnchor.Meld(side, meld.id.value)).testTag("meld-$sideTag-${meld.id.value}")
                            .then(if (canAdd) Modifier.testTag("meld-addable-${meld.id.value}") else Modifier),
                        flash = flashes.lastOrNull { it.side == side && it.meldId == meld.id.value },
                        animationMillis = animationMillis,
                        targeted = meld.id == targetMeld,
                        addGlow = if (canAdd && !dragActive) glow else 0f,
                        hovering = hoveredTarget == DropTarget.Meld(meld.id.value),
                        points = if (!scoreboard) null else settledValue(
                            com.gtranca.engine.meldPoints(meld.meld, rules),
                            settled = meld.meld.cards.none { it in landing },
                            key = meld.id,
                        ),
                        scoreTag = "meld-score-${meld.id.value}",
                        discardDot = meld.id in discardAddable,
                        compact = compact,
                    )
                }
                // 0.35f (não 0f) com o arrasto ativo: é o piso do próprio pulso — zerar apagaria o único
                // contorno do "Novo jogo" (a borda tracejada), que some inteiro em qualquer arrasto, até um
                // simples reordenar dentro da mão (achado do `advisor`).
                onNewMeld?.let { NewMeldSlot(if (dragActive) 0.35f else glow, hoveredTarget == DropTarget.NewMeld, Modifier.anchor(AnimAnchor.NewMeldSlot(side)), it) }
            }
        }
    }
}

/** Conjunto vazio (contorno tracejado): tocar, ou soltar a seleção arrastada até aqui, baixa como conjunto novo. */
@Composable
private fun NewMeldSlot(glow: Float, hovering: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(R.string.new_meld_slot)
    val color = if (hovering) GColors.Gold else GColors.Gold.copy(alpha = glow)
    Box(
        modifier
            .size(width = 96.dp, height = 70.dp)
            // 17/11/2026: fundo tingido só no `hovering` — um destaque que o brilho pulsante (que só colore a
            // borda tracejada) nunca produz, pra não ficar igual ao pico do pulso.
            .background(if (hovering) GColors.Gold.copy(alpha = 0.22f) else Color.Transparent, RoundedCornerShape(6.dp))
            .drawBehind {
                drawRoundRect(
                    color,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 2.dp.toPx(),
                        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                    ),
                )
            }
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick)
            .testTag("new-meld-slot"),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = GColors.Gold, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MeldView(
    side: Int,
    tableMeld: TableMeld,
    onClick: ((MeldId) -> Unit)?,
    modifier: Modifier,
    flash: CanastaFlash? = null,
    animationMillis: Long = 0,
    targeted: Boolean = false,
    addGlow: Float = 0f,
    /** O arrasto até a mesa está bem em cima deste conjunto agora (16/11/2026): destaque no máximo, mais forte
     * que o brilho pulsante de "alvo possível" ([addGlow]). */
    hovering: Boolean = false,
    points: Int? = null,
    scoreTag: String = "",
    /** §17.6 b1 Green-LED: este conjunto aceitaria o topo do lixo agora. */
    discardDot: Boolean = false,
    /** telas-app.md 3.8 (27/11/2026): mostra as cartas em [CardSize.COMPACT] em vez de [CardSize.SMALL]. */
    compact: Boolean = false,
) {
    // §7 canastra fechada agora: pulso curto (limpa em dourado, suja em bronze). [animationMillis] já vem
    // escalado; se o destaque for removido no meio, o pulso volta a 0 (nunca fica preso maior/colorido).
    val pulse = remember(tableMeld.id) { Animatable(0f) }
    LaunchedEffect(flash?.id) {
        if (flash == null || animationMillis <= 0) {
            pulse.snapTo(0f)
            return@LaunchedEffect
        }
        try {
            val half = animationMillis.toInt().coerceAtLeast(1)
            pulse.animateTo(1f, tween(half))
            pulse.animateTo(0f, tween(half))
        } finally {
            withContext(NonCancellable) { pulse.snapTo(0f) }
        }
    }
    val meld = tableMeld.meld
    val canasta = meld.isCanasta()
    val label = when {
        !canasta -> null
        LocalTableRules.current.noWilds -> stringResource(R.string.canasta_plain)
        meld.isClean -> stringResource(R.string.canasta_clean)
        else -> stringResource(R.string.canasta_dirty)
    }
    val borderColor = when {
        hovering -> GColors.Gold // o arrasto está em cima, vai receber a solta agora
        targeted -> GColors.Gold // indicado para receber o topo do lixo
        addGlow > 0f -> GColors.Gold.copy(alpha = addGlow) // recebe todas as cartas selecionadas
        canasta && meld.isClean -> GColors.CanastraClean
        canasta -> GColors.CanastraDirty
        onClick != null -> OnTable.copy(alpha = 0.6f) // tocável para acrescentar
        else -> Color.Transparent
    }
    val descriptions = meld.cards.map { cardDescription(it) }
    val description = stringResource(R.string.meld_description, descriptions.joinToString(", ")) +
        (label?.let { ". $it" } ?: "") +
        (if (discardDot) ". " + stringResource(R.string.meld_discard_addable) else "")
    val flashColor = if (flash?.clean == true) GColors.Gold else GColors.CanastraDirtyFlash
    Box {
    Column(
        modifier
            .graphicsLayer {
                val grow = 1f + 0.08f * pulse.value
                scaleX = grow
                scaleY = grow
            }
            .semantics { canastaPulse = pulse.value }
            .heightIn(min = if (compact) 42.dp else 48.dp)
            // 17/11/2026: `hovering` tinge o fundo (destaque que o brilho pulsante, só na borda, nunca produz),
            // mais forte que o pulso do flash de canastra, que fica suprimido enquanto o arrasto estiver em cima.
            .background(if (hovering) GColors.Gold.copy(alpha = 0.22f) else flashColor.copy(alpha = 0.45f * pulse.value), RoundedCornerShape(Corner.xs))
            .border(BorderStroke(if (hovering) 4.dp else if (targeted || addGlow > 0f) 3.dp else 2.dp, borderColor), RoundedCornerShape(Corner.xs))
            .then(if (onClick != null) Modifier.clickable { onClick(tableMeld.id) } else Modifier)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                selected = targeted
            }
            .padding(3.dp),
    ) {
        OverlappedCards(
            meld.cards,
            step = 14.dp,
            size = if (compact) CardSize.COMPACT else CardSize.SMALL,
            anchorFor = { AnimAnchor.MeldCard(side, tableMeld.id.value, it) },
        )
        if (label != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                CanastaSeal(meld.isClean, borderColor, pulse.value, Modifier.size(12.dp))
                Text(label, color = borderColor, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
    // §17.6 b1 Green-LED: ponto verde no canto livre (oposto ao valor do b4, se os dois estiverem ligados).
    if (discardDot) {
        Canvas(
            Modifier
                .align(if (points != null) Alignment.TopStart else Alignment.TopEnd)
                .offset(x = if (points != null) (-4).dp else 4.dp, y = (-6).dp)
                .size(12.dp)
                .testTag("meld-discard-dot-${tableMeld.id.value}"),
        ) { drawCircle(GColors.CardPlayableMark) }
    }
    // §17.11 b4 Placar: o valor do conjunto no canto superior direito.
    points?.let {
        Text(
            "$it",
            Modifier.align(Alignment.TopEnd)
                .offset(x = 4.dp, y = (-6).dp)
                .background(GColors.Midnight, RoundedCornerShape(6.dp))
                .border(1.dp, GColors.Gold.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                .padding(horizontal = 3.dp)
                .testTag(scoreTag),
            color = GColors.Champagne,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
    }
}

/** Vermelho-claro dos totais negativos do placar (§17.11). */
internal val NegativePoints = Color(0xFFFF8A80)

/** "−95" com o sinal de menos tipográfico; positivos sem sinal. */
internal fun signedPoints(points: Int): String = if (points < 0) "−${-points}" else "$points"

/**
 * §17.11 o último [value] visto com [settled] (nada voando); `null` até a primeira vez, para um conjunto novo não mostrar
 * o valor antes de as cartas pousarem.
 */
@Composable
private fun settledValue(value: Int, settled: Boolean, key: Any? = null): Int? {
    var shown by remember(key) { mutableStateOf<Int?>(null) }
    if (settled && shown != value) shown = value
    return shown
}

/**
 * §17.11.1 a barra de progressão com os totais da mesa (§17.11) de cada lado, que mudam quando a jogada pousa. A escala
 * vive no [LocalScoreBar] (sobrevive à troca para a mesa final); sem ele, numa barra local.
 */
@Composable
private fun TableScoreBar(state: GameUiState, modifier: Modifier = Modifier) {
    val view = state.snapshot.view
    val rules = LocalTableRules.current
    val landing = LocalLanding.current
    val holder = LocalScoreBar.current ?: remember { ScoreBarHolder() }
    val opponentSide = view.mode.sides.first { it != view.side }
    @Composable
    fun total(side: com.gtranca.engine.model.Side): Int? {
        val melds = view.tables[side.index].melds
        val redThrees = state.redThrees[side.index]
        val tableTotal = settledValue(
            com.gtranca.engine.tablePoints(melds.map { it.meld }, redThrees.size, view.hasTakenMorto(side), rules),
            settled = melds.none { m -> m.meld.cards.any { it in landing } } && redThrees.none { it in landing },
        )
        // §3.6 o bônus da distribuição certeira já resolvido soma aqui fora, sem esperar nenhuma carta pousar
        // (ele não depende de carta nenhuma): a mesa pode estar vazia e o total já refletir o palpite certo.
        return tableTotal?.let { liveSideTotal(it, view.dealGuess, view.mode, side, rules) }
    }
    fun personas(side: com.gtranca.engine.model.Side): List<com.gtranca.game.Persona> {
        // O jogador (ou o adversário mais próximo na vez) primeiro: é a imagem de dentro, perto do centro.
        val seats = view.mode.seatsOf(side).sortedBy { if (it == view.seat) 0 else 1 }
        return seats.mapNotNull { state.personas.getOrNull(it.index) }
    }
    val snapshot = state.snapshot
    // §17.11.2 placar do jogo e o acumulado ao fim de cada partida terminada.
    val rows = MatchInfo.rows(snapshot.history)
    val game = GameBarData(
        own = snapshot.totals[view.side.index],
        opponent = snapshot.totals[opponentSide.index],
        target = snapshot.config.targetScore,
        ownMarks = rows.map { it.cumulative[view.side.index] },
        opponentMarks = rows.map { it.cumulative[opponentSide.index] },
    )
    ScoreBar(
        holder = holder,
        ownSide = view.side.index,
        opponentSide = opponentSide.index,
        ownTotal = total(view.side),
        opponentTotal = total(opponentSide),
        ownPersonas = personas(view.side),
        opponentPersonas = personas(opponentSide),
        ownLabel = shortSideName(view.mode, view.side, view.side),
        opponentLabel = shortSideName(view.mode, opponentSide, view.side),
        game = game,
        animationMillis = state.animationMillis,
        modifier = modifier.padding(horizontal = Spacing.sm, vertical = 2.dp),
    )
}

/** Cartas pequenas sobrepostas, cada uma deslocada [step] para a direita (o índice de cada uma fica visível). */
@Composable
private fun OverlappedCards(
    cards: List<Card>,
    step: Dp,
    modifier: Modifier = Modifier,
    size: CardSize = CardSize.SMALL,
    anchorFor: ((Card) -> AnimAnchor)? = null,
) {
    val landing = LocalLanding.current
    Box(modifier.width(size.width + step * (cards.size - 1).coerceAtLeast(0)).height(size.height)) {
        cards.forEachIndexed { i, card ->
            val position = Modifier.offset(x = step * i)
            val placed = if (anchorFor != null) position.anchor(anchorFor(card)).alpha(if (card in landing) 0f else 1f) else position
            PlayingCard(card, placed, size = size, describe = false)
        }
    }
}

@Composable
private fun CenterArea(state: GameUiState, events: TableEvents, onShowDiscardPile: () -> Unit) {
    val view = state.snapshot.view
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Monte à esquerda; os dois mortos agrupados à direita, afastados do monte.
        Row(verticalAlignment = Alignment.CenterVertically) {
            // §3.6 o monte fica escondido durante o palpite da distribuição certeira (nenhuma carta à vista, §3.3).
            val stockSize = (view.stockSize - state.stockPending).coerceAtLeast(0)
            val stockCount = countText(R.plurals.card_count, R.string.card_count_zero, stockSize)
            val stockLabel = stringResource(R.string.stock) + (if (state.isDealGuessing) "" else ", $stockCount")
            Row(
                Modifier
                    .heightIn(min = 48.dp)
                    .border(2.dp, if (state.canDraw) TableAccent else Color.Transparent, RoundedCornerShape(Corner.xs))
                    .clickable(enabled = state.canDraw, onClick = events::onDraw)
                    .semantics(mergeDescendants = true) { contentDescription = stockLabel }
                    .testTag("stock").tourTarget("stock")
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (state.isDealGuessing) {
                    Spacer(Modifier.width(CardSize.SMALL.width).anchor(AnimAnchor.Stock))
                    Text(stringResource(R.string.stock), color = OnTable, style = MaterialTheme.typography.labelMedium)
                } else {
                    if (stockSize > 0) DeckStack(stockSize, AnimAnchor.Stock) else Spacer(Modifier.width(CardSize.SMALL.width).anchor(AnimAnchor.Stock))
                    Column {
                        Text(stringResource(R.string.stock), color = OnTable, style = MaterialTheme.typography.labelMedium)
                        GCounterPill(stockSize.toString(), icon = { CardsGlyph(TableAccent) })
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("mortos").tourTarget("mortos")) {
                view.mortoStatus.forEachIndexed { i, status ->
                    // §3.8.1 R12 (achado do usuário, 19/11/2026): a pilha só conta as cartas da distribuição
                    // inicial que já pousaram nela (ver `mortoPending`) — começa vazia e cresce carta a carta,
                    // como a mão, em vez de aparecer cheia desde o 1º quadro, antes de qualquer voo pousar.
                    val landedSize = (view.mortoSizes[i] - state.mortoPending.getOrDefault(i, 0)).coerceAtLeast(0)
                    val statusText = when (status) {
                        MortoStatus.Available -> countText(R.plurals.card_count, R.string.card_count_zero, landedSize)
                        MortoStatus.BecameStock -> stringResource(R.string.morto_became_stock)
                        is MortoStatus.Taken -> mortoTakerName(state, status)?.let { stringResource(R.string.morto_taken_by, it) }
                            ?: stringResource(mortoTakenRes(view.mode, own = status.side == view.side))
                    }
                    val title = stringResource(R.string.morto_title, i + 1)
                    Row(
                        Modifier.width(MortoWidth).semantics(mergeDescendants = true) { contentDescription = "$title, $statusText" }
                            .testTag("morto-$i"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val available = status == MortoStatus.Available
                        if (available) {
                            // Ainda sem nenhuma carta pousada: só a âncora (sem ela, o voo não sabe para onde ir),
                            // sem desenhar a pilha — mesmo tratamento do monte vazio, logo acima.
                            if (landedSize > 0) DeckStack(landedSize, AnimAnchor.Morto(i))
                            else Spacer(Modifier.width(CardSize.SMALL.width).anchor(AnimAnchor.Morto(i)))
                        }
                        Column(if (available) Modifier else Modifier.anchor(AnimAnchor.Morto(i))) {
                            Text(title, color = OnTable, style = MaterialTheme.typography.labelMedium)
                            if (available) GCounterPill(landedSize.toString(), icon = { CardsGlyph(TableAccent) })
                            else if (status is MortoStatus.Taken && mortoTakerName(state, status) != null) {
                                // Quem pegou: ícone verde (você ou parceiro) ou vermelho (rival) e o nome.
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    PersonGlyph(if (status.side == view.side) GColors.Emerald else GColors.Ruby)
                                    Text(mortoTakerName(state, status)!!, color = OnTable, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            } else Text(statusText, color = GColors.Steel, style = MaterialTheme.typography.labelMedium, maxLines = 2)
                        }
                    }
                }
            }
        }
        // Lixo: aberto, todas as cartas visíveis (§5.6); topo à direita. Antes de comprar, tocar pega o lixo;
        // depois, tocar descarta a carta selecionada (§8). §5.7 com `discardPileVisible` = não, só o topo
        // fica visível (empilhado) e a descrição falada também cita só ele, nunca a pilha inteira.
        val pile = view.discardPile
        val pileVisible = view.rules.discardPileVisible
        val pileLabel = stringResource(R.string.discard_pile) + ": " + when {
            pile.isEmpty() -> stringResource(R.string.discard_pile_empty)
            pileVisible -> pile.map { cardDescription(it) }.joinToString(", ")
            else -> cardDescription(pile.last())
        }
        // Aceso só se tocar faz algo agora: pegar o lixo, ou descartar a carta selecionada (Discard em legal).
        val pileActive = state.canTakeDiscardPile || state.canDiscardSelected
        // 16/11/2026: o arrasto até a mesa está em cima do lixo agora, pronto para soltar (destaque no máximo).
        val pileHovering = LocalTableDrag.current?.payload?.target == DropTarget.Discard
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .background(if (pileHovering) GColors.Gold.copy(alpha = 0.22f) else GColors.Midnight.copy(alpha = 0.25f), RoundedCornerShape(Corner.sm))
                    .border(
                        if (pileHovering) 3.dp else if (pileActive) 2.dp else 1.dp,
                        if (pileHovering) GColors.Gold else if (pileActive) TableAccent else OnTable.copy(alpha = 0.35f),
                        RoundedCornerShape(Corner.sm),
                    )
                    .clickable(enabled = state.awaitingDraw || state.playing, onClick = events::onDiscardPileClick)
                    .semantics(mergeDescendants = true) { contentDescription = pileLabel }
                    .anchor(AnimAnchor.DiscardPile)
                    .testTag("discard-pile").tourTarget("discard-pile")
                    .padding(4.dp),
            ) {
                if (pile.isEmpty()) {
                    // Lixo vazio: o lugar de uma carta com o ícone de lixeira (a descrição falada diz "vazio").
                    EmptyDiscardSlot(Modifier.align(Alignment.CenterStart).testTag("discard-empty"))
                } else if (pileVisible) {
                    SqueezedCards(pile, step = 18.dp, anchorFor = { AnimAnchor.DiscardCard(it) })
                } else {
                    // §5.7 lixo oculto: só o topo, sobre uma pilha decorativa que não conta as cartas de verdade.
                    HiddenDiscardStack(pile.last(), AnimAnchor.DiscardCard(pile.last()))
                }
            }
            // §5.7 com `discardPileVisible` = não, o contador e "ver todo o lixo" ficam escondidos (não só
            // desabilitados): nenhuma pista do tamanho real da pilha.
            if (pileVisible) run {
                // Ver todo o lixo, com a quantidade de cartas (sempre à vista; vazio mostra 0 e não abre nada).
                val showAll = stringResource(R.string.discard_pile_show_all)
                Column(
                    Modifier
                        .heightIn(min = 48.dp)
                        .widthIn(min = 48.dp)
                        .clip(RoundedCornerShape(Corner.sm))
                        .clickable(enabled = pile.isNotEmpty(), onClick = onShowDiscardPile)
                        .semantics(mergeDescendants = true) { contentDescription = showAll + ", " + pile.size }
                        .testTag("show-discard-pile")
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CardsGlyph(TableAccent, 22.dp)
                    Text(pile.size.toString(), color = TableAccent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * §5.7 lixo oculto (`discardPileVisible` = não): só a carta do topo, sobre algumas lâminas decorativas (sempre
 * o mesmo número, independente da quantidade real de cartas — não é uma pista) que dão a impressão de pilha,
 * no mesmo estilo de [DeckStack].
 */
@Composable
private fun HiddenDiscardStack(top: Card, anchor: AnimAnchor) {
    val landing = LocalLanding.current
    val size = CardSize.SMALL
    val layers = 3
    val step = 2.dp
    val depth = step * (layers - 1)
    Box(Modifier.size(size.width + depth, size.height + depth)) {
        Canvas(Modifier.matchParentSize()) {
            val cw = size.width.toPx()
            val ch = size.height.toPx()
            val s = step.toPx()
            val r = CornerRadius(cw * 0.12f)
            for (i in layers - 1 downTo 1) {
                val o = i * s
                drawRoundRect(GColors.CardFace, Offset(o, o), Size(cw, ch), r)
                drawRoundRect(GColors.CardBorder, Offset(o, o), Size(cw, ch), r, style = Stroke(0.6.dp.toPx()))
            }
        }
        PlayingCard(top, Modifier.anchor(anchor).shadow(2.dp, RoundedCornerShape(4.dp)).alpha(if (top in landing) 0f else 1f), size = size, describe = false)
    }
}

/**
 * Cartas do lixo numa única linha, todas à vista (§5.6): com o passo [step] enquanto cabem; cheia a linha, se espremem
 * (mais as antigas) e a última, por cima, fica sempre inteira ([pileOffsets]).
 */
@Composable
private fun SqueezedCards(cards: List<Card>, step: Dp, anchorFor: (Card) -> AnimAnchor) {
    val landing = LocalLanding.current
    val size = CardSize.SMALL
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val offsets = pileOffsets(cards.size, maxWidth.value, size.width.value, step.value)
        Box(Modifier.height(size.height)) {
            cards.forEachIndexed { i, card ->
                val placed = Modifier.offset(x = offsets[i].dp).anchor(anchorFor(card)).alpha(if (card in landing) 0f else 1f)
                PlayingCard(card, placed, size = size, describe = false)
            }
        }
    }
}

/** Lugar de uma carta (tamanho SMALL) com borda tracejada e uma lixeira desenhada: o lixo vazio. */
@Composable
private fun EmptyDiscardSlot(modifier: Modifier) {
    val size = CardSize.SMALL
    Canvas(modifier.size(size.width, size.height)) {
        val w = size.width.toPx()
        val h = size.height.toPx()
        val line = OnTable.copy(alpha = 0.55f)
        val stroke = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
        drawRoundRect(line, cornerRadius = CornerRadius(w * 0.1f), style = stroke)
        // Lixeira: tampa, alça e corpo levemente afunilado com três frisos.
        val bin = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val cx = w / 2
        val top = h * 0.34f
        val bw = w * 0.46f
        drawLine(line, Offset(cx - bw * 0.62f, top), Offset(cx + bw * 0.62f, top), bin.width, StrokeCap.Round)
        drawRect(line, Offset(cx - bw * 0.18f, top - h * 0.06f), Size(bw * 0.36f, h * 0.06f), style = bin)
        val body = Path().apply {
            moveTo(cx - bw / 2, top + h * 0.04f)
            lineTo(cx - bw * 0.4f, h * 0.72f)
            lineTo(cx + bw * 0.4f, h * 0.72f)
            lineTo(cx + bw / 2, top + h * 0.04f)
        }
        drawPath(body, line, style = bin)
        for (dx in listOf(-0.16f, 0f, 0.16f)) {
            drawLine(line, Offset(cx + bw * dx, top + h * 0.1f), Offset(cx + bw * dx * 0.85f, h * 0.66f), bin.width * 0.7f, StrokeCap.Round)
        }
    }
}

private val MortoWidth = 96.dp

/** Espaço acima e abaixo da mão para a carta marcada crescer (10%) sem ser cortada. */
private val HandGrowMargin = 6.dp

/** Altura de uma linha da mão (carta + o espaçamento vertical do `FlowRow`, 4dp) em cada tamanho de carta —
 * telas-app.md 3.8 (07/12/2026): usada para decidir quantas linhas cabem sem rolar. */
private val HandRowStep = CardSize.MEDIUM.height + 4.dp
private val HandCompactRowStep = CardSize.HAND_COMPACT.height + 4.dp

/** Barra da revisão da mesa final: no mesmo lugar e estilo da barra de ações, só com "Continuar". */
@Composable
private fun ReviewContinueBar(onContinue: () -> Unit, banner: (@Composable () -> Unit)? = null) {
    val shape = RoundedCornerShape(topStart = Corner.md, topEnd = Corner.md)
    Box(
        Modifier
            .fillMaxWidth()
            .loungePanel(shape)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = Spacing.sm),
    ) {
        androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            // docs/telas.md 3.9 o banner de fim de partida fica aqui, minimizado, enquanto a mesa final está aberta.
            banner?.invoke()
            GButton(onContinue, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("final-table-continue")) {
                Text(stringResource(R.string.table_review_continue))
            }
        }
    }
}

@Composable
private fun StatusAndActions(state: GameUiState, events: TableEvents) {
    val snapshot = state.snapshot
    // §16.6 no multijogador, a vez de um humano remoto aparece como a dos robôs ("Vez de <nome>").
    val thinking = snapshot.thinkingSeat
        ?: snapshot.view.currentSeat.takeIf { state.remoteTurns && it != snapshot.viewerSeat && snapshot.view.phase != Phase.FINISHED }
    val status = when {
        // §17.3/§18.3 a vez é de quem ainda não confirmou o próprio seletor de boosters: espera, sem "pensar".
        state.boostersAwaitingSeat != null -> {
            val awaiting = state.boostersAwaitingSeat
            val role = SeatRole.of(snapshot.view.mode, awaiting, snapshot.viewerSeat)
            val name = state.personas.getOrNull(awaiting.index)?.callName(snapshot.view.mode, role) ?: stringResource(role.nameRes())
            stringResource(R.string.turn_awaiting_boosters, name)
        }
        state.awaitingDraw -> stringResource(R.string.turn_draw)
        // §6.7 enquanto o próprio lado não abriu esta partida, "Descartar" fica bloqueado: o texto da vez explica
        // o motivo em vez do genérico "baixe, acrescente ou descarte" (telas-app.md 3.8.3).
        state.mustOpenOrBurnBeforeDiscard -> {
            val minCards = snapshot.view.openingMinCards.getOrElse(snapshot.view.side.index) { 7 }
            stringResource(R.string.turn_must_open_or_burn, minCards)
        }
        state.playing -> stringResource(R.string.turn_play)
        thinking != null -> {
            val role = SeatRole.of(snapshot.view.mode, thinking, snapshot.viewerSeat)
            // §14.5 na comunicação: nome completo com a posição (duplas).
            state.personas.getOrNull(thinking.index)?.let { stringResource(R.string.turn_named, it.callName(snapshot.view.mode, role)) }
                ?: stringResource(role.turnRes())
        }
        else -> stringResource(R.string.turn_waiting)
    }
    // §18.4 mesa online: o tempo que resta da vez, ao lado do texto (vermelho no último minuto).
    val clockFlow = LocalTurnClock.current
    val clock: TurnDeadline? = clockFlow?.collectAsStateWithLifecycle()?.value
    val shownSeat = when {
        state.awaitingDraw || state.playing -> snapshot.viewerSeat.index
        else -> thinking?.index
    }
    var nowMs by androidx.compose.runtime.remember { androidx.compose.runtime.mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    androidx.compose.runtime.LaunchedEffect(clock) {
        while (clock != null) {
            nowMs = android.os.SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(500)
        }
    }
    val leftMs = clock?.takeIf { it.seat == shownSeat }?.let { (it.deadlineElapsedMs - nowMs).coerceAtLeast(0) }
    Column(
        Modifier
            .fillMaxWidth()
            .loungePanel(RoundedCornerShape(topStart = Corner.md, topEnd = Corner.md))
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("action-bar").tourTarget("action-bar"),
    ) {
        // Uma linha só: o texto da vez diminui até caber em telas estreitas ou com fonte grande.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            com.gtranca.ui.theme.FitText(
                status,
                MaterialTheme.typography.bodyLarge.copy(color = TableAccent, fontWeight = FontWeight.Bold),
                Modifier.weight(1f).testTag("turn-status"),
                minFontSp = 11,
            )
            if (leftMs != null) {
                val secs = (leftMs + 999) / 1000
                Text(
                    "⏱ %d:%02d".format(secs / 60, secs % 60),
                    Modifier.testTag("turn-clock"),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                    color = if (leftMs <= 60_000) GColors.Ruby else GColors.Champagne,
                )
            }
        }
        // Os botões dividem a largura numa linha (o texto de cada um diminui até caber); "Limpar" é um ícone de 48 dp.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (snapshot.view.phase != Phase.PLAYING || !state.isHumanTurn) {
                ActionButton(stringResource(R.string.action_draw), state.canDraw, events::onDraw, "action-draw", ActionKind.DRAW)
                ActionButton(stringResource(R.string.action_take_discard), state.canTakeDiscardPile, events::onTakeDiscardPile, "action-take-discard", ActionKind.TAKE)
                if (state.canDecline) ActionButton(stringResource(R.string.action_decline), true, events::onDeclineDraw, "action-decline", ActionKind.DECLINE)
            } else {
                ActionButton(stringResource(R.string.action_meld), state.canMeld, events::onCreateMeld, "action-meld", ActionKind.MELD)
                ActionButton(stringResource(R.string.action_discard), state.canDiscard, events::onDiscard, "action-discard", ActionKind.DISCARD)
                // §6.7 só aparece quando `Action.BurnOpeningAttempt` está em `legalActions` (telas-app.md 3.8.3):
                // própria vez, depois de comprar/pegar o lixo, enquanto o próprio lado ainda não abriu a partida.
                if (state.canBurnOpeningAttempt) {
                    ActionButton(stringResource(R.string.action_burn), true, events::onBurnOpeningAttempt, "action-burn", ActionKind.BURN)
                }
            }
            val clearText = stringResource(R.string.action_clear)
            GButton(
                onClick = events::onClearSelection,
                enabled = state.selected.isNotEmpty(),
                kind = GButtonKind.Secondary,
                modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).semantics { contentDescription = clearText }.testTag("action-clear"),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
            ) { Text("✕", fontWeight = FontWeight.Bold) }
        }
    }
}

/** Botão de ação: o mesmo [GButton] dourado das outras telas (afundar ao tocar, brilho), com ícone. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.ActionButton(text: String, enabled: Boolean, onClick: () -> Unit, tag: String, icon: ActionKind? = null) {
    GButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(tag),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
    ) {
        if (icon != null) {
            ActionIcon(icon, if (enabled) GColors.OnGold else GColors.OnTableDisabled, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
        }
        com.gtranca.ui.theme.FitText(text, MaterialTheme.typography.labelLarge.copy(color = androidx.compose.material3.LocalContentColor.current), minFontSp = 10)
    }
}

/**
 * Realce de uma carta da mão. Sem seleção, só um realce discreto para as que participam de alguma jogada
 * (no começo da vez quase toda a mão participa). Com seleção, destaque forte para as que completam jogada
 * junto com a seleção e esmaecimento das demais. [highlighted] vem de `legalActions` (sem o descarte).
 * §17.6 todo esse realce é do booster b1 (Green-LED): sem ele ([greenLed] falso), só a carta selecionada se destaca.
 */
internal fun handEmphasis(selected: Boolean, highlighted: Boolean, hasSelection: Boolean, humanTurn: Boolean, greenLed: Boolean = true): CardEmphasis =
    when {
        selected -> CardEmphasis.SELECTED
        !greenLed -> CardEmphasis.NONE
        !humanTurn -> CardEmphasis.NONE
        !hasSelection -> if (highlighted) CardEmphasis.SUBTLE else CardEmphasis.NONE
        highlighted -> CardEmphasis.STRONG
        else -> CardEmphasis.DIMMED
    }

@Composable
private fun HandArea(state: GameUiState, events: TableEvents, onChangeBoosters: (() -> Unit)?, onOwnLastPlay: () -> Unit) {
    val handShape = RoundedCornerShape(Corner.sm)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)
            .background(Brush.verticalGradient(listOf(GColors.Indigo.copy(alpha = 0.7f), GColors.Midnight.copy(alpha = 0.7f))), handShape)
            .border(1.dp, GColors.Gold.copy(alpha = 0.35f), handShape)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // §14.1 seu avatar; tocar nele abre a própria última jogada (no mesmo formato do detalhe dos outros).
            val ownLastText = stringResource(R.string.own_last_play)
            state.personas.getOrNull(state.snapshot.viewerSeat.index)?.let {
                Box(
                    Modifier
                        .size(48.dp)
                        .clickable(onClickLabel = ownLastText, role = Role.Button, onClick = onOwnLastPlay)
                        .semantics { contentDescription = ownLastText }
                        .testTag("own-last-play"),
                    contentAlignment = Alignment.Center,
                ) {
                    GMedallion(Modifier.size(34.dp), active = state.isHumanTurn) { PersonaAvatar(it, 28.dp) }
                    // §3.6 (15/11/2026): o selo permanente do palpite aparece "em TODAS as telas, inclusive a do
                    // próprio jogador" — aqui, perto do próprio avatar (a mesa não tem uma pílula do próprio
                    // assento, §1 do glossário: ela só existe para OS OUTROS jogadores).
                    DealGuessBadges(state.snapshot.view.dealGuess, state.snapshot.viewerSeat, Modifier.align(Alignment.TopEnd))
                }
            }
            // §17.3 os boosters do jogo, à direita do avatar.
            BoosterStrip(state, onChangeBoosters)
            Spacer(Modifier.weight(1f))
            // §11.3, §17.11 com o b4, o valor da própria mão depois do fim da partida (as cartas não mudam).
            if (LocalRevealedHands.current != null) {
                revealedHandPoints(state, state.snapshot.viewerSeat.index)?.let {
                    HandPointsLabel(it, state.snapshot.viewerSeat.index, Modifier.padding(end = 8.dp))
                }
            }
            // §17.8 b3 Reações: ao lado do avatar.
            if (state.reactionsEnabled) ReactionsButton(state, events::onReaction)
            if (state.canHideHand) HideHandButton(state.handHidden, events::onToggleHideHand)
            SortSelector(state.sort, state.manualOverride, state.customHand != null, events::onSortChange, events::onSpecialColumnToggle)
        }
        // 7 cartas de 48dp por linha em 360dp; 2 linhas à vista (sobra mesa para os jogos), o resto rola. A margem
        // dentro da rolagem deixa a carta marcada crescer sem ser cortada pela borda.
        // Na distribuição, a coluna dos 3 pretos/coringas não reserva lugar para os que ainda não chegaram: o split
        // usa só as cartas já na mão (mesmo filtro de CardFlow), então a coluna só aparece (e só cresce) quando um
        // deles pousa de verdade.
        val custom = if (state.dealPending && state.customHand != null) {
            HandOrder.split(state.hand.filterNot { it in LocalLanding.current }, state.sort)
        } else {
            state.customHand
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // telas-app.md 3.8 (07/12/2026): com mais cartas do que cabem em 2 linhas na largura disponível, a
            // mão encolhe a altura da carta (nunca a largura/toque) para a 3ª linha caber sem rolar na maioria
            // dos casos — mesma ideia do `compactMelds` dos jogos da mesa (`shouldCompactMelds`).
            val columns = (maxWidth / HandCardSlot).toInt().coerceAtLeast(1)
            // A mesma folga de 6dp do `.padding(horizontal = 3.dp)` da área que rola, logo abaixo — sem descontar,
            // a conta de colunas da coluna "resto" (abaixo) fica um pouco otimista.
            val contentWidth = maxWidth - 6.dp
            val specialColumns = if (custom != null && custom.special.isNotEmpty()) {
                HandOrder.specialColumns(custom.special.size, custom.rest.size) { c ->
                    ((contentWidth - HandCardSlot * c - 6.dp) / HandCardSlot).toInt()
                }
            } else {
                0
            }
            // telas-app.md 3.8 (07/12/2026, achado do rules-auditor + reproduzido pelo usuário em 08/12): com a
            // mão separada (3 pretos e coringas numa coluna à parte), o "resto" ocupa uma coluna mais estreita que
            // a largura cheia — contar linhas como se tudo coubesse na largura toda subestimava quando a 3ª linha
            // era necessária de verdade, deixando a mão no tamanho normal com cartas cortadas/sobrepostas ao rolar.
            val rows = if (custom != null && custom.special.isNotEmpty()) {
                val restColumns = ((contentWidth - HandCardSlot * specialColumns - 6.dp) / HandCardSlot).toInt().coerceAtLeast(1)
                ceil(custom.rest.size / restColumns.toFloat()).toInt()
            } else {
                ceil(state.hand.size / columns.toFloat()).toInt()
            }
            val compact = rows > 2
            val rowStep = if (compact) HandCompactRowStep else HandRowStep
            val visibleRows = if (compact) 3 else 2
            val handScroll = rememberScrollState()
            Box {
                Box(
                    Modifier.fillMaxWidth().heightIn(max = rowStep * visibleRows + HandGrowMargin * 2).anchor(AnimAnchor.OwnHand)
                        .verticalScroll(handScroll).padding(vertical = HandGrowMargin, horizontal = 3.dp)
                        .testTag("hand").tourTarget("hand"),
                ) {
                    if (custom == null || custom.special.isEmpty()) {
                        CardFlow(state.hand, state, events, Modifier.fillMaxWidth(), compact = compact)
                    } else {
                        // Personalizado: 3 pretos e coringas numa coluna fixa à esquerda (uma por linha; se houver
                        // mais do que linhas, a coluna ganha mais uma carta de largura); as demais fluem à direita.
                        // `specialColumns` já foi calculado acima (também usado para decidir `compact`).
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CardFlow(
                                custom.special, state, events,
                                Modifier.width(HandCardSlot * specialColumns).testTag("hand-special"),
                                maxPerRow = specialColumns,
                                compact = compact,
                                toFullHand = { it + custom.rest },
                            )
                            CardFlow(custom.rest, state, events, Modifier.weight(1f), compact = compact, toFullHand = { custom.special + it })
                        }
                    }
                }
                // telas-app.md 3.8 (07/12/2026): sombra na borda de baixo enquanto ainda sobrar conteúdo fora da
                // área visível (4ª linha ou mais, mesmo já encolhida) — único indício de que a rolagem continua
                // valendo; some sozinha ao rolar até o fim.
                if (handScroll.value < handScroll.maxValue) {
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(14.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, GColors.Midnight.copy(alpha = 0.55f))))
                            .testTag("hand-more-indicator"),
                    )
                }
            }
        }
    }
}

/** Textos repetidos de cada carta da mão, lidos uma só vez por tela (não por carta). */
private data class HandCardStrings(
    val selected: String,
    val playable: String,
    val completes: String,
    val notWithSelection: String,
    val opponentFits: String,
    val opponentCloses: String,
    val new: String,
    val newDescription: String,
    val dealing: String,
    val guessing: String,
    val hidden: String,
)

@Composable
private fun rememberHandCardStrings() = HandCardStrings(
    selected = stringResource(R.string.card_selected),
    playable = stringResource(R.string.card_playable),
    completes = stringResource(R.string.card_completes_selection),
    notWithSelection = stringResource(R.string.card_not_with_selection),
    opponentFits = stringResource(R.string.card_opponent_fits),
    opponentCloses = stringResource(R.string.card_opponent_closes),
    new = stringResource(R.string.card_new),
    newDescription = stringResource(R.string.card_new_description),
    dealing = stringResource(R.string.card_dealing),
    guessing = stringResource(R.string.card_guessing),
    hidden = stringResource(R.string.card_hidden),
)

/**
 * A mão flui em grade (ou numa coluna, limitada por [maxPerRow]) e cada carta pode ser arrastada pra outra posição
 * — sempre, não só num critério específico (16/11/2026); as demais abrem espaço ao vivo (técnica "FLIP": ao medir a
 * nova posição, a carta começa deslocada na posição antiga e anima até zero, em vez de pular). Só reordena a lista
 * local durante o gesto; o resultado final vira [TableEvents.onHandReorder] ao soltar, remontado pra mão inteira
 * por [toFullHand] (as colunas de "separar" chamam [CardFlow] duas vezes, cada uma só com a sua metade da mão).
 * Desligado durante a distribuição e com a mão escondida (`HandCardItem` já devolve só o verso nesses dois casos).
 */
@Composable
private fun CardFlow(
    cards: List<Card>,
    state: GameUiState,
    events: TableEvents,
    modifier: Modifier,
    maxPerRow: Int = Int.MAX_VALUE,
    /** telas-app.md 3.8 (07/12/2026): mostra as cartas em [CardSize.HAND_COMPACT] em vez de [CardSize.MEDIUM]. */
    compact: Boolean = false,
    toFullHand: (List<Card>) -> List<Card> = { it },
) {
    val strings = rememberHandCardStrings()
    val hasSelection = state.selected.isNotEmpty()
    val greenLed = com.gtranca.engine.BoosterCatalog.GREEN_LED in state.boosters
    val landing = LocalLanding.current
    // Na distribuição, a mão só mostra as cartas já chegadas (reorganiza e alinha à esquerda a cada lote que pousa),
    // em vez de reservar desde já os 11 lugares da mão final. Fora da distribuição (ex.: comprar do monte), o lugar
    // de uma carta a caminho continua reservado (alpha 0 abaixo), pra não embaralhar o resto da mão por 1 carta.
    val shown = if (state.dealPending) cards.filterNot { it in landing } else cards
    val draggable = !state.dealPending && !state.handHidden
    if (!draggable) {
        FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(1.dp), verticalArrangement = Arrangement.spacedBy(4.dp), maxItemsInEachRow = maxPerRow) {
            shown.forEach { card -> HandCardItem(card, state, events, strings, hasSelection, greenLed, landing, compact = compact) }
        }
        return
    }
    var draft by remember(shown) { mutableStateOf(shown) }
    // Posição de cada carta (coordenadas da raiz): alimenta o FLIP das outras e o alvo de onde a arrastada está por
    // cima, do mesmo jeito que o arrasto de lugares na Seleção de jogadores (`SeatComponents.kt`).
    val bounds = remember { mutableStateMapOf<Card, Rect>() }
    var dragCard by remember { mutableStateOf<Card?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    // Posição da arrastada no instante em que o gesto começou: fixa, nunca atualizada durante o arrasto (ao
    // contrário de bounds[card], que muda assim que ela troca de linha/posição em draft). O deslocamento visual é
    // sempre calculado contra essa referência fixa, nunca contra a posição de layout atual — senão, ao mudar de
    // linha, a carta "perdia a referência" e pulava pro layout novo somado ao deslocamento de antes (achado
    // 16/11/2026).
    var dragStartRect by remember { mutableStateOf<Rect?>(null) }
    // Ordem de `draft` no instante em que o gesto começou: devolvida se o dedo saiu da área da mão (abaixo) ou se
    // o gesto terminar lá fora — "soltar numa área inválida não muda nada" (pedido do usuário).
    var dragStartOrder by remember { mutableStateOf<List<Card>>(emptyList()) }
    // Grade de posições no instante em que o gesto começou (uma por índice de `draft`, na ordem de então): fica
    // fixa durante todo o arrasto. O alvo do dedo é sempre comparado contra essa grade, nunca contra `bounds`
    // ao vivo — senão, a cada troca de posição os próprios alvos mudam (o reflow do FlowRow recalcula `bounds`
    // de todo mundo), criando um ciclo de realimentação que bagunça a mão e abre buracos entre as cartas
    // (achado 16/11/2026: piorava ainda mais quando uma carta com destaque de seleção também mudava de
    // tamanho/posição no meio do arrasto, pois isso também disparava `bounds` novo pra ela e pras vizinhas).
    var dragStartSlots by remember { mutableStateOf<List<Rect>>(emptyList()) }
    val tableDrag = LocalTableDrag.current
    // Mapa mutável de verdade (não só a visão `Map` de leitura): precisa pra congelar, no solto, a posição de onde
    // a carta vai voar de verdade (ver `onDragEnd` abaixo) — sem isso o voo nasceria do lugar original na mão.
    val rawAnchors = LocalAnchors.current
    val tableAnchors = rawAnchors ?: emptyMap()
    val ownSide = state.snapshot.view.side.index
    // Tamanho (px) da carta pousada na mão, pra montar o retângulo congelado com o mesmo centro que o overlay
    // desenhava (só o centro importa pro voo — `Map<AnimAnchor, Rect>.resolve` só lê `.center`).
    val density = LocalDensity.current
    val handCardSize = if (compact) CardSize.HAND_COMPACT else CardSize.MEDIUM
    val cardPx = with(density) { Size(handCardSize.width.toPx(), handCardSize.height.toPx()) }
    // `toFullHand`/`LocalTableViewport.current` por `rememberUpdatedState`: a própria lambda de `toFullHand` é um
    // objeto novo a cada recomposição (não pode entrar na chave de `pointerInput`, senão o gesto reiniciaria sem
    // parar) e o viewport pode mudar depois que este cartão já tinha o gesto montado (1ª medida só chega depois).
    // Como `pointerInput` só relança quando a CHAVE muda, ler os dois direto do parâmetro/CompositionLocal dentro
    // do gesto ficaria preso no valor de quando ele foi criado — por isso os dois passam por aqui.
    val currentToFullHand by rememberUpdatedState(toFullHand)
    val currentViewport by rememberUpdatedState(LocalTableViewport.current)
    val currentState by rememberUpdatedState(state)
    // Pedido do usuário (17/11/2026): segurar pra arrastar a carta fica 50% mais rápido que o toque longo padrão.
    // Pedido do usuário (18/11/2026): mais 50% mais rápido ainda (um quarto do toque longo padrão no total).
    val baseViewConfiguration = LocalViewConfiguration.current
    val fastLongPress = remember(baseViewConfiguration) { FastLongPressViewConfiguration(baseViewConfiguration) }
    CompositionLocalProvider(LocalViewConfiguration provides fastLongPress) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        maxItemsInEachRow = maxPerRow,
    ) {
        draft.forEach { card ->
            key(card) {
                val dragging = dragCard == card
                // Carta fazendo parte do grupo carregado até a mesa agora (não só a tocada: as outras selecionadas
                // viajam junto, 16/11/2026) — some do próprio lugar; quem mostra ela é a [TableDragOverlay].
                val carriedNow = tableDrag?.payload?.cards?.contains(card) == true
                var lastRect by remember { mutableStateOf<Rect?>(null) }
                val animX = remember { Animatable(0f) }
                val animY = remember { Animatable(0f) }
                // Pedido do usuário (18/11/2026): enquanto a carta corrige de posição (reordenar na mão, ou
                // acomodar as vizinhas depois de soltar), ela também "respira" de tamanho no meio do caminho —
                // mesma curva de seno do voo de verdade ([FlyingCard], `1f + 0.18f * sin(PI * t)`), só mais sutil
                // — dá a sensação de profundidade 3D (a carta se aproxima do jogador) sem concorrer com o
                // crescimento da SELEÇÃO ([PlayingCard.scale], que é quem decide o tamanho "parado").
                val animLift = remember { Animatable(0f) }
                val rect = bounds[card]
                // 17/11/2026: ida-e-volta rápida (ex.: arrastar pra fora da mão e `draft` reverter na sequência)
                // cancela esta corrotina NO MEIO da 1ª animação (antes de `lastRect = rect` rodar, que ficava por
                // último) — a 2ª rodada via `old == rect` e não animava nada de volta, deixando a carta desenhada
                // deslocada do lugar pra sempre (resíduo do FLIP). `lastRect` agora grava ANTES de qualquer ponto
                // de suspensão, e a animação parte de onde `animX`/`animY` já estão (nunca de 0), pra sempre
                // zerar o que sobrou, mesmo sem a posição ter mudado desta vez.
                LaunchedEffect(rect, dragging) {
                    if (rect == null) return@LaunchedEffect
                    val old = lastRect
                    lastRect = rect
                    if (dragging) return@LaunchedEffect
                    val moved = old != null && old.topLeft != rect.topLeft
                    if (moved) {
                        animX.snapTo(animX.value + old.left - rect.left)
                        animY.snapTo(animY.value + old.top - rect.top)
                    }
                    launch { animX.animateTo(0f, tween(FlipMillis, easing = FastOutSlowInEasing)) }
                    launch { animY.animateTo(0f, tween(FlipMillis, easing = FastOutSlowInEasing)) }
                    if (moved) {
                        launch {
                            animLift.snapTo(0f)
                            animLift.animateTo(1f, tween(FlipMillis, easing = FastOutSlowInEasing))
                        }
                    }
                }
                val extra = Modifier
                    .zIndex(if (dragging) 2f else 0f)
                    .onGloballyPositioned { bounds[card] = it.boundsInRoot() }
                    .graphicsLayer {
                        alpha = if (carriedNow) 0f else 1f
                        if (dragging && !carriedNow) {
                            // Alvo = onde a carta deveria estar (referência fixa do início + o quanto o dedo já
                            // andou); a tradução é só o ajuste entre isso e onde o layout ATUAL (que pode ter
                            // mudado de linha, com `draft` reordenando) já a colocou.
                            val start = dragStartRect
                            val current = bounds[card]
                            if (start != null && current != null) {
                                translationX = (start.left + dragOffset.x) - current.left
                                translationY = (start.top + dragOffset.y) - current.top
                            }
                        } else if (!dragging) {
                            translationX = animX.value
                            translationY = animY.value
                            val bump = 1f + CardFlipLiftBump * sin(PI.toFloat() * animLift.value)
                            scaleX = bump
                            scaleY = bump
                        }
                    }
                    // `shown` na chave (como `layout` já é em SeatComponents.kt): sem isso, um gesto criado antes
                    // de uma carta chegar ou sair da mão ficaria com `draft` velho preso no closure (pointerInput
                    // só relança quando a chave muda, nunca só porque `state` mudou de novo) — a vizinha arrastada
                    // não abriria espaço pra carta nova de verdade. `state.selected` NÃO entra mais na chave
                    // (17/11/2026): entrava antes pra pegar a seleção fresca, mas cancela a corrotina de TODA
                    // carta a cada seleção/deseleção (inclusive as que o dedo nunca tocou) — ver o guard em
                    // `onDragCancel`. Em vez disso, `currentState` por `rememberUpdatedState` lê a seleção (e as
                    // flags de legalidade) sempre atualizadas sem reiniciar o gesto.
                    // AfterLongPress (16/11/2026): toque rápido continua só selecionando (.toggleable abaixo); o
                    // arrasto só começa depois de segurar um instante — senão, com o arrasto sempre ativo em
                    // qualquer critério, toda carta "sequestra" o gesto e a mão de 3+ linhas não rola mais com o
                    // dedo sobre uma carta (pedido do usuário, confirmado via pergunta: opção recomendada).
                    .pointerInput(card, shown) {
                        // Unifica os dois papéis do arrasto (17/11/2026, pedido do usuário): toda carta pode ser
                        // arrastada, selecionada ou não. Ao pegar, a carta tocada ENTRA na seleção se ainda não
                        // estava (junta com o que já tiver selecionado, ou vira a seleção sozinha) — vale mesmo
                        // que o gesto termine como reordenação, não é desfeito depois. Enquanto o dedo estiver
                        // dentro da mão, a seleção inteira (não só a carta tocada) se move junto, na ordem que já
                        // tinha na mão (`localGroup`/`blockMove`, abaixo). Se o dedo sair da área da mão, a
                        // seleção passa a carregar até a mesa (baixar/descartar) em vez de reordenar — e volta a
                        // reordenar se o dedo voltar pra dentro da mão antes de soltar (`carryingThis` reflete só
                        // onde o dedo está AGORA, não é um trinco).
                        var carryingThis = false
                        var localGroup = emptySet<Card>()
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                dragCard = card
                                dragOffset = Offset.Zero
                                // 17/11/2026: o payload agora é publicado aqui (não mais só dentro de `onDrag`,
                                // que escrevia os dois juntos) — sem zerar, um arrasto anterior deixaria
                                // `tableDrag.offset` com o deslocamento de ONDE TINHA SOLTADO, e o grupo novo
                                // nasceria desenhado lá (perto da mesa) até o primeiro movimento recalcular.
                                tableDrag?.offset = Offset.Zero
                                val start = bounds[card]
                                dragStartRect = start
                                dragStartOrder = draft
                                dragStartSlots = draft.map { bounds[it] ?: Rect.Zero }
                                carryingThis = false
                                if (card !in currentState.selected) events.onCardClick(card)
                                // `events.onCardClick` é assíncrono (só reflete em `currentState` numa próxima
                                // recomposição) — o grupo deste gesto fica fixo aqui, calculado na mão.
                                val groupSet = currentState.selected.toSet() + card
                                localGroup = groupSet.intersect(dragStartOrder.toSet())
                                // Ordem da mão, não a ordem do clique (pedido do usuário): quem monta o payload
                                // (overlay, leque e o índice de cada carta em `topLeftFor`) usa esta lista. Pela
                                // ordem VISÍVEL (`toFullHand`, que já junta as 2 colunas de "separar" na ordem
                                // da tela), não a de `state.hand` puro — as duas divergem com "separar" ligado.
                                val ordered = currentToFullHand(dragStartOrder).filter { it in groupSet }
                                // Pedido do usuário (18/11/2026): o `TableDragOverlay` precisa do lugar de ORIGEM
                                // de cada carta do grupo (não só da tocada) pra animar dali até a posição arrastada,
                                // em vez de "pular" direto pra lá.
                                val origins = ordered.associateWith { bounds[it] ?: start ?: Rect.Zero }
                                if (start != null) tableDrag?.payload = TableDragPayload(ordered, start, origins = origins)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount
                                // 17/11/2026 (achado do `advisor`): `carryingThis` NÃO é mais um trinco — a mão
                                // tem só 2 linhas e a barra de ações fica bem acima dela, então uma carta da
                                // linha de cima sai da área da mão com pouquíssimo arrasto. Sem poder voltar a
                                // reordenar ao reentrar, o gesto parecia quebrado (soltar dentro da mão não
                                // fazia nada, a seleção voltava pro lugar). `blockMove` já recalcula do zero
                                // contra `dragStartOrder` a cada frame — reentrar não precisa de nenhum estado
                                // extra, só voltar a testar a posição normalmente.
                                val start = dragStartRect ?: return@detectDragGesturesAfterLongPress
                                val point = start.center + dragOffset
                                val handBounds = tableAnchors[AnimAnchor.OwnHand]
                                if (handBounds == null || handBounds.contains(point)) {
                                    carryingThis = false
                                    // Dentro da mão: o bloco inteiro (`localGroup`) reordena junto, contra a
                                    // grade fixa do início do gesto. Exige um deslocamento mínimo (12dp, margem
                                    // de toque normal do Android) antes de reordenar: sem isso, uma seleção que
                                    // não estivesse já junta na mão colapsaria num lugar contíguo no primeiro
                                    // pixel do toque longo, sem o jogador ter arrastado nada.
                                    val slopPx = 12.dp.toPx()
                                    if (dragOffset.x * dragOffset.x + dragOffset.y * dragOffset.y >= slopPx * slopPx) {
                                        val slots = dragStartSlots
                                        if (slots.isNotEmpty()) {
                                            val to = slots.indices.minByOrNull { slots[it].distanceTo(point) }
                                            if (to != null) {
                                                val newDraft = blockMove(dragStartOrder, localGroup, to)
                                                if (newDraft != draft) draft = newDraft
                                            }
                                        }
                                    }
                                } else if (!carryingThis) {
                                    // Saiu da mão agora: desfaz qualquer reordenação visual local (a seleção
                                    // ainda não saiu de verdade da mão) e passa a carregar até a mesa.
                                    draft = dragStartOrder
                                    carryingThis = true
                                }
                                val payload = tableDrag?.payload ?: return@detectDragGesturesAfterLongPress
                                tableDrag?.offset = dragOffset
                                // Só testa alvo da mesa depois de sair da mão (17/11/2026): com a subida de 56dp,
                                // o ponto "visível" de uma carta na linha de cima já alcançaria os conjuntos ou o
                                // lixo mesmo ainda dentro da mão — acenderia um destaque que soltar não cumpre
                                // (só reordena).
                                val target = if (carryingThis) {
                                    // O alvo embaixo do dedo é testado onde a carta é DESENHADA (com a subida),
                                    // não onde o dedo fisicamente está — senão o jogador mira pela carta visível
                                    // (mais alta) e o destaque/alvo não bate (pedido do usuário, 17/11/2026).
                                    val point = payload.origin.center + dragOffset - Offset(0f, TableDragLift.toPx())
                                    dropTarget(
                                        point, tableAnchors, currentViewport, ownSide,
                                        currentState.addableMelds, currentState.canCreateNew, currentState.canDiscardSelected,
                                    )
                                } else null
                                if (target != payload.target) tableDrag?.payload = payload.copy(target = target)
                            },
                            onDragEnd = {
                                if (carryingThis) {
                                    // Recalcula o alvo agora (em vez de confiar só no que ficou de `onDrag`): um
                                    // gesto rápido o bastante pode soltar sem outro evento de movimento depois da
                                    // promoção, deixando `payload.target` parado em `null` mesmo em cima de um
                                    // alvo válido. Mesmo ponto de `onDrag` (com a subida descontada, acima). Nada
                                    // no alvo (soltou fora de qualquer área válida): a seleção (incluindo uma
                                    // promoção desta vez) só fica como está, sem baixar/descartar.
                                    val payload = tableDrag?.payload
                                    val target = payload?.let {
                                        dropTarget(
                                            it.origin.center + dragOffset - Offset(0f, TableDragLift.toPx()),
                                            tableAnchors, currentViewport, ownSide,
                                            currentState.addableMelds, currentState.canCreateNew, currentState.canDiscardSelected,
                                        )
                                    }
                                    if (payload != null && target != null) {
                                        // Mantém o alvo aceso (destaque no máximo) durante os 0,3s de espera —
                                        // sem isso um gesto rápido o bastante soltava com `payload.target` ainda
                                        // `null` (nunca atualizado por outro `onDrag`) e nada ficava destacado.
                                        val litPayload = payload.copy(target = target)
                                        tableDrag?.payload = litPayload
                                        val frozenOffset = dragOffset
                                        val cards = payload.cards
                                        tableDrag?.confirmDrop(
                                            held = litPayload,
                                            cards = cards,
                                            target = target,
                                            topLeftFor = { index -> dragCardTopLeft(payload, frozenOffset, index, density) },
                                            cardPx = cardPx,
                                            anchors = rawAnchors,
                                            // Nunca confia só no que valia ao soltar o dedo: durante os 0,3s de
                                            // espera o jogador pode tocar em outra coisa (ex.: ✕ Limpar, ou outra
                                            // carta) — só despacha se a seleção e o alvo continuarem exatamente
                                            // os mesmos (nada automático/irreversível por causa do atraso).
                                            stillValid = {
                                                currentState.selected.toSet() == cards.toSet() && when (target) {
                                                    is DropTarget.Meld -> MeldId(target.meldId) in currentState.addableMelds
                                                    DropTarget.NewMeld -> currentState.canCreateNew
                                                    DropTarget.Discard -> currentState.canDiscardSelected
                                                }
                                            },
                                            dispatch = {
                                                when (target) {
                                                    is DropTarget.Meld -> events.onAddToMeld(MeldId(target.meldId))
                                                    DropTarget.NewMeld -> events.onNewMeld()
                                                    DropTarget.Discard -> events.onDiscard()
                                                }
                                            },
                                        )
                                    } else {
                                        // Soltou fora de qualquer alvo válido (pedido do usuário, 19/11/2026):
                                        // em vez de apagar o overlay na hora (a carta "piscava" de volta pro
                                        // lugar original sem transição), anima a volta — ver `cancelDrop`.
                                        payload?.let { tableDrag?.cancelDrop(it) }
                                    }
                                } else {
                                    // Nunca saiu da mão: confirma a reordenação do bloco (mesmo que o bloco seja
                                    // só a carta tocada) e libera o overlay — a seleção feita ao pegar a carta
                                    // continua valendo de qualquer jeito (não é desfeita por ter só reordenado).
                                    if (draft != dragStartOrder) {
                                        val group = tableDrag?.payload?.cards ?: emptyList()
                                        val full = currentToFullHand(draft)
                                        val committed = if (group.isEmpty() || group.all { it in localGroup }) {
                                            full
                                        } else {
                                            // "Separar" com a seleção espalhada pelas 2 colunas: o bloco só
                                            // reordenou de verdade dentro da coluna tocada (`localGroup`); a(s)
                                            // carta(s) da OUTRA coluna (ex.: um coringa) precisam ir junto, perto
                                            // de onde o bloco local acabou — "todas as cartas se movem de uma vez"
                                            // (pedido do usuário), não só as da coluna tocada.
                                            val groupSet = group.toSet()
                                            val rest = full.filterNot { it in groupSet }
                                            val at = full.take(full.indexOfFirst { it in localGroup }).count { it !in groupSet }
                                            rest.toMutableList().apply { addAll(at.coerceIn(0, size), group) }
                                        }
                                        events.onHandReorder(committed)
                                    }
                                    tableDrag?.payload = null
                                }
                                dragCard = null; dragOffset = Offset.Zero; dragStartRect = null; dragStartSlots = emptyList()
                            },
                            onDragCancel = {
                                // 17/11/2026: `detectDragGesturesAfterLongPress` chama onDragCancel até pro
                                // gesto OCIOSO (nunca chegou a virar toque longo) quando a corrotina dele é
                                // cancelada. Só quem é dono do arrasto ativo (`dragCard == card`) pode tocar no
                                // estado compartilhado.
                                if (dragCard != card) return@detectDragGesturesAfterLongPress
                                if (!carryingThis) {
                                    draft = dragStartOrder
                                    tableDrag?.payload = null
                                } else {
                                    // Gesto cancelado já fora da mão (ex.: o sistema interrompeu o toque) — mesma
                                    // animação de volta do solto inválido, não um desaparecimento seco.
                                    tableDrag?.payload?.let { tableDrag.cancelDrop(it) }
                                }
                                dragCard = null; dragOffset = Offset.Zero; dragStartRect = null; dragStartSlots = emptyList()
                            },
                        )
                    }
                HandCardItem(card, state, events, strings, hasSelection, greenLed, landing, compact = compact, extra = extra)
            }
        }
    }
    }
}

/** Um quarto do toque longo padrão (17/11 + 18/11/2026), só pro arrasto da mão ([CardFlow]); delega o resto do [ViewConfiguration]. */
private class FastLongPressViewConfiguration(private val base: ViewConfiguration) : ViewConfiguration by base {
    override val longPressTimeoutMillis: Long get() = base.longPressTimeoutMillis / 4
}

/** Distância (ao quadrado) de [point] até a borda de [this]; zero se [point] já está dentro. */
private fun Rect.distanceTo(point: Offset): Float {
    val dx = when {
        point.x < left -> left - point.x
        point.x > right -> point.x - right
        else -> 0f
    }
    val dy = when {
        point.y < top -> top - point.y
        point.y > bottom -> point.y - bottom
        else -> 0f
    }
    return dx * dx + dy * dy
}

/**
 * Uma carta da mão: o verso (distribuindo ou escondida) ou a carta de verdade, com seleção, realce, encaixe no
 * adversário e selo de nova. [extra] entra no fim da cadeia de modificadores (depois do toque/seleção): usado pelo
 * arrasto de [CardFlow], que não muda nada do que a carta já faz sozinha.
 */
@Composable
private fun HandCardItem(
    card: Card,
    state: GameUiState,
    events: TableEvents,
    strings: HandCardStrings,
    hasSelection: Boolean,
    greenLed: Boolean,
    landing: Set<Card>,
    /** telas-app.md 3.8 (07/12/2026): mostra a carta em [CardSize.HAND_COMPACT] em vez de [CardSize.MEDIUM]. */
    compact: Boolean = false,
    extra: Modifier = Modifier,
) {
    val handCardSize = if (compact) CardSize.HAND_COMPACT else CardSize.MEDIUM
    val selected = card in state.selected
    val isNew = card in state.newCards
    val emphasis = handEmphasis(selected, card in state.highlighted, hasSelection, state.isHumanTurn, greenLed)
    // §17.7 b2 Yellow-LED: círculo amarelo (e pulso) nas cartas que se encaixam no jogo do adversário.
    val fit = state.opponentFits[card] ?: com.gtranca.engine.OpponentFit.NONE
    val fitText = when (fit) {
        com.gtranca.engine.OpponentFit.NONE -> ""
        com.gtranca.engine.OpponentFit.FITS -> strings.opponentFits
        com.gtranca.engine.OpponentFit.CLOSES_CANASTA -> strings.opponentCloses
    }
    val emphasisText = when (emphasis) {
        CardEmphasis.SELECTED -> strings.selected
        CardEmphasis.SUBTLE -> strings.playable
        CardEmphasis.STRONG -> strings.completes
        CardEmphasis.DIMMED -> strings.notWithSelection
        CardEmphasis.NONE -> ""
    }
    // §3.8.1/§3.8.2 (15/11/2026, ampliado 19/11/2026 com GUESSING): [OwnHandCover.GUESSING] (palpite da
    // distribuição certeira ainda não resolvido) e [OwnHandCover.DEALING] (distribuição em andamento, só
    // apresentação local) têm prioridade sobre [OwnHandCover.HIDDEN] ("Esconder cartas" do multijogador) — ver
    // [ownHandCover]. Nenhum dos três é uma jogada: nenhum entra em `legalActions`.
    when (ownHandCover(state.dealPending, state.handHidden, state.isDealGuessing)) {
        OwnHandCover.GUESSING -> {
            // Achado do usuário (19/11/2026): a mão do motor já está completa durante o palpite (§3.6 não muda
            // cartas), mas não deve aparecer — só o monte ficava escondido antes desta correção. Vira sozinha,
            // sem toque, quando os dois palpites resolvem e a distribuição de verdade começa (dealPending liga).
            Box(
                Modifier
                    .anchor(AnimAnchor.HandCard(card))
                    .semantics { contentDescription = strings.guessing }
                    .testTag("hand-card-guessing")
                    .then(extra),
            ) { com.gtranca.ui.cards.CardBack(size = handCardSize) }
            return
        }
        OwnHandCover.DEALING -> {
            // Não é uma jogada nem precisa ser sincronizado pela rede (a distribuição que conta é a desta
            // tela); vira sozinha, sem toque nenhum, quando `dealPending` zera (`dealDone`). Sem clique
            // (não é uma escolha do jogador, como `handHidden` é) nem seleção.
            Box(
                Modifier
                    .anchor(AnimAnchor.HandCard(card))
                    .alpha(if (card in landing) 0f else 1f)
                    .semantics { contentDescription = strings.dealing }
                    .testTag("hand-card-dealing")
                    .then(extra),
            ) { com.gtranca.ui.cards.CardBack(size = handCardSize) }
            return
        }
        OwnHandCover.HIDDEN -> {
            // Mão escondida: só o verso (nada revelado); tocar avisa para mostrar as cartas.
            Box(
                Modifier
                    .anchor(AnimAnchor.HandCard(card))
                    .clickable(onClickLabel = strings.hidden) { events.onCardClick(card) }
                    .semantics { contentDescription = strings.hidden }
                    .testTag("hand-card-hidden")
                    .then(extra),
            ) { com.gtranca.ui.cards.CardBack(size = handCardSize) }
            return
        }
        OwnHandCover.NONE -> Unit
    }
    PlayingCard(
        card,
        Modifier
            .anchor(AnimAnchor.HandCard(card))
            .alpha(if (card in landing) 0f else 1f)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { events.onCardClick(card) })
            .semantics {
                stateDescription = listOf(emphasisText, fitText, if (isNew) strings.newDescription else "").filter { it.isNotEmpty() }.joinToString(", ")
            }
            .testTag("hand-card-$card")
            .then(extra),
        size = handCardSize,
        emphasis = emphasis,
        badge = if (isNew) strings.new else null,
        opponentFit = fit,
    )
}

/**
 * "Ordem:" e três botões de ícone: Valor e Naipe (um dos dois sempre escolhido) e, à parte, a chave de separar os
 * 3 pretos e coringas numa coluna à esquerda (ligada: o resto segue o critério escolhido; desligada: não interfere).
 */
/** Ainda não houve jogada do próprio jogador nesta partida. */
@Composable
private fun NoOwnPlayDialog(onDismiss: () -> Unit) {
    GDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("seat-detail-dialog"),
        title = { Text(stringResource(R.string.own_last_play_title)) },
        text = { Text(stringResource(R.string.own_last_play_none)) },
        confirmButton = { androidx.compose.material3.TextButton(onDismiss, Modifier.testTag("seat-detail-close")) { Text(stringResource(R.string.close)) } },
    )
}

/** Mesa multijogador: olho (mostrando) ou olho riscado (escondida); alvo de 48 dp. */
@Composable
private fun HideHandButton(hidden: Boolean, onToggle: () -> Unit) {
    val description = stringResource(if (hidden) R.string.hand_show else R.string.hand_hide)
    Box(
        Modifier
            .size(48.dp)
            .clickable(onClickLabel = description, role = Role.Switch, onClick = onToggle)
            .semantics { contentDescription = description }
            .testTag("hand-hide"),
        contentAlignment = Alignment.Center,
    ) { com.gtranca.ui.theme.EyeIcon(OnTable, crossed = hidden, size = 24.dp) }
}

/**
 * "Ordem:" e três controles sempre visíveis: Valor e Naipe (nenhum marcado durante [manualOverride] — o jogador
 * arrastou uma carta pra outra posição e a mão parou de seguir critério nenhum) e, à parte, a chave de separar os
 * 3 pretos e coringas numa coluna à esquerda (continua visível durante [manualOverride], só com aparência
 * desativada — cinza, sem reagir ao toque — já que não existe sem um critério ativo; 16-17/11/2026).
 */
@Composable
private fun SortSelector(current: HandSort, manualOverride: Boolean, separate: Boolean, onChange: (HandSort) -> Unit, onToggleSpecial: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.hand_order), color = OnTable, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.selectableGroup()) {
            listOf(HandSort.BY_RANK to R.string.sort_rank, HandSort.BY_SUIT to R.string.sort_suit).forEach { (sort, label) ->
                val selected = sort == current && !manualOverride
                val description = stringResource(label)
                SortButton(
                    selected = selected,
                    modifier = Modifier
                        .selectable(selected = selected, role = Role.RadioButton, onClick = { onChange(sort) })
                        .semantics { contentDescription = description }
                        .testTag("sort-${sort.name.lowercase()}"),
                ) { color ->
                    when (sort) {
                        HandSort.BY_RANK -> Text("A K", color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        HandSort.BY_SUIT -> Text("♠︎♥︎", color = color, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        }
        val description = stringResource(R.string.sort_special)
        SortButton(
            selected = separate && !manualOverride,
            enabled = !manualOverride,
            modifier = Modifier
                .toggleable(value = separate, enabled = !manualOverride, role = Role.Switch, onValueChange = { onToggleSpecial() })
                .semantics { contentDescription = description }
                .testTag("sort-custom"),
        ) { color -> SplitColumnIcon(color, Modifier.size(20.dp)) }
    }
}

/** Botão redondo de 48dp de área de toque; [selected] = preenchido em amarelo; [enabled] = false fica cinza (aparência desativada, mas continua visível). */
@Composable
private fun SortButton(selected: Boolean, enabled: Boolean = true, modifier: Modifier, content: @Composable (Color) -> Unit) {
    val borderColor = when {
        selected -> GColors.Champagne
        enabled -> GColors.Steel.copy(alpha = 0.6f)
        else -> GColors.Steel.copy(alpha = 0.3f)
    }
    val contentColor = when {
        selected -> GColors.OnGold
        enabled -> OnTable
        else -> GColors.Steel.copy(alpha = 0.5f)
    }
    Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(36.dp)
                .then(if (selected) Modifier.background(GoldBrush, CircleShape) else Modifier)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) { content(contentColor) }
    }
}

/** Ícone de "exceção à esquerda": uma coluna de cartas separada por um traço das demais, desenhado no código. */
@Composable
private fun SplitColumnIcon(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val corner = CornerRadius(w * 0.06f)
        val card = Size(w * 0.22f, h * 0.36f)
        val stroke = Stroke(width = w * 0.07f)
        // Coluna separada (preenchida): duas cartas.
        drawRoundRect(color, Offset(w * 0.02f, h * 0.08f), card, corner)
        drawRoundRect(color, Offset(w * 0.02f, h * 0.56f), card, corner)
        // Traço divisor.
        drawLine(color, Offset(w * 0.36f, h * 0.02f), Offset(w * 0.36f, h * 0.98f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
        // Demais cartas (contornos): grade 2 × 2.
        listOf(0.46f, 0.74f).forEach { x ->
            listOf(0.08f, 0.56f).forEach { y ->
                drawRoundRect(color, Offset(w * x, h * y), card, corner, style = stroke)
            }
        }
    }
}

/** Ícone de bandeira (desistir), desenhado no código. */
@Composable
private fun FlagIcon(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        drawLine(OnTable, Offset(w * 0.2f, w * 0.08f), Offset(w * 0.2f, w * 0.95f), strokeWidth = w * 0.1f, cap = StrokeCap.Round)
        val flag = Path().apply {
            moveTo(w * 0.25f, w * 0.1f); lineTo(w * 0.85f, w * 0.28f); lineTo(w * 0.25f, w * 0.5f); close()
        }
        drawPath(flag, OnTable)
    }
}

@Composable
private fun DiscardPileDialog(pile: List<Card>, onDismiss: () -> Unit) {
    GDialog(
        onDismissRequest = onDismiss,
        title = { Text(countText(R.plurals.discard_pile_dialog_title, R.string.discard_pile_empty, pile.size)) },
        text = {
            FlowRow(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                pile.forEach { PlayingCard(it, size = CardSize.MEDIUM) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}

/** "Baixar" com mais de uma possibilidade: cada opção com as cartas, o destino e os pontos que acrescenta. */
@Composable
private fun MeldChoiceDialog(options: List<Action>, view: PlayerView, events: TableEvents) {
    GDialog(
        onDismissRequest = events::onDismissMeldChoice,
        title = { Text(stringResource(R.string.meld_choice_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).testTag("meld-choice"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                options.forEach { option ->
                    val destination = when (option) {
                        is Action.AddToMeld -> {
                            val melds = view.tables[view.side.index].melds
                            val index = melds.indexOfFirst { it.id == option.meldId }
                            stringResource(
                                if (view.mode == GameMode.DUPLAS) R.string.plan_dest_add_team else R.string.plan_dest_add,
                                index + 1,
                            )
                        }
                        else -> stringResource(R.string.plan_dest_new)
                    }
                    val gain = PlanRanking.meldGain(option, view)
                    val points = pluralStringResource(R.plurals.meld_choice_points, gain, gain)
                    val cards = HumanTurnResolver.handCardsOf(option)
                    val description = cards.labels() + ": " + destination + ", " + points
                    GButton(
                        onClick = { events.onMeldChosen(option) },
                        kind = GButtonKind.Secondary,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = description },
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
                                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                            ) {
                                cards.forEach { PlayingCard(it, size = CardSize.SMALL, describe = false) }
                            }
                            Text(destination, textAlign = TextAlign.Center)
                            DestinationMeld(option, view)
                            Text(points, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(events::onDismissMeldChoice) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Cartas do jogo da mesa que recebe o acréscimo (desenhadas, menores), ou nada para jogo novo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DestinationMeld(option: Action, view: PlayerView) {
    val meldId = when (option) {
        is Action.AddToMeld -> option.meldId
        is Action.TakeDiscardPile -> (option.plan as? DiscardPlan.AddToMeld)?.meldId
        else -> null
    } ?: return
    val cards = view.tables[view.side.index].meld(meldId)?.cards ?: return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy((-12).dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        modifier = Modifier.alpha(0.85f),
    ) {
        cards.forEach { PlayingCard(it, size = CardSize.SMALL, describe = false) }
    }
}

@Composable
private fun PlanChoiceDialog(options: List<Action.TakeDiscardPile>, view: PlayerView, events: TableEvents) {
    val top = view.discardTop
    // Planos que só diferem pelo coringa usado aparecem uma vez (com o primeiro coringa), depois agrupados e
    // ordenados por PlanRanking.forDiscardDialog (pedido do usuário, 27/11/2026: ver docs/telas-app.md §4).
    val display = remember(options, view) { PlanRanking.forDiscardDialog(options.distinctBy { planKey(it) }, view) }
    GDialog(
        onDismissRequest = events::onDismissPlanChoice,
        title = { Text(stringResource(R.string.plan_choice_title)) },
        text = {
            // Todos os planos, com rolagem; cada um diz o destino, as cartas da mão que usa (§5.1) e os pontos.
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).testTag("plan-choice"),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                display.forEach { entry ->
                    val option = entry.action
                    val plan = option.plan
                    val handCards = when (plan) {
                        is DiscardPlan.NewMeld -> plan.handCards
                        is DiscardPlan.AddToMeld -> plan.handCards
                    }
                    val destination = when (plan) {
                        is DiscardPlan.NewMeld -> stringResource(R.string.plan_dest_new)
                        is DiscardPlan.AddToMeld -> {
                            // §6.4 pode haver grupos repetidos: o número do jogo os distingue.
                            val melds = view.tables[view.side.index].melds
                            val index = melds.indexOfFirst { it.id == plan.meldId }
                            stringResource(
                                if (view.mode == GameMode.DUPLAS) R.string.plan_dest_add_team else R.string.plan_dest_add,
                                index + 1,
                            )
                        }
                    }
                    val pointsText = stringResource(R.string.plan_choice_points, entry.pointsBefore, entry.pointsAfter)
                    val used = listOfNotNull(top) + handCards
                    val description = used.labels() + ": " + destination + ", " + pointsText
                    GButton(
                        onClick = { events.onPlanChosen(option) },
                        kind = GButtonKind.Secondary,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = description },
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            PlannedMeld(planResult(plan, top, view), top, handCards)
                            Text(destination, textAlign = TextAlign.Center)
                            PlanPointsRow(entry.pointsBefore, entry.pointsAfter)
                        }
                    }
                }
                Text(stringResource(R.string.plan_choice_hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(events::onDismissPlanChoice) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Pontos do conjunto antes desta jogada (à esquerda, 0 num jogo novo) e depois dela, se o jogador a fizer (à
 * direita, já com a canastra que fecharia) — pedido do usuário, 27/11/2026. Destaque dourado quando a jogada
 * acrescenta pontos.
 */
@Composable
private fun PlanPointsRow(before: Int, after: Int) {
    Text(
        stringResource(R.string.plan_choice_points, before, after),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (after > before) FontWeight.Bold else FontWeight.Normal),
        color = if (after > before) GColors.Gold else OnTable.copy(alpha = 0.85f),
    )
}

/**
 * Cartas do jogo como ficaria na mesa depois de pegar o lixo com [plan]: a ordem vem do próprio conjunto montado
 * (`Meld.create`/`Meld.add`, só para desenhar; a jogada aplicada é a de `legal`). Sem conseguir montar, topo + mão.
 */
private fun planResult(plan: DiscardPlan, top: Card?, view: PlayerView): List<Card> {
    val incoming = listOfNotNull(top) + when (plan) {
        is DiscardPlan.NewMeld -> plan.handCards
        is DiscardPlan.AddToMeld -> plan.handCards
    }
    val built = when (plan) {
        is DiscardPlan.NewMeld -> Meld.create(incoming, view.rules).getOrNull()
        is DiscardPlan.AddToMeld -> view.tables[view.side.index].meld(plan.meldId)?.add(incoming, view.rules)?.getOrNull()
    }
    return built?.cards ?: incoming
}

/**
 * Jogo sobreposto como na mesa (cada carta por baixo da que está à direita, inclusive a destacada), com três
 * realces (pedido do usuário, 27/11/2026) para o jogador identificar a origem de cada carta: a do **descarte**
 * ([top], borda dourada e elevada), as da **mão** usadas no plano ([handCards], borda azul — [CardEmphasis.STRONG],
 * o mesmo realce de "completa a jogada" da própria mão) e as **já baixadas** no conjunto antes desta jogada (um
 * pouco escurecidas — [CardEmphasis.DIMMED]; só existem num acréscimo, nunca num jogo novo).
 */
@Composable
private fun PlannedMeld(cards: List<Card>, top: Card?, handCards: List<Card>) {
    val step = 14.dp
    val size = CardSize.SMALL
    val handPool = handCards.toMutableList()
    Box(Modifier.width(size.width + step * (cards.size - 1).coerceAtLeast(0)).height(size.height + 6.dp)) {
        cards.forEachIndexed { i, card ->
            val isDiscard = card == top
            val isFromHand = !isDiscard && handPool.remove(card)
            val position = Modifier.offset(x = step * i, y = if (isDiscard) 0.dp else 6.dp)
            val emphasis = when {
                isFromHand -> CardEmphasis.STRONG
                !isDiscard -> CardEmphasis.DIMMED
                else -> CardEmphasis.NONE
            }
            PlayingCard(
                card,
                if (isDiscard) position.border(2.dp, GColors.Gold, RoundedCornerShape(Corner.xs)).testTag("plan-discard-card") else position,
                size = size,
                emphasis = emphasis,
                describe = false,
            )
        }
    }
}

/**
 * §3.5/§6.5 troca de 3 vermelho de outro assento: faixa com quem trocou e a carta, por alguns instantes (a
 * reposição dele nunca é revelada). Ao terminar, o 3 vermelho entra na mesa do lado.
 */
@Composable
private fun SwapAnnouncement(notice: RedThreeNotice, mode: GameMode, viewerSeat: Seat, persona: com.gtranca.game.Persona?) {
    val text = bannerText(mode, notice, viewerSeat, persona)
    val shown = remember(notice.id) { MutableTransitionState(false).apply { targetState = true } }
    // O som do 3 vermelho toca junto com o aviso (não na chegada da carta à mesa, que vem depois).
    val sound = LocalSound.current
    LaunchedEffect(notice.id) { sound.play(SoundEffect.CHIME) }
    // Véu leve sobre a mesa (não bloqueia toques) e o anúncio centralizado; some quando a troca termina.
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
        AnimatedVisibility(shown, enter = fadeIn() + scaleIn(initialScale = 0.7f)) {
            // Parceiro em verde, adversário em vermelho (mesmas cores nas bordas e no fundo).
            val role = SeatRole.of(mode, notice.seat, viewerSeat)
            val partner = role == SeatRole.PARTNER || role == SeatRole.YOU
            val accent = if (partner) GColors.Emerald else GColors.Ruby
            val shape = RoundedCornerShape(Corner.lg)
            val fill = if (partner) listOf(Color(0xFF0B4A36), Color(0xFF136B4D)) else listOf(GColors.Bordeaux, Color(0xFF9C2440))
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.md)
                    .shadow(Elevation.dialog, shape)
                    .background(Brush.horizontalGradient(fill), shape)
                    .border(2.dp, accent, shape)
                    .padding(horizontal = Spacing.md, vertical = Spacing.sm)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                    .testTag("red-three-banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
            ) {
                persona?.let { com.gtranca.ui.persona.PersonaAvatar(it, 36.dp) }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    notice.cards.forEach { PlayingCard(it, size = CardSize.SMALL) }
                }
                Text(
                    text,
                    modifier = Modifier.weight(1f, fill = false),
                    color = GColors.Ivory,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Intensidade atual do pulso de canastra (0 = em repouso); exposta na semântica para os testes. */
val CanastaPulseKey = SemanticsPropertyKey<Float>("CanastaPulse")
var SemanticsPropertyReceiver.canastaPulse by CanastaPulseKey

/** Cor do destaque de canastra suja fechada (§7). */

/** Posições dos elementos da mesa (coordenadas da raiz), registradas por [anchor]; `null` fora da mesa. */
private val LocalAnchors = staticCompositionLocalOf<MutableMap<AnimAnchor, Rect>?> { null }

/** Cartas com voo em andamento: ficam invisíveis no destino (mantendo o lugar) até o voo chegar. */
private val LocalLanding = staticCompositionLocalOf<Set<Card>> { emptySet() }

/** Área visível da mesa (coordenadas da raiz, dentro da rolagem): só para o arrasto até a mesa saber se o dedo
 * está mesmo visível (16/11/2026) — ver [dropTarget]. */
private val LocalTableViewport = staticCompositionLocalOf<Rect?> { null }

/**
 * Cartas carregadas da mão até a mesa agora (16/11/2026, arrastar pra baixar/descartar): a origem (posição da
 * carta tocada ao começar o gesto) e o alvo embaixo do dedo agora, em coordenadas de raiz — o mesmo espaço de
 * [LocalAnchors]. [offset] fica fora de [payload] de propósito: muda a cada quadro do arrasto e só a camada de
 * overlay lê ele (via `Modifier.offset{}`, fase de layout, sem recompor nada) — [payload] só muda quando o grupo
 * carregado ou o alvo em baixo mudam de verdade, bem mais raro, já que cada leitura dele recompõe toda carta da
 * mão e os dois lados da mesa (o destaque de quem vai receber a solta).
 */
internal class TableDragState(
    private val scope: CoroutineScope,
    private val hand: () -> List<Card>,
    private val landing: () -> Set<Card>,
) {
    // 17/11/2026 (achado do `advisor`, bug real — não um ajuste cosmético): `referentialEqualityPolicy()`, NÃO
    // a política padrão (`structuralEqualityPolicy`). `confirmDrop` depende de comparação `===` (`payload !==
    // held`) pra saber se ainda é o dono do arrasto. Com a política padrão, escrever um `TableDragPayload`
    // (data class) estruturalmente IGUAL ao que já estava lá — exatamente o caso de `onDragEnd`, que faz
    // `payload.copy(target = target)` quando `onDrag` já tinha escrito o MESMO `target` — é tratado como
    // no-op pelo `mutableStateOf`: a referência antiga continua lá. `confirmDrop` então acha que não é mais o
    // dono (`payload !== held`) e desiste ANTES do `try/finally` — nunca despacha, nunca limpa o overlay, que
    // fica preso até outro arrasto sobrescrever. Resolvido o bug "preciso tocar no botão depois de soltar"
    // relatado pelo usuário (17/11/2026) com prints de conjunto, novo jogo e descarte todos presos na tela.
    var payload by mutableStateOf<TableDragPayload?>(null, referentialEqualityPolicy())
    var offset by mutableStateOf(Offset.Zero)

    /** Verdadeiro enquanto o grupo largado numa área inválida (ou com o gesto cancelado fora da mão) está
     * voltando pro lugar de origem (ver [cancelDrop]) — [DraggedHandCard] usa para tocar a animação de volta e
     * encolher de novo ao tamanho normal (`moving = false`), em vez de simplesmente desaparecer. */
    var returning by mutableStateOf(false)

    /** Cartas do grupo carregado cujo voo de verdade já começou a aparecer ([FlyingCard] saiu da fase `BEFORE`,
     * via [takeoff]) — o [TableDragOverlay] para de desenhá-las assim que entram aqui, senão ficaria uma cópia
     * parada no ponto da solta por baixo da carta voando de verdade (ver [confirmDrop]). */
    var tookOff by mutableStateOf<Set<Card>>(emptySet())

    /** Cartas que algum [confirmDrop] em andamento está mesmo esperando decolar agora — não um estado observado
     * pela UI (não precisa de `mutableStateOf`, só este objeto lê). Sem este portão, [takeoff] aceitaria TODA
     * carta que sai da própria mão por qualquer jogada (inclusive pelos botões de sempre) e ficaria presa em
     * [tookOff] para sempre (nada depois tira ela de lá) — a próxima vez que ESSA MESMA carta voltasse pra mão
     * (ex.: pegar o lixo de volta) e fosse arrastada de novo, o overlay nunca a desenharia, e `confirmDrop`
     * liberaria na hora, sem nunca ter esperado o voo de verdade aparecer. */
    private var awaiting: Set<Card> = emptySet()

    /** Chamado por toda [FlyingCard] cuja origem é a própria mão, assim que ela sai da fase `BEFORE` (ver
     * `FlightsLayer`) — só conta se algum [confirmDrop] estiver mesmo esperando por essa carta agora ([awaiting]);
     * o resto (toda jogada de botão, ou um arrasto antigo já concluído) passa por aqui à toa, sem efeito. */
    fun takeoff(card: Card) {
        if (card in awaiting) tookOff = tookOff + card
    }

    /**
     * Confirma a solta (pedido do usuário, 17/11/2026): espera [TableDragHoldMillis] com a carta congelada onde
     * foi solta — [held] continua sendo [payload] o tempo todo, então o overlay não muda nada sozinho — confere
     * que a seleção e o alvo ainda valem (nunca confia só no que valia no instante de soltar: o jogador pode
     * tocar outra coisa durante a espera; "nada automático" — ver `feedback-no-auto-irreversible`). Duas fases
     * depois disso, sempre limpando tudo no [finally] (nunca trava o overlay na tela pra sempre, mesmo numa
     * recusa do motor ou numa resposta mais lenta num convidado do multijogador):
     * 1. Grava a posição congelada de cada carta como a âncora `HandCard` dela e despacha; espera a carta sumir
     *    de verdade de [hand] (limite [TableDragGoneTimeoutMillis]) — se der timeout (recusa, ou um diálogo que
     *    o jogador cancelou), desfaz a âncora (volta ao que era antes) e para por aqui: a carta continua na mão
     *    de verdade, não há voo nenhum pra esperar.
     * 2. Grava a âncora congelada DE NOVO (um relayout entre o despacho e a carta sumir pode ter sobrescrito com
     *    a posição real — `.anchor()` só reage a relayout de verdade, não a este `set` manual) e só então espera
     *    cada carta decolar ([tookOff], via [takeoff]) ou nunca vir a decolar de verdade — não está mais "a
     *    caminho" ([landing], o mesmo conjunto que a mesa usa pra esconder o destino até o voo chegar; cobre
     *    também animação desligada e um grupo maior que o limite de cartas por voo, que nunca ganham
     *    `FlyingCard` nenhuma). Limite bem folgado ([TableDragFlightTimeoutMillis]): a esta altura a carta já
     *    saiu da mão de verdade, então o voo É garantido (ou já nem está mais "a caminho") — é só uma rede de
     *    segurança, não uma condição esperada de acontecer.
     *
     * Soltar o overlay cedo demais na fase 1 reapareceria a carta de verdade no lugar original por 1+ quadros
     * (apagando a âncora congelada); soltar só quando o voo CHEGA (em vez de só começar, fase 2) deixaria duas
     * cópias na tela enquanto ele viaja. [hand]/[landing] (lidos via `snapshotFlow`, não um polling por tempo)
     * são os mesmos que `HandArea`/a mesa usam — não a seleção local desta carta, que para de atualizar se a
     * `CardFlow` dela for descartada (ex.: soltar o último 3 preto/coringa da coluna separada troca a mesa pro
     * fluxo sem coluna, descartando a `CardFlow` de todo mundo) — por isso tudo isto fica ligado à composição da
     * MESA (criado uma vez em `TableScreenContent`), nunca a de nenhum cartão específico.
     */
    fun confirmDrop(
        held: TableDragPayload,
        cards: List<Card>,
        target: DropTarget,
        topLeftFor: (Int) -> Offset,
        cardPx: Size,
        anchors: MutableMap<AnimAnchor, Rect>?,
        stillValid: () -> Boolean,
        dispatch: () -> Unit,
    ) {
        scope.launch {
            delay(TableDragHoldMillis)
            if (payload !== held) return@launch
            if (!stillValid()) {
                payload = null
                return@launch
            }
            val saved = cards.associateWith { anchors?.get(AnimAnchor.HandCard(it)) }
            fun pin() = cards.forEachIndexed { index, c -> anchors?.set(AnimAnchor.HandCard(c), Rect(topLeftFor(index), cardPx)) }
            fun restore() = cards.forEach { c ->
                val prev = saved[c]
                val key = AnimAnchor.HandCard(c)
                if (prev != null) anchors?.set(key, prev) else anchors?.remove(key)
            }
            val cardSet = cards.toSet()
            awaiting = awaiting + cardSet
            try {
                pin()
                dispatch()
                val left = withTimeoutOrNull(TableDragGoneTimeoutMillis) {
                    snapshotFlow { cards.none { it in hand() } }.first { it }
                } != null
                if (!left) {
                    restore()
                    return@launch
                }
                pin()
                withTimeoutOrNull(TableDragFlightTimeoutMillis) {
                    snapshotFlow { cards.all { it in tookOff || it !in landing() } }.first { it }
                }
            } finally {
                awaiting = awaiting - cardSet
                tookOff = tookOff - cardSet
                if (payload === held) payload = null
            }
        }
    }

    /**
     * Solto fora de qualquer alvo válido, ou gesto cancelado já fora da mão (pedido do usuário, 19/11/2026): sem
     * isto, o overlay era apagado na hora (`payload = null`) e a carta de verdade reaparecia no lugar original
     * já no quadro seguinte — um "pisca" sem transição nenhuma, já que o overlay e a mão nunca se sobrepunham
     * durante a volta. Agora o payload continua vivo (só com `target = null`) por [ReturnMillis] enquanto
     * [returning] fica `true`: cada [DraggedHandCard] anima a própria posição de volta ao lugar de origem (a
     * mesma trilha de entrada, ao contrário) e encolhe de novo ao tamanho normal (`moving` cai), só então o
     * overlay desaparece e a carta de verdade (que nunca parou de existir, só ficou invisível) reassume o lugar
     * — sem salto, porque os dois terminam exatamente no mesmo ponto.
     */
    fun cancelDrop(held: TableDragPayload) {
        if (payload !== held) return
        val cancelled = held.copy(target = null)
        payload = cancelled
        returning = true
        scope.launch {
            delay(ReturnMillis.toLong())
            if (payload === cancelled) payload = null
            returning = false
        }
    }
}

internal data class TableDragPayload(
    val cards: List<Card>,
    val origin: Rect,
    val target: DropTarget? = null,
    /** Retângulo de cada carta do grupo no instante em que o arrasto começou (coordenadas de raiz, igual a
     * [origin]) — alimenta a animação de entrada do [TableDragOverlay] (do lugar na mão até a posição arrastada). */
    val origins: Map<Card, Rect> = emptyMap(),
)

private val LocalTableDrag = staticCompositionLocalOf<TableDragState?> { null }

/** Duração do FLIP de posição das cartas da mão (reordenar, ou acomodar as vizinhas ao soltar) — ver [CardFlow]. */
private const val FlipMillis = 220

/** Quanto a carta "respira" de tamanho (crescimento no meio do caminho) durante o FLIP de posição — ver [CardFlow]. */
private const val CardFlipLiftBump = 0.08f

/** Duração da animação de entrada do [TableDragOverlay] (do lugar na mão até a posição arrastada) — mesmo tanto
 * do crescimento ([com.gtranca.ui.cards.PlayingCard]'s `CardLiftMillis`), pra subida/crescimento/posição andarem juntos. */
private const val DragEnterMillis = 150

/** Duração da animação de volta pro lugar de origem quando o solto é inválido ou o gesto é cancelado fora da
 * mão (pedido do usuário, 19/11/2026) — ver [TableDragState.cancelDrop]. */
private const val ReturnMillis = 200

/** Arrasto até a mesa (17/11/2026, pedido do usuário): a carta (ou o grupo) sobe esse tanto acima do ponto que o
 * dedo define, pra não ficar escondida embaixo do próprio dedo durante o arrasto. O alvo embaixo do dedo
 * (`dropTarget`) usa o mesmo deslocamento, senão o jogador mira pela carta visível mas o teste de alvo continua
 * no ponto de baixo (onde o dedo de fato está) — os dois têm que combinar. */
private val TableDragLift = 56.dp

/** Quanto tempo a carta fica parada onde foi solta antes de confirmar a jogada (pedido do usuário, 17/11/2026,
 * reduzido à metade em 18/11/2026) — dá tempo do jogador ver que acertou o alvo antes dela "sumir" da mão de vez. */
private const val TableDragHoldMillis = 150L

/** Limite de espera pela carta sumir mesmo da mão (depois de despachada) antes de desistir de segurar o overlay
 * — cobre uma recusa do motor ou uma resposta mais lenta num convidado do multijogador; nunca trava pra sempre. */
private const val TableDragGoneTimeoutMillis = 1_500L

/** Limite de espera, DEPOIS de a carta já ter saído da mão de verdade, pelo voo dela aparecer (ou deixar de estar
 * "a caminho") — bem mais folgado que [TableDragGoneTimeoutMillis]: a esta altura o voo é praticamente garantido,
 * isto é só uma rede de segurança (nunca trava o overlay pra sempre). */
private const val TableDragFlightTimeoutMillis = 10_000L

/**
 * Topo-esquerda, em coordenadas de raiz, de onde a carta [index] do grupo carregado por [payload] é desenhada
 * agora — a posição que o dedo define ([TableDragPayload.origin] + [offset]), um pouco pra cada lado (leque) e
 * [TableDragLift] mais pra cima. Usada tanto pelo [TableDragOverlay] (a cada quadro, durante o arrasto) quanto
 * pelo congelamento no solto (dentro do próprio gesto, bem depois de `onDragEnd` já ter voltado) — as duas têm
 * que concordar, senão o voo de verdade nasceria num ponto diferente de onde a carta estava visualmente parada.
 * [density] explícito (em vez de receiver `Density`) pra poder ser chamada de dentro de um `launch{}` sem
 * depender de resolução de receiver implícito atravessando escopos aninhados.
 */
private fun dragCardTopLeft(payload: TableDragPayload, offset: Offset, index: Int, density: Density): Offset =
    with(density) { payload.origin.topLeft + offset + Offset(index * 10.dp.toPx(), -TableDragLift.toPx()) }

/** Camada por cima da mesa com as cartas carregadas por [TableDragState.payload]; sem toque, some sozinha
 * quando o arrasto termina (sucesso ou não — o lugar de origem na mão nunca para de existir, só fica invisível
 * enquanto durar). */
@Composable
private fun TableDragOverlay(tableDrag: TableDragState) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    val payload = tableDrag.payload ?: return
    Box(
        Modifier.fillMaxSize().clearAndSetSemantics {}.onGloballyPositioned { origin = it.positionInRoot() },
    ) {
        payload.cards.forEachIndexed { index, card ->
            // Já decolou (o voo de verdade está aparecendo): para de desenhar a cópia parada aqui, senão fica
            // uma carta "fantasma" no ponto da solta por baixo da que está voando de verdade.
            if (card in tableDrag.tookOff) return@forEachIndexed
            key(card) { DraggedHandCard(card, index, payload, tableDrag, origin, density) }
        }
    }
}

/**
 * Uma carta do grupo arrastado, de [TableDragOverlay]: pedido do usuário (18/11/2026), ela não pode "pular"
 * direto pro ponto do arrasto — nasce no lugar em que estava na mão ([TableDragPayload.origins]) e desliza até a
 * posição arrastada ([dragCardTopLeft]) na primeira vez que entra no grupo ([enter], único por [card] — nunca
 * reanima nos quadros seguintes, só acompanha o dedo em tempo real). O crescimento (ver [PlayingCard], `moving`)
 * acontece no mesmo intervalo, pela mesma razão do voo de verdade: dar a sensação de a carta vir mais para perto
 * do jogador enquanto sai da mão.
 */
@Composable
private fun DraggedHandCard(card: Card, index: Int, payload: TableDragPayload, tableDrag: TableDragState, origin: Offset, density: Density) {
    val enter = remember(card) { Animatable(0f) }
    LaunchedEffect(card) { enter.animateTo(1f, tween(DragEnterMillis, easing = FastOutSlowInEasing)) }
    // Solto inválido ou gesto cancelado fora da mão (ver `TableDragState.cancelDrop`): a mesma trilha de
    // entrada, ao contrário — desliza de volta pra `restPoint` em vez de desaparecer. `moving = false` abaixo
    // encolhe a carta de novo ao tamanho normal no mesmo intervalo.
    val returning = tableDrag.returning
    LaunchedEffect(card, returning) {
        if (returning) enter.animateTo(0f, tween(ReturnMillis, easing = FastOutSlowInEasing))
    }
    val restPoint = remember(card) { (payload.origins[card] ?: payload.origin).topLeft }
    Box(
        Modifier.offset {
            val live = dragCardTopLeft(payload, tableDrag.offset, index, density) - origin
            val rest = restPoint - origin
            val t = enter.value
            val point = Offset(rest.x + (live.x - rest.x) * t, rest.y + (live.y - rest.y) * t)
            IntOffset(point.x.roundToInt(), point.y.roundToInt())
        },
        // 17/11/2026: a mesma borda de "selecionada" da mão — senão, com a carta tocada entrando na
        // seleção só ao começar o arrasto (e a cópia na mão escondida pelo overlay o tempo todo), o
        // jogador nunca veria esse "marcada como selecionada" até soltar o dedo.
    ) { PlayingCard(card, size = CardSize.MEDIUM, emphasis = CardEmphasis.SELECTED, moving = !returning) }
}

/** Registra a posição deste elemento como [key] para as animações da mesa. */
@SuppressLint("ModifierFactoryUnreferencedReceiver")
private fun Modifier.anchor(key: AnimAnchor): Modifier = composed {
    val anchors = LocalAnchors.current
    // Posição sem recorte: um elemento rolado para fora da área visível continua com a posição real (o voo entra
    // pela borda), em vez do retângulo vazio em (0,0) que `boundsInRoot` daria.
    if (anchors == null) this else this.onGloballyPositioned { anchors[key] = Rect(it.positionInRoot(), it.size.toSize()) }
}

/**
 * Camada por cima da mesa com as cartas voando ([CardFlight]). Não recebe toques nem aparece para o leitor de tela;
 * com animações desligadas (duração 0 ou escala do sistema 0) não desenha nada.
 *
 * Um único relógio (ms desde que a camada ganhou voos) toca todas as cartas: cada [FlyingCard] só lê o valor dele e
 * deriva o próprio progresso (ancorado em quando ficou pronta e no seu atraso de escalonamento), em vez de cada
 * carta rodar a própria animação. Antes, a distribuição (até ~44 cartas em duplas) chegava a rodar outras tantas
 * animações em paralelo; agora roda uma só, mais barata e sem travar em aparelhos mais fracos.
 */
@Composable
private fun FlightsLayer(
    flights: List<CardFlight>,
    anchors: Map<AnimAnchor, Rect>,
    durationMillis: Long,
    isReady: (Long) -> Boolean,
    onTakeoff: (Card) -> Unit,
    onArrived: (Long) -> Unit,
) {
    // [durationMillis] e os atrasos dos voos já vêm escalados pelo ViewModel (escala 0 = nenhum voo).
    if (durationMillis <= 0 || flights.isEmpty()) return
    var origin by remember { mutableStateOf(Offset.Zero) }
    // §3.8.1 (regressão de 0519489, 25/11/2026): o valor inicial já é o tempo atual na MESMA base do relógio. Com 0f,
    // uma carta liberada antes do primeiro quadro (comum na mesa online, que monta a camada a cada lote de voos)
    // gravava readyAtMillis = 0 e, no quadro seguinte, o relógio saltava para o tempo do processo: voo "já pousado".
    val clock = remember { mutableFloatStateOf((System.nanoTime() - FLIGHT_CLOCK_EPOCH_NANOS) / 1_000_000f) }
    LaunchedEffect(Unit) {
        while (true) {
            // §3.8.1 (achado do usuário, 20/11/2026): o relógio conta a partir de FLIGHT_CLOCK_EPOCH_NANOS (fixo
            // do processo), nunca do instante em que ESTA composição do efeito começou — ver o KDoc da constante.
            withFrameNanos { now -> clock.floatValue = (now - FLIGHT_CLOCK_EPOCH_NANOS) / 1_000_000f }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .onGloballyPositioned { origin = it.positionInRoot() }
            .testTag("flights-layer"),
    ) {
        flights.forEach { flight ->
            key(flight.id) { FlyingCard(flight, anchors, { origin }, durationMillis, flight.delayMillis, { isReady(flight.id) }, clock, onTakeoff, onArrived) }
        }
    }
}

/**
 * Posição de [anchor] na tela. Com a [card] do voo, o ponto é o da própria carta (na mão, no conjunto, no lixo ou
 * nos 3 vermelhos): o voo sai de onde ela estava e chega onde ela aparece. Sem a posição exata, cai na região.
 */
/**
 * Região da mesa (dentro da rolagem) que precisa estar à vista para o voo até [anchor]: o conjunto, se já existe;
 * senão (conjunto novo) o fim da área de jogos do lado. `null` para destinos fora da rolagem (mão, monte, lixo...).
 */
private fun Map<AnimAnchor, Rect>.tableTarget(anchor: AnimAnchor): Rect? = when (anchor) {
    is AnimAnchor.Meld -> this[anchor] ?: this[AnimAnchor.SideArea(anchor.side)]?.let { area ->
        Rect(area.left, area.bottom - 1f, area.right, area.bottom)
    }
    is AnimAnchor.SideArea -> this[anchor]
    is AnimAnchor.RedThrees -> this[anchor] ?: this[AnimAnchor.SideArea(anchor.side)]
    else -> null
}

private fun Map<AnimAnchor, Rect>.resolve(anchor: AnimAnchor, card: Card?, dealMarginPx: Float = 0f): Rect? = when (anchor) {
    is AnimAnchor.OwnHand -> card?.let { this[AnimAnchor.HandCard(it)] } ?: this[anchor]
    is AnimAnchor.DiscardPile -> card?.let { this[AnimAnchor.DiscardCard(it)] } ?: this[anchor]
    is AnimAnchor.Meld ->
        card?.let { this[AnimAnchor.MeldCard(anchor.side, anchor.meldId, it)] } ?: this[anchor] ?: this[AnimAnchor.SideArea(anchor.side)]
    is AnimAnchor.RedThrees ->
        card?.let { this[AnimAnchor.RedThreeCard(anchor.side, it)] } ?: this[anchor] ?: this[AnimAnchor.SideArea(anchor.side)]
    // Distribuição inicial (telas.md 3.8.1): sem elemento próprio na tela, o ponto é calculado a partir dos
    // limites da mesa, bem fora da borda pedida (a carta visivelmente entra vindo de fora) — BOTTOM (R12, o
    // próprio jogador) prefere [AnimAnchor.OwnHand], perto da própria mão, em vez do fundo da tela inteira.
    is AnimAnchor.DealEntry -> dealEntryOrigin(anchor.edge, this[AnimAnchor.TableBounds], this[AnimAnchor.OwnHand], dealMarginPx)
    else -> this[anchor]
}

/** Onde soltar a seleção carregada até a mesa (16/11/2026): um conjunto do próprio lado, o espaço de conjunto
 * novo ou o lixo. */
internal sealed interface DropTarget {
    data class Meld(val meldId: Int) : DropTarget
    data object NewMeld : DropTarget
    data object Discard : DropTarget
}

/**
 * Para onde a seleção carregada em [point] (coordenadas de raiz) iria se soltasse agora, ou `null` se nenhum
 * alvo aceita — pura, não decide legalidade nenhuma: só lê o que [addableMelds]/[canCreateNew]/
 * [canDiscardSelected] (todos derivados de `legalActions` no `GameViewModel`) já autorizam. Exige também que
 * [point] esteja dentro de [viewport]: como `anchors` guarda a posição de cada elemento sem recorte (comentário
 * em `Modifier.anchor`), um conjunto só visualmente escondido atrás do cabeçalho não pode aceitar a solta, já
 * que o dedo mesmo nunca estaria ali de verdade.
 */
internal fun dropTarget(
    point: Offset,
    anchors: Map<AnimAnchor, Rect>,
    viewport: Rect?,
    ownSide: Int,
    addableMelds: Set<MeldId>,
    canCreateNew: Boolean,
    canDiscardSelected: Boolean,
): DropTarget? {
    if (viewport != null && !viewport.contains(point)) return null
    // §6.4 só se acrescenta aos próprios conjuntos: o id por si só não basta pra distinguir (cada lado numera os
    // seus a partir de 0, então o mesmo número pode existir nos dois lados — achado 16/11/2026).
    anchors.entries.firstOrNull { (key, rect) ->
        key is AnimAnchor.Meld && key.side == ownSide && MeldId(key.meldId) in addableMelds && rect.contains(point)
    }?.let { return DropTarget.Meld((it.key as AnimAnchor.Meld).meldId) }
    if (canCreateNew && anchors[AnimAnchor.NewMeldSlot(ownSide)]?.contains(point) == true) return DropTarget.NewMeld
    if (canDiscardSelected && anchors[AnimAnchor.DiscardPile]?.contains(point) == true) return DropTarget.Discard
    return null
}

/**
 * [order] com as cartas de [selected] (0, 1 ou mais, não precisam estar juntas em [order]) removidas e
 * reinseridas juntas, na própria ordem relativa de [order], perto do índice [insertAt] (contado em [order],
 * ANTES de remover nada — pura, sem depender de posição ao vivo, mesmo motivo do `dragStartSlots` fixo:
 * recalcular contra um layout que já mudou criaria um ciclo de realimentação). [insertAt] fora da faixa é
 * recortado para o início/fim de [order]. 17/11/2026: generaliza o arrasto de 1 carta (mover a seleção inteira
 * junto, "na ordem da mão", pedido do usuário) — bloco de 1 cai no mesmo resultado de mover só aquela carta.
 */
internal fun blockMove(order: List<Card>, selected: Set<Card>, insertAt: Int): List<Card> {
    if (selected.isEmpty() || order.isEmpty()) return order
    val clamped = insertAt.coerceIn(0, order.size - 1)
    val block = order.filter { it in selected }
    val rest = order.filterNot { it in selected }
    val firstSelectedIndex = order.indices.first { order[it] in selected }
    // Alvejar um slot ANTES do início do bloco conta só quem está antes dele (exclusive — alcança o início da
    // mão); alvejar o próprio bloco ou depois dele conta até o slot incluído (inclusive — alcança o fim da mão
    // e, para qualquer slot dentro do próprio bloco, sempre dá o mesmo resultado: fica tudo como está). Um bloco
    // de 1 carta cai exatamente no algoritmo antigo (mover só aquela carta): os dois ramos coincidem no próprio
    // índice dela, único ponto em que um slot "antes" e "dentro" do bloco são a mesma coisa.
    val restInsertIndex = if (clamped < firstSelectedIndex) {
        order.take(clamped).count { it !in selected }
    } else {
        order.take(clamped + 1).count { it !in selected }
    }
    return rest.toMutableList().apply { addAll(restInsertIndex.coerceIn(0, size), block) }
}

/** Ponto bem fora de [bounds], pela [edge] pedida, para a origem de [AnimAnchor.DealEntry] (telas.md 3.8.1). A
 * coordenada perpendicular à borda é o centro da mesa nessa direção: não precisa alinhar a nenhum elemento. */
internal fun dealEntryPoint(bounds: Rect, edge: TableEdge, margin: Float): Rect {
    val point = when (edge) {
        TableEdge.TOP -> Offset(bounds.center.x, bounds.top - margin)
        TableEdge.BOTTOM -> Offset(bounds.center.x, bounds.bottom + margin)
        TableEdge.LEFT -> Offset(bounds.left - margin, bounds.center.y)
        TableEdge.RIGHT -> Offset(bounds.right + margin, bounds.center.y)
    }
    return Rect(point, Size.Zero)
}

/**
 * §3.8.1 R12 (correção de 15/11/2026, bug relatado pelo usuário): a origem da leva da distribuição do PRÓPRIO
 * jogador ([TableEdge.BOTTOM], `SeatRole.YOU -> TableEdge.BOTTOM` em `TableAnimations.dealEntryEdge`) saía do
 * **fundo da tela inteira** (`AnimAnchor.TableBounds`, um `Box` que ocupa até a barra de ações embaixo da mão —
 * `TableScreen.kt`, `Modifier.fillMaxSize().padding(padding).anchor(AnimAnchor.TableBounds)`), não perto da mão
 * como os demais lados saem perto do respectivo elemento. Em vez de recalcular "o contorno visível da mesa" (o
 * fundo real já fica longe da mão, atrás de toda a área de comandos), usa [ownHandBounds] (`AnimAnchor.OwnHand`)
 * como a referência: um ponto a partir do **topo** desse retângulo, com a mesma margem [margin] "para fora" dos
 * demais lados (ou seja, ainda mais para cima, fora da mão, dentro da área de jogos/mesa) — a carta nasce
 * visivelmente fora da área antes de voar para dentro da mão, igual aos outros lados. Os outros três lados
 * (TOP/LEFT/RIGHT) não têm o mesmo bug (a posição deles já corresponde às bordas reais da mesa) e continuam em
 * [dealEntryPoint] com [tableBounds]. Sem [ownHandBounds] ainda medido (1º quadro), cai no cálculo antigo como
 * rede de segurança, para nunca ficar sem nenhum ponto de origem.
 */
internal fun dealEntryOrigin(edge: TableEdge, tableBounds: Rect?, ownHandBounds: Rect?, margin: Float): Rect? {
    if (edge == TableEdge.BOTTOM && ownHandBounds != null) {
        return Rect(Offset(ownHandBounds.center.x, ownHandBounds.top - margin), Size.Zero)
    }
    return tableBounds?.let { dealEntryPoint(it, edge, margin) }
}

/** Fase de um voo no relógio compartilhado: antes do seu atraso, voando, ou já pousado. */
private enum class FlightPhase { BEFORE, FLYING, ARRIVED }

/**
 * §3.8.1 (achado do usuário, 20/11/2026): âncora FIXA do processo (não da composição) para o relógio de
 * [FlightsLayer] — `System.nanoTime()`, lido uma única vez quando esta classe carrega, bem antes de qualquer
 * distribuição começar. Antes, o relógio contava a partir de quando `FlightsLayer` tinha montado (`startNanos`
 * capturado dentro do próprio `LaunchedEffect`): se ALGO fizesse a mesa recompor inteira a ponto de `FlightsLayer`
 * ser desmontada e remontada no meio de uma distribuição (ex.: silenciar o som, que muda um `CompositionLocal`
 * `static` e força a recomposição de toda a árvore abaixo dele), o relógio voltava a zero, mas cada [FlyingCard]
 * já tinha gravado `readyAtMillis` contra o relógio ANTIGO (um número bem maior) — o resultado era as cartas
 * ficarem invisíveis (fase `BEFORE`) até o relógio NOVO, contando de novo desde zero, alcançar aquele número
 * antigo, o que podia nunca acontecer dentro da distribuição (achado do usuário: "as cartas pararam de aparecer",
 * só naquela distribuição — a seguinte já nascia com voos e `readyAtMillis` novos, consistentes entre si).
 * Ancorando em `System.nanoTime()` (a mesma base de tempo de `withFrameNanos`, documentada pelo Android) em vez
 * de "desde que este efeito começou", o relógio nunca pula para trás: mesmo que `FlightsLayer`/[FlyingCard] sejam
 * desmontados e remontados, o novo `LaunchedEffect` recomeça a contar do mesmo ponto de sempre, sem descontinuidade.
 */
private val FLIGHT_CLOCK_EPOCH_NANOS = System.nanoTime()

/**
 * Folga que a carta some depois de pousar (docs: a piscada ao chegar). [onArrived] avisa o pouso por um estado à
 * parte (`arrived`, lá na tela), que só troca a carta real de invisível para visível numa recomposição separada;
 * sem essa folga, um quadro em que a voando já sumiu mas a real ainda não apareceu pisca. Com ela, as duas ficam
 * sobrepostas por pouco tempo (imperceptível, paradas no mesmo lugar) em vez de haver um buraco sem nenhuma.
 */
private const val OVERLAY_LINGER_MILLIS = 120L

@Composable
private fun FlyingCard(
    flight: CardFlight,
    anchors: Map<AnimAnchor, Rect>,
    origin: () -> Offset,
    durationMillis: Long,
    delayMillis: Long,
    isReady: () -> Boolean,
    clock: androidx.compose.runtime.MutableFloatState,
    onTakeoff: (Card) -> Unit,
    onArrived: (Long) -> Unit,
) {
    // Instante do relógio compartilhado em que esta carta ficou liberada para voar (-1 enquanto não chegou a vez dela).
    var readyAtMillis by remember { mutableFloatStateOf(-1f) }
    LaunchedEffect(Unit) {
        // Espera a mesa mostrar o destino (rolagem até os jogos do lado), depois ancora no relógio compartilhado.
        snapshotFlow { isReady() }.first { it }
        readyAtMillis = clock.floatValue
    }
    // A batida (última jogada) voa em câmera lenta (docs/telas.md 3.9).
    val cardDurationMillis = (durationMillis * flight.durationFactor).coerceAtLeast(1f)
    val phase by remember {
        derivedStateOf {
            when {
                readyAtMillis < 0f -> FlightPhase.BEFORE
                clock.floatValue - readyAtMillis - delayMillis < 0f -> FlightPhase.BEFORE
                clock.floatValue - readyAtMillis - delayMillis < cardDurationMillis -> FlightPhase.FLYING
                else -> FlightPhase.ARRIVED
            }
        }
    }
    var overlayGone by remember { mutableStateOf(false) }
    LaunchedEffect(phase) {
        // Arrasto até a mesa (17/11/2026): avisa assim que ESTA carta sai da fase BEFORE (`!=`, não `== FLYING`
        // — um voo bem curto pode pular direto pra ARRIVED sem passar visivelmente por FLYING), pro overlay do
        // arrasto parar de desenhar a cópia parada no ponto da solta exatamente quando a de verdade aparece —
        // nem antes (abriria um vão sem nenhuma das duas visível) nem só quando ela chega (duas cópias juntas
        // durante o voo inteiro). Inofensivo pra voos que não vieram de um arrasto: `tableDrag.tookOff` só
        // importa pra quem está esperando por ela em `TableDragState.confirmDrop`.
        if (phase != FlightPhase.BEFORE && flight.from == AnimAnchor.OwnHand) flight.card?.let(onTakeoff)
        if (phase == FlightPhase.ARRIVED) {
            onArrived(flight.id)
            delay(OVERLAY_LINGER_MILLIS)
            overlayGone = true
        } else {
            overlayGone = false
        }
    }
    if (phase == FlightPhase.BEFORE || overlayGone) return
    val density = LocalDensity.current
    // A carta real da própria mão é CardSize.MEDIUM ou, com a mão compactada (3+ linhas, telas-app.md 3.8,
    // 07/12/2026), CardSize.HAND_COMPACT — os outros destinos (mesa, lixo, mortos, 3 vermelhos) são todos SMALL;
    // sem isso a carta voando ficava de um tamanho diferente da carta real no pouso, visível na sobreposição. Lê
    // o tamanho já medido do lugar de destino (`AnimAnchor.HandCard`, que já reflete o encolhimento) em vez de
    // supor MEDIUM sempre: ele é o mesmo retângulo que o pouso real vai usar.
    val size = if (flight.to == AnimAnchor.OwnHand) {
        val targetHeight = anchors.resolve(flight.to, flight.card)?.let { with(density) { it.height.toDp() } }
        val mid = (CardSize.MEDIUM.height + CardSize.HAND_COMPACT.height) / 2
        if (targetHeight != null && targetHeight < mid) CardSize.HAND_COMPACT else CardSize.MEDIUM
    } else {
        CardSize.SMALL
    }
    val half = with(density) { Offset(size.width.toPx() / 2, size.height.toPx() / 2) }
    val arcPx = with(density) { 36.dp.toPx() }
    // Margem generosa (ao menos o tamanho da carta) para AnimAnchor.DealEntry: a carta nasce visivelmente fora da
    // mesa, não apenas encostada na borda (telas.md 3.8.1). Sem efeito nos demais tipos de âncora.
    val dealMarginPx = with(density) { maxOf(size.width, size.height).toPx() + 24.dp.toPx() }
    // A distribuição inicial entra de fora da mesa (AnimAnchor.DealEntry), não do monte, mas também é informação
    // oculta virando de costas para frente (telas.md 3.8.1) — EXCETO para a própria mão ([AnimAnchor.OwnHand]):
    // enquanto a distribuição ainda está em andamento essas cartas ficam de costas até TODA ela terminar
    // ([GameUiState.dealPending], telas-app.md 3.8.2), nunca virando no meio do voo — sem isso a carta mostraria a
    // face por um instante e voltaria a ficar de costas ao pousar (coberta pelo `CardBack` real da mão).
    val dealingToOwnHand = flight.to == AnimAnchor.OwnHand && flight.from is AnimAnchor.DealEntry
    val flips = flight.card != null && !dealingToOwnHand && (flight.from == AnimAnchor.Stock || flight.from is AnimAnchor.DealEntry)
    // Progresso (0..1) desta carta a cada quadro: derivado do relógio compartilhado, nunca da sua própria animação.
    fun t(): Float = FastOutSlowInEasing.transform(((clock.floatValue - readyAtMillis - delayMillis) / cardDurationMillis).coerceIn(0f, 1f))
    Box(
        Modifier
            .offset {
                // Lido a cada quadro: acompanha rolagem e o conjunto novo que aparece no destino.
                val from = anchors.resolve(flight.from, flight.card, dealMarginPx)?.center ?: return@offset IntOffset(-10_000, -10_000)
                val to = anchors.resolve(flight.to, flight.card, dealMarginPx)?.center ?: from
                val t = t()
                // Trajeto em curva: sobe um pouco no meio do caminho.
                val arc = Offset(0f, -arcPx * sin(PI.toFloat() * t))
                val point = from + (to - from) * t + arc - origin() - half
                IntOffset(point.x.roundToInt(), point.y.roundToInt())
            }
            .graphicsLayer {
                val t = t()
                // Batida: cresce até 1,4x em 40% do trajeto, fica grande por 20% e volta ao normal ao pousar.
                val lift = if (flight.finale) GoOutDrama.flightScale(t) else 1f + 0.18f * sin(PI.toFloat() * t)
                scaleX = lift
                scaleY = lift
                shadowElevation = 6f
                // Compra do monte: a carta vira no meio do voo (verso → face).
                if (flips) rotationY = if (t < 0.5f) 180f * t else 180f * t - 180f
                cameraDistance = 12f * density.density
            },
    ) {
        // Derivado à parte: só recompõe quando o booleano muda (no cruzamento dos 50%), não a cada quadro.
        val showFace by remember {
            derivedStateOf {
                flight.card != null && !dealingToOwnHand &&
                    (!flips || (clock.floatValue - readyAtMillis - delayMillis) / cardDurationMillis >= 0.5f)
            }
        }
        if (showFace) PlayingCard(flight.card!!, size = size, describe = false) else CardBack(size = size, describe = false)
    }
}


/** Chave de um plano para o diálogo: destino e cartas da mão, com todos os coringas contados como um só tipo. */
private fun planKey(action: Action.TakeDiscardPile): Any {
    val (destination, cards) = when (val plan = action.plan) {
        is DiscardPlan.NewMeld -> "new" to plan.handCards
        is DiscardPlan.AddToMeld -> plan.meldId to plan.handCards
    }
    return Triple(destination, cards.count { it.isWild }, cards.filterNot { it.isWild }.map { it.toString() }.sorted())
}

/** Cartas por camada de profundidade do monte e dos mortos (a pilha afina a cada tantas cartas). */
private const val CARDS_PER_LAYER = 2

/**
 * Pilha de cartas viradas vista de lado: uma lâmina por [CARDS_PER_LAYER] cartas (sem limite prático), e a cada
 * 10 cartas a lâmina é dourada, como marcas de régua. A altura da pilha permite estimar quantas cartas restam.
 */
@Composable
private fun DeckStack(count: Int, anchor: AnimAnchor) {
    val size = CardSize.SMALL
    val layers = ((count + CARDS_PER_LAYER - 1) / CARDS_PER_LAYER).coerceIn(1, 60)
    val step = 1.dp
    val depth = step * (layers - 1)
    Box(Modifier.size(size.width + 2.dp, size.height + depth)) {
        // Lâminas de baixo para cima; a carta do topo fica no alto e é a âncora.
        Canvas(Modifier.matchParentSize()) {
            val cw = size.width.toPx()
            val ch = size.height.toPx()
            val s = step.toPx()
            val r = CornerRadius(cw * 0.12f)
            for (i in layers - 1 downTo 1) {
                val y = i * s
                val tick = (i * CARDS_PER_LAYER) % 10 == 0
                drawRoundRect(GColors.CardFace, Offset(0f, y), Size(cw, ch), r)
                drawRoundRect(
                    if (tick) GColors.Gold else GColors.CardBorder, Offset(0f, y), Size(cw, ch), r,
                    style = Stroke(if (tick) 1.2.dp.toPx() else 0.6.dp.toPx()),
                )
            }
        }
        CardBack(Modifier.anchor(anchor).shadow(2.dp, RoundedCornerShape(4.dp)), size = size, describe = false)
    }
}

/** Feltro esmeralda da mesa (quase oval: cantos bem grandes) com a moldura dourada biselada. */
private fun Modifier.feltTable(): Modifier {
    val shape = RoundedCornerShape(Corner.md)
    val rim = 9.dp
    return this
        .shadow(Elevation.dialog, shape)
        .drawBehind {
            // De fora para dentro: filete dourado, madeira, filete dourado e o feltro.
            val r = Corner.md.toPx()
            fun layer(inset: androidx.compose.ui.unit.Dp, brush: Brush) {
                val i = inset.toPx()
                drawRoundRect(
                    brush, Offset(i, i), androidx.compose.ui.geometry.Size(size.width - 2 * i, size.height - 2 * i),
                    androidx.compose.ui.geometry.CornerRadius((r - i).coerceAtLeast(0f)),
                )
            }
            val gold = Brush.linearGradient(listOf(GColors.Champagne, GColors.GoldDeep, GColors.Gold, GColors.GoldDeep), Offset.Zero, Offset(size.width, size.height))
            layer(0.dp, gold)
            layer(1.5.dp, Brush.verticalGradient(listOf(Color(0xFF9A5E2C), Color(0xFF5A3115))))
            layer(8.dp, gold)
            layer(rim, Brush.radialGradient(listOf(GColors.Table, GColors.TableDark), radius = 1400f))
        }
        .padding(rim)
        .clip(RoundedCornerShape((Corner.md - rim).coerceAtLeast(0.dp)))
}

/** Painel no estilo do salão (o do seletor de boosters): azul-noite em degradê com o filete dourado biselado. */
private fun Modifier.loungePanel(shape: androidx.compose.ui.graphics.Shape): Modifier = this
    .shadow(Elevation.dialog, shape)
    .background(Brush.verticalGradient(listOf(GColors.Indigo, GColors.Midnight)), shape)
    .border(2.dp, Brush.verticalGradient(listOf(GColors.Champagne, GColors.Gold, GColors.GoldDeep.copy(alpha = 0.3f))), shape)

/** Nome de quem pegou o morto ("Você" para o próprio jogador); `null` sem o assento (partida salva antiga). */
@Composable
private fun mortoTakerName(state: GameUiState, status: MortoStatus.Taken): String? {
    val seat = status.seat ?: return null
    if (seat == state.snapshot.viewerSeat) return stringResource(R.string.side_you)
    return state.personas.getOrNull(seat.index)?.shortName // na mesa o nome vai abreviado (§14.5)
}

/** Ícone de pessoa num círculo: verde = seu lado (você ou parceiro), vermelho = rival. */
@Composable
private fun PersonGlyph(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width
        drawCircle(color, w / 2)
        drawCircle(Color.White, w * 0.17f, Offset(w / 2, w * 0.36f))
        drawArc(Color.White, 180f, 180f, true, Offset(w * 0.22f, w * 0.58f), Size(w * 0.56f, w * 0.5f))
    }
}

/** Ícone de "cartas" (duas cartas sobrepostas) para as cápsulas contadoras. */
@Composable
private fun CardsGlyph(color: Color, glyphSize: Dp = 12.dp) {
    Canvas(Modifier.size(glyphSize)) {
        val w = size.width
        val card = Size(w * 0.55f, w * 0.78f)
        val r = CornerRadius(w * 0.08f)
        drawRoundRect(color.copy(alpha = 0.55f), Offset(w * 0.05f, w * 0.05f), card, r)
        drawRoundRect(color, Offset(w * 0.4f, w * 0.18f), card, r)
    }
}

/**
 * Selo da canastra (a forma diz o tipo, não só a cor): limpa = estrela cheia; suja = estrela vazada.
 * [flash] (0..1) acende um halo curto quando ela acaba de fechar.
 */
@Composable
private fun CanastaSeal(clean: Boolean, color: Color, flash: Float, modifier: Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2, size.height / 2)
        val outer = size.minDimension / 2
        if (flash > 0f) drawCircle(GColors.Champagne.copy(alpha = 0.6f * flash), outer * (1f + flash), c)
        val star = Path().apply {
            for (i in 0 until 10) {
                val a = Math.toRadians((-90 + i * 36).toDouble())
                val rr = if (i % 2 == 0) outer else outer * 0.45f
                val p = Offset(c.x + rr * kotlin.math.cos(a).toFloat(), c.y + rr * kotlin.math.sin(a).toFloat())
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
            close()
        }
        if (clean) drawPath(star, color) else drawPath(star, color, style = Stroke(width = outer * 0.25f))
    }
}

/**
 * §3.5 jogadas da vez do assento [index] para a pílula e o detalhe: a vez dele que começou e ainda não teve jogada (antes
 * da compra) não mostra mais a vez anterior; só a troca de 3 vermelho do início dela ([GameSnapshot.turnRedThrees]).
 */
internal fun com.gtranca.game.GameSnapshot.shownTurnEvents(index: Int): List<com.gtranca.engine.PublicEvent> =
    if (stage == com.gtranca.game.Stage.PLAYING && view.currentSeat.index == index && view.phase == com.gtranca.engine.model.Phase.AWAITING_DRAW) emptyList()
    else turnEvents.getOrNull(index).orEmpty()

/** Duração da subida da mesa ao topo antes da última jogada de outro jogador (docs/telas.md 3.9). */
private const val GO_OUT_LOOK_UP_MILLIS = 700
