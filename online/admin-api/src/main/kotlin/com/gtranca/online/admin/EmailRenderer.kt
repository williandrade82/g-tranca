package com.gtranca.online.admin

import com.gtranca.online.contracts.AccountCodePurpose
import com.gtranca.online.contracts.AccountLimits
import com.gtranca.online.contracts.ErrorCode
import java.net.URLEncoder
import org.commonmark.Extension
import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist

class RenderedEmail(val subject: String, val text: String, val html: String)

/**
 * Modelo de e-mail (Sec18.7) em Markdown ou HTML, com `{{nome}}` e `{{email}}`. O corpo vira HTML, passa pela mesma
 * limpeza nos dois formatos (sem script, formulario nem imagem fora de https) e entra na moldura do Tranca-Bot. Os dados do
 * jogador so entram DEPOIS disso, como texto: um nome com Markdown, HTML ou "{{email}}" aparece literalmente.
 */
object EmailTemplateRenderer {
    private val VARIABLES = setOf("nome", "email")
    private val variable = Regex("""\{\{\s*([^{}]*?)\s*}}""")

    /** So letras e numeros: o Markdown nao mexe na marca, nem dentro de **negrito** ou de um link. */
    private val mark = Regex("gtvar0(nome|email)0gtvar")

    private val extensions: List<Extension> = listOf(AutolinkExtension.create(), TablesExtension.create())
    private val markdown = Parser.builder().extensions(extensions).build()

    // Quebra de linha simples continua sendo quebra (como nos modelos de texto simples) e HTML dentro do Markdown vira texto.
    private val markdownHtml = HtmlRenderer.builder().extensions(extensions).softbreak("<br>").escapeHtml(true).build()

    private val allowed = Safelist.relaxed()
        .addTags("hr", "center", "font", "del", "s")
        .addAttributes(":all", "style", "align", "valign", "width", "height", "bgcolor")
        .addAttributes("table", "border", "cellpadding", "cellspacing")
        .addAttributes("font", "color", "size", "face")
        .removeProtocols("a", "href", "ftp")
        .removeProtocols("img", "src", "http")

    /** Programas de e-mail ignoram folhas de estilo: no Markdown o visual vai em cada elemento. */
    private val markdownStyles = mapOf(
        "p" to "margin:0 0 16px",
        "h1" to "margin:24px 0 12px;font-size:26px;line-height:1.25;color:#14307F",
        "h2" to "margin:24px 0 12px;font-size:22px;line-height:1.25;color:#14307F",
        "h3" to "margin:24px 0 12px;font-size:18px;line-height:1.3;color:#14307F",
        "h4" to "margin:16px 0 8px;font-size:16px;color:#14307F",
        "ul" to "margin:0 0 16px;padding-left:24px",
        "ol" to "margin:0 0 16px;padding-left:24px",
        "blockquote" to "margin:0 0 16px;padding:4px 16px;border-left:4px solid #F5C542",
        "hr" to "margin:24px 0;border:0;border-top:1px solid #dddddd",
        "table" to "margin:0 0 16px;border-collapse:collapse",
        "th" to "padding:6px 12px;border:1px solid #dddddd;text-align:left",
        "td" to "padding:6px 12px;border:1px solid #dddddd",
        "pre" to "margin:0 0 16px;padding:12px;background:#F5EFE3;white-space:pre-wrap",
        "img" to "max-width:100%;height:auto",
    )

    fun validate(subject: String, body: String, format: EmailFormat) {
        val unknown = variable.findAll("$subject\n$body").map { it.groupValues[1] }.filter { it !in VARIABLES }.toSet()
        if (unknown.isNotEmpty()) {
            adminError(
                ErrorCode.REQUISICAO_INVALIDA,
                "Variável desconhecida: ${unknown.joinToString { "{{$it}}" }}. Use {{nome}} ou {{email}}.", 400,
            )
        }
        val content = content(body, format)
        if (!content.hasText() && content.selectFirst("img") == null) {
            adminError(ErrorCode.REQUISICAO_INVALIDA, "O texto do e-mail não tem nenhum conteúdo visível.", 400)
        }
    }

    private fun value(name: String, to: Recipient) = if (name == "nome") to.name else to.email

    private fun fillSubject(text: String, to: Recipient) =
        variable.replace(text) { if (it.groupValues[1] in VARIABLES) value(it.groupValues[1], to) else it.value }

    fun escape(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    /** Corpo limpo, ainda com as marcas no lugar das variaveis. */
    private fun content(body: String, format: EmailFormat): Element {
        val marked = variable.replace(body.replace("\r\n", "\n")) {
            if (it.groupValues[1] in VARIABLES) "gtvar0${it.groupValues[1]}0gtvar" else it.value
        }
        val raw = if (format == EmailFormat.HTML) marked else markdownHtml.render(markdown.parse(marked))
        val clean = Cleaner(allowed).clean(Jsoup.parse(raw))
        clean.outputSettings(Document.OutputSettings().prettyPrint(false))
        if (format == EmailFormat.MARKDOWN) {
            clean.body().allElements.forEach { e -> markdownStyles[e.normalName()]?.let { e.attr("style", it) } }
        }
        return clean.body()
    }

    private fun fill(content: Element, to: Recipient) = content.nodeStream().toList().forEach { node ->
        if (node is TextNode) {
            if (mark.containsMatchIn(node.wholeText)) node.text(mark.replace(node.wholeText) { value(it.groupValues[1], to) })
        } else if (node is Element) {
            node.attributes().toList().filter { mark.containsMatchIn(it.value) }.forEach { a ->
                val isUrl = a.key == "href" || a.key == "src"
                node.attr(a.key, mark.replace(a.value) { m -> value(m.groupValues[1], to).let { if (isUrl) URLEncoder.encode(it, "UTF-8") else it } })
            }
        }
    }

    private val blocks = setOf("p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "dl", "blockquote", "pre", "table", "center")

    /** Versao em texto simples, para quem le o e-mail sem HTML: o link aparece por extenso. */
    private fun plain(node: Node): String = when (node) {
        is TextNode -> if (node.parent()?.normalName() == "pre") node.wholeText else node.wholeText.replace(Regex("\\s+"), " ")
        is Element -> {
            val inner = node.childNodes().joinToString("") { plain(it) }
            when (val tag = node.normalName()) {
                "br" -> "\n"
                "hr" -> "\n\n---\n\n"
                "img" -> node.attr("alt")
                "a" -> node.attr("href").removePrefix("mailto:").let { if (it.isEmpty() || it.removePrefix("http://").removePrefix("https://") == inner.trim().removePrefix("http://").removePrefix("https://")) inner else "$inner ($it)" }
                "li" -> "\n" + (if (node.parent()?.normalName() == "ol") "${node.elementSiblingIndex() + 1}. " else "- ") + inner.trim()
                "tr" -> "\n$inner"
                "td", "th" -> "$inner  "
                in blocks -> "\n\n$inner\n\n"
                else -> inner
            }
        }
        else -> ""
    }

    /** Assunto sem quebra de linha (injecao de cabecalho). O link de saida entra SEMPRE, no texto e no HTML. */
    fun render(subject: String, body: String, to: Recipient, unsubscribeUrl: String, format: EmailFormat = EmailFormat.MARKDOWN): RenderedEmail {
        val filledSubject = fillSubject(subject, to).replace(Regex("""\p{Cntrl}+"""), " ").trim()
        val content = content(body, format).also { fill(it, to) }
        val text = plain(content).replace(Regex("[ \t]*\n[ \t]*"), "\n").replace(Regex("\n{3,}"), "\n\n").trim()
        val why = "Você recebeu este e-mail porque tem uma conta ou uma inscrição de testador no Tranca-Bot."
        val html = frame(content.html(), "$why\n<br><a href=\"${escape(unsubscribeUrl)}\" style=\"color:#14307F\">Sair da lista de e-mails</a>")
        return RenderedEmail(filledSubject, "$text\n\n--\n$why\nPara sair da lista de e-mails: $unsubscribeUrl\n", html)
    }

    /**
     * Codigo de conta (Sec18.1): texto fixo, sem o nome do jogador. O nome vem de cadastro publico, e o e-mail pode ir
     * para alguem que nunca se cadastrou.
     */
    fun renderCode(purpose: AccountCodePurpose, code: String): RenderedEmail {
        val (subject, action) = when (purpose) {
            AccountCodePurpose.CONFIRMAR_EMAIL -> "Confirme seu e-mail no Tranca-Bot" to "confirmar o seu e-mail"
            AccountCodePurpose.RECUPERAR_SENHA -> "Código para criar uma senha nova no Tranca-Bot" to "criar uma senha nova"
        }
        val intro = "Use este código no aplicativo para $action:"
        val notes = "Ele vale por ${AccountLimits.CODE_TTL_MINUTES} minutos e só pode ser usado uma vez. " +
            "Não passe este código a ninguém: a nossa equipe nunca pede."
        val ignore = "Se não foi você que pediu, ignore este e-mail. Nada muda na conta."
        val why = "Mensagem automática sobre uma conta do Tranca-Bot."
        val html = frame(
            "<p>$intro</p><p style=\"font-size:32px;font-weight:bold;letter-spacing:6px;color:#14307F\">$code</p><p>$notes</p><p>$ignore</p>", why,
        )
        return RenderedEmail(subject, "$intro\n\n$code\n\n$notes\n\n$ignore\n\n--\n$why\n", html)
    }

    /** Aviso a equipe (Sec18.14): so o numero, nunca o nome nem a foto de ninguem. */
    fun renderReports(waiting: Int): RenderedEmail {
        val subject = if (waiting == 1) "1 denúncia esperando no Tranca-Bot" else "$waiting denúncias esperando no Tranca-Bot"
        val text = (if (waiting == 1) "Há 1 denúncia de jogador" else "Há $waiting denúncias de jogadores") + " esperando a sua decisão."
        val how = "Entre no console de gerenciamento e abra Denúncias."
        val why = "Mensagem automática para a equipe do Tranca-Bot, no máximo uma por dia."
        return RenderedEmail(subject, "$text\n\n$how\n\n--\n$why\n", frame("<p>$text</p><p>$how</p>", why))
    }

    private fun frame(content: String, footer: String) = """<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width"></head>
<body style="margin:0;padding:24px 12px;background:#F5EFE3;font-family:Arial,sans-serif;font-size:16px;line-height:1.5;color:#081634">
<div style="max-width:560px;margin:0 auto;background:#ffffff;border-radius:8px;overflow:hidden">
<div style="background:#14307F;color:#F5C542;padding:16px 24px;font-size:20px;font-weight:bold">TRANCA-BOT</div>
<div style="padding:24px">
$content
</div>
<div style="padding:16px 24px;border-top:1px solid #dddddd;font-size:13px;color:#555555">$footer</div>
</div></body></html>"""
}
