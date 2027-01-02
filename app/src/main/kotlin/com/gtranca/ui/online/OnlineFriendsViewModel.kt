package com.gtranca.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.RecentPlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Estado da tela de Amigos (docs/telas-app.md 3.21a, §18.9). [overview] `null` enquanto a 1ª leitura não chegou;
 * depois disso, mesmo uma falha de rede mantém a última leitura boa na tela (nunca esvazia as listas por um erro
 * passageiro de uma consulta de atualização).
 */
data class OnlineFriendsUiState(
    val overview: FriendsOverview? = null,
    val codeInput: String = "",
    val adding: Boolean = false,
    /** Código inválido/próprio ou outra falha ao pedir amizade; some ao editar o campo de novo. */
    val addError: OnlineProblem? = null,
    /** Pedido, amigo ou convite com uma ação em andamento (id do pedido/conta/convite); desabilita os botões dele. */
    val busyId: String? = null,
    /** Amigo com a confirmação de "Remover" aberta (id da conta). */
    val confirmRemove: String? = null,
    /** Jogador com a confirmação de "Bloquear" aberta (§18.9). */
    val confirmBlock: BlockTarget? = null,
    /** "Jogou com você há pouco" (§18.9). */
    val recent: List<RecentPlayerView> = emptyList(),
    /** Código que veio de um link ou QR, à espera da confirmação do jogador. */
    val linkCode: String? = null,
    /** O que aconteceu com o último pedido enviado. */
    val added: FriendAdded? = null,
    /** Erro de rede/servidor numa ação (aceitar, recusar, remover, entrar no convite). */
    val problem: OnlineProblem? = null,
    /** Entrou numa mesa por um convite de amigo (§18.9): a tela abre a sala. */
    val joinedTableId: String? = null,
) {
    val loaded: Boolean get() = overview != null
}

data class BlockTarget(val accountId: String, val name: String)

enum class FriendAdded {
    /** Pedido pendente até o outro aceitar. */
    SENT,

    /** O outro já tinha pedido: viraram amigos na hora. */
    FRIENDS,

    /** Já eram amigos ou o pedido já estava pendente. */
    NOTHING_NEW,
}

/**
 * Amigos e presença (§18.9, docs/telas-app.md 3.21a). Só acessível com conta por e-mail (a tela nem abre para
 * convidado, docs/telas-app.md); consulta o servidor a cada [pollMs] (mesmo padrão de [OnlineRoomViewModel]: o
 * lobby não envia eventos, então pedidos, presença e convites de mesa só atualizam consultando de novo).
 */
class OnlineFriendsViewModel(
    private val account: OnlineAccount,
    private val pollMs: Long = 3_000,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineFriendsUiState())
    val uiState: StateFlow<OnlineFriendsUiState> = _uiState.asStateFlow()

    private val photoCache = OnlinePhotos(account)

    /** Fotos dos amigos (§18.9), por id da conta. */
    val photos: StateFlow<Map<String, ByteArray>> = photoCache.photos

    /** §18.14 denunciar quem jogou há pouco ou pediu amizade. */
    val report = PlayerReport(account, viewModelScope) {
        viewModelScope.launch {
            refresh()
            refreshRecent()
        }
    }

    private var poller: Job? = null

    init {
        poller = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(pollMs)
            }
        }
        viewModelScope.launch { refreshRecent() }
    }

    /** §18.9: muda pouco, então só é lida ao abrir e depois de uma ação. Falhar só deixa a lista como estava. */
    private suspend fun refreshRecent() {
        attempt { account.call { api, guest -> api.recentPlayers(guest.token) } }.onSuccess { view ->
            _uiState.update { it.copy(recent = view.players) }
            photoCache.refreshRecent(view.players)
        }
    }

    /** Uma consulta ao servidor agora. */
    suspend fun refresh() {
        attempt { account.call { api, guest -> api.friendsOverview(guest.token) } }.fold(
            onSuccess = { ov ->
                _uiState.update { it.copy(overview = ov, problem = null) }
                photoCache.refreshFriends(ov.friends)
            },
            onFailure = { e -> _uiState.update { it.copy(problem = e.problem()) } },
        )
    }

    fun onCodeChange(text: String) = _uiState.update { it.copy(codeInput = text, addError = null, added = null) }

    /** Pede amizade pelo código de 6 caracteres (§18.9); erro inline se o código não existir ou for o seu próprio
     * (o servidor recusa os dois casos com [com.gtranca.online.contracts.ErrorCode.REQUISICAO_INVALIDA]). */
    fun onAddFriend() {
        val code = _uiState.value.codeInput.trim()
        val s = _uiState.value
        if (code.isEmpty() || s.adding) return
        _uiState.update { it.copy(adding = true, addError = null, added = null) }
        viewModelScope.launch {
            val before = s.overview ?: attempt { account.call { api, guest -> api.friendsOverview(guest.token) } }.getOrNull()
            attempt { account.call { api, guest -> api.addFriendByCode(guest.token, code) } }.fold(
                onSuccess = {
                    _uiState.update { it.copy(adding = false, codeInput = "") }
                    refresh()
                    _uiState.update { it.copy(added = outcome(before, it.overview)) }
                    refreshRecent()
                },
                onFailure = { e -> _uiState.update { it.copy(adding = false, addError = e.problem()) } },
            )
        }
    }

    private fun outcome(before: FriendsOverview?, after: FriendsOverview?): FriendAdded = when {
        before == null || after == null -> FriendAdded.SENT
        after.friends.any { f -> before.friends.none { it.accountId == f.accountId } } -> FriendAdded.FRIENDS
        after.sent.any { r -> before.sent.none { it.id == r.id } } -> FriendAdded.SENT
        else -> FriendAdded.NOTHING_NEW
    }

    /** §18.9 link ou QR de amigo: nunca pede sozinho, só abre a confirmação. */
    fun onLink(code: String) = _uiState.update { it.copy(linkCode = code) }
    fun onLinkDismiss() = _uiState.update { it.copy(linkCode = null) }

    fun onLinkConfirm() {
        val code = _uiState.value.linkCode ?: return
        _uiState.update { it.copy(linkCode = null, codeInput = code) }
        onAddFriend()
    }

    fun onAddRecent(accountId: String) = act(accountId) { api, token -> api.addRecentPlayer(token, accountId) }

    fun onAskBlock(accountId: String, name: String) = _uiState.update { it.copy(confirmBlock = BlockTarget(accountId, name)) }
    fun onDismissBlock() = _uiState.update { it.copy(confirmBlock = null) }

    fun onConfirmBlock() {
        val target = _uiState.value.confirmBlock ?: return
        _uiState.update { it.copy(confirmBlock = null) }
        act(target.accountId) { api, token -> api.blockPlayer(token, target.accountId) }
    }

    fun onUnblock(accountId: String) = act(accountId) { api, token -> api.unblockPlayer(token, accountId) }
    fun onListedInRecent(listed: Boolean) = act("listed-in-recent") { api, token -> api.setListedInRecent(token, listed) }

    private fun act(id: String, block: suspend (LobbyApi, String) -> Unit) {
        if (_uiState.value.busyId != null) return
        _uiState.update { it.copy(busyId = id, problem = null) }
        viewModelScope.launch {
            attempt { account.call { api, guest -> block(api, guest.token) } }.fold(
                onSuccess = {
                    _uiState.update { it.copy(busyId = null) }
                    refresh()
                    refreshRecent()
                },
                onFailure = { e -> _uiState.update { it.copy(busyId = null, problem = e.problem()) } },
            )
        }
    }

    fun onAcceptRequest(requestId: String) = act(requestId) { api, token -> api.acceptFriendRequest(token, requestId) }
    fun onRejectRequest(requestId: String) = act(requestId) { api, token -> api.rejectFriendRequest(token, requestId) }

    fun onAskRemove(friendAccountId: String) = _uiState.update { it.copy(confirmRemove = friendAccountId) }
    fun onDismissRemove() = _uiState.update { it.copy(confirmRemove = null) }

    /** Remover (§18.9): ação unilateral, sem aviso ao outro lado. */
    fun onConfirmRemove() {
        val id = _uiState.value.confirmRemove ?: return
        _uiState.update { it.copy(confirmRemove = null) }
        act(id) { api, token -> api.removeFriend(token, id) }
    }

    /**
     * Entra num convite de mesa pendente (§18.9): mesma regra de corrida de ocupação de lugar do [OnlineHomeViewModel.onSeatTap]
     * (§18.2) — se outro já ocupou o lugar, mostra "Esse lugar acabou de ser ocupado" e relê a lista (o convite, agora
     * inválido, some sozinho). Convite cuja mesa não existe mais também some sozinho ao reconsultar.
     */
    fun onJoinInvite(inviteId: String) {
        if (_uiState.value.busyId != null) return
        _uiState.update { it.copy(busyId = inviteId, problem = null) }
        viewModelScope.launch {
            attempt { account.call { api, guest -> api.acceptTableInvite(guest.token, inviteId) } }.fold(
                onSuccess = { table -> _uiState.update { it.copy(busyId = null, joinedTableId = table.id) } },
                onFailure = { e ->
                    val problem = e.problem().let { if (it == OnlineProblem.TABLE_FULL) OnlineProblem.SEAT_TAKEN else it }
                    _uiState.update { it.copy(busyId = null) }
                    // Relê ANTES de publicar o aviso: o convite (agora inválido) some sozinho da lista, mas [refresh]
                    // também zera `problem` ao ter sucesso — publicar o aviso depois garante que ele sobreviva na tela.
                    refresh()
                    // Mesa inexistente: o convite já sumiu do servidor, não precisa de aviso (a lista já reflete isso).
                    _uiState.update { it.copy(problem = problem.takeUnless { it == OnlineProblem.TABLE_NOT_FOUND }) }
                },
            )
        }
    }

    fun onJoinedHandled() = _uiState.update { it.copy(joinedTableId = null) }

    fun onProblemShown() = _uiState.update { it.copy(problem = null) }

    override fun onCleared() {
        poller?.cancel()
    }
}
