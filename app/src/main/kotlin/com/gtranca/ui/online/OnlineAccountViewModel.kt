package com.gtranca.ui.online

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gtranca.online.client.LobbyApi
import com.gtranca.online.client.OnlineException
import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** O que a tela de Conta online (3.22, §18.1) está pedindo. */
enum class OnlineAccountStep {
    /** E-mail e senha: entrar ou criar conta. */
    SIGN_IN,

    /** O Google tem o e-mail de uma conta que já existe: a senha dela junta as duas, ou cria outra conta. */
    JOIN_GOOGLE,

    /** "Esqueci a senha": o e-mail e, com o código enviado, a senha nova. */
    FORGOT,

    /** Conta aberta: confirmar o e-mail e trocar a senha. */
    MANAGE,
    CHANGE_PASSWORD,

    /** Excluir a conta: o que se perde, e a senha ou o Google de novo. */
    DELETE,

    /** A conta foi excluída; só resta **Continuar**. */
    DELETED,
}

/** O que deu certo, avisado na própria tela. */
enum class OnlineAccountNotice { EMAIL_CONFIRMED, PASSWORD_CHANGED, PASSWORD_RESET }

data class OnlineAccountUiState(
    val step: OnlineAccountStep = OnlineAccountStep.SIGN_IN,
    /** Já se sabe se o aparelho está com uma conta aberta; antes disso a tela só mostra que está carregando. */
    val ready: Boolean = false,
    val email: String = "",
    /** A senha de entrar; em [OnlineAccountStep.CHANGE_PASSWORD], a senha atual. */
    val password: String = "",
    val newPassword: String = "",
    val code: String = "",
    /** O código já foi pedido: a tela mostra o campo dele. */
    val codeSent: Boolean = false,
    /** Segundos até poder pedir outro código (§18.1: 1 por minuto). */
    val resendWait: Int = 0,
    /** Só com a conta aberta: o e-mail foi confirmado? `null` = ainda não se sabe. */
    val emailConfirmed: Boolean? = null,
    /** Chamando o servidor agora (bcrypt é lento de propósito): os botões ficam desabilitados. */
    val busy: Boolean = false,
    /** Só com a conta aberta: entra também com o Google? Tem senha (a criada com o Google não tem)? */
    val google: Boolean = false,
    val hasPassword: Boolean = true,
    val problem: OnlineAccountProblem? = null,
    val notice: OnlineAccountNotice? = null,
    /** Entrou, criou a conta ou saiu dela agora: a tela volta a 3.21 (o nome e o saldo recarregam sozinhos lá). */
    val done: Boolean = false,
    /** O aparelho ainda guarda uma conta (sessão terminada): oferece também "Sair da conta" (§18.1). */
    val hasAccount: Boolean = false,
) {
    val emailValid: Boolean get() = email.isNotBlank() && email.contains('@')
    val passwordValid: Boolean get() = password.length >= AccountLimits.MIN_PASSWORD
    private val newPasswordValid: Boolean get() = newPassword.length >= AccountLimits.MIN_PASSWORD
    private val codeValid: Boolean get() = code.length == AccountLimits.CODE_DIGITS

    val canJoin: Boolean get() = !busy && password.isNotEmpty()
    val canSubmit: Boolean get() = !busy && emailValid && passwordValid
    val canSendCode: Boolean get() = !busy && resendWait == 0 && emailValid
    val canReset: Boolean get() = !busy && emailValid && codeValid && newPasswordValid
    val canConfirm: Boolean get() = !busy && codeValid
    val canDelete: Boolean get() = !busy && password.isNotEmpty()
    val canChangePassword: Boolean get() = !busy && password.isNotEmpty() && newPasswordValid

    // Nunca expõe senha nem código (ex.: logs de depuração), como [com.gtranca.data.OnlineGuest] já faz com o token.
    override fun toString() = "OnlineAccountUiState(step=$step, email=$email, codeSent=$codeSent, busy=$busy, problem=$problem, done=$done)"
}

/**
 * Conta online, com o Google ou por e-mail e senha (3.22, §18.1). Entrar, criar conta e recuperar a senha chamam [LobbyApi] direto, nunca
 * por [OnlineAccount.call]: aquele caminho trata 401 como "token do convidado venceu" e criaria um convidado novo a cada
 * senha errada, trocando o guardado e dobrando a contagem do limitador de força bruta do servidor. Sucesso grava a conta
 * com [OnlineAccount.signIn] (a carteira já migrou no servidor, §18.5). Já confirmar o e-mail e trocar a senha são da
 * conta aberta e usam [OnlineAccount.call]; excluir a conta usa [OnlineAccount.delete].
 */
class OnlineAccountViewModel(
    private val account: OnlineAccount,
    private val api: LobbyApi,
    /** Abre já em **Excluir minha conta** (o link de 3.21). */
    private val startDeleting: Boolean = false,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineAccountUiState())
    val uiState: StateFlow<OnlineAccountUiState> = _uiState.asStateFlow()
    private var resendTimer: Job? = null

    init {
        viewModelScope.launch {
            val email = account.lastEmail()
            val hasAccount = account.hasAccount()
            val open = account.hasOpenAccount()
            _uiState.update {
                it.copy(
                    // O que o jogador já digitou vale mais que o e-mail guardado.
                    email = it.email.ifEmpty { email.orEmpty() },
                    hasAccount = hasAccount,
                    step = if (!open) it.step else if (startDeleting) OnlineAccountStep.DELETE else OnlineAccountStep.MANAGE,
                    ready = true,
                )
            }
            if (open) loadAccount()
        }
    }

    fun onEmail(text: String) {
        // A espera entre códigos é de cada e-mail (§18.1): quem corrige o endereço não precisa esperar.
        resendTimer?.cancel()
        edit { it.copy(email = text, resendWait = 0) }
    }

    fun onPassword(text: String) = edit { it.copy(password = text) }
    fun onNewPassword(text: String) = edit { it.copy(newPassword = text) }

    /** Aceita o código colado com espaços. */
    fun onCode(text: String) = edit { s -> s.copy(code = text.filter { it in '0'..'9' }.take(AccountLimits.CODE_DIGITS)) }

    private fun edit(change: (OnlineAccountUiState) -> OnlineAccountUiState) =
        _uiState.update { change(it).copy(problem = null, notice = null) }

    fun onLogin() = submit(signup = false)
    fun onSignup() = submit(signup = true)

    private fun submit(signup: Boolean) {
        val s = _uiState.value
        if (!s.canSubmit) return
        launchBusy {
            enter(s.email.trim(), s.password, signup).onFailure { e ->
                _uiState.update { it.copy(problem = (e as? OnlineException)?.toAccountProblem(signup) ?: OnlineAccountProblem.UNEXPECTED) }
            }
        }
    }

    private suspend fun enter(email: String, password: String, signup: Boolean): Result<Unit> {
        // Sem convidado (ex.: 1ª chamada ao servidor falhou): entra/cria do mesmo jeito, sem migrar carteira nenhuma.
        val guestToken = attempt { account.guest() }.getOrNull()?.token
        return attempt {
            val login = if (signup) api.registerEmail(email, password, account.profileName(), guestToken) else api.loginEmail(email, password, guestToken)
            account.signIn(login, email)
            _uiState.update { it.copy(done = true) }
        }
    }

    // ---------- Google ----------

    /** O token da conta Google escolhida, enquanto o jogador decide entre juntar e criar outra. */
    private var googleToken: String? = null

    /** **Continuar com Google**: [pick] abre a escolha de conta do Android; `null` = o jogador desistiu. */
    fun onGoogle(pick: suspend () -> GoogleAccountPick?) {
        if (_uiState.value.busy) return
        launchBusy {
            // Não [attempt]: a falha aqui é do Android ou do Google, nunca uma [OnlineException].
            val picked = try {
                pick()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(problem = OnlineAccountProblem.GOOGLE_UNAVAILABLE) }
                null
            }
            if (picked != null) {
                googleToken = picked.idToken
                enterGoogle(picked.email)
            }
        }
    }

    /** **Juntar e entrar**: a senha da conta que já existe. */
    fun onJoinGoogle() {
        val s = _uiState.value
        if (s.canJoin) launchBusy { enterGoogle(s.email, password = s.password) }
    }

    /** **Criar outra conta**, separada da que já existe. */
    fun onSeparateGoogle() {
        val s = _uiState.value
        if (!s.busy) launchBusy { enterGoogle(s.email, separate = true) }
    }

    private suspend fun enterGoogle(email: String, password: String? = null, separate: Boolean = false) {
        val token = googleToken ?: return goTo(OnlineAccountStep.SIGN_IN)
        val guestToken = attempt { account.guest() }.getOrNull()?.token
        attempt {
            val login = api.loginGoogle(token, guestToken, password, separate, account.profileName())
            // O e-mail só preenche a tela de quem tem senha.
            account.signIn(login, email.takeIf { login.kind == AccountKind.EMAIL })
            googleToken = null
            _uiState.update { it.copy(done = true) }
        }.onFailure { e ->
            if ((e as? OnlineException)?.code == ErrorCode.EMAIL_JA_CADASTRADO) {
                goTo(OnlineAccountStep.JOIN_GOOGLE)
                _uiState.update { it.copy(email = email) }
            } else {
                _uiState.update { it.copy(problem = (e as? OnlineException)?.toGoogleProblem() ?: OnlineAccountProblem.UNEXPECTED) }
            }
        }
    }

    // ---------- Esqueci a senha ----------

    fun onForgot() = goTo(OnlineAccountStep.FORGOT)

    /** O 1º código ou "Enviar outro código": da senha esquecida, ou para confirmar o e-mail da conta aberta. */
    fun onSendCode() {
        val s = _uiState.value
        val forgot = s.step == OnlineAccountStep.FORGOT
        if (if (forgot) !s.canSendCode else s.busy || s.resendWait > 0) return
        launchBusy {
            attempt {
                if (forgot) api.requestPasswordCode(s.email.trim()) else account.call { api, me -> api.requestEmailConfirmation(me.token) }
            }.fold(
                onSuccess = {
                    _uiState.update { it.copy(codeSent = true, code = "") }
                    startResendTimer()
                },
                onFailure = ::fail,
            )
        }
    }

    /** Senha nova com o código. Deu certo: já entra na conta com ela. */
    fun onReset() {
        val s = _uiState.value
        if (!s.canReset) return
        val email = s.email.trim()
        launchBusy {
            attempt { api.resetPassword(email, s.code, s.newPassword) }.fold(
                onSuccess = {
                    enter(email, s.newPassword, signup = false).onFailure { e ->
                        // A senha já é a nova e o código já foi gasto: falta só entrar.
                        goTo(OnlineAccountStep.SIGN_IN)
                        _uiState.update {
                            it.copy(
                                password = s.newPassword,
                                notice = OnlineAccountNotice.PASSWORD_RESET,
                                problem = (e as? OnlineException)?.toAccountProblem(signup = false) ?: OnlineAccountProblem.UNEXPECTED,
                            )
                        }
                    }
                },
                onFailure = ::fail,
            )
        }
    }

    // ---------- Minha conta ----------

    private suspend fun loadAccount() {
        attempt { account.call { api, me -> api.emailAccount(me.token) } }.fold(
            onSuccess = { view -> _uiState.update { it.copy(email = view.email, emailConfirmed = view.confirmed, google = view.google, hasPassword = view.password) } },
            onFailure = ::fail,
        )
    }

    /** "Tentar de novo" quando a situação da conta não carregou. */
    fun onRetry() {
        if (!_uiState.value.busy) launchBusy { loadAccount() }
    }

    fun onConfirmEmail() {
        val s = _uiState.value
        if (!s.canConfirm) return
        launchBusy {
            attempt { account.call { api, me -> api.confirmEmail(me.token, s.code) } }.fold(
                onSuccess = { view ->
                    _uiState.update {
                        it.copy(email = view.email, emailConfirmed = view.confirmed, codeSent = false, code = "", notice = OnlineAccountNotice.EMAIL_CONFIRMED)
                    }
                },
                onFailure = ::fail,
            )
        }
    }

    fun onChangePassword() = goTo(OnlineAccountStep.CHANGE_PASSWORD)

    fun onSavePassword() {
        val s = _uiState.value
        if (!s.canChangePassword) return
        launchBusy {
            attempt { account.call { api, me -> api.changePassword(me.token, s.password, s.newPassword) } }.fold(
                onSuccess = {
                    goTo(OnlineAccountStep.MANAGE)
                    _uiState.update { it.copy(notice = OnlineAccountNotice.PASSWORD_CHANGED) }
                },
                onFailure = ::fail,
            )
        }
    }

    // ---------- comum ----------

    /** O **Voltar** anda um passo dentro da tela? `false` = sai dela. */
    fun onBack(): Boolean {
        val s = _uiState.value
        if (s.busy) return true
        when (s.step) {
            OnlineAccountStep.FORGOT, OnlineAccountStep.JOIN_GOOGLE -> goTo(OnlineAccountStep.SIGN_IN)
            OnlineAccountStep.CHANGE_PASSWORD, OnlineAccountStep.DELETE -> goTo(OnlineAccountStep.MANAGE)
            OnlineAccountStep.SIGN_IN, OnlineAccountStep.MANAGE, OnlineAccountStep.DELETED -> return false
        }
        return true
    }

    // ---------- Excluir a conta ----------

    fun onDelete() = goTo(OnlineAccountStep.DELETE)

    /** **Excluir para sempre**, já confirmado, com a senha digitada. */
    fun onDeleteWithPassword() {
        val s = _uiState.value
        if (s.canDelete) launchBusy { delete(password = s.password) }
    }

    /** **Confirmar com o Google**, já confirmado: [pick] abre a escolha de conta; `null` = desistiu, e nada é excluído. */
    fun onDeleteWithGoogle(pick: suspend () -> GoogleAccountPick?) {
        if (_uiState.value.busy) return
        launchBusy {
            val picked = try {
                pick()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(problem = OnlineAccountProblem.GOOGLE_NOT_CONFIRMED) }
                null
            }
            if (picked != null) delete(idToken = picked.idToken)
        }
    }

    private suspend fun delete(password: String? = null, idToken: String? = null) {
        attempt { account.delete(password, idToken) }.fold(
            onSuccess = {
                goTo(OnlineAccountStep.DELETED)
                _uiState.update { it.copy(email = "", hasAccount = false) }
            },
            onFailure = { fail(it) { e -> e.toDeleteProblem() } },
        )
    }

    /** **Continuar**, depois de excluída. */
    fun onDeletedSeen() = _uiState.update { it.copy(done = true) }

    /** Troca de passo sem levar senha nem código de um para o outro; a espera de 1 minuto continua. */
    private fun goTo(step: OnlineAccountStep) = _uiState.update {
        it.copy(step = step, password = "", newPassword = "", code = "", codeSent = false, problem = null, notice = null)
    }

    private fun fail(e: Throwable) = fail(e) { it.toCodeProblem() }

    private fun fail(e: Throwable, translate: (OnlineException) -> OnlineAccountProblem) {
        val problem = (e as? OnlineException)?.let(translate) ?: OnlineAccountProblem.UNEXPECTED
        // §18.1: a sessão terminou com a tela aberta; só resta entrar de novo (ou sair da conta).
        if (problem == OnlineAccountProblem.SESSION_ENDED) goTo(OnlineAccountStep.SIGN_IN)
        _uiState.update { it.copy(problem = problem) }
    }

    private fun launchBusy(block: suspend () -> Unit) {
        _uiState.update { it.copy(busy = true, problem = null, notice = null) }
        viewModelScope.launch {
            block()
            _uiState.update { it.copy(busy = false) }
        }
    }

    private fun startResendTimer() {
        resendTimer?.cancel()
        resendTimer = viewModelScope.launch {
            for (left in RESEND_SECONDS downTo 0) {
                _uiState.update { it.copy(resendWait = left) }
                if (left > 0) delay(1_000)
            }
        }
    }

    /** §18.1 "Sair da conta" (já confirmado): volta a 3.21 como convidado. */
    fun onSignOut() {
        if (_uiState.value.busy) return
        launchBusy {
            account.signOut()
            _uiState.update { it.copy(hasAccount = false, done = true) }
        }
    }

    fun onDoneHandled() = _uiState.update { it.copy(done = false) }

    private companion object {
        const val RESEND_SECONDS = 60
    }
}
