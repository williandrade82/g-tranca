package com.gtranca.ui.persona

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.gtranca.ui.theme.Spacing

/** Robôs por linha nas listas de escolha: os 8 cabem em duas linhas iguais. */
const val ROBOTS_PER_ROW: Int = 4

/** Lista de robôs (docs/telas-app.md 3.3 e 3.23): linhas centralizadas, sem rolar para o lado; em tela estreita, mais linhas. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RobotGrid(modifier: Modifier = Modifier, robots: @Composable () -> Unit) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        maxItemsInEachRow = ROBOTS_PER_ROW,
    ) { robots() }
}
