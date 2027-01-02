package com.gtranca.ui.profile

import com.gtranca.data.OnlineCard
import com.gtranca.data.SettingsRepository
import com.gtranca.online.client.EconomyApi
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.ui.online.OnlineAccount
import com.gtranca.ui.online.termsAccepted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Situação da parte "Conta online" do Perfil (docs/telas-app.md 3.6). */
enum class ProfileOnlineStatus {
    /** Ainda lendo o que está guardado no aparelho. */
    LOADING,

    /** Convidado ou nunca entrou: só Entrar / Criar conta. */
    NO_ACCOUNT,

    /** Conta aberta; [ProfileOnlineState.card] traz os dados (`null` = primeira leitura em andamento, ou sem internet). */
    ACCOUNT,

    /** §18.1 o servidor não reconhece mais a sessão da conta. */
    ENDED,
}

data class ProfileOnlineState(
    val status: ProfileOnlineStatus = ProfileOnlineStatus.LOADING,
    val card: OnlineCard? = null,
    /** O servidor não respondeu: os dados são os últimos lidos. */
    val offline: Boolean = false,
)

/**
 * A conta online vista pelo Perfil (§18.1). Usa só a identidade guardada no aparelho: abrir o Perfil nunca cria um
 * convidado e uma sessão vencida aparece na própria tela, sem o aviso de 3.21 (por isso não passa por [OnlineAccount.call]).
 */
class ProfileOnline(
    private val settings: SettingsRepository,
    private val api: LobbyApi,
    private val economy: EconomyApi,
    private val account: OnlineAccount,
    /** Escopo que não morre com a tela: **Salvar** fecha o Perfil antes de o servidor responder. */
    private val background: CoroutineScope,
    /** A foto do Perfil pronta para enviar; `null` = sem foto. */
    private val photo: suspend () -> String?,
) {
    /** O que já se sabe sem internet. */
    suspend fun stored(): ProfileOnlineState {
        val s = settings.settings.first()
        val me = s.onlineGuest
        return if (me == null || !AccountLimits.isAccountId(me.id)) ProfileOnlineState(ProfileOnlineStatus.NO_ACCOUNT)
        else ProfileOnlineState(ProfileOnlineStatus.ACCOUNT, s.onlineCard?.takeIf { it.accountId == me.id })
    }

    /** Lê a conta no servidor, guarda os dados e acerta o nome do Perfil com o dela (§18.1 "Nome"). */
    suspend fun refresh(): ProfileOnlineState {
        val known = stored()
        val me = settings.settings.first().onlineGuest
        if (known.status != ProfileOnlineStatus.ACCOUNT || me == null) return known
        val view = try {
            api.emailAccount(me.token)
        } catch (e: OnlineException) {
            val ended = e.kind == OnlineErrorKind.UNAUTHENTICATED || e.code == ErrorCode.NAO_AUTENTICADO
            return if (ended) ProfileOnlineState(ProfileOnlineStatus.ENDED) else known.copy(offline = true)
        }
        if (settings.settings.first().termsAccepted) attempt { account.syncName(view) }
        // Cada dado por si: a falha de um deixa o último valor lido dele.
        val card = coroutineScope {
            val code = async { attempt { api.friendCode(me.token).code } }
            val level = async { attempt { api.xpLevel(me.token) } }
            val state = async { attempt { economy.economyState(me.token, me.id) } }
            val xp = level.await()
            val read = OnlineCard(
                me.id, view.email, view.confirmed, view.google, view.password,
                balance = state.await()?.balance ?: known.card?.balance,
                friendCode = code.await() ?: known.card?.friendCode,
                stars = if (xp != null) xp.stars else known.card?.stars,
                level = known.card?.level, intoLevel = known.card?.intoLevel ?: 0, levelSize = known.card?.levelSize ?: 0,
            )
            xp?.progress?.let { read.copy(level = it.level, intoLevel = it.intoLevel, levelSize = it.levelSize) } ?: read
        }
        settings.setOnlineCard(card)
        // Saiu da conta com a leitura no ar: vale o que está guardado agora.
        return if (settings.settings.first().onlineGuest?.id == me.id) ProfileOnlineState(ProfileOnlineStatus.ACCOUNT, card) else stored()
    }

    /**
     * Depois de **Salvar**, e de [saved] confirmar que o perfil já está gravado: manda o nome e, se mudou, a foto. Sem
     * internet, seguem ao abrir o Perfil ou Jogar online.
     */
    fun push(photoChanged: Boolean, saved: suspend () -> Unit) {
        background.launch {
            saved()
            // §18.14: nome e foto só vão ao servidor depois do aceite dos termos; seguem ao abrir Jogar online.
            if (!settings.settings.first().termsAccepted) return@launch
            attempt { account.syncName() }
            if (photoChanged) attempt {
                settings.settings.first().onlineGuest?.let { api.setPhoto(it.token, photo()) }
            }
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
