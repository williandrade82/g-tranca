package com.gtranca.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.online.contracts.XpRankingView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Estado do Ranking entre amigos (docs/telas-app.md 3.21b, Fase 5 `docs/plano-xp.md`). [ranking] `null` enquanto a
 * 1ª leitura não chegou; depois disso uma falha de rede passageira mantém a última leitura boa na tela (mesmo
 * padrão de [OnlineFriendsUiState]).
 */
data class OnlineRankingUiState(
    val ranking: XpRankingView? = null,
    val problem: OnlineProblem? = null,
) {
    val loaded: Boolean get() = ranking != null
}

/**
 * Ranking entre amigos (§18.9, Fase 5 `docs/plano-xp.md`) com o que o SERVIDOR apurou (§18.11, só Jogos online
 * verificados pelo `game-service`) — NUNCA o nível local do aparelho (`:data`, `XpRepository`, tela de
 * Estatísticas): os dois nunca se somam nem se combinam (decisão do usuário, 01/12/2026, "Fronteira de confiança").
 * Só acessível com conta por e-mail (mesma restrição de [OnlineFriendsViewModel]); consulta o servidor a cada
 * [pollMs] (mesmo padrão: o lobby não envia eventos, então o ranking só atualiza consultando de novo).
 */
class OnlineRankingViewModel(
    private val account: OnlineAccount,
    private val pollMs: Long = 10_000,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineRankingUiState())
    val uiState: StateFlow<OnlineRankingUiState> = _uiState.asStateFlow()

    private val photoCache = OnlinePhotos(account)

    /** Fotos dos amigos no ranking (Fase 5), por id da conta. */
    val photos: StateFlow<Map<String, ByteArray>> = photoCache.photos

    private var poller: Job? = null

    init {
        poller = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(pollMs)
            }
        }
    }

    /** Uma consulta ao servidor agora. */
    suspend fun refresh() {
        attempt { account.call { api, guest -> api.xpRanking(guest.token) } }.fold(
            onSuccess = { view ->
                _uiState.update { it.copy(ranking = view, problem = null) }
                photoCache.refreshXpRanking(view.friends)
            },
            onFailure = { e -> _uiState.update { it.copy(problem = e.problem()) } },
        )
    }

    fun onProblemShown() = _uiState.update { it.copy(problem = null) }

    override fun onCleared() {
        poller?.cancel()
    }
}
