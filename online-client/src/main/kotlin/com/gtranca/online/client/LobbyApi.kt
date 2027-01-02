package com.gtranca.online.client

import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.ConductView
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.FriendCodeView
import com.gtranca.online.contracts.FriendPageView
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.MatchHistoryView
import com.gtranca.online.contracts.MissionsView
import com.gtranca.online.contracts.NoticeSettings
import com.gtranca.online.contracts.RecentPlayersView
import com.gtranca.online.contracts.ReportPlayerRequest
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableListView
import com.gtranca.online.contracts.TableView
import com.gtranca.online.contracts.XpLevelView
import com.gtranca.online.contracts.XpRankingView

/**
 * Operações do lobby (mesas, §18.2). Todas lançam [OnlineException]. Existe como interface para as telas e os
 * ViewModels serem testados com um servidor falso em memória.
 */
interface LobbyApi {
    /** Identidade provisória de convidado (quem entra numa conta deixa de usá-la). O token só aparece nesta resposta. */
    suspend fun createGuest(name: String): GuestIdentity

    /**
     * §18.1 / plano 2.6: entra com o Google. [idToken] vem do Credential Manager; [guestToken] é o do convidado deste
     * aparelho (a carteira dele passa para a conta se ela ainda não tem, §18.5). O token devolvido substitui o do convidado.
     * Já existe uma conta com o mesmo e-mail que o servidor não une sozinho = `EMAIL_JA_CADASTRADO`: repita com a
     * [password] dela (une as duas) ou com [separate] (cria outra conta). [name] = nome do Perfil, para a conta nova.
     */
    suspend fun loginGoogle(idToken: String, guestToken: String?, password: String? = null, separate: Boolean = false, name: String? = null): AccountLogin =
        throw UnsupportedOperationException("loginGoogle")

    /** §18.1 "Nome": troca o nome do jogador no servidor (conta ou convidado) e devolve como ele ficou. */
    suspend fun setName(token: String, name: String): String = throw UnsupportedOperationException("setName")

    /**
     * §18.1 (mudanca de 02/11/2026): cria a conta com e-mail e senha. [name] e opcional (o nome do Perfil do
     * aparelho, se houver); [guestToken] como em [loginGoogle], a carteira do convidado deste aparelho passa para a
     * conta nova (§18.5).
     */
    suspend fun registerEmail(email: String, password: String, name: String?, guestToken: String?): AccountLogin =
        throw UnsupportedOperationException("registerEmail")

    /** §18.1: entra com e-mail e senha ja cadastrados. [guestToken] como em [registerEmail]. */
    suspend fun loginEmail(email: String, password: String, guestToken: String?): AccountLogin =
        throw UnsupportedOperationException("loginEmail")

    /** §18.1: o e-mail da conta aberta e se ele ja foi confirmado. */
    suspend fun emailAccount(token: String): EmailAccountView = throw UnsupportedOperationException("emailAccount")

    /** §18.1 "Esqueci a senha": pede o codigo por e-mail. Da certo mesmo se o e-mail nao tiver conta (o servidor nao conta). */
    suspend fun requestPasswordCode(email: String): Unit = throw UnsupportedOperationException("requestPasswordCode")

    /** §18.1: senha nova com o codigo recebido. Encerra todas as sessoes; depois e preciso [loginEmail]. */
    suspend fun resetPassword(email: String, code: String, newPassword: String): Unit =
        throw UnsupportedOperationException("resetPassword")

    /** §18.1: pede o codigo que confirma o e-mail da conta aberta. */
    suspend fun requestEmailConfirmation(token: String): Unit = throw UnsupportedOperationException("requestEmailConfirmation")

    suspend fun confirmEmail(token: String, code: String): EmailAccountView = throw UnsupportedOperationException("confirmEmail")

    /** §18.1 "Trocar a senha": este aparelho continua na conta; os outros saem. */
    suspend fun changePassword(token: String, currentPassword: String, newPassword: String): Unit =
        throw UnsupportedOperationException("changePassword")

    /**
     * §18.1 "Excluir a conta": na hora e sem volta. A [password] da conta ou o [idToken] do Google ligado a ela; sem nenhum dos
     * dois o servidor recusa. Depois disso o [token] não vale mais.
     */
    suspend fun deleteAccount(token: String, password: String? = null, idToken: String? = null): Unit =
        throw UnsupportedOperationException("deleteAccount")

    /** §18.1 "Sair da conta": encerra no servidor só a sessão deste aparelho ([token]). */
    suspend fun endSession(token: String): Unit = throw UnsupportedOperationException("endSession")

    suspend fun createTable(token: String, rules: TableRules): TableView

    /** §18.2: todas as mesas do servidor e os jogadores online. */
    suspend fun tables(token: String): TableListView

    /** Trocar para um lugar livre antes do jogo (§18.2). */
    suspend fun move(token: String, tableId: String, seat: Int): TableView

    /** Envia (ou tira, com `null`) a foto do próprio jogador (§18.2). */
    suspend fun setPhoto(token: String, photoBase64: String?)

    /** A foto de outro jogador pelo caminho do lugar ([com.gtranca.online.contracts.SeatView.photoUrl]); `null` = sem foto. */
    suspend fun photo(token: String, photoUrl: String): String?

    /** Anfitrião: sorteia robôs nos lugares livres antes do jogo (telas-app 3.23). */
    suspend fun fillRobots(token: String, tableId: String): TableView = throw UnsupportedOperationException("fillRobots")

    /** Anfitrião: troca dois lugares antes do jogo (telas-app 3.23). */
    suspend fun swapSeats(token: String, tableId: String, from: Int, to: Int): TableView = throw UnsupportedOperationException("swapSeats")

    /**
     * Anfitrião: coloca um robô ESPECÍFICO, ainda não sentado, num lugar VAGO (telas-app 3.23, pedido 20/12/2026) —
     * ao contrário do sorteio cego de [fillRobots], o anfitrião escolhe o personagem.
     */
    suspend fun placeRobot(token: String, tableId: String, seat: Int, profile: BotProfile): TableView =
        throw UnsupportedOperationException("placeRobot")

    /** Entregar a mesa (§18.2). */
    suspend fun passHost(token: String, tableId: String, seat: Int): TableView

    suspend fun table(token: String, tableId: String): TableView

    /** [seat] `null` = primeiro lugar vago. Idempotente para quem já está na mesa. */
    suspend fun join(token: String, tableId: String, seat: Int? = null): TableView

    suspend fun leave(token: String, tableId: String): TableView

    /** Anfitrião: lugar vago vira robô. */
    suspend fun seatRobot(token: String, tableId: String, seat: Int): TableView

    /** Anfitrião: remove um humano (o lugar fica vago). */
    suspend fun removeHuman(token: String, tableId: String, seat: Int): TableView

    /** Anfitrião: inicia (todos os lugares preenchidos). */
    suspend fun start(token: String, tableId: String): TableView

    /** Anfitrião: encerra a mesa (com jogo em andamento conta como abandono dele, §18.4). */
    suspend fun close(token: String, tableId: String): TableView

    // ---------------------------------------------------------------------------------------------- amigos (§18.9)

    /** O código de amigo da própria conta (telas-app 6f, Perfil). */
    suspend fun friendCode(token: String): FriendCodeView = throw UnsupportedOperationException("friendCode")

    /** Tudo que a tela de Amigos mostra: pedidos recebidos/enviados, amigos (com presença) e convites de mesa. */
    suspend fun friendsOverview(token: String): FriendsOverview = throw UnsupportedOperationException("friendsOverview")

    /** Pede amizade pelo código de outra conta. */
    suspend fun addFriendByCode(token: String, code: String): Unit = throw UnsupportedOperationException("addFriendByCode")

    /** Pede amizade a quem está em [recentPlayers], sem o código. */
    suspend fun addRecentPlayer(token: String, accountId: String): Unit = throw UnsupportedOperationException("addRecentPlayer")

    /** "Jogou com você há pouco": só quem pode aparecer para esta conta. */
    suspend fun recentPlayers(token: String): RecentPlayersView = throw UnsupportedOperationException("recentPlayers")

    /** Bloqueia o jogador (sem aviso a ele): desfaz a amizade, os pedidos e os convites entre os dois. */
    suspend fun blockPlayer(token: String, accountId: String): Unit = throw UnsupportedOperationException("blockPlayer")

    suspend fun unblockPlayer(token: String, accountId: String): Unit = throw UnsupportedOperationException("unblockPlayer")

    /** §18.14: denuncia um jogador encontrado no jogo. Repetir não cria outra denúncia. */
    suspend fun reportPlayer(token: String, request: ReportPlayerRequest): Unit = throw UnsupportedOperationException("reportPlayer")

    /** §18.14: o jogador aceitou os termos de uso; volta o que a equipe apagou dele. */
    suspend fun acceptTerms(token: String, version: Int): ConductView = throw UnsupportedOperationException("acceptTerms")

    /** Aparecer ou não em "Jogou com você há pouco" dos outros. */
    suspend fun setListedInRecent(token: String, listed: Boolean): Unit = throw UnsupportedOperationException("setListedInRecent")

    /** Aceita um pedido de amizade recebido. */
    suspend fun acceptFriendRequest(token: String, requestId: String): Unit = throw UnsupportedOperationException("acceptFriendRequest")

    /** Recusa um pedido de amizade recebido (sem aviso a quem enviou). */
    suspend fun rejectFriendRequest(token: String, requestId: String): Unit = throw UnsupportedOperationException("rejectFriendRequest")

    /** Remove um amigo (ação unilateral, sem aviso ao outro lado). */
    suspend fun removeFriend(token: String, friendAccountId: String): Unit = throw UnsupportedOperationException("removeFriend")

    /** Convida a conta [toAccountId] (precisa ser amiga) para o lugar [seat] da mesa [tableId], que precisa estar livre. */
    suspend fun inviteFriendToTable(token: String, tableId: String, seat: Int, toAccountId: String): TableView =
        throw UnsupportedOperationException("inviteFriendToTable")

    /** Aceita um convite de mesa pendente, entrando pela mesma regra de corrida de [join] (§18.2). */
    suspend fun acceptTableInvite(token: String, inviteId: String): TableView = throw UnsupportedOperationException("acceptTableInvite")

    // ---------------------------------------------------------------------------------------------- XP online (Fase 5, docs/plano-xp.md)

    /**
     * Nível de desempenho da PRÓPRIA conta no SERVIDOR (só Jogos online, verificados) - nunca soma com o nível
     * local do aparelho (`:data`, `XpRepository`). Exige conta por e-mail (mesma restrição de amigos).
     */
    suspend fun xpLevel(token: String): XpLevelView = throw UnsupportedOperationException("xpLevel")

    /** Ranking entre amigos (telas-app 3.21a Amigos), pelo nível do SERVIDOR (nunca o local). */
    suspend fun xpRanking(token: String): XpRankingView = throw UnsupportedOperationException("xpRanking")

    /** §18.11: a página de um amigo; quem não é mais amigo recebe SEM_PERMISSAO. */
    suspend fun friendPage(token: String, friendAccountId: String): FriendPageView = throw UnsupportedOperationException("friendPage")

    /** §18.13: este aparelho passa a receber os avisos da conta; devolve o que ela escolheu receber. */
    suspend fun registerDevice(token: String, device: String): NoticeSettings = throw UnsupportedOperationException("registerDevice")
    suspend fun removeDevice(token: String, device: String): Unit = throw UnsupportedOperationException("removeDevice")
    suspend fun setNoticeSettings(token: String, settings: NoticeSettings): NoticeSettings = throw UnsupportedOperationException("setNoticeSettings")

    /** §18.12: as missões da própria conta, com o progresso apurado pelo servidor. */
    suspend fun missions(token: String): MissionsView = throw UnsupportedOperationException("missions")

    /** §18.12 "Receber": credita a recompensa na carteira online. Repetir não paga de novo. */
    suspend fun claimMission(token: String, id: String, period: String): MissionsView = throw UnsupportedOperationException("claimMission")

    /** §18.10: jogos online da própria conta, do mais recente para o mais antigo; [cursor] = o `next` da página anterior. */
    suspend fun matchHistory(token: String, cursor: String? = null): MatchHistoryView =
        throw UnsupportedOperationException("matchHistory")
}
