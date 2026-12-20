package com.gtranca.ui.online

import com.gtranca.data.Settings
import com.gtranca.engine.RuleSet
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.Punicao
import com.gtranca.online.contracts.TableMode
import com.gtranca.online.contracts.TempoDeJogada
import com.gtranca.ui.tables.RulesChoice
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** §18.2 (09/12/2026) "Criar mesa" (docs/telas-app.md 3.21d): o jogador escolhe as opções e cria a própria mesa. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineCreateTableViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val settings = FakeSettings(Settings(onlineServer = "servidor:8080"))
    private fun account(lobby: FakeLobby, repo: FakeSettings = settings) = OnlineAccount(lobby, repo) { "Ana" }
    private fun newVm(lobby: FakeLobby, repo: FakeSettings = settings) = OnlineCreateTableViewModel(account(lobby, repo), repo)

    @Test
    fun `comeca com os campos validos e preenchidos, prontos pra criar`() {
        val vm = newVm(FakeLobby())
        vm.uiState.value.canCreate shouldBe true
    }

    @Test
    fun `§14_3 rulesChoice mapeia para o RuleSet da casa certo, incluindo Super Tranca`() {
        OnlineCreateTableUiState(rulesChoice = RulesChoice.CLASSICA).rules shouldBe RuleSet.CLASSICA
        OnlineCreateTableUiState(rulesChoice = RulesChoice.PAULISTA).rules shouldBe RuleSet.PAULISTA
        OnlineCreateTableUiState(rulesChoice = RulesChoice.SUPER_TRANCA).rules shouldBe RuleSet.SUPER_TRANCA
    }

    @Test
    fun `criar manda as opcoes escolhidas e senta o jogador como anfitriao`() = runTest(dispatcher) {
        val lobby = FakeLobby()
        val vm = newVm(lobby)
        vm.onModeChange(TableMode.INDIVIDUAL)
        vm.onTargetChange("2000")
        vm.onRobotLevelChange(BotLevel.DIFICIL)
        vm.onBetChange(800)
        vm.onSkillBoostersChange(false)
        vm.onTempoChange(TempoDeJogada.UM_MINUTO)
        vm.onPunicaoChange(Punicao.SEM_PUNICAO)
        vm.onCreate()
        advanceUntilIdle()

        val id = vm.uiState.value.createdId!!
        val table = lobby.tables.getValue(id)
        table.rules.mode shouldBe TableMode.INDIVIDUAL
        table.rules.targetScore shouldBe 2000
        table.rules.bet shouldBe 800
        table.rules.skillBoostersAllowed shouldBe false
        table.rules.tempoDeJogada shouldBe TempoDeJogada.UM_MINUTO
        table.rules.punicao shouldBe Punicao.SEM_PUNICAO
        table.rules.robotLevel shouldBe BotLevel.DIFICIL
        table.seats[0].guestId shouldBe table.hostId
        vm.uiState.value.creating shouldBe false
    }

    @Test
    fun `pontuacao-alvo invalida nao cria e nao chama o servidor`() = runTest(dispatcher) {
        val lobby = FakeLobby()
        val vm = newVm(lobby)
        vm.onTargetChange("abc")
        vm.uiState.value.canCreate shouldBe false
        vm.onCreate()
        advanceUntilIdle()
        lobby.calls.contains("createTable") shouldBe false
    }

    @Test
    fun `pontuacao-alvo maior que o limite do servidor nao cria`() = runTest(dispatcher) {
        val lobby = FakeLobby()
        val vm = newVm(lobby)
        vm.onTargetChange("999999999")
        vm.uiState.value.targetTooLarge shouldBe true
        vm.uiState.value.canCreate shouldBe false
    }

    @Test
    fun `aposta fora da tabela do nivel atual e ignorada`() = runTest(dispatcher) {
        val vm = newVm(FakeLobby())
        val before = vm.uiState.value.bet
        vm.onBetChange(999_999)
        vm.uiState.value.bet shouldBe before
    }

    @Test
    fun `trocar o nivel dos robos mantem o mesmo indice da aposta`() = runTest(dispatcher) {
        val vm = newVm(FakeLobby())
        vm.onBetChange(200) // 3o valor do Facil (100, 150, 200)
        vm.onRobotLevelChange(BotLevel.MEDIO)
        vm.uiState.value.bet shouldBe 600 // 3o valor do Medio (250, 400, 600)
    }

    @Test
    fun `classica codifica em chaves vazias, convencao das mesas do servidor`() = runTest(dispatcher) {
        val lobby = FakeLobby()
        val vm = newVm(lobby)
        vm.onCreate()
        advanceUntilIdle()
        val id = vm.uiState.value.createdId!!
        lobby.tables.getValue(id).rules.rulesJson shouldBe "{}"
    }

    @Test
    fun `paulista codifica so os campos que diferem da classica, e decodifica de volta igual`() = runTest(dispatcher) {
        val lobby = FakeLobby()
        val vm = newVm(lobby)
        vm.onRulesChange(RulesChoice.PAULISTA)
        vm.onCreate()
        advanceUntilIdle()
        val id = vm.uiState.value.createdId!!
        val json = lobby.tables.getValue(id).rules.rulesJson
        Json.decodeFromString(RuleSet.serializer(), json) shouldBe RuleSet.PAULISTA
    }

    @Test
    fun `personalizada manda o perfil do jogador lido do perfil guardado`() = runTest(dispatcher) {
        val custom = RuleSet.CLASSICA.duplicate("minhas", "Minhas regras").copy(targetScore = 4000)
        val repo = FakeSettings(Settings(onlineServer = "servidor:8080", customRules = custom))
        val lobby = FakeLobby()
        val vm = newVm(lobby, repo)
        vm.reloadCustomRules(select = true)
        advanceUntilIdle()
        vm.uiState.value.rulesChoice shouldBe RulesChoice.CUSTOM
        vm.onCreate()
        advanceUntilIdle()
        val id = vm.uiState.value.createdId!!
        val json = lobby.tables.getValue(id).rules.rulesJson
        Json.decodeFromString(RuleSet.serializer(), json) shouldBe custom
    }

    @Test
    fun `reloadCustomRules sem select mantem a escolha atual`() = runTest(dispatcher) {
        val repo = FakeSettings(Settings(onlineServer = "servidor:8080", customRules = RuleSet.CLASSICA.duplicate("x", "X")))
        val vm = newVm(FakeLobby(), repo)
        vm.reloadCustomRules(select = false)
        advanceUntilIdle()
        vm.uiState.value.rulesChoice shouldBe RulesChoice.CLASSICA
    }

    @Test
    fun `falha do servidor avisa na tela e nao perde o que foi digitado`() = runTest(dispatcher) {
        val lobby = FakeLobby()
        val vm = newVm(lobby)
        vm.onTargetChange("2000")
        lobby.failNext = OnlineException(OnlineErrorKind.NETWORK)
        vm.onCreate()
        advanceUntilIdle()
        vm.uiState.value.problem shouldBe OnlineProblem.NETWORK
        vm.uiState.value.creating shouldBe false
        vm.uiState.value.createdId shouldBe null
        vm.uiState.value.targetText shouldBe "2000"
    }

    @Test
    fun `tentar de novo repete a mesma criacao`() = runTest(dispatcher) {
        val lobby = FakeLobby()
        val vm = newVm(lobby)
        lobby.failNext = OnlineException(OnlineErrorKind.NETWORK)
        vm.onCreate()
        advanceUntilIdle()
        vm.uiState.value.createdId shouldBe null
        vm.retry()
        advanceUntilIdle()
        vm.uiState.value.createdId shouldNotBe null
    }
}
