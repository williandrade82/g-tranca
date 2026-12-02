package com.gtranca.ui.online

import androidx.lifecycle.viewModelScope
import com.gtranca.data.Settings
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.ErrorCode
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

/**
 * Ranking entre amigos (docs/telas-app.md 3.21b, Fase 5 `docs/plano-xp.md`): nível do SERVIDOR, nunca o local.
 * Mesmo padrão de dois "aparelhos" de [OnlineFriendsViewModelTest] (uma [FakeSettings] por jogador simulado).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineRankingViewModelTest {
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

    private fun vm(acc: OnlineAccount) = OnlineRankingViewModel(acc)

    @Test
    fun `mostra o proprio nivel e o dos amigos, pelo nivel do servidor`() = runTest(dispatcher) {
        val (ana, anaId) = accountOf("Ana")
        val (beto, betoId) = accountOf("Beto")
        lobby.addFriendByCode("tok-$anaId", lobby.friendCode("tok-$betoId").code)
        lobby.acceptFriendRequest("tok-$betoId", lobby.friendsOverview("tok-$betoId").received.single().id)
        lobby.xpLevels[anaId] = XpLevelView(mediumLevel = 70.0, hardLevel = 60.0, stars = 2)
        lobby.xpLevels[betoId] = XpLevelView(mediumLevel = 90.0, hardLevel = 95.0, stars = 3)
        val vmAna = vm(ana)
        runCurrent()
        val state = vmAna.uiState.value
        state.ranking!!.me.accountId shouldBe anaId
        state.ranking!!.me.stars shouldBe 2
        state.ranking!!.friends.single().accountId shouldBe betoId
        state.ranking!!.friends.single().stars shouldBe 3
        vmAna.viewModelScope.cancel()
    }

    @Test
    fun `sem nenhuma decisao avaliada ainda, os niveis vem nulos (sem XP no servidor)`() = runTest(dispatcher) {
        val (ana, _) = accountOf("Ana")
        val vmAna = vm(ana)
        runCurrent()
        val me = vmAna.uiState.value.ranking!!.me
        me.mediumLevel shouldBe null
        me.hardLevel shouldBe null
        me.stars shouldBe null
        vmAna.viewModelScope.cancel()
    }

    @Test
    fun `falha de rede mantem a ultima leitura boa e publica o problema`() = runTest(dispatcher) {
        val (ana, anaId) = accountOf("Ana")
        lobby.xpLevels[anaId] = XpLevelView(mediumLevel = 50.0, hardLevel = 50.0, stars = 1)
        val vmAna = vm(ana)
        runCurrent()
        vmAna.uiState.value.ranking!!.me.stars shouldBe 1
        lobby.failNext = OnlineException(OnlineErrorKind.API, ErrorCode.REQUISICAO_INVALIDA, 400)
        vmAna.refresh()
        vmAna.uiState.value.ranking!!.me.stars shouldBe 1 // não apaga a leitura anterior
        vmAna.uiState.value.problem shouldBe OnlineProblem.INVALID_REQUEST
        vmAna.viewModelScope.cancel()
    }
}
