package com.gtranca.ui.online

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.gtranca.BuildConfig
import com.gtranca.data.SettingsRepository
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.NoticeTypes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/** O aviso em que o jogador tocou (§18.13), à espera de uma tela em que dê para abri-lo. */
object NoticeLink {
    const val EXTRA = "aviso"
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun open(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        intent.getStringExtra(EXTRA)?.let { _pending.value = it }
    }

    fun take(): String? = _pending.value.also { _pending.value = null }
}

/** Convite e pedido abrem *Amigos* (3.21a); o lembrete, *Jogar online* (3.21). Nunca senta na mesa nem aceita nada sozinho. */
@Composable
internal fun NoticeOpener(settings: SettingsRepository, navController: NavHostController, ready: Boolean) {
    val type by NoticeLink.pending.collectAsStateWithLifecycle()
    val entry by navController.currentBackStackEntryAsState()
    LaunchedEffect(type, entry?.id, ready) {
        val destination = entry?.destination ?: return@LaunchedEffect
        if (type == null || !ready || !BuildConfig.ONLINE_ENABLED || destination.isBusy()) return@LaunchedEffect
        // A conta pode ter saído depois de o aviso chegar: aí Jogar online já oferece Entrar. Lida antes de navegar, que reinicia este efeito.
        val account = settings.settings.first().onlineGuest?.let { AccountLimits.isAccountId(it.id) } == true
        val opened = NoticeLink.take()
        val friends = account && (opened == NoticeTypes.TABLE_INVITE || opened == NoticeTypes.FRIEND_REQUEST)
        if (!navController.popBackStack(OnlineHomeRoute, inclusive = false)) navController.navigate(OnlineHomeRoute) { launchSingleTop = true }
        if (friends) navController.navigate(OnlineFriendsRoute) { launchSingleTop = true }
    }
}
