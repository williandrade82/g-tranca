package com.gtranca.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.gtranca.engine.Action
import com.gtranca.engine.OpponentFit
import com.gtranca.engine.PublicEvent
import com.gtranca.engine.model.Card
import com.gtranca.engine.model.GameMode
import com.gtranca.engine.model.RoundRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * Uma decisão do humano (`docs/plano-xp.md`, extensão "histórico jogada a jogada dos últimos Jogos"): a mão antes
 * da jogada, a ação escolhida, os eventos públicos dela (o mesmo conteúdo da pílula do jogador, §3.5) e, quando
 * avaliável, a qualidade (0..100) pela régua do Médio — **toda** decisão do humano é gravada, mesmo sem nota
 * (Extensão 5, 29/11/2026: antes, uma decisão forçada nem entrava aqui, e o passo sumia da história).
 *
 * @property roundNumber nº da Partida (`Match.roundNumber`) em que a decisão aconteceu.
 * @property turnNumber nº do turno (`PlayerView.turnsBegun`) no momento da decisão.
 * @property discardTop o que estava no topo do lixo (`PlayerView.discardTop`) no momento da decisão; `null` sem
 *   lixo visível (ex. ainda não há descarte na partida) ou em Jogos gravados antes desta extensão (§12, 29/11/2026).
 * @property redThreesLaid os 3 vermelhos baixados pelo humano na vez em que esta decisão aconteceu, na ordem do
 *   registro (`GameController.turnReds.current` no momento da decisão); a última decisão de uma jogada real tem a
 *   lista completa da vez. Vazia em Jogos gravados antes desta extensão.
 * @property redThreeAfter para cada carta de [redThreesLaid], quantas ações da vez já tinham acontecido quando ela
 *   foi baixada (mesma convenção de `GameSnapshot.turnRedThreeAfter`); mesmo tamanho de [redThreesLaid].
 * @property greenLed cartas de [hand] com o ponto verde do booster b1 (§17.6) no momento da decisão — sempre
 *   calculado (é uma função pura de mão+`legalActions`, como [discardTop]); a tela só desenha a marca quando o
 *   Jogo realmente tinha o b1 ativo (`XpParticipant.boosters` do humano, `docs/plano-xp.md`, Extensão 3). Vazio
 *   também quando nenhuma carta se qualifica, ou em Jogos gravados antes desta extensão.
 * @property yellowLed cartas de [hand] com o círculo amarelo do booster b2 (§17.7); [yellowLedFit] dá, por
 *   índice, como cada uma se encaixa (mesma convenção de pares por índice de [redThreesLaid]/[redThreeAfter] —
 *   `Map<Card, OpponentFit>` não é usado porque o `Json` padrão deste arquivo não serializa chaves que não são
 *   primitivas/enum). Mesmo tamanho de [yellowLedFit].
 * @property quality qualidade (0..100) pela régua do Médio; `null` quando a decisão não dá pra avaliar (única
 *   ação legal, ou todas as legais empatadas, §1 da V1) — a decisão é gravada do mesmo jeito (Extensão 5).
 * @property hardQuality qualidade (0..100) da mesma decisão pela régua do Difícil (`HardBot.evaluate`,
 *   `docs/plano-xp.md`, Extensão 4); `null` sem avaliação — Jogo gravado antes desta extensão, decisão sem
 *   avaliação possível (mesmos casos de [quality]), ou avaliação ainda não concluída quando o Jogo terminou (ela
 *   roda em segundo plano, fora do caminho síncrono da jogada do humano, por ser bem mais cara que a do Médio).
 */
@Serializable
data class XpDecision(
    val roundNumber: Int,
    val turnNumber: Int,
    val hand: List<Card>,
    val action: Action,
    val events: List<PublicEvent>,
    val quality: Double? = null,
    val discardTop: Card? = null,
    val redThreesLaid: List<Card> = emptyList(),
    val redThreeAfter: List<Int> = emptyList(),
    val greenLed: Set<Card> = emptySet(),
    val yellowLed: List<Card> = emptyList(),
    val yellowLedFit: List<OpponentFit> = emptyList(),
    val hardQuality: Double? = null,
)

/**
 * Um participante do Jogo (§14.1, §14.5), do ponto de vista da XP: assento/lado, nome e, para robô, a dificuldade
 * (identificador de `Difficulty.id`, sem o `:data` depender do `:ai`). [humanLevel] é o nível (Médio) de XP do
 * humano no início do Jogo (`XpState.mediumLevel` lido uma vez, antes de qualquer decisão deste Jogo poder
 * alterá-lo); `null` para assentos de robô, ou para o humano sem XP ainda (ou em Jogos gravados antes desta
 * extensão). [humanStars] é o mesmo instantâneo, já combinado em estrelas (`XpState.stars`, Extensão 8) — é o que a
 * tela mostra hoje; [humanLevel] fica só por compatibilidade com Jogos antigos e no registro serializado.
 */
@Serializable
data class XpParticipant(
    val seatIndex: Int,
    val sideIndex: Int,
    val name: String,
    val isHuman: Boolean,
    val difficultyId: String? = null,
    val humanLevel: Double? = null,
    /** §29/11/2026 (Extensão 8) nível do humano no início do Jogo, já em estrelas (1 a 3); `null` para robô, ou
     * para o humano sem XP ainda (nenhuma das duas métricas tem nota) ou em Jogos gravados antes da Extensão 8. */
    val humanStars: Int? = null,
    /** `BotProfile.code` sorteado para este robô (`:data` não depende de `:ai`/`:app`, por isso é só uma `String`);
     * `null` para o humano, ou para robôs de Jogos gravados antes desta extensão. */
    val profileCode: String? = null,
    /** §17.4 boosters do humano, confirmados para o Jogo todo (`BoosterCatalog`, ex. `"b1"`); vazio para robô, sem
     * booster algum, ou em Jogos gravados antes da Extensão 3 (`docs/plano-xp.md`). Decide se a tela desenha as
     * marcas de [XpDecision.greenLed]/[XpDecision.yellowLed]. */
    val boosters: List<String> = emptyList(),
    /** Fase 4 (`docs/plano-xp.md`, mesa multijogador local, 30/11/2026): `false` quando este assento (não humano
     * deste aparelho) é outro jogador humano real, não um robô — nesse caso [difficultyId]/[profileCode] ficam
     * `null` (não tem sentido mostrar dificuldade de robô para uma pessoa) e a tela mostra só o nome, sem XP
     * compartilhada entre aparelhos. Padrão `true`: preserva o jogo offline (todo assento não-humano é robô) e os
     * Jogos gravados antes desta extensão, sem migração. */
    val isRobot: Boolean = true,
)

/**
 * Um Jogo completo guardado para a XP (`docs/plano-xp.md`, extensão "histórico jogada a jogada"): resumo
 * (participantes, pontuação final, as Partidas §12) e a lista ordenada de decisões avaliáveis do humano.
 */
@Serializable
data class MatchRecord(
    val matchId: String,
    /** Instante (`System.currentTimeMillis()`) em que o Jogo terminou. */
    val playedAt: Long,
    val mode: GameMode,
    val participants: List<XpParticipant>,
    /** Pontuação final de cada lado, indexada por `Side.index`. */
    val finalScores: List<Int>,
    /** As Partidas do Jogo, já pontuadas (§12); dá o nº de Partidas e quem bateu em cada uma. */
    val rounds: List<RoundRecord>,
    /** Decisões avaliáveis do humano, na ordem em que aconteceram. */
    val decisions: List<XpDecision>,
)

/**
 * XP de desempenho (plano `docs/plano-xp.md`): [mediumLevel]/[hardLevel] são as médias acumuladas entre Jogos
 * (nulas até a primeira avaliação daquela métrica; Extensão 8, 29/11/2026 — antes só existia [mediumLevel], como
 * `level`) e [matches] são os últimos [MAX_RECORDED_MATCHES] Jogos completos, do mais antigo ao mais recente —
 * alimentam o gráfico de linha e o histórico jogada a jogada. Independente de vitória/derrota (ver [StatsRepository]).
 */
@Serializable
data class XpState(val mediumLevel: Double? = null, val hardLevel: Double? = null, val matches: List<MatchRecord> = emptyList()) {
    /**
     * Qualidades (0..100) das decisões **avaliáveis** do Jogo mais recente, na ordem em que aconteceram (decisões
     * forçadas, `quality` nulo, Extensão 5, não entram aqui); vazia sem nenhum Jogo.
     */
    val lastMatch: List<Double> get() = matches.lastOrNull()?.decisions?.mapNotNull { it.quality }.orEmpty()

    /**
     * Nível do jogador em estrelas (1 a 3), combinando [mediumLevel] e [hardLevel] (Extensão 8, decisão do
     * usuário, 29/11/2026); `null` sem XP nenhum ainda (as duas nulas) — a tela mostra "—" nesse caso.
     * - **3 estrelas:** [hardLevel] acima de 95.
     * - **2 estrelas:** senão, [mediumLevel] acima de 75 e acima de [hardLevel] (sem [hardLevel] ainda, conta como
     *   "acima" — não é justo travar em 1 estrela só porque o Difícil ainda não tem nota nenhuma).
     * - **1 estrela:** nenhuma das duas condições acima.
     */
    val stars: Int?
        get() {
            if (mediumLevel == null && hardLevel == null) return null
            if (hardLevel != null && hardLevel > 95.0) return 3
            if (mediumLevel != null && mediumLevel > 75.0 && (hardLevel == null || mediumLevel > hardLevel)) return 2
            return 1
        }
}

interface XpRepository {
    val state: Flow<XpState>

    /**
     * Registra a XP do Jogo [record]: as qualidades não nulas de [MatchRecord.decisions] (`quality`, `hardQuality`)
     * entram, cada uma na sua média (média móvel exponencial; sem nenhuma decisão avaliável naquela métrica, ela
     * não muda) que atualiza [XpState.mediumLevel]/[XpState.hardLevel], e o próprio [record] entra em
     * [XpState.matches] (capada nos últimos [MAX_RECORDED_MATCHES]). Devolve `false` (sem mudar nada) se
     * [MatchRecord.matchId] já foi registrado antes ou se [MatchRecord.decisions] está vazia (Jogo sem nenhuma
     * decisão do humano).
     */
    suspend fun recordMatch(record: MatchRecord): Boolean

    /**
     * Corrige a nota do Difícil de uma decisão já gravada (Extensão 7, `docs/plano-xp.md`): a avaliação em
     * segundo plano pode terminar bem depois do Jogo já ter sido gravado (a fila sobrevive ao fim da tela, nunca
     * trava o fim do Jogo esperando). Só mexe em [MatchRecord.decisions]; não recalcula [XpState.hardLevel] (ele já
     * foi fixado com o que existia na hora de [recordMatch] — corrigir a média retroativamente exigiria desfazer e
     * refazer a média móvel de todos os Jogos seguintes, custo que não compensa para um ajuste tardio e pequeno).
     * Sem efeito (devolve `false`) se [matchId] não estiver mais entre os últimos guardados, ou [decisionIndex] não
     * existir nas decisões dele.
     */
    suspend fun patchHardQuality(matchId: String, decisionIndex: Int, hardQuality: Double): Boolean

    /** Zera os níveis e [XpState.matches] (os ids já registrados continuam lembrados, para não contar de novo). */
    suspend fun reset()
}

/** XP no DataStore Preferences: estado composto num único blob JSON, igual ao inventário. */
class DataStoreXpRepository(private val store: DataStore<Preferences>) : XpRepository {

    private val prefsFlow: Flow<Preferences> = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    override val state: Flow<XpState> = prefsFlow.map { stateOf(it) }

    override suspend fun recordMatch(record: MatchRecord): Boolean {
        if (record.decisions.isEmpty()) return false
        var recorded = false
        store.edit { prefs ->
            val ids = prefs[RECORDED_IDS].orEmpty().split(',').filter { it.isNotEmpty() }
            if (record.matchId in ids) return@edit
            val previous = stateOf(prefs)
            // Extensão 5 (29/11/2026): decisões forçadas (quality nulo) são gravadas, mas não entram na média —
            // sem nenhuma avaliável (caso raro), o nível acumulado não muda; o Jogo é guardado do mesmo jeito.
            // Extensão 8 (29/11/2026): o mesmo vale, à parte, para a nota do Difícil (hardQuality).
            val newMediumLevel = nextLevel(previous.mediumLevel, record.decisions.mapNotNull { it.quality })
            val newHardLevel = nextLevel(previous.hardLevel, record.decisions.mapNotNull { it.hardQuality })
            val matches = (previous.matches + record).takeLast(MAX_RECORDED_MATCHES)
            prefs[STATE] = Json.encodeToString(XpState.serializer(), XpState(newMediumLevel, newHardLevel, matches))
            prefs[RECORDED_IDS] = (ids + record.matchId).takeLast(MAX_REMEMBERED_IDS).joinToString(",")
            recorded = true
        }
        return recorded
    }

    /** Média móvel exponencial de [previous] com a média de [scored]; [previous] sem mudança se [scored] vazia. */
    private fun nextLevel(previous: Double?, scored: List<Double>): Double? {
        if (scored.isEmpty()) return previous
        val average = scored.average()
        return previous?.let { it + LEVEL_SMOOTHING * (average - it) } ?: average
    }

    override suspend fun patchHardQuality(matchId: String, decisionIndex: Int, hardQuality: Double): Boolean {
        var patched = false
        store.edit { prefs ->
            val state = stateOf(prefs)
            val matchIndex = state.matches.indexOfFirst { it.matchId == matchId }
            if (matchIndex < 0) return@edit
            val match = state.matches[matchIndex]
            if (decisionIndex !in match.decisions.indices) return@edit
            val decisions = match.decisions.toMutableList()
            decisions[decisionIndex] = decisions[decisionIndex].copy(hardQuality = hardQuality)
            val matches = state.matches.toMutableList().also { it[matchIndex] = match.copy(decisions = decisions) }
            prefs[STATE] = Json.encodeToString(XpState.serializer(), state.copy(matches = matches))
            patched = true
        }
        return patched
    }

    override suspend fun reset() {
        store.edit { prefs -> prefs.remove(STATE) }
    }

    /** Valor ilegível ou ausente vale como estado padrão (sem XP ainda). */
    private fun stateOf(prefs: Preferences): XpState =
        prefs[STATE]?.let { text ->
            try {
                Json.decodeFromString(XpState.serializer(), text)
            } catch (_: Exception) {
                null
            }
        } ?: XpState()

    private companion object {
        val STATE = stringPreferencesKey("xp:state")

        /** Basta lembrar os últimos ids: só há um jogo salvo por vez, então só o atual pode ser recontado. */
        const val MAX_REMEMBERED_IDS = 50
        val RECORDED_IDS = stringPreferencesKey("xp:recorded_match_ids")

        /** `docs/plano-xp.md` (extensão): quantos Jogos completos ficam guardados em [XpState.matches]. */
        const val MAX_RECORDED_MATCHES = 5

        /**
         * Peso da partida nova no nível acumulado (média móvel exponencial): `novoNível = nívelAnterior + α ×
         * (médiaDaPartida − nívelAnterior)`. α = 0.2 pondera as últimas ~5 partidas (1/α) sem deixar uma única
         * partida muito boa ou muito ruim sacudir o nível de uma vez, nem travar o nível no histórico antigo.
         */
        const val LEVEL_SMOOTHING = 0.2
    }
}
