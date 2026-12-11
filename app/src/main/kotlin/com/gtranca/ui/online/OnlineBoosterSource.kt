package com.gtranca.ui.online

import com.gtranca.engine.BoosterCatalog
import com.gtranca.engine.BoosterDef
import com.gtranca.online.client.EconomyApi
import com.gtranca.online.client.MatchSession
import com.gtranca.ui.boosters.BoosterConfirmResult
import com.gtranca.ui.boosters.BoosterSelectionSource
import com.gtranca.ui.boosters.BoosterSourceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** O resultado de uma tentativa de Seguir, como chega pelo laço de [OnlineTableDriver.connect] (§17.3/§18.3). */
sealed interface BoosterOutcomeEvent {
    data class Confirmed(val boosters: List<String>) : BoosterOutcomeEvent
    data class Failed(val message: String) : BoosterOutcomeEvent
}

/**
 * [BoosterSelectionSource] do seletor online (docs/telas.md 3.19 "Online", §17.3/§18.3/§18.5): lê o saldo do inventário
 * ONLINE da conta (nunca o do aparelho) pela [economy] e manda a escolha pela [session] (`SelectBoosters`, rascunho a
 * cada troca e Seguir). O resultado de uma confirmação não volta direto de [confirm] — chega de fora, em [outcomes],
 * porque é o MESMO laço de eventos de [OnlineTableDriver.connect] (`BoostersConfirmed`/`BoosterConfirmFailed`) que
 * também constrói o condutor da mesa quando este assento confirma a tempo; aqui só se espera o primeiro valor dele
 * depois de mandar o Seguir.
 */
class OnlineBoosterSource(
    private val session: MatchSession,
    private val economy: EconomyApi,
    private val account: OnlineAccount,
    private val outcomes: Flow<BoosterOutcomeEvent>,
    /** Mostrada se [session] não tiver conexão agora ao tentar o Seguir (antes de qualquer resposta do servidor). */
    private val networkErrorMessage: String,
    override val catalog: List<BoosterDef> = BoosterCatalog.DEFAULT,
) : BoosterSelectionSource {

    /**
     * §17.2/§18.5 (06/12/2026): pré-preenche com a marcação feita na guia Online do Inventário (3.18), guardada
     * NA CONTA — nunca a marcação local do aparelho (essa é só para o jogo contra robôs/multijogador local, §17.3).
     * Uma falha ao ler qualquer uma das duas (saldo ou marcação) não atrasa nem trava a entrada na mesa: o seletor
     * abre sem nada marcado.
     */
    override suspend fun load(): BoosterSourceState {
        val quantities = try {
            account.callWith(economy) { api, guest -> api.economyState(guest.token, guest.id) }.inventory
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
        val marked = try {
            account.callWith(economy) { api, guest -> api.boosterLoadout(guest.token, guest.id) }.boosterIds
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        return BoosterSourceState(quantities, marked.filter { (quantities[it] ?: 0) > 0 })
    }

    /**
     * §17.2/§18.3 (09/12/2026): manda o rascunho à sessão (prazo) **e** grava na marcação online da conta, best-effort
     * — uma falha ao gravar na conta não atrapalha o rascunho da sessão, que é quem garante a seleção contra o prazo.
     */
    override suspend fun draft(boosters: List<String>) {
        session.selectBoosters(boosters, final = false)
        try {
            account.callWith(economy) { api, guest -> api.setBoosterLoadout(guest.token, guest.id, boosters) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Falha de rede/servidor: a marcação online continua a de antes; a sessão já tem o rascunho certo.
        }
    }

    /**
     * A escuta de [outcomes] é registrada ([CoroutineStart.UNDISPATCHED], já inscrita antes de [confirm] continuar) antes
     * do Seguir ser mandado, para nunca perder a resposta que chegaria entre o envio e o início da escuta; sem conexão
     * agora, a falha é injetada direto, sem esperar nada do servidor.
     */
    override suspend fun confirm(boosters: List<String>): BoosterConfirmResult = coroutineScope {
        val result = CompletableDeferred<BoosterOutcomeEvent>()
        val listening = launch(start = CoroutineStart.UNDISPATCHED) { outcomes.collect { result.complete(it) } }
        if (!session.selectBoosters(boosters, final = true)) result.complete(BoosterOutcomeEvent.Failed(networkErrorMessage))
        val event = result.await()
        listening.cancel()
        when (event) {
            is BoosterOutcomeEvent.Confirmed -> BoosterConfirmResult.Ok(event.boosters)
            is BoosterOutcomeEvent.Failed -> BoosterConfirmResult.Failed(event.message)
        }
    }
}

/**
 * [BoosterSelectionSource] do seletor reaberto NO MEIO DO JOGO online (§17.3/§18.3 11/12/2026, "Alterar boosters" na
 * ficha "Seus boosters"): igual ao [OnlineBoosterSource] por fora (mesmo botão Inventário, mesma marcação da conta
 * compartilhada — pedido do usuário 11/12/2026) — só muda a 1ª leitura, que grava [currentBoosters] (o que está
 * **equipado agora**, igual à `LocalBoosterSource(preseed=...)` do jogo contra robôs) na marcação da conta em vez de
 * lê-la de lá; dali em diante a marcação e os nichos andam juntos como sempre (nicho vazio → Inventário → marcar →
 * volta preenchido). Sem prazo ([draft] grava na marcação, mas não manda rascunho à sessão: nada na mesa espera esta
 * troca). [confirm] manda `UpdateBoosters` e espera a resposta em [outcomes] ([OnlineTableDriver.boosterUpdateOutcomes]),
 * mesmo padrão de [OnlineBoosterSource.confirm].
 */
class OnlineBoosterUpdateSource(
    private val session: MatchSession,
    private val economy: EconomyApi,
    private val account: OnlineAccount,
    private val outcomes: Flow<BoosterUpdateOutcome>,
    private val currentBoosters: List<String>,
    /** Mostrada se [session] não tiver conexão agora ao tentar confirmar (antes de qualquer resposta do servidor). */
    private val networkErrorMessage: String,
    override val catalog: List<BoosterDef> = BoosterCatalog.DEFAULT,
) : BoosterSelectionSource {

    private var seeded = false

    override suspend fun load(): BoosterSourceState {
        val quantities = try {
            account.callWith(economy) { api, guest -> api.economyState(guest.token, guest.id) }.inventory
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
        if (!seeded) {
            seeded = true
            try {
                account.callWith(economy) { api, guest -> api.setBoosterLoadout(guest.token, guest.id, currentBoosters) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Falha de rede/servidor: segue com a marcação que já estava na conta.
            }
        }
        val marked = try {
            account.callWith(economy) { api, guest -> api.boosterLoadout(guest.token, guest.id) }.boosterIds
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            currentBoosters
        }
        return BoosterSourceState(quantities, marked)
    }

    /** §17.2 (09/12/2026): grava na marcação online da conta, best-effort — sem rascunho na sessão (sem prazo aqui). */
    override suspend fun draft(boosters: List<String>) {
        try {
            account.callWith(economy) { api, guest -> api.setBoosterLoadout(guest.token, guest.id, boosters) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Falha de rede/servidor: a marcação online continua a de antes.
        }
    }

    override suspend fun confirm(boosters: List<String>): BoosterConfirmResult = coroutineScope {
        val result = CompletableDeferred<BoosterUpdateOutcome>()
        val listening = launch(start = CoroutineStart.UNDISPATCHED) { outcomes.collect { result.complete(it) } }
        if (!session.updateBoosters(boosters)) result.complete(BoosterUpdateOutcome.Failed(networkErrorMessage))
        val event = result.await()
        listening.cancel()
        when (event) {
            is BoosterUpdateOutcome.Ok -> BoosterConfirmResult.Ok(event.boosters)
            is BoosterUpdateOutcome.Failed -> BoosterConfirmResult.Failed(event.message)
        }
    }
}
