package com.gtranca.online.lobby

import com.gtranca.online.contracts.XpLevelView
import javax.sql.DataSource

/** Onde os niveis de XP do servidor (Fase 5, docs/plano-xp.md) e os jogos ja contabilizados sao gravados. */
interface XpPersistence {
    data class StoredLevel(val accountId: String, val mediumLevel: Double?, val hardLevel: Double?)

    fun loadAll(): List<StoredLevel>
    fun save(level: StoredLevel)

    /** `false` = (conta, matchId) ja estava gravado (relato repetido, nova tentativa de rede); nada foi inserido. */
    fun insertMatch(accountId: String, matchId: String, atMs: Long): Boolean
}

class PostgresXpPersistence(private val db: DataSource) : XpPersistence {
    override fun loadAll(): List<XpPersistence.StoredLevel> = db.connection.use { c ->
        c.prepareStatement("SELECT conta_id, nivel_medio, nivel_dificil FROM lobby.xp_online").executeQuery().use { rs ->
            buildList {
                while (rs.next()) {
                    val medio = rs.getObject(2) as? Double
                    val dificil = rs.getObject(3) as? Double
                    add(XpPersistence.StoredLevel(rs.getString(1), medio, dificil))
                }
            }
        }
    }

    override fun save(level: XpPersistence.StoredLevel) {
        db.connection.use { c ->
            c.prepareStatement(
                "INSERT INTO lobby.xp_online (conta_id, nivel_medio, nivel_dificil) VALUES (?, ?, ?) " +
                    "ON CONFLICT (conta_id) DO UPDATE SET nivel_medio = EXCLUDED.nivel_medio, nivel_dificil = EXCLUDED.nivel_dificil",
            ).use { st ->
                st.setString(1, level.accountId)
                st.setObject(2, level.mediumLevel)
                st.setObject(3, level.hardLevel)
                st.executeUpdate()
            }
        }
    }

    override fun insertMatch(accountId: String, matchId: String, atMs: Long): Boolean = db.connection.use { c ->
        c.prepareStatement(
            "INSERT INTO lobby.xp_online_jogo (conta_id, jogo_id, registrado_em) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
        ).use { st ->
            st.setString(1, accountId)
            st.setString(2, matchId)
            st.setLong(3, atMs)
            st.executeUpdate() == 1
        }
    }
}

/**
 * Nivel de desempenho no SERVIDOR (Fase 5, docs/plano-xp.md): so Jogos online, verificados pelo game-service (o
 * cliente nunca e confiado, §18.3) - um dado DIFERENTE e SEPARADO do nivel local do aparelho (`:data`,
 * `XpRepository.kt`); os dois NUNCA se somam (decisao do usuario, 01/12/2026, "Fronteira de confianca" em
 * `docs/plano-xp.md`). Mesma media movel exponencial do app local (alfa = 0,2) e mesma regra de estrelas,
 * documentadas so uma vez aqui para as duas implementacoes nao divergirem sem ninguem notar (risco registrado no
 * plano).
 *
 * Cache em memoria, com copia duravel quando ha [persistence] (mesmo esquema do resto do lobby, ex.
 * [FriendRegistry]); sem ela, so memoria (desenvolvimento e testes rapidos).
 */
class XpRegistry(
    private val persistence: XpPersistence? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Level(var medium: Double? = null, var hard: Double? = null)

    private val levels = HashMap<String, Level>()

    /** Deduplicacao do relato (conta, matchId); com [persistence], a tabela e quem decide entre reinicios do pod -
     * isto so evita uma chamada ao banco por relato repetido dentro do mesmo pod. */
    private val recordedMatches = HashMap<String, MutableSet<String>>()

    init {
        persistence?.loadAll()?.forEach { levels[it.accountId] = Level(it.mediumLevel, it.hardLevel) }
    }

    /**
     * Reporta as notas de um Jogo online terminado (game -> lobby, §18.3). Ignora silenciosamente (sem mudar
     * nada) um relato repetido do MESMO [matchId] para a MESMA conta - a chamada idempotente de uma tentativa de
     * rede que o game-service ja tinha feito com sucesso antes.
     */
    @Synchronized
    fun report(accountId: String, matchId: String, medium: List<Double>, hard: List<Double>) {
        val seen = recordedMatches.getOrPut(accountId) { linkedSetOf() }
        if (matchId in seen) return
        if (persistence != null && !persistence.insertMatch(accountId, matchId, clock())) return
        seen += matchId
        val level = levels.getOrPut(accountId) { Level() }
        if (medium.isNotEmpty()) level.medium = nextLevel(level.medium, medium.average())
        if (hard.isNotEmpty()) level.hard = nextLevel(level.hard, hard.average())
        persistence?.save(XpPersistence.StoredLevel(accountId, level.medium, level.hard))
    }

    /** §18.1 "Excluir a conta": so a memoria; o banco e com o [AccountEraser]. */
    @Synchronized
    fun forget(accountId: String) {
        levels.remove(accountId)
        recordedMatches.remove(accountId)
    }

    @Synchronized
    fun levelOf(accountId: String): XpLevelView {
        val level = levels[accountId]
        return XpLevelView(level?.medium, level?.hard, stars(level?.medium, level?.hard))
    }

    companion object {
        /**
         * Mesmo peso de `XpRepository.kt` (`:data`, `LEVEL_SMOOTHING`): `novoNivel = nivelAnterior + alfa x
         * (mediaDoJogo - nivelAnterior)`. Documentado so aqui e la; divergir sem atualizar os dois e o risco
         * registrado em `docs/plano-xp.md` (Fase 5, "Riscos").
         */
        const val LEVEL_SMOOTHING = 0.2

        fun nextLevel(previous: Double?, average: Double): Double =
            previous?.let { it + LEVEL_SMOOTHING * (average - it) } ?: average

        /**
         * Mesma regra de `XpState.stars` (`:data`) - ver `docs/plano-xp.md` Fase 5, "Riscos" (as duas podem
         * divergir sem ninguem notar, por nao haver um modulo compartilhado entre app e servidor).
         */
        fun stars(mediumLevel: Double?, hardLevel: Double?): Int? {
            if (mediumLevel == null && hardLevel == null) return null
            if (hardLevel != null && hardLevel > 95.0) return 3
            if (mediumLevel != null && mediumLevel > 75.0 && (hardLevel == null || mediumLevel > hardLevel)) return 2
            return 1
        }
    }
}
