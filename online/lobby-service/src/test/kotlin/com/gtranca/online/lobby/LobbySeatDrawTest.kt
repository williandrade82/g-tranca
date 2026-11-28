package com.gtranca.online.lobby

import com.gtranca.online.contracts.BotLevel
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.SeatSpec
import com.gtranca.online.contracts.TableState
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** §18.2 e telas-app 3.23: sortear robos e trocar lugares antes do jogo, em 2 passos como a Selecao offline (3.3). */
class LobbySeatDrawTest {
    private var now = 1_000_000L
    private val service = LobbyService(InMemoryTableStore(), { now }, Random(7))
    private val ana = Guest("a", "Ana")
    private val beto = Guest("b", "Beto")
    private val caio = Guest("c", "Caio")

    private fun codeOf(block: () -> Unit): ErrorCode = shouldThrow<LobbyException> { block() }.code
    private fun openId() = service.list(0).tables.first { it.state == TableState.ABERTA }.id

    @Test
    fun `3_23 sortear robos preenche os vagos com personagens diferentes no nivel da mesa e nao inicia`() {
        val id = openId()
        service.join(ana, id, 0)
        val t = service.fillRobots(ana, id)
        t.state shouldBe TableState.ABERTA
        t.seats.map { it.kind } shouldBe listOf(SeatKind.HUMANO, SeatKind.ROBO, SeatKind.ROBO, SeatKind.ROBO)
        t.seats.drop(1).map { it.profile }.toSet().size shouldBe 3
        t.seats.drop(1).all { it.level == BotLevel.FACIL } shouldBe true
        // de novo: nada vago, nada muda
        service.fillRobots(ana, id) shouldBe t
    }

    @Test
    fun `3_23 so o anfitriao sorteia e troca lugares`() {
        val id = openId()
        service.join(ana, id, 0)
        service.join(beto, id, 1)
        codeOf { service.fillRobots(beto, id) } shouldBe ErrorCode.SEM_PERMISSAO
        codeOf { service.swapSeats(beto, id, 0, 1) } shouldBe ErrorCode.SEM_PERMISSAO
    }

    @Test
    fun `3_23 o anfitriao troca humano com robo e com vago, e o lugar invalido e recusado`() {
        val id = openId()
        service.join(ana, id, 0)
        service.join(beto, id, 1)
        service.removeHuman(ana, id, 1) // libera 1 de novo
        service.join(beto, id, 2)
        service.fillRobots(ana, id) // robos em 1 e 3
        val robot = service.get(ana, id).seats[1]
        var t = service.swapSeats(ana, id, 2, 1)
        t.seats[1].guestId shouldBe "b"
        t.seats[2].profile shouldBe robot.profile
        t = service.swapSeats(ana, id, 0, 3) // o proprio anfitriao tambem troca
        t.seats[3].guestId shouldBe "a"
        t.hostId shouldBe "a"
        service.removeHuman(ana, id, 0).seats[0].kind shouldBe SeatKind.VAGO // robo sorteado sai
        t = service.swapSeats(ana, id, 1, 0) // humano para o vago
        t.seats[0].guestId shouldBe "b"
        t.seats[1].kind shouldBe SeatKind.VAGO
        codeOf { service.swapSeats(ana, id, 0, 9) } shouldBe ErrorCode.LUGAR_INVALIDO
    }

    @Test
    fun `3_23 robo sorteado ocupa o lugar e humano nao entra nele`() {
        val id = openId()
        service.join(ana, id, 0)
        service.fillRobots(ana, id)
        codeOf { service.join(caio, id, 1) } shouldBe ErrorCode.MESA_CHEIA
    }

    @Test
    fun `3_23 iniciar com a mesa ja sorteada usa os robos sorteados e nada muda depois`() {
        val id = openId()
        service.join(ana, id, 0)
        val drawn = service.fillRobots(ana, id).seats.drop(1).map { it.profile }
        val plan = service.beginStart(ana, id)
        plan.seats.drop(1).map { (it as SeatSpec.Robot).profile } shouldBe drawn
        codeOf { service.swapSeats(ana, id, 0, 1) } shouldBe ErrorCode.MESA_JA_INICIADA
        codeOf { service.fillRobots(ana, id) } shouldBe ErrorCode.MESA_JA_INICIADA
        // abortar nao desfaz o que o anfitriao sorteou antes de iniciar
        service.abortStart(id).seats.drop(1).map { it.profile } shouldBe drawn
    }

    @Test
    fun `3_23 sem humanos os robos sorteados saem junto`() {
        val id = openId()
        service.join(ana, id, 0)
        service.fillRobots(ana, id)
        service.leave(ana, id).seats.all { it.kind == SeatKind.VAGO } shouldBe true
    }
}
