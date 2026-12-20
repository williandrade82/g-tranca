package com.gtranca.ui.online

import androidx.compose.runtime.compositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.data.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Sem checagem ainda (ex.: pré-visualização ou teste de tela sem este laço): trata como alcançável, nunca bloqueia sozinho. */
val LocalOnlineAvailability = compositionLocalOf<Boolean?> { null }

/**
 * Alcançabilidade do servidor (§18, pedido 19/12/2026): sonda [checkServer] assim que [server] muda e depois a cada
 * [pollMs], enquanto o mesmo endereço continuar valendo (um endereço novo reinicia o laço, cancelando a sondagem do
 * anterior). Servidor em branco nunca chega à rede: emite `false` direto. Função pura, sem estado de singleton, para
 * testar o laço sem precisar de ViewModel nem de rede de verdade.
 */
fun onlineAvailabilityFlow(
    server: Flow<String>,
    pollMs: Long = 60_000,
    checkServer: suspend (String) -> Boolean,
): Flow<Boolean> = server.distinctUntilChanged().flatMapLatest { address ->
    if (address.isBlank()) flowOf(false)
    else flow {
        while (true) {
            emit(checkServer(address))
            delay(pollMs)
        }
    }
}

/**
 * Observa se o servidor online configurado no Perfil está no ar (§18, pedido 19/12/2026): gate compartilhado pelo
 * botão "Jogar online" da Início e pelo grupo online do Inventário (docs/telas-app.md 3.18) — nenhum dos dois faz a
 * própria sondagem, os dois só leem [available]. Vive fora do NavHost (como [OnlineInviteWatcherViewModel]),
 * hospedado em `com.gtranca.ui.AppNavHost`, para sobreviver à troca de tela.
 */
class OnlineAvailabilityViewModel(
    settings: SettingsRepository? = null,
    pollMs: Long = 60_000,
    checkServer: suspend (String) -> Boolean = { address -> runCatching { OnlineServices.client(address)?.health() }.getOrNull() ?: false },
) : ViewModel() {
    private val serverFlow = (settings?.settings?.map { it.onlineServer } ?: flowOf("")).catch { emit("") }

    val available: StateFlow<Boolean> = onlineAvailabilityFlow(serverFlow, pollMs, checkServer)
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
}
