package com.gtranca.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.online.contracts.MissionIds
import com.gtranca.online.contracts.MissionView
import com.gtranca.online.contracts.MissionsView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val KNOWN_MISSIONS = setOf(MissionIds.FINISH_GAME, MissionIds.PLAY_WITH_FRIEND, MissionIds.CLEAN_CANASTAS)

/** Só as que esta versão sabe explicar: uma missão nova do servidor espera o app novo (§18.8). */
internal fun MissionsView.known(): List<MissionView> = missions.filter { it.id in KNOWN_MISSIONS }

/** Cumprida e ainda não recebida (§18.12). */
internal val MissionView.ready: Boolean get() = !claimed && progress >= target

/** Estado de *Missões* (docs/telas-app.md 3.21g). [missions] `null` enquanto a 1ª leitura não chegou. */
data class OnlineMissionsUiState(
    val missions: List<MissionView>? = null,
    /** A que está sendo recebida agora (evita toque duplo). */
    val claiming: MissionView? = null,
    /** A última recebida nesta tela, para a confirmação. */
    val received: MissionView? = null,
    val problem: OnlineProblem? = null,
)

/** Missões online da própria conta (§18.12): o servidor apura o progresso e entrega a recompensa. */
class OnlineMissionsViewModel(private val account: OnlineAccount, private val pollMs: Long = 15_000) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineMissionsUiState())
    val uiState: StateFlow<OnlineMissionsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            while (isActive) {
                if (_uiState.value.claiming == null) refresh()
                delay(pollMs)
            }
        }
    }

    suspend fun refresh() {
        attempt { account.call { api, guest -> api.missions(guest.token) } }.fold(
            onSuccess = { view -> _uiState.update { it.copy(missions = view.known(), problem = null) } },
            onFailure = { e -> _uiState.update { it.copy(problem = e.problem()) } },
        )
    }

    fun onClaim(mission: MissionView) {
        if (_uiState.value.claiming != null || !mission.ready) return
        _uiState.update { it.copy(claiming = mission, received = null, problem = null) }
        viewModelScope.launch {
            attempt { account.call { api, guest -> api.claimMission(guest.token, mission.id, mission.period) } }.fold(
                onSuccess = { view -> _uiState.update { it.copy(missions = view.known(), claiming = null, received = mission) } },
                onFailure = { e -> _uiState.update { it.copy(claiming = null, problem = e.problem()) } },
            )
        }
    }
}
