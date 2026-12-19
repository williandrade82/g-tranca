package com.gtranca.online.lobby

import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableState

/** Erro de regra de negocio ou de entrada, ja com codigo tipado, mensagem em pt-BR e status HTTP. */
class LobbyException(val code: ErrorCode, override val message: String, val status: Int) : RuntimeException(message) {
    fun toApiError() = ApiError(code, message)
}

fun lobbyError(code: ErrorCode, message: String, status: Int): Nothing = throw LobbyException(code, message, status)

data class Guest(val id: String, val name: String)

sealed interface Seat {
    data object Vago : Seat
    data class Humano(val guestId: String, val name: String) : Seat
    /** Robo (§14.5): o personagem e sorteado ao iniciar. */
    data class Robo(val profile: BotProfile, val level: BotLevel) : Seat
}

/**
 * Convite de mesa pendente (§18.9): [toAccountId] so ve a mesa/lugar se [Table.state] continuar ABERTA e o
 * [seat] continuar [Seat.Vago] no momento da consulta (ver [LobbyService.pendingInvites]) - por isso nao e
 * preciso apagar a linha quando o lugar muda de ocupante por outro caminho: ela so fica invisivel.
 */
data class TableInvite(
    val id: String,
    val seat: Int,
    val toAccountId: String,
    val fromAccountId: String,
    val fromName: String,
    val createdMs: Long,
)

/** Mesa imutavel; cada acao produz uma copia (o [TableStore] garante a atomicidade). */
data class Table(
    val id: String,
    /** `null` = sem anfitriao (mesa vazia, ou ninguem conectado pode assumir, §18.2). */
    val host: Guest?,
    val rules: TableRules,
    val seats: List<Seat>,
    val state: TableState,
    val lastActivityMs: Long,
    /** Passagem ao game-service em andamento: a mesa segue ABERTA mas nada mais muda (ver [LobbyService.beginStart]). */
    val starting: Boolean = false,
    val createdMs: Long = lastActivityMs,
    /** Nome amigável (§18.2). */
    val name: String = "",
    /** Humanos sentados, na ordem em que entraram: base do anfitriao e da sucessao (§18.2). */
    val entryOrder: List<String> = emptyList(),
    /** Lugares que [LobbyService.beginStart] preencheu com robos (desfeitos se a partida nao for criada). */
    val robotFilled: Set<Int> = emptySet(),
    /** Em jogo: humanos conectados segundo o game-service. */
    val connected: Set<String> = emptySet(),
    /** Em jogo: humanos que abandonaram (robo no lugar, sem volta, §18.4). */
    val abandoned: Set<String> = emptySet(),
    /** Convites de mesa pendentes (§18.9), filtrados dinamicamente ao listar (ver [TableInvite]). */
    val invites: List<TableInvite> = emptyList(),
    /**
     * `true` = mesa do pool mantido pelo servidor (ver [LobbyService.openServerTable]); `false` = mesa criada por um
     * jogador (§18.2, 09/12/2026, [LobbyService.createTable]). Default `true` para toda mesa gravada antes deste
     * campo existir (so havia mesa do servidor). So uma mesa `openedByServer` fica ABERTA e vazia (reciclavel pelo
     * pool, ver [LobbyService.sweep]/[Table.vacate]); a mesa de um jogador se ENCERRA sozinha quando esvazia.
     */
    val openedByServer: Boolean = true,
) {
    fun seatOf(guestId: String): Int = seats.indexOfFirst { it is Seat.Humano && it.guestId == guestId }
    fun touched(now: Long) = copy(lastActivityMs = now)
}

/**
 * Armazenamento das mesas. Nesta fase so existe a versao em MEMORIA (perde tudo ao reiniciar o pod);
 * a interface permite trocar por Postgres sem mexer nas regras.
 */
interface TableStore {
    /** Insere se o id nao estiver em uso por uma mesa nao encerrada. Mesa encerrada com o mesmo id e substituida. */
    fun insert(table: Table): Boolean
    fun find(id: String): Table?

    /** Aplica [transform] de forma atomica; null se a mesa nao existe. Excecao de [transform] nao altera nada. */
    fun update(id: String, transform: (Table) -> Table): Table?
    fun removeIf(predicate: (Table) -> Boolean): Int
    fun count(): Int
    fun all(): List<Table>
}

class InMemoryTableStore : TableStore {
    private val tables = HashMap<String, Table>()

    @Synchronized
    override fun insert(table: Table): Boolean {
        val current = tables[table.id]
        if (current != null && current.state != TableState.ENCERRADA) return false
        tables[table.id] = table
        return true
    }

    @Synchronized
    override fun find(id: String): Table? = tables[id]

    @Synchronized
    override fun update(id: String, transform: (Table) -> Table): Table? {
        val current = tables[id] ?: return null
        val next = transform(current)
        tables[id] = next
        return next
    }

    @Synchronized
    override fun removeIf(predicate: (Table) -> Boolean): Int {
        val before = tables.size
        tables.values.removeIf(predicate)
        return before - tables.size
    }

    @Synchronized
    override fun count(): Int = tables.size

    @Synchronized
    override fun all(): List<Table> = tables.values.toList()
}
