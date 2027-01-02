package com.gtranca.ui.online

import com.gtranca.data.GuestHint
import com.gtranca.data.OnlineGuest
import com.gtranca.data.Settings
import com.gtranca.data.SettingsRepository
import com.gtranca.game.PlayerProfile
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.client.OnlineErrorKind
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.LobbyLimits
import com.gtranca.push.NoPush
import com.gtranca.push.PushDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A sessão online do aparelho (§18.1), uma só para o app inteiro ([OnlineServices.session]): cada tela tem a sua
 * [OnlineAccount], mas o aviso "Sua sessão terminou" aparece uma vez, por mais chamadas que falhem juntas.
 */
class OnlineSession {
    /** Trava única de quem troca a identidade guardada (entrar, sair, criar convidado). */
    internal val mutex = Mutex()

    @Volatile
    private var endedToken: String? = null

    private val _notice = MutableStateFlow(false)

    /** O aviso de fim de sessão (docs/telas-app.md 3.21) está por mostrar. */
    val notice: StateFlow<Boolean> = _notice.asStateFlow()

    internal fun isEnded(token: String): Boolean = endedToken == token

    @Synchronized
    internal fun markEnded(token: String) {
        if (endedToken == token) return
        endedToken = token
        _notice.value = true
    }

    /** O jogador respondeu ao aviso: novas falhas do mesmo token não o repetem até [reset]. */
    fun dismissNotice() {
        _notice.value = false
    }

    /** Esquece o fim de sessão: identidade nova, ou nova conferência no servidor ao abrir Jogar online. */
    @Synchronized
    fun reset() {
        endedToken = null
        _notice.value = false
    }
}

/**
 * Conta online (§18.1): convidado provisório no servidor, criado com o nome do Perfil, ou conta por e-mail; o token fica
 * só no aparelho. Quando o servidor não reconhece mais o token (24 h sem uso, ou sessão encerrada pelo operador, §18.7):
 * - **convidado:** [call] cria outro e repete a chamada uma vez;
 * - **conta:** nunca vira convidado sozinha; a chamada falha e [OnlineSession.notice] pede para entrar de novo.
 *
 * @param displayName nome do Perfil (já com o texto padrão para "sem nome"); cortado em [LobbyLimits.MAX_NAME].
 */
class OnlineAccount(
    private val api: LobbyApi,
    private val settings: SettingsRepository,
    private val session: OnlineSession = OnlineSession(),
    /** §18.13: sair ou excluir a conta também tira este aparelho dos avisos. */
    private val push: PushDevice = NoPush,
    private val displayName: suspend () -> String,
) {
    private suspend fun stored(): Settings = settings.settings.first()

    /** O convidado guardado para o servidor atual, ou um novo (criado e guardado agora). */
    suspend fun guest(): OnlineGuest = session.mutex.withLock {
        stored().onlineGuest ?: create()
    }

    /** O aparelho está com uma conta (não um convidado), mesmo com a sessão terminada. */
    suspend fun hasAccount(): Boolean = stored().onlineGuest?.let { AccountLimits.isAccountId(it.id) } == true

    /** O aparelho está com uma conta e a sessão dela não foi dada como terminada (3.22 "Minha conta"). */
    suspend fun hasOpenAccount(): Boolean =
        stored().onlineGuest?.let { AccountLimits.isAccountId(it.id) && !session.isEnded(it.token) } == true

    /** E-mail da última conta, para preencher a tela Entrar (3.22). */
    suspend fun lastEmail(): String? = stored().onlineLastEmail

    /** Abrir Jogar online confere a sessão de novo no servidor, mesmo que já tenha sido dada como terminada. */
    fun recheckSession() = session.reset()

    /**
     * Entra ou cria a conta por e-mail e senha (3.22, §18.1): troca o que estava guardado (convidado ou outra conta)
     * pela identidade da conta — o [AccountLogin.token] passa a ser o usado em [guest]/[call]. A migração da carteira
     * (§18.5) já aconteceu no servidor antes desta resposta; aqui só se grava o resultado.
     */
    suspend fun signIn(login: AccountLogin, email: String? = null) = session.mutex.withLock {
        settings.setOnlineGuest(OnlineGuest(login.id, login.name, login.token))
        adoptName(login.name)
        if (email != null) settings.setOnlineLastEmail(email)
        session.reset()
    }

    // ---------- §18.1 "Nome": um só, no Perfil e no servidor ----------

    /** O nome que o jogador escolheu no Perfil, para a conta que for criada agora; `null` = nenhum. */
    suspend fun profileName(): String? =
        PlayerProfile.decode(stored().profileId).name.trim().takeUnless { it.isEmpty() || it in PLACEHOLDERS }

    private fun clean(name: String) = PlayerProfile.sanitizeName(name.trim()).trim()

    /** O Perfil deste aparelho passa a usar o nome da conta; o nome padrão do servidor não apaga o que o jogador escolheu. */
    private suspend fun adoptName(name: String) {
        val adopted = clean(name)
        val profile = PlayerProfile.decode(stored().profileId)
        if (adopted.isEmpty() || adopted == profile.name.trim()) return
        if (adopted in PLACEHOLDERS && profile.name.isNotBlank()) return
        settings.setProfile(profile.copy(name = adopted).encode())
    }

    /**
     * Deixa o nome do Perfil igual ao do servidor. [OnlineGuest.name] é o último em que os dois concordaram: se o Perfil
     * mudou desde então, o nome dele vai ao servidor; senão, vale o da conta ([account], lido agora se não vier), que pode
     * ter mudado em outro aparelho. Usa só a identidade guardada: sem ela não faz nada, e nunca cria convidado.
     */
    suspend fun syncName(account: EmailAccountView? = null) {
        val me = stored().onlineGuest ?: return
        val mine = profileName()
        val agreed = if (mine != null && mine != clean(me.name)) {
            api.setName(me.token, mine)
        } else {
            if (!AccountLimits.isAccountId(me.id)) return
            (account ?: api.emailAccount(me.token)).name ?: return // `null` = servidor antigo
        }
        session.mutex.withLock {
            val s = stored()
            // Saiu da conta, ou trocou de nome de novo, enquanto a resposta vinha.
            if (s.onlineGuest?.token != me.token) return
            settings.setOnlineGuest(me.copy(name = agreed))
            if (profileName() == mine) adoptName(agreed)
        }
    }

    /**
     * "Sair da conta" (§18.1): encerra no servidor a sessão deste aparelho e esquece a conta e o e-mail. Sem rede, sai
     * do aparelho do mesmo jeito. A trava segura as consultas em andamento: o 401 delas não vira "sua sessão terminou".
     */
    suspend fun signOut() = withContext(NonCancellable) {
        session.mutex.withLock {
            val current = stored().onlineGuest
            if (current != null && AccountLimits.isAccountId(current.id) && !session.isEnded(current.token)) {
                withTimeoutOrNull(SIGN_OUT_TIMEOUT_MS) {
                    try {
                        if (stored().onlineNotices == true) push.token()?.let { api.removeDevice(current.token, it) }
                        api.endSession(current.token)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Sem rede ou sessão já vencida: a do servidor acaba sozinha (24 h sem uso).
                    }
                }
            }
            forget()
        }
    }

    /** O aparelho esquece a conta e volta a ser convidado. Só com a trava de [session]. */
    private suspend fun forget() {
        // O servidor pode não ter sabido (sem rede): invalidado aqui, o código não recebe mais nada.
        if (stored().onlineNotices == true) push.forget()
        settings.setOnlineGuest(null)
        settings.setOnlineLastEmail(null)
        session.reset()
    }

    /**
     * "Excluir a conta" (§18.1), com a [password] ou o [idToken] do Google; lança [OnlineException] se o servidor recusar, e aí
     * nada muda aqui. Não para no meio: fechar a tela não pode deixar o aparelho com uma conta que já não existe. A trava
     * segura as consultas em andamento, como em [signOut].
     */
    suspend fun delete(password: String? = null, idToken: String? = null) = withContext(NonCancellable) {
        session.mutex.withLock {
            val me = stored().onlineGuest ?: throw OnlineException(OnlineErrorKind.UNAUTHENTICATED, ErrorCode.NAO_AUTENTICADO, 401)
            try {
                api.deleteAccount(me.token, password, idToken)
            } catch (e: OnlineException) {
                if (e.kind == OnlineErrorKind.UNAUTHENTICATED || e.code == ErrorCode.NAO_AUTENTICADO) session.markEnded(me.token)
                throw e
            }
            forget()
        }
    }

    /** §18.1 terminou um jogo online: o convidado recebe, uma única vez, o convite para criar conta (3.21). */
    suspend fun onGameFinished() {
        val s = stored()
        if (s.onlineGuestHint == GuestHint.NONE && s.onlineGuest != null && !hasAccount()) {
            settings.setOnlineGuestHint(GuestHint.PENDING)
        }
    }

    /** Executa [block] com a identidade guardada; ver na classe o que acontece quando o servidor não reconhece o token. */
    suspend fun <T> call(block: suspend (LobbyApi, OnlineGuest) -> T): T = callWith(api, block)

    /**
     * Igual [call], mas para qualquer API do mesmo servidor além do [LobbyApi] — ex.: [com.gtranca.online.client.EconomyApi]
     * (§18.5): a identidade (token e id) é sempre a mesma dos dois.
     */
    suspend fun <API, T> callWith(api: API, block: suspend (API, OnlineGuest) -> T): T {
        val guest = guest()
        // Sessão já dada como terminada: não repete a consulta ao servidor a cada 3 s.
        if (session.isEnded(guest.token)) throw OnlineException(OnlineErrorKind.UNAUTHENTICATED, ErrorCode.NAO_AUTENTICADO, 401)
        return try {
            block(api, guest)
        } catch (e: OnlineException) {
            if (e.kind != OnlineErrorKind.UNAUTHENTICATED && e.code != ErrorCode.NAO_AUTENTICADO) throw e
            val fresh = session.mutex.withLock {
                val current = stored().onlineGuest
                when {
                    // Saiu da conta enquanto esta chamada estava no ar.
                    current == null -> create()
                    // Outro chamador já trocou a identidade (entrou, ou renovou o convidado).
                    current.token != guest.token -> current
                    AccountLimits.isAccountId(guest.id) -> {
                        session.markEnded(guest.token)
                        throw e
                    }
                    else -> create()
                }
            }
            block(api, fresh)
        }
    }

    private suspend fun create(): OnlineGuest {
        val name = displayName().trim().take(LobbyLimits.MAX_NAME).ifBlank { "?" }
        val identity = api.createGuest(name)
        return OnlineGuest(identity.id, identity.name, identity.token).also { settings.setOnlineGuest(it) }
    }

    private companion object {
        const val SIGN_OUT_TIMEOUT_MS = 5_000L

        /** Nomes que o servidor ou o app dão a quem não escolheu nenhum. */
        val PLACEHOLDERS = setOf("Jogador", "Sem nome", "?")
    }
}
