package com.gtranca.online.admin

import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.PlayerEventDto
import com.gtranca.online.contracts.PreviewTesterStatus
import com.gtranca.online.contracts.ReportStatus

/** Quem faz parte de um grupo AGORA, lido do lobby-service (dono das contas e das inscricoes de testador). */
class EmailAudience(private val lobby: LobbyAdminGateway?) {
    /** Sec18.14: quantas denuncias esperam decisao. */
    suspend fun reportsWaiting(): Int = lobby?.reports(ReportStatus.ESPERANDO, 1, 0)?.waiting ?: 0

    /** Sem repetidos (vale o primeiro nome achado). @throws LobbyAdminGatewayException se o lobby nao responder. */
    suspend fun members(group: EmailGroup): List<Recipient> {
        val gateway = lobby ?: adminError(ErrorCode.SERVICO_INDISPONIVEL, "Contas e testadores indisponíveis agora. Tente de novo.", 503)
        val found = when (group) {
            EmailGroup.JOGADORES -> players(gateway)
            EmailGroup.TESTADORES -> testers(gateway, null)
            EmailGroup.TESTADORES_PENDENTES -> testers(gateway, PreviewTesterStatus.PENDENTE)
            EmailGroup.TESTADORES_CADASTRADOS -> testers(gateway, PreviewTesterStatus.CADASTRADO)
            EmailGroup.TESTADORES_VERIFICAR -> testers(gateway, PreviewTesterStatus.VERIFICAR)
            EmailGroup.TODOS -> players(gateway) + testers(gateway, null)
        }
        return found.mapNotNull { r -> normalizeEmail(r.email)?.let { Recipient(it, r.name.trim().ifEmpty { "jogador" }) } }.distinctBy { it.email }
    }

    /** Eventos dos gatilhos ainda nao confirmados. @throws LobbyAdminGatewayException se o lobby nao responder. */
    suspend fun events(limit: Int): List<PlayerEventDto> = lobby?.playerEvents(limit).orEmpty()

    suspend fun ackEvents(ids: List<Long>) {
        lobby?.ackPlayerEvents(ids)
    }

    private suspend fun players(gateway: LobbyAdminGateway) =
        allPages { offset -> gateway.searchAccounts("", PAGE, offset).let { it.total to it.accounts } }
            .filter { it.kind == AccountKind.EMAIL && !it.blocked }
            .mapNotNull { a -> a.email?.let { Recipient(it, a.name) } }

    private suspend fun testers(gateway: LobbyAdminGateway, status: PreviewTesterStatus?) =
        allPages { offset -> gateway.previewTesters(status, PAGE, offset).let { it.total to it.testers } }
            .filter { it.status != PreviewTesterStatus.EXCLUIDO }
            .map { Recipient(it.email, it.name) }

    private suspend fun <T> allPages(load: suspend (Int) -> Pair<Int, List<T>>): List<T> = buildList {
        var offset = 0
        while (true) {
            val (total, page) = load(offset)
            addAll(page)
            offset += PAGE
            if (page.isEmpty() || offset >= total) break
        }
    }

    private companion object {
        const val PAGE = 100
    }
}
