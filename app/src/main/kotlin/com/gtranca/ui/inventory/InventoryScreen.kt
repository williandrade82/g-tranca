package com.gtranca.ui.inventory

import androidx.annotation.Keep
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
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
import com.gtranca.ui.online.OnlineShopViewModel
import com.gtranca.ui.online.ProblemText
import com.gtranca.ui.shop.BuyBoosterDialog
import com.gtranca.ui.shop.ShopViewModel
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
import kotlinx.serialization.Serializable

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
     * Toque no CORPO de um nicho do armário (docs/telas-app.md 3.18, 06/12/2026): só mostra a descrição do item na
     * caixa de texto — nunca marca mais nada (a marcação é exclusividade do checkbox, [onToggle]).
     */
    fun onItem(id: String) {
        info.value = id
    }

    /** Toque no CHECKBOX de um nicho de booster: marca ou desmarca [id]; a marca que não cabe (quarta, sem estoque)
     * só mostra o aviso. */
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

/** Ícone de sacola de compras para o botão **Comprar +** (3.18), desenhado no código. */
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
 * **3 colunas × 4 linhas**). Os quatro números de cada lista vertical (`nicheCenterY`/`iconCenterY`/`labelCenterY`)
 * foram **medidos por linha diretamente em `docs/assets/booster_stock.png`** (script de varredura de pixel) — a arte
 * não tem uma progressão aritmética entre as 4 linhas (o armário "afunila" da 1ª para a 4ª), então usar uma só
 * diferença constante desalinha as linhas de baixo (era o defeito de 06/12/2026: a plaquinha do nome e o anel da
 * quantidade ficavam desencontrados da arte a partir da 2ª linha).
 */
private object Shelf {
    const val ASPECT = 1024f / 1536f

    // Centro horizontal de cada coluna (cavidade do ícone / nicho inteiro).
    val nicheCenterX = listOf(0.206f, 0.497f, 0.792f)

    // Centro vertical de cada nicho inteiro (cavidade do ícone + placa + anel), para a borda de seleção e o alvo
    // de toque do CORPO (mostra a descrição); medido por linha.
    val nicheCenterY = listOf(0.2399f, 0.4219f, 0.5987f, 0.7744f)
    const val NICHE_W = 0.26f
    const val NICHE_H = 0.176f

    /** A cavidade do ícone, centro medido por linha (mais alto que [nicheCenterY], que cobre a placa também). */
    val iconCenterY = listOf(0.2125f, 0.3952f, 0.5703f, 0.7445f)
    const val ICON_W = 0.17f

    /** A plaquinha do nome (embaixo à esquerda) e o aro da quantidade (embaixo à direita); [labelCenterY] vale para
     * os dois (mesma altura na arte). */
    val plateCenterX = listOf(0.179f, 0.468f, 0.759f)
    val ringCenterX = listOf(0.306f, 0.598f, 0.887f)
    val labelCenterY = listOf(0.3040f, 0.4821f, 0.6573f, 0.8294f)
    const val PLATE_W = 0.178f
    const val PLATE_H = 0.045f
    const val RING_D = 0.058f

    /**
     * Margem transparente da própria arte do armário, acima e abaixo do desenho visível (medida pelo mesmo script de
     * varredura de pixel em `docs/assets/booster_stock.png`, 07/12/2026): frações da altura total do armário
     * (`h = w / ASPECT`). Nenhum nicho cai dentro dessas faixas (a 1ª linha começa bem abaixo de [TOP_MARGIN], a
     * última termina bem acima de `1f - BOTTOM_MARGIN`), por isso [ShelfPage] pode cortar a maior parte delas sem
     * tocar em conteúdo — ver `CROP_FRACTION` ali, que aproxima o armário do título e da caixa de descrição (3.18).
     */
    const val TOP_MARGIN = 0.104f
    const val BOTTOM_MARGIN = 0.094f
}

/**
 * Para onde o botão **Comprar +** do Inventário roteia (docs/telas-app.md 3.18): o modal *Comprar booster* (seção 4)
 * abre na carteira certa — [Local] chama [com.gtranca.ui.shop.ShopViewModel.openBooster], [Online] chama
 * [com.gtranca.ui.online.OnlineShopViewModel.openBooster]. `internal` para o teste de [buyTargetFor].
 */
internal sealed class BuyTarget {
    data class Local(val boosterId: String) : BuyTarget()
    data class Online(val boosterId: String) : BuyTarget()
}

/**
 * O destino de **Comprar +** a partir de qual lado está em vista na caixa de descrição ([infoSource]) e do próprio
 * item em vista nela ([infoUi], já o [InventoryUi] do lado certo — a tela escolhe entre o local e o online pronto
 * antes de chamar). `null` (botão desativado, docs/telas-app.md 3.18) em três casos: nada visto ainda
 * ([infoSource] `null`), o que está em vista é moeda (não está em [InventoryUi.items]), ou o item em vista não está
 * mais na lista (ex.: zerou a quantidade do lado local depois do toque). Pura, sem `@Composable`: testada direto.
 */
internal fun buyTargetFor(infoSource: InventorySource?, infoUi: InventoryUi): BuyTarget? {
    val viewed = infoUi.items.firstOrNull { it.def.id == infoUi.info } ?: return null
    return when (infoSource) {
        InventorySource.LOCAL -> BuyTarget.Local(viewed.def.id)
        InventorySource.ONLINE -> BuyTarget.Online(viewed.def.id)
        null -> null
    }
}

/** De qual estoque um nicho do armário veio (docs/telas-app.md 3.18, 06/12/2026: armário único, sem guias). Decide
 * a cor do checkbox quando marcado (amarelo local/verde online), o selo do globo (só boosters online) e o prefixo das
 * tags `booster-slot-local-<id>`/`booster-slot-online-<id>`. `@Serializable` e público (09/12/2026, antes `internal`
 * só para o teste de [buildInventorySlots]): também é o tipo de [com.gtranca.ui.InventoryRoute.modalidade] e do
 * parâmetro `modalidade` de [InventoryScreen], que filtram o armário numa modalidade só, vindo do seletor de
 * boosters (3.19) ou da mesa (3.8) — `public` porque uma função pública não pode ter parâmetro de tipo `internal`. */
// @Keep: o Navigation acha o enum de um argumento de rota pelo nome da classe (Class.forName); sem isto o R8 renomeia
// o enum no release e o app fecha ao abrir ("Cannot find class with name ...InventorySource?", 20/12/2026).
@Keep
@Serializable
enum class InventorySource { LOCAL, ONLINE }

/**
 * Inventário (docs/telas-app.md 3.18, 06/12/2026): um único armário com a moeda e os itens **locais** ([local],
 * sempre presentes) seguidos da moeda e dos **online** ([online], §18.5: `null` = sem servidor/conta configurados —
 * nenhum nicho online aparece, só o aviso de indisponibilidade). As duas marcações (até 3 cada) são independentes:
 * cada checkbox grava na própria fonte (o aparelho ou a conta) sem afetar a outra. Tocar no CORPO de um nicho (fora
 * do checkbox) só mostra a descrição; com um booster em vista, **Comprar +** abre o modal *Comprar booster* na
 * carteira certa ([shop] local ou [onlineShop]) — a Loja/grade própria (3.20) foi removida.
 */
@Composable
fun InventoryScreen(
    local: InventoryViewModel,
    online: OnlineInventoryViewModel?,
    shop: ShopViewModel,
    onlineShop: OnlineShopViewModel?,
    onBack: () -> Unit,
    /** §17.2 (09/12/2026): `null` = os dois grupos (Início/Perfil, de sempre); senão, só o grupo desta modalidade
     * (vindo do seletor de boosters 3.19 ou do menu Opções da mesa 3.8) — o outro grupo nem aparece, sem nenhum aviso. */
    modalidade: InventorySource? = null,
    /** §17.2 (10/12/2026): aberto a partir do seletor de boosters (3.19, não do menu Opções da mesa) — troca o botão
     * "Voltar" por um "Pronto" verde; [onBack] é o mesmo em ambos (fecha e manda o seletor reler a marcação). */
    fromBoosterSelector: Boolean = false,
    /** §18.14: os termos de uso ainda não foram aceitos; o online não está fora do ar, só falta entrar nele. */
    onlineNeedsTerms: Boolean = false,
) {
    val includeLocal = modalidade != InventorySource.ONLINE
    val includeOnline = modalidade != InventorySource.LOCAL
    val localUi by local.state.collectAsStateWithLifecycle()
    val onlineUi = online?.uiState?.collectAsStateWithLifecycle()?.value
    val shopUi by shop.state.collectAsStateWithLifecycle()
    val onlineShopUi = onlineShop?.uiState?.collectAsStateWithLifecycle()?.value
    // Qual grupo (local/online) está representado na caixa de descrição agora; `null` antes do 1º toque.
    var infoSource by rememberSaveable { mutableStateOf<InventorySource?>(null) }
    // Os nichos online só aparecem prontos (READY): enquanto carregam ou falham, nenhum nicho online é mostrado.
    // Grupo escondido de propósito (modalidade local, 09/12/2026): nunca mostra nichos online, pronto ou não.
    val onlineReady = if (includeOnline) onlineUi?.takeIf { it.status == OnlineInventoryStatus.READY } else null

    val infoUi = when (infoSource) {
        InventorySource.LOCAL -> localUi
        InventorySource.ONLINE -> onlineReady?.inventory ?: InventoryUi()
        null -> InventoryUi()
    }
    val slots = buildInventorySlots(
        localUi,
        onlineReady,
        onLocalView = { id -> infoSource = InventorySource.LOCAL; local.onItem(id) },
        onLocalCheck = { id -> local.onToggle(id) },
        onOnlineView = { id -> infoSource = InventorySource.ONLINE; online?.onItem(id) },
        onOnlineCheck = { id -> online?.onToggle(id) },
        // Qual nicho está "em vista" na caixa de descrição agora (07/12/2026): ganha a borda colorida em [Niche],
        // em vez da antiga marcação por checkbox (docs/telas-app.md 3.18, glossário "Nicho de booster").
        viewedSource = infoSource,
        viewedId = infoUi.info,
        includeLocal = includeLocal,
    )
    // Para onde **Comprar +** roteia agora; `null` = nada visto ainda, ou o que está em vista é moeda — nos dois
    // casos o botão fica desativado (docs/telas-app.md 3.18). Pura ([buyTargetFor] sem `@Composable`), testada direto.
    val buyTarget = buyTargetFor(infoSource, infoUi)
    val onBuyClick: () -> Unit = {
        when (buyTarget) {
            is BuyTarget.Local -> shop.openBooster(buyTarget.boosterId)
            is BuyTarget.Online -> onlineShop?.openBooster(buyTarget.boosterId)
            null -> Unit
        }
    }

    GBackground(Modifier.fillMaxSize().testTag("inventory-screen")) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Grupo próprio (07/12/2026): espaço entre o título e o armário cortado em 80% (docs/telas-app.md 3.18)
            // — Spacing.sm * 0.2f no código, menor que o espaçamento do resto da tela (que continua em Spacing.sm);
            // o armário também corta 80% da própria margem transparente da arte (Shelf.TOP_MARGIN, em [ShelfPage]),
            // já que a imagem sozinha é bem maior do que esse espaço de código.
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm * 0.2f), horizontalAlignment = Alignment.CenterHorizontally) {
                GTitle(stringResource(R.string.inventory_title), Modifier.semantics { heading() })
                // Mesma lógica entre o fim da imagem do armário e a caixa de descrição: Spacing.xs * 0.2f no código,
                // mais o corte de 80% da margem transparente inferior da arte (Shelf.BOTTOM_MARGIN).
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs * 0.2f), horizontalAlignment = Alignment.CenterHorizontally) {
                    InventoryShelves(slots)
                    when {
                        !includeOnline -> Unit // §17.2 (09/12/2026): escondido de propósito (mesa local), nunca "indisponível".
                        online == null || onlineUi?.status == OnlineInventoryStatus.ERROR -> Text(
                            stringResource(if (onlineNeedsTerms) R.string.inventory_online_terms else R.string.inventory_online_unavailable),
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
                }
            }
            InventoryNoticeText(localUi.notice, "inventory-notice-local")
            onlineReady?.inventory?.notice?.let { InventoryNoticeText(it, "inventory-notice-online") }
            onlineReady?.problem?.let { problem ->
                ProblemText(problem, "inventory-online-error")
                GButton(online!!::retry, Modifier.heightIn(min = 48.dp).testTag("inventory-online-retry"), kind = GButtonKind.Secondary) {
                    Text(stringResource(R.string.online_retry))
                }
            }
            onlineShopUi?.problem?.let { problem ->
                ProblemText(problem, "inventory-shop-error")
                GButton(onlineShop!!::retry, Modifier.heightIn(min = 48.dp).testTag("inventory-shop-retry"), kind = GButtonKind.Secondary) {
                    Text(stringResource(R.string.online_retry))
                }
            }
            // §17.10 (06/12/2026): uma linha só, Voltar e Comprar + (a Loja separada, 3.20, foi removida).
            Row(
                Modifier.fillMaxWidth().widthIn(max = 520.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                if (fromBoosterSelector) {
                    GButton(onBack, Modifier.weight(1f).heightIn(min = 48.dp).testTag("inventory-back"), kind = GButtonKind.Success) {
                        Text(stringResource(R.string.inventory_done))
                    }
                } else {
                    GButton(onBack, Modifier.weight(1f).heightIn(min = 48.dp).testTag("inventory-back"), kind = GButtonKind.Text) {
                        Text(stringResource(R.string.back))
                    }
                }
                GButton(
                    onClick = onBuyClick,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("inventory-buy"),
                    enabled = buyTarget != null,
                ) {
                    ShopIcon(LocalContentColor.current)
                    Spacer(Modifier.size(Spacing.sm))
                    Text(stringResource(R.string.inventory_buy))
                }
            }
        }
    }

    // Modal *Comprar booster* (docs/telas-app.md 4): só um por vez, o da carteira em vista quando Comprar + abriu.
    shopUi.selected?.let { item ->
        BuyBoosterDialog(
            shopUi,
            item,
            packs = shopUi.items.filter { it.def.id == item.def.id },
            onPack = shop::onOffer,
            onBuy = shop::onBuy,
            onCancel = shop::onCancel,
        )
    }
    onlineShopUi?.shop?.selected?.let { item ->
        BuyBoosterDialog(
            onlineShopUi.shop,
            item,
            packs = onlineShopUi.shop.items.filter { it.def.id == item.def.id },
            onPack = { onlineShop?.onOffer(it) },
            onBuy = { onlineShop?.onBuy() },
            onCancel = { onlineShop?.onCancel() },
            stale = onlineShopUi.staleOffers,
            isOnline = true,
        )
    }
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
 * de onde vem ([InventorySource]). [onView] é o toque no CORPO (mostra a descrição); [onCheck] é o toque no
 * CHECKBOX (marca/desmarca na fonte certa — o aparelho ou a conta), `null` para a moeda (que nunca se marca).
 * [checkEnabled] (ignorado quando [onCheck] é `null`) é se o checkbox pode ser tocado agora: `false` com estoque
 * zerado (só ocorre num booster local) ou com uma marcação online em voo. [viewed] (07/12/2026) é se este é o nicho
 * mostrado agora na caixa de descrição — não tem mais relação com [selected]; é ele quem decide a borda colorida em
 * [Niche] (nunca na moeda, ver [isCoin] ali). [blank] (07/12/2026) é um nicho de enchimento, sem desenho nem toque,
 * só pra empurrar o início do grupo online pra 3ª linha (docs/telas-app.md 3.18) — [Niche] não desenha nada nele.
 * `internal` para o teste de [buildInventorySlots].
 */
internal data class Slot(
    val source: InventorySource,
    val id: String,
    val name: String,
    val icon: Int?,
    val quantity: Int,
    val selected: Boolean,
    val checkEnabled: Boolean,
    val onView: () -> Unit,
    val onCheck: (() -> Unit)?,
    val viewed: Boolean = false,
    val blank: Boolean = false,
) {
    val isCoin: Boolean get() = id == "coins"
    val tag: String get() = "${if (source == InventorySource.LOCAL) "local" else "online"}-$id"
}

/** Nicho de enchimento (sem desenho), ver [Slot.blank]. */
private fun blankSlot(index: Int) =
    Slot(InventorySource.LOCAL, "blank-$index", "", null, 0, selected = false, checkEnabled = false, onView = {}, onCheck = null, blank = true)

/** Quantas colunas o armário tem (docs/telas-app.md 3.18): [Shelf.nicheCenterX] é a fonte da verdade. */
private val SHELF_COLS = Shelf.nicheCenterX.size

/** A partir de qual linha (0-indexada) o grupo online sempre começa (docs/telas-app.md 3.18, 07/12/2026): a 3ª
 * linha, ou seja, índice [SHELF_COLS] * 2 na lista de nichos — as duas primeiras linhas ficam reservadas ao grupo
 * local, preenchidas com [blankSlot] se ele não as ocupar todas. */
private val ONLINE_GROUP_START_INDEX = SHELF_COLS * 2

/**
 * A lista combinada de nichos (docs/telas-app.md 3.18, 06/12/2026): 1) a moeda local; 2) os boosters locais (na
 * ordem do catálogo, mesmo com quantidade 0); 3) — só com [onlineReady] (servidor disponível e pronto) — a moeda
 * online; 4) os boosters online com quantidade acima de 0. [viewedSource]/[viewedId] (07/12/2026) marcam, dentro da
 * lista, qual nicho é o [Slot.viewed] (o que está na caixa de descrição agora). Só busca [coinName] via
 * [stringResource]; o resto é puro ([buildInventorySlots] sem `@Composable`, testado direto em
 * `InventoryScreenSlotsTest`).
 */
@Composable
private fun buildInventorySlots(
    localUi: InventoryUi,
    onlineReady: OnlineInventoryUi?,
    onLocalView: (String) -> Unit,
    onLocalCheck: (String) -> Unit,
    onOnlineView: (String) -> Unit,
    onOnlineCheck: (String) -> Unit,
    viewedSource: InventorySource? = null,
    viewedId: String? = null,
    includeLocal: Boolean = true,
): List<Slot> = buildInventorySlots(
    localUi, onlineReady, stringResource(R.string.inventory_coins), onLocalView, onLocalCheck, onOnlineView, onOnlineCheck, viewedSource, viewedId, includeLocal,
)

/** Versão pura de [buildInventorySlots] (sem `@Composable`): mesma montagem de nichos, recebendo [coinName] já
 * resolvido. `internal` para o teste unitário direto (sem framework de teste de Compose no módulo). */
internal fun buildInventorySlots(
    localUi: InventoryUi,
    onlineReady: OnlineInventoryUi?,
    coinName: String,
    onLocalView: (String) -> Unit,
    onLocalCheck: (String) -> Unit,
    onOnlineView: (String) -> Unit,
    onOnlineCheck: (String) -> Unit,
    viewedSource: InventorySource? = null,
    viewedId: String? = null,
    /** §17.2 (09/12/2026): `false` esconde o grupo local inteiro (coroa+itens) — a mesa online filtrada em 3.8/3.19. */
    includeLocal: Boolean = true,
): List<Slot> = buildList {
    fun viewed(source: InventorySource, id: String) = source == viewedSource && id == viewedId
    if (includeLocal) {
        localUi.balance?.let { balance ->
            add(Slot(InventorySource.LOCAL, "coins", coinName, R.drawable.coin_bag, balance, selected = false, checkEnabled = false, onView = { onLocalView("coins") }, onCheck = null, viewed = viewed(InventorySource.LOCAL, "coins")))
        }
        localUi.items.forEach { item ->
            add(
                Slot(
                    InventorySource.LOCAL, item.def.id, item.def.name, boosterIconRes(item.def.id), item.quantity, item.selected,
                    checkEnabled = item.quantity > 0,
                    onView = { onLocalView(item.def.id) },
                    onCheck = { onLocalCheck(item.def.id) },
                    viewed = viewed(InventorySource.LOCAL, item.def.id),
                ),
            )
        }
    }
    if (onlineReady != null) {
        // §17.2/docs/telas-app.md 3.18 (07/12/2026): o grupo online sempre começa na 3ª linha do armário — preenche
        // o resto das duas primeiras com nichos vazios se o grupo local não as ocupa todas.
        while (size < ONLINE_GROUP_START_INDEX) add(blankSlot(size))
        onlineReady.inventory.balance?.let { balance ->
            add(Slot(InventorySource.ONLINE, "coins", coinName, R.drawable.coin_bag, balance, selected = false, checkEnabled = false, onView = { onOnlineView("coins") }, onCheck = null, viewed = viewed(InventorySource.ONLINE, "coins")))
        }
        // docs/telas-app.md 3.18 (08/12/2026, reportado pelo usuário): um booster online de quantidade 0 continua
        // listado (esmaecido), igual ao local logo acima — sem a Loja separada, um nicho que sumisse ao zerar
        // deixava a conta sem nenhuma rota pra comprar mais dele.
        onlineReady.inventory.items.forEach { item ->
            add(
                Slot(
                    InventorySource.ONLINE, item.def.id, item.def.name, boosterIconRes(item.def.id), item.quantity, item.selected,
                    checkEnabled = !onlineReady.locked && item.quantity > 0,
                    onView = { onOnlineView(item.def.id) },
                    onCheck = { onOnlineCheck(item.def.id) },
                    viewed = viewed(InventorySource.ONLINE, item.def.id),
                ),
            )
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
        // Corta 80% da margem transparente de cada lado da própria arte (Shelf.TOP_MARGIN/BOTTOM_MARGIN) pra
        // aproximar o armário do título e da caixa de descrição (docs/telas-app.md 3.18, 07/12/2026), sem tocar em
        // nenhum nicho (nenhuma linha cai dentro dessas faixas). A imagem e os nichos continuam medidos no sistema
        // de coordenadas cheio (w, h) — só a caixa visível é menor, com a arte deslocada pra cima dentro dela.
        val topCrop = h * Shelf.TOP_MARGIN * CROP_FRACTION
        val bottomCrop = h * Shelf.BOTTOM_MARGIN * CROP_FRACTION
        // Layout customizado (não Box(requiredSize) aninhado numa Box(size) menor): esta última combinação faz o
        // Compose relatar ao pai um apparentSize coagido ao teto e somar, na hora de posicionar, um deslocamento
        // automático de centralização (Placeable.apparentToRealOffset) por cima do offset manual já aplicado aqui
        // — o corte fica maior que o pretendido e torto (entra conteúdo de verdade, não só margem). Medindo e
        // posicionando os filhos diretamente neste Layout, com constraints soltas (min 0, max w×h) e
        // place(0, -topCrop), o tamanho reportado ao pai via layout(...) é decidido por este mesmo escopo, então não
        // existe divergência entre measuredSize e o tamanho relatado: apparentToRealOffset não entra em jogo.
        // A constraint precisa ser SOLTA (min 0), não fixa: Modifier.size(...) de cada elemento de Niche() usa
        // enforceIncoming=true (SizeNode.measure chama constraints.constrain(target)), e coagir dentro de um
        // intervalo fixo [w,w] sempre devolve w — com Constraints.fixed todo elemento media w×h (a página inteira)
        // e cobria os outros nichos. Com max solto, cada elemento mede seu próprio tamanho pedido (nicheW/iconW/...)
        // desde que caiba no teto w×h; a Image (que pede exatamente w×h) não é afetada, pois já pede o próprio teto.
        Layout(
            content = {
                Image(painterResource(R.drawable.booster_stock), null, Modifier.size(w, h), contentScale = ContentScale.FillBounds)
                // Nicho [Slot.blank] não entra aqui: sem desenho nem toque, só reserva o índice (linha/coluna) pra
                // empurrar o grupo online pra 3ª linha (docs/telas-app.md 3.18).
                slots.forEachIndexed { index, slot -> if (!slot.blank) Niche(slot, index % SHELF_COLS, index / SHELF_COLS, w, h) }
            },
            modifier = Modifier.clipToBounds(),
        ) { measurables, _ ->
            val loose = Constraints(minWidth = 0, maxWidth = w.roundToPx(), minHeight = 0, maxHeight = h.roundToPx())
            val placeables = measurables.map { it.measure(loose) }
            val topCropPx = topCrop.roundToPx()
            val croppedHeightPx = (h - topCrop - bottomCrop).roundToPx()
            layout(w.roundToPx(), croppedHeightPx) {
                placeables.forEach { it.place(0, -topCropPx) }
            }
        }
    }
}

/** Fração da margem transparente da arte (Shelf.TOP_MARGIN/BOTTOM_MARGIN) que [ShelfPage] corta — os outros 20%
 * ficam como respiro, parte da redução de 80% do espaço percebido (código + margem) pedida em 3.18 (07/12/2026). */
private const val CROP_FRACTION = 0.8f

@Composable
private fun Niche(slot: Slot, col: Int, row: Int, w: Dp, h: Dp) {
    val empty = slot.quantity <= 0
    val description = stringResource(if (slot.selected) R.string.inventory_slot_desc_selected else R.string.inventory_slot_desc, slot.name, slot.quantity)
    fun xAt(fraction: Float, size: Dp) = w * fraction - size / 2
    fun yAt(fraction: Float, size: Dp) = h * fraction - size / 2
    val nicheW = w * Shelf.NICHE_W
    val nicheH = h * Shelf.NICHE_H
    // Canto superior esquerdo do nicho (tag do elemento inteiro: borda de seleção e checkbox usam o mesmo ponto).
    val nicheLeft = xAt(Shelf.nicheCenterX[col], nicheW)
    val nicheTop = yAt(Shelf.nicheCenterY[row], nicheH)
    val shape = RoundedCornerShape(10.dp)
    // Cor amarela (local) ou verde (online) do checkbox, reaproveitada na borda. A borda colorida (07/12/2026) não
    // segue mais a marcação do checkbox: ela aparece no nicho EM VISTA na caixa de descrição (slot.viewed), nunca na
    // moeda (sem checkbox nem cor própria) — tocar no corpo só mostra a descrição; o checkbox, no canto superior
    // esquerdo do nicho, continua sendo a única forma de marcar (docs/telas-app.md 3.18).
    val borderColor = if (slot.source == InventorySource.ONLINE) GColors.Emerald else GColors.Gold
    val showViewedBorder = slot.viewed && !slot.isCoin
    // Mesmo tamanho do checkbox (nicheW * 0.22f), usado também pelo selo do globo logo abaixo dele.
    val checkSize = nicheW * 0.22f
    Box(
        Modifier
            .offset(nicheLeft, nicheTop)
            .size(nicheW, nicheH)
            .then(if (showViewedBorder) Modifier.border(3.dp, borderColor, shape).background(borderColor.copy(alpha = 0.12f), shape) else Modifier)
            .clickable(role = Role.Button, onClick = slot.onView)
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
        }
    }
    // Selo do globo (3.21/AnimatedGlobe) só nos boosters online, pra diferenciar de um nicho local do mesmo
    // booster quando os dois aparecem lado a lado (docs/telas-app.md 3.18); as moedas nunca o levam. Mesmo
    // tamanho do checkbox, logo abaixo dele (07/12/2026) — não fica mais sobre o ícone.
    if (slot.source == InventorySource.ONLINE && !slot.isCoin) {
        com.gtranca.ui.theme.AnimatedGlobe(
            size = checkSize,
            modifier = Modifier.offset(nicheLeft, nicheTop + checkSize),
        )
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
    // Checkbox do booster (07/12/2026): no canto superior esquerdo do nicho, encostado na borda de seleção —
    // única forma de marcar, amarelo local/verde online; nunca na moeda ([onCheck] `null`). Desativado com estoque
    // zerado ou marcação online em voo. Desenhado por último para ficar acima do ícone e da borda de seleção.
    if (slot.onCheck != null) {
        val checkDescription = stringResource(R.string.inventory_check_desc, slot.name)
        Checkbox(
            checked = slot.selected,
            onCheckedChange = { slot.onCheck.invoke() },
            enabled = slot.checkEnabled,
            modifier = Modifier
                .offset(nicheLeft, nicheTop)
                .size(checkSize)
                .semantics { contentDescription = checkDescription }
                .testTag("booster-check-${slot.tag}"),
            colors = CheckboxDefaults.colors(
                checkedColor = borderColor,
                uncheckedColor = GColors.Ivory,
                checkmarkColor = GColors.Midnight,
            ),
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
