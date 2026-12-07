package com.gtranca.ui.inventory

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.gtranca.R
import com.gtranca.data.InventoryRepository
import com.gtranca.data.WalletRepository
import com.gtranca.engine.BoosterCatalog
import com.gtranca.engine.BoosterDef
import com.gtranca.engine.Loadout
import com.gtranca.ui.online.OnlineInventoryStatus
import com.gtranca.ui.online.OnlineInventoryUi
import com.gtranca.ui.online.OnlineInventoryViewModel
import com.gtranca.ui.online.ProblemText
import com.gtranca.ui.theme.FitText
import com.gtranca.ui.theme.GBackground
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GTitle
import com.gtranca.ui.theme.Spacing
import com.gtranca.ui.theme.TabularNums
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Um booster do armário: o catálogo, a quantidade que o jogador tem e se está marcado para a próxima partida (§17.2). */
data class InventoryItem(val def: BoosterDef, val quantity: Int, val selected: Boolean)

/** Aviso discreto quando uma marcação não cabe (docs/telas.md 3.18). */
enum class InventoryNotice { MAX_SELECTED, NO_STOCK }

data class InventoryUi(
    val items: List<InventoryItem> = emptyList(),
    /** Saldo de moedas (item do inventário, só para ver: não se marca); `null` enquanto lê. */
    val balance: Int? = null,
    val notice: InventoryNotice? = null,
    /** O item cuja descrição está na caixa de texto (id do booster ou "coins"); `null` = nenhum tocado ainda. */
    val info: String? = null,
) {
    val selectedCount: Int get() = items.count { it.selected }
}

/** §17.2 Inventário: o estoque e a marcação de até 3 boosters para a próxima partida, gravada na hora. */
class InventoryViewModel(
    private val repository: InventoryRepository,
    wallet: WalletRepository? = null,
) : ViewModel() {
    private val notice = MutableStateFlow<InventoryNotice?>(null)
    private val info = MutableStateFlow<String?>(null)

    val state: StateFlow<InventoryUi> = combine(
        repository.inventory,
        repository.selection,
        wallet?.wallet?.map<com.gtranca.engine.Wallet, Int?> { it.balance }?.catch { emit(null) } ?: flowOf<Int?>(null),
        notice,
        info,
    ) { inventory, selection, balance, notice, info ->
        InventoryUi(
            items = repository.catalog.map { InventoryItem(it, inventory.quantity(it.id), it.id in selection) },
            balance = balance,
            notice = notice,
            info = info,
        )
    }
        .catch { emit(InventoryUi()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, InventoryUi())

    /**
     * Toque num nicho do armário: a descrição do item aparece na caixa de texto e, se for um booster, ele é marcado ou
     * desmarcado ([onToggle]). As moedas só mostram a descrição.
     */
    fun onItem(id: String) {
        info.value = id
        if (repository.catalog.any { it.id == id }) onToggle(id) else notice.value = null
    }

    /** Marca ou desmarca [id]; a marca que não cabe (quarta, sem estoque) só mostra o aviso. */
    fun onToggle(id: String) {
        viewModelScope.launch {
            try {
                val inventory = repository.inventory.first()
                val current = repository.selection.first()
                val next = Loadout.toggle(current, id, inventory, repository.catalog)
                if (next == current) {
                    notice.value = if (Loadout.isSelectable(id, inventory, repository.catalog)) InventoryNotice.MAX_SELECTED else InventoryNotice.NO_STOCK
                } else {
                    notice.value = null
                    repository.setSelection(next)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Falha de disco: a marcação continua a de antes.
            }
        }
    }
}

/** Ícone do booster na bandeja e no seletor (docs/boosters); desconhecido: sem imagem. */
fun boosterIconRes(id: String): Int? = when (id) {
    BoosterCatalog.GREEN_LED -> R.drawable.booster_b1
    BoosterCatalog.RED_LED -> R.drawable.booster_b2
    BoosterCatalog.REACTIONS -> R.drawable.booster_b3
    BoosterCatalog.SCOREBOARD -> R.drawable.booster_b4
    else -> null
}

/** Ícone do armário (grade 3 × 3 de nichos), desenhado no código, para a barra do Início. */
@Composable
fun InventoryIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.09f
        drawRoundRect(color, Offset(stroke / 2, stroke / 2), Size(w - stroke, h - stroke), CornerRadius(w * 0.1f), style = Stroke(stroke))
        for (i in 1..2) {
            drawLine(color, Offset(w * i / 3f, stroke), Offset(w * i / 3f, h - stroke), stroke * 0.8f)
            drawLine(color, Offset(stroke, h * i / 3f), Offset(w - stroke, h * i / 3f), stroke * 0.8f)
        }
    }
}

/** Ícone de sacola de compras para o botão **Loja** (3.18/3.20), desenhado no código. */
@Composable
fun ShopIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.09f
        drawArc(
            color = color,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(w * 0.28f, h * 0.04f),
            size = Size(w * 0.44f, h * 0.42f),
            style = Stroke(stroke),
        )
        drawRoundRect(
            color,
            Offset(w * 0.14f, h * 0.34f),
            Size(w * 0.72f, h * 0.58f),
            CornerRadius(w * 0.08f),
            style = Stroke(stroke),
        )
    }
}

/**
 * Posição dos nichos na imagem do armário (frações da largura e da altura; `booster_stock`, 06/12/2026: grade
 * **3 colunas × 4 linhas** — a linha extra cabe os itens locais e online juntos no armário único, docs/telas-app.md
 * 3.18). As frações horizontais (colunas) não mudaram da versão 3 × 3 anterior; só as verticais ganharam uma 4ª
 * linha, medidas direto na nova imagem (`docs/assets/booster_stock.png`).
 */
private object Shelf {
    const val ASPECT = 1024f / 1536f
    val nicheCenterX = listOf(0.207f, 0.496f, 0.789f)
    val nicheCenterY = listOf(0.2379f, 0.4271f, 0.6023f, 0.7757f)
    const val NICHE_W = 0.255f
    const val NICHE_H = 0.14f

    /** O ícone fica na cavidade de cima do nicho. */
    val iconCenterY = listOf(0.2106f, 0.4121f, 0.5876f, 0.7604f)
    const val ICON_W = 0.17f

    /** A plaquinha do nome (embaixo à esquerda) e o aro da quantidade (embaixo à direita). */
    val plateCenterX = listOf(0.179f, 0.468f, 0.759f)
    val ringCenterX = listOf(0.323f, 0.615f, 0.901f)
    val labelCenterY = listOf(0.3040f, 0.4821f, 0.6573f, 0.8294f)
    const val PLATE_W = 0.175f
    const val PLATE_H = 0.028f
    const val RING_D = 0.05f
}

/** De qual estoque um nicho do armário veio (docs/telas-app.md 3.18, 06/12/2026: armário único, sem guias). Decide
 * a cor da borda quando marcado (amarela local/verde online), o selo do globo (só boosters online) e o prefixo das
 * tags `booster-slot-local-<id>`/`booster-slot-online-<id>`. `internal` para o teste de [buildInventorySlots]. */
internal enum class InventorySource { LOCAL, ONLINE }

/**
 * Inventário (docs/telas-app.md 3.18, 06/12/2026): um único armário com os itens **locais** ([local], sempre
 * presentes) seguidos dos **online** ([online], §18.5: `null` = sem servidor/conta configurados — nenhum nicho
 * online aparece, só o aviso de indisponibilidade). As duas marcações (até 3 cada) são independentes: cada nicho
 * grava na própria fonte (o aparelho ou a conta) sem afetar a outra. [onShop] abre a Loja (3.20), sempre na guia
 * Local dela.
 */
@Composable
fun InventoryScreen(
    local: InventoryViewModel,
    online: OnlineInventoryViewModel?,
    onShop: () -> Unit,
    onBack: () -> Unit,
) {
    val localUi by local.state.collectAsStateWithLifecycle()
    val onlineUi = online?.uiState?.collectAsStateWithLifecycle()?.value
    // Qual grupo (local/online) está representado na caixa de descrição agora; `null` antes do 1º toque.
    var infoSource by rememberSaveable { mutableStateOf<InventorySource?>(null) }
    // Os nichos online só aparecem prontos (READY): enquanto carregam ou falham, nenhum nicho online é mostrado.
    val onlineReady = onlineUi?.takeIf { it.status == OnlineInventoryStatus.READY }

    val slots = buildInventorySlots(
        localUi,
        onlineReady,
        onLocalItem = { id -> infoSource = InventorySource.LOCAL; local.onItem(id) },
        onOnlineItem = { id -> infoSource = InventorySource.ONLINE; online?.onItem(id) },
    )
    val infoUi = when (infoSource) {
        InventorySource.LOCAL -> localUi
        InventorySource.ONLINE -> onlineReady?.inventory ?: InventoryUi()
        null -> InventoryUi()
    }

    GBackground(Modifier.fillMaxSize().testTag("inventory-screen")) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GTitle(stringResource(R.string.inventory_title), Modifier.semantics { heading() })
            Text(
                stringResource(R.string.inventory_hint, Loadout.MAX),
                style = MaterialTheme.typography.bodyMedium,
                color = GColors.OnTable,
                textAlign = TextAlign.Center,
            )
            InventoryShelves(slots)
            when {
                online == null || onlineUi?.status == OnlineInventoryStatus.ERROR -> Text(
                    stringResource(R.string.inventory_online_unavailable),
                    Modifier.fillMaxWidth().widthIn(max = 520.dp).testTag("inventory-online-unavailable"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = GColors.Champagne,
                    textAlign = TextAlign.Center,
                )
                onlineUi != null && onlineUi.status == OnlineInventoryStatus.LOADING ->
                    Box(Modifier.fillMaxWidth().padding(Spacing.xs), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = GColors.Gold, modifier = Modifier.size(28.dp).testTag("inventory-online-loading"))
                    }
                else -> Unit
            }
            InfoBox(infoUi)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
                SelectedCount(localUi.selectedCount, R.string.inventory_selected_count_local, GColors.Gold, "inventory-selected-local")
                onlineReady?.let { SelectedCount(it.inventory.selectedCount, R.string.inventory_selected_count_online, GColors.Emerald, "inventory-selected-online") }
            }
            InventoryNoticeText(localUi.notice, "inventory-notice-local")
            onlineReady?.inventory?.notice?.let { InventoryNoticeText(it, "inventory-notice-online") }
            onlineReady?.problem?.let { problem ->
                ProblemText(problem, "inventory-online-error")
                GButton(online!!::retry, Modifier.heightIn(min = 48.dp).testTag("inventory-online-retry"), kind = GButtonKind.Secondary) {
                    Text(stringResource(R.string.online_retry))
                }
            }
            GButton(onClick = onShop, Modifier.heightIn(min = 48.dp).testTag("inventory-shop")) {
                ShopIcon(LocalContentColor.current)
                Spacer(Modifier.size(Spacing.sm))
                Text(stringResource(R.string.inventory_open_shop))
            }
            GButton(onBack, Modifier.heightIn(min = 48.dp).testTag("inventory-back"), kind = GButtonKind.Text) { Text(stringResource(R.string.back)) }
        }
    }
}

@Composable
private fun SelectedCount(count: Int, labelRes: Int, color: Color, tag: String) {
    Text(
        stringResource(labelRes, count, Loadout.MAX),
        style = MaterialTheme.typography.titleMedium,
        color = color,
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun InventoryNoticeText(notice: InventoryNotice?, tag: String) {
    when (notice) {
        InventoryNotice.MAX_SELECTED -> Notice(stringResource(R.string.inventory_notice_max, Loadout.MAX), tag)
        InventoryNotice.NO_STOCK -> Notice(stringResource(R.string.inventory_notice_stock), tag)
        null -> Unit
    }
}

@Composable
private fun Notice(text: String, tag: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = GColors.Ivory,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .background(GColors.Midnight.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .border(1.dp, GColors.Gold.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(horizontal = Spacing.md, vertical = Spacing.sm)
            .testTag(tag),
    )
}

/**
 * Um nicho do armário combinado (docs/telas-app.md 3.18): o catálogo (ou "coins"), a quantidade, se está marcado e
 * de onde vem ([InventorySource]). [onToggle] já é o toque certo (mostra a descrição e, se for booster, marca ou
 * desmarca na fonte certa — o aparelho ou a conta). `internal` para o teste de [buildInventorySlots].
 */
internal data class Slot(
    val source: InventorySource,
    val id: String,
    val name: String,
    val icon: Int?,
    val quantity: Int,
    val selected: Boolean,
    val enabled: Boolean,
    val onToggle: () -> Unit,
) {
    val isCoin: Boolean get() = id == "coins"
    val tag: String get() = "${if (source == InventorySource.LOCAL) "local" else "online"}-$id"
}

/**
 * A lista combinada de nichos (docs/telas-app.md 3.18): primeiro os boosters locais (na ordem do catálogo, mesmo
 * com quantidade 0) e a moeda local, depois — só com [onlineReady] (servidor disponível e pronto) — os boosters
 * online com quantidade acima de 0 e a moeda online (sempre, mesmo com saldo 0). Só busca [coinName] via
 * [stringResource]; o resto é puro ([buildInventorySlots] sem `@Composable`, testado direto em
 * `InventoryScreenSlotsTest`).
 */
@Composable
private fun buildInventorySlots(
    localUi: InventoryUi,
    onlineReady: OnlineInventoryUi?,
    onLocalItem: (String) -> Unit,
    onOnlineItem: (String) -> Unit,
): List<Slot> = buildInventorySlots(localUi, onlineReady, stringResource(R.string.inventory_coins), onLocalItem, onOnlineItem)

/** Versão pura de [buildInventorySlots] (sem `@Composable`): mesma montagem de nichos, recebendo [coinName] já
 * resolvido. `internal` para o teste unitário direto (sem framework de teste de Compose no módulo). */
internal fun buildInventorySlots(
    localUi: InventoryUi,
    onlineReady: OnlineInventoryUi?,
    coinName: String,
    onLocalItem: (String) -> Unit,
    onOnlineItem: (String) -> Unit,
): List<Slot> = buildList {
    localUi.items.forEach { item ->
        add(Slot(InventorySource.LOCAL, item.def.id, item.def.name, boosterIconRes(item.def.id), item.quantity, item.selected, enabled = true) { onLocalItem(item.def.id) })
    }
    localUi.balance?.let { balance ->
        add(Slot(InventorySource.LOCAL, "coins", coinName, R.drawable.coin_bag, balance, selected = false, enabled = true) { onLocalItem("coins") })
    }
    if (onlineReady != null) {
        onlineReady.inventory.items.filter { it.quantity > 0 }.forEach { item ->
            add(Slot(InventorySource.ONLINE, item.def.id, item.def.name, boosterIconRes(item.def.id), item.quantity, item.selected, enabled = !onlineReady.locked) { onOnlineItem(item.def.id) })
        }
        onlineReady.inventory.balance?.let { balance ->
            add(Slot(InventorySource.ONLINE, "coins", coinName, R.drawable.coin_bag, balance, selected = false, enabled = true) { onOnlineItem("coins") })
        }
    }
}

/** Os nichos em páginas de 12 (o armário, `booster_stock`, é uma grade 3 × 4): até 5 locais + 5 online cabem
 * numa página só; mais de 12 (hoje não ocorre, o catálogo tem só 4 boosters) abriria um 2º armário. */
@Composable
private fun InventoryShelves(slots: List<Slot>) {
    Column(Modifier.fillMaxWidth().widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        slots.chunked(12).forEach { page -> ShelfPage(page) }
    }
}

@Composable
private fun ShelfPage(slots: List<Slot>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth
        val h = w / Shelf.ASPECT
        Box(Modifier.size(w, h)) {
            Image(painterResource(R.drawable.booster_stock), null, Modifier.size(w, h), contentScale = ContentScale.FillBounds)
            slots.forEachIndexed { index, slot -> Niche(slot, index % 3, index / 3, w, h) }
        }
    }
}

@Composable
private fun Niche(slot: Slot, col: Int, row: Int, w: Dp, h: Dp) {
    val empty = slot.quantity <= 0 && slot.enabled
    val description = stringResource(if (slot.selected) R.string.inventory_slot_desc_selected else R.string.inventory_slot_desc, slot.name, slot.quantity)
    fun xAt(fraction: Float, size: Dp) = w * fraction - size / 2
    fun yAt(fraction: Float, size: Dp) = h * fraction - size / 2
    val nicheW = w * Shelf.NICHE_W
    val nicheH = h * Shelf.NICHE_H
    val shape = RoundedCornerShape(10.dp)
    // Borda amarela (local) ou verde (online) quando marcado; o nicho todo é o alvo do toque.
    val borderColor = if (slot.source == InventorySource.ONLINE) GColors.Emerald else GColors.Gold
    Box(
        Modifier
            .offset(xAt(Shelf.nicheCenterX[col], nicheW), yAt(Shelf.nicheCenterY[row], nicheH))
            .size(nicheW, nicheH)
            .then(if (slot.selected) Modifier.border(3.dp, borderColor, shape).background(borderColor.copy(alpha = 0.12f), shape) else Modifier)
            .then(if (slot.enabled) Modifier.clickable(role = Role.Button, onClick = slot.onToggle) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .testTag("booster-slot-${slot.tag}"),
    )
    slot.icon?.let { icon ->
        val iconW = w * Shelf.ICON_W
        Box(
            Modifier
                .offset(xAt(Shelf.nicheCenterX[col], iconW), yAt(Shelf.iconCenterY[row], iconW * 0.8f))
                .size(iconW, iconW * 0.8f),
        ) {
            Image(
                painterResource(icon),
                null,
                Modifier.fillMaxSize().alpha(if (empty) 0.35f else 1f),
                contentScale = ContentScale.Fit,
            )
            // Selo do globo (3.21/AnimatedGlobe) só nos boosters online, pra diferenciar de um nicho local do
            // mesmo booster quando os dois aparecem lado a lado (docs/telas-app.md 3.18); as moedas nunca o levam.
            if (slot.source == InventorySource.ONLINE && !slot.isCoin) {
                com.gtranca.ui.theme.AnimatedGlobe(size = iconW * 0.4f, modifier = Modifier.align(Alignment.TopEnd))
            }
        }
    }
    val plateW = w * Shelf.PLATE_W
    val plateH = h * Shelf.PLATE_H
    Box(
        Modifier.offset(xAt(Shelf.plateCenterX[col], plateW), yAt(Shelf.labelCenterY[row], plateH)).size(plateW, plateH),
        contentAlignment = Alignment.Center,
    ) {
        FitText(
            slot.name,
            TextStyle(color = Color(0xFF3B2410), fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.Center),
            minFontSp = 6,
        )
    }
    val ring = w * Shelf.RING_D
    Box(
        Modifier.offset(xAt(Shelf.ringCenterX[col], ring), yAt(Shelf.labelCenterY[row], ring)).size(ring),
        contentAlignment = Alignment.Center,
    ) {
        FitText(
            slot.quantity.toString(),
            TextStyle(color = GColors.Gold, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, textAlign = TextAlign.Center, fontFeatureSettings = TabularNums),
            Modifier.testTag("booster-qty-${slot.tag}"),
            minFontSp = 6,
        )
    }
}

/**
 * A caixa de texto abaixo do armário: mostra a descrição do item tocado (nome, quantidade e o que o booster faz). Decorada como o
 * resto do app: fundo azul-marinho em degradê, moldura dourada dupla e parafusos nos cantos, como as placas das imagens.
 */
@Composable
private fun InfoBox(ui: InventoryUi) {
    val shape = RoundedCornerShape(16.dp)
    val def = ui.items.firstOrNull { it.def.id == ui.info }
    val isCoins = ui.info == "coins"
    val name = when {
        def != null -> def.def.name
        isCoins -> stringResource(R.string.inventory_coins)
        else -> null
    }
    val text = when {
        def != null -> def.def.summary
        isCoins -> stringResource(R.string.inventory_coins_description)
        else -> stringResource(R.string.inventory_info_placeholder)
    }
    val quantity = def?.quantity ?: if (isCoins) ui.balance else null
    val icon = when {
        def != null -> boosterIconRes(def.def.id)
        isCoins -> R.drawable.coin_bag
        else -> null
    }
    Box(
        Modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .background(Brush.verticalGradient(listOf(GColors.Indigo, GColors.Midnight)), shape)
            .border(3.dp, GColors.Gold, shape)
            .padding(5.dp)
            .border(1.dp, GColors.Gold.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .testTag("inventory-info"),
    ) {
        // Parafusos nos quatro cantos.
        Canvas(Modifier.matchParentSize()) {
            val r = 3.5.dp.toPx()
            val inset = 11.dp.toPx()
            listOf(Offset(inset, inset), Offset(size.width - inset, inset), Offset(inset, size.height - inset), Offset(size.width - inset, size.height - inset))
                .forEach { c ->
                    drawCircle(GColors.Gold.copy(alpha = 0.85f), r, c)
                    drawCircle(GColors.Midnight.copy(alpha = 0.7f), r * 0.4f, c)
                }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon?.let { Image(painterResource(it), null, Modifier.size(56.dp), contentScale = ContentScale.Fit) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                name?.let {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        Text(it, style = MaterialTheme.typography.titleMedium, color = GColors.Gold, fontWeight = FontWeight.ExtraBold, modifier = Modifier.testTag("inventory-info-name"))
                        quantity?.let { q ->
                            Text(stringResource(R.string.inventory_info_quantity, q), style = MaterialTheme.typography.labelLarge, color = GColors.Champagne)
                        }
                    }
                }
                // §17.1 o tipo do booster (Skill ou Interação) logo antes da descrição.
                def?.let {
                    Text(
                        stringResource(com.gtranca.ui.boosters.boosterKindRes(it.def.kind)),
                        style = MaterialTheme.typography.labelLarge,
                        color = GColors.Champagne,
                        modifier = Modifier.testTag("inventory-info-kind"),
                    )
                }
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (name == null) GColors.OnTable.copy(alpha = 0.75f) else GColors.Ivory,
                    modifier = Modifier.testTag("inventory-info-text"),
                )
            }
        }
    }
}
