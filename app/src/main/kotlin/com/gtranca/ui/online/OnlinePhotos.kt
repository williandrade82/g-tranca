package com.gtranca.ui.online

import com.gtranca.online.contracts.FriendView
import com.gtranca.online.contracts.RecentPlayerView
import com.gtranca.online.contracts.SeatKind
import com.gtranca.online.contracts.TableView
import com.gtranca.online.contracts.XpRankingEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Base64

/**
 * Fotos dos jogadores das mesas online (§18.2) e dos amigos (§18.9), por id do convidado/conta. Cada um traz o
 * caminho da foto com a versão; a foto só é baixada quando o caminho muda (uma vez por jogador, de novo se ele
 * trocar a foto). Falha de rede não apaga a foto já baixada; tenta de novo na próxima atualização.
 */
class OnlinePhotos(private val account: OnlineAccount) {
    private val _photos = MutableStateFlow<Map<String, ByteArray>>(emptyMap())
    val photos: StateFlow<Map<String, ByteArray>> = _photos.asStateFlow()

    /** Caminho já resolvido por convidado. */
    private val loaded = mutableMapOf<String, String>()

    suspend fun refresh(tables: List<TableView>) = refreshUrls(
        tables.flatMap { it.seats }.filter { it.kind == SeatKind.HUMANO && it.guestId != null }
            .associate { it.guestId!! to it.photoUrl },
    )

    /** §18.9: fotos da lista de Amigos (3.21a), pelo mesmo caminho ([FriendView.photoUrl]) que a mesa já usa. */
    suspend fun refreshFriends(friends: List<FriendView>) = refreshUrls(friends.associate { it.accountId to it.photoUrl })

    /** §18.9 "Jogou com você há pouco". */
    suspend fun refreshRecent(players: List<RecentPlayerView>) = refreshUrls(players.associate { it.accountId to it.photoUrl })

    /** Fase 5 (`docs/plano-xp.md`, 3.21b Ranking): fotos das linhas de amigo, pelo mesmo caminho ([XpRankingEntry.photoUrl]). */
    suspend fun refreshXpRanking(entries: List<XpRankingEntry>) = refreshUrls(entries.associate { it.accountId to it.photoUrl })

    private suspend fun refreshUrls(wanted: Map<String, String?>) {
        for ((guestId, url) in wanted) {
            if (loaded[guestId] == url) continue
            if (url == null) {
                loaded[guestId] = ""
                _photos.update { it - guestId }
                continue
            }
            val bytes = try {
                account.call { api, guest -> api.photo(guest.token, url) }?.let { Base64.getDecoder().decode(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                continue
            }
            loaded[guestId] = url
            _photos.update { if (bytes != null) it + (guestId to bytes) else it - guestId }
        }
    }
}
