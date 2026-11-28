package com.gtranca.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.jupiter.api.Test

/** XP de desempenho (`docs/plano-xp.md`): nível acumulado (média móvel exponencial) + série da última partida. */
class XpRepositoryTest {

    /** DataStore em memória, como em [PersistenceTest]. */
    private class MemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private val store = MemoryDataStore()
    private val repo = DataStoreXpRepository(store)

    @Test
    fun `sem nada gravado o nivel e nulo e a ultima partida vazia`() = runBlocking<Unit> {
        val state = repo.state.first()
        state.level.shouldBeNull()
        state.lastMatch shouldBe emptyList()
    }

    @Test
    fun `primeira partida o nivel e a media das amostras e lastMatch e a lista passada`() = runBlocking<Unit> {
        repo.recordMatch("m1", listOf(40.0, 60.0, 80.0)) shouldBe true
        val state = repo.state.first()
        state.level!! shouldBe (60.0 plusOrMinus 0.0001)
        state.lastMatch shouldBe listOf(40.0, 60.0, 80.0)
    }

    @Test
    fun `segunda partida combina pela media movel exponencial com alfa 0_2`() = runBlocking<Unit> {
        repo.recordMatch("m1", listOf(40.0, 60.0, 80.0)) // media 60
        repo.recordMatch("m2", listOf(90.0, 100.0)) // media 95
        // novoNivel = 60 + 0.2 * (95 - 60) = 67
        val state = repo.state.first()
        state.level!! shouldBe (67.0 plusOrMinus 0.0001)
        state.lastMatch shouldBe listOf(90.0, 100.0)
    }

    @Test
    fun `registrar o mesmo matchId de novo nao muda nada`() = runBlocking<Unit> {
        repo.recordMatch("m1", listOf(40.0, 60.0))
        val before = repo.state.first()
        repo.recordMatch("m1", listOf(10.0, 10.0, 10.0)) shouldBe false
        repo.state.first() shouldBe before
    }

    @Test
    fun `samples vazia nao muda nada`() = runBlocking<Unit> {
        repo.recordMatch("m1", emptyList()) shouldBe false
        val state = repo.state.first()
        state.level.shouldBeNull()
        state.lastMatch shouldBe emptyList()
    }

    @Test
    fun `lastMatch reflete sempre a partida mais recente registrada`() = runBlocking<Unit> {
        repo.recordMatch("m1", listOf(10.0, 20.0))
        repo.recordMatch("m2", listOf(70.0, 80.0, 90.0))
        repo.state.first().lastMatch shouldBe listOf(70.0, 80.0, 90.0)
    }

    @Test
    fun `arquivo corrompido ou ilegivel vale como estado padrao`() = runBlocking<Unit> {
        store.updateData { prefs ->
            prefs.toMutablePreferences().also { it[stringPreferencesKey("xp:state")] = "{lixo" }
        }
        val state = repo.state.first()
        state.level.shouldBeNull()
        state.lastMatch shouldBe emptyList()
    }

    @Test
    fun `reset zera nivel e lastMatch mas nao esquece ids ja registrados`() = runBlocking<Unit> {
        repo.recordMatch("m1", listOf(40.0, 60.0))
        repo.reset()
        val state = repo.state.first()
        state.level.shouldBeNull()
        state.lastMatch shouldBe emptyList()
        // o id de antes do reset continua lembrado
        repo.recordMatch("m1", listOf(10.0, 10.0)) shouldBe false
        repo.state.first().level.shouldBeNull()
    }
}
