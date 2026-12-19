package com.gtranca.online.economy

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * §17.2/§18.5 (06/12/2026): marcação online de boosters para o próximo jogo, guardada na conta (nunca no
 * aparelho) — análoga à marcação local, mas lida/gravada no [EconomyStore] em vez do `:data`.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EconomyBoosterLoadoutTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { Database.migrate(it) }
    private val store = EconomyStore(db)

    @BeforeEach
    fun clean() {
        db.connection.use { it.createStatement().execute("TRUNCATE aposta, lancamento, inventario, carteira, conta CASCADE") }
    }

    @AfterAll
    fun stop() = pg.close()

    @Test
    fun `18_5 conta sem nenhuma marcacao feita le vazio, nunca erro`() {
        store.ensureAccount("g1")
        store.markedLoadout("g1") shouldBe emptyList()
    }

    @Test
    fun `17_2 marcar e ler de volta, inclusive para uma conta que ainda nao existia`() {
        // setMarkedLoadout cria a conta se precisar (como debitBoosters/holdBets): nao exige ensureAccount antes.
        store.setMarkedLoadout("g1", listOf("b1", "b3")) shouldBe listOf("b1", "b3")
        store.markedLoadout("g1") shouldBe listOf("b1", "b3")
    }

    @Test
    fun `17_2 marcar de novo substitui a marcacao anterior, nunca soma`() {
        store.setMarkedLoadout("g1", listOf("b1", "b2"))
        store.setMarkedLoadout("g1", listOf("b4"))
        store.markedLoadout("g1") shouldBe listOf("b4")
        // Lista vazia desmarca tudo.
        store.setMarkedLoadout("g1", emptyList())
        store.markedLoadout("g1") shouldBe emptyList()
    }

    @Test
    fun `17_2 mais de 3 ids distintos e recusado`() {
        shouldThrow<EconomyException> {
            store.setMarkedLoadout("g1", listOf("b1", "b2", "b3", "b4"))
        }.code shouldBe EconomyException.Code.REQUISICAO_INVALIDA
        store.markedLoadout("g1") shouldBe emptyList()
    }

    @Test
    fun `17_2 repetido nao conta como distinto (3 iguais mais 1 novo cabe)`() {
        store.setMarkedLoadout("g1", listOf("b1", "b1", "b1", "b2")) shouldBe listOf("b1", "b2")
    }

    @Test
    fun `17_2 id fora do catalogo e recusado`() {
        shouldThrow<EconomyException> {
            store.setMarkedLoadout("g1", listOf("b1", "moedas"))
        }.code shouldBe EconomyException.Code.REQUISICAO_INVALIDA
        store.markedLoadout("g1") shouldBe emptyList()
    }

    @Test
    fun `17_2 booster de quantidade 0 ainda pode ser marcado (quem filtra e quem le para pre-preencher)`() {
        // g1 nasce com 5 de cada; zera o b1 comprando tudo... mais simples: usa debitBoosters ate estourar.
        store.ensureAccount("g1")
        repeat(5) { store.debitBoosters("partida-$it", 0, "g1", listOf("b1")) }
        store.state("g1").inventory["b1"] shouldBe 0
        store.setMarkedLoadout("g1", listOf("b1")) shouldBe listOf("b1")
        store.markedLoadout("g1") shouldBe listOf("b1")
    }
}
