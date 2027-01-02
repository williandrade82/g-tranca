package com.gtranca.ui.profile

import com.gtranca.data.OnlineCard
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.game.PlayerProfile
import com.gtranca.game.WriteQueue
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.PlayerLevelView
import com.gtranca.online.contracts.XpLevelView
import com.gtranca.online.contracts.TermsOfUse
import com.gtranca.ui.online.FakeEconomy
import com.gtranca.ui.online.FakeLobby
import com.gtranca.ui.online.FakeSettings
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.OnlineSession
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** §18.1 a conta online no Perfil e o nome único (docs/telas-app.md 3.6). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileOnlineTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val lobby = FakeLobby()
    private val economy = FakeEconomy(initialBalance = 700)
    private val settings = FakeSettings(Settings(profileId = PlayerProfile("Ana", color = 3).encode(), onlineTerms = TermsOfUse.VERSION))
    private val session = OnlineSession()
    private val account = OnlineAccount(lobby, settings, session) { "Ana" }
    private val scope = CoroutineScope(dispatcher)
    private val offline = OnlineException(OnlineErrorKind.NETWORK, null, null)

    private class Photos : PhotoStore {
        override val savedPath = "/p.jpg"
        override val draftPath = "/d.jpg"
        override suspend fun importDraft(uri: String) = true
        override suspend fun commitDraft() = true
        override suspend fun deleteSaved() = Unit
    }

    private fun TestScope.open(): ProfileViewModel {
        val online = ProfileOnline(settings, lobby, economy, account, scope) { "foto".takeIf { profile.hasPhoto } }
        return ProfileViewModel(settings, WriteQueue(scope), Photos(), online).also {
            it.refreshOnline()
            advanceUntilIdle()
        }
    }

    private val profile get() = PlayerProfile.decode(settings.state.value.profileId)
    private val guest get() = settings.state.value.onlineGuest
    private val ProfileViewModel.s get() = uiState.value
    private fun TestScope.save(vm: ProfileViewModel) = vm.onSave("Sem nome").also { advanceUntilIdle() }

    private suspend fun signIn(serverName: String = "Ana") {
        account.signIn(lobby.registerEmail("ana@example.com", "segredo1", serverName, null), "ana@example.com")
        lobby.calls.clear()
    }

    // ---------- conta online ----------

    @Test
    fun `sem conta, abrir o Perfil nao chama o servidor nem cria convidado`() = runTest(dispatcher) {
        open().s.online.status shouldBe ProfileOnlineStatus.NO_ACCOUNT
        guest shouldBe null
        lobby.calls shouldBe emptyList()
    }

    @Test
    fun `com conta mostra e guarda os dados, e sem internet mostra os ultimos lidos`() = runTest(dispatcher) {
        signIn()
        lobby.xpLevels[guest!!.id] = XpLevelView(stars = 2, progress = PlayerLevelView(3, 270, 20, 200)) // §18.11
        val card = open().s.online.card!!
        card shouldBe OnlineCard(guest!!.id, "ana@example.com", confirmed = false, google = false, password = true, 700, card.friendCode, 2, 3, 20, 200)
        card.friendCode!!.isNotEmpty() shouldBe true
        lobby.failAll = offline
        economy.failNext = offline
        open().s.online shouldBe ProfileOnlineState(ProfileOnlineStatus.ACCOUNT, card, offline = true)
    }

    @Test
    fun `carteira fora do ar nao esconde a conta e mantem o ultimo saldo`() = runTest(dispatcher) {
        signIn()
        open()
        economy.failNext = offline
        open().s.online.let { it.card!!.balance to it.offline } shouldBe (700L to false)
    }

    // §18.1 o aviso de fim de sessão é de Jogar online; no Perfil a própria tela diz
    @Test
    fun `sessao vencida aparece na tela, sem o aviso geral e sem trocar a identidade`() = runTest(dispatcher) {
        signIn()
        val before = guest
        lobby.forgotten += before!!.token
        open().s.online shouldBe ProfileOnlineState(ProfileOnlineStatus.ENDED)
        session.notice.value shouldBe false
        guest shouldBe before
    }

    // ---------- §18.1 um nome só ----------

    @Test
    fun `trocar o nome no Perfil troca o da conta`() = runTest(dispatcher) {
        signIn()
        val vm = open()
        vm.onName("Paula")
        save(vm)
        lobby.guests.getValue(guest!!.id).name shouldBe "Paula"
        guest!!.name shouldBe "Paula"
        lobby.calls.count { it == "setName" } shouldBe 1
        save(vm) // sem mudar nada: não gasta outra troca
        lobby.calls.count { it == "setName" } shouldBe 1
    }

    @Test
    fun `trocado sem internet, o nome segue ao abrir o Perfil de novo`() = runTest(dispatcher) {
        signIn()
        val vm = open()
        lobby.failAll = offline
        vm.onName("Paula")
        save(vm)
        profile.name shouldBe "Paula"
        guest!!.name shouldBe "Ana"
        lobby.failAll = null
        open().s.profile.name shouldBe "Paula"
        lobby.guests.getValue(guest!!.id).name shouldBe "Paula"
    }

    @Test
    fun `nome trocado em outro aparelho chega aqui, sem mexer no resto do perfil`() = runTest(dispatcher) {
        signIn()
        lobby.rename(guest!!.id, "Aninha")
        open().s.profile.name shouldBe "Aninha"
        profile shouldBe PlayerProfile("Aninha", color = 3)
        guest!!.name shouldBe "Aninha"
        lobby.calls shouldNotContain "setName"
    }

    @Test
    fun `nome chegando do servidor nao apaga o que o jogador esta digitando`() = runTest(dispatcher) {
        signIn()
        val vm = open()
        lobby.rename(guest!!.id, "Aninha")
        vm.onName("Pau")
        vm.refreshOnline()
        advanceUntilIdle()
        vm.s.profile.name shouldBe "Pau"
    }

    @Test
    fun `entrar numa conta traz o nome dela, menos o nome padrao do servidor`() = runTest(dispatcher) {
        signIn("Beatriz")
        profile shouldBe PlayerProfile("Beatriz", color = 3)
        // conta antiga do Google, que ficou "Jogador": vale o do Perfil, e ele vai para a conta
        account.signIn(lobby.loginGoogle("x@gmail.com", null, null, separate = false, name = null))
        guest!!.name shouldBe "Jogador"
        profile.name shouldBe "Beatriz"
        open()
        lobby.guests.getValue(guest!!.id).name shouldBe "Beatriz"
    }

    @Test
    fun `nome maior que o do Perfil e cortado aqui sem trocar o da conta`() = runTest(dispatcher) {
        signIn("Maria Aparecida da Silva") // o servidor aceita 24; o Perfil, 16
        profile.name shouldBe "Maria Aparecida"
        open()
        save(open())
        lobby.calls shouldNotContain "setName"
    }

    @Test
    fun `Sem nome nunca vira o nome da conta`() = runTest(dispatcher) {
        signIn()
        val vm = open()
        vm.onName("")
        save(vm)
        lobby.calls shouldNotContain "setName"
        profile.name shouldBe "Ana" // o da conta
    }

    @Test
    fun `convidado tambem troca de nome, e quem nunca entrou nao chama o servidor`() = runTest(dispatcher) {
        val vm = open()
        vm.onName("Paula")
        save(vm)
        lobby.calls shouldBe emptyList()
        val id = account.guest().id
        vm.onName("Bia")
        save(vm)
        lobby.guests.getValue(id).name shouldBe "Bia"
    }

    // ---------- foto ----------

    @Test
    fun `18_14 sem aceitar os termos, nome e foto novos nao vao ao servidor`() = runTest(dispatcher) {
        signIn()
        settings.setOnlineTerms(0)
        val vm = open()
        vm.onName("Ana Clara")
        save(vm)
        profile.name shouldBe "Ana Clara"
        lobby.calls.count { it == "setName" || it == "setPhoto" } shouldBe 0
        settings.setOnlineTerms(TermsOfUse.VERSION)
        open()
        guest!!.name shouldBe "Ana Clara"
    }

    @Test
    fun `trocar e remover a foto fazem o mesmo no servidor, e salvar sem mexer nao reenvia`() = runTest(dispatcher) {
        signIn()
        val vm = open()
        vm.onPhotoPicked("content://1")
        advanceUntilIdle()
        save(vm)
        lobby.photo(guest!!.token, "/api/lobby/guests/${guest!!.id}/photo") shouldBe "foto"
        save(vm)
        lobby.calls.count { it == "setPhoto" } shouldBe 1
        vm.onRemovePhoto()
        save(vm)
        lobby.calls.count { it == "setPhoto" } shouldBe 2
        lobby.photo(guest!!.token, "/api/lobby/guests/${guest!!.id}/photo") shouldBe null
    }
}
