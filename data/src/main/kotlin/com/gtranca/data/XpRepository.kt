package com.gtranca.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * XP de desempenho (plano `docs/plano-xp.md`): [level] é a média acumulada entre partidas (nulo até a primeira
 * partida registrada) e [lastMatch] é a série de qualidades (0..100) da última partida, uma por decisão avaliável,
 * na ordem em que aconteceram — alimenta o gráfico de linha. Independente de vitória/derrota (ver [StatsRepository]).
 */
@Serializable
data class XpState(val level: Double? = null, val lastMatch: List<Double> = emptyList())

interface XpRepository {
    val state: Flow<XpState>

    /**
     * Registra a XP da partida [matchId]: [samples] são as qualidades (0..100) de cada decisão avaliável, na ordem
     * em que aconteceram. Devolve `false` (sem mudar nada) se [matchId] já foi registrado antes ou se [samples]
     * está vazia (partida sem nenhuma decisão avaliável).
     */
    suspend fun recordMatch(matchId: String, samples: List<Double>): Boolean

    /** Zera [level] e [lastMatch] (os ids já registrados continuam lembrados, para não contar de novo). */
    suspend fun reset()
}

/** XP no DataStore Preferences: estado composto num único blob JSON, igual ao inventário. */
class DataStoreXpRepository(private val store: DataStore<Preferences>) : XpRepository {

    private val prefsFlow: Flow<Preferences> = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }

    override val state: Flow<XpState> = prefsFlow.map { stateOf(it) }

    override suspend fun recordMatch(matchId: String, samples: List<Double>): Boolean {
        if (samples.isEmpty()) return false
        var recorded = false
        store.edit { prefs ->
            val ids = prefs[RECORDED_IDS].orEmpty().split(',').filter { it.isNotEmpty() }
            if (matchId in ids) return@edit
            val previous = stateOf(prefs)
            val average = samples.average()
            val newLevel = previous.level?.let { it + LEVEL_SMOOTHING * (average - it) } ?: average
            prefs[STATE] = Json.encodeToString(XpState.serializer(), XpState(newLevel, samples))
            prefs[RECORDED_IDS] = (ids + matchId).takeLast(MAX_REMEMBERED_IDS).joinToString(",")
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

        /**
         * Peso da partida nova no nível acumulado (média móvel exponencial): `novoNível = nívelAnterior + α ×
         * (médiaDaPartida − nívelAnterior)`. α = 0.2 pondera as últimas ~5 partidas (1/α) sem deixar uma única
         * partida muito boa ou muito ruim sacudir o nível de uma vez, nem travar o nível no histórico antigo.
         */
        const val LEVEL_SMOOTHING = 0.2
    }
}
