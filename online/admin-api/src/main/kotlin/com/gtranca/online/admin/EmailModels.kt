package com.gtranca.online.admin

import com.gtranca.online.contracts.ErrorCode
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
}

/** SSL_TLS = TLS desde a conexao (465); STARTTLS = sobe para TLS e exige que suba (587); NENHUMA = so sem usuario. */
@Serializable
enum class MailSecurity { STARTTLS, SSL_TLS, NENHUMA }

@Serializable
enum class EmailGroup { JOGADORES, TESTADORES, TESTADORES_PENDENTES, TESTADORES_CADASTRADOS, TESTADORES_VERIFICAR, TODOS }

@Serializable
enum class CampaignStatus { AGENDADO, ENVIANDO, CONCLUIDO, CANCELADO }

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
data class EmailTemplateDto(val id: Long, val name: String, val subject: String, val body: String, val createdMs: Long, val updatedMs: Long)

@Serializable
data class EmailTemplatesPage(val items: List<EmailTemplateDto>, val total: Int, val limit: Int, val offset: Int)

@Serializable
data class SaveEmailTemplateRequest(val name: String, val subject: String, val body: String)

@Serializable
data class EmailPreviewRequest(val subject: String, val body: String)

@Serializable
data class EmailPreviewResponse(val subject: String, val text: String)

/** POST /admin/email/test (operador+): vai so para o e-mail de quem esta logado. [templateId] nulo = mensagem padrao. */
@Serializable
data class EmailTestRequest(val templateId: Long? = null)

@Serializable
data class EmailTestResponse(val sentTo: String)

@Serializable
data class EmailAudienceResponse(val total: Int, val unsubscribed: Int)

/** POST /admin/email/campaigns (administrador). [operationId] obrigatorio: repetir devolve o mesmo envio, nunca agenda dois. */
@Serializable
data class CreateCampaignRequest(val templateId: Long, val group: EmailGroup, val scheduledMs: Long, val operationId: String)

@Serializable
data class CampaignDto(
    val id: Long, val templateName: String, val group: EmailGroup, val scheduledMs: Long, val status: CampaignStatus,
    val createdBy: String, val createdMs: Long, val startedMs: Long?, val finishedMs: Long?,
    val counts: Map<RecipientStatus, Int>,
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

class RenderedEmail(val subject: String, val text: String, val html: String)

/**
 * Modelo de e-mail (Sec18.7): texto simples com `{{nome}}` e `{{email}}`. O texto do operador e os dados do jogador
 * sao sempre escapados no HTML, e a troca e feita numa passada so (um nome com "{{email}}" nao e expandido de novo).
 */
object EmailTemplateRenderer {
    val VARIABLES = setOf("nome", "email")
    private val variable = Regex("""\{\{\s*([^{}]*?)\s*}}""")
    private val url = Regex("""https?://[^\s<>"']*[^\s<>"'.,;:!?)]""")

    fun validate(subject: String, body: String) {
        val unknown = variable.findAll("$subject\n$body").map { it.groupValues[1] }.filter { it !in VARIABLES }.toSet()
        if (unknown.isNotEmpty()) {
            adminError(
                ErrorCode.REQUISICAO_INVALIDA,
                "Variável desconhecida: ${unknown.joinToString { "{{$it}}" }}. Use {{nome}} ou {{email}}.", 400,
            )
        }
    }

    private fun fill(text: String, to: Recipient) = variable.replace(text) {
        when (it.groupValues[1]) {
            "nome" -> to.name
            "email" -> to.email
            else -> it.value
        }
    }

    fun escape(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    private fun linkify(raw: String): String = buildString {
        var last = 0
        for (m in url.findAll(raw)) {
            append(escape(raw.substring(last, m.range.first)))
            append("<a href=\"${escape(m.value)}\">${escape(m.value)}</a>")
            last = m.range.last + 1
        }
        append(escape(raw.substring(last)))
    }

    /** Assunto sem quebra de linha (injecao de cabecalho). O link de saida entra SEMPRE, no texto e no HTML. */
    fun render(subject: String, body: String, to: Recipient, unsubscribeUrl: String): RenderedEmail {
        val filledSubject = fill(subject, to).replace(Regex("""\p{Cntrl}+"""), " ").trim()
        val filled = fill(body, to).replace("\r\n", "\n").trim()
        val why = "Você recebeu este e-mail porque tem uma conta ou uma inscrição de testador no Tranca-Bot."
        val paragraphs = filled.split(Regex("\n{2,}")).joinToString("\n") {
            "<p style=\"margin:0 0 16px\">${linkify(it).replace("\n", "<br>")}</p>"
        }
        val html = """<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width"></head>
<body style="margin:0;padding:24px 12px;background:#F5EFE3;font-family:Arial,sans-serif;font-size:16px;line-height:1.5;color:#081634">
<div style="max-width:560px;margin:0 auto;background:#ffffff;border-radius:8px;overflow:hidden">
<div style="background:#14307F;color:#F5C542;padding:16px 24px;font-size:20px;font-weight:bold">TRANCA-BOT</div>
<div style="padding:24px">
$paragraphs
</div>
<div style="padding:16px 24px;border-top:1px solid #dddddd;font-size:13px;color:#555555">$why
<br><a href="${escape(unsubscribeUrl)}" style="color:#14307F">Sair da lista de e-mails</a></div>
</div></body></html>"""
        return RenderedEmail(filledSubject, "$filled\n\n--\n$why\nPara sair da lista de e-mails: $unsubscribeUrl\n", html)
    }
}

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
