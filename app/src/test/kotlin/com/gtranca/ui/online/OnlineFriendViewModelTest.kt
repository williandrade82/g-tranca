package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.data.Settings
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.TogetherView
import com.gtranca.online.contracts.XpLevelView
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Página do amigo (docs/telas-app.md 3.21f, §18.11). */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineFriendViewModelTest {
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

    private suspend fun friends(): Pair<OnlineAccount, String> {
        val (ana, anaId) = accountOf("Ana")
        val (_, betoId) = accountOf("Beto")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        return ana to betoId
    }

    @Test
    fun `18_11 mostra o amigo e os jogos entre os dois`() = runTest(dispatcher) {
        val (ana, betoId) = friends()
        lobby.xpLevels[betoId] = XpLevelView(90.0, 95.0, 3)
        lobby.togetherWith[betoId] = TogetherView(3, 2, 5, 6, 4)
        val vm = OnlineFriendViewModel(ana, betoId)
        runCurrent()
        val page = vm.uiState.value.page!!
        page.friend.name shouldBe "Beto"
        page.friend.stars shouldBe 3
        page.together shouldBe TogetherView(3, 2, 5, 6, 4)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `18_11 amizade desfeita fecha a pagina`() = runTest(dispatcher) {
        val (ana, betoId) = friends()
        val vm = OnlineFriendViewModel(ana, betoId)
        runCurrent()
        vm.uiState.value.gone shouldBe false
        ana.call { api, g -> api.removeFriend(g.token, betoId) }
        vm.refresh()
        vm.uiState.value.gone shouldBe true
        vm.viewModelScope.cancel()
    }

    // §18.9: bloquear pede confirmação, desfaz a amizade e fecha a página
    @Test
    fun `18_9 bloquear fecha a pagina`() = runTest(dispatcher) {
        val (ana, betoId) = friends()
        val vm = OnlineFriendViewModel(ana, betoId)
        runCurrent()
        vm.onAskBlock()
        vm.uiState.value.confirmBlock shouldBe true
        vm.onConfirmBlock()
        runCurrent()
        vm.uiState.value.gone shouldBe true
        ana.call { api, g -> api.friendsOverview(g.token) }.blocked.single().accountId shouldBe betoId
        vm.viewModelScope.cancel()
    }

    @Test
    fun `falha de rede mantem a ultima leitura boa`() = runTest(dispatcher) {
        val (ana, betoId) = friends()
        val vm = OnlineFriendViewModel(ana, betoId)
        runCurrent()
        lobby.failAll = OnlineException(OnlineErrorKind.NETWORK)
        vm.refresh()
        vm.uiState.value.problem shouldBe OnlineProblem.NETWORK
        vm.uiState.value.page!!.friend.name shouldBe "Beto"
        vm.uiState.value.gone shouldBe false
        vm.viewModelScope.cancel()
    }
}
