package com.gtranca.online.admin

import com.gtranca.online.contracts.AdminAccountDetail
import com.gtranca.online.contracts.AdminAccountsPage
import com.gtranca.online.contracts.AdminDecideReportRequest
import com.gtranca.online.contracts.AdminPreviewTestersPage
import com.gtranca.online.contracts.AdminReportsPage
import com.gtranca.online.contracts.AdminResetPasswordResponse
import com.gtranca.online.contracts.AdminStatsDto
import com.gtranca.online.contracts.AdminTablesPage
import com.gtranca.online.contracts.AdminUpdatePreviewTesterRequest
import com.gtranca.online.contracts.PlayerEventDto
import com.gtranca.online.contracts.PreviewTesterStatus
import com.gtranca.online.contracts.ReportStatus
import com.gtranca.online.contracts.TableView

/**
 * Base de teste para [LobbyAdminGateway] (Sec18.7): cada metodo nao sobrescrito erra se chamado, pra deixar
 * claro, em cada teste, o que ele espera (ou nao espera) usar do gateway - sem repetir os 9 metodos em todo
 * `object : LobbyAdminGateway { ... }`.
 */
open class FakeLobbyAdminGateway : LobbyAdminGateway {
    override suspend fun stats(): AdminStatsDto = error("nao usado neste teste")
    override suspend fun searchAccounts(query: String, limit: Int, offset: Int): AdminAccountsPage = error("nao usado neste teste")
    override suspend fun accountDetail(id: String): AdminAccountDetail? = error("nao usado neste teste")
    // ": Unit" explicito: sem isso o Kotlin infere o tipo de retorno a partir de "error(...)" (Nothing), e
    // qualquer classe que sobrescrever de novo com um corpo de verdade (retorno Unit) deixa de compilar.
    override suspend fun block(id: String, reason: String?): Unit = error("nao usado neste teste")
    override suspend fun unblock(id: String): Unit = error("nao usado neste teste")
    override suspend fun revokeSessions(id: String): Int = error("nao usado neste teste")
    override suspend fun resetPassword(id: String): AdminResetPasswordResponse? = error("nao usado neste teste")
    override suspend fun tables(limit: Int, offset: Int): AdminTablesPage = error("nao usado neste teste")
    override suspend fun tableDetail(id: String): TableView? = error("nao usado neste teste")
    override suspend fun closeTable(id: String, reason: String?): TableView? = error("nao usado neste teste")
    override suspend fun previewTesters(status: PreviewTesterStatus?, limit: Int, offset: Int): AdminPreviewTestersPage = error("nao usado neste teste")
    override suspend fun updatePreviewTester(id: Long, request: AdminUpdatePreviewTesterRequest): PreviewTesterUpdate = error("nao usado neste teste")

    override suspend fun reports(status: ReportStatus, limit: Int, offset: Int): AdminReportsPage = AdminReportsPage(0, 0, emptyList())
    override suspend fun decideReport(id: Long, request: AdminDecideReportRequest): ReportDecision = error("nao usado neste teste")

    // O EmailWorker sempre pergunta pelos eventos: sem sobrescrever, nunca ha nenhum.
    override suspend fun playerEvents(limit: Int): List<PlayerEventDto> = emptyList()
    override suspend fun ackPlayerEvents(ids: List<Long>) = Unit
}
