package com.gtranca.online.contracts

import kotlinx.serialization.Serializable

/**
 * POST /api/lobby/accounts/google (§18.1, plano 2.6): entra com o Google.
 * [idToken] e o ID token obtido no aparelho (Credential Manager). [guestToken] e o token do convidado deste aparelho,
 * se houver: a carteira e o inventario dele passam para a conta se ela ainda nao tem carteira online (§18.5).
 *
 * [ErrorCode.EMAIL_JA_CADASTRADO] = ja existe uma conta com o mesmo e-mail que o servidor nao une sozinho. O jogador
 * escolhe e o app repete o pedido: com a [password] dela (une as duas) ou com [separate] (cria outra conta).
 * [name] = nome do Perfil, para a conta que for criada agora; sem ele, o do convidado.
 */
@Serializable
data class GoogleLoginRequest(
    val idToken: String,
    val guestToken: String? = null,
    val password: String? = null,
    val separate: Boolean = false,
    val name: String? = null,
) {
    // Nunca o token nem a senha (ex.: logs de depuracao).
    override fun toString() = "GoogleLoginRequest(separate=$separate)"
}

/**
 * POST /api/lobby/accounts/email/register (§18.1, mudanca de 02/11/2026): cria a conta com e-mail e senha.
 * [email] precisa ser unico no servidor (sem confirmacao por e-mail nesta fase); [password] com no minimo
 * [AccountLimits.MIN_PASSWORD] caracteres, sem outra exigencia. [name] e opcional: o app manda o nome do Perfil do
 * aparelho; sem ele, o servidor usa o nome do convidado deste aparelho (via [guestToken]) ou "Jogador".
 * [guestToken] como no login Google: a carteira do convidado deste aparelho passa para a conta nova (§18.5).
 */
@Serializable
data class EmailRegisterRequest(val email: String, val password: String, val name: String? = null, val guestToken: String? = null)

/**
 * POST /api/lobby/accounts/email/login (§18.1): entra com e-mail e senha ja cadastrados. [guestToken] como no
 * cadastro: a carteira do convidado deste aparelho passa para a conta se ela ainda nao tem carteira (§18.5).
 */
@Serializable
data class EmailLoginRequest(val email: String, val password: String, val guestToken: String? = null)

/** Tipo da conta do jogador. */
@Serializable
enum class AccountKind { CONVIDADO, GOOGLE, EMAIL }

/**
 * Resposta do login: o [token] e usado como o do convidado (Authorization: Bearer) em todas as rotas do lobby, da
 * economia e da partida. [pictureUrl] nao e usada (§18.1: a foto do Google nao entra no jogo).
 * [walletFromGuest] = a carteira do convidado passou para a conta agora.
 */
@Serializable
data class AccountLogin(
    val id: String,
    val name: String,
    val token: String,
    val kind: AccountKind = AccountKind.GOOGLE,
    val pictureUrl: String? = null,
    val walletFromGuest: Boolean = false,
    /** Conta por e-mail: o jogador ja confirmou o e-mail? `null` = nao se aplica (Google) ou servidor antigo. */
    val emailConfirmed: Boolean? = null,
)

/**
 * GET /api/lobby/accounts/email/me (§18.1): situacao da conta de quem esta logado. [google] = entra tambem com o Google;
 * [password] = tem senha (a conta criada com o Google nao tem). [name] = nome da conta (`null` = servidor antigo).
 */
@Serializable
data class EmailAccountView(
    val email: String,
    val confirmed: Boolean,
    val google: Boolean = false,
    val password: Boolean = true,
    val name: String? = null,
)

/**
 * PUT /api/lobby/guests/me/name (§18.1, "Nome"): troca o nome do jogador, com conta ou convidado. A resposta traz o nome
 * como ficou no servidor. Vale para os amigos e para as proximas mesas; quem ja esta sentado continua com o de antes.
 */
@Serializable
data class PlayerName(val name: String)

/**
 * POST /api/lobby/accounts/email/recover (§18.1 "Esqueci a senha"): manda um codigo ao e-mail, se ele tiver conta. A
 * resposta e SEMPRE a mesma, exista ou nao a conta.
 */
@Serializable
data class RecoverPasswordRequest(val email: String)

/**
 * POST /api/lobby/accounts/email/reset (§18.1): escolhe a senha nova com o codigo recebido. Encerra todas as sessoes da
 * conta e confirma o e-mail; o app entra de novo pelo login normal. Codigo errado, vencido, gasto ou e-mail sem conta
 * dao o mesmo erro ([ErrorCode.CODIGO_INVALIDO]).
 */
@Serializable
data class ResetWithCodeRequest(val email: String, val code: String, val newPassword: String)

/** POST /api/lobby/accounts/email/confirm (§18.1, logado): confirma o e-mail com o codigo pedido em `confirm/request`. */
@Serializable
data class ConfirmEmailRequest(val code: String)

/** POST /api/lobby/accounts/email/password (§18.1, logado): troca a senha e encerra as sessoes dos OUTROS aparelhos. */
@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

/**
 * POST /api/lobby/accounts/delete (§18.1 "Excluir a conta", logado): apaga a conta e tudo dela, na hora e sem volta. O dono
 * prova de novo quem e, com a [password] ou com o [idToken] do Google ligado a esta conta. Erros: [ErrorCode.SENHA_INCORRETA];
 * [ErrorCode.SEM_PERMISSAO] = outra conta do Google, ou convidado; [ErrorCode.MESA_JA_INICIADA] = ha um jogo em andamento.
 */
@Serializable
data class DeleteAccountRequest(val password: String? = null, val idToken: String? = null) {
    override fun toString() = "DeleteAccountRequest()" // nunca a senha nem o token
}

/** Interno lobby -> economy: garante a carteira da conta GOOGLE, adotando a do convidado se a conta ainda nao tem (§18.5). */
@Serializable
data class AdoptWalletRequest(val guestId: String? = null)

@Serializable
data class AdoptWalletResponse(val migrated: Boolean, val state: EconomyStateDto)

/**
 * Rota interna (§18.1, protegida pelo segredo servico a servico) que gera uma senha temporaria nova para uma conta
 * de e-mail: quem chama (suporte, a mao) repassa [temporaryPassword] ao jogador por fora; a senha antiga deixa de
 * valer. O jogador tambem pode recuperar sozinho, com um codigo ([RecoverPasswordRequest]).
 */
@Serializable
data class ResetPasswordRequest(val email: String)

@Serializable
data class ResetPasswordResponse(val temporaryPassword: String)

object AccountLimits {
    const val MAX_ID_TOKEN = 4096

    /** Prefixo do id das contas Google (o id do convidado e um UUID, sem esse prefixo). */
    const val GOOGLE_ID_PREFIX = "G_"

    /** Prefixo do id das contas por e-mail e senha (§18.1, mudanca de 02/11/2026). */
    const val EMAIL_ID_PREFIX = "E_"

    /** true se [id] e de uma conta (Google ou e-mail), nunca de um convidado. */
    fun isAccountId(id: String): Boolean = id.startsWith(GOOGLE_ID_PREFIX) || id.startsWith(EMAIL_ID_PREFIX)

    const val MAX_EMAIL = 254

    /** §18.1: minimo de 6 caracteres, sem outra exigencia. O maximo e so para nao mandar algo absurdo ao bcrypt. */
    const val MIN_PASSWORD = 6
    const val MAX_PASSWORD = 128

    /** §18.1: codigo enviado por e-mail (confirmar o e-mail, recuperar a senha). */
    const val CODE_DIGITS = 6
    const val CODE_TTL_MINUTES = 15
    const val CODE_ATTEMPTS = 5
}
