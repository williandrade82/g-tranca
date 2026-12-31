package com.gtranca.online.admin

import jakarta.mail.Authenticator
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.PasswordAuthentication
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeBodyPart
import jakarta.mail.internet.MimeMessage
import jakarta.mail.internet.MimeMultipart
import java.net.SocketTimeoutException
import java.util.Date
import java.util.Properties
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException
import org.eclipse.angus.mail.smtp.SMTPSendFailedException
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException

/** Nao deu para conectar ou autenticar: nenhum e-mail saiu. [message] ja vem em pt-BR, sem a senha. */
class MailConnectionException(message: String) : RuntimeException(message)

sealed interface SendResult {
    data object Sent : SendResult

    /** O servidor recusou ESTE destinatario ou mensagem em definitivo. */
    data class Rejected(val error: String) : SendResult

    /**
     * Com certeza nao saiu, e pode dar certo depois. [serverWide] = o problema vale para todos (limite do provedor,
     * remetente recusado, servidor ocupado): pausar a fila inteira em vez de gastar os destinatarios um a um.
     */
    data class Deferred(val error: String, val serverWide: Boolean) : SendResult

    /** A conexao caiu no meio: pode ter saido. Nunca repetir. */
    data class Unknown(val error: String) : SendResult
}

interface MailConnection : AutoCloseable {
    val alive: Boolean
    /** [unsubscribeUrl] nulo = mensagem de servico (codigo de conta), sem link de saida. */
    fun send(to: Recipient, mail: RenderedEmail, unsubscribeUrl: String?): SendResult
}

interface MailSender {
    /** @throws MailConnectionException */
    fun open(config: MailServerConfig): MailConnection
}

class SmtpMailSender(private val connectTimeoutMs: Int = 10_000, private val timeoutMs: Int = 30_000) : MailSender {
    override fun open(config: MailServerConfig): MailConnection {
        val props = Properties().apply {
            put("mail.transport.protocol", "smtp")
            put("mail.smtp.host", config.host)
            put("mail.smtp.port", config.port.toString())
            put("mail.smtp.connectiontimeout", connectTimeoutMs.toString())
            put("mail.smtp.timeout", timeoutMs.toString())
            put("mail.smtp.writetimeout", timeoutMs.toString())
            put("mail.smtp.ssl.checkserveridentity", "true")
            put("mail.smtp.auth", config.username.isNotEmpty().toString())
            when (config.security) {
                MailSecurity.SSL_TLS -> put("mail.smtp.ssl.enable", "true")
                MailSecurity.STARTTLS -> {
                    put("mail.smtp.starttls.enable", "true")
                    put("mail.smtp.starttls.required", "true")
                }
                MailSecurity.NENHUMA -> Unit
            }
        }
        val session = Session.getInstance(
            props,
            if (config.username.isEmpty()) null else object : Authenticator() {
                override fun getPasswordAuthentication() = PasswordAuthentication(config.username, config.password.orEmpty())
            },
        )
        val transport = session.getTransport("smtp")
        try {
            transport.connect()
        } catch (e: jakarta.mail.AuthenticationFailedException) {
            throw MailConnectionException("O servidor de e-mail recusou o usuário ou a senha.")
        } catch (e: MessagingException) {
            val timedOut = generateSequence<Throwable>(e) { it.cause }.take(10).any { it is SocketTimeoutException }
            throw MailConnectionException(
                if (timedOut) "O servidor de e-mail não respondeu a tempo. Confira o endereço, a porta e a segurança (465 usa SSL/TLS; 587 usa STARTTLS)."
                else "Não foi possível conectar ao servidor de e-mail: ${short(e)}",
            )
        }
        return SmtpConnection(session, transport, config)
    }
}

private fun short(e: Throwable) = (e.message ?: e::class.simpleName.orEmpty()).replace(Regex("""\s+"""), " ").trim().take(300)

private class SmtpConnection(private val session: Session, private val transport: Transport, private val config: MailServerConfig) : MailConnection {
    override val alive: Boolean get() = transport.isConnected

    override fun send(to: Recipient, mail: RenderedEmail, unsubscribeUrl: String?): SendResult {
        val message = try {
            MimeMessage(session).apply {
                setFrom(InternetAddress(config.fromEmail, config.fromName, "UTF-8"))
                setRecipient(Message.RecipientType.TO, InternetAddress(to.email, true))
                if (config.replyTo.isNotEmpty()) replyTo = arrayOf(InternetAddress(config.replyTo, true))
                setSubject(mail.subject, "UTF-8")
                sentDate = Date()
                // RFC 8058: o proprio programa de e-mail mostra "Cancelar inscricao" e faz o POST em /sair.
                if (unsubscribeUrl != null) {
                    setHeader("List-Unsubscribe", "<$unsubscribeUrl>")
                    setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click")
                }
                setContent(
                    MimeMultipart(
                        "alternative",
                        MimeBodyPart().apply { setText(mail.text, "UTF-8") },
                        MimeBodyPart().apply { setContent(mail.html, "text/html; charset=UTF-8") },
                    ),
                )
                saveChanges()
            }
        } catch (e: MessagingException) {
            return SendResult.Rejected("Endereço ou mensagem inválida: ${short(e)}")
        }
        return try {
            transport.sendMessage(message, message.allRecipients)
            SendResult.Sent
        } catch (e: MessagingException) {
            classify(e)
        }
    }

    override fun close() {
        runCatching { transport.close() }
    }
}

/** Le o codigo SMTP da cadeia de excecoes: 4xx e remetente recusado = depois; 5xx = nunca; sem codigo = nao se sabe. */
internal fun classify(e: MessagingException): SendResult {
    val chain = generateSequence<Exception>(e) { (it as? MessagingException)?.nextException }.take(10).toList()
    val codes = chain.mapNotNull {
        when (it) {
            is SMTPAddressFailedException -> it.returnCode
            is SMTPSenderFailedException -> it.returnCode
            is SMTPSendFailedException -> it.returnCode
            else -> null
        }
    }.filter { it in 400..599 }
    val text = chain.map(::short).distinct().joinToString(" | ").take(400)
    // 5.4.5 = limite diario do Gmail/Workspace (vem como 550); 421/454/4.7.x = servidor ocupado ou freando o envio.
    val serverWide = chain.any { it is SMTPSenderFailedException } || codes.any { it == 421 || it == 454 } || "5.4.5" in text || "4.7." in text
    return when {
        codes.isEmpty() -> SendResult.Unknown("Sem confirmação do servidor (não será repetido): $text")
        serverWide || codes.any { it < 500 } -> SendResult.Deferred(text, serverWide)
        else -> SendResult.Rejected(text)
    }
}
