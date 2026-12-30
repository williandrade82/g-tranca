package com.gtranca.online.admin

import com.icegreen.greenmail.util.GreenMail
import com.icegreen.greenmail.util.ServerSetup
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import jakarta.mail.MessagingException
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMultipart
import java.net.InetAddress
import java.net.ServerSocket
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException
import org.eclipse.angus.mail.smtp.SMTPSendFailedException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** Envio SMTP de verdade, contra um servidor de mentira na propria maquina (nada sai para a internet). */
class SmtpMailSenderTest {
    private val server = GreenMail(ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP))

    @BeforeEach fun start() = server.start()
    @AfterEach fun stop() = server.stop()

    private fun config(security: MailSecurity = MailSecurity.NENHUMA, port: Int = server.smtp.port) =
        MailServerConfig("127.0.0.1", port, security, "", null, "Tranca-Bot é", "contato@exemplo.com", "resposta@exemplo.com", 0, "https://p", 1)

    @Test
    fun `mensagem chega com acentos, texto e HTML e o cancelar inscricao do programa de e-mail`() {
        val url = "https://p/sair?t=abc"
        val mail = EmailTemplateRenderer.render("Olá, {{nome}}", "Ação já!", Recipient("ana@x.com", "José"), url)
        SmtpMailSender().open(config()).use { it.send(Recipient("ana@x.com", "José"), mail, url) shouldBe SendResult.Sent }
        val received = server.receivedMessages.single()
        received.subject shouldBe "Olá, José"
        (received.from.single() as InternetAddress).personal shouldBe "Tranca-Bot é"
        received.getHeader("List-Unsubscribe").single() shouldBe "<$url>"
        received.getHeader("List-Unsubscribe-Post").single() shouldBe "List-Unsubscribe=One-Click"
        val parts = received.content as MimeMultipart
        (parts.getBodyPart(0).content as String) shouldContain "Ação já!"
        parts.getBodyPart(1).contentType shouldContain "text/html"
    }

    @Test
    fun `STARTTLS exigido, sem suporte no servidor nao envia nada`() {
        shouldThrow<MailConnectionException> {
            SmtpMailSender().open(config(MailSecurity.STARTTLS)).close()
        }
        server.receivedMessages.size shouldBe 0
    }

    @Test
    fun `servidor fora do ar vira erro de conexao`() {
        shouldThrow<MailConnectionException> { SmtpMailSender(connectTimeoutMs = 1_000).open(config(port = 1)) }
    }

    // Porta 465 com STARTTLS: o servidor espera o TLS, nos esperamos a saudacao, e ninguem fala.
    @Test
    fun `servidor que nao fala nada explica porta e seguranca`() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { mute ->
            shouldThrow<MailConnectionException> {
                SmtpMailSender(timeoutMs = 500).open(config(MailSecurity.STARTTLS, mute.localPort))
            }.message.orEmpty() shouldContain "465 usa SSL/TLS"
        }
    }

    @Test
    fun `classifica as recusas do servidor`() {
        fun address(code: Int, text: String) =
            MessagingException("Invalid Addresses", SMTPAddressFailedException(InternetAddress("a@x.com"), "RCPT TO", code, text))
        fun data(code: Int, text: String) = SMTPSendFailedException("DATA", code, text, null, null, null, null)
        (classify(address(550, "5.1.1 nao existe")) is SendResult.Rejected) shouldBe true
        (classify(address(450, "4.2.2 caixa cheia")) as SendResult.Deferred).serverWide shouldBe false
        (classify(data(550, "5.4.5 Daily user sending limit exceeded")) as SendResult.Deferred).serverWide shouldBe true
        (classify(data(421, "4.7.0 Try again later")) as SendResult.Deferred).serverWide shouldBe true
        (classify(MessagingException("conexao caiu")) is SendResult.Unknown) shouldBe true
    }
}
