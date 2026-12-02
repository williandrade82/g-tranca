package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.data.Settings
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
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
 * Aviso de convite de mesa fora da tela Amigos (docs/telas-app.md 3.21c, §18.9): fecha a lacuna de 02/12/2026
 * (`docs/plano-online.md`, etapa 4.1) — até então, um convite novo só avisava quem estivesse ESPECIFICAMENTE na
 * tela Amigos ([OnlineFriendsViewModelTest]); [OnlineInviteWatcherViewModel] observa o mesmo `friendsOverview` em
 * qualquer tela do online. Cada jogador simulado tem a SUA PRÓPRIA [FakeSettings] (dois aparelhos diferentes
 * falando com o mesmo [FakeLobby]), igual a [OnlineFriendsViewModelTest].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineInviteWatcherViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val lobby = FakeLobby()

    private suspend fun guestAccount(name: String): Pair<OnlineAccount, String> {
        val acc = OnlineAccount(lobby, FakeSettings(Settings(onlineServer = "servidor:8080"))) { name }
        val guest = acc.guest()
        return acc to guest.id
    }

    /** Conta por e-mail (id com o prefixo `E_`, [com.gtranca.online.contracts.AccountLimits.isAccountId]): só ela
     * faz o observador consultar o servidor de verdade (convidado nunca tem amigos/convites). */
    private suspend fun emailAccount(name: String, email: String): Pair<OnlineAccount, String> {
        val (acc, _) = guestAccount(name)
        val login = lobby.registerEmail(email, "segredo1", name, null)
        acc.signIn(login)
        return acc to login.id
    }

    private fun vm(acc: OnlineAccount) = OnlineInviteWatcherViewModel(acc)

    /** Monta uma mesa de Ana com um convite pendente para Beto (os dois com conta por e-mail). */
    private suspend fun anaInvitesBeto(): Triple<OnlineAccount, OnlineAccount, String> {
        val (ana, anaId) = emailAccount("Ana", "ana@example.com")
        val (beto, betoId) = emailAccount("Beto", "beto@example.com")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        val tableId = lobby.serverTable()
        lobby.join("tok-$anaId", tableId)
        lobby.inviteFriendToTable("tok-$anaId", tableId, 1, betoId)
        return Triple(ana, beto, tableId)
    }

    // §18.9/4.1: o convite aparece sem o jogador precisar estar na tela Amigos — só ligar o observador e consultar.
    @Test
    fun `convite novo aparece no banner mesmo fora da tela Amigos`() = runTest(dispatcher) {
        val (_, beto, tableId) = anaInvitesBeto()
        val vmBeto = vm(beto)
        vmBeto.setActive(true)
        runCurrent()
        val invite = vmBeto.uiState.value.invite!!
        invite.tableId shouldBe tableId
        vmBeto.viewModelScope.cancel()
    }

    // Desligado (fora de uma tela online elegível), o observador não consulta o servidor.
    @Test
    fun `pausado nao consulta o servidor`() = runTest(dispatcher) {
        val (_, beto, _) = anaInvitesBeto()
        val vmBeto = vm(beto)
        runCurrent()
        advanceTimeBy(10_000)
        runCurrent()
        vmBeto.uiState.value.invite shouldBe null
        vmBeto.setActive(true)
        runCurrent()
        vmBeto.uiState.value.invite shouldNotBe null
        vmBeto.viewModelScope.cancel()
    }

    // Convidado (sem conta por e-mail) nunca tem o banner, mesmo com um convite pendente no servidor.
    @Test
    fun `convidado sem conta por e-mail nunca mostra o aviso`() = runTest(dispatcher) {
        val (ana, anaId) = emailAccount("Ana", "ana@example.com")
        val (betoGuest, betoGuestId) = guestAccount("Beto")
        val tableId = lobby.serverTable()
        lobby.join("tok-$anaId", tableId)
        lobby.inviteFriendToTable("tok-$anaId", tableId, 1, betoGuestId)
        val vmBeto = vm(betoGuest)
        vmBeto.setActive(true)
        runCurrent()
        vmBeto.uiState.value.invite shouldBe null
        vmBeto.viewModelScope.cancel()
    }

    // Descartar sem aceitar (o aceite nunca é automático): o MESMO convite não reaparece sozinho no próximo poll.
    @Test
    fun `descartar nao reapresenta o mesmo convite`() = runTest(dispatcher) {
        val (_, beto, _) = anaInvitesBeto()
        val vmBeto = vm(beto)
        vmBeto.setActive(true)
        runCurrent()
        vmBeto.uiState.value.invite shouldNotBe null
        vmBeto.onDismiss()
        vmBeto.uiState.value.invite shouldBe null
        advanceTimeBy(3_001)
        runCurrent()
        vmBeto.uiState.value.invite shouldBe null // ainda lá no servidor, mas já visto: não volta sozinho
        vmBeto.viewModelScope.cancel()
    }

    // Entrar pelo banner ocupa o lugar e publica joinedTableId (quem o hospeda navega para a sala).
    @Test
    fun `aceitar pelo banner entra na mesa`() = runTest(dispatcher) {
        val (ana, anaId) = emailAccount("Ana", "ana@example.com")
        val (beto, betoId) = emailAccount("Beto", "beto@example.com")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        val tableId = lobby.serverTable()
        lobby.join("tok-$anaId", tableId)
        lobby.inviteFriendToTable("tok-$anaId", tableId, 1, betoId)
        val vmBeto = vm(beto)
        vmBeto.setActive(true)
        runCurrent()
        vmBeto.onAccept()
        runCurrent()
        vmBeto.uiState.value.joinedTableId shouldBe tableId
        vmBeto.uiState.value.invite shouldBe null
        lobby.tables("tok-$anaId").tables.first { it.id == tableId }.seats[1].guestId shouldBe betoId
        vmBeto.viewModelScope.cancel()
    }

    // §18.9/§18.2: se outro ocupou o lugar primeiro, "Esse lugar acabou de ser ocupado" e o banner some sozinho.
    @Test
    fun `convite perdido na corrida avisa e esconde o banner`() = runTest(dispatcher) {
        val (ana, anaId) = emailAccount("Ana", "ana@example.com")
        val (beto, betoId) = emailAccount("Beto", "beto@example.com")
        val (_, caioId) = emailAccount("Caio", "caio@example.com")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        val tableId = lobby.serverTable()
        lobby.join("tok-$anaId", tableId)
        lobby.inviteFriendToTable("tok-$anaId", tableId, 1, betoId)
        val vmBeto = vm(beto)
        vmBeto.setActive(true)
        runCurrent()
        vmBeto.uiState.value.invite shouldNotBe null // o lugar ainda está livre quando Beto vê o convite
        lobby.join("tok-$caioId", tableId, 1) // Caio ocupa o lugar bem antes de Beto confirmar: perde a corrida
        vmBeto.onAccept()
        runCurrent()
        vmBeto.uiState.value.problem shouldBe OnlineProblem.SEAT_TAKEN
        vmBeto.uiState.value.invite shouldBe null
        vmBeto.viewModelScope.cancel()
    }

    // Convite que some do servidor por outro motivo (ex.: mesa destruída) some sozinho da tela, sem erro feio.
    @Test
    fun `convite que some do servidor some sozinho sem erro`() = runTest(dispatcher) {
        val (ana, anaId) = emailAccount("Ana", "ana@example.com")
        val (beto, betoId) = emailAccount("Beto", "beto@example.com")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        val tableId = lobby.serverTable()
        lobby.join("tok-$anaId", tableId)
        lobby.inviteFriendToTable("tok-$anaId", tableId, 1, betoId)
        val vmBeto = vm(beto)
        vmBeto.setActive(true)
        runCurrent()
        vmBeto.uiState.value.invite shouldNotBe null
        lobby.tables.remove(tableId) // simula a mesa deixando de existir
        advanceTimeBy(3_001)
        runCurrent()
        vmBeto.uiState.value.invite shouldBe null
        vmBeto.uiState.value.problem shouldBe null
        vmBeto.viewModelScope.cancel()
    }
}
