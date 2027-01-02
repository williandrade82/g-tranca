package com.gtranca.online.admin

import com.gtranca.online.contracts.ADMIN_API_VERSION
import com.gtranca.online.contracts.ADMIN_API_VERSION_HEADER
import com.gtranca.online.contracts.ADMIN_SECRET_HEADER
import com.gtranca.online.contracts.AccountCodePurpose
import com.gtranca.online.contracts.AccountKind
import com.gtranca.online.contracts.AdminAccountSummary
import com.gtranca.online.contracts.AdminAccountsPage
import com.gtranca.online.contracts.AdminPreviewTestersPage
import com.gtranca.online.contracts.AdminReportsPage
import com.gtranca.online.contracts.PlayerEventDto
import com.gtranca.online.contracts.PlayerEventType
import com.gtranca.online.contracts.PreviewTesterDto
import com.gtranca.online.contracts.PreviewTesterStatus
import com.gtranca.online.contracts.ReportStatus
import com.gtranca.online.contracts.SendAccountCodeRequest
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.server.testing.testApplication
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import javax.sql.DataSource
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/** Sec18.7 "Comunicacao por e-mail": modelos, configuracao, agendamento, limite de 24 horas, descadastro e fila. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminEmailTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val pg = EmbeddedPostgres.start()
    private val db: DataSource = pg.postgresDatabase
    private var now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val admin = Actor("1", "admin@exemplo.com")

    private class FakeSender : MailSender {
        val sent = mutableListOf<Triple<String, RenderedEmail, String?>>()
        var opened = 0
        var connectError: String? = null
        var answer: (Recipient) -> SendResult = { SendResult.Sent }
        override fun open(config: MailServerConfig): MailConnection {
            connectError?.let { throw MailConnectionException(it) }
            opened++
            return object : MailConnection {
                override val alive = true
                override fun send(to: Recipient, mail: RenderedEmail, unsubscribeUrl: String?): SendResult {
                    sent += Triple(to.email, mail, unsubscribeUrl)
                    return answer(to)
                }
                override fun close() = Unit
            }
        }
    }

    private class Lobby(val players: List<AdminAccountSummary>, val testers: List<PreviewTesterDto>) : FakeLobbyAdminGateway() {
        var down = false
        val events = mutableListOf<PlayerEventDto>()
        var ackFails = false
        override suspend fun playerEvents(limit: Int): List<PlayerEventDto> {
            if (down) throw LobbyAdminGatewayException("fora")
            return events.take(limit)
        }
        override suspend fun ackPlayerEvents(ids: List<Long>) {
            if (ackFails) throw LobbyAdminGatewayException("caiu antes de confirmar")
            events.removeAll { it.id in ids }
        }
        override suspend fun searchAccounts(query: String, limit: Int, offset: Int): AdminAccountsPage {
            if (down) throw LobbyAdminGatewayException("fora")
            return AdminAccountsPage(players.size, players.drop(offset).take(limit))
        }
        override suspend fun previewTesters(status: PreviewTesterStatus?, limit: Int, offset: Int): AdminPreviewTestersPage {
            if (down) throw LobbyAdminGatewayException("fora")
            val all = testers.filter { status == null || it.status == status }
            return AdminPreviewTestersPage(all.size, emptyMap(), all.drop(offset).take(limit))
        }
    }

    private val sender = FakeSender()
    private val lobby = Lobby(
        listOf(
            AdminAccountSummary("E_1", AccountKind.EMAIL, "Ana", "ana@x.com"),
            AdminAccountSummary("E_2", AccountKind.EMAIL, "Bia", "bia@x.com"),
            AdminAccountSummary("E_3", AccountKind.EMAIL, "Bloqueada", "bloqueada@x.com", blocked = true),
            AdminAccountSummary("C_1", AccountKind.CONVIDADO, "Convidado"),
        ),
        listOf(
            tester(1, "Ana Testadora", "ana@x.com", PreviewTesterStatus.CADASTRADO),
            tester(2, "Caio", "caio@x.com", PreviewTesterStatus.PENDENTE),
            tester(3, "Fora", "fora@x.com", PreviewTesterStatus.EXCLUIDO),
        ),
    )

    private fun tester(id: Long, name: String, email: String, status: PreviewTesterStatus) = PreviewTesterDto(id, name, email, status, 1, 1)

    @BeforeEach
    fun clean() {
        db.connection.use { it.createStatement().execute("DROP SCHEMA IF EXISTS admin CASCADE") }
        Database.migrate(db)
        now = 1_800_000_000_000L
        sender.sent.clear()
        sender.opened = 0
        sender.connectError = null
        sender.answer = { SendResult.Sent }
        lobby.down = false
        lobby.ackFails = false
        lobby.events.clear()
    }

    @AfterAll
    fun stop() = pg.close()

    private fun deps(secret: String? = "segredo-do-ambiente", gateway: LobbyAdminGateway = lobby, sleep: (Long) -> Unit = {}) = AdminDeps(
        store = TeamStore(db, passwordCost = 4, clock = { now }), sessions = SessionStore(db, clock = { now }), clock = { now },
        ipLimitPerMinute = 1_000, lobbyAdmin = gateway, mailSecret = secret, internalSecret = secret, mailSender = sender, mailSleep = sleep,
    )

    private fun settings(limit: Int = 100, enabled: Boolean = true, password: String? = "senha-smtp", host: String = "smtp.exemplo.com", interval: Int = 0) =
        UpdateEmailSettingsRequest(
            host, 587, MailSecurity.STARTTLS, "conta", password, "Tranca-Bot", "contato@exemplo.com", "", limit, interval, "https://api.exemplo.com/", enabled,
        )

    private fun EmailStore.newTemplate(name: String = "Novidades", body: String = "Olá, {{nome}}!") =
        saveTemplate(null, SaveEmailTemplateRequest(name, "Oi {{nome}}", body), admin)

    private fun EmailStore.plan(templateId: Long, group: EmailGroup = EmailGroup.TODOS, at: Long = now, op: String = "op-${System.nanoTime()}") =
        schedule(CreateCampaignRequest(templateId, group, at, op), admin)

    private fun scalar(sql: String): String? = db.connection.use { c -> c.createStatement().executeQuery(sql).use { it.next(); it.getString(1) } }

    private fun EmailStore.statuses(id: Long) = recipients(id, 100, 0).second.associate { it.email to it.status }

    @Test
    fun `18_14 denuncia esperando avisa o administrador mais antigo, uma vez por dia, a partir das 9 h`() {
        var waiting = 2
        var asked = 0
        val d = deps(gateway = object : FakeLobbyAdminGateway() {
            override suspend fun reports(status: ReportStatus, limit: Int, offset: Int) = AdminReportsPage(waiting, waiting, emptyList()).also { asked++ }
        })
        d.store.seedFirstAdmin("chefe@exemplo.com", "segredo123")
        now += 1
        d.store.create("outro@exemplo.com", "segredo123", Role.ADMINISTRADOR, admin, "segundo administrador", null)
        d.emailStore.saveSettings(settings(enabled = false), admin) // mensagem de servico: sai mesmo com os envios desligados
        d.emailWorker.runOnce() // 5 h em Brasilia
        asked shouldBe 0
        now += 4 * hour
        repeat(3) { d.emailWorker.runOnce(); now += 1_000 }
        sender.sent.map { it.first } shouldContainExactly listOf("chefe@exemplo.com")
        sender.sent.single().second.subject shouldBe "2 denúncias esperando no Tranca-Bot"
        sender.sent.single().third shouldBe null
        d.emailStore.status().sentLast24h shouldBe 1
        now += hour
        deps(gateway = lobby).emailWorker.runOnce() // outro processo, mesmo dia
        sender.sent.size shouldBe 1
        now += 24 * hour
        waiting = 0
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 1
        waiting = 1
        now += hour
        d.emailWorker.runOnce()
        sender.sent.last().second.subject shouldBe "1 denúncia esperando no Tranca-Bot"
    }

    // ------------------------------------------------------------ fila

    @Test
    fun `envia so na hora marcada, sem repetir quem esta em dois grupos, com o link de saida`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val c = d.emailStore.plan(d.emailStore.newTemplate().id, at = now + hour)
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 0
        now += hour
        d.emailWorker.runOnce()
        sender.sent.map { it.first } shouldContainExactlyInAnyOrder listOf("ana@x.com", "bia@x.com", "caio@x.com")
        val (_, mail, url) = sender.sent.first { it.first == "ana@x.com" }
        mail.subject shouldBe "Oi Ana"
        url!! shouldContain "https://api.exemplo.com/sair?t="
        mail.text shouldContain url
        mail.html shouldContain url
        d.emailStore.campaign(c.id)!!.status shouldBe CampaignStatus.CONCLUIDO
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 3
    }

    @Test
    fun `grupos deixam de fora bloqueado, convidado e excluido`() = kotlinx.coroutines.runBlocking {
        val a = EmailAudience(lobby)
        a.members(EmailGroup.JOGADORES).map { it.email } shouldContainExactly listOf("ana@x.com", "bia@x.com")
        a.members(EmailGroup.TESTADORES).map { it.email } shouldContainExactly listOf("ana@x.com", "caio@x.com")
        a.members(EmailGroup.TESTADORES_PENDENTES).map { it.email } shouldContainExactly listOf("caio@x.com")
        // Mais de uma pagina de 100.
        val many = Lobby((1..250).map { AdminAccountSummary("E_$it", AccountKind.EMAIL, "J$it", "j$it@x.com") }, emptyList())
        EmailAudience(many).members(EmailGroup.JOGADORES).size shouldBe 250
    }

    @Test
    fun `nunca passa do limite em 24 horas corridas e continua sozinho depois`() {
        val d = deps()
        d.emailStore.saveSettings(settings(limit = 2), admin)
        val c = d.emailStore.plan(d.emailStore.newTemplate().id)
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 2
        now += 23 * hour
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 2
        d.emailStore.campaign(c.id)!!.status shouldBe CampaignStatus.ENVIANDO
        now += hour + 1
        d.emailWorker.runOnce()
        sender.sent.map { it.first }.toSet().size shouldBe 3
        d.emailStore.campaign(c.id)!!.status shouldBe CampaignStatus.CONCLUIDO
    }

    @Test
    fun `teste conta no limite e para quando ele acaba`() {
        val d = deps()
        d.emailStore.saveSettings(settings(limit = 1, enabled = false), admin)
        d.emailWorker.sendTest(Recipient("admin@exemplo.com", "A"), "s", "b") shouldBe SendResult.Sent
        (d.emailWorker.sendTest(Recipient("admin@exemplo.com", "A"), "s", "b") is SendResult.Rejected) shouldBe true
        sender.sent.size shouldBe 1
        d.emailStore.status().sentLast24h shouldBe 1
    }

    @Test
    fun `intervalo entre os e-mails`() {
        val pauses = mutableListOf<Long>()
        val d = deps(sleep = { pauses += it })
        d.emailStore.saveSettings(settings(interval = 7), admin)
        d.emailStore.plan(d.emailStore.newTemplate().id)
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 3
        pauses.toSet() shouldBe setOf(7_000L)
    }

    @Test
    fun `quem saiu da lista nao recebe, nem se sair com o envio ja comecado`() {
        val d = deps()
        d.emailStore.saveSettings(settings(limit = 1), admin)
        d.emailStore.unsubscribe(d.emailStore.unsubscribeToken("ana@x.com")) shouldBe true
        val c = d.emailStore.plan(d.emailStore.newTemplate().id)
        d.emailWorker.runOnce()
        sender.sent.map { it.first } shouldContainExactly listOf("bia@x.com")
        d.emailStore.unsubscribe(d.emailStore.unsubscribeToken("caio@x.com"))
        now += 25 * hour
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 1
        d.emailStore.statuses(c.id) shouldBe mapOf(
            "ana@x.com" to RecipientStatus.DESCADASTRADO, "bia@x.com" to RecipientStatus.ENVIADO, "caio@x.com" to RecipientStatus.DESCADASTRADO,
        )
    }

    // §18.7 "Reativar": com motivo, vale para os proximos envios, e o link de saida continua o mesmo.
    @Test
    fun `reativar - operador poe de volta quem saiu, com motivo e auditoria sem o endereco`() = testApplication {
        val d = deps()
        application { adminModule(d) }
        d.store.seedFirstAdmin("admin@exemplo.com", "segredo123")
        d.store.create("leitor@exemplo.com", "segredo123", Role.LEITOR, admin, "teste", null)
        d.store.create("oper@exemplo.com", "segredo123", Role.OPERADOR, admin, "teste", null)
        val leitor = client.login("leitor@exemplo.com")
        val oper = client.login("oper@exemplo.com")
        d.emailStore.saveSettings(settings(), admin)
        val template = d.emailStore.newTemplate().id
        val token = d.emailStore.unsubscribeToken("ana@x.com")
        d.emailStore.unsubscribe(token)
        now += 60_000 // menos que a ociosidade que encerra a sessao
        d.emailStore.unsubscribe(d.emailStore.unsubscribeToken("caio@x.com"))
        d.emailStore.unsubscribe(d.emailStore.unsubscribeToken("fora@x.com"))
        val before = d.emailStore.plan(template)
        d.emailWorker.runOnce()

        val path = "/admin/email/unsubscribed"
        suspend fun out() = json.decodeFromString<UnsubscribedPage>(client.send("GET", path, leitor).bodyAsText())
        client.send("GET", path, null).status.value shouldBe 401
        out() shouldBe UnsubscribedPage(
            listOf(UnsubscribedDto("caio@x.com", "Caio", now), UnsubscribedDto("ana@x.com", "Ana", now - 60_000)), 2, out().limit, 0,
        )

        val body = """{"email":"Ana@x.com","reason":"pediu para voltar"}"""
        client.send("POST", "$path/reactivate", leitor, body).status.value shouldBe 403
        client.send("POST", "$path/reactivate", oper, """{"email":"ana@x.com","reason":""}""").status.value shouldBe 400
        out().total shouldBe 2
        client.send("POST", "$path/reactivate", oper, body).status.value shouldBe 200
        client.send("POST", "$path/reactivate", oper, body).status.value shouldBe 404
        out().items.map { it.email } shouldBe listOf("caio@x.com")
        scalar("SELECT count(*) FROM admin.auditoria WHERE acao = 'REATIVAR_EMAIL' AND motivo = 'pediu para voltar'") shouldBe "1"
        scalar("SELECT count(*) FROM admin.auditoria WHERE acao = 'REATIVAR_EMAIL' AND auditoria::text LIKE '%ana@x.com%'") shouldBe "0"

        // O envio antigo nao e refeito; o proximo chega.
        d.emailWorker.runOnce()
        d.emailStore.statuses(before.id)["ana@x.com"] shouldBe RecipientStatus.DESCADASTRADO
        sender.sent.map { it.first } shouldBe listOf("bia@x.com")
        d.emailStore.plan(template)
        d.emailWorker.runOnce()
        sender.sent.drop(1).map { it.first } shouldContainExactlyInAnyOrder listOf("ana@x.com", "bia@x.com")
        d.emailStore.unsubscribe(token) shouldBe true
        out().total shouldBe 2

        lobby.down = true
        client.send("GET", path, leitor).status.value shouldBe 503
    }

    @Test
    fun `enderecos somem 30 dias depois do envio, mas quem saiu continua fora`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        d.emailStore.unsubscribe(d.emailStore.unsubscribeToken("ana@x.com"))
        val template = d.emailStore.newTemplate().id
        val c = d.emailStore.plan(template)
        d.emailWorker.runOnce()
        now += 29 * 24 * hour
        d.emailWorker.runOnce()
        d.emailStore.statuses(c.id).keys shouldBe setOf("ana@x.com", "bia@x.com", "caio@x.com")
        now += 2 * 24 * hour
        d.emailWorker.runOnce()
        scalar("SELECT count(*) FROM admin.email_destinatario WHERE email LIKE '%@%' OR nome <> ''") shouldBe "0"
        scalar("SELECT string_agg(email_hash, ' ') FROM admin.email_contato")!! shouldNotContain "@"
        d.emailStore.campaign(c.id)!!.counts shouldBe mapOf(RecipientStatus.ENVIADO to 2, RecipientStatus.DESCADASTRADO to 1)
        sender.sent.clear()
        d.emailStore.plan(template)
        d.emailWorker.runOnce()
        sender.sent.map { it.first } shouldContainExactlyInAnyOrder listOf("bia@x.com", "caio@x.com")
    }

    @Test
    fun `desligado nao envia e cancelado para no meio`() {
        val d = deps()
        d.emailStore.saveSettings(settings(limit = 1, enabled = false), admin)
        val c = d.emailStore.plan(d.emailStore.newTemplate().id)
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 0
        d.emailStore.campaign(c.id)!!.status shouldBe CampaignStatus.AGENDADO
        d.emailStore.saveSettings(settings(limit = 1, password = null), admin)
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 1
        d.emailStore.cancel(c.id, "texto errado", admin).status shouldBe CampaignStatus.CANCELADO
        now += 25 * hour
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 1
    }

    @Test
    fun `falha de conexao nao gasta vaga nem destinatario e segura a fila`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val c = d.emailStore.plan(d.emailStore.newTemplate().id)
        sender.connectError = "recusou"
        d.emailWorker.runOnce()
        d.emailStore.status().run { sentLast24h shouldBe 0; lastError shouldBe "recusou"; pausedUntilMs shouldNotBe null }
        sender.connectError = null
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 0
        now += 6 * 60_000
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 3
        d.emailStore.campaign(c.id)!!.counts shouldBe mapOf(RecipientStatus.ENVIADO to 3)
    }

    @Test
    fun `limite do provedor pausa sem perder o destinatario, mesmo repetindo por dias`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val c = d.emailStore.plan(d.emailStore.newTemplate().id)
        sender.answer = { SendResult.Deferred("550 5.4.5 limite", serverWide = true) }
        repeat(6) {
            d.emailWorker.runOnce()
            now += 2 * hour
        }
        sender.sent.size shouldBe 6
        sender.answer = { SendResult.Sent }
        d.emailWorker.runOnce()
        d.emailStore.campaign(c.id)!!.counts shouldBe mapOf(RecipientStatus.ENVIADO to 3)
    }

    @Test
    fun `recusa passageira tenta 3 vezes, recusa definitiva e resposta incerta nunca repetem`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val c = d.emailStore.plan(d.emailStore.newTemplate().id)
        sender.answer = {
            when (it.email) {
                "ana@x.com" -> SendResult.Deferred("450 depois", serverWide = false)
                "bia@x.com" -> SendResult.Rejected("550 nao existe")
                else -> SendResult.Unknown("caiu")
            }
        }
        repeat(6) {
            d.emailWorker.runOnce()
            now += hour
        }
        sender.sent.groupingBy { it.first }.eachCount() shouldBe mapOf("ana@x.com" to 3, "bia@x.com" to 1, "caio@x.com" to 1)
        d.emailStore.campaign(c.id)!!.run { status shouldBe CampaignStatus.CONCLUIDO; counts shouldBe mapOf(RecipientStatus.FALHOU to 3) }
    }

    @Test
    fun `cinco falhas seguidas pausam a fila`() {
        val d = deps(gateway = Lobby((1..20).map { AdminAccountSummary("E_$it", AccountKind.EMAIL, "J$it", "j$it@x.com") }, emptyList()))
        d.emailStore.saveSettings(settings(), admin)
        d.emailStore.plan(d.emailStore.newTemplate().id)
        sender.answer = { SendResult.Rejected("550 bloqueado") }
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 5
        d.emailStore.status().lastError!! shouldContain "550 bloqueado"
    }

    @Test
    fun `queda no meio do envio nao repete o e-mail`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val c = d.emailStore.plan(d.emailStore.newTemplate().id)
        sender.answer = { throw IllegalStateException("processo morreu") }
        shouldThrow<IllegalStateException> { d.emailWorker.runOnce() }
        val first = sender.sent.single().first
        sender.answer = { SendResult.Sent }
        d.emailWorker.runOnce()
        sender.sent.count { it.first == first } shouldBe 1
        d.emailStore.statuses(c.id)[first] shouldBe RecipientStatus.FALHOU
        sender.sent.size shouldBe 3
    }

    @Test
    fun `duas instancias nao enviam ao mesmo tempo`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        d.emailStore.plan(d.emailStore.newTemplate().id)
        d.emailStore.exclusive { d.emailStore.exclusive { error("nao podia entrar") } shouldBe false } shouldBe true
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 3
    }

    @Test
    fun `lobby fora do ar adia o envio, nao conclui vazio`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val c = d.emailStore.plan(d.emailStore.newTemplate().id)
        lobby.down = true
        d.emailWorker.runOnce()
        d.emailStore.campaign(c.id)!!.status shouldBe CampaignStatus.AGENDADO
        lobby.down = false
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 3
    }

    // ------------------------------------------------------------ gatilhos

    private fun EmailStore.onTrigger(templateId: Long, trigger: PlayerEventType, time: String? = null, op: String = "op-${System.nanoTime()}") =
        schedule(CreateCampaignRequest(templateId, operationId = op, trigger = trigger, time = time), admin)

    private var nextEvent = 1L
    private fun event(type: PlayerEventType, email: String, name: String = "Dora", at: Long = now) {
        lobby.events += PlayerEventDto(nextEvent++, type, email, name, at)
    }

    @Test
    fun `gatilho manda na hora, so para quem causou o evento, e confirma ao lobby`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val c = d.emailStore.onTrigger(d.emailStore.newTemplate().id, PlayerEventType.CONTA_CRIADA)
        c.status shouldBe CampaignStatus.ATIVO
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 0
        event(PlayerEventType.CONTA_CRIADA, "dora@x.com")
        event(PlayerEventType.TESTADOR_VERIFICAR, "outro@x.com") // sem modelo neste gatilho
        d.emailWorker.runOnce()
        sender.sent.map { it.first } shouldContainExactly listOf("dora@x.com")
        sender.sent.single().second.subject shouldBe "Oi Dora"
        lobby.events.size shouldBe 0
        // Continua ativo para o proximo.
        d.emailStore.campaign(c.id)!!.run { status shouldBe CampaignStatus.ATIVO; counts shouldBe mapOf(RecipientStatus.ENVIADO to 1) }
        event(PlayerEventType.CONTA_CRIADA, "eva@x.com", "Eva")
        d.emailWorker.runOnce()
        sender.sent.map { it.first } shouldContainExactly listOf("dora@x.com", "eva@x.com")
    }

    @Test
    fun `gatilho com hora manda no dia seguinte, no horario de Brasilia`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        d.emailStore.onTrigger(d.emailStore.newTemplate().id, PlayerEventType.TESTADOR_CADASTRADO, "09:30")
        // 23:30 de 10/03/2027 em Brasilia ja e dia 11 em UTC: o dia seguinte e 11/03, 09:30 (12:30 UTC).
        now = java.time.Instant.parse("2027-03-11T02:30:00Z").toEpochMilli()
        event(PlayerEventType.TESTADOR_CADASTRADO, "dora@x.com")
        val due = java.time.Instant.parse("2027-03-11T12:30:00Z").toEpochMilli()
        now = due - 1
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 0
        now = due
        d.emailWorker.runOnce()
        sender.sent.map { it.first } shouldContainExactly listOf("dora@x.com")
    }

    @Test
    fun `gatilho nao repete o mesmo evento, nem quem ja espera, nem vale para tras`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        d.emailStore.onTrigger(d.emailStore.newTemplate().id, PlayerEventType.TESTADOR_CADASTRADO, "09:30")
        event(PlayerEventType.TESTADOR_CADASTRADO, "antes@x.com", at = now - 1)
        event(PlayerEventType.TESTADOR_CADASTRADO, "dora@x.com")
        event(PlayerEventType.TESTADOR_CADASTRADO, "dora@x.com")
        lobby.ackFails = true
        repeat(2) { d.emailWorker.runOnce() }
        lobby.ackFails = false
        now += 48 * hour
        repeat(2) { d.emailWorker.runOnce() }
        sender.sent.map { it.first } shouldContainExactly listOf("dora@x.com")
        // Um evento novo, depois de enviado, manda de novo.
        event(PlayerEventType.TESTADOR_CADASTRADO, "dora@x.com")
        now += 48 * hour
        repeat(2) { d.emailWorker.runOnce() }
        sender.sent.size shouldBe 2
    }

    @Test
    fun `gatilho respeita quem saiu da lista, usa o modelo atual e passa na frente do envio em grupo`() {
        val d = deps()
        d.emailStore.saveSettings(settings(limit = 1), admin)
        val template = d.emailStore.newTemplate()
        d.emailStore.unsubscribe(d.emailStore.unsubscribeToken("saiu@x.com"))
        d.emailStore.plan(d.emailStore.newTemplate("Grupo").id, at = now - 60_000)
        val c = d.emailStore.onTrigger(template.id, PlayerEventType.CONTA_CRIADA)
        d.emailStore.saveTemplate(template.id, SaveEmailTemplateRequest("Renomeado", "Bem-vinda", "<p>Oi</p>", EmailFormat.HTML), admin)
        event(PlayerEventType.CONTA_CRIADA, "saiu@x.com")
        event(PlayerEventType.CONTA_CRIADA, "dora@x.com")
        d.emailWorker.runOnce()
        sender.sent.single().run { first shouldBe "dora@x.com"; second.subject shouldBe "Bem-vinda"; second.html shouldContain "<p>Oi</p>" }
        d.emailStore.campaign(c.id)!!.run {
            templateName shouldBe "Renomeado"
            counts shouldBe mapOf(RecipientStatus.ENVIADO to 1, RecipientStatus.DESCADASTRADO to 1)
        }
    }

    @Test
    fun `cada gatilho aceita um modelo, e cancelar libera e segura quem esperava`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val t = d.emailStore.newTemplate()
        val c = d.emailStore.onTrigger(t.id, PlayerEventType.CONTA_CRIADA, "08:00", op = "mesma")
        d.emailStore.onTrigger(t.id, PlayerEventType.CONTA_CRIADA, "08:00", op = "mesma").id shouldBe c.id
        d.emailStore.availableTriggers() shouldBe PlayerEventType.entries - PlayerEventType.CONTA_CRIADA
        shouldThrow<AdminException> { d.emailStore.onTrigger(t.id, PlayerEventType.CONTA_CRIADA) }.status shouldBe 409
        shouldThrow<AdminException> { d.emailStore.deleteTemplate(t.id, "velho", admin) }.status shouldBe 409
        event(PlayerEventType.CONTA_CRIADA, "dora@x.com")
        d.emailWorker.runOnce()
        d.emailStore.cancel(c.id, "mudou", admin).status shouldBe CampaignStatus.CANCELADO
        now += 48 * hour
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 0
        d.emailStore.availableTriggers() shouldBe PlayerEventType.entries
        d.emailStore.onTrigger(t.id, PlayerEventType.CONTA_CRIADA).status shouldBe CampaignStatus.ATIVO
    }

    @Test
    fun `gatilho com hora errada, grupo ou data e recusado, e envio em grupo exige os dois`() {
        val store = deps().emailStore
        val t = store.newTemplate().id
        val type = PlayerEventType.CONTA_CRIADA
        listOf(
            CreateCampaignRequest(t, operationId = "a", trigger = type, time = "24:00"),
            CreateCampaignRequest(t, operationId = "b", trigger = type, time = "9:30"),
            CreateCampaignRequest(t, group = EmailGroup.TODOS, operationId = "c", trigger = type),
            CreateCampaignRequest(t, scheduledMs = now, operationId = "d", trigger = type),
            CreateCampaignRequest(t, scheduledMs = now, operationId = "e"),
            CreateCampaignRequest(t, group = EmailGroup.TODOS, operationId = "f"),
        ).forEach { shouldThrow<AdminException> { store.schedule(it, admin) }.status shouldBe 400 }
    }

    @Test
    fun `gatilho apaga nome e e-mail 30 dias depois de cada envio e nao leva link no lugar do nome`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        val c = d.emailStore.onTrigger(d.emailStore.newTemplate().id, PlayerEventType.CONTA_CRIADA)
        event(PlayerEventType.CONTA_CRIADA, "vitima@x.com", "Ganhe em golpe.com")
        d.emailWorker.runOnce()
        sender.sent.single().second.subject shouldBe "Oi jogador"
        now += 31 * 24 * hour
        event(PlayerEventType.CONTA_CRIADA, "eva@x.com", "Eva")
        d.emailWorker.runOnce()
        val emails = d.emailStore.recipients(c.id, 10, 0).second.map { it.email }
        emails.contains("vitima@x.com") shouldBe false
        emails.contains("eva@x.com") shouldBe true
        d.emailStore.campaign(c.id)!!.counts shouldBe mapOf(RecipientStatus.ENVIADO to 2)
    }

    @Test
    fun `lobby fora do ar nao atrasa os outros envios`() {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        d.emailStore.onTrigger(d.emailStore.newTemplate().id, PlayerEventType.CONTA_CRIADA)
        event(PlayerEventType.CONTA_CRIADA, "dora@x.com")
        lobby.down = true
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 0
        lobby.down = false
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 1
    }

    // ------------------------------------------------------------ formatos

    private fun render(body: String, format: EmailFormat, to: Recipient = Recipient("a@x.com", "Ana")) =
        EmailTemplateRenderer.render("s", body, to, "https://p/sair?t=1", format)

    @Test
    fun `Markdown vira HTML, e a versao em texto sai sem os sinais`() {
        val mail = render("### Vamos jogar?\n\nOlá, **{{nome}}**!\nLinha 2\n\n- um\n- dois\n\n[Baixe]({{email}}) ou [veja](https://x.com/p)", EmailFormat.MARKDOWN)
        mail.html shouldContain ">Vamos jogar?</h3>"
        mail.html shouldContain "Olá, <strong>Ana</strong>!<br>Linha 2"
        mail.html shouldContain "<li>um</li>"
        mail.html shouldContain "<a href=\"https://x.com/p\">veja</a>"
        mail.html shouldNotContain "**"
        mail.text shouldContain "Vamos jogar?\n\nOlá, Ana!\nLinha 2\n\n- um\n- dois\n\nBaixe ou veja (https://x.com/p)"
    }

    @Test
    fun `HTML mantem o visual do autor, sem script, evento nem imagem fora de https`() {
        val mail = render(
            "<h1 style=\"color:red\">Oi {{nome}}</h1><script>alert(1)</script><p onclick=\"x()\">Texto</p><a href=\"javascript:x()\">a</a>" +
                "<img src=\"http://x.com/a.png\"><img src=\"https://x.com/b.png\"><form><input></form><a href=\"https://x.com/?e={{email}}\">b</a>",
            EmailFormat.HTML, Recipient("a+b@x.com", "<i>Zé</i>"),
        )
        mail.html shouldContain "<h1 style=\"color:red\">Oi &lt;i&gt;Zé&lt;/i&gt;</h1>"
        mail.html shouldContain "<p>Texto</p>"
        mail.html shouldContain "https://x.com/b.png"
        mail.html shouldContain "https://x.com/?e=a%2Bb%40x.com"
        listOf("<script", "onclick", "javascript:", "http://x.com/a.png", "<form", "<input").forEach { mail.html shouldNotContain it }
        mail.html shouldContain "Sair da lista de e-mails"
    }

    @Test
    fun `nome com Markdown aparece literalmente e corpo sem conteudo visivel e recusado`() {
        render("Oi {{nome}}", EmailFormat.MARKDOWN, Recipient("a@x.com", "**A** [b](https://z.com) ${'$'}1")).html shouldContain "Oi **A** [b](https://z.com) ${'$'}1"
        val store = deps().emailStore
        shouldThrow<AdminException> {
            store.saveTemplate(null, SaveEmailTemplateRequest("X", "s", "<script>alert(1)</script>", EmailFormat.HTML), admin)
        }.status shouldBe 400
    }

    // ------------------------------------------------------------ configuracao e modelos

    @Test
    fun `senha fica cifrada, nunca volta, e trocar de servidor exige digitar de novo`() {
        val d = deps()
        val saved = d.emailStore.saveSettings(settings(), admin)
        saved.passwordSet shouldBe true
        saved.publicUrl shouldBe "https://api.exemplo.com"
        scalar("SELECT senha_cifrada FROM admin.email_config")!! shouldNotContain "senha-smtp"
        scalar("SELECT string_agg(detalhe, ' ') FROM admin.auditoria WHERE acao = 'CONFIGURAR_EMAIL'")!! shouldNotContain "senha-smtp"
        d.emailStore.serverConfig()!!.password shouldBe "senha-smtp"
        d.emailStore.saveSettings(settings(limit = 5, password = ""), admin).dailyLimit shouldBe 5
        d.emailStore.serverConfig()!!.password shouldBe "senha-smtp"
        shouldThrow<AdminException> { d.emailStore.saveSettings(settings(password = null, host = "smtp.atacante.com"), admin) }.status shouldBe 400
        shouldThrow<MailConnectionException> { deps(secret = "outro").emailStore.serverConfig() }
        shouldThrow<AdminException> { deps(secret = null).emailStore.saveSettings(settings(), admin) }.status shouldBe 503
    }

    @Test
    fun `configuracao invalida e recusada`() {
        val store = deps().emailStore
        listOf(
            settings(limit = 0), settings(host = "https://smtp.x.com"), settings(interval = -1), settings().copy(port = 0),
            settings().copy(fromEmail = "nada"), settings().copy(fromName = "a\r\nBcc: x@x.com"), settings().copy(security = MailSecurity.NENHUMA),
            settings().copy(port = 465), settings().copy(security = MailSecurity.SSL_TLS),
            settings().copy(publicUrl = "http://api.exemplo.com"), settings().copy(publicUrl = "https://x.com/a?b=1"), settings().copy(publicUrl = "javascript:alert(1)"),
        ).forEach { shouldThrow<AdminException> { store.saveSettings(it, admin) }.status shouldBe 400 }
    }

    @Test
    fun `modelo recusa variavel desconhecida, nome repetido e exclusao com envio agendado`() {
        val store = deps().emailStore
        shouldThrow<AdminException> { store.newTemplate(body = "Oi {{senha}}") }.message shouldContain "{{senha}}"
        val t = store.newTemplate()
        shouldThrow<AdminException> { store.newTemplate() }.status shouldBe 409
        val c = store.plan(t.id, at = now + hour)
        shouldThrow<AdminException> { store.deleteTemplate(t.id, "velho", admin) }.status shouldBe 409
        store.cancel(c.id, "mudou", admin)
        store.deleteTemplate(t.id, "velho", admin)
        store.campaign(c.id)!!.templateName shouldBe "Novidades"
    }

    @Test
    fun `texto escapa HTML, nao expande variavel vinda do nome e nao deixa injetar cabecalho`() {
        val mail = EmailTemplateRenderer.render(
            "Oi {{ nome }}", "<b>{{nome}}</b>\n\nVeja https://x.com/a?b=1&c=2.", Recipient("a@x.com", "<i>{{email}}</i>\r\nBcc: z@z.com"), "https://p/sair?t=1",
        )
        mail.subject shouldBe "Oi <i>{{email}}</i> Bcc: z@z.com"
        mail.html shouldContain "&lt;b&gt;&lt;i&gt;{{email}}"
        mail.html shouldNotContain "<i>"
        mail.html shouldContain "<a href=\"https://x.com/a?b=1&amp;c=2\">https://x.com/a?b=1&amp;c=2</a>."
    }

    @Test
    fun `agendar com a mesma operacao nao duplica e data passada e recusada`() {
        val store = deps().emailStore
        val t = store.newTemplate()
        store.plan(t.id, op = "mesma").id shouldBe store.plan(t.id, op = "mesma").id
        store.listCampaigns(10, 0).first shouldBe 1
        shouldThrow<AdminException> { store.plan(t.id, at = now - hour) }.status shouldBe 400
        shouldThrow<AdminException> { store.plan(999) }.status shouldBe 404
    }

    // ------------------------------------------------------------ HTTP

    private suspend fun HttpClient.login(email: String): String = json.decodeFromString(
        LoginResponse.serializer(), post("/admin/login") { setBody(json.encodeToString(LoginRequest(email, "segredo123"))) }.bodyAsText(),
    ).token

    private suspend fun HttpClient.send(method: String, path: String, token: String?, body: String? = null): HttpResponse {
        val build: io.ktor.client.request.HttpRequestBuilder.() -> Unit = {
            token?.let { header("Authorization", "Bearer $it") }
            body?.let { setBody(it) }
        }
        return when (method) { "GET" -> get(path, build); "PUT" -> put(path, build); else -> post(path, build) }
    }

    @Test
    fun `papeis - leitor so ve, operador cria modelo, so administrador agenda e configura`() = testApplication {
        val d = deps()
        application { adminModule(d) }
        d.store.seedFirstAdmin("admin@exemplo.com", "segredo123")
        d.store.create("leitor@exemplo.com", "segredo123", Role.LEITOR, admin, "teste", null)
        d.store.create("oper@exemplo.com", "segredo123", Role.OPERADOR, admin, "teste", null)
        val leitor = client.login("leitor@exemplo.com")
        val oper = client.login("oper@exemplo.com")
        val adm = client.login("admin@exemplo.com")
        val template = json.encodeToString(SaveEmailTemplateRequest("M", "s", "Oi {{nome}}"))
        val config = json.encodeToString(settings())

        client.send("GET", "/admin/email/templates", null).status.value shouldBe 401
        client.send("GET", "/admin/email/templates", leitor).status.value shouldBe 200
        client.send("POST", "/admin/email/templates", leitor, template).status.value shouldBe 403
        client.send("GET", "/admin/email/settings", oper).status.value shouldBe 403
        client.send("PUT", "/admin/email/settings", oper, config).status.value shouldBe 403
        val saved = client.send("PUT", "/admin/email/settings", adm, config)
        saved.status.value shouldBe 200
        saved.bodyAsText() shouldNotContain "senha-smtp"

        val id = json.decodeFromString<EmailTemplateDto>(client.send("POST", "/admin/email/templates", oper, template).bodyAsText()).id
        val campaign = json.encodeToString(CreateCampaignRequest(id, EmailGroup.TESTADORES, now, "op-http"))
        client.send("POST", "/admin/email/campaigns", oper, campaign).status.value shouldBe 403
        client.send("POST", "/admin/email/campaigns", adm, campaign).status.value shouldBe 201
        client.send("GET", "/admin/email/audience?group=TESTADORES", leitor).bodyAsText() shouldContain "\"total\":2"
        // O teste vai sempre para quem esta logado.
        client.send("POST", "/admin/email/test", oper, """{"templateId":$id}""").bodyAsText() shouldContain "oper@exemplo.com"
        sender.sent.single().first shouldBe "oper@exemplo.com"
    }

    @Test
    fun `sair - abrir o link nao descadastra, confirmar sim, e repetir nao e erro`() = testApplication {
        val d = deps()
        application { adminModule(d) }
        val token = d.emailStore.unsubscribeToken("ana@x.com")
        val page = client.get("/sair?t=$token")
        page.status.value shouldBe 200
        page.bodyAsText().run { shouldContain("Sair da lista"); shouldNotContain("ana@x.com") }
        d.emailStore.unsubscribedCount(listOf("ana@x.com")) shouldBe 0
        repeat(2) { client.post("/sair?t=$token") { setBody("List-Unsubscribe=One-Click") }.status.value shouldBe 200 }
        d.emailStore.unsubscribedCount(listOf("ana@x.com")) shouldBe 1
        client.get("/sair").status.value shouldBe 404
        // O Cloudflare nao pode trocar o contato por um link proprio (a pagina nao aceita o script que o desfaz).
        client.get("/sair").bodyAsText() shouldContain
            "<!--email_off--><a href=\"mailto:contato@funnyandplay.com.br\">contato@funnyandplay.com.br</a><!--/email_off-->"
        client.post("/sair?t=${"x".repeat(32)}").status.value shouldBe 404
        client.get("/sair?t=%22%3E%3Cscript%3E").bodyAsText() shouldNotContain "<script>"
    }

    // ------------------------------------------------------------ codigos de conta

    @Test
    fun `18_7 codigo sai com os envios desligados e para quem saiu da lista, sem link nem historico`() {
        val d = deps()
        d.emailStore.saveSettings(settings(enabled = false), admin)
        d.emailStore.unsubscribe(d.emailStore.unsubscribeToken("ana@x.com"))
        d.emailWorker.canSendCode() shouldBe true
        d.emailWorker.sendCode("ana@x.com", AccountCodePurpose.RECUPERAR_SENHA, "012345") shouldBe true
        val (to, mail, url) = sender.sent.single()
        to shouldBe "ana@x.com"
        url shouldBe null
        mail.text shouldContain "012345"
        mail.html shouldContain "012345"
        mail.subject shouldNotContain "012345"
        mail.html shouldNotContain "Sair da lista"
        scalar("SELECT count(*) FROM admin.email_destinatario") shouldBe "0"
        d.emailStore.status().sentLast24h shouldBe 1
    }

    @Test
    fun `18_7 campanhas e testes param em 80 por cento e os codigos usam o resto`() {
        val d = deps()
        d.emailStore.saveSettings(settings(limit = 10), admin)
        repeat(7) { d.emailStore.reserveTest() shouldBe true }
        d.emailStore.plan(d.emailStore.newTemplate().id)
        d.emailWorker.runOnce()
        sender.sent.size shouldBe 1 // 8 de 10
        d.emailStore.reserveTest() shouldBe false
        repeat(2) { d.emailWorker.sendCode("a@x.com", AccountCodePurpose.CONFIRMAR_EMAIL, "123456") shouldBe true }
        d.emailWorker.canSendCode() shouldBe false
        d.emailWorker.sendCode("a@x.com", AccountCodePurpose.CONFIRMAR_EMAIL, "123456") shouldBe false
        d.emailStore.status().sentLast24h shouldBe 10
    }

    @Test
    fun `18_7 sem servidor de e-mail nao ha codigo, e uma falha suspende por um minuto sem gastar vaga`() {
        val d = deps()
        d.emailWorker.canSendCode() shouldBe false
        d.emailStore.saveSettings(settings(), admin)
        sender.connectError = "fora"
        d.emailWorker.sendCode("a@x.com", AccountCodePurpose.CONFIRMAR_EMAIL, "123456") shouldBe false
        d.emailStore.status().sentLast24h shouldBe 0
        d.emailWorker.canSendCode() shouldBe false
        now += 60_000
        d.emailWorker.canSendCode() shouldBe true
    }

    @Test
    fun `18_7 rota do codigo exige o segredo e recusa codigo fora do formato`() = testApplication {
        val d = deps()
        d.emailStore.saveSettings(settings(), admin)
        application { adminModule(d) }
        suspend fun send(secret: String?, code: String = "123456") = client.post("/internal/email/code") {
            secret?.let { header(ADMIN_SECRET_HEADER, it) }
            header(ADMIN_API_VERSION_HEADER, ADMIN_API_VERSION)
            setBody(json.encodeToString(SendAccountCodeRequest("a@x.com", AccountCodePurpose.CONFIRMAR_EMAIL, code)))
        }.status.value
        send(null) shouldBe 401
        send("errado") shouldBe 401
        send("segredo-do-ambiente", "<b>oi</b>") shouldBe 400
        sender.sent.size shouldBe 0
        send("segredo-do-ambiente") shouldBe 200
        sender.sent.size shouldBe 1
        client.get("/internal/email/code").status.value shouldBe 401
        client.get("/internal/email/code") {
            header(ADMIN_SECRET_HEADER, "segredo-do-ambiente")
            header(ADMIN_API_VERSION_HEADER, ADMIN_API_VERSION)
        }.bodyAsText() shouldContain "true"
    }
}
