package com.gtranca.online.game

import com.gtranca.online.contracts.INTERNAL_SECRET_HEADER
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.XpMatchReportRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException

/** O lobby nao aceitou o relato de XP (fora do ar, segredo errado...). */
class XpReportException(message: String) : RuntimeException(message)

/**
 * Fase 5 (docs/plano-xp.md): reporta ao lobby-service (dono das contas) a avaliacao de desempenho (Medio/Dificil,
 * `:ai`) das decisoes do assento humano [accountId] num Jogo online [matchId] que terminou - mesmo papel de
 * [EconomyClient] (`Betting.kt`), so que falando com o lobby em vez da economia. Idempotente por (conta, [matchId]).
 */
interface XpClient {
    suspend fun report(matchId: String, accountId: String, medium: List<Double>, hard: List<Double>)

    companion object {
        /** Sem XP online configurada (testes antigos): nao reporta nada, nunca falha. */
        val None = object : XpClient {
            override suspend fun report(matchId: String, accountId: String, medium: List<Double>, hard: List<Double>) = Unit
        }
    }
}

/** HTTP interno com o segredo compartilhado (variavel de ambiente/Secret; nunca no codigo), igual a [HttpEconomyClient]. */
class HttpXpClient(private val baseUrl: String, private val secret: String?) : XpClient {
    private val client by lazy {
        HttpClient(CIO) {
            install(HttpTimeout) {
                requestTimeoutMillis = 5_000
                connectTimeoutMillis = 2_000
            }
        }
    }

    override suspend fun report(matchId: String, accountId: String, medium: List<Double>, hard: List<Double>) {
        post(
            "/internal/xp/accounts/$accountId/report",
            OnlineJson.encodeToString(XpMatchReportRequest.serializer(), XpMatchReportRequest(matchId, medium, hard)),
        )
    }

    private suspend fun post(path: String, body: String) {
        if (secret.isNullOrBlank()) throw XpReportException("segredo interno nao configurado")
        val response = try {
            client.post("${baseUrl.trimEnd('/')}$path") {
                header(INTERNAL_SECRET_HEADER, secret)
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw XpReportException("lobby inacessivel: ${e::class.simpleName}")
        }
        val code = response.status.value
        if (code !in 200..299) throw XpReportException("lobby respondeu $code")
    }
}
