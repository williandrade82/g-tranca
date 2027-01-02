package com.gtranca.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.online.contracts.FriendPageView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class OnlineFriendUiState(
    /** `null` até a 1ª leitura; depois, uma falha de rede mantém a última leitura boa. */
    val page: FriendPageView? = null,
    val problem: OnlineProblem? = null,
    val confirmBlock: Boolean = false,
    val blocking: Boolean = false,
    /** A amizade foi desfeita: a tela volta para Amigos. */
    val gone: Boolean = false,
)

/** Página do amigo (docs/telas-app.md 3.21f, §18.11): só o que o servidor apurou; consulta de novo a cada [pollMs]. */
class OnlineFriendViewModel(
    private val account: OnlineAccount,
    private val friendId: String,
    private val pollMs: Long = 10_000,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineFriendUiState())
    val uiState: StateFlow<OnlineFriendUiState> = _uiState.asStateFlow()

    private val photoCache = OnlinePhotos(account)
    val photos: StateFlow<Map<String, ByteArray>> = photoCache.photos

    init {
        viewModelScope.launch {
            while (isActive && !_uiState.value.gone) {
                refresh()
                delay(pollMs)
            }
        }
    }

    /** §18.14; se também bloquear, a amizade acabou e a tela volta para Amigos. */
    val report = PlayerReport(account, viewModelScope) { _uiState.update { it.copy(gone = true) } }

    fun onAskBlock() = _uiState.update { it.copy(confirmBlock = true) }
    fun onDismissBlock() = _uiState.update { it.copy(confirmBlock = false) }

    /** §18.9 "Bloquear": desfaz a amizade, então a tela volta para Amigos. */
    fun onConfirmBlock() {
        if (_uiState.value.blocking) return
        _uiState.update { it.copy(confirmBlock = false, blocking = true, problem = null) }
        viewModelScope.launch {
            attempt { account.call { api, guest -> api.blockPlayer(guest.token, friendId) } }.fold(
                onSuccess = { _uiState.update { it.copy(blocking = false, gone = true) } },
                onFailure = { e -> _uiState.update { it.copy(blocking = false, problem = e.problem()) } },
            )
        }
    }

    suspend fun refresh() {
        attempt { account.call { api, guest -> api.friendPage(guest.token, friendId) } }.fold(
            onSuccess = { page ->
                _uiState.update { it.copy(page = page, problem = null) }
                photoCache.refreshXpRanking(listOf(page.friend))
            },
            onFailure = { e ->
                val problem = e.problem()
                // SEM_PERMISSAO aqui só quer dizer "não é seu amigo".
                _uiState.update { if (problem == OnlineProblem.NOT_HOST) it.copy(gone = true) else it.copy(problem = problem) }
            },
        )
    }
}
