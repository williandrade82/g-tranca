package com.gtranca.online.admin

import com.gtranca.online.contracts.AdminAccountSummary
import com.gtranca.online.contracts.AdminConfigFieldDto
import com.gtranca.online.contracts.AdminConfigSource
import com.gtranca.online.contracts.AdminMigrationDto
import com.gtranca.online.contracts.AdminShopConfigHistoryEntryDto
import com.gtranca.online.contracts.PreviewTesterStatus
import com.gtranca.online.contracts.ReportStatus
import com.gtranca.online.contracts.TableView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.slf4j.LoggerFactory

/**
 * GET /admin/dashboard (leitor+): tela Painel (docs/telas-admin-web.md), com o resumo de cada aba.
 *
 * Todo campo nulo quer dizer "a origem nao respondeu ou nao esta configurada" (ver `admin.gateway` no log): o
 * admin-web mostra "indisponivel" naquele bloco, nunca um numero inventado, e os outros blocos continuam.
 * [team] tambem fica nulo para quem nao e administrador, que nao tem a tela Equipe.
 */
@Serializable
data class DashboardResponse(
    val services: List<ServiceHealthInfo>,
    val playersOnline: Int? = null,
    val tablesOpen: Int? = null,
    val tablesInGame: Int? = null,
    val matchesEndedLastHour: Int? = null,
    val grafanaUrl: String? = null,
    val lokiUrl: String? = null,
    val accounts: DashboardAccounts? = null,
    val tables: List<TableView>? = null,
    val migrations: DashboardMigrations? = null,
    val shop: DashboardShop? = null,
    val testers: Map<PreviewTesterStatus, Int>? = null,
    /** Denuncias esperando decisao (Sec18.14). */
    val reportsWaiting: Int? = null,
    val email: DashboardEmail? = null,
    val audit: List<AuditEntryResponse>? = null,
    val team: Map<Role, Int>? = null,
)

/** [total] inclui os convidados com sessao viva, como a tela Contas; [recent] = cadastros mais recentes. */
@Serializable
data class DashboardAccounts(val total: Int, val recent: List<AdminAccountSummary>)

@Serializable
data class DashboardMigrations(val total: Int, val recent: List<AdminMigrationDto>)

/** [adjustedOffers] = ofertas com preco ou quantidade diferente do padrao do jogo. */
@Serializable
data class DashboardShop(
    val offers: Int, val adjustedOffers: Int, val dailyGain: AdminConfigFieldDto, val lastChange: AdminShopConfigHistoryEntryDto? = null,
)

@Serializable
data class DashboardEmail(val status: EmailStatusResponse, val templates: Int, val campaigns: List<CampaignDto>)

private const val RECENT = 5

private val log = LoggerFactory.getLogger("admin.gateway")

/** Um bloco do Painel: se a origem falhar, so ele fica nulo. */
private suspend fun <T> section(name: String, block: suspend () -> T?): T? = try {
    withContext(Dispatchers.IO) { block() }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    log.warn("bloco {} indisponivel (GET /admin/dashboard): {}", name, e.message)
    null
}

/** Consulta tudo em paralelo: o Painel demora o tempo da origem mais lenta, nao a soma. */
internal suspend fun loadDashboard(deps: AdminDeps, role: Role): DashboardResponse = coroutineScope {
    val lobby = deps.lobbyAdmin
    val economy = deps.economyAdmin
    val services = deps.healthTargets.map { target -> async { deps.healthGateway.check(target) } }
    val stats = async { section("numeros") { lobby?.stats() } }
    val accounts = async { section("contas") { lobby?.searchAccounts("", RECENT, 0)?.let { DashboardAccounts(it.total, it.accounts) } } }
    val tables = async { section("mesas") { lobby?.tables(RECENT, 0)?.tables } }
    val testers = async { section("testadores") { lobby?.previewTesters(null, 1, 0)?.counts } }
    val reports = async { section("denuncias") { lobby?.reports(ReportStatus.ESPERANDO, 1, 0)?.waiting } }
    val migrations = async { section("migracoes") { economy?.migrations(RECENT, 0)?.let { DashboardMigrations(it.total, it.migrations) } } }
    val shop = async {
        section("loja") {
            economy?.let {
                val config = it.shopConfig()
                val adjusted = config.offers.count { o -> o.price.source == AdminConfigSource.OVERRIDE || o.quantity.source == AdminConfigSource.OVERRIDE }
                DashboardShop(config.offers.size, adjusted, config.dailyGain, it.shopConfigHistory(1, 0).entries.firstOrNull())
            }
        }
    }
    val email = async {
        section("comunicacao") {
            DashboardEmail(deps.emailStore.status(), deps.emailStore.templates(1, 0).first, deps.emailStore.listCampaigns(RECENT, 0).second)
        }
    }
    val audit = async { section("auditoria") { deps.auditLog.list(RECENT, 0).second.map { it.toResponse() } } }
    val team = async { if (role == Role.ADMINISTRADOR) section("equipe") { deps.store.countByRole() } else null }

    val numbers = stats.await()
    DashboardResponse(
        services = services.awaitAll(),
        playersOnline = numbers?.playersOnline,
        tablesOpen = numbers?.tablesOpen,
        tablesInGame = numbers?.tablesInGame,
        matchesEndedLastHour = numbers?.matchesEndedLastHour,
        grafanaUrl = deps.grafanaUrl,
        lokiUrl = deps.lokiUrl,
        accounts = accounts.await(),
        tables = tables.await(),
        migrations = migrations.await(),
        shop = shop.await(),
        testers = testers.await(),
        reportsWaiting = reports.await(),
        email = email.await(),
        audit = audit.await(),
        team = team.await(),
    )
}
