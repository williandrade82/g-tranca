package com.gtranca.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.gtranca.engine.Action
import com.gtranca.engine.OpponentFit
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.Seat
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

/**
 * XP de desempenho (`docs/plano-xp.md`): nível acumulado (média móvel exponencial) + os últimos Jogos completos
 * (extensão "histórico jogada a jogada dos últimos Jogos").
 */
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

    private val someCard = Card.parse("7H")

    /** Jogo completo mínimo para os testes: [qualities] vira uma decisão de descarte cada. */
    private fun record(id: String, qualities: List<Double>, playedAt: Long = 0L): MatchRecord = MatchRecord(
        matchId = id,
        playedAt = playedAt,
        mode = GameMode.INDIVIDUAL,
        participants = listOf(
            XpParticipant(seatIndex = 0, sideIndex = 0, name = "Você", isHuman = true),
            XpParticipant(seatIndex = 1, sideIndex = 1, name = "Bolt", isHuman = false, difficultyId = "medio"),
        ),
        finalScores = listOf(100, 50),
        rounds = emptyList(),
        decisions = qualities.map { quality ->
            XpDecision(
                roundNumber = 1,
                turnNumber = 1,
                hand = listOf(someCard),
                action = Action.Discard(someCard),
                events = listOf(PublicEvent(Seat(0), Action.Discard(someCard))),
                quality = quality,
            )
        },
    )

    @Test
    fun `sem nada gravado o nivel e nulo e nenhum jogo guardado`() = runBlocking<Unit> {
        val state = repo.state.first()
        state.mediumLevel.shouldBeNull()
        state.matches shouldBe emptyList()
        state.lastMatch shouldBe emptyList()
    }

    @Test
    fun `primeiro jogo o nivel e a media das qualidades e matches guarda o registro inteiro`() = runBlocking<Unit> {
        val m1 = record("m1", listOf(40.0, 60.0, 80.0))
        repo.recordMatch(m1) shouldBe true
        val state = repo.state.first()
        state.mediumLevel!! shouldBe (60.0 plusOrMinus 0.0001)
        state.matches shouldBe listOf(m1)
        state.lastMatch shouldBe listOf(40.0, 60.0, 80.0)
    }

    @Test
    fun `segundo jogo combina pela media movel exponencial com alfa 0_2`() = runBlocking<Unit> {
        repo.recordMatch(record("m1", listOf(40.0, 60.0, 80.0))) // media 60
        repo.recordMatch(record("m2", listOf(90.0, 100.0))) // media 95
        // novoNivel = 60 + 0.2 * (95 - 60) = 67
        val state = repo.state.first()
        state.mediumLevel!! shouldBe (67.0 plusOrMinus 0.0001)
        state.lastMatch shouldBe listOf(90.0, 100.0)
    }

    @Test
    fun `registrar o mesmo matchId de novo nao muda nada`() = runBlocking<Unit> {
        repo.recordMatch(record("m1", listOf(40.0, 60.0)))
        val before = repo.state.first()
        repo.recordMatch(record("m1", listOf(10.0, 10.0, 10.0))) shouldBe false
        repo.state.first() shouldBe before
    }

    @Test
    fun `jogo sem nenhuma decisao nao muda nada`() = runBlocking<Unit> {
        repo.recordMatch(record("m1", emptyList())) shouldBe false
        val state = repo.state.first()
        state.mediumLevel.shouldBeNull()
        state.matches shouldBe emptyList()
    }

    @Test
    fun `matches guarda so os ultimos 5 jogos, do mais antigo ao mais recente`() = runBlocking<Unit> {
        (1..7).forEach { i -> repo.recordMatch(record("m$i", listOf(i * 10.0))) }
        val state = repo.state.first()
        state.matches.map { it.matchId } shouldBe listOf("m3", "m4", "m5", "m6", "m7")
        state.lastMatch shouldBe listOf(70.0)
    }

    @Test
    fun `arquivo corrompido ou ilegivel vale como estado padrao`() = runBlocking<Unit> {
        store.updateData { prefs ->
            prefs.toMutablePreferences().also { it[stringPreferencesKey("xp:state")] = "{lixo" }
        }
        val state = repo.state.first()
        state.mediumLevel.shouldBeNull()
        state.matches shouldBe emptyList()
    }

    /** Decisão do usuário (28/11/2026): sem migração do formato antigo (`lastMatch: List<Double>`); descarta. */
    @Test
    fun `json do formato antigo (so lastMatch, sem matches) vale como estado padrao, sem migracao`() = runBlocking<Unit> {
        store.updateData { prefs ->
            prefs.toMutablePreferences().also {
                it[stringPreferencesKey("xp:state")] = """{"level":55.0,"lastMatch":[10.0,20.0]}"""
            }
        }
        val state = repo.state.first()
        state.mediumLevel.shouldBeNull()
        state.matches shouldBe emptyList()
    }

    /**
     * Extensão 2 (`docs/plano-xp.md`, 29/11/2026): os campos novos de [XpParticipant]/[XpDecision] (`profileCode`,
     * `humanLevel`, `discardTop`, `redThreesLaid`, `redThreeAfter`) sobrevivem ao round-trip JSON do blob da
     * DataStore, preenchidos.
     */
    @Test
    fun `campos novos da Extensao 2 sobrevivem ao round-trip JSON`() = runBlocking<Unit> {
        val m1 = record("m1", listOf(50.0)).let { base ->
            base.copy(
                participants = listOf(
                    base.participants[0].copy(humanLevel = 42.5),
                    base.participants[1].copy(profileCode = "bolt"),
                ),
                decisions = base.decisions.map { it.copy(discardTop = someCard, redThreesLaid = listOf(someCard), redThreeAfter = listOf(1)) },
            )
        }
        repo.recordMatch(m1) shouldBe true
        val state = repo.state.first()
        state.matches shouldBe listOf(m1)
    }

    /**
     * Extensão 3 (`docs/plano-xp.md`, 29/11/2026): `XpParticipant.boosters` e as marcas de b1/b2 em [XpDecision]
     * (`greenLed`, `yellowLed`/`yellowLedFit`) sobrevivem ao round-trip JSON — em particular, `yellowLed` é uma
     * lista pareada por índice (não um `Map<Card, OpponentFit>`, que o `Json` padrão não serializa com chave não
     * primitiva).
     */
    @Test
    fun `campos novos da Extensao 3 sobrevivem ao round-trip JSON`() = runBlocking<Unit> {
        val otherCard = Card.parse("5S")
        val m1 = record("m1", listOf(50.0)).let { base ->
            base.copy(
                participants = listOf(base.participants[0].copy(boosters = listOf("b1", "b2")), base.participants[1]),
                decisions = base.decisions.map {
                    it.copy(
                        greenLed = setOf(someCard),
                        yellowLed = listOf(someCard, otherCard),
                        yellowLedFit = listOf(OpponentFit.FITS, OpponentFit.CLOSES_CANASTA),
                    )
                },
            )
        }
        repo.recordMatch(m1) shouldBe true
        val state = repo.state.first()
        state.matches shouldBe listOf(m1)
    }

    /** Extensão 4 (`docs/plano-xp.md`, 29/11/2026): `XpDecision.hardQuality` sobrevive ao round-trip JSON. */
    @Test
    fun `hardQuality da Extensao 4 sobrevive ao round-trip JSON`() = runBlocking<Unit> {
        val m1 = record("m1", listOf(50.0)).let { base ->
            base.copy(decisions = base.decisions.map { it.copy(hardQuality = 72.5) })
        }
        repo.recordMatch(m1) shouldBe true
        val state = repo.state.first()
        state.matches shouldBe listOf(m1)
        state.matches.single().decisions.single().hardQuality shouldBe 72.5
    }

    /**
     * Extensão 5 (`docs/plano-xp.md`, 29/11/2026): decisões forçadas (`quality == null`) são gravadas, mas não
     * entram na média do nível acumulado — só as avaliáveis contam.
     */
    @Test
    fun `decisoes com quality nulo nao entram na media do nivel`() = runBlocking<Unit> {
        val m1 = record("m1", listOf(40.0, 60.0)).let { base ->
            base.copy(decisions = base.decisions + base.decisions[0].copy(quality = null))
        }
        repo.recordMatch(m1) shouldBe true
        val state = repo.state.first()
        // Média de 40 e 60 (a terceira decisão, sem nota, não entra); nível novo = média (1º Jogo).
        state.mediumLevel!! shouldBe (50.0 plusOrMinus 0.0001)
        state.matches.single().decisions.size shouldBe 3
        state.lastMatch shouldBe listOf(40.0, 60.0)
    }

    /**
     * Extensão 5 (`docs/plano-xp.md`, 29/11/2026): um Jogo sem NENHUMA decisão avaliável (só forçadas) não muda o
     * nível acumulado, mas ainda é guardado (histórico jogada a jogada continua completo).
     */
    @Test
    fun `jogo so com decisoes forcadas nao muda o nivel mas e guardado`() = runBlocking<Unit> {
        repo.recordMatch(record("m1", listOf(40.0, 60.0))) // nível = 50
        val m2 = record("m2", listOf(90.0)).let { base -> base.copy(decisions = base.decisions.map { it.copy(quality = null) }) }
        repo.recordMatch(m2) shouldBe true
        val state = repo.state.first()
        state.mediumLevel!! shouldBe (50.0 plusOrMinus 0.0001)
        state.matches.map { it.matchId } shouldBe listOf("m1", "m2")
        state.lastMatch shouldBe emptyList()
    }

    /**
     * Extensão 8 (`docs/plano-xp.md`, 29/11/2026): `hardLevel` segue a mesma fórmula de `mediumLevel`, mas a
     * partir de `hardQuality` — as duas médias são independentes uma da outra.
     */
    @Test
    fun `hardLevel acompanha hardQuality, independente de mediumLevel`() = runBlocking<Unit> {
        val m1 = record("m1", listOf(40.0, 60.0)).let { base ->
            base.copy(decisions = base.decisions.mapIndexed { i, d -> d.copy(hardQuality = listOf(80.0, 100.0)[i]) })
        }
        repo.recordMatch(m1) shouldBe true
        val state = repo.state.first()
        state.mediumLevel!! shouldBe (50.0 plusOrMinus 0.0001) // média de quality: 40, 60
        state.hardLevel!! shouldBe (90.0 plusOrMinus 0.0001) // média de hardQuality: 80, 100
    }

    /** Extensão 8: um Jogo sem nenhum `hardQuality` (ex. `enableHardXp` desligado) não mexe em `hardLevel`. */
    @Test
    fun `jogo sem nenhum hardQuality nao muda hardLevel`() = runBlocking<Unit> {
        val m1 = record("m1", listOf(40.0, 60.0)).let { base -> base.copy(decisions = base.decisions.map { it.copy(hardQuality = 100.0) }) }
        repo.recordMatch(m1) shouldBe true
        repo.recordMatch(record("m2", listOf(90.0))) // sem hardQuality nenhum
        val state = repo.state.first()
        state.hardLevel!! shouldBe (100.0 plusOrMinus 0.0001)
    }

    /** Extensão 8: `XpState.stars` — as três faixas e o caso sem XP nenhum. */
    @Test
    fun `stars segue as faixas combinando mediumLevel e hardLevel`() {
        XpState(mediumLevel = null, hardLevel = null).stars.shouldBeNull()
        XpState(mediumLevel = 50.0, hardLevel = 40.0).stars shouldBe 1 // nenhuma métrica atinge 75
        XpState(mediumLevel = 80.0, hardLevel = 60.0).stars shouldBe 2 // médio > 75 e > difícil
        XpState(mediumLevel = 80.0, hardLevel = null).stars shouldBe 2 // sem difícil ainda conta como "acima"
        XpState(mediumLevel = 80.0, hardLevel = 85.0).stars shouldBe 1 // médio > 75 mas NÃO > difícil, e difícil <= 95
        XpState(mediumLevel = 50.0, hardLevel = 96.0).stars shouldBe 3 // difícil > 95 manda, mesmo com médio baixo
        XpState(mediumLevel = null, hardLevel = 96.0).stars shouldBe 3
    }

    /**
     * Extensão 7 (`docs/plano-xp.md`, 29/11/2026): `patchHardQuality` corrige uma decisão de um Jogo já gravado
     * (a avaliação em segundo plano terminou depois do fim do Jogo) — não mexe em mais nada, nem recalcula
     * `hardLevel` (fixado na hora de `recordMatch`, não refeito retroativamente).
     */
    @Test
    fun `patchHardQuality corrige a decisao certa sem recalcular hardLevel`() = runBlocking<Unit> {
        val m1 = record("m1", listOf(40.0, 60.0))
        repo.recordMatch(m1) shouldBe true
        val levelBefore = repo.state.first().hardLevel

        repo.patchHardQuality("m1", decisionIndex = 1, hardQuality = 77.0) shouldBe true

        val state = repo.state.first()
        state.matches.single().decisions[0].hardQuality.shouldBeNull()
        state.matches.single().decisions[1].hardQuality shouldBe 77.0
        state.hardLevel shouldBe levelBefore
    }

    @Test
    fun `patchHardQuality sem efeito em matchId desconhecido ou indice fora da faixa`() = runBlocking<Unit> {
        repo.recordMatch(record("m1", listOf(40.0, 60.0)))
        repo.patchHardQuality("desconhecido", 0, 50.0) shouldBe false
        repo.patchHardQuality("m1", 99, 50.0) shouldBe false
        repo.state.first().matches.single().decisions.none { it.hardQuality != null } shouldBe true
    }

    @Test
    fun `reset zera nivel e matches mas nao esquece ids ja registrados`() = runBlocking<Unit> {
        repo.recordMatch(record("m1", listOf(40.0, 60.0)))
        repo.reset()
        val state = repo.state.first()
        state.mediumLevel.shouldBeNull()
        state.matches shouldBe emptyList()
        // o id de antes do reset continua lembrado
        repo.recordMatch(record("m1", listOf(10.0, 10.0))) shouldBe false
        repo.state.first().mediumLevel.shouldBeNull()
    }
}
