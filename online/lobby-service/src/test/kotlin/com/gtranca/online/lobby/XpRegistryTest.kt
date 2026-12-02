package com.gtranca.online.lobby

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** Fase 5 (docs/plano-xp.md): nivel de desempenho no servidor - media movel exponencial e regra de estrelas. */
class XpRegistryTest {

    @Test
    fun `media movel exponencial alfa 0,2, igual a XpRepository do app`() {
        // novoNivel = nivelAnterior + 0,2 x (mediaDoJogo - nivelAnterior)
        XpRegistry.nextLevel(null, 80.0) shouldBe 80.0
        XpRegistry.nextLevel(80.0, 100.0) shouldBe 84.0
        XpRegistry.nextLevel(80.0, 0.0) shouldBe 64.0
    }

    @Test
    fun `report acumula na media movel, por conta e separadamente medio e dificil`() {
        val reg = XpRegistry()
        reg.report("E_ana", "jogo1", medium = listOf(100.0, 100.0), hard = emptyList())
        val after1 = reg.levelOf("E_ana")
        after1.mediumLevel shouldBe 100.0
        after1.hardLevel shouldBe null

        reg.report("E_ana", "jogo2", medium = listOf(0.0, 0.0), hard = listOf(50.0))
        val after2 = reg.levelOf("E_ana")
        after2.mediumLevel shouldBe 80.0 // 100 + 0.2*(0-100)
        after2.hardLevel shouldBe 50.0 // 1a nota do Dificil: vira o nivel direto
    }

    @Test
    fun `report e idempotente por conta e matchId - relato repetido nao conta duas vezes`() {
        val reg = XpRegistry()
        reg.report("E_ana", "jogo1", medium = listOf(100.0), hard = emptyList())
        reg.report("E_ana", "jogo1", medium = listOf(0.0), hard = emptyList()) // mesma (conta, jogo): ignorado
        reg.levelOf("E_ana").mediumLevel shouldBe 100.0
    }

    @Test
    fun `report de contas diferentes nao se mistura`() {
        val reg = XpRegistry()
        reg.report("E_ana", "jogo1", medium = listOf(100.0), hard = emptyList())
        reg.report("E_beto", "jogo1", medium = listOf(0.0), hard = emptyList())
        reg.levelOf("E_ana").mediumLevel shouldBe 100.0
        reg.levelOf("E_beto").mediumLevel shouldBe 0.0
    }

    @Test
    fun `levelOf de conta sem nenhum relato ainda devolve tudo nulo`() {
        val reg = XpRegistry()
        val view = reg.levelOf("E_nunca-jogou")
        view.mediumLevel shouldBe null
        view.hardLevel shouldBe null
        view.stars shouldBe null
    }

    // --- estrelas (mesma regra de XpState.stars em :data; os tres casos espelhados aqui, docs/plano-xp.md Fase 5 "Riscos")

    @Test
    fun `estrelas - sem xp nenhuma e nulo`() {
        XpRegistry.stars(null, null) shouldBe null
    }

    @Test
    fun `estrelas - 3 estrelas quando o dificil passa de 95`() {
        XpRegistry.stars(50.0, 96.0) shouldBe 3
        XpRegistry.stars(null, 95.1) shouldBe 3
    }

    @Test
    fun `estrelas - 2 estrelas quando o medio passa de 75 e fica acima do dificil (ou sem dificil ainda)`() {
        XpRegistry.stars(80.0, null) shouldBe 2
        XpRegistry.stars(80.0, 70.0) shouldBe 2
        XpRegistry.stars(76.0, 95.0) shouldBe 1 // dificil existe e e maior: nao conta como "acima"
    }

    @Test
    fun `estrelas - 1 estrela no caso restante`() {
        XpRegistry.stars(50.0, 50.0) shouldBe 1
        XpRegistry.stars(null, 50.0) shouldBe 1
        XpRegistry.stars(74.0, null) shouldBe 1
    }

    // --- persistencia (plano 2.4, mesmo esquema do resto do lobby): sobrevive a reconstrucao do registro

    private class FakeXpPersistence : XpPersistence {
        val levels = HashMap<String, XpPersistence.StoredLevel>()
        val matches = HashSet<Pair<String, String>>()

        override fun loadAll(): List<XpPersistence.StoredLevel> = levels.values.toList()

        override fun save(level: XpPersistence.StoredLevel) {
            levels[level.accountId] = level
        }

        override fun insertMatch(accountId: String, matchId: String, atMs: Long): Boolean =
            matches.add(accountId to matchId)
    }

    @Test
    fun `com persistencia, o nivel sobrevive a reconstrucao do registro (reinicio do pod)`() {
        val store = FakeXpPersistence()
        val reg1 = XpRegistry(store)
        reg1.report("E_ana", "jogo1", medium = listOf(80.0), hard = emptyList())

        val reg2 = XpRegistry(store) // "reinicio do pod": carrega de novo da persistencia
        reg2.levelOf("E_ana").mediumLevel shouldBe 80.0
    }

    @Test
    fun `com persistencia, um relato repetido depois do reinicio tambem e ignorado`() {
        val store = FakeXpPersistence()
        val reg1 = XpRegistry(store)
        reg1.report("E_ana", "jogo1", medium = listOf(100.0), hard = emptyList())

        val reg2 = XpRegistry(store)
        reg2.report("E_ana", "jogo1", medium = listOf(0.0), hard = emptyList()) // mesmo (conta, jogo) de antes do reinicio
        reg2.levelOf("E_ana").mediumLevel shouldBe 100.0
    }
}
