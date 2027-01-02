package com.gtranca.online.client

import com.gtranca.online.contracts.AcceptTermsRequest
import com.gtranca.online.contracts.AccountLogin
import com.gtranca.online.contracts.ApiError
import com.gtranca.online.contracts.BotProfile
import com.gtranca.online.contracts.BoosterLoadoutDto
import com.gtranca.online.contracts.BuyRequest
import com.gtranca.online.contracts.ConductView
import com.gtranca.online.contracts.ReportPlayerRequest
import com.gtranca.online.contracts.SetBoosterLoadoutRequest
import com.gtranca.online.contracts.DailyClaimRequest
import com.gtranca.online.contracts.EconomyError
import com.gtranca.online.contracts.EconomyLimits
import com.gtranca.online.contracts.EconomyStateDto
import com.gtranca.online.contracts.AddFriendRequest
import com.gtranca.online.contracts.BlockPlayerRequest
import com.gtranca.online.contracts.FriendSettings
import com.gtranca.online.contracts.RecentPlayersView
import com.gtranca.online.contracts.EmailAccountView
import com.gtranca.online.contracts.EmailLoginRequest
import com.gtranca.online.contracts.EmailRegisterRequest
import com.gtranca.online.contracts.FriendCodeView
import com.gtranca.online.contracts.FriendPageView
import com.gtranca.online.contracts.FriendsOverview
import com.gtranca.online.contracts.GoogleLoginRequest
import com.gtranca.online.contracts.ChangePasswordRequest
import com.gtranca.online.contracts.DeleteAccountRequest
import com.gtranca.online.contracts.ConfirmEmailRequest
import com.gtranca.online.contracts.CreateGuestRequest
import com.gtranca.online.contracts.CreateTableRequest
import com.gtranca.online.contracts.GuestIdentity
import com.gtranca.online.contracts.Health
import com.gtranca.online.contracts.JoinRequest
import com.gtranca.online.contracts.TableInviteRequest
import com.gtranca.online.contracts.ONLINE_PROTOCOL_VERSION
import com.gtranca.online.contracts.OnlineJson
import com.gtranca.online.contracts.PlayerName
import com.gtranca.online.contracts.PROTOCOL_HEADER
import com.gtranca.online.contracts.AppSignature
import com.gtranca.online.contracts.PassHostRequest
import com.gtranca.online.contracts.PlaceRobotRequest
import com.gtranca.online.contracts.RecoverPasswordRequest
import com.gtranca.online.contracts.ResetWithCodeRequest
import com.gtranca.online.contracts.SwapSeatsRequest
import com.gtranca.online.contracts.GuestPhoto
import com.gtranca.online.contracts.ShopConfigDto
import com.gtranca.online.contracts.TableId
import com.gtranca.online.contracts.TableRules
import com.gtranca.online.contracts.TableListView
import com.gtranca.online.contracts.TableView
import com.gtranca.online.contracts.ClaimMissionRequest
import com.gtranca.online.contracts.MatchHistoryView
import com.gtranca.online.contracts.MissionsView
import com.gtranca.online.contracts.NoticeDevice
import com.gtranca.online.contracts.NoticeSettings
import com.gtranca.online.contracts.XpLevelView
import com.gtranca.online.contracts.XpRankingView
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException

/**
 * Cliente do lobby (HTTP) e da partida (WebSocket) do jogo online (§18). Toda chamada leva `X-Protocol-Version` (§18.8);
 * depois do convidado, `Authorization: Bearer <token>`. O [http] precisa ter o plugin `WebSockets` ([newHttpClient]).
 */
class OnlineClient(
    val endpoint: OnlineEndpoint,
    internal val http: HttpClient,
    private val requestTimeoutMs: Long = 15_000,
    /** Chave do aplicativo (§18.2): assina cada pedido. `null` = sem assinatura (servidor de desenvolvimento). */
    private val appKey: String? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) : LobbyApi, EconomyApi {

    override suspend fun createGuest(name: String): GuestIdentity = call(
        GuestIdentity.serializer(), null, HttpMethod.Post, "guests",
        OnlineJson.encodeToString(CreateGuestRequest.serializer(), CreateGuestRequest(name)),
    )

    override suspend fun loginGoogle(idToken: String, guestToken: String?, password: String?, separate: Boolean, name: String?): AccountLogin = call(
        AccountLogin.serializer(), null, HttpMethod.Post, "accounts/google",
        OnlineJson.encodeToString(GoogleLoginRequest.serializer(), GoogleLoginRequest(idToken, guestToken, password, separate, name)),
    )

    override suspend fun setName(token: String, name: String): String = call(
        PlayerName.serializer(), token, HttpMethod.Put, "guests/me/name", OnlineJson.encodeToString(PlayerName.serializer(), PlayerName(name)),
    ).name

    override suspend fun registerEmail(email: String, password: String, name: String?, guestToken: String?): AccountLogin = call(
        AccountLogin.serializer(), null, HttpMethod.Post, "accounts/email/register",
        OnlineJson.encodeToString(EmailRegisterRequest.serializer(), EmailRegisterRequest(email, password, name, guestToken)),
    )

    override suspend fun loginEmail(email: String, password: String, guestToken: String?): AccountLogin = call(
        AccountLogin.serializer(), null, HttpMethod.Post, "accounts/email/login",
        OnlineJson.encodeToString(EmailLoginRequest.serializer(), EmailLoginRequest(email, password, guestToken)),
    )

    override suspend fun emailAccount(token: String): EmailAccountView =
        call(EmailAccountView.serializer(), token, HttpMethod.Get, "accounts/email/me")

    override suspend fun requestPasswordCode(email: String) {
        call(
            Health.serializer(), null, HttpMethod.Post, "accounts/email/recover",
            OnlineJson.encodeToString(RecoverPasswordRequest.serializer(), RecoverPasswordRequest(email)),
        )
    }

    override suspend fun resetPassword(email: String, code: String, newPassword: String) {
        call(
            Health.serializer(), null, HttpMethod.Post, "accounts/email/reset",
            OnlineJson.encodeToString(ResetWithCodeRequest.serializer(), ResetWithCodeRequest(email, code, newPassword)),
        )
    }

    override suspend fun requestEmailConfirmation(token: String) {
        call(Health.serializer(), token, HttpMethod.Post, "accounts/email/confirm/request")
    }

    override suspend fun confirmEmail(token: String, code: String): EmailAccountView = call(
        EmailAccountView.serializer(), token, HttpMethod.Post, "accounts/email/confirm",
        OnlineJson.encodeToString(ConfirmEmailRequest.serializer(), ConfirmEmailRequest(code)),
    )

    override suspend fun changePassword(token: String, currentPassword: String, newPassword: String) {
        call(
            Health.serializer(), token, HttpMethod.Post, "accounts/email/password",
            OnlineJson.encodeToString(ChangePasswordRequest.serializer(), ChangePasswordRequest(currentPassword, newPassword)),
        )
    }

    override suspend fun deleteAccount(token: String, password: String?, idToken: String?) {
        call(
            Health.serializer(), token, HttpMethod.Post, "accounts/delete",
            OnlineJson.encodeToString(DeleteAccountRequest.serializer(), DeleteAccountRequest(password, idToken)),
        )
    }

    override suspend fun endSession(token: String) {
        call(com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Delete, "session")
    }

    override suspend fun createTable(token: String, rules: TableRules): TableView = call(
        TableView.serializer(), token, HttpMethod.Post, "tables",
        OnlineJson.encodeToString(CreateTableRequest.serializer(), CreateTableRequest(rules)),
    )

    override suspend fun tables(token: String): TableListView =
        call(TableListView.serializer(), token, HttpMethod.Get, "tables")

    override suspend fun passHost(token: String, tableId: String, seat: Int): TableView = call(
        TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/host",
        OnlineJson.encodeToString(PassHostRequest.serializer(), PassHostRequest(seat)),
    )

    override suspend fun fillRobots(token: String, tableId: String): TableView =
        call(TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/robots", "{}")

    override suspend fun swapSeats(token: String, tableId: String, from: Int, to: Int): TableView = call(
        TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/swap",
        OnlineJson.encodeToString(SwapSeatsRequest.serializer(), SwapSeatsRequest(from, to)),
    )

    override suspend fun placeRobot(token: String, tableId: String, seat: Int, profile: BotProfile): TableView = call(
        TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/robot",
        OnlineJson.encodeToString(PlaceRobotRequest.serializer(), PlaceRobotRequest(seat, profile)),
    )

    override suspend fun move(token: String, tableId: String, seat: Int): TableView = call(
        TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/move",
        OnlineJson.encodeToString(JoinRequest.serializer(), JoinRequest(seat)),
    )

    override suspend fun setPhoto(token: String, photoBase64: String?) {
        call(com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Put, "guests/me/photo",
            OnlineJson.encodeToString(GuestPhoto.serializer(), GuestPhoto(photoBase64)))
    }

    override suspend fun photo(token: String, photoUrl: String): String? {
        // So caminhos do proprio lobby (nunca uma URL de fora): /api/lobby/guests/{id}/photo
        val path = photoUrl.substringBefore('?').removePrefix("/api/lobby/")
        require(path.startsWith("guests/") && path.endsWith("/photo") && path.count { it == '/' } == 2) { "caminho de foto invalido" }
        return try {
            call(GuestPhoto.serializer(), token, HttpMethod.Get, path).photoBase64
        } catch (e: OnlineException) {
            if (e.status == 404) null else throw e
        }
    }

    override suspend fun table(token: String, tableId: String): TableView =
        call(TableView.serializer(), token, HttpMethod.Get, "tables/${idOf(tableId)}")

    override suspend fun join(token: String, tableId: String, seat: Int?): TableView = call(
        TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/join",
        OnlineJson.encodeToString(JoinRequest.serializer(), JoinRequest(seat)),
    )

    override suspend fun leave(token: String, tableId: String): TableView =
        call(TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/leave", "{}")

    override suspend fun seatRobot(token: String, tableId: String, seat: Int): TableView =
        call(TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/seats/$seat/robot", "{}")

    override suspend fun removeHuman(token: String, tableId: String, seat: Int): TableView =
        call(TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/seats/$seat/remove", "{}")

    override suspend fun start(token: String, tableId: String): TableView =
        call(TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/start", "{}")

    override suspend fun close(token: String, tableId: String): TableView =
        call(TableView.serializer(), token, HttpMethod.Delete, "tables/${idOf(tableId)}")

    // ---------------------------------------------------------------------------------------------- amigos (§18.9)

    override suspend fun friendCode(token: String): FriendCodeView =
        call(FriendCodeView.serializer(), token, HttpMethod.Get, "friends/code")

    override suspend fun friendsOverview(token: String): FriendsOverview =
        call(FriendsOverview.serializer(), token, HttpMethod.Get, "friends")

    override suspend fun addFriendByCode(token: String, code: String) {
        call(
            com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Post, "friends/requests",
            OnlineJson.encodeToString(AddFriendRequest.serializer(), AddFriendRequest(code)),
        )
    }

    override suspend fun addRecentPlayer(token: String, accountId: String) {
        call(
            com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Post, "friends/requests",
            OnlineJson.encodeToString(AddFriendRequest.serializer(), AddFriendRequest(accountId = accountId)),
        )
    }

    override suspend fun recentPlayers(token: String): RecentPlayersView =
        call(RecentPlayersView.serializer(), token, HttpMethod.Get, "friends/recent")

    override suspend fun blockPlayer(token: String, accountId: String) {
        call(
            com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Post, "friends/blocks",
            OnlineJson.encodeToString(BlockPlayerRequest.serializer(), BlockPlayerRequest(accountId)),
        )
    }

    override suspend fun reportPlayer(token: String, request: ReportPlayerRequest) {
        call(
            com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Post, "reports",
            OnlineJson.encodeToString(ReportPlayerRequest.serializer(), request),
        )
    }

    override suspend fun acceptTerms(token: String, version: Int): ConductView = call(
        ConductView.serializer(), token, HttpMethod.Put, "terms",
        OnlineJson.encodeToString(AcceptTermsRequest.serializer(), AcceptTermsRequest(version)),
    )

    override suspend fun unblockPlayer(token: String, accountId: String) {
        call(com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Delete, "friends/blocks/$accountId")
    }

    override suspend fun setListedInRecent(token: String, listed: Boolean) {
        call(
            com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Put, "friends/settings",
            OnlineJson.encodeToString(FriendSettings.serializer(), FriendSettings(listed)),
        )
    }

    override suspend fun acceptFriendRequest(token: String, requestId: String) {
        call(com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Post, "friends/requests/$requestId/accept", "{}")
    }

    override suspend fun rejectFriendRequest(token: String, requestId: String) {
        call(com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Post, "friends/requests/$requestId/reject", "{}")
    }

    override suspend fun removeFriend(token: String, friendAccountId: String) {
        call(com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Delete, "friends/$friendAccountId")
    }

    override suspend fun inviteFriendToTable(token: String, tableId: String, seat: Int, toAccountId: String): TableView = call(
        TableView.serializer(), token, HttpMethod.Post, "tables/${idOf(tableId)}/invites",
        OnlineJson.encodeToString(TableInviteRequest.serializer(), TableInviteRequest(seat, toAccountId)),
    )

    override suspend fun acceptTableInvite(token: String, inviteId: String): TableView =
        call(TableView.serializer(), token, HttpMethod.Post, "friends/invites/$inviteId/accept", "{}")

    // ---------------------------------------------------------------------------------------------- XP online (Fase 5)

    override suspend fun xpLevel(token: String): XpLevelView =
        call(XpLevelView.serializer(), token, HttpMethod.Get, "xp/me")

    override suspend fun xpRanking(token: String): XpRankingView =
        call(XpRankingView.serializer(), token, HttpMethod.Get, "xp/ranking")

    override suspend fun friendPage(token: String, friendAccountId: String): FriendPageView =
        call(FriendPageView.serializer(), token, HttpMethod.Get, "friends/$friendAccountId")

    override suspend fun registerDevice(token: String, device: String): NoticeSettings = call(
        NoticeSettings.serializer(), token, HttpMethod.Put, "notices/device", OnlineJson.encodeToString(NoticeDevice.serializer(), NoticeDevice(device)),
    )

    override suspend fun removeDevice(token: String, device: String) {
        call(
            com.gtranca.online.contracts.Health.serializer(), token, HttpMethod.Post, "notices/device/remove",
            OnlineJson.encodeToString(NoticeDevice.serializer(), NoticeDevice(device)),
        )
    }

    override suspend fun setNoticeSettings(token: String, settings: NoticeSettings): NoticeSettings = call(
        NoticeSettings.serializer(), token, HttpMethod.Put, "notices/settings", OnlineJson.encodeToString(NoticeSettings.serializer(), settings),
    )

    override suspend fun missions(token: String): MissionsView =
        call(MissionsView.serializer(), token, HttpMethod.Get, "missions")

    override suspend fun claimMission(token: String, id: String, period: String): MissionsView = call(
        MissionsView.serializer(), token, HttpMethod.Post, "missions/claim",
        OnlineJson.encodeToString(ClaimMissionRequest.serializer(), ClaimMissionRequest(id, period)),
    )

    override suspend fun matchHistory(token: String, cursor: String?): MatchHistoryView =
        call(MatchHistoryView.serializer(), token, HttpMethod.Get, "history/me" + cursor?.let { "?cursor=$it" }.orEmpty())

    // ---------------------------------------------------------------------------------------------- EconomyApi

    override suspend fun economyState(token: String, accountId: String): EconomyStateDto =
        economyCall(EconomyStateDto.serializer(), token, HttpMethod.Get, "economy/${accountIdOf(accountId)}")

    override suspend fun claimDaily(token: String, accountId: String, today: Long): EconomyStateDto = economyCall(
        EconomyStateDto.serializer(), token, HttpMethod.Post, "economy/${accountIdOf(accountId)}/daily",
        OnlineJson.encodeToString(DailyClaimRequest.serializer(), DailyClaimRequest(today)),
    )

    override suspend fun buyOffer(token: String, accountId: String, offerIndex: Int, key: String): EconomyStateDto {
        require(key.isNotBlank() && key.length <= EconomyLimits.MAX_KEY) { "chave de compra invalida" }
        return economyCall(
            EconomyStateDto.serializer(), token, HttpMethod.Post, "economy/${accountIdOf(accountId)}/buy",
            OnlineJson.encodeToString(BuyRequest.serializer(), BuyRequest(offerIndex, key)),
        )
    }

    // §17.10/§14.6: rota pública, sem token de jogador (ver EconomyApi.shopConfig).
    override suspend fun shopConfig(): ShopConfigDto =
        request(ShopConfigDto.serializer(), null, HttpMethod.Get, "economy/shop-config", null, ::economyFailure)

    // §17.2/§18.5 (06/12/2026)
    override suspend fun boosterLoadout(token: String, accountId: String): BoosterLoadoutDto =
        economyCall(BoosterLoadoutDto.serializer(), token, HttpMethod.Get, "economy/${accountIdOf(accountId)}/boosters-marcados")

    override suspend fun setBoosterLoadout(token: String, accountId: String, boosterIds: List<String>): BoosterLoadoutDto = economyCall(
        BoosterLoadoutDto.serializer(), token, HttpMethod.Post, "economy/${accountIdOf(accountId)}/boosters-marcados",
        OnlineJson.encodeToString(SetBoosterLoadoutRequest.serializer(), SetBoosterLoadoutRequest(boosterIds)),
    )

    /** Confere o formato antes de montar o caminho (o mesmo que o economy-service aceita): nunca uma URL. */
    private fun accountIdOf(accountId: String): String {
        require(ACCOUNT_ID.matches(accountId)) { "id de conta invalido" }
        return accountId
    }

    /** Conexão reconectável à partida da mesa [tableId] (`/ws/match/{id}`), com o token do convidado. */
    fun matchSession(token: String, tableId: String, policy: ReconnectPolicy = ReconnectPolicy()): MatchSession =
        MatchSession(this, token, idOf(tableId), policy)

    /** Fecha o HttpClient (as conexões abertas caem). */
    fun shutdown() = http.close()

    /** Verifica se o servidor está no ar (`GET /api/lobby/health`, sem autenticação nem assinatura): `true` só com
     * resposta 2xx dentro de [timeoutMs]; qualquer erro de rede, resposta fora da faixa ou estouro de tempo vira
     * `false` (pedido 19/12/2026: gate do botão "Jogar online" e do grupo online do Inventário).
     * Sob `/api/lobby` e não `/health` (bug encontrado 20/12/2026): o `/health` puro só serve pra sonda interna do
     * Kubernetes — o ingress de produção e o proxy local (`online/edge`, `online/devenv/edge.conf`) só repassam
     * `/m` e `/api/lobby`, então uma sonda em `/health` sempre batia 404 mesmo com o servidor no ar. */
    suspend fun health(timeoutMs: Long = 5_000): Boolean = try {
        withTimeout(timeoutMs) {
            http.request("${endpoint.httpBase}/api/lobby/health") { method = HttpMethod.Get }.status.value in 200..299
        }
    } catch (e: TimeoutCancellationException) {
        false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private fun idOf(tableId: String) = TableId.normalize(tableId) ?: tableId.trim()

    internal fun HttpRequestBuilder.protocol(token: String?, method: HttpMethod, path: String) {
        header(PROTOCOL_HEADER, ONLINE_PROTOCOL_VERSION.toString())
        if (token != null) header(HttpHeaders.Authorization, "Bearer $token")
        val key = appKey ?: return
        val now = clock()
        header(AppSignature.TIME_HEADER, now.toString())
        header(AppSignature.SIGNATURE_HEADER, AppSignature.sign(key, method.value, path, now, token))
    }

    private suspend fun <T> call(
        serializer: KSerializer<T>,
        token: String?,
        method: HttpMethod,
        path: String,
        body: String? = null,
    ): T = request(serializer, token, method, "api/lobby/$path", body, ::failure)

    /** [path] já sem o prefixo (ex.: `"economy/g1/buy"`): a economia (§18.5) fica atrás do mesmo host, sem `/api/lobby`. */
    private suspend fun <T> economyCall(
        serializer: KSerializer<T>,
        token: String,
        method: HttpMethod,
        path: String,
        body: String? = null,
    ): T = request(serializer, token, method, path, body, ::economyFailure)

    private suspend fun <T> request(
        serializer: KSerializer<T>,
        token: String?,
        method: HttpMethod,
        fullPath: String,
        body: String?,
        decodeFailure: (Int, String) -> OnlineException,
    ): T {
        val response = try {
            withTimeout(requestTimeoutMs) {
                http.request("${endpoint.httpBase}/$fullPath") {
                    this.method = method
                    protocol(token, method, "/$fullPath")
                    if (body != null) {
                        contentType(ContentType.Application.Json)
                        setBody(body)
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            throw OnlineException(OnlineErrorKind.NETWORK, cause = e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OnlineException(OnlineErrorKind.NETWORK, cause = e)
        }
        val text = try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw OnlineException(OnlineErrorKind.NETWORK, cause = e)
        }
        if (response.status.value !in 200..299) throw decodeFailure(response.status.value, text)
        return try {
            OnlineJson.decodeFromString(serializer, text)
        } catch (e: SerializationException) {
            // Resposta que não é do jogo (ex.: página de um proxy): tratada como rede/servidor errado.
            throw OnlineException(OnlineErrorKind.NETWORK, status = response.status.value, cause = e)
        }
    }

    internal fun failure(status: Int, body: String): OnlineException {
        val api = runCatching { OnlineJson.decodeFromString(ApiError.serializer(), body) }.getOrNull()
        return OnlineException.fromResponse(status, api)
    }

    /** Corpo das rotas `/economy/...` (§18.5): `EconomyError`, nunca `ApiError` (são serviços diferentes). */
    internal fun economyFailure(status: Int, body: String): OnlineException {
        val error = runCatching { OnlineJson.decodeFromString(EconomyError.serializer(), body) }.getOrNull()
        return OnlineException.fromEconomyResponse(status, error)
    }

    companion object {
        private val ACCOUNT_ID = Regex("[A-Za-z0-9_-]{1,${EconomyLimits.MAX_GUEST_ID}}")

        /** HttpClient de produção (OkHttp: respeita a política de tráfego em texto puro do Android) com WebSocket. */
        fun newHttpClient(engine: HttpClientEngine? = null): HttpClient =
            if (engine == null) {
                HttpClient(OkHttp) { install(WebSockets) }
            } else {
                HttpClient(engine) { install(WebSockets) }
            }
    }
}
