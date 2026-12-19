package com.gtranca.ui.online

import com.gtranca.data.Settings
import com.gtranca.engine.BoosterCatalog
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.ui.inventory.InventoryNotice
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * §17.2/§18.5 (06/12/2026) guia Online do Inventário (docs/telas-app.md 3.18): o armário e a marcação lidos e
 * gravados na CONTA (nunca no aparelho). O primeiro convidado que o [FakeLobby] cria para cada conta chama-se "g1".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnlineInventoryViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private val settings = FakeSettings(Settings(onlineServer = "servidor:8080"))
    private fun account() = OnlineAccount(FakeLobby(), settings) { "Ana" }

    private fun newVm(economy: FakeEconomy) = OnlineInventoryViewModel(account(), economy, BoosterCatalog.DEFAULT)

    private val guestId = "g1"

    @Test
    fun `le o saldo, o estoque e a marcacao atuais da conta`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        val vm = newVm(economy)
        advanceUntilIdle()
        vm.uiState.value.status shouldBe OnlineInventoryStatus.READY
        vm.uiState.value.inventory.items.size shouldBe BoosterCatalog.DEFAULT.size
        vm.uiState.value.inventory.selectedCount shouldBe 0
    }

    @Test
    fun `booster sem estoque nao marca e avisa que acabou`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        val vm = newVm(economy)
        advanceUntilIdle()
        vm.onItem("b1")
        vm.onToggle("b1")
        advanceUntilIdle()
        vm.uiState.value.inventory.notice shouldBe InventoryNotice.NO_STOCK
        vm.uiState.value.inventory.info shouldBe "b1"
        vm.uiState.value.inventory.selectedCount shouldBe 0
    }

    @Test
    fun `tocar no corpo so mostra a descricao - nao marca`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        economy.seedInventory(guestId, "b1", 5)
        val vm = newVm(economy)
        advanceUntilIdle()
        vm.onItem("b1")
        advanceUntilIdle()
        vm.uiState.value.inventory.info shouldBe "b1"
        vm.uiState.value.inventory.selectedCount shouldBe 0
    }

    @Test
    fun `falha ao abrir a guia mostra o erro com Tentar de novo`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        economy.failNext = OnlineException(OnlineErrorKind.NETWORK)
        val vm = newVm(economy)
        advanceUntilIdle()
        vm.uiState.value.status shouldBe OnlineInventoryStatus.ERROR
        vm.uiState.value.problem shouldBe OnlineProblem.NETWORK
        vm.retry()
        advanceUntilIdle()
        vm.uiState.value.status shouldBe OnlineInventoryStatus.READY
    }

    @Test
    fun `marcar com estoque trava os nichos, grava no servidor e sai do bloqueio`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        economy.seedInventory(guestId, "b1", 5)
        val vm = newVm(economy)
        advanceUntilIdle()
        vm.onToggle("b1")
        vm.uiState.value.locked shouldBe true
        vm.uiState.value.inventory.items.first { it.def.id == "b1" }.selected shouldBe true
        advanceUntilIdle()
        vm.uiState.value.locked shouldBe false
        vm.uiState.value.inventory.items.first { it.def.id == "b1" }.selected shouldBe true
        // A marcação persiste numa releitura (como o seletor online pré-preencheria, §18.3).
        vm.retry()
        advanceUntilIdle()
        vm.uiState.value.inventory.items.first { it.def.id == "b1" }.selected shouldBe true
    }

    @Test
    fun `desmarcar um booster ja marcado grava de volta no servidor`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        economy.seedInventory(guestId, "b1", 5)
        val vm = newVm(economy)
        advanceUntilIdle()
        vm.onToggle("b1")
        advanceUntilIdle()
        vm.uiState.value.inventory.items.first { it.def.id == "b1" }.selected shouldBe true
        vm.onToggle("b1")
        advanceUntilIdle()
        vm.uiState.value.inventory.items.first { it.def.id == "b1" }.selected shouldBe false
        vm.retry()
        advanceUntilIdle()
        vm.uiState.value.inventory.items.first { it.def.id == "b1" }.selected shouldBe false
    }

    @Test
    fun `falha ao gravar a marcacao desfaz a troca na tela e avisa, sem fechar a guia`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        economy.seedInventory(guestId, "b1", 5)
        val vm = newVm(economy)
        advanceUntilIdle()
        economy.failNext = OnlineException(OnlineErrorKind.MAINTENANCE)
        vm.onToggle("b1")
        vm.uiState.value.locked shouldBe true
        advanceUntilIdle()
        vm.uiState.value.locked shouldBe false
        vm.uiState.value.problem shouldBe OnlineProblem.MAINTENANCE
        vm.uiState.value.status shouldBe OnlineInventoryStatus.READY
        vm.uiState.value.inventory.items.first { it.def.id == "b1" }.selected shouldBe false
    }

    @Test
    fun `quarta marcacao e recusada com aviso, sem chamar o servidor`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        BoosterCatalog.DEFAULT.forEach { economy.seedInventory(guestId, it.id, 5) }
        val vm = newVm(economy)
        advanceUntilIdle()
        BoosterCatalog.DEFAULT.take(3).forEach {
            vm.onToggle(it.id)
            advanceUntilIdle()
        }
        vm.uiState.value.inventory.selectedCount shouldBe 3
        val attemptsBefore = economy.buyAttempts.size
        vm.onToggle(BoosterCatalog.DEFAULT[3].id)
        advanceUntilIdle()
        vm.uiState.value.inventory.notice shouldBe InventoryNotice.MAX_SELECTED
        vm.uiState.value.inventory.selectedCount shouldBe 3
        economy.buyAttempts.size shouldBe attemptsBefore
    }

    @Test
    fun `moedas mostram a descricao mas nao se marcam`() = runTest(dispatcher) {
        val economy = FakeEconomy()
        val vm = newVm(economy)
        advanceUntilIdle()
        vm.onItem("coins")
        advanceUntilIdle()
        vm.uiState.value.inventory.info shouldBe "coins"
        vm.uiState.value.inventory.selectedCount shouldBe 0
        vm.uiState.value.inventory.notice shouldBe null
    }
}
