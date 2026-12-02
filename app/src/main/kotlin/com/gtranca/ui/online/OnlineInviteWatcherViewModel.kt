package com.gtranca.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.TableInviteView
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Estado do aviso de convite de mesa fora da tela Amigos (docs/telas-app.md 3.21c, §18.9). [invite] `null` = nenhum
 * aviso na tela agora.
 */
data class OnlineInviteBannerUiState(
    val invite: TableInviteView? = null,
    val busy: Boolean = false,
    val problem: OnlineProblem? = null,
    /** Aceitou pelo banner: quem o hospeda (AppNavHost) navega para a sala. */
    val joinedTableId: String? = null,
)

/**
 * Observa convites de mesa (§18.9) em qualquer tela do online fora da partida e fora de Amigos (que já os lista na
 * própria tela) — gap fechado em 02/12/2026 (`docs/plano-online.md`, etapa 4.1): até então, um convite só avisava
 * quem estivesse ESPECIFICAMENTE em [OnlineFriendsScreen]. Isto não é a notificação push de verdade (fase 4.2,
 * continua bloqueada, depende de Firebase); é só um aviso dentro do app, pelo mesmo poll que a tela Amigos já faz
 * ([OnlineFriendsViewModel]).
 *
 * Vive hospedado fora do `NavHost` (em `com.gtranca.ui.AppNavHost`), então sobrevive à troca de tela dentro do
 * online: [seenIds] não reinicia ao navegar entre telas, só quando o processo morre. [setActive] liga/desliga a
 * consulta ao servidor (chamado conforme a rota atual); desligar NÃO apaga o convite já mostrado nem a memória de
 * ids já vistos — só pausa a consulta. [setAccount] troca a conta (o servidor do Perfil pode mudar enquanto este
 * observador continua vivo).
 */
class OnlineInviteWatcherViewModel(
    initialAccount: OnlineAccount? = null,
    private val pollMs: Long = 3_000,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineInviteBannerUiState())
    val uiState: StateFlow<OnlineInviteBannerUiState> = _uiState.asStateFlow()

    private val account = MutableStateFlow(initialAccount)
    private val active = MutableStateFlow(false)

    /** Ids de convite já mostrados (aceitos, descartados ou ainda na tela) nesta sessão do observador; um id já
     * visto nunca volta a aparecer sozinho — só um convite NOVO (id nunca visto) dispara o aviso de novo. */
    private val seenIds = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            active.collectLatest { on ->
                if (!on) return@collectLatest
                while (isActive) {
                    refresh()
                    delay(pollMs)
                }
            }
        }
    }

    fun setAccount(account: OnlineAccount?) {
        this.account.value = account
    }

    fun setActive(active: Boolean) {
        this.active.value = active
    }

    /** Uma consulta ao servidor agora; falha (rede, servidor fora) fica em silêncio, mantendo o que já está na tela
     * (mesmo padrão silencioso de [OnlineHomeViewModel.refreshFriendRequests]). */
    suspend fun refresh() {
        val acc = account.value ?: return
        attempt { acc.call { api, guest -> guest.id to api.friendsOverview(guest.token) } }.onSuccess { (myId, overview) ->
            if (!AccountLimits.isAccountId(myId)) return@onSuccess
            applyOverview(overview.invites)
        }
    }

    private fun applyOverview(invites: List<TableInviteView>) {
        _uiState.update { s ->
            val shown = s.invite
            when {
                shown != null && invites.any { it.id == shown.id } -> s.copy(invite = invites.first { it.id == shown.id })
                // Sumiu do servidor (mesa não existe mais, lugar ocupado por outro): esconde sozinho, sem erro.
                shown != null -> s.copy(invite = null)
                else -> invites.firstOrNull { it.id !in seenIds }?.let { next ->
                    seenIds += next.id
                    s.copy(invite = next)
                } ?: s
            }
        }
    }

    /** Descarta sem aceitar (§18.9/CLAUDE.md: o aceite nunca é automático); o id já está em [seenIds], não volta. */
    fun onDismiss() = _uiState.update { it.copy(invite = null, problem = null) }

    /** Entra pelo convite mostrado: mesma chamada e mesmo tratamento de corrida de ocupação de lugar do
     * [OnlineFriendsViewModel.onJoinInvite]. */
    fun onAccept() {
        val invite = _uiState.value.invite ?: return
        if (_uiState.value.busy) return
        val acc = account.value ?: return
        _uiState.update { it.copy(busy = true, problem = null) }
        viewModelScope.launch {
            attempt { acc.call { api, guest -> api.acceptTableInvite(guest.token, invite.id) } }.fold(
                onSuccess = { table -> _uiState.update { it.copy(busy = false, invite = null, joinedTableId = table.id) } },
                onFailure = { e ->
                    val problem = e.problem().let { if (it == OnlineProblem.TABLE_FULL) OnlineProblem.SEAT_TAKEN else it }
                    _uiState.update { it.copy(busy = false) }
                    // Relê ANTES de publicar o aviso: o convite (agora inválido) some sozinho da tela.
                    refresh()
                    // Mesa inexistente: o convite já sumiu, não precisa de aviso (o banner já se escondeu sozinho).
                    _uiState.update { it.copy(problem = problem.takeUnless { it == OnlineProblem.TABLE_NOT_FOUND }) }
                },
            )
        }
    }

    fun onJoinedHandled() = _uiState.update { it.copy(joinedTableId = null) }
    fun onProblemShown() = _uiState.update { it.copy(problem = null) }
}
