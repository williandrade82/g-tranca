package com.gtranca.online.admin

import com.gtranca.online.contracts.ADMIN_API_VERSION
import com.gtranca.online.contracts.ADMIN_API_VERSION_HEADER
import com.gtranca.online.contracts.ADMIN_SECRET_HEADER
import com.gtranca.online.contracts.AccountCodeAvailability
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import com.gtranca.online.contracts.Health
import com.gtranca.online.contracts.SendAccountCodeRequest
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("admin.gateway")

/**
 * O Cloudflare troca e-mails das paginas por um link proprio que so um script desfaz, e a /sair nao aceita scripts (CSP):
 * o link levava a uma pagina de erro. Os comentarios `email_off` pedem para ele nao mexer neste endereco.
 */
private const val CONTACT_LINK =
    "<!--email_off--><a href=\"mailto:contato@funnyandplay.com.br\">contato@funnyandplay.com.br</a><!--/email_off-->"

private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
private fun SessionMember.actor() = Actor(id, email)
private fun ApplicationCall.id() = parameters["id"]?.toLongOrNull() ?: adminError(ErrorCode.REQUISICAO_INVALIDA, "Identificador inválido.", 400)
private fun ApplicationCall.limit() =
    request.queryParameters["limit"]?.toIntOrNull()?.coerceIn(1, AdminLimits.MAX_PAGE_SIZE) ?: AdminLimits.DEFAULT_PAGE_SIZE
private fun ApplicationCall.offset() = request.queryParameters["offset"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0

/** So o lobby-service chama /internal/... (o proxy publico nao repassa esse caminho); segredo e versao como em `/internal/admin`. */
private suspend fun ApplicationCall.fromLobby(secret: String?, block: suspend () -> Unit) = try {
    when {
        secret == null -> adminError(ErrorCode.SERVICO_INDISPONIVEL, "Rotas internas desativadas.", 503)
        !MessageDigest.isEqual(secret.toByteArray(), request.headers[ADMIN_SECRET_HEADER].orEmpty().toByteArray()) ->
            adminError(ErrorCode.NAO_AUTENTICADO, "Não autorizado.", 401)
        request.headers[ADMIN_API_VERSION_HEADER]?.toIntOrNull() != ADMIN_API_VERSION ->
            adminError(ErrorCode.VERSAO_INCOMPATIVEL, "Versão diferente entre o lobby-service e o admin-api.", 426)
        else -> block()
    }
} catch (e: AdminException) {
    respondError(e)
}

private val ACCOUNT_CODE = Regex("[0-9]{${AccountLimits.CODE_DIGITS}}")

/** Comunicacao por e-mail (Sec18.7): /admin/email/... (console), /internal/email/code (lobby) e /sair (publica). */
internal fun Route.emailRoutes(deps: AdminDeps) {
    val store = deps.emailStore

    suspend fun members(group: EmailGroup): List<Recipient> = try {
        io { deps.emailAudience.members(group) }
    } catch (e: LobbyAdminGatewayException) {
        log.warn("lobby-service indisponivel (destinatarios de e-mail): {}", e.message)
        adminError(ErrorCode.SERVICO_INDISPONIVEL, "Contas e testadores indisponíveis agora. Tente de novo.", 503)
    }

    // Codigos de conta (Sec18.1, Sec18.7).
    get("/internal/email/code") {
        call.fromLobby(deps.internalSecret) { call.respondJson(AccountCodeAvailability(io { deps.emailWorker.canSendCode() })) }
    }
    post("/internal/email/code") {
        call.fromLobby(deps.internalSecret) {
            val req = call.receiveLimited<SendAccountCodeRequest>()
            val email = normalizeEmail(req.email)
            if (email == null || !ACCOUNT_CODE.matches(req.code)) adminError(ErrorCode.REQUISICAO_INVALIDA, "Pedido inválido.", 400)
            if (!io { deps.emailWorker.sendCode(email, req.purpose, req.code) }) {
                adminError(ErrorCode.SERVICO_INDISPONIVEL, "Não foi possível enviar o código agora.", 503)
            }
            call.respondJson(Health())
        }
    }

    get("/admin/email/status") { call.authenticated(deps, Role.LEITOR) { call.respondJson(io { store.status() }) } }

    get("/admin/email/settings") {
        call.authenticated(deps, Role.ADMINISTRADOR) { call.respondJson(EmailSettingsResponse(io { store.settings() })) }
    }
    put("/admin/email/settings") {
        call.authenticated(deps, Role.ADMINISTRADOR) { member ->
            val req = call.receiveLimited<UpdateEmailSettingsRequest>()
            call.respondJson(EmailSettingsResponse(io { store.saveSettings(req, member.actor()) }))
        }
    }

    // So para o proprio e-mail de quem esta logado: esta rota nao pode virar um jeito de escrever para qualquer um.
    post("/admin/email/test") {
        call.authenticated(deps, Role.OPERADOR) { member ->
            val req = call.receiveLimited<EmailTestRequest>()
            val template = req.templateId?.let { id ->
                io { store.template(id) } ?: adminError(ErrorCode.REQUISICAO_INVALIDA, "Modelo não encontrado.", 404)
            }
            val result = try {
                io {
                    deps.emailWorker.sendTest(
                        Recipient(member.email, "Maria (teste)"),
                        template?.let { "[Teste] ${it.subject}" } ?: "Teste do servidor de e-mail do Tranca-Bot",
                        template?.body ?: "Olá!\n\nSe você está lendo isto, o servidor de e-mail do console está funcionando.",
                        template?.format ?: EmailFormat.MARKDOWN,
                    )
                }
            } catch (e: MailConnectionException) {
                adminError(ErrorCode.SERVICO_INDISPONIVEL, e.message.orEmpty(), 502)
            }
            when (result) {
                SendResult.Sent -> call.respondJson(EmailTestResponse(member.email))
                is SendResult.Rejected -> adminError(ErrorCode.REQUISICAO_INVALIDA, result.error, 409)
                is SendResult.Deferred -> adminError(ErrorCode.SERVICO_INDISPONIVEL, result.error, 502)
                is SendResult.Unknown -> adminError(ErrorCode.SERVICO_INDISPONIVEL, result.error, 502)
            }
        }
    }

    get("/admin/email/templates") {
        call.authenticated(deps, Role.LEITOR) {
            val (total, items) = io { store.templates(call.limit(), call.offset()) }
            call.respondJson(EmailTemplatesPage(items, total, call.limit(), call.offset()))
        }
    }
    post("/admin/email/templates") {
        call.authenticated(deps, Role.OPERADOR) { member ->
            val req = call.receiveLimited<SaveEmailTemplateRequest>(EmailLimits.MAX_REQUEST_BYTES)
            call.respondJson(io { store.saveTemplate(null, req, member.actor()) }, HttpStatusCode.Created)
        }
    }
    put("/admin/email/templates/{id}") {
        call.authenticated(deps, Role.OPERADOR) { member ->
            val id = call.id()
            val req = call.receiveLimited<SaveEmailTemplateRequest>(EmailLimits.MAX_REQUEST_BYTES)
            call.respondJson(io { store.saveTemplate(id, req, member.actor()) })
        }
    }
    delete("/admin/email/templates/{id}") {
        call.authenticated(deps, Role.OPERADOR) { member ->
            val id = call.id()
            val req = call.receiveLimited<AccountActionRequest>()
            validateReason(req.reason)
            io { store.deleteTemplate(id, req.reason, member.actor()) }
            call.respondJson(Health())
        }
    }
    post("/admin/email/preview") {
        call.authenticated(deps, Role.LEITOR) {
            val req = call.receiveLimited<EmailPreviewRequest>(EmailLimits.MAX_REQUEST_BYTES)
            EmailTemplateRenderer.validate(req.subject, req.body, req.format)
            val url = EmailWorker.unsubscribeUrl(io { store.settings() }?.publicUrl ?: "https://exemplo.com.br", "exemplo")
            val mail = EmailTemplateRenderer.render(req.subject, req.body, Recipient("maria@exemplo.com", "Maria da Silva"), url, req.format)
            call.respondJson(EmailPreviewResponse(mail.subject, mail.text, mail.html))
        }
    }

    get("/admin/email/audience") {
        call.authenticated(deps, Role.LEITOR) {
            val group = EmailGroup.entries.find { it.name == call.request.queryParameters["group"] }
                ?: adminError(ErrorCode.REQUISICAO_INVALIDA, "Grupo inválido.", 400)
            val members = members(group)
            call.respondJson(EmailAudienceResponse(members.size, io { store.unsubscribedCount(members.map { it.email }) }))
        }
    }

    get("/admin/email/unsubscribed") {
        call.authenticated(deps, Role.LEITOR) {
            val members = members(EmailGroup.TODOS)
            val all = io { store.unsubscribed(members) }
            call.respondJson(UnsubscribedPage(all.drop(call.offset()).take(call.limit()), all.size, call.limit(), call.offset()))
        }
    }
    post("/admin/email/unsubscribed/reactivate") {
        call.authenticated(deps, Role.OPERADOR) { member ->
            val req = call.receiveLimited<ReactivateEmailRequest>()
            validateReason(req.reason)
            val email = normalizeEmail(req.email) ?: adminError(ErrorCode.REQUISICAO_INVALIDA, "E-mail inválido.", 400)
            io { store.reactivate(email, req.reason, member.actor()) }
            call.respondJson(Health())
        }
    }

    get("/admin/email/triggers") {
        call.authenticated(deps, Role.LEITOR) { call.respondJson(EmailTriggersResponse(io { store.availableTriggers() })) }
    }

    get("/admin/email/campaigns") {
        call.authenticated(deps, Role.LEITOR) {
            val (total, items) = io { store.listCampaigns(call.limit(), call.offset()) }
            call.respondJson(CampaignsPage(items, total, call.limit(), call.offset()))
        }
    }
    get("/admin/email/campaigns/{id}") {
        call.authenticated(deps, Role.LEITOR) {
            val id = call.id()
            val campaign = io { store.campaign(id) } ?: adminError(ErrorCode.REQUISICAO_INVALIDA, "Envio não encontrado.", 404)
            val (total, items) = io { store.recipients(id, call.limit(), call.offset()) }
            call.respondJson(CampaignDetailResponse(campaign, items, total, call.limit(), call.offset()))
        }
    }
    // So administrador: um clique aqui escreve para todos os jogadores.
    post("/admin/email/campaigns") {
        call.authenticated(deps, Role.ADMINISTRADOR) { member ->
            val req = call.receiveLimited<CreateCampaignRequest>()
            validateOperationId(req.operationId)
            call.respondJson(io { store.schedule(req, member.actor()) }, HttpStatusCode.Created)
        }
    }
    post("/admin/email/campaigns/{id}/cancel") {
        call.authenticated(deps, Role.OPERADOR) { member ->
            val id = call.id()
            val req = call.receiveLimited<AccountActionRequest>()
            validateReason(req.reason)
            call.respondJson(io { store.cancel(id, req.reason, member.actor()) })
        }
    }

    // Publicas, sem login: o token do link identifica o endereco. GET so mostra o botao (antivirus e programas de
    // e-mail abrem links sozinhos); quem descadastra e o POST, do botao ou do "cancelar inscricao" do programa de
    // e-mail (RFC 8058). A pagina nunca mostra o e-mail nem diz se ele tem conta.
    suspend fun ApplicationCall.unsubscribePage(confirm: Boolean) {
        val token = request.queryParameters["t"].orEmpty()
        val valid = Regex("[A-Za-z0-9_-]{20,64}").matches(token)
        when {
            !deps.unsubscribeLimiter.allow("sair") ->
                respondPage(HttpStatusCode.TooManyRequests, "Muitos acessos agora", "<p>Tente de novo em um minuto.</p>")
            !valid || !io { if (confirm) store.unsubscribe(token) else store.knowsToken(token) } -> respondPage(
                HttpStatusCode.NotFound, "Link inválido",
                "<p>Este link não é válido. Abra de novo o link que está no fim do e-mail ou escreva para $CONTACT_LINK.</p>",
            )
            confirm -> respondPage(
                HttpStatusCode.OK, "Pronto, você saiu da lista",
                "<p>Você não vai mais receber nossos e-mails. Sua conta e o jogo continuam funcionando normalmente.</p>",
            )
            else -> respondPage(
                HttpStatusCode.OK, "Sair da lista de e-mails",
                "<p>Quer parar de receber os e-mails do Tranca-Bot?</p>" +
                    "<form method=\"post\" action=\"/sair?t=$token\"><button type=\"submit\">Sair da lista</button></form>",
            )
        }
    }
    get("/sair") { call.unsubscribePage(confirm = false) }
    post("/sair") { call.unsubscribePage(confirm = true) }
}

private suspend fun ApplicationCall.respondPage(status: HttpStatusCode, title: String, content: String) {
    response.header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'")
    response.header("Referrer-Policy", "no-referrer")
    response.header("X-Robots-Tag", "noindex")
    respondText(
        """<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>$title | Tranca-Bot</title>
<style>body{margin:0;font:18px/1.5 system-ui,sans-serif;background:#14307F;color:#081634}main{max-width:480px;margin:10vh auto;padding:32px;
background:#F5EFE3;border-radius:12px}h1{font-size:26px;line-height:1.2;margin:0 0 16px}button{font:inherit;font-weight:600;padding:12px 24px;border:0;
border-radius:8px;background:#14307F;color:#fff;cursor:pointer}button:focus-visible{outline:3px solid #F5C542}</style></head>
<body><main><h1>$title</h1>$content</main></body></html>""",
        ContentType.Text.Html, status,
    )
}
