package com.gtranca.ui.online

import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.ReportPlayerRequest
import com.gtranca.online.contracts.ReportReason
import com.gtranca.online.contracts.TermsOfUse
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/** §18.14 denunciar (docs/telas-app.md 3.21j) e quem pode usar o online sem o aceite dos termos (3.21i). */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerReportTest {
    private val lobby = FakeLobby()
    private var blocked = 0

    private fun TestScope.report(myId: String = "E_ana"): PlayerReport {
        lobby.guests[myId] = GuestIdentity(myId, "Ana", "tok")
        val settings = FakeSettings(Settings(onlineGuest = OnlineGuest(myId, "Ana", "tok")))
        return PlayerReport(OnlineAccount(lobby, settings) { "Ana" }, this) { blocked++ }
    }

    private val PlayerReport.s get() = state.value

    @Test
    fun `18_14 so envia com um motivo, e o texto e cortado em 300`() = runTest {
        val r = report()
        r.open("E_beto", "Beto")
        r.onSend()
        advanceUntilIdle()
        lobby.reports.size shouldBe 0
        r.onReason(ReportReason.FOTO)
        r.onText("  " + "x".repeat(400))
        r.onSend()
        r.onSend() // toque duplo
        advanceUntilIdle()
        lobby.reports shouldBe listOf("E_ana" to ReportPlayerRequest("E_beto", ReportReason.FOTO, "x".repeat(298)))
        r.s!!.sent shouldBe true
        lobby.calls.count { it == "blockPlayer" } shouldBe 0
        r.onDismiss()
        r.s shouldBe null
        blocked shouldBe 0
    }

    @Test
    fun `18_14 bloquear junto so entre duas contas e fora da partida`() = runTest {
        val r = report()
        r.open("convidado", "Zeca")
        advanceUntilIdle()
        r.s!!.canBlock shouldBe false
        r.open("E_beto", "Beto", offerBlock = false)
        advanceUntilIdle()
        r.s!!.canBlock shouldBe false
        r.open("E_beto", "Beto")
        advanceUntilIdle()
        r.s!!.canBlock shouldBe true
        r.onReason(ReportReason.NOME)
        r.onBlock(true)
        r.onSend()
        advanceUntilIdle()
        lobby.calls.takeLast(2) shouldBe listOf("reportPlayer", "blockPlayer")
        blocked shouldBe 0 // a tela so muda depois de ver "Denuncia enviada"
        r.onDismiss()
        blocked shouldBe 1

        val guest = report("g1")
        guest.open("E_beto", "Beto")
        advanceUntilIdle()
        guest.s!!.canBlock shouldBe false
    }

    @Test
    fun `18_14 erro nao perde o que foi escrito e explica o motivo`() = runTest {
        val r = report()
        r.open("E_beto", "Beto")
        r.onReason(ReportReason.OUTRO)
        r.onText("foi chato")
        mapOf(
            OnlineException(OnlineErrorKind.API, ErrorCode.SEM_PERMISSAO, 403) to OnlineProblem.REPORT_NOT_MET,
            OnlineException(OnlineErrorKind.API, ErrorCode.LIMITE_DE_TAXA, 429) to OnlineProblem.REPORT_TOO_MANY,
            OnlineException(OnlineErrorKind.NETWORK, null, null) to OnlineProblem.NETWORK,
        ).forEach { (error, problem) ->
            lobby.failNext = error
            r.onSend()
            advanceUntilIdle()
            r.s!!.problem shouldBe problem
            r.s!!.text shouldBe "foi chato"
        }
        r.onSend()
        advanceUntilIdle()
        r.s!!.sent shouldBe true
    }

    @Test
    fun `18_14 sem aceitar, so quem ja tem conta alcanca o que e dela`() {
        Settings().onlineAllowed shouldBe false
        Settings(onlineGuest = OnlineGuest("g1", "Ana", "t")).onlineAllowed shouldBe false
        Settings(onlineGuest = OnlineGuest("E_1", "Ana", "t")).run { onlineAllowed shouldBe true; termsAccepted shouldBe false }
        Settings(onlineTerms = TermsOfUse.VERSION).run { onlineAllowed shouldBe true; termsAccepted shouldBe true }
        Settings(onlineTerms = TermsOfUse.VERSION - 1).termsAccepted shouldBe false // versao nova pede de novo
    }
}
