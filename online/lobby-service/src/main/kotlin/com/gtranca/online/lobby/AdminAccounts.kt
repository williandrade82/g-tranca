package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.AdminAccountSummary
import java.util.Locale

/**
 * §18.7: visao de LEITURA das contas para o console de gerenciamento, juntando as sessoes vivas ([GuestRegistry])
 * com as contas de e-mail ([EmailAccountRegistry]) e as criadas com o Google ([GoogleAccountRegistry]), que tem e-mail e
 * data de criacao reais. Nunca expoe o token da sessao nem o hash da senha.
 *
 * O convidado so existe enquanto a sessao esta viva (24 h de inatividade); por isso [AdminAccountSummary.createdMs] fica
 * `null` para ele. [blocks] e INDEPENDENTE desta juncao (§18.7): guarda por id, nao por "conta conhecida aqui".
 */
class AdminAccountDirectory(
    private val guests: GuestRegistry,
    private val emailAccounts: EmailAccountRegistry,
    private val blocks: AccountBlockRegistry,
    private val googleAccounts: GoogleAccountRegistry = GoogleAccountRegistry(),
) {
    private fun merged(): List<AdminAccountSummary> {
        val sessionsById = guests.snapshot().groupBy { it.id }
        val emailById = emailAccounts.snapshot().associateBy { it.id }
        val googleById = googleAccounts.accounts().associateBy { it.accountId }
        return (sessionsById.keys + emailById.keys + googleById.keys).map { id ->
            val sessions = sessionsById[id].orEmpty()
            val latestSession = sessions.maxByOrNull { it.lastUsedMs }
            val lastSeenMs = sessions.maxOfOrNull { it.lastUsedMs }
            val email = emailById[id]
            val blocked = blocks.isBlocked(id)
            when {
                email != null -> AdminAccountSummary(
                    id = id, kind = AccountKind.EMAIL, name = latestSession?.name ?: email.name,
                    email = email.email, createdMs = email.createdMs, lastSeenMs = lastSeenMs, blocked = blocked,
                )
                // Pelo PREFIXO do id, nunca por isAccountId (que vale para G_ e E_ juntos): uma sessao E_ sem
                // entrada em conta_email (banco inconsistente, ou emailAccountPersistence ausente apos um
                // reinicio) continua EMAIL, nunca GOOGLE por exclusao.
                id.startsWith(AccountLimits.GOOGLE_ID_PREFIX) -> AdminAccountSummary(
                    id = id, kind = AccountKind.GOOGLE, name = latestSession?.name ?: googleById[id]?.name.orEmpty(),
                    email = googleById[id]?.email, createdMs = googleById[id]?.createdMs, lastSeenMs = lastSeenMs, blocked = blocked,
                )
                id.startsWith(AccountLimits.EMAIL_ID_PREFIX) -> AdminAccountSummary(
                    id = id, kind = AccountKind.EMAIL, name = latestSession?.name.orEmpty(), lastSeenMs = lastSeenMs, blocked = blocked,
                )
                else -> AdminAccountSummary(
                    id = id, kind = AccountKind.CONVIDADO, name = latestSession?.name.orEmpty(), lastSeenMs = lastSeenMs, blocked = blocked,
                )
            }
        }
    }

    /**
     * Busca por nome ou e-mail (substring, sem distinguir maiuscula/minuscula) ou pelo id exato; `q` vazio lista
     * tudo. Mais recente primeiro (data de criacao quando existe, senao o ultimo uso); `id` como criterio final,
     * para a paginacao ser estavel entre chamadas. @return (total sem paginar, a pagina pedida).
     */
    fun search(query: String, limit: Int, offset: Int): Pair<Int, List<AdminAccountSummary>> {
        val q = query.trim().lowercase(Locale.ROOT)
        val all = merged()
            .filter {
                q.isEmpty() || it.name.lowercase(Locale.ROOT).contains(q) ||
                    it.email?.lowercase(Locale.ROOT)?.contains(q) == true || it.id.lowercase(Locale.ROOT) == q
            }
            .sortedWith(compareByDescending<AdminAccountSummary> { it.createdMs ?: it.lastSeenMs ?: 0L }.thenBy { it.id })
        val page = all.drop(offset.coerceAtLeast(0)).take(limit.coerceIn(1, MAX_LIMIT))
        return all.size to page
    }

    /** A ficha de uma conta, ou `null` se nao existe (nem sessao viva, nem conta) (§18.7). */
    fun detail(id: String): AdminAccountSummary? = merged().firstOrNull { it.id == id }

    companion object {
        const val MAX_LIMIT = 100
    }
}
