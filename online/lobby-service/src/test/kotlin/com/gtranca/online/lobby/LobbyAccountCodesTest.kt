package com.gtranca.online.lobby

import com.gtranca.online.contracts.AccountCodePurpose
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.ChangePasswordRequest
import com.gtranca.online.contracts.ConfirmEmailRequest
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.EmailLoginRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.RecoverPasswordRequest
import com.gtranca.online.contracts.ResetWithCodeRequest
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.sql.DataSource
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/** §18.1 (31/12/2026): confirmar o e-mail, recuperar e trocar a senha, com os codigos no banco de verdade. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LobbyAccountCodesTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val pg = EmbeddedPostgres.start()
    private val db: DataSource = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }
    private var now = 1_800_000_000_000L
    private val minute = 60_000L
    private val email = "ana@exemplo.com"

    private class Mailer : AccountCodeMailer {
        val sent = LinkedBlockingQueue<Triple<String, AccountCodePurpose, String>>()
        @Volatile var up = true
        @Volatile var delivers = true
        override suspend fun available() = up
        override suspend fun send(email: String, purpose: AccountCodePurpose, code: String): Boolean {
            sent += Triple(email, purpose, code)
            return delivers
        }

        /** O envio e em segundo plano: espera chegar. */
        fun next() = checkNotNull(sent.poll(5, TimeUnit.SECONDS)) { "nenhum codigo enviado" }
    }

    private val mailer = Mailer()

    @BeforeEach
    fun clean() {
        db.connection.use { it.createStatement().execute("TRUNCATE lobby.convidado, lobby.conta_email, lobby.codigo_conta") }
        now = 1_800_000_000_000L
        mailer.sent.clear()
        mailer.up = true
        mailer.delivers = true
    }

    @AfterAll
    fun stop() = pg.close()

    private fun deps(codeMailer: AccountCodeMailer? = mailer) = LobbyDeps(
        clock = { now }, emailPasswordCost = 4, guestCreationPerMinute = 1_000, ipLimitPerMinute = 1_000, internalSecret = "segredo",
        emailAccountPersistence = PostgresEmailAccountPersistence(db), guestPersistence = PostgresGuestPersistence(db),
        accountCodeStore = PostgresAccountCodeStore(db), codeMailer = codeMailer,
    )

    private suspend inline fun <reified T> HttpClient.send(path: String, body: T, token: String? = null): HttpResponse = post("/api/lobby/$path") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        token?.let { header("Authorization", "Bearer $it") }
        setBody(json.encodeToString(kotlinx.serialization.serializer<T>(), body))
    }

    private suspend fun HttpClient.me(token: String): HttpResponse = get("/api/lobby/accounts/email/me") {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION)
        header("Authorization", "Bearer $token")
    }

    private suspend fun HttpResponse.error() = json.decodeFromString<ApiError>(bodyAsText()).code
    private suspend fun HttpClient.register() =
        json.decodeFromString<AccountLogin>(send("accounts/email/register", EmailRegisterRequest(email, "antiga1", "Ana")).bodyAsText())
    private suspend fun HttpClient.login(password: String) = send("accounts/email/login", EmailLoginRequest(email, password))
    private suspend fun HttpClient.recover(to: String = email) = send("accounts/email/recover", RecoverPasswordRequest(to))
    private suspend fun HttpClient.reset(code: String, password: String = "novinha", to: String = email) =
        send("accounts/email/reset", ResetWithCodeRequest(to, code, password))

    private fun wrong(code: String) = if (code == "000000") "111111" else "000000"
    private fun scalar(sql: String): String? = db.connection.use { c -> c.createStatement().executeQuery(sql).use { it.next(); it.getString(1) } }
    private fun app(d: LobbyDeps = deps(), block: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application { lobbyModule(d) }
        block()
    }

    @Test
    fun `18_1 recuperar troca a senha, encerra as sessoes, confirma o e-mail e mantem a mesma conta`() = app {
        val acc = client.register()
        acc.emailConfirmed shouldBe false
        client.recover("  ANA@exemplo.com ").status.value shouldBe 200
        val (to, purpose, code) = mailer.next()
        to shouldBe email
        purpose shouldBe AccountCodePurpose.RECUPERAR_SENHA
        code.matches(Regex("[0-9]{6}")) shouldBe true
        client.reset(code).status.value shouldBe 200
        client.me(acc.token).status.value shouldBe 401
        client.login("antiga1").status.value shouldBe 401
        val again = json.decodeFromString<AccountLogin>(client.login("novinha").bodyAsText())
        again.id shouldBe acc.id
        again.emailConfirmed shouldBe true
        // Um uso so.
        client.reset(code, "outrasenha").error() shouldBe ErrorCode.CODIGO_INVALIDO
        // Vale depois de reiniciar o servico.
        EmailAccountRegistry(PostgresEmailAccountPersistence(db), 4).run {
            login(email, "novinha").first shouldBe acc.id
            byEmail(email)!!.confirmed shouldBe true
        }
    }

    @Test
    fun `18_1 esqueci a senha responde igual para e-mail sem conta, inclusive no limite`() = app {
        client.register()
        val known = client.recover()
        val unknown = client.recover("ninguem@exemplo.com")
        unknown.status shouldBe known.status
        unknown.bodyAsText() shouldBe known.bodyAsText()
        mailer.next().first shouldBe email
        val knownAgain = client.recover()
        val unknownAgain = client.recover("ninguem@exemplo.com")
        knownAgain.status.value shouldBe 429
        unknownAgain.status.value shouldBe 429
        unknownAgain.bodyAsText() shouldBe knownAgain.bodyAsText()
        client.reset("123456", to = "ninguem@exemplo.com").bodyAsText() shouldBe client.reset(wrong("123456")).bodyAsText()
        mailer.sent.size shouldBe 0
    }

    @Test
    fun `18_1 codigo vence em 15 minutos`() = app {
        client.register()
        client.recover()
        val code = mailer.next().third
        now += 15 * minute
        client.reset(code).error() shouldBe ErrorCode.CODIGO_INVALIDO
        client.login("antiga1").status.value shouldBe 200
    }

    @Test
    fun `18_1 cinco erros gastam o codigo e pedir outro cancela o anterior`() = app {
        client.register()
        client.recover()
        val first = mailer.next().third
        repeat(5) { client.reset(wrong(first)).error() shouldBe ErrorCode.CODIGO_INVALIDO }
        client.reset(first).error() shouldBe ErrorCode.CODIGO_INVALIDO
        now += minute
        client.recover()
        val second = mailer.next().third
        now += minute
        client.recover()
        val third = mailer.next().third
        if (second != third) client.reset(second).error() shouldBe ErrorCode.CODIGO_INVALIDO
        client.reset(third).status.value shouldBe 200
    }

    @Test
    fun `18_1 senha curta e recusada sem gastar tentativa`() = app {
        client.register()
        client.recover()
        val code = mailer.next().third
        repeat(6) { client.reset(code, "abc").error() shouldBe ErrorCode.REQUISICAO_INVALIDA }
        client.reset(code).status.value shouldBe 200
    }

    @Test
    fun `18_1 o banco guarda so o hash, com chave, e o codigo de uma finalidade nao serve para outra`() = app {
        val acc = client.register()
        client.send("accounts/email/confirm/request", "", acc.token).status.value shouldBe 200
        val code = mailer.next().third
        val stored = scalar("SELECT codigo_hash FROM lobby.codigo_conta")
        stored shouldNotBe code
        stored shouldNotBe GuestRegistry.hash(code)
        client.reset(code).error() shouldBe ErrorCode.CODIGO_INVALIDO
        client.send("accounts/email/confirm", ConfirmEmailRequest(code), acc.token).status.value shouldBe 200
        scalar("SELECT count(*) FROM lobby.codigo_conta") shouldBe "0"
    }

    @Test
    fun `18_1 confirmar o e-mail - errado recusa, certo confirma e pedir de novo nao manda nada`() = app {
        val acc = client.register()
        json.decodeFromString<EmailAccountView>(client.me(acc.token).bodyAsText()) shouldBe EmailAccountView(email, false, name = "Ana")
        client.send("accounts/email/confirm/request", "", acc.token)
        val code = mailer.next().third
        client.send("accounts/email/confirm", ConfirmEmailRequest(wrong(code)), acc.token).error() shouldBe ErrorCode.CODIGO_INVALIDO
        client.send("accounts/email/confirm", ConfirmEmailRequest(code), acc.token).status.value shouldBe 200
        json.decodeFromString<EmailAccountView>(client.me(acc.token).bodyAsText()).confirmed shouldBe true
        client.send("accounts/email/confirm/request", "", acc.token).status.value shouldBe 200
        mailer.sent.size shouldBe 0
    }

    @Test
    fun `18_1 sem envio de e-mail avisa todo mundo igual, e a confirmacao conta a falha`() = app {
        val acc = client.register()
        mailer.up = false
        listOf(email, "ninguem@exemplo.com").forEach {
            client.recover(it).run { status.value shouldBe 503; error() shouldBe ErrorCode.SERVICO_INDISPONIVEL }
        }
        mailer.up = true
        mailer.delivers = false
        client.recover().status.value shouldBe 200 // nao diz que falhou: revelaria que a conta existe
        client.send("accounts/email/confirm/request", "", acc.token).status.value shouldBe 503
    }

    @Test
    fun `18_1 sem admin-api configurado os codigos ficam indisponiveis`() = app(deps(codeMailer = null)) {
        client.recover().status.value shouldBe 503
    }

    @Test
    fun `18_1 trocar a senha pede a atual, mantem este aparelho e encerra os outros`() = app {
        val here = client.register().token
        val other = json.decodeFromString<AccountLogin>(client.login("antiga1").bodyAsText()).token
        client.recover()
        val code = mailer.next().third
        client.send("accounts/email/password", ChangePasswordRequest("errada1", "novinha"), here)
            .run { status.value shouldBe 400; error() shouldBe ErrorCode.SENHA_INCORRETA }
        client.send("accounts/email/password", ChangePasswordRequest("antiga1", "novinha"), here).status.value shouldBe 200
        client.me(here).status.value shouldBe 200
        client.me(other).status.value shouldBe 401
        client.login("novinha").status.value shouldBe 200
        client.reset(code, "terceira").error() shouldBe ErrorCode.CODIGO_INVALIDO // pedido antes da troca
    }

    @Test
    fun `18_1 errar a senha atual cinco vezes bloqueia a troca, nao o login`() = app {
        val token = client.register().token
        repeat(5) { client.send("accounts/email/password", ChangePasswordRequest("errada1", "novinha"), token).status.value shouldBe 400 }
        client.send("accounts/email/password", ChangePasswordRequest("antiga1", "novinha"), token).error() shouldBe ErrorCode.LOGIN_BLOQUEADO
        client.login("antiga1").status.value shouldBe 200
    }

    @Test
    fun `18_1 quem bloqueou o login errando a senha entra depois de recuperar`() = app {
        client.register()
        repeat(5) { client.login("chute123") }
        client.login("antiga1").error() shouldBe ErrorCode.LOGIN_BLOQUEADO
        client.recover()
        client.reset(mailer.next().third).status.value shouldBe 200
        client.login("novinha").status.value shouldBe 200
    }

    @Test
    fun `18_1 convidado nao tem e-mail nem senha para trocar`() = app {
        val guest = json.decodeFromString<GuestIdentity>(client.send("guests", CreateGuestRequest("Bia")).bodyAsText()).token
        client.me(guest).status.value shouldBe 403
        client.send("accounts/email/password", ChangePasswordRequest("antiga1", "novinha"), guest).status.value shouldBe 403
    }

    @Test
    fun `18_1 limites de pedido - 5 por hora e 10 por dia por e-mail, 10 por hora por casa`() {
        val limiter = CodeRequestLimiter { now }
        fun ok(ip: String, mail: String = email) =
            runCatching { limiter.check(ip, mail, AccountCodePurpose.RECUPERAR_SENHA) }.isSuccess
        var ip = 0
        repeat(5) { ok("ip${ip++}") shouldBe true; now += minute }
        ok("ip${ip++}") shouldBe false
        now += 60 * minute
        repeat(5) { ok("ip${ip++}") shouldBe true; now += minute }
        now += 60 * minute
        ok("ip${ip++}") shouldBe false
        now += 24 * 60 * minute
        ok("ip${ip++}") shouldBe true
        repeat(10) { ok("casa", "p$it@x.com") shouldBe true }
        ok("casa", "p11@x.com") shouldBe false
    }
}
