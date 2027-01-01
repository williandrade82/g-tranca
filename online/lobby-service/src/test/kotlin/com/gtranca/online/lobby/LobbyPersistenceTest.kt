package com.gtranca.online.lobby

import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.TableState
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.util.Base64
import kotlin.random.Random

/** Plano 2.4 / §18.2: reiniciar o lobby nao apaga convidados, tokens, fotos nem mesas. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LobbyPersistenceTest {
    private val pg = EmbeddedPostgres.start()
    private val db = pg.postgresDatabase.also { LobbyDatabase.migrate(it) }
    private var now = 1_000_000L
    private val jpeg = Base64.getEncoder().encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3))

    @BeforeEach
    fun clean() {
        db.connection.use {
            it.createStatement().execute(
                "TRUNCATE lobby.convidado, lobby.foto, lobby.mesa, lobby.conta_email, " +
                    "lobby.codigo_amigo, lobby.pedido_amizade, lobby.amizade, lobby.jogador_bloqueado, lobby.recente_oculto",
            )
        }
    }

    @AfterAll
    fun stop() = pg.close()

    private fun registry() = GuestRegistry({ now }, persistence = PostgresGuestPersistence(db))
    private fun service() = LobbyService(PersistentTableStore(PostgresTablePersistence(db)), { now }, Random(1))

    @Test
    fun `migrar de novo nao faz nada e o historico fica no schema lobby`() {
        LobbyDatabase.migrate(db)
        db.connection.use { c ->
            c.createStatement().executeQuery("SELECT count(*) FROM lobby.flyway_lobby_history").use { it.next(); it.getInt(1) } shouldNotBe 0
        }
    }

    @Test
    fun `18_2 convidado, token e foto sobrevivem ao reinicio`() {
        val id = registry().let { r ->
            val g = r.create("Ana")
            r.setPhoto(g.id, jpeg)
            g
        }
        val after = registry()
        after.authenticate(id.token) shouldBe Guest(id.id, "Ana")
        after.photo(id.id) shouldBe jpeg
        after.photoVersion(id.id) shouldBe 1
        after.authenticate("token-falso") shouldBe null
    }

    @Test
    fun `18_1 o vinculo com o Google sobrevive ao reinicio e nao guarda o identificador do Google`() {
        fun google() = GoogleAccountRegistry(PostgresGoogleLinkPersistence(db)) { now }
        val ana = GoogleUser("sub-da-ana", "ana@gmail.com", true)
        val bia = GoogleUser("sub-da-bia")
        val other = google()
        google().run {
            link(ana, ana.accountId, "Ana")
            link(bia, "E_bia", "Bia")
        }
        val after = google()
        after.account(ana.accountId) shouldBe GoogleLink(ana.accountId, ana.accountId, "ana@gmail.com", "Ana", now)
        after.hasAccountWith("ana@gmail.com") shouldBe true
        after.find(bia.accountId)?.accountId shouldBe "E_bia"
        after.account("E_bia") shouldBe null
        // outra instancia ja gravou: nao troca o vinculo, pede para tentar de novo
        runCatching { other.link(bia, "E_outra", "Outra") }.isFailure shouldBe true
        db.connection.use { c ->
            c.createStatement().executeQuery("SELECT count(*) FROM lobby.conta_google g WHERE g::text LIKE '%sub-da-%'").use { it.next(); it.getInt(1) } shouldBe 0
        }
    }

    @Test
    fun `18_1 o nome novo sobrevive ao reinicio, no convidado e nas duas contas`() {
        fun guests() = GuestRegistry({ now }, persistence = PostgresGuestPersistence(db))
        fun emails() = EmailAccountRegistry(PostgresEmailAccountPersistence(db), 4) { now }
        fun google() = GoogleAccountRegistry(PostgresGoogleLinkPersistence(db)) { now }
        val token = guests().create("Ana").token
        guests().let { it.rename(it.authenticate(token)!!.id, "Aninha") }
        guests().authenticate(token)!!.name shouldBe "Aninha"
        val (id, _) = emails().register("nome@example.com", "segredo1", "Bia")
        emails().rename(id, "Beatriz")
        emails().nameOf(id) shouldBe "Beatriz"
        val user = GoogleUser("sub-do-nome")
        google().link(user, user.accountId, "Caio")
        google().rename(user.accountId, "Caio2")
        google().account(user.accountId)!!.name shouldBe "Caio2"
    }

    @Test
    fun `18_2 o banco guarda so o hash do token`() {
        val g = registry().create("Beto")
        db.connection.use { c ->
            c.createStatement().executeQuery("SELECT token_hash FROM lobby.convidado").use { rs ->
                rs.next()
                rs.getString(1) shouldBe GuestRegistry.hash(g.token)
            }
        }
    }

    @Test
    fun `18_2 convidado expirado e apagado do banco`() {
        val g = registry().create("Caio")
        now += 25 * 3_600_000L
        registry().authenticate(g.token) shouldBe null
        registry().authenticate(g.token) shouldBe null
        db.connection.use { c ->
            c.createStatement().executeQuery("SELECT count(*) FROM lobby.convidado").use { it.next(); it.getInt(1) } shouldBe 0
        }
    }

    @Test
    fun `18_2 a mesa e o lugar ocupado sobrevivem ao reinicio`() {
        val ana = Guest("a", "Ana")
        val s1 = service()
        val id = s1.list(0).tables.first().id
        s1.join(ana, id, 2)
        val after = service().list(0).tables
        after.map { it.id } shouldContain id
        val t = after.first { it.id == id }
        t.state shouldBe TableState.ABERTA
        t.seats[2].kind shouldBe SeatKind.HUMANO
        t.seats[2].guestId shouldBe "a"
    }

    @Test
    fun `passagem ao game-service interrompida pelo reinicio volta a mesa ABERTA sem os robos postos`() {
        val ana = Guest("a", "Ana")
        val s1 = service()
        val id = s1.list(0).tables.first().id
        s1.join(ana, id, 0)
        s1.beginStart(ana, id)
        val t = service().get(ana, id)
        t.state shouldBe TableState.ABERTA
        t.seats.count { it.kind == SeatKind.ROBO } shouldBe 0
        t.seats[0].kind shouldBe SeatKind.HUMANO
    }

    @Test
    fun `18_1 conta Google com dois logins tem duas sessoes e a foto da conta sobrevive ao reinicio`() {
        val (a, b) = registry().let { r ->
            val a = r.createSession("G_abc", "Ana")
            val b = r.createSession("G_abc", "Ana")
            r.setPhoto("G_abc", jpeg)
            a to b
        }
        now += 25 * 3_600_000L // sessoes expiram; a foto da conta fica
        val r2 = registry()
        r2.create("Beto") // dispara a limpeza
        r2.photo("G_abc") shouldBe jpeg
        val r3 = GuestRegistry({ 1_000_000L }, persistence = PostgresGuestPersistence(db))
        (a.token != b.token) shouldBe true
        r3.photo("G_abc") shouldBe jpeg
    }

    @Test
    fun `18_1 os dois tokens da mesma conta valem depois do reinicio`() {
        val (a, b) = registry().let { r -> r.createSession("G_x", "Ana") to r.createSession("G_x", "Ana") }
        val r2 = registry()
        r2.authenticate(a.token)?.id shouldBe "G_x"
        r2.authenticate(b.token)?.id shouldBe "G_x"
    }

    private fun emailRegistry() = EmailAccountRegistry(PostgresEmailAccountPersistence(db), passwordCost = 4, clock = { now })

    @Test
    fun `18_1 o banco guarda so o hash bcrypt da senha, nunca a senha`() {
        emailRegistry().register("ana@exemplo.com", "segredo123", "Ana")
        val hash = db.connection.use { c ->
            c.prepareStatement("SELECT senha_hash FROM lobby.conta_email WHERE email = 'ana@exemplo.com'").executeQuery().use {
                it.next(); it.getString(1)
            }
        }
        hash.startsWith("\$2a\$") shouldBe true
        hash.contains("segredo123") shouldBe false
    }

    @Test
    fun `18_1 a conta de e-mail e a senha sobrevivem ao reinicio`() {
        emailRegistry().register("ana@exemplo.com", "segredo123", "Ana")
        emailRegistry().login("ana@exemplo.com", "segredo123").first shouldNotBe null
    }

    @Test
    fun `18_1 reset de senha sobrevive ao reinicio e a senha antiga para de valer`() {
        emailRegistry().register("ana@exemplo.com", "segredo123", "Ana")
        val temp = emailRegistry().resetPassword("ana@exemplo.com")!!
        // outra instancia (como se o pod tivesse reiniciado): a nova senha ja vale, a antiga nao.
        val after = emailRegistry()
        after.login("ana@exemplo.com", temp).first shouldNotBe null
        io.kotest.assertions.throwables.shouldThrow<LobbyException> { after.login("ana@exemplo.com", "segredo123") }
    }

    @Test
    fun `18_1 duas instancias cadastrando o mesmo e-mail ao mesmo tempo so uma vence (o banco decide)`() {
        emailRegistry().register("ana@exemplo.com", "segredo123", "Ana")
        // Uma segunda instancia (outro pod) nao tem "ana@exemplo.com" no cache dela, mas o banco ja tem: o INSERT com
        // ON CONFLICT (email) DO NOTHING falha, e o registro e recusado mesmo assim (§18.1).
        val outraInstancia = emailRegistry()
        io.kotest.assertions.throwables.shouldThrow<LobbyException> { outraInstancia.register("ana@exemplo.com", "outrasenha", "Outra") }
    }

    private fun friends() = FriendRegistry(PostgresFriendCodePersistence(db), PostgresFriendshipPersistence(db), clock = { now }, privacyPersistence = PostgresPlayerPrivacyPersistence(db))

    @Test
    fun `18_9 o codigo de amigo e a amizade sobrevivem ao reinicio`() {
        val code = friends().codeOf("E_ana")
        friends().request("E_ana", "E_beto")
        val pendingId = friends().receivedRequests("E_beto").single().id
        friends().accept("E_beto", pendingId)

        val after = friends()
        after.codeOf("E_ana") shouldBe code
        after.isFriend("E_ana", "E_beto") shouldBe true
        after.isFriend("E_beto", "E_ana") shouldBe true
        after.receivedRequests("E_beto") shouldBe emptyList()
    }

    @Test
    fun `18_9 recusar apaga o pedido do banco, nao sobrevive ao reinicio`() {
        friends().request("E_ana", "E_beto")
        val pendingId = friends().receivedRequests("E_beto").single().id
        friends().reject("E_beto", pendingId)

        val after = friends()
        after.receivedRequests("E_beto") shouldBe emptyList()
        after.isFriend("E_ana", "E_beto") shouldBe false
    }

    @Test
    fun `18_9 remover apaga a amizade do banco, nao sobrevive ao reinicio`() {
        friends().request("E_ana", "E_beto")
        friends().accept("E_beto", friends().receivedRequests("E_beto").single().id)
        friends().remove("E_ana", "E_beto")

        val after = friends()
        after.isFriend("E_ana", "E_beto") shouldBe false
        after.isFriend("E_beto", "E_ana") shouldBe false
    }

    @Test
    fun `18_9 bloqueio, pedido que nao chega e escolha dos recentes sobrevivem ao reinicio`() {
        friends().request("E_ana", "E_beto")
        friends().accept("E_beto", friends().receivedRequests("E_beto").single().id)
        friends().block("E_ana", "E_beto")
        friends().setListedInRecent("E_ana", false)
        friends().isFriend("E_ana", "E_beto") shouldBe false
        friends().request("E_beto", "E_ana")
        friends().run {
            blockedOf("E_ana") shouldBe setOf("E_beto")
            listedInRecent("E_ana") shouldBe false
            sentRequests("E_beto").size shouldBe 1
            receivedRequests("E_ana") shouldBe emptyList()
            unblock("E_ana", "E_beto")
            setListedInRecent("E_ana", true)
        }
        friends().run {
            blockedOf("E_ana") shouldBe emptySet()
            listedInRecent("E_ana") shouldBe true
            sentRequests("E_beto") shouldBe emptyList()
            receivedRequests("E_ana") shouldBe emptyList()
        }
    }

    @Test
    fun `18_9 duas instancias gerando codigo para a mesma conta ao mesmo tempo nao duplicam`() {
        val a = friends().codeOf("E_ana")
        // Outra instancia (outro pod) nao tem "E_ana" no cache dela ainda, mas o banco ja tem: o INSERT com
        // ON CONFLICT DO NOTHING falha, e ela tenta outro candidato ate achar um livre ou (aqui) ve que a
        // conta ja tem codigo no proprio processo de novo so depois de carregar - testamos so que o valor
        // persistido e o unico que vale.
        val outraInstancia = friends()
        outraInstancia.codeOf("E_ana") shouldBe a
    }
}
