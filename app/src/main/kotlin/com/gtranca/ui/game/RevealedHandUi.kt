package com.gtranca.ui.game

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gtranca.R
import com.gtranca.engine.model.Card
import com.gtranca.ui.cards.CardBack
import com.gtranca.ui.cards.CardSize
import com.gtranca.ui.cards.PlayingCard
import com.gtranca.ui.theme.GColors

/** Duração mínima da ampliação da mão revelada. */
private const val EXPAND_MILLIS = 300

/**
 * §11.3 relógio da virada das mãos, em viradas de uma carta ([HandReveal.angle]): parado em 0 enquanto [reveal] é falso e
 * então corre até a maior mão ([largestHand]) estar toda aberta. Sem animações, vai direto ao fim.
 */
@Composable
internal fun rememberHandRevealClock(reveal: Boolean, largestHand: Int, animationMillis: Long): State<Float> {
    val clock = remember { Animatable(0f) }
    LaunchedEffect(reveal, largestHand) {
        val end = HandReveal.span(largestHand)
        if (!reveal || animationMillis <= 0) clock.snapTo(if (reveal) end else 0f)
        else clock.animateTo(end, tween((animationMillis * end).toInt(), easing = LinearEasing))
    }
    return clock.asState()
}

/** §11.3 uma carta da pílula virando no lugar: verso até a metade do giro, aberta depois. */
@Composable
internal fun FlippingCard(card: Card, index: Int, count: Int, clock: State<Float>, modifier: Modifier = Modifier) {
    val open by remember(index, count, clock) { derivedStateOf { HandReveal.angle(index, count, clock.value) >= 90f } }
    Box(
        modifier.graphicsLayer {
            val angle = HandReveal.angle(index, count, clock.value)
            // Na segunda metade a face já é a da frente: gira de -90 a 0 para não sair espelhada.
            rotationY = if (angle < 90f) angle else angle - 180f
            cameraDistance = 12f * density
        },
    ) {
        if (open) PlayingCard(card, size = CardSize.TINY, describe = false) else CardBack(size = CardSize.TINY, describe = false)
    }
}

/** §11.3, §17.11 valor de uma mão revelada (só com o b4): "Mão: −45". */
@Composable
internal fun HandPointsLabel(points: Int, seat: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.hand_points, signedPoints(points)),
        modifier = modifier.testTag("hand-points-$seat"),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = if (points < 0) NegativePoints else GColors.Gold,
        maxLines = 1,
        softWrap = false,
    )
}

/**
 * §11.3 a mão revelada ampliada: as [cards] saem do lugar delas na pílula ([origin], em coordenadas da raiz) e crescem até um
 * painel sobre a mesa, com valor e naipe de todas à vista. Um toque (ou Voltar) as devolve ao lugar e então chama
 * [onCollapsed].
 */
@Composable
internal fun RevealedHandOverlay(
    cards: List<Card>,
    name: String,
    seat: Int,
    points: Int?,
    origin: Rect?,
    animationMillis: Long,
    onCollapsed: () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(closing) {
        val target = if (closing) 0f else 1f
        if (animationMillis <= 0) progress.snapTo(target)
        else progress.animateTo(target, tween(maxOf(EXPAND_MILLIS, animationMillis.toInt()), easing = FastOutSlowInEasing))
        if (closing) onCollapsed()
    }
    BackHandler { closing = true }
    var root by remember { mutableStateOf<Offset?>(null) }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onGloballyPositioned { root = it.positionInRoot() }
            .clickable(
                remember { MutableInteractionSource() }, indication = null,
                onClickLabel = stringResource(R.string.revealed_hand_collapse), role = Role.Button,
            ) { closing = true }
            .testTag("revealed-hand"),
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = progress.value }.background(Color.Black.copy(alpha = 0.55f)))
        val size = CardSize.MEDIUM
        val margin = 8.dp
        val inset = 12.dp
        val header = 36.dp
        val layout = remember(cards.size, maxWidth, maxHeight) {
            HandReveal.layout(
                cards.size, (maxWidth - (margin + inset) * 2).value, (maxHeight * 0.6f).value,
                size.width.value, size.height.value, gap = 4f, minStepX = 26f, minStepY = 36f,
            )
        }
        val from = origin
        val start = root
        if (from == null || start == null) return@BoxWithConstraints
        val density = LocalDensity.current
        val panelHeight = header + layout.height.dp + inset
        // Logo abaixo da pílula, sem sair da tela.
        val top = with(density) { (from.bottom - start.y).toDp() + 10.dp }
            .coerceAtMost(maxHeight - panelHeight - margin).coerceAtLeast(margin)
        val shape = RoundedCornerShape(14.dp)
        Box(
            Modifier.offset(x = margin, y = top).fillMaxWidth().padding(end = margin * 2).height(panelHeight)
                .graphicsLayer { alpha = progress.value }
                .background(GColors.Indigo, shape).border(1.dp, GColors.Gold, shape)
                .testTag("revealed-hand-panel"),
        ) {
            Row(
                Modifier.fillMaxWidth().height(header).padding(horizontal = inset),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    name, Modifier.weight(1f), color = GColors.Champagne, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (points != null) HandPointsLabel(points, seat)
            }
        }
        val left = (maxWidth - layout.width.dp) / 2
        val small = CardSize.TINY
        val smallWidth = with(density) { small.width.toPx() }
        val smallStep = if (cards.size <= 1) 0f else (from.width - smallWidth) / (cards.size - 1)
        cards.forEachIndexed { i, card ->
            val slot = layout.slots[i]
            Box(
                Modifier.offset(x = left + slot.x.dp, y = top + header + slot.y.dp).size(size.width, size.height)
                    .graphicsLayer {
                        val t = progress.value
                        val endX = (left + slot.x.dp).toPx()
                        val endY = (top + header + slot.y.dp).toPx()
                        val startScale = small.width / size.width
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = startScale + (1f - startScale) * t
                        scaleY = scaleX
                        translationX = (from.left - start.x + smallStep * i - endX) * (1f - t)
                        translationY = (from.top - start.y - endY) * (1f - t)
                    },
            ) { PlayingCard(card, size = size) }
        }
    }
}
