package com.gtranca.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.online.contracts.MatchHistoryGame
import com.gtranca.online.contracts.MatchHistoryTotals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Estado de *Meus jogos online* (docs/telas-app.md 3.21e). [totals] `null` enquanto a 1ª leitura não chegou. */
data class OnlineHistoryUiState(
    val totals: MatchHistoryTotals? = null,
    val games: List<MatchHistoryGame> = emptyList(),
    /** Onde continuar em *Ver mais*; `null` = não há jogos mais antigos. */
    val next: String? = null,
    val loading: Boolean = false,
    val problem: OnlineProblem? = null,
)

/** Histórico dos jogos online da própria conta (§18.10), apurado pelo servidor; nunca soma com as Estatísticas do aparelho. */
class OnlineHistoryViewModel(private val account: OnlineAccount) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineHistoryUiState())
    val uiState: StateFlow<OnlineHistoryUiState> = _uiState.asStateFlow()

    init {
        load(null)
    }

    fun onMore() {
        _uiState.value.next?.let(::load)
    }

    /** Repete a leitura que falhou: a primeira página ou a seguinte. */
    fun onRetry() = load(_uiState.value.next)

    private fun load(cursor: String?) {
        if (_uiState.value.loading) return
        _uiState.update { it.copy(loading = true, problem = null) }
        viewModelScope.launch {
            attempt { account.call { api, guest -> api.matchHistory(guest.token, cursor) } }.fold(
                onSuccess = { page ->
                    _uiState.update { s ->
                        s.copy(
                            totals = page.totals,
                            games = if (cursor == null) page.games else (s.games + page.games).distinctBy { it.matchId },
                            next = page.next,
                            loading = false,
                        )
                    }
                },
                onFailure = { e -> _uiState.update { it.copy(loading = false, problem = e.problem()) } },
            )
        }
    }
}
