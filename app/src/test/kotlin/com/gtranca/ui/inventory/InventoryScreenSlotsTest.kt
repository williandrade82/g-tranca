package com.gtranca.ui.inventory

import com.gtranca.engine.BoosterCatalog
import com.gtranca.ui.online.OnlineInventoryStatus
import com.gtranca.ui.online.OnlineInventoryUi
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * §17.2/§18.5 o armário único do Inventário (docs/telas-app.md 3.18): montagem pura dos nichos (locais sempre,
 * depois online só quando prontos), sem depender de Compose (`buildInventorySlots` sem `@Composable`).
 */
class InventoryScreenSlotsTest {
    private val coinName = "Moedas"

    private fun localUi(items: List<InventoryItem>, balance: Int? = 100) = InventoryUi(items = items, balance = balance)

    private fun onlineUi(items: List<InventoryItem>, balance: Int? = 50, status: OnlineInventoryStatus = OnlineInventoryStatus.READY, locked: Boolean = false) =
        OnlineInventoryUi(status = status, inventory = InventoryUi(items = items, balance = balance), locked = locked)

    private fun catalogItems(quantities: Map<String, Int>, selected: Set<String> = emptySet()) =
        BoosterCatalog.DEFAULT.map { InventoryItem(it, quantities[it.id] ?: 0, it.id in selected) }

    /** Só o booster [id] (sem o resto do catálogo) — para testes que não precisam da lista cheia. */
    private fun item(id: String, quantity: Int, selected: Boolean = false) =
        InventoryItem(BoosterCatalog.DEFAULT.first { it.id == id }, quantity, selected)

    @Test
    fun `§17_2 locais primeiro (mesmo com quantidade 0), depois a moeda local, depois os online e a moeda online`() {
        val local = localUi(catalogItems(mapOf("b1" to 3, "b2" to 0, "b3" to 7, "b4" to 0)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2, "b2" to 0, "b3" to 1, "b4" to 0)))

        val slots = buildInventorySlots(local, online, coinName, {}, {})

        slots.map { it.tag } shouldBe listOf(
            "local-b1", "local-b2", "local-b3", "local-b4", "local-coins",
            "online-b1", "online-b3", "online-coins",
        )
    }

    @Test
    fun `§17_2 booster online com quantidade 0 nao entra na lista, mas o local com quantidade 0 entra esmaecido`() {
        val local = localUi(listOf(item("b1", 0)))
        val online = onlineUi(listOf(item("b1", 0)))

        val slots = buildInventorySlots(local, online, coinName, {}, {})

        slots.map { it.tag } shouldBe listOf("local-b1", "local-coins", "online-coins")
        slots.first { it.tag == "local-b1" }.quantity shouldBe 0
    }

    @Test
    fun `§17_2 sem online disponivel so os nichos locais aparecem`() {
        val local = localUi(listOf(item("b1", 3)))

        val slots = buildInventorySlots(local, null, coinName, {}, {})

        slots.map { it.tag } shouldBe listOf("local-b1", "local-coins")
    }

    @Test
    fun `§17_2 online nao READY nao gera nichos online (so a tela decide passar onlineReady)`() {
        val local = localUi(listOf(item("b1", 3)))
        val loading = onlineUi(listOf(item("b1", 2)), status = OnlineInventoryStatus.LOADING)

        // A tela só passa um OnlineInventoryUi quando READY (InventoryScreen.onlineReady); simulando o caso
        // "não pronto" como a tela faria: nenhum nicho online é montado.
        val slots = buildInventorySlots(local, loading.takeIf { it.status == OnlineInventoryStatus.READY }, coinName, {}, {})

        slots.map { it.tag } shouldBe listOf("local-b1", "local-coins")
    }

    @Test
    fun `§17_2 selo do globo so cabe em booster online, nunca em moeda nem em booster local`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2)))

        val slots = buildInventorySlots(local, online, coinName, {}, {})
        val globe = slots.filter { it.source == InventorySource.ONLINE && !it.isCoin }

        globe.map { it.tag } shouldBe listOf("online-b1")
        slots.filterNot { it.tag == "online-b1" }.forEach { (it.source == InventorySource.ONLINE && !it.isCoin) shouldBe false }
    }

    @Test
    fun `§17_2 cada nicho chama o callback certo (local ou online) com o id do item`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2)))
        val localCalls = mutableListOf<String>()
        val onlineCalls = mutableListOf<String>()

        val slots = buildInventorySlots(local, online, coinName, { localCalls.add(it) }, { onlineCalls.add(it) })

        slots.first { it.tag == "local-b1" }.onToggle()
        slots.first { it.tag == "local-coins" }.onToggle()
        slots.first { it.tag == "online-b1" }.onToggle()
        slots.first { it.tag == "online-coins" }.onToggle()

        localCalls shouldBe listOf("b1", "coins")
        onlineCalls shouldBe listOf("b1", "coins")
    }

    @Test
    fun `§17_2 nichos online travados (marcacao em voo) vem desabilitados, boosters locais nunca travam`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2)), locked = true)

        val slots = buildInventorySlots(local, online, coinName, {}, {})

        slots.first { it.tag == "local-b1" }.enabled shouldBe true
        slots.first { it.tag == "online-b1" }.enabled shouldBe false
        // A moeda nunca trava, nem local nem online (não é marcável).
        slots.first { it.tag == "online-coins" }.enabled shouldBe true
    }
}
