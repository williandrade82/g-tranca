package com.gtranca.ui.online

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.gtranca.R
import com.gtranca.ui.HomeRoute
import com.gtranca.ui.theme.GMessage
import com.gtranca.ui.theme.MessageIllustration
import com.gtranca.ui.theme.MessageTone

/**
 * "Sua sessão terminou. Entre de novo" (docs/telas-app.md 3.21, §18.1), sobre qualquer tela só do online. Fica de fora
 * da partida (espera o jogador sair da mesa), da própria tela Entrar e do Inventário, que também é do jogo offline.
 */
@Composable
fun OnlineSessionNotice(navController: NavHostController) {
    val ended by OnlineServices.session.notice.collectAsStateWithLifecycle()
    if (!ended) return
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination ?: return
    val eligible = destination.hasRoute<OnlineHomeRoute>() ||
        destination.hasRoute<OnlineRoomRoute>() ||
        destination.hasRoute<OnlineFriendsRoute>() ||
        destination.hasRoute<OnlineFriendRoute>() ||
        destination.hasRoute<OnlineRankingRoute>() ||
        destination.hasRoute<OnlineMissionsRoute>() ||
        destination.hasRoute<OnlineHistoryRoute>() ||
        destination.hasRoute<OnlineCreateTableRoute>()
    if (!eligible) return
    val notNow = {
        OnlineServices.session.dismissNotice()
        navController.popBackStack(HomeRoute, inclusive = false)
        Unit
    }
    GMessage(
        modifier = Modifier.testTag("online-session-ended"),
        title = stringResource(R.string.online_session_ended_title),
        text = stringResource(R.string.online_session_ended_text),
        illustration = MessageIllustration.Info,
        tone = MessageTone.Info,
        confirmText = stringResource(R.string.online_account_login_button),
        confirmTag = "online-session-ended-login",
        onConfirm = {
            OnlineServices.session.dismissNotice()
            navController.popBackStack(OnlineHomeRoute, inclusive = false)
            navController.navigate(OnlineAccountRoute()) { launchSingleTop = true }
        },
        dismissText = stringResource(R.string.mp_access_not_now),
        dismissTag = "online-session-ended-later",
        onDismiss = notNow,
        onDismissRequest = notNow,
        properties = DialogProperties(dismissOnClickOutside = false),
    )
}

/** Confirmação de **Sair da conta** (3.21 e 3.22, §18.1). */
@Composable
internal fun SignOutDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    GMessage(
        modifier = Modifier.testTag("online-sign-out-dialog"),
        title = stringResource(R.string.online_sign_out_title),
        text = stringResource(R.string.online_sign_out_text),
        illustration = MessageIllustration.Exit,
        tone = MessageTone.Warning,
        confirmText = stringResource(R.string.online_sign_out),
        confirmTag = "online-sign-out-confirm",
        onConfirm = onConfirm,
        dismissText = stringResource(R.string.cancel),
        onDismissRequest = onDismiss,
    )
}
