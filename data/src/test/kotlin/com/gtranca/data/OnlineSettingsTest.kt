package com.gtranca.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.jupiter.api.Test

/** Servidor online e convidado provisório nas configurações (§18.1): só no aparelho, sem mexer nos demais campos. */
class OnlineSettingsTest {
    private class MemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    // §18.1 (01/12/2026) sem nada gravado, o servidor efetivo e o host fixo (OnlineDefaults.SERVER), nao mais "".
    @Test
    fun `por padrao o servidor e o host fixo e nao ha convidado`() = runBlocking<Unit> {
        val s = DataStoreSettingsRepository(MemoryDataStore()).settings.first()
        s.onlineServer shouldBe OnlineDefaults.SERVER
        s.onlineGuest shouldBe null
        s shouldBe Settings()
    }

    // §18.1 servidor gravado so no aparelho, sem espacos nas pontas; em branco volta ao host fixo (01/12/2026).
    @Test
    fun `grava o servidor sem espacos e em branco volta ao host fixo`() = runBlocking<Unit> {
        val repo = DataStoreSettingsRepository(MemoryDataStore())
        repo.setOnlineServer("  meu-servidor:8080 ")
        repo.settings.first().onlineServer shouldBe "meu-servidor:8080"
        repo.setOnlineServer("   ")
        repo.settings.first().onlineServer shouldBe OnlineDefaults.SERVER
    }

    @Test
    fun `o convidado faz ida e volta e trocar de servidor o esquece`() = runBlocking<Unit> {
        val repo = DataStoreSettingsRepository(MemoryDataStore())
        repo.setOnlineServer("a")
        repo.setOnlineGuest(OnlineGuest("g1", "Ana", "segredo"))
        repo.settings.first().onlineGuest shouldBe OnlineGuest("g1", "Ana", "segredo")
        repo.setOnlineServer("a") // mesmo servidor: mantém
        repo.settings.first().onlineGuest shouldBe OnlineGuest("g1", "Ana", "segredo")
        repo.setOnlineServer("b")
        repo.settings.first().onlineGuest shouldBe null
        repo.setOnlineGuest(OnlineGuest("g2", "Ana", "outro"))
        repo.setOnlineGuest(null)
        repo.settings.first().onlineGuest shouldBe null
    }

    // §18.1 o e-mail da última conta só preenche a tela Entrar, e "Sair da conta" o apaga
    @Test
    fun `o e-mail da ultima conta e o convite ao convidado fazem ida e volta`() = runBlocking<Unit> {
        val repo = DataStoreSettingsRepository(MemoryDataStore())
        repo.settings.first().onlineLastEmail shouldBe null
        repo.settings.first().onlineGuestHint shouldBe GuestHint.NONE
        repo.setOnlineLastEmail(" ana@example.com ")
        repo.setOnlineGuestHint(GuestHint.SEEN)
        repo.settings.first().onlineNotices shouldBe null // §18.13: ninguém escolheu ainda
        repo.setOnlineNotices(true)
        repo.settings.first().onlineNotices shouldBe true
        repo.settings.first().onlineTerms shouldBe 0 // §18.14
        repo.setOnlineTerms(1)
        repo.settings.first().onlineTerms shouldBe 1
        repo.settings.first().onlineLastEmail shouldBe "ana@example.com"
        repo.settings.first().onlineGuestHint shouldBe GuestHint.SEEN
        repo.setOnlineLastEmail(null)
        repo.settings.first().onlineLastEmail shouldBe null
    }

    // §18.1 os últimos dados lidos são só da conta aberta: sair ou trocar de conta os apaga
    @Test
    fun `os dados da conta para o Perfil somem ao sair ou trocar de conta`() = runBlocking<Unit> {
        val repo = DataStoreSettingsRepository(MemoryDataStore())
        val card = OnlineCard("E_1", "ana@example.com", confirmed = true, google = false, password = true, balance = 500, friendCode = "ABC234", stars = 2)
        repo.setOnlineCard(card) // sem conta: ignorado
        repo.settings.first().onlineCard shouldBe null
        repo.setOnlineGuest(OnlineGuest("E_1", "Ana", "t1"))
        repo.setOnlineCard(card)
        repo.setOnlineGuest(OnlineGuest("E_1", "Paula", "t1")) // só o nome mudou
        repo.settings.first().onlineCard shouldBe card
        repo.setOnlineGuest(OnlineGuest("E_2", "Bia", "t2"))
        repo.settings.first().onlineCard shouldBe null
        repo.setOnlineCard(card) // leitura atrasada da conta de antes
        repo.settings.first().onlineCard shouldBe null
        repo.setOnlineCard(card.copy(accountId = "E_2"))
        repo.setOnlineGuest(null)
        repo.settings.first().onlineCard shouldBe null
    }

    @Test
    fun `o token nao aparece no toString`() {
        OnlineGuest("g1", "Ana", "segredo").toString().contains("segredo") shouldBe false
    }

    @Test
    fun `nao mexe nos outros campos`() = runBlocking<Unit> {
        val repo = DataStoreSettingsRepository(MemoryDataStore())
        repo.setSoundOn(false)
        repo.setOnlineServer("a")
        repo.settings.first() shouldBe Settings(soundOn = false, onlineServer = "a")
    }
}
