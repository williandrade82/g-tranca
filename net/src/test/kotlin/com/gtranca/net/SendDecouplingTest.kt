package com.gtranca.net

import com.gtranca.engine.model.GameMode
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * §16.15 o envio físico (o que pode demorar de verdade no Nearby) não compete pela trava da sessão: um enlace lento
 * para entregar não deve travar a tela de ninguém — nem a do anfitrião, nem a dos outros convidados (achado numa
 * investigação de regressão, 26/12/2026: a tela travava por alguns segundos ao começar o jogo com todos conectados,
 * porque `broadcastLocked` mandava o `GameStarted` a cada convidado, um de cada vez, com a trava da sessão presa até
 * cada envio voltar do transporte).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SendDecouplingTest {

    @Test
    fun `§16_15 um envio preso no anfitriao nao trava o processamento de mensagens de outros convidados`() = runTest {
        val network = MemoryNetwork()
        val plan = planFor(GameMode.DUPLAS, mapOf(1 to "Ana", 2 to "Bia"))
        val hostTransport = network.transport()
        val host = HostSession(hostTransport, "m", testRules(GameMode.DUPLAS), "Anfitrião", plan = plan)
        host.open(sessionScope)
        val ana = GuestSession(network.transport(), "Ana").also { it.join(sessionScope, "m", inviteKey = "k1") }
        val bia = GuestSession(network.transport(), "Bia").also { it.join(sessionScope, "m", inviteKey = "k2") }
        advanceUntilIdle()
        ana.status.value shouldBe GuestStatus.Playing

        // O envio físico do anfitrião (qualquer um) fica preso por 10 s, como um `sendPayload` pendurado no serviço
        // do Google (§16.15); sem a trava liberada, nada mais do anfitrião andaria enquanto isso.
        network.delaySend(hostTransport.id, 10_000)
        ana.rename("Ana Maria")
        runCurrent()
        bia.rename("Bia Maria")
        runCurrent()
        // Mesmo com os envios de saída do anfitrião pendurados (os 10 s ainda não passaram), o laço de eventos
        // processou as duas mensagens: a contabilidade da sessão nunca espera o envio físico terminar.
        host.roster.value.map { it.name } shouldContainExactly listOf("Anfitrião", "Ana Maria", "Bia Maria")

        // E as mensagens presas realmente saem depois, quando o atraso acaba (nada se perde: só ficou na fila).
        advanceTimeBy(10_001)
        advanceUntilIdle()
        ana.roster.value.map { it.name } shouldContainExactly listOf("Anfitrião", "Ana Maria", "Bia Maria")
        bia.roster.value.map { it.name } shouldContainExactly listOf("Anfitrião", "Ana Maria", "Bia Maria")
    }

    @Test
    fun `§16_15 o Pronto do recrutado nao espera a mesa ser reanunciada`() = runTest {
        val network = MemoryNetwork()
        val real = network.transport()
        // Anunciar demora 2,4 s, como no rádio real.
        val slow = object : LocalTransport by real {
            override suspend fun advertise(advert: TableAdvert) {
                delay(2_400)
                real.advertise(advert)
            }
        }
        val host = HostSession(slow, "m", testRules(GameMode.DUPLAS), "Anfitrião", plan = planFor(GameMode.DUPLAS, mapOf(1 to "Ana")))
        host.open(sessionScope)
        val ana = GuestSession(network.transport(), "Ana").also { it.join(sessionScope, "m", inviteKey = "k1") }
        // Só o "Prepare-se!" (1,5 s) e a conferência seguinte, sem os 2,4 s do anúncio.
        advanceTimeBy(2_000)
        ana.status.value shouldBe GuestStatus.Playing
        advanceUntilIdle()
    }
}
