package com.gtranca.online.admin

import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.PlayerEventDto
import com.gtranca.online.contracts.PlayerEventType
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Base64
import javax.sql.DataSource

/** Destinatario reservado para envio: ja contou no limite e ja esta marcado ENVIANDO no banco. */
data class ClaimedEmail(val id: Long, val to: Recipient, val subject: String, val body: String, val format: EmailFormat, val token: String)

/**
 * Banco da comunicacao por e-mail (Sec18.7): configuracao, modelos, envios, destinatarios, descadastro e limite.
 * Toda escrita do operador grava a auditoria na MESMA transacao.
 */
class EmailStore(
    private val db: DataSource,
    private val audit: AuditLog,
    private val box: SecretBox?,
    private val clock: () -> Long,
) {
    private val secure = SecureRandom()

    private fun <T> tx(block: (Connection) -> T): T = db.connection.use { c ->
        c.autoCommit = false
        try {
            block(c).also { c.commit() }
        } catch (e: Throwable) {
            c.rollback()
            throw e
        }
    }

    private fun PreparedStatement.bind(vararg values: Any?) = values.forEachIndexed { i, v -> setObject(i + 1, v) }
    private fun Connection.exec(sql: String, vararg v: Any?): Int = prepareStatement(sql).use { it.bind(*v); it.executeUpdate() }
    private fun <T> Connection.query(sql: String, vararg v: Any?, row: (ResultSet) -> T): List<T> =
        prepareStatement(sql).use { st -> st.bind(*v); st.executeQuery().use { rs -> buildList { while (rs.next()) add(row(rs)) } } }
    private fun Connection.count(sql: String, vararg v: Any?): Int = query(sql, *v) { it.getInt(1) }.single()
    private fun ResultSet.longOrNull(i: Int): Long? = getLong(i).takeUnless { wasNull() }
    private fun bad(message: String, status: Int = 400): Nothing = adminError(ErrorCode.REQUISICAO_INVALIDA, message, status)

    // ---------------------------------------------------------------- configuracao

    private class ConfigRow(val dto: EmailSettingsDto, val sealed: String?, val updatedMs: Long)

    private fun configRow(c: Connection, lock: Boolean = false): ConfigRow? = c.query(
        "SELECT servidor, porta, seguranca, usuario, senha_cifrada, remetente_nome, remetente_email, responder_para, " +
            "limite_24h, intervalo_s, url_publica, ativo, atualizado_ms FROM admin.email_config WHERE id = 1" + if (lock) " FOR UPDATE" else "",
    ) {
        ConfigRow(
            EmailSettingsDto(
                it.getString(1), it.getInt(2), MailSecurity.valueOf(it.getString(3)), it.getString(4), it.getString(5) != null,
                it.getString(6), it.getString(7), it.getString(8), it.getInt(9), it.getInt(10), it.getString(11), it.getBoolean(12),
            ),
            it.getString(5), it.getLong(13),
        )
    }.singleOrNull()

    fun settings(): EmailSettingsDto? = db.connection.use { configRow(it)?.dto }

    /** Pronta para conectar; `null` = nao configurada. @throws MailConnectionException se a senha gravada nao abre. */
    fun serverConfig(): MailServerConfig? {
        val row = db.connection.use { configRow(it) } ?: return null
        val s = row.dto
        val password = row.sealed?.let {
            box?.open(it) ?: throw MailConnectionException("A senha gravada não pôde ser lida. Digite-a de novo na Configuração.")
        }
        return MailServerConfig(
            s.host, s.port, s.security, s.username, password, s.fromName, s.fromEmail, s.replyTo, s.intervalSeconds, s.publicUrl, row.updatedMs,
        )
    }

    fun saveSettings(req: UpdateEmailSettingsRequest, actor: Actor): EmailSettingsDto = tx { c ->
        val host = req.host.trim().lowercase()
        val username = req.username.trim()
        val fromName = req.fromName.trim()
        val fromEmail = normalizeEmail(req.fromEmail) ?: bad("Informe um e-mail de remetente válido.")
        val replyTo = if (req.replyTo.isBlank()) "" else normalizeEmail(req.replyTo) ?: bad("O e-mail de resposta não é válido.")
        val publicUrl = req.publicUrl.trim().trimEnd('/')
        if (!Regex("[a-z0-9]([a-z0-9.-]{0,251}[a-z0-9])?").matches(host)) bad("Informe o endereço do servidor de e-mail, sem https:// nem porta.")
        if (req.port !in 1..65_535) bad("Porta inválida.")
        if (username.length > 254 || username.any { it.isISOControl() }) bad("Usuário inválido.")
        if (fromName.isEmpty() || fromName.length > 100 || fromName.any { it.isISOControl() }) bad("Informe o nome do remetente (até 100 caracteres).")
        if (req.dailyLimit !in 1..EmailLimits.MAX_DAILY) bad("O limite a cada 24 horas deve ficar entre 1 e ${EmailLimits.MAX_DAILY}.")
        if (req.intervalSeconds !in 0..EmailLimits.MAX_INTERVAL_S) bad("O intervalo entre e-mails deve ficar entre 0 e ${EmailLimits.MAX_INTERVAL_S} segundos.")
        validatePublicUrl(publicUrl)
        // A senha nunca trafega sem criptografia.
        if (req.security == MailSecurity.NENHUMA && username.isNotEmpty()) bad("Com usuário e senha, escolha STARTTLS ou SSL/TLS.")
        // Trocadas, os dois lados esperam o outro falar e a conexao so termina quando o tempo acaba.
        if (req.port == 465 && req.security != MailSecurity.SSL_TLS) bad("A porta 465 só funciona com SSL/TLS. Escolha SSL/TLS ou troque a porta.")
        if (req.port == 587 && req.security == MailSecurity.SSL_TLS) bad("A porta 587 usa STARTTLS. Escolha STARTTLS ou use a porta 465.")

        val current = configRow(c, lock = true)
        val newPassword = req.password?.takeIf { it.isNotEmpty() }
        // Sem isto, trocar so o servidor mandaria a senha gravada para um endereco qualquer.
        val sameServer = current != null && current.dto.host == host && current.dto.port == req.port &&
            current.dto.security == req.security && current.dto.username == username
        val sealed = when {
            username.isEmpty() -> null
            newPassword != null -> {
                if (newPassword.length > 500) bad("Senha grande demais.")
                box?.seal(newPassword)
                    ?: adminError(ErrorCode.SERVICO_INDISPONIVEL, "Falta o ADMIN_INTERNAL_SECRET no servidor para guardar a senha com segurança.", 503)
            }
            sameServer && current?.sealed != null -> current.sealed
            else -> bad("Digite a senha do servidor de e-mail (ela é pedida de novo quando servidor, porta, segurança ou usuário mudam).")
        }
        c.exec(
            "INSERT INTO admin.email_config (id, servidor, porta, seguranca, usuario, senha_cifrada, remetente_nome, remetente_email, " +
                "responder_para, limite_24h, intervalo_s, url_publica, ativo, atualizado_ms) VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (id) DO UPDATE SET servidor = EXCLUDED.servidor, porta = EXCLUDED.porta, seguranca = EXCLUDED.seguranca, " +
                "usuario = EXCLUDED.usuario, senha_cifrada = EXCLUDED.senha_cifrada, remetente_nome = EXCLUDED.remetente_nome, " +
                "remetente_email = EXCLUDED.remetente_email, responder_para = EXCLUDED.responder_para, limite_24h = EXCLUDED.limite_24h, " +
                "intervalo_s = EXCLUDED.intervalo_s, url_publica = EXCLUDED.url_publica, ativo = EXCLUDED.ativo, " +
                "atualizado_ms = GREATEST(EXCLUDED.atualizado_ms, admin.email_config.atualizado_ms + 1), " +
                "pausado_ate_ms = 0, ultimo_erro = NULL, ultimo_erro_ms = NULL",
            host, req.port, req.security.name, username, sealed, fromName, fromEmail, replyTo, req.dailyLimit, req.intervalSeconds,
            publicUrl, req.enabled, clock(),
        )
        audit.insert(
            c, null, actor, "CONFIGURAR_EMAIL", "email", null, "Configuração do servidor de e-mail", null,
            "servidor: $host:${req.port}; remetente: $fromEmail; limite 24h: ${req.dailyLimit}; envio: ${if (req.enabled) "ligado" else "desligado"}" +
                if (newPassword != null && username.isNotEmpty()) "; senha trocada" else "",
        )
        configRow(c)!!.dto
    }

    private fun validatePublicUrl(url: String) {
        val uri = runCatching { URI(url) }.getOrNull()
        val local = uri?.host == "localhost" || uri?.host == "127.0.0.1"
        val ok = uri != null && uri.host != null && uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
            uri.rawPath.isNullOrEmpty() && (uri.scheme == "https" || (uri.scheme == "http" && local))
        if (!ok) bad("O endereço público deve ser só https://dominio (sem caminho).")
    }

    fun status(): EmailStatusResponse = db.connection.use { c ->
        val row = configRow(c)
        val sent = usedInWindow(c)
        if (row == null) return@use EmailStatusResponse(configured = false, enabled = false, dailyLimit = 0, sentLast24h = sent)
        c.query("SELECT pausado_ate_ms, ultimo_erro, ultimo_erro_ms FROM admin.email_config WHERE id = 1") {
            EmailStatusResponse(
                true, row.dto.enabled, row.dto.dailyLimit, sent, it.getLong(1).takeIf { until -> until > clock() }, it.getString(2), it.longOrNull(3),
            )
        }.single()
    }

    private fun usedInWindow(c: Connection): Int =
        c.count("SELECT count(*) FROM admin.email_consumo WHERE quando_ms > ?", clock() - EmailLimits.WINDOW_MS)

    /** Sec18.7: campanhas, gatilhos e testes param antes do limite; o resto e dos codigos de conta. */
    private fun limitWithoutReserve(dailyLimit: Int) = dailyLimit - dailyLimit * EmailLimits.CODE_RESERVE_PERCENT / 100

    /** Registra o erro do servidor e segura a fila por [pauseMs]. */
    fun pause(error: String, pauseMs: Long) = tx { c ->
        c.exec("UPDATE admin.email_config SET pausado_ate_ms = ?, ultimo_erro = ?, ultimo_erro_ms = ? WHERE id = 1", clock() + pauseMs, error, clock())
        Unit
    }

    // ---------------------------------------------------------------- modelos

    private val templateColumns = "id, nome, assunto, corpo, criado_ms, atualizado_ms, formato"
    private fun ResultSet.template() = EmailTemplateDto(getLong(1), getString(2), getString(3), getString(4), getLong(5), getLong(6), EmailFormat.valueOf(getString(7)))

    fun templates(limit: Int, offset: Int): Pair<Int, List<EmailTemplateDto>> = db.connection.use { c ->
        c.count("SELECT count(*) FROM admin.email_modelo") to
            c.query("SELECT $templateColumns FROM admin.email_modelo ORDER BY nome LIMIT ? OFFSET ?", limit, offset) { it.template() }
    }

    fun template(id: Long): EmailTemplateDto? = db.connection.use { c ->
        c.query("SELECT $templateColumns FROM admin.email_modelo WHERE id = ?", id) { it.template() }.singleOrNull()
    }

    /** [id] nulo = novo. */
    fun saveTemplate(id: Long?, req: SaveEmailTemplateRequest, actor: Actor): EmailTemplateDto {
        val name = req.name.trim()
        val subject = req.subject.trim()
        val body = req.body.trim()
        if (name.isEmpty() || name.length > EmailLimits.MAX_TEMPLATE_NAME || name.any { it.isISOControl() }) {
            bad("Informe o nome do modelo (até ${EmailLimits.MAX_TEMPLATE_NAME} caracteres).")
        }
        if (subject.isEmpty() || subject.length > EmailLimits.MAX_SUBJECT || subject.any { it.isISOControl() }) {
            bad("Informe o assunto, numa linha só (até ${EmailLimits.MAX_SUBJECT} caracteres).")
        }
        if (body.isEmpty() || body.length > EmailLimits.MAX_BODY || '\u0000' in body) bad("Escreva o texto do e-mail (até ${EmailLimits.MAX_BODY} caracteres).")
        EmailTemplateRenderer.validate(subject, body, req.format)
        return try {
            tx { c ->
                val now = clock()
                val saved = if (id == null) {
                    c.query(
                        "INSERT INTO admin.email_modelo (nome, assunto, corpo, criado_ms, atualizado_ms, formato) VALUES (?, ?, ?, ?, ?, ?) RETURNING $templateColumns",
                        name, subject, body, now, now, req.format.name,
                    ) { it.template() }.single()
                } else {
                    c.query(
                        "UPDATE admin.email_modelo SET nome = ?, assunto = ?, corpo = ?, atualizado_ms = ?, formato = ? WHERE id = ? RETURNING $templateColumns",
                        name, subject, body, now, req.format.name, id,
                    ) { it.template() }.singleOrNull() ?: bad("Modelo não encontrado.", 404)
                }
                // O envio por gatilho usa sempre o modelo como esta agora, inclusive o nome.
                if (id != null) c.exec("UPDATE admin.email_envio SET modelo_nome = ? WHERE modelo_id = ? AND situacao = 'ATIVO'", name, id)
                audit.insert(
                    c, null, actor, if (id == null) "CRIAR_MODELO_EMAIL" else "EDITAR_MODELO_EMAIL", saved.id.toString(), null,
                    if (id == null) "Criação de modelo de e-mail" else "Edição de modelo de e-mail", null, "modelo: $name; formato: ${req.format}",
                )
                saved
            }
        } catch (e: SQLException) {
            if (e.sqlState == "23505") bad("Já existe um modelo com esse nome.", 409) else throw e
        }
    }

    fun deleteTemplate(id: Long, reason: String, actor: Actor) = tx { c ->
        val name = c.query("SELECT nome FROM admin.email_modelo WHERE id = ? FOR UPDATE", id) { it.getString(1) }.singleOrNull()
            ?: bad("Modelo não encontrado.", 404)
        if (c.count("SELECT count(*) FROM admin.email_envio WHERE modelo_id = ? AND situacao IN ('AGENDADO', 'ATIVO')", id) > 0) {
            bad("Há um envio agendado ou um gatilho com este modelo. Cancele o envio antes de excluir.", 409)
        }
        c.exec("DELETE FROM admin.email_modelo WHERE id = ?", id)
        audit.insert(c, null, actor, "EXCLUIR_MODELO_EMAIL", id.toString(), null, reason.trim(), null, "modelo: $name")
    }

    // ---------------------------------------------------------------- descadastro

    /** Token do link /sair deste endereco (cria na primeira vez; e sempre o mesmo depois). */
    fun unsubscribeToken(email: String): String = tx { token(it, email) }

    private fun hash(email: String) =
        MessageDigest.getInstance("SHA-256").digest(email.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun token(c: Connection, email: String): String {
        val fresh = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also(secure::nextBytes))
        c.exec("INSERT INTO admin.email_contato (email_hash, token, criado_ms) VALUES (?, ?, ?) ON CONFLICT DO NOTHING", hash(email), fresh, clock())
        return c.query("SELECT token FROM admin.email_contato WHERE email_hash = ?", hash(email)) { it.getString(1) }.single()
    }

    fun knowsToken(token: String): Boolean = db.connection.use { it.count("SELECT count(*) FROM admin.email_contato WHERE token = ?", token) > 0 }

    /** Idempotente. `false` = link desconhecido. */
    fun unsubscribe(token: String): Boolean =
        tx { it.exec("UPDATE admin.email_contato SET saiu_ms = COALESCE(saiu_ms, ?) WHERE token = ?", clock(), token) > 0 }

    fun unsubscribedCount(emails: List<String>): Int = db.connection.use { c ->
        c.count("SELECT count(*) FROM admin.email_contato WHERE saiu_ms IS NOT NULL AND email_hash = ANY (?)", c.createArrayOf("text", emails.map(::hash).toTypedArray()))
    }

    /** Dos [members], quem saiu da lista; a saida mais recente primeiro. */
    fun unsubscribed(members: List<Recipient>): List<UnsubscribedDto> {
        val byHash = members.associateBy { hash(it.email) }
        return db.connection.use { c ->
            c.query(
                "SELECT email_hash, saiu_ms FROM admin.email_contato WHERE saiu_ms IS NOT NULL AND email_hash = ANY (?) ORDER BY saiu_ms DESC, email_hash",
                c.createArrayOf("text", byHash.keys.toTypedArray()),
            ) { byHash.getValue(it.getString(1)).run { UnsubscribedDto(email, name, it.getLong(2)) } }
        }
    }

    /** Volta a receber os proximos envios. A auditoria guarda so o codigo do endereco, como a tabela de contatos. */
    fun reactivate(email: String, reason: String, actor: Actor) = tx { c ->
        val hash = hash(email)
        if (c.exec("UPDATE admin.email_contato SET saiu_ms = NULL WHERE email_hash = ? AND saiu_ms IS NOT NULL", hash) == 0) {
            bad("Este e-mail não está fora da lista. Atualize a página.", 404)
        }
        audit.insert(c, null, actor, "REATIVAR_EMAIL", hash.take(16), null, reason.trim(), null, "voltou para a lista de e-mails")
    }

    // ---------------------------------------------------------------- envios

    private val campaignColumns = "id, modelo_nome, grupo, agendado_ms, situacao, criado_por, criado_ms, iniciado_ms, concluido_ms, gatilho, hora"

    private fun campaigns(c: Connection, tail: String, vararg v: Any?): List<CampaignDto> {
        val rows = c.query("SELECT $campaignColumns FROM admin.email_envio $tail", *v) {
            CampaignDto(
                it.getLong(1), it.getString(2), it.getString(3)?.let(EmailGroup::valueOf), it.getLong(4), CampaignStatus.valueOf(it.getString(5)),
                it.getString(6), it.getLong(7), it.longOrNull(8), it.longOrNull(9), emptyMap(),
                it.getString(10)?.let(PlayerEventType::valueOf), it.getString(11),
            )
        }
        if (rows.isEmpty()) return rows
        val counts = c.query(
            "SELECT envio_id, situacao, count(*) FROM admin.email_destinatario WHERE envio_id = ANY (?) GROUP BY 1, 2",
            c.createArrayOf("bigint", rows.map { it.id }.toTypedArray()),
        ) { Triple(it.getLong(1), RecipientStatus.valueOf(it.getString(2)), it.getInt(3)) }.groupBy { it.first }
        return rows.map { r -> r.copy(counts = counts[r.id].orEmpty().associate { it.second to it.third }) }
    }

    fun listCampaigns(limit: Int, offset: Int): Pair<Int, List<CampaignDto>> = db.connection.use { c ->
        c.count("SELECT count(*) FROM admin.email_envio") to campaigns(c, "ORDER BY (situacao = 'ATIVO') DESC, agendado_ms DESC, id DESC LIMIT ? OFFSET ?", limit, offset)
    }

    fun campaign(id: Long): CampaignDto? = db.connection.use { campaigns(it, "WHERE id = ?", id).singleOrNull() }

    fun recipients(campaignId: Long, limit: Int, offset: Int): Pair<Int, List<CampaignRecipientDto>> = db.connection.use { c ->
        c.count("SELECT count(*) FROM admin.email_destinatario WHERE envio_id = ?", campaignId) to c.query(
            // Quem falhou primeiro: e o que o operador procura.
            "SELECT email, nome, situacao, erro, atualizado_ms FROM admin.email_destinatario WHERE envio_id = ? " +
                "ORDER BY (situacao = 'FALHOU') DESC, email, id LIMIT ? OFFSET ?",
            campaignId, limit, offset,
        ) { CampaignRecipientDto(it.getString(1), it.getString(2), RecipientStatus.valueOf(it.getString(3)), it.getString(4), it.getLong(5)) }
    }

    /** Gatilhos sem envio ativo: cada um aceita um modelo so (indice unico no banco). */
    fun availableTriggers(): List<PlayerEventType> = db.connection.use { c ->
        val taken = c.query("SELECT gatilho FROM admin.email_envio WHERE situacao = 'ATIVO'") { it.getString(1) }.toSet()
        PlayerEventType.entries.filter { it.name !in taken }
    }

    fun schedule(req: CreateCampaignRequest, actor: Actor): CampaignDto = try {
        tx { schedule(it, req, actor) }
    } catch (e: SQLException) {
        if (e.sqlState == "23505") bad("Este gatilho já tem um modelo. Cancele o envio dele antes de escolher outro.", 409) else throw e
    }

    private fun schedule(c: Connection, req: CreateCampaignRequest, actor: Actor): CampaignDto {
        if (req.operationId.isBlank()) bad("Identificador de operação inválido.")
        val now = clock()
        val at: Long
        if (req.trigger != null) {
            if (req.group != null || req.scheduledMs != null) bad("Um envio com gatilho vai só para quem causou o evento: não informe grupo nem data.")
            if (req.time != null && !TIME.matches(req.time)) bad("Informe a hora do envio (de 00:00 a 23:59).")
            at = now
        } else {
            if (req.group == null || req.scheduledMs == null || req.time != null) bad("Escolha um gatilho, ou um grupo com data e hora.")
            at = req.scheduledMs
            // Folga de 5 min para "agora" com relogios um pouco diferentes; teto para pegar ano digitado errado.
            if (at < now - 5 * 60_000L) bad("A data e hora do envio já passou.")
            if (at > now + 366L * 24 * 3_600_000L) bad("Agende para no máximo um ano à frente.")
        }
        // FOR UPDATE: nao deixa o modelo ser excluido no meio.
        val name = c.query("SELECT nome FROM admin.email_modelo WHERE id = ? FOR UPDATE", req.templateId) { it.getString(1) }.singleOrNull()
        val created = if (name == null) 0 else c.exec(
            "INSERT INTO admin.email_envio (operacao_id, modelo_id, modelo_nome, grupo, agendado_ms, situacao, criado_por, criado_ms, gatilho, hora) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (operacao_id) DO NOTHING",
            req.operationId, req.templateId, name, req.group?.name, at,
            (if (req.trigger != null) CampaignStatus.ATIVO else CampaignStatus.AGENDADO).name, actor.email, now, req.trigger?.name, req.time,
        )
        val saved = campaigns(c, "WHERE operacao_id = ?", req.operationId).singleOrNull() ?: bad("Modelo não encontrado.", 404)
        if (created == 1) {
            val target = if (req.trigger != null) "gatilho: ${req.trigger}; hora: ${req.time ?: "no gatilho"}"
            else "grupo: ${req.group}; para: ${Instant.ofEpochMilli(at)}"
            audit.insert(
                c, null, actor, "AGENDAR_ENVIO_EMAIL", saved.id.toString(), null, "Agendamento de envio de e-mail", null, "modelo: $name; $target",
            )
        }
        return saved
    }

    /** O que ja saiu nao volta; quem estava na fila nao recebe mais. */
    fun cancel(id: Long, reason: String, actor: Actor): CampaignDto = tx { c ->
        val status = c.query("SELECT situacao FROM admin.email_envio WHERE id = ? FOR UPDATE", id) { CampaignStatus.valueOf(it.getString(1)) }.singleOrNull()
            ?: bad("Envio não encontrado.", 404)
        if (status == CampaignStatus.CONCLUIDO) bad("Este envio já terminou.", 409)
        if (status != CampaignStatus.CANCELADO) {
            c.exec("UPDATE admin.email_envio SET situacao = 'CANCELADO', concluido_ms = ? WHERE id = ?", clock(), id)
            audit.insert(c, null, actor, "CANCELAR_ENVIO_EMAIL", id.toString(), null, reason.trim(), null, "situação anterior: $status")
        }
        campaigns(c, "WHERE id = ?", id).single()
    }

    // ---------------------------------------------------------------- usado pelo EmailWorker

    /** Roda [block] so se nenhuma outra instancia do admin-api estiver enviando (trava do Postgres, cai com a conexao). */
    fun exclusive(block: () -> Unit): Boolean = db.connection.use { c ->
        if (!c.query("SELECT pg_try_advisory_lock($WORKER_LOCK)") { it.getBoolean(1) }.single()) return@use false
        try {
            block()
        } finally {
            c.query("SELECT pg_advisory_unlock($WORKER_LOCK)") { it.getBoolean(1) }
        }
        true
    }

    /** Sobrou ENVIANDO = o processo caiu no meio: pode ter saido, entao nunca repete. So chamar dentro de [exclusive]. */
    fun closeInterrupted() = tx { c ->
        c.exec(
            "UPDATE admin.email_destinatario SET situacao = 'FALHOU', atualizado_ms = ?, " +
                "erro = 'O servidor reiniciou durante o envio: pode ou não ter chegado (não será repetido).' WHERE situacao = 'ENVIANDO'",
            clock(),
        )
    }

    fun readyToSend(): Boolean = db.connection.use { c ->
        c.query("SELECT ativo AND pausado_ate_ms <= ? FROM admin.email_config WHERE id = 1", clock()) { it.getBoolean(1) }.singleOrNull() ?: false
    }

    fun dueCampaigns(): List<Pair<Long, EmailGroup>> = db.connection.use { c ->
        c.query("SELECT id, grupo FROM admin.email_envio WHERE situacao = 'AGENDADO' AND agendado_ms <= ? ORDER BY agendado_ms, id", clock()) {
            it.getLong(1) to EmailGroup.valueOf(it.getString(2))
        }
    }

    /**
     * Poe na fila do gatilho quem causou cada evento: ja, ou no dia seguinte na hora marcada. Evento sem gatilho ativo,
     * ou anterior a criacao dele, nao manda nada. Quem ainda espera um e-mail deste gatilho nao entra de novo.
     */
    fun queueEvents(events: List<PlayerEventDto>) = tx { c ->
        val active = c.query("SELECT gatilho, id, hora, criado_ms FROM admin.email_envio WHERE situacao = 'ATIVO' FOR UPDATE") {
            it.getString(1) to Triple(it.getLong(2), it.getString(3), it.getLong(4))
        }.toMap()
        for (e in events) {
            val (campaignId, time, createdMs) = active[e.type.name] ?: continue
            val email = normalizeEmail(e.email) ?: continue
            if (e.whenMs < createdMs) continue
            val due = if (time == null) e.whenMs else nextDayAt(e.whenMs, time)
            c.exec(
                "INSERT INTO admin.email_destinatario (envio_id, email, nome, situacao, proxima_ms, atualizado_ms, evento_id) " +
                    "SELECT ?, ?, ?, 'PENDENTE', ?, ?, ? WHERE NOT EXISTS " +
                    "(SELECT 1 FROM admin.email_destinatario WHERE envio_id = ? AND email = ? AND situacao = 'PENDENTE') ON CONFLICT DO NOTHING",
                campaignId, email, safeName(e.name), due, clock(), e.id, campaignId, email,
            )
        }
    }

    private fun nextDayAt(ms: Long, time: String): Long =
        Instant.ofEpochMilli(ms).atZone(BRASILIA).toLocalDate().plusDays(1).atTime(LocalTime.parse(time)).atZone(BRASILIA).toInstant().toEpochMilli()

    /**
     * O nome vem de cadastro publico, sem confirmar o e-mail: com um endereco no lugar do nome, alguem faria o nosso
     * servidor mandar o link dele para outra pessoa. Nesse caso o e-mail sai com "jogador".
     */
    private fun safeName(name: String): String =
        name.trim().takeUnless { it.isEmpty() || Regex("""[/@\\]|\p{L}\.\p{L}{2,}""").containsMatchIn(it) } ?: "jogador"

    /** Fixa o texto e os destinatarios. Sem efeito se o envio foi cancelado enquanto o grupo era lido. */
    fun begin(campaignId: Long, members: List<Recipient>) = tx { c ->
        val now = clock()
        val started = c.exec(
            "UPDATE admin.email_envio e SET situacao = 'ENVIANDO', iniciado_ms = ?, assunto = m.assunto, corpo = m.corpo, formato = m.formato, modelo_nome = m.nome " +
                "FROM admin.email_modelo m WHERE m.id = e.modelo_id AND e.id = ? AND e.situacao = 'AGENDADO'",
            now, campaignId,
        )
        if (started == 1) {
            c.prepareStatement(
                "INSERT INTO admin.email_destinatario (envio_id, email, nome, situacao, atualizado_ms) VALUES (?, ?, ?, 'PENDENTE', ?) ON CONFLICT DO NOTHING",
            ).use { st ->
                members.forEach { st.bind(campaignId, it.email, it.name, now); st.addBatch() }
                st.executeBatch()
            }
            c.exec(
                "UPDATE admin.email_destinatario d SET situacao = 'DESCADASTRADO' FROM admin.email_contato k " +
                    "WHERE d.envio_id = ? AND k.email_hash = $RECIPIENT_HASH AND k.saiu_ms IS NOT NULL",
                campaignId,
            )
        }
    }

    /**
     * Reserva o proximo e-mail numa transacao so: confere ligado/pausa/limite/descadastro, conta no limite e marca
     * ENVIANDO. A linha da configuracao fica travada, entao fila e testes nunca passam juntos do limite.
     * `null` = nada a enviar agora. [configVersion] diferente da atual tambem devolve `null` (reconectar antes).
     */
    fun claimNext(configVersion: Long): ClaimedEmail? = tx { c ->
        val config = configRow(c, lock = true)
        if (config == null || !config.dto.enabled || config.updatedMs != configVersion) return@tx null
        if (usedInWindow(c) >= limitWithoutReserve(config.dto.dailyLimit)) return@tx null
        c.exec(
            "UPDATE admin.email_destinatario d SET situacao = 'DESCADASTRADO', atualizado_ms = ? FROM admin.email_contato k, admin.email_envio e " +
                "WHERE d.situacao = 'PENDENTE' AND e.id = d.envio_id AND e.situacao IN ('ENVIANDO', 'ATIVO') AND k.email_hash = $RECIPIENT_HASH AND k.saiu_ms IS NOT NULL",
            clock(),
        )
        val next = c.query(
            // Gatilho: texto do modelo como esta agora, e passa na frente dos envios em grupo (e uma resposta individual).
            "SELECT d.id, d.email, d.nome, COALESCE(e.assunto, m.assunto), COALESCE(e.corpo, m.corpo), " +
                "CASE WHEN e.corpo IS NULL THEN m.formato ELSE e.formato END " +
                "FROM admin.email_destinatario d JOIN admin.email_envio e ON e.id = d.envio_id LEFT JOIN admin.email_modelo m ON m.id = e.modelo_id " +
                "WHERE d.situacao = 'PENDENTE' AND e.situacao IN ('ENVIANDO', 'ATIVO') AND d.proxima_ms <= ? " +
                "ORDER BY (e.gatilho IS NULL), e.agendado_ms, e.id, d.id LIMIT 1 FOR UPDATE OF d, e",
            clock(),
        ) {
            ClaimedEmail(
                it.getLong(1), Recipient(it.getString(2), it.getString(3)), it.getString(4), it.getString(5), EmailFormat.valueOf(it.getString(6)), "",
            )
        }.singleOrNull() ?: return@tx null
        c.exec("UPDATE admin.email_destinatario SET situacao = 'ENVIANDO', tentativas = tentativas + 1, atualizado_ms = ? WHERE id = ?", clock(), next.id)
        c.exec("INSERT INTO admin.email_consumo (quando_ms) VALUES (?)", clock())
        next.copy(token = token(c, next.to.email))
    }

    fun hasWork(): Boolean = db.connection.use { c ->
        c.count(
            "SELECT count(*) FROM admin.email_destinatario d JOIN admin.email_envio e ON e.id = d.envio_id " +
                "WHERE d.situacao = 'PENDENTE' AND e.situacao IN ('ENVIANDO', 'ATIVO') AND d.proxima_ms <= ?", clock(),
        ) > 0 && usedInWindow(c) < limitWithoutReserve(configRow(c)?.dto?.dailyLimit ?: 0)
    }

    fun finish(id: Long, result: SendResult) = tx { c ->
        val now = clock()
        fun set(status: String, error: String?) =
            c.exec("UPDATE admin.email_destinatario SET situacao = ?, erro = ?, atualizado_ms = ? WHERE id = ?", status, error, now, id)
        when (result) {
            SendResult.Sent -> set("ENVIADO", null)
            is SendResult.Rejected -> set("FALHOU", result.error)
            is SendResult.Unknown -> set("FALHOU", result.error)
            is SendResult.Deferred -> c.exec(
                // Problema do servidor nao gasta tentativa do destinatario; recusa passageira dele, sim (3 no total).
                "UPDATE admin.email_destinatario SET erro = ?, atualizado_ms = ?, proxima_ms = ?, " +
                    "situacao = CASE WHEN ? OR tentativas < $MAX_ATTEMPTS THEN 'PENDENTE' ELSE 'FALHOU' END, " +
                    "tentativas = CASE WHEN ? THEN tentativas - 1 ELSE tentativas END WHERE id = ?",
                result.error, now, if (result.serverWide) 0L else now + RETRY_MS, result.serverWide, result.serverWide, id,
            )
        }
        Unit
    }

    fun completeFinished() = tx { c ->
        c.exec(
            "UPDATE admin.email_envio e SET situacao = 'CONCLUIDO', concluido_ms = ? WHERE situacao = 'ENVIANDO' AND NOT EXISTS " +
                "(SELECT 1 FROM admin.email_destinatario d WHERE d.envio_id = e.id AND d.situacao IN ('PENDENTE', 'ENVIANDO'))",
            clock(),
        )
        c.exec("DELETE FROM admin.email_consumo WHERE quando_ms < ?", clock() - 2 * EmailLimits.WINDOW_MS)
        // Politica de privacidade: nao guardar o endereco alem do necessario para acompanhar o envio.
        c.exec(
            "UPDATE admin.email_destinatario d SET email = 'apagado-' || d.id, nome = '', erro = NULL FROM admin.email_envio e " +
                "WHERE e.id = d.envio_id AND d.nome <> '' AND (e.concluido_ms < ? OR " +
                // Gatilho nao termina: contam 30 dias de cada e-mail resolvido.
                "(e.situacao = 'ATIVO' AND d.situacao NOT IN ('PENDENTE', 'ENVIANDO') AND d.atualizado_ms < ?))",
            clock() - KEEP_RECIPIENTS_MS, clock() - KEEP_RECIPIENTS_MS,
        )
    }

    /** Vaga do limite para um e-mail de teste. `false` = limite atingido. */
    fun reserveTest(): Boolean = tx { c ->
        val config = configRow(c, lock = true) ?: return@tx false
        reserve(c, limitWithoutReserve(config.dto.dailyLimit))
    }

    /** Vaga para um codigo de conta (Sec18.7): usa o limite inteiro, com os envios ligados ou nao. */
    fun reserveCode(): Boolean = tx { c ->
        val config = configRow(c, lock = true) ?: return@tx false
        reserve(c, config.dto.dailyLimit)
    }

    private fun reserve(c: Connection, limit: Int): Boolean =
        usedInWindow(c) < limit && c.exec("INSERT INTO admin.email_consumo (quando_ms) VALUES (?)", clock()) == 1

    /** Sec18.14: o aviso de denuncias do dia ja saiu? */
    fun reportNoticeSent(day: String): Boolean = db.connection.use { c ->
        c.query("SELECT 1 FROM admin.aviso_denuncia WHERE dia = ?", day) { true }.isNotEmpty()
    }

    fun markReportNotice(day: String): Boolean = tx { c ->
        c.exec("INSERT INTO admin.aviso_denuncia (dia, enviado_ms) VALUES (?, ?) ON CONFLICT DO NOTHING", day, clock()) == 1
    }

    fun oldestAdministrator(): String? = db.connection.use { c ->
        c.query("SELECT email FROM admin.membro WHERE papel = 'ADMINISTRADOR' ORDER BY criado_ms, id LIMIT 1") { it.getString(1) }.singleOrNull()
    }

    fun codeSlotFree(): Boolean = db.connection.use { c -> usedInWindow(c) < (configRow(c)?.dto?.dailyLimit ?: 0) }

    companion object {
        /** O jogo e a equipe sao do Brasil; o servidor roda em UTC. A tela diz "horario de Brasilia". */
        val BRASILIA: ZoneId = ZoneId.of("America/Sao_Paulo")
        private val TIME = Regex("([01][0-9]|2[0-3]):[0-5][0-9]")
        private const val WORKER_LOCK = 720_261_229L
        private const val MAX_ATTEMPTS = 3
        private const val KEEP_RECIPIENTS_MS = 30L * 24 * 3_600_000L

        /** Mesmo calculo de [hash], no banco. */
        private const val RECIPIENT_HASH = "encode(sha256(convert_to(d.email, 'UTF8')), 'hex')"
        private const val RETRY_MS = 30 * 60_000L
    }
}
