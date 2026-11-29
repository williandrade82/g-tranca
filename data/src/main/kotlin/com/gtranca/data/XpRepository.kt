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
 * (identificador de `Difficulty.id`, sem o `:data` depender do `:ai`). [humanLevel] é o nível de XP do humano no
 * início do Jogo (`XpState.level` lido uma vez, antes de qualquer decisão deste Jogo poder alterá-lo); `null` para
 * assentos de robô, ou para o humano sem XP ainda (ou em Jogos gravados antes desta extensão).
 */
@Serializable
data class XpParticipant(
    val seatIndex: Int,
    val sideIndex: Int,
    val name: String,
    val isHuman: Boolean,
    val difficultyId: String? = null,
    val humanLevel: Double? = null,
    /** `BotProfile.code` sorteado para este robô (`:data` não depende de `:ai`/`:app`, por isso é só uma `String`);
     * `null` para o humano, ou para robôs de Jogos gravados antes desta extensão. */
    val profileCode: String? = null,
    /** §17.4 boosters do humano, confirmados para o Jogo todo (`BoosterCatalog`, ex. `"b1"`); vazio para robô, sem
     * booster algum, ou em Jogos gravados antes da Extensão 3 (`docs/plano-xp.md`). Decide se a tela desenha as
     * marcas de [XpDecision.greenLed]/[XpDecision.yellowLed]. */
    val boosters: List<String> = emptyList(),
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
 * XP de desempenho (plano `docs/plano-xp.md`): [level] é a média acumulada entre Jogos (nulo até o primeiro
 * registrado) e [matches] são os últimos [MAX_RECORDED_MATCHES] Jogos completos, do mais antigo ao mais recente —
 * alimentam o gráfico de linha e o histórico jogada a jogada. Independente de vitória/derrota (ver [StatsRepository]).
 */
@Serializable
data class XpState(val level: Double? = null, val matches: List<MatchRecord> = emptyList()) {
    /**
     * Qualidades (0..100) das decisões **avaliáveis** do Jogo mais recente, na ordem em que aconteceram (decisões
     * forçadas, `quality` nulo, Extensão 5, não entram aqui); vazia sem nenhum Jogo.
     */
    val lastMatch: List<Double> get() = matches.lastOrNull()?.decisions?.mapNotNull { it.quality }.orEmpty()
}

interface XpRepository {
    val state: Flow<XpState>

    /**
     * Registra a XP do Jogo [record]: as qualidades não nulas das suas [MatchRecord.decisions] (0..100) entram na
     * média que atualiza [XpState.level] (média móvel exponencial; sem nenhuma decisão avaliável, o nível não
     * muda) e o próprio [record] entra em [XpState.matches] (capada nos últimos [MAX_RECORDED_MATCHES]). Devolve
     * `false` (sem mudar nada) se [MatchRecord.matchId] já foi registrado antes ou se [MatchRecord.decisions] está
     * vazia (Jogo sem nenhuma decisão do humano).
     */
    suspend fun recordMatch(record: MatchRecord): Boolean

    /** Zera [level] e [matches] (os ids já registrados continuam lembrados, para não contar de novo). */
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
            val scored = record.decisions.mapNotNull { it.quality }
            val newLevel = if (scored.isEmpty()) {
                previous.level
            } else {
                val average = scored.average()
                previous.level?.let { it + LEVEL_SMOOTHING * (average - it) } ?: average
            }
            val matches = (previous.matches + record).takeLast(MAX_RECORDED_MATCHES)
            prefs[STATE] = Json.encodeToString(XpState.serializer(), XpState(newLevel, matches))
            prefs[RECORDED_IDS] = (ids + record.matchId).takeLast(MAX_REMEMBERED_IDS).joinToString(",")
            recorded = true
        }
        return recorded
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
