package com.gtranca.ui.inventory

import com.gtranca.engine.BoosterCatalog
import com.gtranca.ui.online.OnlineInventoryStatus
import com.gtranca.ui.online.OnlineInventoryUi
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * §17.2/§18.5 o armário único do Inventário (docs/telas-app.md 3.18, 06/12/2026): montagem pura dos nichos — moeda
 * local, boosters locais, moeda online (quando pronta) e boosters online — sem depender de Compose
 * (`buildInventorySlots` sem `@Composable`).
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

    private fun slots(
        local: InventoryUi,
        online: OnlineInventoryUi?,
        onLocalView: (String) -> Unit = {},
        onLocalCheck: (String) -> Unit = {},
        onOnlineView: (String) -> Unit = {},
        onOnlineCheck: (String) -> Unit = {},
        viewedSource: InventorySource? = null,
        viewedId: String? = null,
        includeLocal: Boolean = true,
    ) = buildInventorySlots(local, online, coinName, onLocalView, onLocalCheck, onOnlineView, onOnlineCheck, viewedSource, viewedId, includeLocal)

    @Test
    fun `§17_2 moeda local, depois boosters locais (mesmo com quantidade 0), depois moeda online e boosters online (idem)`() {
        val local = localUi(catalogItems(mapOf("b1" to 3, "b2" to 0, "b3" to 7, "b4" to 0)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2, "b2" to 0, "b3" to 1, "b4" to 0)))

        val result = slots(local, online)

        // 07/12/2026: coin + 4 boosters locais = 5 nichos; falta 1 pra completar as 2 primeiras linhas (6), que vem
        // como nicho vazio antes do grupo online começar na 3ª linha (docs/telas-app.md 3.18). 08/12/2026: o grupo
        // online também lista os 4 boosters do catálogo mesmo com quantidade 0 (b2/b4), igual ao local.
        result.map { it.tag } shouldBe listOf(
            "local-coins", "local-b1", "local-b2", "local-b3", "local-b4", "local-blank-5",
            "online-coins", "online-b1", "online-b2", "online-b3", "online-b4",
        )
        result.first { it.tag == "local-blank-5" }.blank shouldBe true
    }

    // docs/telas-app.md 3.18 (08/12/2026, reportado pelo usuário): sem a Loja separada, um booster online que some
    // do armário ao zerar ficava sem nenhuma rota pra comprar mais dele — agora entra esmaecido, igual ao local.
    @Test
    fun `§17_2 booster online com quantidade 0 continua na lista esmaecido, igual ao local`() {
        val local = localUi(listOf(item("b1", 0)))
        val online = onlineUi(listOf(item("b1", 0)))

        val result = slots(local, online)

        result.map { it.tag } shouldBe listOf(
            "local-coins", "local-b1", "local-blank-2", "local-blank-3", "local-blank-4", "local-blank-5",
            "online-coins", "online-b1",
        )
        result.first { it.tag == "local-b1" }.quantity shouldBe 0
        result.first { it.tag == "online-b1" }.quantity shouldBe 0
    }

    @Test
    fun `§17_2 grupo online sempre comeca na 3a linha (indice 6), mesmo com poucos nichos locais`() {
        val local = localUi(emptyList(), balance = null)
        val online = onlineUi(listOf(item("b1", 1)))

        val result = slots(local, online)

        result.map { it.tag } shouldBe listOf(
            "local-blank-0", "local-blank-1", "local-blank-2", "local-blank-3", "local-blank-4", "local-blank-5",
            "online-coins", "online-b1",
        )
        result.filter { it.blank }.forEach {
            it.onCheck shouldBe null
            it.checkEnabled shouldBe false
        }
    }

    @Test
    fun `§17_2 sem online disponivel, nenhum nicho vazio de enchimento entra na lista`() {
        val local = localUi(listOf(item("b1", 3)))

        val result = slots(local, null)

        result.none { it.blank } shouldBe true
    }

    @Test
    fun `§17_2 sem online disponivel so os nichos locais aparecem`() {
        val local = localUi(listOf(item("b1", 3)))

        val result = slots(local, null)

        result.map { it.tag } shouldBe listOf("local-coins", "local-b1")
    }

    @Test
    fun `§17_2 online nao READY nao gera nichos online (so a tela decide passar onlineReady)`() {
        val local = localUi(listOf(item("b1", 3)))
        val loading = onlineUi(listOf(item("b1", 2)), status = OnlineInventoryStatus.LOADING)

        // A tela só passa um OnlineInventoryUi quando READY (InventoryScreen.onlineReady); simulando o caso
        // "não pronto" como a tela faria: nenhum nicho online é montado.
        val result = slots(local, loading.takeIf { it.status == OnlineInventoryStatus.READY })

        result.map { it.tag } shouldBe listOf("local-coins", "local-b1")
    }

    @Test
    fun `§17_2 selo do globo so cabe em booster online, nunca em moeda nem em booster local`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2)))

        val result = slots(local, online)
        val globe = result.filter { it.source == InventorySource.ONLINE && !it.isCoin }

        // 08/12/2026: os 4 boosters do catálogo entram online (b2/b3/b4 esmaecidos, quantidade 0) — o que importa
        // aqui é que NENHUM nicho local ou de moeda tem a fonte ONLINE (globo é exclusividade do booster online).
        val boosterTags = setOf("online-b1", "online-b2", "online-b3", "online-b4")
        globe.map { it.tag } shouldBe listOf("online-b1", "online-b2", "online-b3", "online-b4")
        result.filterNot { it.tag in boosterTags }.forEach { (it.source == InventorySource.ONLINE && !it.isCoin) shouldBe false }
    }

    @Test
    fun `§17_2 moeda nunca tem checkbox (onCheck nulo) - boosters sempre tem`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2)))

        val result = slots(local, online)

        result.first { it.tag == "local-coins" }.onCheck shouldBe null
        result.first { it.tag == "online-coins" }.onCheck shouldBe null
        (result.first { it.tag == "local-b1" }.onCheck != null) shouldBe true
        (result.first { it.tag == "online-b1" }.onCheck != null) shouldBe true
    }

    @Test
    fun `§17_2 tocar o corpo chama onView e tocar o checkbox chama onCheck - cada um com o id certo`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2)))
        val localViews = mutableListOf<String>()
        val localChecks = mutableListOf<String>()
        val onlineViews = mutableListOf<String>()
        val onlineChecks = mutableListOf<String>()

        val result = slots(
            local, online,
            onLocalView = { localViews.add(it) }, onLocalCheck = { localChecks.add(it) },
            onOnlineView = { onlineViews.add(it) }, onOnlineCheck = { onlineChecks.add(it) },
        )

        result.first { it.tag == "local-b1" }.let { it.onView(); it.onCheck?.invoke() }
        result.first { it.tag == "local-coins" }.onView()
        result.first { it.tag == "online-b1" }.let { it.onView(); it.onCheck?.invoke() }
        result.first { it.tag == "online-coins" }.onView()

        localViews shouldBe listOf("b1", "coins")
        localChecks shouldBe listOf("b1")
        onlineViews shouldBe listOf("b1", "coins")
        onlineChecks shouldBe listOf("b1")
    }

    @Test
    fun `§17_2 checkbox online travado (marcacao em voo) vem desabilitado, boosters locais com estoque nunca travam`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))
        val online = onlineUi(catalogItems(mapOf("b1" to 2)), locked = true)

        val result = slots(local, online)

        result.first { it.tag == "local-b1" }.checkEnabled shouldBe true
        result.first { it.tag == "online-b1" }.checkEnabled shouldBe false
    }

    @Test
    fun `§17_2 booster local sem estoque vem com o checkbox desabilitado`() {
        val local = localUi(listOf(item("b1", 0)))

        val result = slots(local, null)

        result.first { it.tag == "local-b1" }.checkEnabled shouldBe false
    }

    // docs/telas-app.md 3.18 (08/12/2026): o nicho online sem estoque continua na lista (acima), mas não pode ser
    // marcado — sem isso, dava pra marcar um booster online que a conta não tem.
    @Test
    fun `§17_2 booster online sem estoque vem com o checkbox desabilitado, mesmo destravado`() {
        val local = localUi(emptyList(), balance = null)
        val online = onlineUi(listOf(item("b1", 0)), locked = false)

        val result = slots(local, online)

        result.first { it.tag == "online-b1" }.checkEnabled shouldBe false
    }

    // §17.2 docs/telas-app.md 3.18 (07/12/2026): a borda colorida do nicho segue o item EM VISTA na caixa de
    // descrição (viewedSource/viewedId), não mais a marcação do checkbox (selected).
    @Test
    fun `§17_2 nicho em vista fica marcado (viewed), o resto nao - independente de estar selecionado`() {
        val local = localUi(catalogItems(mapOf("b1" to 3, "b2" to 2), selected = setOf("b2")))
        val online = onlineUi(catalogItems(mapOf("b1" to 1)))

        val result = slots(local, online, viewedSource = InventorySource.LOCAL, viewedId = "b1")

        result.first { it.tag == "local-b1" }.viewed shouldBe true
        result.first { it.tag == "local-b2" }.viewed shouldBe false // selecionado, mas não em vista
        result.first { it.tag == "online-b1" }.viewed shouldBe false // mesmo id, fonte diferente
    }

    @Test
    fun `§17_2 nada em vista (viewedSource nulo) - nenhum nicho fica marcado`() {
        val local = localUi(listOf(item("b1", 3)))

        val result = slots(local, null)

        result.all { !it.viewed } shouldBe true
    }

    @Test
    fun `§17_2 moeda pode ficar em vista (mesmo id coins por fonte), ainda que sem borda na tela`() {
        val local = localUi(listOf(item("b1", 3)))

        val result = slots(local, null, viewedSource = InventorySource.LOCAL, viewedId = "coins")

        result.first { it.tag == "local-coins" }.viewed shouldBe true
        result.first { it.tag == "local-b1" }.viewed shouldBe false
    }

    // §17.10/§18.5 docs/telas-app.md 3.18: Comprar + fica desativado com uma moeda em vista, ou nada visto ainda;
    // com um booster em vista, habilita e roteia pra carteira certa (local/online).
    @Test
    fun `§17_10 nada visto ainda - Comprar + desativado`() {
        buyTargetFor(infoSource = null, infoUi = InventoryUi()) shouldBe null
    }

    @Test
    fun `§17_10 moeda local em vista - Comprar + desativado`() {
        val ui = InventoryUi(items = listOf(item("b1", 3)), balance = 100, info = "coins")

        buyTargetFor(InventorySource.LOCAL, ui) shouldBe null
    }

    @Test
    fun `§17_10 moeda online em vista - Comprar + desativado`() {
        val ui = InventoryUi(items = listOf(item("b1", 2)), balance = 50, info = "coins")

        buyTargetFor(InventorySource.ONLINE, ui) shouldBe null
    }

    @Test
    fun `§17_10 booster local em vista - Comprar + habilitado e roteia para o local`() {
        val ui = InventoryUi(items = listOf(item("b1", 3)), balance = 100, info = "b1")

        buyTargetFor(InventorySource.LOCAL, ui) shouldBe BuyTarget.Local("b1")
    }

    @Test
    fun `§17_10 booster online em vista - Comprar + habilitado e roteia para o online`() {
        val ui = InventoryUi(items = listOf(item("b1", 2)), balance = 50, info = "b1")

        buyTargetFor(InventorySource.ONLINE, ui) shouldBe BuyTarget.Online("b1")
    }

    @Test
    fun `§17_10 item em vista nao esta mais na lista (zerou depois do toque, por exemplo) - Comprar + desativado`() {
        val ui = InventoryUi(items = emptyList(), balance = 100, info = "b1")

        buyTargetFor(InventorySource.LOCAL, ui) shouldBe null
    }

    // §17.2 (09/12/2026): aberto do seletor de boosters online ou do menu Opções da mesa online — o grupo local
    // nem aparece (nenhum nicho, nenhum nicho vazio de enchimento), o grupo online segue começando na 3ª linha.
    @Test
    fun `§17_2 includeLocal=false esconde o grupo local por completo, online continua comecando na 3a linha`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))
        val online = onlineUi(listOf(item("b1", 1)))

        val result = slots(local, online, includeLocal = false)

        result.map { it.tag } shouldBe listOf(
            "local-blank-0", "local-blank-1", "local-blank-2", "local-blank-3", "local-blank-4", "local-blank-5",
            "online-coins", "online-b1",
        )
    }

    @Test
    fun `§17_2 includeLocal=false sem online disponivel - nenhum nicho, nem vazio de enchimento`() {
        val local = localUi(catalogItems(mapOf("b1" to 3)))

        val result = slots(local, null, includeLocal = false)

        result shouldBe emptyList()
    }
}
