package com.gtranca.online.game

import com.gtranca.online.contracts.AbandonReason
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.CreateMatchRequest
import com.gtranca.online.contracts.GameEndReason
import com.gtranca.online.contracts.INTERNAL_SECRET_HEADER
import com.gtranca.online.contracts.MatchOutcome
import com.gtranca.online.contracts.MatchResultReport
import com.gtranca.online.contracts.MatchResultSeat
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.SeatSpec
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import org.flywaydb.core.Flyway
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import javax.sql.DataSource

/** Resumo de um jogo terminado para o historico (§18.10): sem cartas nem jogadas; o convidado vai sem nome nem id. */
internal fun matchResult(matchId: String, tableId: String, req: CreateMatchRequest, end: MatchEnd): MatchResultReport {
    // "Todos desconectados" nao e ninguem saindo: a mesa e destruida sem culpado (§18.4).
    val left = end.abandonments.filter { it.reason != AbandonReason.TODOS_DESCONECTADOS }.map { it.seat }.toSet()
    val annulled = end.reason == GameEndReason.ENCERRADO_PELO_OPERADOR || end.reason == GameEndReason.ERRO
    val seats = req.seats.mapIndexed { i, spec ->
        val side = end.seatSides[i]
        when (spec) {
            is SeatSpec.Robot -> MatchResultSeat(side, robot = spec.profile, robotLevel = spec.level)
            is SeatSpec.Human -> {
                val account = spec.guestId.takeIf(AccountLimits::isAccountId)
                MatchResultSeat(
                    side, accountId = account, name = spec.name.takeIf { account != null },
                    outcome = when {
                        annulled -> MatchOutcome.SEM_RESULTADO
                        i in left -> MatchOutcome.DERROTA
                        end.winnerSide == null -> MatchOutcome.SEM_RESULTADO
                        end.winnerSide == side -> MatchOutcome.VITORIA
                        else -> MatchOutcome.DERROTA
                    },
                    abandoned = i in left,
                    cleanCanastas = end.cleanCanastas[side],
                )
            }
        }
    }
    return MatchResultReport(
        matchId = matchId, tableId = tableId, startedMs = end.atEpochMs - end.elapsedMs, endedMs = end.atEpochMs,
        rules = req.rules, reason = end.reason, scores = end.scores, rounds = end.rounds, winnerSide = end.winnerSide, seats = seats,
    )
}

/** Fila duravel dos resumos que o lobby ainda nao confirmou (§18.10). As chamadas bloqueiam e podem falhar. */
interface ResultOutbox {
    /** Repetir o mesmo jogo nao duplica. */
    fun save(report: MatchResultReport)
    fun pending(limit: Int): List<MatchResultReport>
    fun remove(matchId: String)
}

/** Sem banco (`DB_URL` ausente): sobrevive ao lobby fora do ar, mas nao a uma queda deste servico. */
class InMemoryResultOutbox : ResultOutbox {
    private val rows = LinkedHashMap<String, MatchResultReport>()

    @Synchronized
    override fun save(report: MatchResultReport) {
        rows.putIfAbsent(report.matchId, report)
    }

    @Synchronized
    override fun pending(limit: Int): List<MatchResultReport> = rows.values.take(limit)

    @Synchronized
    override fun remove(matchId: String) {
        rows.remove(matchId)
    }
}

/**
 * Fila no mesmo Postgres dos outros servicos, no schema proprio `game`. A migracao roda no primeiro uso, e nao na subida:
 * com o banco fora do ar as partidas funcionam e so o resumo espera.
 */
class PostgresResultOutbox(private val db: DataSource, private val clock: () -> Long = System::currentTimeMillis) : ResultOutbox {
    private val log = LoggerFactory.getLogger(PostgresResultOutbox::class.java)
    private var migrated = false

    @Synchronized
    private fun ready(): DataSource {
        if (!migrated) {
            Flyway.configure().dataSource(db)
                .schemas(SCHEMA).defaultSchema(SCHEMA).createSchemas(true)
                .table("flyway_game_history").locations("classpath:db/game")
                .load().migrate()
            migrated = true
        }
        return db
    }

    override fun save(report: MatchResultReport) = ready().connection.use { c ->
        c.prepareStatement("INSERT INTO game.resultado_pendente (jogo_id, dados, criado_ms) VALUES (?, ?, ?) ON CONFLICT DO NOTHING").use { st ->
            st.setString(1, report.matchId)
            st.setString(2, OnlineJson.encodeToString(MatchResultReport.serializer(), report))
            st.setLong(3, clock())
            st.executeUpdate()
        }
        Unit
    }

    override fun pending(limit: Int): List<MatchResultReport> = ready().connection.use { c ->
        c.prepareStatement("SELECT jogo_id, dados FROM game.resultado_pendente ORDER BY criado_ms, jogo_id LIMIT ?").use { st ->
            st.setInt(1, limit)
            st.executeQuery().use { rs ->
                buildList {
                    while (rs.next()) {
                        // Uma linha ilegivel nao pode segurar as outras; ela fica na tabela para o operador.
                        try {
                            add(OnlineJson.decodeFromString(MatchResultReport.serializer(), rs.getString(2)))
                        } catch (e: IllegalArgumentException) {
                            log.error("Resumo ilegivel na fila jogo={}: {}", rs.getString(1), e.javaClass.simpleName)
                        }
                    }
                }
            }
        }
    }

    override fun remove(matchId: String) = ready().connection.use { c ->
        c.prepareStatement("DELETE FROM game.resultado_pendente WHERE jogo_id = ?").use { st ->
            st.setString(1, matchId)
            st.executeUpdate()
        }
        Unit
    }

    companion object {
        const val SCHEMA = "game"

        fun connect(url: String, user: String, password: String): HikariDataSource = HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = url
                username = user
                this.password = password
                maximumPoolSize = 2
                poolName = "game"
                connectionTimeout = 5_000
                initializationFailTimeout = -1 // o banco pode subir depois
            },
        )
    }
}

/** O lobby nao confirmou o resumo (fora do ar, segredo errado, versao antiga...). */
class ResultDeliveryException(message: String) : RuntimeException(message)

/** Entrega o resumo ao lobby; so volta normalmente se ele confirmou que gravou. */
fun interface ResultClient {
    suspend fun deliver(report: MatchResultReport)
}

/** HTTP interno com o segredo compartilhado, igual a [HttpXpClient]. */
class HttpResultClient(private val baseUrl: String, private val secret: String?) : ResultClient {
    private val client by lazy {
        HttpClient(CIO) {
            install(HttpTimeout) {
                requestTimeoutMillis = 5_000
                connectTimeoutMillis = 2_000
            }
        }
    }

    override suspend fun deliver(report: MatchResultReport) {
        if (secret.isNullOrBlank()) throw ResultDeliveryException("segredo interno nao configurado")
        val response = try {
            client.post("${baseUrl.trimEnd('/')}/internal/matches/result") {
                header(INTERNAL_SECRET_HEADER, secret)
                contentType(ContentType.Application.Json)
                setBody(OnlineJson.encodeToString(MatchResultReport.serializer(), report))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ResultDeliveryException("lobby inacessivel: ${e::class.simpleName}")
        }
        val code = response.status.value
        if (code !in 200..299) throw ResultDeliveryException("lobby respondeu $code")
    }
}

/**
 * Leva os resumos ate o lobby sem perder nenhum (§18.10): grava na fila, entrega e so entao apaga. Um laco so, fora do
 * ator da partida. Tenta para sempre, com espera crescente; ao subir, entrega o que ficou da execucao anterior. Entregar
 * duas vezes nao faz mal: o lobby ignora o jogo repetido.
 */
class ResultSender(
    private val outbox: ResultOutbox,
    private val client: ResultClient,
    private val firstRetryMs: Long = 1_000,
    private val maxRetryMs: Long = 60_000,
) {
    private val log = LoggerFactory.getLogger(ResultSender::class.java)

    /** Ainda nao gravados na fila (o banco pode estar fora do ar). */
    private val unsaved = ConcurrentHashMap<String, MatchResultReport>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Nao bloqueia: pode ser chamado de dentro do ator da partida. */
    fun submit(report: MatchResultReport) {
        unsaved[report.matchId] = report
        wake.trySend(Unit)
    }

    fun start(scope: CoroutineScope) = scope.launch(Dispatchers.IO) {
        var retry = firstRetryMs
        while (isActive) {
            if (round()) {
                retry = firstRetryMs
                wake.receive()
            } else {
                withTimeoutOrNull(retry) { wake.receive() }
                retry = (retry * 2).coerceAtMost(maxRetryMs)
            }
        }
    }

    /** `true` = nada mais a fazer. */
    private suspend fun round(): Boolean {
        var clean = true
        for (report in unsaved.values.toList()) {
            if (attempt("gravar na fila", report.matchId) { runInterruptible { outbox.save(report) } }) {
                unsaved.remove(report.matchId)
            } else {
                clean = false
                // Sem o banco, ainda da para entregar direto: o que importa e chegar ao lobby.
                if (attempt("entregar", report.matchId) { client.deliver(report) }) unsaved.remove(report.matchId)
            }
        }
        var batch: List<MatchResultReport> = emptyList()
        if (!attempt("ler a fila", "-") { batch = runInterruptible { outbox.pending(BATCH) } }) return false
        for (report in batch) {
            val done = attempt("entregar", report.matchId) { client.deliver(report) } &&
                attempt("apagar da fila", report.matchId) { runInterruptible { outbox.remove(report.matchId) } }
            if (done) log.info("Resultado entregue ao lobby jogo={}", report.matchId) else clean = false
        }
        return clean && (batch.size < BATCH || round())
    }

    private suspend fun attempt(what: String, matchId: String, block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("Resultado do jogo: falha ao {} jogo={}: {}", what, matchId, e.message)
        false
    }

    /** Ao desligar: ultima chance de gravar o que ainda esta so na memoria. Bloqueia. */
    fun saveRemaining() {
        try {
            unsaved.values.toList().forEach { r ->
                outbox.save(r)
                unsaved.remove(r.matchId)
            }
        } catch (e: Exception) { // para na 1a falha: cada tentativa com o banco fora do ar demora segundos
            log.error("Resultados perdidos ao desligar jogos={}: {}", unsaved.keys, e.message)
        }
    }

    private companion object {
        const val BATCH = 100
    }
}
