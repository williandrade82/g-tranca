package com.gtranca.ui.online

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.gtranca.R
import com.gtranca.data.GameData
import com.gtranca.ui.theme.GButton
import com.gtranca.ui.theme.GButtonKind
import com.gtranca.ui.theme.GColors
import com.gtranca.ui.theme.GPanel
import com.gtranca.ui.theme.Spacing
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * A conta ONLINE do servidor configurado no Perfil, OUVIDA (não só lida uma vez): troca de servidor no Perfil
 * atualiza a conta aqui, mesmo que esta composable já esteja montada há tempo — ela vive em
 * `com.gtranca.ui.AppNavHost`, fora do `NavHost`, então (diferente das telas que a usam) nunca é recriada ao
 * navegar entre rotas.
 */
@Composable
private fun rememberReactiveOnlineAccount(data: GameData): OnlineAccount? {
    val defaultName = LocalContext.current.getString(R.string.online_default_name)
    val server by remember(data) { data.settings.settings.map { it.onlineServer }.catch { emit("") } }
        .collectAsStateWithLifecycle("")
    return remember(server) { server.takeIf { it.isNotBlank() }?.let { accountFor(data, defaultName, it)?.account } }
}

/**
 * Aviso de convite de mesa (docs/telas-app.md 3.21c, §18.9): ao contrário do modal **Convite** do §16.2 (que trava
 * a tela), este é um banner fino no alto, visível em qualquer tela do online (3.21 Jogar online, 3.20 Loja na guia
 * Online, 3.22 Conta online, 3.23 Mesa online, 3.21b Ranking) **menos** durante a partida ([OnlineGameRoute]) e
 * **menos** em Amigos ([OnlineFriendsRoute], que já lista os convites pendentes — mostrar o banner lá duplicaria o
 * aviso). Chamado de `com.gtranca.ui.AppNavHost`, como um item fixo da coluna (empurra o `NavHost` para baixo quando
 * aparece, nunca sobrepõe a barra de status/saldo).
 */
@Composable
fun OnlineInviteBanner(data: GameData, navController: NavHostController, modifier: Modifier = Modifier) {
    val account = rememberReactiveOnlineAccount(data) ?: return
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    // A Loja única (docs/telas-app.md 3.20, com.gtranca.ui.ShopRoute) tem as duas carteiras: o banner só é elegível
    // enquanto a guia Online está aberta ali (com.gtranca.ui.SHOP_TAB, gravado pelo ShopScreen a cada troca de guia;
    // getStateFlow, não get(), para recompor sozinho quando o usuário troca de guia sem navegar para outra tela).
    val shopTab by (entry?.savedStateHandle?.getStateFlow(com.gtranca.ui.SHOP_TAB, com.gtranca.ui.shop.ShopTab.LOCAL.name)
        ?: kotlinx.coroutines.flow.MutableStateFlow(com.gtranca.ui.shop.ShopTab.LOCAL.name)).collectAsStateWithLifecycle()
    val onShopOnlineTab = destination?.hasRoute<com.gtranca.ui.ShopRoute>() == true && shopTab == com.gtranca.ui.shop.ShopTab.ONLINE.name
    val eligible = destination != null && (
        destination.hasRoute<OnlineHomeRoute>() ||
            destination.hasRoute<OnlineRoomRoute>() ||
            onShopOnlineTab ||
            destination.hasRoute<OnlineAccountRoute>() ||
            destination.hasRoute<OnlineRankingRoute>()
        )
    val vm = viewModel(key = "online-invite-watcher") { OnlineInviteWatcherViewModel() }
    LaunchedEffect(account) { vm.setAccount(account) }
    LaunchedEffect(eligible) { vm.setActive(eligible) }
    if (!eligible) return
    val state by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.joinedTableId) {
        state.joinedTableId?.let {
            vm.onJoinedHandled()
            navController.navigate(OnlineRoomRoute(it)) { launchSingleTop = true }
        }
    }
    val invite = state.invite ?: return
    GPanel(modifier.fillMaxWidth().testTag("online-invite-banner")) {
        Text(
            stringResource(R.string.friend_invite_text, invite.fromName, invite.tableName.ifBlank { invite.tableId }),
            style = MaterialTheme.typography.bodyMedium,
            color = GColors.Gold,
        )
        state.problem?.let { ProblemText(it, "online-invite-banner-error") }
        if (state.busy) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), color = GColors.Gold, strokeWidth = 2.dp)
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                GButton(vm::onAccept, Modifier.weight(1f).heightIn(min = 48.dp).testTag("online-invite-banner-accept")) {
                    Text(stringResource(R.string.friend_invite_join))
                }
                GButton(
                    vm::onDismiss,
                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("online-invite-banner-dismiss"),
                    kind = GButtonKind.Text,
                ) { Text(stringResource(R.string.online_invite_banner_dismiss)) }
            }
        }
    }
}
