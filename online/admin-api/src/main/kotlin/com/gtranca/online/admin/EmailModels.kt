package com.gtranca.online.admin

import com.gtranca.online.contracts.PlayerEventType
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable

object EmailLimits {
    const val MAX_TEMPLATE_NAME = 80
    const val MAX_SUBJECT = 200
    const val MAX_BODY = 20_000
    const val MAX_REQUEST_BYTES = 128 * 1024
    const val MAX_DAILY = 100_000
    const val MAX_INTERVAL_S = 600
    const val WINDOW_MS = 24 * 3_600_000L

    /** Parte do limite de 24 horas guardada para os codigos de conta (Sec18.7). */
    const val CODE_RESERVE_PERCENT = 20
}

/** SSL_TLS = TLS desde a conexao (465); STARTTLS = sobe para TLS e exige que suba (587); NENHUMA = so sem usuario. */
@Serializable
enum class MailSecurity { STARTTLS, SSL_TLS, NENHUMA }

@Serializable
enum class EmailGroup { JOGADORES, TESTADORES, TESTADORES_PENDENTES, TESTADORES_CADASTRADOS, TESTADORES_VERIFICAR, TODOS }

@Serializable
enum class CampaignStatus { AGENDADO, ENVIANDO, CONCLUIDO, CANCELADO, ATIVO }

/** Como o texto do modelo e lido. Nos dois casos o e-mail sai em HTML, com uma versao em texto simples junto. */
@Serializable
enum class EmailFormat { MARKDOWN, HTML }

@Serializable
enum class RecipientStatus { PENDENTE, ENVIANDO, ENVIADO, FALHOU, DESCADASTRADO }

/** GET /admin/email/settings (administrador). A senha nunca volta: so se existe uma gravada. */
@Serializable
data class EmailSettingsDto(
    val host: String, val port: Int, val security: MailSecurity, val username: String, val passwordSet: Boolean,
    val fromName: String, val fromEmail: String, val replyTo: String, val dailyLimit: Int, val intervalSeconds: Int,
    val publicUrl: String, val enabled: Boolean,
)

/** [settings] nulo = o servidor de e-mail ainda nao foi configurado. */
@Serializable
data class EmailSettingsResponse(val settings: EmailSettingsDto? = null)

/** PUT /admin/email/settings (administrador). [password] nulo ou vazio = manter a gravada. */
@Serializable
data class UpdateEmailSettingsRequest(
    val host: String, val port: Int, val security: MailSecurity, val username: String = "", val password: String? = null,
    val fromName: String, val fromEmail: String, val replyTo: String = "", val dailyLimit: Int, val intervalSeconds: Int,
    val publicUrl: String, val enabled: Boolean,
)

/** GET /admin/email/status (leitor+): quadro do topo das telas de Comunicacao. */
@Serializable
data class EmailStatusResponse(
    val configured: Boolean, val enabled: Boolean, val dailyLimit: Int, val sentLast24h: Int,
    val pausedUntilMs: Long? = null, val lastError: String? = null, val lastErrorMs: Long? = null,
)

@Serializable
data class EmailTemplateDto(
    val id: Long, val name: String, val subject: String, val body: String, val createdMs: Long, val updatedMs: Long, val format: EmailFormat,
)

@Serializable
data class EmailTemplatesPage(val items: List<EmailTemplateDto>, val total: Int, val limit: Int, val offset: Int)

@Serializable
data class SaveEmailTemplateRequest(val name: String, val subject: String, val body: String, val format: EmailFormat = EmailFormat.MARKDOWN)

@Serializable
data class EmailPreviewRequest(val subject: String, val body: String, val format: EmailFormat = EmailFormat.MARKDOWN)

@Serializable
data class EmailPreviewResponse(val subject: String, val text: String, val html: String)

/** POST /admin/email/test (operador+): vai so para o e-mail de quem esta logado. [templateId] nulo = mensagem padrao. */
@Serializable
data class EmailTestRequest(val templateId: Long? = null)

@Serializable
data class EmailTestResponse(val sentTo: String)

@Serializable
data class EmailAudienceResponse(val total: Int, val unsubscribed: Int)

@Serializable
data class UnsubscribedDto(val email: String, val name: String, val leftMs: Long)

/** GET /admin/email/unsubscribed (leitor+): quem saiu da lista e ainda faz parte de algum grupo. */
@Serializable
data class UnsubscribedPage(val items: List<UnsubscribedDto>, val total: Int, val limit: Int, val offset: Int)

/** POST /admin/email/unsubscribed/reactivate (operador+). */
@Serializable
data class ReactivateEmailRequest(val email: String, val reason: String)

/** GET /admin/email/triggers (leitor+): gatilhos ainda sem modelo (cada um aceita um so). */
@Serializable
data class EmailTriggersResponse(val available: List<PlayerEventType>)

/**
 * POST /admin/email/campaigns (administrador). [operationId] obrigatorio: repetir devolve o mesmo envio, nunca agenda dois.
 * Envio em grupo: [group] e [scheduledMs]. Envio por gatilho: [trigger], e [time] nulo ("Enviar no gatilho") ou "HH:mm"
 * no horario de Brasilia (no dia seguinte ao evento).
 */
@Serializable
data class CreateCampaignRequest(
    val templateId: Long, val group: EmailGroup? = null, val scheduledMs: Long? = null, val operationId: String,
    val trigger: PlayerEventType? = null, val time: String? = null,
)

@Serializable
data class CampaignDto(
    val id: Long, val templateName: String, val group: EmailGroup?, val scheduledMs: Long, val status: CampaignStatus,
    val createdBy: String, val createdMs: Long, val startedMs: Long?, val finishedMs: Long?,
    val counts: Map<RecipientStatus, Int>, val trigger: PlayerEventType? = null, val time: String? = null,
)

@Serializable
data class CampaignsPage(val items: List<CampaignDto>, val total: Int, val limit: Int, val offset: Int)

@Serializable
data class CampaignRecipientDto(val email: String, val name: String, val status: RecipientStatus, val error: String? = null, val updatedMs: Long)

@Serializable
data class CampaignDetailResponse(
    val campaign: CampaignDto, val recipients: List<CampaignRecipientDto>, val total: Int, val limit: Int, val offset: Int,
)

data class Recipient(val email: String, val name: String)

/** Configuracao completa, com a senha ja decifrada: so para o envio, nunca sai em resposta nem em log. */
class MailServerConfig(
    val host: String, val port: Int, val security: MailSecurity, val username: String, val password: String?,
    val fromName: String, val fromEmail: String, val replyTo: String, val intervalSeconds: Int, val publicUrl: String,
    val updatedMs: Long,
)

/**
 * Cifra a senha SMTP no banco (AES-256-GCM). A chave vem de um segredo do ambiente que ja existe no admin-api
 * (`ADMIN_INTERNAL_SECRET`), com prefixo proprio: uma copia do banco sozinha nao revela a senha. Se o segredo for
 * trocado, a senha gravada deixa de abrir e precisa ser digitada de novo na tela.
 */
class SecretBox(secret: String) {
    private val key = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest("gtranca-email-smtp-v1|$secret".toByteArray()), "AES")

    fun seal(plain: String): String {
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        return Base64.getEncoder().encodeToString(iv + cipher.doFinal(plain.toByteArray()))
    }

    /** `null` = nao abre (segredo trocado ou dado corrompido). */
    fun open(sealed: String): String? = try {
        val bytes = Base64.getDecoder().decode(sealed)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12)) }
        cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    } catch (e: GeneralSecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
