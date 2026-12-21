package com.gtranca.online.lobby

import com.gtranca.online.contracts.PreviewTesterStatus
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/** Inscricoes de testadores (21/12/2026) na tabela `lobby.previewtesters`, a mesma de producao. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PreviewTesterPersistenceTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }

    @AfterAll
    fun stop() = pg.close()

    @Test
    fun `Postgres grava, ignora e-mail repetido, conta, filtra e edita`() {
        db.connection.use { it.createStatement().execute("TRUNCATE lobby.previewtesters") }
        val store = PostgresPreviewTesterStore(db)
        store.signUp("Maria da Silva", "maria@exemplo.com", 1_000L) shouldBe true
        store.signUp("Outra", "maria@exemplo.com", 2_000L) shouldBe false
        store.signUp("Joao Lima", "joao@exemplo.com", 3_000L) shouldBe true

        val (total, all) = store.list(null, 50, 0)
        total shouldBe 2
        all.map { it.email } shouldContainExactly listOf("joao@exemplo.com", "maria@exemplo.com")
        all.last().status shouldBe PreviewTesterStatus.PENDENTE

        val maria = all.last()
        store.update(maria.id, "Maria S.", "maria@exemplo.com", PreviewTesterStatus.CADASTRADO, 4_000L)
            .shouldBeInstanceOf<PreviewTesterStore.UpdateResult.Updated>().tester.updatedMs shouldBe 4_000L
        store.update(maria.id, "Maria S.", "joao@exemplo.com", PreviewTesterStatus.CADASTRADO, 5_000L) shouldBe
            PreviewTesterStore.UpdateResult.EmailTaken
        store.update(9_999L, "X Y Z", "x@exemplo.com", PreviewTesterStatus.EXCLUIDO, 5_000L) shouldBe
            PreviewTesterStore.UpdateResult.NotFound

        store.counts() shouldBe mapOf(
            PreviewTesterStatus.PENDENTE to 1, PreviewTesterStatus.CADASTRADO to 1,
            PreviewTesterStatus.VERIFICAR to 0, PreviewTesterStatus.EXCLUIDO to 0,
        )
        store.list(PreviewTesterStatus.CADASTRADO, 50, 0).second.single().name shouldBe "Maria S."
    }
}
