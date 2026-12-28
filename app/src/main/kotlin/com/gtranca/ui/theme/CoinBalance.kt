package com.gtranca.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gtranca.R

/** Saldo de moedas do jogador para o indicador do topo (docs/telas.md 0); `null` enquanto lê. */
val LocalCoinBalance = compositionLocalOf<Int?> { null }

/** Indicador pequeno do saldo: saco de moedas e o número (tag `coin-balance`), atualizado ao vivo. */
@Composable
fun CoinBalanceChip(balance: Int, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.coins_balance, balance)
    Row(
        modifier
            .background(GColors.Midnight.copy(alpha = 0.7f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .testTag("coin-balance"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.coin_bag_small), null, Modifier.size(20.dp))
        Text(balance.toString(), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TabularNums), fontWeight = FontWeight.Bold, color = GColors.Gold)
    }
}

/**
 * Faixa do topo com o saldo no centro (telas fora da mesa de jogo). Com [start] e [end] vira a barra de título do Início:
 * o saldo continua no centro quando cabe (e os botões aparecem mesmo enquanto ele é lido).
 */
@Composable
fun CoinBalanceBar(modifier: Modifier = Modifier, start: (@Composable () -> Unit)? = null, end: (@Composable () -> Unit)? = null) {
    val balance = LocalCoinBalance.current
    if (start == null && end == null) {
        if (balance == null) return
        Box(modifier.fillMaxWidth().background(GColors.Midnight).padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
            CoinBalanceChip(balance)
        }
        return
    }
    Layout(
        contents = listOf({ start?.invoke() }, { balance?.let { CoinBalanceChip(it) } }, { end?.invoke() }),
        modifier = modifier.fillMaxWidth().background(GColors.Midnight).padding(horizontal = 4.dp),
    ) { (startSlot, chipSlot, endSlot), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val chip = chipSlot.firstOrNull()?.measure(loose)
        val chipWidth = chip?.width ?: 0
        val left = startSlot.firstOrNull()?.measure(loose.copy(maxWidth = (constraints.maxWidth - chipWidth).coerceAtLeast(0) / 2))
        val leftWidth = left?.width ?: 0
        val right = endSlot.firstOrNull()?.measure(loose.copy(maxWidth = (constraints.maxWidth - chipWidth - leftWidth).coerceAtLeast(0)))
        val height = maxOf(left?.height ?: 0, chip?.height ?: 0, right?.height ?: 0)
        layout(constraints.maxWidth, height) {
            val rightX = constraints.maxWidth - (right?.width ?: 0)
            // No centro da tela; sem espaço de um dos lados, encosta no botão em vez de cobri-lo.
            val chipX = ((constraints.maxWidth - chipWidth) / 2).coerceAtMost(rightX - chipWidth).coerceAtLeast(leftWidth)
            left?.placeRelative(0, (height - left.height) / 2)
            chip?.placeRelative(chipX, (height - chip.height) / 2)
            right?.placeRelative(rightX, (height - right.height) / 2)
        }
    }
}
