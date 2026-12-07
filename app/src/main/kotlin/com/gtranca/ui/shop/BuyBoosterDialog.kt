package com.gtranca.ui.shop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gtranca.R
import com.gtranca.ui.boosters.boosterKindRes
import com.gtranca.ui.inventory.boosterIconRes
import com.gtranca.ui.theme.GChoiceChip
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GDialog
import com.gtranca.ui.theme.Spacing
import com.gtranca.ui.theme.TabularNums

/**
 * Modal *Comprar booster* (docs/telas-app.md 4, §17.10), aberto pelo botão **Comprar +** do Inventário (3.18) com um
 * booster em vista — nunca mais uma tela/grade própria (a Loja antiga, 3.20, foi removida em 06/12/2026). [item] é o
 * pacote selecionado agora; [packs] são os 3 pacotes do mesmo booster (×1, ×5, ×10, nesta ordem) para o seletor —
 * [onPack] troca o pacote (chama de volta `onOffer` do ViewModel certo, local ou online). [stale] = `true` só na
 * carteira online quando o preço/quantidade mostrados são o padrão fixo porque o servidor não respondeu
 * ([com.gtranca.ui.online.OnlineShopUi.staleOffers]) — a compra em si sempre cobra o valor real do servidor. [isOnline]
 * rotula o campo "Suas moedas" com a carteira em vista (local ou online, docs/telas-app.md seção 4, 07/12/2026).
 */
@Composable
fun BuyBoosterDialog(
    ui: ShopUi,
    item: ShopItem,
    packs: List<ShopItem>,
    onPack: (ShopItem) -> Unit,
    onBuy: () -> Unit,
    onCancel: () -> Unit,
    stale: Boolean = false,
    isOnline: Boolean = false,
) {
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
                // §17.10 o seletor de pacote (×1/×5/×10), começando no menor (o [item] recebido já começa em ×1);
                // cada opção mostra, numa 2ª linha, o custo daquele pacote específico (docs/telas-app.md seção 4).
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    packs.sortedBy { it.offer.quantity }.forEach { pack ->
                        val selected = pack.offer.quantity == item.offer.quantity
                        GChoiceChip(
                            selected = selected,
                            onClick = { onPack(pack) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("shop-pack-${pack.offer.quantity}"),
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    stringResource(R.string.shop_pack_label, pack.offer.quantity),
                                    color = if (selected) GColors.Ivory else GColors.Steel,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Price(pack.offer.price, color = if (selected) GColors.Ivory else GColors.Steel)
                            }
                        }
                    }
                }
                DialogLine(stringResource(R.string.shop_dialog_quantity)) { Text(item.offer.quantity.toString(), Modifier.testTag("shop-quantity")) }
                DialogLine(stringResource(R.string.shop_dialog_total)) { Price(item.offer.price, color = GColors.Ivory) }
                DialogLine(stringResource(if (isOnline) R.string.shop_dialog_have_online else R.string.shop_dialog_have_local)) {
                    Text(balance?.toString().orEmpty(), Modifier.testTag("shop-balance"))
                }
                DialogLine(stringResource(R.string.shop_dialog_after)) {
                    if (after != null && after >= 0) {
                        Text(after.toString(), Modifier.testTag("shop-after"))
                    } else if (after != null) {
                        Text(stringResource(R.string.shop_insufficient), color = GColors.Ruby, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("shop-insufficient"))
                    }
                }
                if (stale) {
                    Text(
                        stringResource(R.string.online_shop_stale_offers),
                        Modifier.testTag("inventory-buy-stale"),
                        style = MaterialTheme.typography.bodySmall,
                        color = GColors.Champagne,
                    )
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
internal fun DialogLine(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = GColors.Steel)
        content()
    }
}

@Composable
internal fun Price(price: Int, color: Color = GColors.Champagne) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.coin_bag_small), null, Modifier.size(20.dp))
        Text(price.toString(), color = color, fontWeight = FontWeight.Bold, style = TextStyle(fontFeatureSettings = TabularNums))
    }
}
