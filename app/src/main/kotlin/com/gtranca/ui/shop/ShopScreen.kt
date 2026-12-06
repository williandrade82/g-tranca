package com.gtranca.ui.shop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtranca.R
import com.gtranca.ui.boosters.boosterKindRes
import com.gtranca.ui.inventory.boosterIconRes
import com.gtranca.ui.online.OnlineProblem
import com.gtranca.ui.online.OnlineShopStatus
import com.gtranca.ui.online.OnlineShopViewModel
import com.gtranca.ui.online.ProblemText
import com.gtranca.ui.theme.FitText
import com.gtranca.ui.theme.GBackground
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.loungeDialog
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import com.gtranca.ui.theme.GDialog
import com.gtranca.ui.theme.GTitle
import com.gtranca.ui.theme.Spacing
import com.gtranca.ui.theme.TabularNums

/** Guia da Loja única (docs/telas-app.md 3.20, 06/12/2026, §18.6): a carteira local (robôs/amigos próximos) e a
 * online (conta) nunca se somam — cada guia lê e grava a própria fonte de dados. */
enum class ShopTab { LOCAL, ONLINE }

/**
 * Loja única (docs/telas-app.md 3.20, 06/12/2026): as mesmas nove ofertas e o mesmo modal *Comprar booster*, com
 * guias **Local** / **Online** (tags `shop-tab-local`/`shop-tab-online`) lendo e gravando o saldo/inventário certo.
 * [online] `null` = sem servidor/conta online configurada: a guia Online aparece desabilitada com a mesma mensagem
 * de "Informe o servidor online no Perfil" (3.21). A guia inicial é sempre Local, não importa de onde a tela foi
 * aberta (§18.6: nunca mistura ou soma as duas carteiras).
 */
@Composable
fun ShopScreen(
    local: ShopViewModel,
    online: OnlineShopViewModel?,
    onBack: () -> Unit,
    /**
     * Guia aberta ao entrar (docs/telas-app.md 3.18: o Inventário abre a Loja já na guia correspondente à sua
     * própria guia). Sem indicação, Local — nunca Online se [online] for `null` (guia desabilitada de todo jeito).
     */
    initialTab: ShopTab = ShopTab.LOCAL,
    /** Avisa qual guia está aberta agora (docs/telas-app.md 3.21c: o banner de convite só aparece na guia Online). */
    onTabChange: (ShopTab) -> Unit = {},
) {
    val localUi by local.state.collectAsStateWithLifecycle()
    val onlineUi = online?.uiState?.collectAsStateWithLifecycle()?.value
    var tab by rememberSaveable { mutableStateOf(if (initialTab == ShopTab.ONLINE && online != null) ShopTab.ONLINE else ShopTab.LOCAL) }
    LaunchedEffect(tab) { onTabChange(tab) }
    val activeUi = if (tab == ShopTab.LOCAL) localUi else onlineUi?.shop
    val onOffer: (ShopItem) -> Unit = { item -> if (tab == ShopTab.LOCAL) local.onOffer(item) else online?.onOffer(item) }
    val onBuy: () -> Unit = { if (tab == ShopTab.LOCAL) local.onBuy() else online?.onBuy() }
    val onCancel: () -> Unit = { if (tab == ShopTab.LOCAL) local.onCancel() else online?.onCancel() }
    // A grade de ofertas só aparece quando a guia tem dados prontos: a Local sempre tem (lê o save do aparelho); a
    // Online só depois de READY (enquanto carrega ou com erro, o cabeçalho do painel já explica o motivo).
    val gridReady = tab == ShopTab.LOCAL || (online != null && onlineUi?.status == OnlineShopStatus.READY)

    GBackground(Modifier.fillMaxSize().testTag("shop-screen")) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GTitle(stringResource(R.string.shop_title), Modifier.semantics { heading() })
            Text(
                stringResource(R.string.shop_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = GColors.OnTable,
                textAlign = TextAlign.Center,
            )
            ShopPanel(
                Modifier.fillMaxWidth().widthIn(max = 520.dp).weight(1f),
                header = {
                    ShopTabsRow(tab, onlineEnabled = online != null) { picked -> tab = picked }
                    ShopGuideHeader(tab, localUi, online, onlineUi)
                },
            ) {
                if (gridReady && activeUi != null) {
                    activeUi.bought?.let { item ->
                        Text(
                            stringResource(R.string.shop_bought, item.def.name, unitsText(item.offer.quantity)),
                            style = MaterialTheme.typography.titleSmall,
                            color = GColors.Gold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().testTag("shop-bought"),
                        )
                    }
                    activeUi.items.forEachIndexed { index, item ->
                        if (index > 0 && activeUi.items[index - 1].def.id != item.def.id) Spacer(Modifier.size(Spacing.sm))
                        OfferRow(item, index + 1, "shop") { onOffer(item) }
                    }
                }
            }
            GButton(onBack, Modifier.heightIn(min = 48.dp).testTag("shop-back"), kind = GButtonKind.Text) { Text(stringResource(R.string.back)) }
        }
    }
    activeUi?.selected?.let { PurchaseDialog(activeUi, it, onBuy, onCancel) }
}

/** As guias Local/Online, logo abaixo do brasão (docs/telas-app.md 3.20). */
@Composable
private fun ShopTabsRow(tab: ShopTab, onlineEnabled: Boolean, onSelect: (ShopTab) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        ShopTabButton(stringResource(R.string.shop_tab_local), tab == ShopTab.LOCAL, true, "shop-tab-local", Modifier.weight(1f)) { onSelect(ShopTab.LOCAL) }
        ShopTabButton(stringResource(R.string.shop_tab_online), tab == ShopTab.ONLINE, onlineEnabled, "shop-tab-online", Modifier.weight(1f)) { onSelect(ShopTab.ONLINE) }
    }
}

@Composable
private fun ShopTabButton(label: String, isSelected: Boolean, enabled: Boolean, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    GButton(
        onClick,
        modifier.heightIn(min = 48.dp).testTag(tag).semantics { this.selected = isSelected },
        enabled = enabled,
        kind = if (isSelected) GButtonKind.Primary else GButtonKind.Secondary,
    ) { Text(label) }
}

/**
 * O cabeçalho da guia aberta, dentro do painel (docs/telas-app.md 3.20): o saldo da guia aberta (nunca os dois
 * juntos, §18.6); na Online, também o aviso de preço desatualizado ou o erro de rede com *Tentar de novo*, sem
 * fechar a loja. Sem servidor configurado ([online] `null`), mostra a mesma mensagem de 3.21.
 */
@Composable
private fun ShopGuideHeader(tab: ShopTab, localUi: ShopUi, online: OnlineShopViewModel?, onlineUi: com.gtranca.ui.online.OnlineShopUi?) {
    when (tab) {
        ShopTab.LOCAL -> localUi.balance?.let { BalanceLine(it, "shop-balance-local") }
        ShopTab.ONLINE -> when {
            online == null -> Text(
                stringResource(R.string.online_no_server),
                Modifier.fillMaxWidth().testTag("online-shop-disabled"),
                style = MaterialTheme.typography.bodyMedium,
                color = GColors.Champagne,
                textAlign = TextAlign.Center,
            )
            onlineUi == null || onlineUi.status == OnlineShopStatus.LOADING -> Box(Modifier.fillMaxWidth().padding(Spacing.sm), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = GColors.Gold, modifier = Modifier.testTag("online-shop-loading"))
            }
            onlineUi.status == OnlineShopStatus.ERROR -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                ProblemText(onlineUi.problem ?: OnlineProblem.UNEXPECTED, "online-shop-error")
                GButton(online::retry, Modifier.heightIn(min = 48.dp).testTag("online-shop-retry"), kind = GButtonKind.Secondary) {
                    Text(stringResource(R.string.online_retry))
                }
            }
            else -> {
                onlineUi.shop.balance?.let { BalanceLine(it, "online-shop-balance") }
                if (onlineUi.staleOffers) {
                    Text(
                        stringResource(R.string.online_shop_stale_offers),
                        Modifier.fillMaxWidth().testTag("online-shop-stale"),
                        style = MaterialTheme.typography.bodySmall,
                        color = GColors.Champagne,
                        textAlign = TextAlign.Center,
                    )
                }
                onlineUi.problem?.let { problem ->
                    ProblemText(problem, "online-shop-error")
                    GButton(online::retry, Modifier.heightIn(min = 48.dp).testTag("online-shop-retry"), kind = GButtonKind.Secondary) {
                        Text(stringResource(R.string.online_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun BalanceLine(balance: Int, tag: String) {
    Text(
        stringResource(R.string.coins_balance, balance),
        Modifier.fillMaxWidth().testTag(tag),
        style = MaterialTheme.typography.titleMedium,
        color = GColors.Gold,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun unitsText(quantity: Int): String = LocalContext.current.resources.getQuantityString(R.plurals.shop_units, quantity, quantity)

/**
 * O painel da loja no estilo do salão (docs/telas-app.md 3.20): azul-noite com moldura dourada, o brasão no alto
 * (fixo), [header] fixo embaixo dele (guias e saldo da guia aberta) e o miolo com as ofertas rolando.
 */
@Composable
private fun ShopPanel(modifier: Modifier = Modifier, header: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(modifier.loungeDialog(shape).clip(shape), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painterResource(R.drawable.home_crest), null,
            Modifier.padding(top = Spacing.sm).height(56.dp).aspectRatio(640f / 298f).testTag("shop-top"),
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.md), horizontalAlignment = Alignment.CenterHorizontally) { header() }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.md, vertical = Spacing.sm).testTag("shop-scroll"),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) { content() }
        Spacer(Modifier.height(Spacing.sm).testTag("shop-bottom"))
    }
}

/** Uma oferta: a imagem do booster, o nome com a quantidade do pacote e o valor em moedas. */
@Composable
private fun OfferRow(item: ShopItem, number: Int, tagPrefix: String = "shop", onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val units = unitsText(item.offer.quantity)
    val description = stringResource(R.string.shop_offer_desc, item.def.name, units, item.offer.price)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(Brush.verticalGradient(listOf(GColors.IndigoLight.copy(alpha = 0.8f), GColors.Midnight.copy(alpha = 0.85f))), shape)
            .border(1.5.dp, Brush.verticalGradient(listOf(GColors.Champagne, GColors.GoldDeep)), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .testTag("$tagPrefix-offer-$number"),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        boosterIconRes(item.def.id)?.let { Image(painterResource(it), null, Modifier.size(44.dp), contentScale = ContentScale.Fit) }
        Column(Modifier.weight(1f)) {
            FitText(item.def.name, TextStyle(color = GColors.Gold, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp), minFontSp = 10)
            Text(units, style = MaterialTheme.typography.labelMedium, color = GColors.Ivory)
        }
        Price(item.offer.price)
    }
}

@Composable
private fun Price(price: Int, color: Color = GColors.Champagne) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.coin_bag_small), null, Modifier.size(20.dp))
        Text(price.toString(), color = color, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = TabularNums))
    }
}

/** Modal *Comprar booster* (docs/telas.md 4): o que é, a quantidade, o valor total e o saldo de agora e de depois. */
@Composable
private fun PurchaseDialog(ui: ShopUi, item: ShopItem, onBuy: () -> Unit, onCancel: () -> Unit) {
    val balance = ui.balance
    val after = balance?.let { item.balanceAfter(it) }
    GDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("shop-dialog"),
        title = { Text(stringResource(R.string.shop_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                    boosterIconRes(item.def.id)?.let { Image(painterResource(it), null, Modifier.size(56.dp), contentScale = ContentScale.Fit) }
                    Column(Modifier.weight(1f)) {
                        Text(item.def.name, style = MaterialTheme.typography.titleMedium, color = GColors.Gold, fontWeight = FontWeight.ExtraBold)
                        Text(stringResource(boosterKindRes(item.def.kind)), style = MaterialTheme.typography.labelLarge, color = GColors.Champagne)
                    }
                }
                Text(item.def.summary, style = MaterialTheme.typography.bodyMedium)
                DialogLine(stringResource(R.string.shop_dialog_quantity)) { Text(item.offer.quantity.toString(), Modifier.testTag("shop-quantity")) }
                DialogLine(stringResource(R.string.shop_dialog_total)) { Price(item.offer.price, color = GColors.Ivory) }
                DialogLine(stringResource(R.string.shop_dialog_have)) { Text(balance?.toString().orEmpty(), Modifier.testTag("shop-balance")) }
                DialogLine(stringResource(R.string.shop_dialog_after)) {
                    if (after != null && after >= 0) {
                        Text(after.toString(), Modifier.testTag("shop-after"))
                    } else if (after != null) {
                        Text(stringResource(R.string.shop_insufficient), color = GColors.Ruby, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("shop-insufficient"))
                    }
                }
                when (ui.notice) {
                    ShopNotice.FAILED -> Text(stringResource(R.string.shop_failed), color = GColors.Ruby, modifier = Modifier.testTag("shop-failed"))
                    ShopNotice.INSUFFICIENT, null -> Unit
                }
            }
        },
        dismissButton = {
            TextButton(onCancel, Modifier.heightIn(min = 48.dp).testTag("shop-cancel")) { Text(stringResource(R.string.cancel)) }
        },
        confirmButton = {
            TextButton(onBuy, Modifier.heightIn(min = 48.dp).testTag("shop-buy"), enabled = ui.canBuy) {
                Text(stringResource(R.string.shop_buy), fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun DialogLine(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = GColors.Steel)
        content()
    }
}
