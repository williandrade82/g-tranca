package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.data.Settings
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Amigos e presença (docs/telas-app.md 3.21a, §18.9): pedidos, amigos e convites de mesa. Cada jogador simulado tem
 * a SUA PRÓPRIA [FakeSettings] (como dois aparelhos diferentes falando com o mesmo [FakeLobby]) — reaproveitar a
 * mesma [FakeSettings] para dois nomes reaproveitaria o MESMO convidado guardado (ver [OnlineAccount.guest]), o
 * mesmo motivo pelo qual o resto da suíte usa [FakeLobby.otherJoins] para simular um segundo aparelho.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineFriendsViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val lobby = FakeLobby()

    private suspend fun accountOf(name: String): Pair<OnlineAccount, String> {
        val acc = OnlineAccount(lobby, FakeSettings(Settings(onlineServer = "servidor:8080"))) { name }
        val guest = acc.guest()
        return acc to guest.id
    }

    private fun vm(acc: OnlineAccount) = OnlineFriendsViewModel(acc)

    // §18.9: pedido pelo código, aceito pelo destinatário, aparece como amigo nos dois lados
    @Test
    fun `pede amizade pelo codigo e o destinatario aceita`() = runTest(dispatcher) {
        val (ana, anaId) = accountOf("Ana")
        val (beto, betoId) = accountOf("Beto")
        val codeBeto = lobby.friendCode("tok-$betoId").code
        val vmAna = vm(ana)
        runCurrent()
        vmAna.onCodeChange(codeBeto)
        vmAna.onAddFriend()
        runCurrent()
        vmAna.uiState.value.overview!!.sent.single().accountId shouldBe betoId
        vmAna.uiState.value.codeInput shouldBe ""
        val vmBeto = vm(beto)
        runCurrent()
        val req = vmBeto.uiState.value.overview!!.received.single()
        req.accountId shouldBe anaId
        vmBeto.onAcceptRequest(req.id)
        runCurrent()
        vmBeto.uiState.value.overview!!.friends.single().accountId shouldBe anaId
        advanceTimeBy(3_001)
        runCurrent()
        vmAna.uiState.value.overview!!.friends.single().accountId shouldBe betoId
        vmAna.viewModelScope.cancel()
        vmBeto.viewModelScope.cancel()
    }

    // §18.9: código inválido ou o próprio código mostra erro inline, sem travar o campo
    @Test
    fun `codigo invalido ou proprio mostra erro`() = runTest(dispatcher) {
        val (ana, anaId) = accountOf("Ana")
        val vmAna = vm(ana)
        runCurrent()
        vmAna.onCodeChange("ZZZZZZ")
        vmAna.onAddFriend()
        runCurrent()
        vmAna.uiState.value.addError shouldBe OnlineProblem.INVALID_REQUEST
        val ownCode = lobby.friendCode("tok-$anaId").code
        vmAna.onCodeChange(ownCode)
        vmAna.uiState.value.addError shouldBe null // digitar de novo limpa o erro anterior
        vmAna.onAddFriend()
        runCurrent()
        vmAna.uiState.value.addError shouldBe OnlineProblem.INVALID_REQUEST
        vmAna.viewModelScope.cancel()
    }

    // §18.9: recusar apaga o pedido sem avisar quem enviou
    @Test
    fun `recusar apaga o pedido`() = runTest(dispatcher) {
        val (_, anaId) = accountOf("Ana")
        val (beto, betoId) = accountOf("Beto")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        val vmBeto = vm(beto)
        runCurrent()
        val req = vmBeto.uiState.value.overview!!.received.single()
        vmBeto.onRejectRequest(req.id)
        runCurrent()
        vmBeto.uiState.value.overview!!.received shouldBe emptyList()
        vmBeto.uiState.value.overview!!.friends shouldBe emptyList()
        vmBeto.viewModelScope.cancel()
    }

    // §18.9: remover tira a amizade dos dois lados no servidor, sem exigir confirmação do outro (ação unilateral)
    @Test
    fun `remover amigo pede confirmacao na tela e tira a amizade`() = runTest(dispatcher) {
        val (ana, anaId) = accountOf("Ana")
        val (beto, betoId) = accountOf("Beto")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        val vmAna = vm(ana)
        runCurrent()
        vmAna.uiState.value.overview!!.friends.single().accountId shouldBe betoId
        vmAna.onAskRemove(betoId)
        vmAna.uiState.value.confirmRemove shouldBe betoId
        vmAna.onConfirmRemove()
        runCurrent()
        vmAna.uiState.value.overview!!.friends shouldBe emptyList()
        vmAna.uiState.value.confirmRemove shouldBe null
        val vmBeto = vm(beto)
        runCurrent()
        vmBeto.uiState.value.overview!!.friends shouldBe emptyList()
        vmAna.viewModelScope.cancel()
        vmBeto.viewModelScope.cancel()
    }

    // §18.9/§18.2: entra num convite de mesa pelo mesmo caminho de ocupação de lugar do join()
    @Test
    fun `entra num convite de mesa pendente`() = runTest(dispatcher) {
        val (ana, anaId) = accountOf("Ana")
        val (beto, betoId) = accountOf("Beto")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        val tableId = lobby.serverTable()
        lobby.join("tok-$anaId", tableId)
        lobby.inviteFriendToTable("tok-$anaId", tableId, 1, betoId)
        val vmBeto = vm(beto)
        runCurrent()
        val invite = vmBeto.uiState.value.overview!!.invites.single()
        invite.tableId shouldBe tableId
        invite.seat shouldBe 1
        invite.fromAccountId shouldBe anaId
        vmBeto.onJoinInvite(invite.id)
        runCurrent()
        vmBeto.uiState.value.joinedTableId shouldBe tableId
        lobby.tables("tok-$anaId").tables.first { it.id == tableId }.seats[1].guestId shouldBe betoId
        vmBeto.viewModelScope.cancel()
    }

    // §18.9: se outro ocupou o lugar primeiro, "Esse lugar acabou de ser ocupado" e o convite some ao reconsultar
    @Test
    fun `convite perdido na corrida avisa e some da lista`() = runTest(dispatcher) {
        val (ana, anaId) = accountOf("Ana")
        val (beto, betoId) = accountOf("Beto")
        val (_, caioId) = accountOf("Caio")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        val tableId = lobby.serverTable()
        lobby.join("tok-$anaId", tableId)
        lobby.inviteFriendToTable("tok-$anaId", tableId, 1, betoId)
        val vmBeto = vm(beto)
        runCurrent()
        val invite = vmBeto.uiState.value.overview!!.invites.single() // o lugar ainda está livre quando Beto vê o convite
        lobby.join("tok-$caioId", tableId, 1) // Caio ocupa o lugar bem antes de Beto confirmar: perde a corrida
        vmBeto.onJoinInvite(invite.id)
        runCurrent()
        vmBeto.uiState.value.problem shouldBe OnlineProblem.SEAT_TAKEN
        vmBeto.uiState.value.overview!!.invites shouldBe emptyList()
        vmBeto.viewModelScope.cancel()
    }
}
