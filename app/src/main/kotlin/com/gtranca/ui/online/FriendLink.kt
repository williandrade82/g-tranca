package com.gtranca.ui.online

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.gtranca.BuildConfig
import com.gtranca.data.SettingsRepository
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.FriendCode
import com.gtranca.ui.GameRoute
import com.gtranca.ui.MultiplayerGameRoute
import com.gtranca.ui.RecruitedRoute
import com.gtranca.ui.RejoinRoute
import com.gtranca.ui.SelectionRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Link de amigo (§18.9). O código vai depois do `#`, que o navegador não manda ao servidor do site. A página do site
 * (online/site/public/amigo.html) abre o app por [SCHEME] quando o Android não o abriu direto.
 */
object FriendLink {
    private const val PAGE = "https://www.funnyandplay.com.br/amigo"
    private const val SCHEME = "trancabot://amigo/"

    fun url(code: String) = "$PAGE#$code"

    /** O código do link, ou `null` se não for um link de amigo válido. */
    fun codeOf(link: String?): String? = when {
        link == null -> null
        link.startsWith("$PAGE#") -> link.substringAfter('#')
        link.startsWith(SCHEME) -> link.removePrefix(SCHEME)
        else -> null
    }?.let(FriendCode::normalize)

    private val _pending = MutableStateFlow<String?>(null)

    /** Código de um link aberto, à espera da tela Amigos. */
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun open(intent: Intent?) {
        // Reaberto pela lista de apps recentes: o Android repete o link, que já foi tratado.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        codeOf(intent.dataString)?.let { _pending.value = it }
    }

    fun take(): String? = _pending.value.also { _pending.value = null }
}

/** Partida, sala ou mesa com outras pessoas: o link espera o jogador sair dela. */
internal fun NavDestination.isBusy() = hasRoute<GameRoute>() || hasRoute<MultiplayerGameRoute>() || hasRoute<OnlineGameRoute>() ||
    hasRoute<OnlineRoomRoute>() || hasRoute<SelectionRoute>() || hasRoute<RecruitedRoute>() || hasRoute<RejoinRoute>()

/** Leva um link de amigo até 3.21a, passando por 3.22 se ainda não há conta. [ready] = o jogador já tem nome (§14.1). */
@Composable
internal fun FriendLinkOpener(settings: SettingsRepository, navController: NavHostController, ready: Boolean) {
    val code by FriendLink.pending.collectAsStateWithLifecycle()
    val hasAccount by remember(settings) {
        settings.settings.map { s -> s.onlineGuest?.let { AccountLimits.isAccountId(it.id) } == true }.catch { emit(false) }
    }.collectAsStateWithLifecycle(null)
    val entry by navController.currentBackStackEntryAsState()
    // Código que já levou à tela de entrar: voltar dela sem entrar não prende o jogador.
    var askedLogin by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(code, hasAccount, entry?.id, ready) {
        val destination = entry?.destination ?: return@LaunchedEffect
        val account = hasAccount ?: return@LaunchedEffect
        if (code == null || !ready || !BuildConfig.ONLINE_ENABLED || destination.isBusy()) return@LaunchedEffect
        if (destination.hasRoute<OnlineFriendsRoute>() || (!account && code == askedLogin)) return@LaunchedEffect
        if (account && destination.hasRoute<OnlineAccountRoute>()) return@LaunchedEffect // acabou de entrar: a tela volta sozinha
        if (!navController.popBackStack(OnlineHomeRoute, inclusive = false)) navController.navigate(OnlineHomeRoute) { launchSingleTop = true }
        if (account) {
            navController.navigate(OnlineFriendsRoute) { launchSingleTop = true }
        } else {
            askedLogin = code
            navController.navigate(OnlineAccountRoute()) { launchSingleTop = true }
        }
    }
}
