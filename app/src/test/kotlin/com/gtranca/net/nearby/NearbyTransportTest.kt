package com.gtranca.net.nearby

import com.gtranca.engine.model.GameMode
import com.gtranca.engine.RuleSet
import com.gtranca.net.EndpointId
import com.gtranca.net.GuestSession
import com.gtranca.net.GuestStatus
import com.gtranca.net.HostSession
import com.gtranca.net.TableAdvert
import com.gtranca.net.TableRules
import com.gtranca.net.TransportEvent
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.longs.shouldBeGreaterThanOrEqual
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/** Etapa 5: o transporte Nearby (§16) sobre um Nearby falso, no relógio virtual. */
@OptIn(ExperimentalCoroutinesApi::class)
class NearbyTransportTest {

    private val network = FakeNearbyNetwork()

    private fun TestScope.node(): Pair<FakeNearbyApi, NearbyTransport> {
        val api = network.api()
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job(backgroundScope.coroutineContext[Job]))
        return api to NearbyTransport(api, scope, clock = { testScheduler.currentTime })
    }

    private val advert = TableAdvert("abcdefgh", "Mesa", "Ana", hostId = 1)

    private fun TestScope.events(t: NearbyTransport): MutableList<TransportEvent> {
        val list = mutableListOf<TransportEvent>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { t.events.collect { list += it } }
        return list
    }

    @Test
    fun `§16_2 §16_15 a presenca nao substitui nem apaga o anuncio da mesa no ar`() = runTest {
        val (hostApi, host) = node()
        host.advertise(advert)
        hostApi.advertiseStarts shouldBe 1
        host.advertisePresence(com.gtranca.net.PresenceAdvert("kkkkkk", "Ana"))
        hostApi.advertiseStarts shouldBe 1
        hostApi.advertiseStops shouldBe 0
        AdvertCodec.decode(hostApi.advertInfo!!)?.tableId shouldBe advert.tableId
        host.stopPresence()
        hostApi.advertiseStops shouldBe 0
        AdvertCodec.decode(hostApi.advertInfo!!)?.tableId shouldBe advert.tableId
        // Sem mesa no ar, a presença volta a anunciar.
        host.stopAdvertising()
        host.advertisePresence(com.gtranca.net.PresenceAdvert("kkkkkk", "Ana"))
        AdvertCodec.decodePresence(hostApi.advertInfo!!)?.key shouldBe "kkkkkk"
    }

    @Test
    fun `§16_2 §16_15 o recrutado acha a mesa mesmo se o primeiro aviso do radio se perder (busca viva recomeca e ve o anuncio, 12 s depois)`() = runTest {
        val (hostApi, host) = node()
        val (guestApi, guest) = node()
        network.suppressFound = true
        host.advertise(advert)
        guest.holdSearch(true)
        var seen: TableAdvert? = null
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { seen = guest.discover().first { it.isNotEmpty() }.single() }
        advanceTimeBy(12_000)
        runCurrent()
        seen shouldBe null
        network.suppressFound = false
        advanceTimeBy(6_000)
        runCurrent()
        seen?.tableId shouldBe advert.tableId
        (guestApi.discoveryStarts > 1) shouldBe true
        guest.holdSearch(false)
        hostApi.advertiseStarts shouldBe 1
    }

    @Test
    fun `§16_15 anuncio que demora 30 s no Nearby estoura em 5 s e nao prende a busca nem a entrada na mesa`() = runTest {
        val logs = mutableListOf<String>()
        val hostApi = network.api()
        val hostScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job(backgroundScope.coroutineContext[Job]))
        val host = NearbyTransport(hostApi, hostScope, clock = { testScheduler.currentTime }, log = { logs += it })
        val (_, guest) = node()
        host.advertise(advert) // a mesa está no ar
        // O recrutado (aqui o outro aparelho) ainda tem presença no ar e o serviço fica preso 30 s ao trocar o anúncio.
        val (guestApi2, other) = node()
        guestApi2.startAdvertisingDelayMillis = 30_000
        val leaving = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
            other.advertisePresence(com.gtranca.net.PresenceAdvert("kkkkkk", "Bia"))
            other.stopPresence()
        }
        runCurrent()
        // Enquanto o anúncio está preso, a busca e a conexão deste mesmo aparelho andam na hora.
        val t0 = testScheduler.currentTime
        val found = other.discover().first { it.isNotEmpty() }
        (testScheduler.currentTime - t0) shouldBeLessThan 4_000
        found.single().tableId shouldBe advert.tableId
        advanceTimeBy(6_000)
        runCurrent()
        leaving.isCompleted shouldBe true // a chamada presa estourou em 5 s e liberou a trava do anúncio
        guest.holdSearch(false)
    }

    @Test
    fun `§16_15 busca que demora 30 s para ligar estoura em 8 s com falha e a proxima tentativa funciona`() = runTest {
        val logs = mutableListOf<String>()
        val api = network.api()
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job(backgroundScope.coroutineContext[Job]))
        val guest = NearbyTransport(api, scope, clock = { testScheduler.currentTime }, log = { logs += it })
        val (_, host) = node()
        host.advertise(advert)
        api.startDiscoveryDelayMillis = 30_000
        var failure: Throwable? = null
        val first = backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
            try { guest.discover().first() } catch (e: Exception) { failure = e }
        }
        advanceTimeBy(7_999)
        runCurrent()
        failure shouldBe null
        advanceTimeBy(2)
        runCurrent()
        first.isCompleted shouldBe true
        failure.shouldBeInstanceOf<IllegalStateException>()
        logs.any { it.startsWith("api timeout startDiscovery") } shouldBe true
        api.stopDiscovery() // o que ficou pendente no serviço
        api.startDiscoveryDelayMillis = 0
        guest.discover().first { it.isNotEmpty() }.single().tableId shouldBe advert.tableId
        logs.any { it.startsWith("api startDiscovery") } shouldBe true
    }

    @Test
    fun `§16_15 pedido so com BLE preso e cancelado em 6,5 s e o seguinte, por qualquer meio, pode levar 12 s`() = runTest {
        val (_, host) = node()
        val (guestApi, guest) = node()
        host.advertise(advert)
        guestApi.requestConnectionDelayMillis = 12_000
        events(host)
        val found = guest.discover().first { it.isNotEmpty() }
        var connected: EndpointId? = null
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
            runCatching { guest.connect(found.single()) }
            connected = guest.connect(found.single())
        }
        advanceTimeBy(6_600)
        runCurrent()
        guestApi.disconnects.size shouldBe 1 // cancelado no serviço
        guestApi.requestLowPower shouldContainExactly listOf(true, false)
        advanceTimeBy(12_100)
        runCurrent()
        connected shouldBe EndpointId(network.nodes.entries.first { it.value.advertInfo != null }.key)
    }

    @Test
    fun `§16_15 envio preso no Nearby (10 s) estoura em 3 s e nao prende quem chamou`() = runTest {
        val logs = mutableListOf<String>()
        val (_, host) = node()
        val guestApi = network.api()
        val guestScope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job(backgroundScope.coroutineContext[Job]))
        val guest = NearbyTransport(guestApi, guestScope, clock = { testScheduler.currentTime }, log = { logs += it })
        host.advertise(advert)
        val endpoint = guest.connect(guest.discover().first().single())
        runCurrent()
        // O serviço fica preso 10 s ao entregar o payload (troca de meio em andamento, como nas outras chamadas).
        guestApi.sendBytesDelayMillis = 10_000
        var done = false
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
            guest.send(endpoint, byteArrayOf(1))
            done = true
        }
        advanceTimeBy(2_999)
        runCurrent()
        done shouldBe false
        advanceTimeBy(2)
        runCurrent()
        done shouldBe true // estourou em 3 s em vez de ficar pendurado os 10 s do serviço
        logs.any { it.startsWith("api timeout sendBytes") } shouldBe true
    }

    @Test
    fun `§16_2 §16_15 endpoint desconhecido (8011) sai da lista so aquele endpoint, sem insistir, e dispara uma busca extra`() = runTest {
        val (hostApi, host) = node()
        val (guestApi, guest) = node()
        host.advertisePresence(com.gtranca.net.PresenceAdvert("kkkkkk", "Ana", hosting = true))
        val seen = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { guest.discoverPresence().collect { seen += it } }
        runCurrent()
        seen.last().size shouldBe 1
        network.deadEndpoints += hostApi.id
        val starts = guestApi.discoveryStarts
        shouldThrow<Exception> { guest.connectPresence(seen.last().single()) }
        runCurrent()
        seen.last() shouldBe emptyList()
        guestApi.requestConnectionAt.size shouldBe 1 // uma tentativa só
        advanceTimeBy(3_000)
        runCurrent()
        guestApi.discoveryStarts shouldBe starts + 1 // a busca extra, uma vez
    }

    @Test
    fun `§16_15 quem entra na mesa para a presenca sem anunciar saindo, e o primeiro pedido de conexao espera 0,25 s`() = runTest {
        val (hostApi, host) = node()
        val (guestApi, guest) = node()
        guestApi.nowMillis = { testScheduler.currentTime }
        host.advertise(advert)
        guest.advertisePresence(com.gtranca.net.PresenceAdvert("kkkkkk", "Bia"))
        val startsBefore = guestApi.advertiseStarts
        events(host)
        val found = guest.discover().first { it.isNotEmpty() }
        guest.stopPresence(announceLeaving = false)
        guestApi.advertiseStarts shouldBe startsBefore // nada de "saindo"
        guestApi.advertInfo shouldBe null
        val stoppedAt = testScheduler.currentTime
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { guest.connect(found.single()) }
        runCurrent()
        guestApi.requestConnectionAt shouldBe emptyList() // ainda esperando a calma depois da troca de anúncio
        advanceTimeBy(300)
        runCurrent()
        (guestApi.requestConnectionAt.single() - stoppedAt) shouldBeGreaterThanOrEqual 250
        hostApi.advertiseStarts shouldBe 1
    }

    @Test
    fun `§16_15 a mesa nao aproveita a conexao do recrutamento que esta fechando`() = runTest {
        val (_, host) = node()
        val (guestApi, guest) = node()
        host.advertise(advert)
        events(host)
        val found = guest.discover().first { it.isNotEmpty() }
        val old = guest.connect(found.single())
        runCurrent()
        val guestEvents = events(guest)
        var table: EndpointId? = null
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { table = guest.connect(found.single()) }
        advanceTimeBy(600)
        runCurrent()
        table shouldBe null // ainda espera o último envio da conexão antiga
        guest.disconnect(old)
        advanceTimeBy(500)
        runCurrent()
        table shouldBe old // mesmo aparelho, conexão nova
        guestApi.requestLowPower.size shouldBe 2
        guestEvents.filterIsInstance<TransportEvent.Disconnected>().size shouldBe 1
    }

    @Test
    fun `anuncio igual nao reanuncia e anuncio novo para e reanuncia sem derrubar conexoes`() = runTest {
        val (hostApi, host) = node()
        val (_, guest) = node()
        host.advertise(advert)
        host.advertise(advert)
        hostApi.advertiseStarts shouldBe 1
        hostApi.advertiseStops shouldBe 0
        val guestEvents = events(guest)
        val found = guest.discover().first()
        guest.connect(found.single())
        runCurrent()
        host.advertise(advert.copy(listed = false))
        runCurrent()
        hostApi.advertiseStarts shouldBe 2
        hostApi.advertiseStops shouldBe 1
        guestEvents.filterIsInstance<TransportEvent.Disconnected>() shouldBe emptyList()
        guest.discover().first().single().listed shouldBe false
    }

    @Test
    fun `§16_2 presenca e mesa usam o mesmo anuncio e a busca as separa pelo formato`() = runTest {
        val (api, host) = node()
        val (_, other) = node()
        val presence = com.gtranca.net.PresenceAdvert("abc234", "Ana")
        host.advertisePresence(presence)
        other.discoverPresence().first { it.isNotEmpty() } shouldBe listOf(presence)
        // Presença no ar: parar o anúncio de mesa não a derruba.
        host.stopAdvertising()
        api.advertInfo!!.contentEquals(AdvertCodec.encodePresence(presence)) shouldBe true
        api.advertiseStops shouldBe 0
        // A mesa toma o lugar da presença; a busca a vê como mesa, e a presença some.
        host.advertise(advert)
        runCurrent()
        api.advertiseStops shouldBe 1
        other.discover().first().single().tableId shouldBe advert.tableId
        other.discoverPresence().first() shouldBe emptyList()
        // Parar a presença com a mesa no ar não faz nada, e anunciar presença não toma o lugar da mesa (§16.15); parar a mesa sim.
        host.stopPresence()
        api.advertiseStops shouldBe 1
        host.advertisePresence(presence)
        runCurrent()
        api.advertiseStops shouldBe 1
        host.stopAdvertising()
        host.advertisePresence(presence)
        runCurrent()
        api.advertiseStops shouldBe 2
        other.discoverPresence().first { it.isNotEmpty() } shouldBe listOf(presence)
        host.stopPresence()
        // §16.2 antes de parar, o aviso de "saindo" (uma troca de anúncio a mais).
        api.advertiseStops shouldBe 4
        api.advertInfo shouldBe null
    }

    @Test
    fun `busca recem ligada nao emite a lista vazia antes do aquecimento`() = runTest {
        val (_, host) = node()
        val (_, guest) = node()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
            kotlinx.coroutines.delay(1_000)
            host.advertise(advert)
        }
        val start = currentTime
        guest.discover().first().map { it.tableId } shouldContainExactly listOf("abcdefgh")
        (currentTime - start) shouldBeLessThan NearbyTransport.WARM_UP_MILLIS
        // Sem mesa nenhuma: a lista vazia só depois do aquecimento.
        val (_, lonely) = node()
        network.vanish(network.nodes.keys.first())
        val t0 = currentTime
        lonely.discover().first() shouldBe emptyList()
        (currentTime - t0) shouldBeGreaterThanOrEqual NearbyTransport.WARM_UP_MILLIS
    }

    @Test
    fun `uma busca so para varios coletores e ela para depois do ultimo sair`() = runTest {
        val (api, guest) = node()
        val a = backgroundScope.launch(StandardTestDispatcher(testScheduler)) { guest.discover().collect {} }
        val b = backgroundScope.launch(StandardTestDispatcher(testScheduler)) { guest.discover().collect {} }
        runCurrent()
        api.discoveryStarts shouldBe 1
        a.cancel()
        runCurrent()
        b.cancel()
        advanceTimeBy(NearbyTransport.LINGER_MILLIS - 1)
        api.discoveryStops shouldBe 0
        advanceTimeBy(2)
        runCurrent()
        api.discoveryStops shouldBe 1
    }

    @Test
    fun `conexao bytes e desconexao local avisam os dois lados`() = runTest {
        val (_, host) = node()
        val (_, guest) = node()
        val hostEvents = events(host)
        val guestEvents = events(guest)
        host.advertise(advert)
        val endpoint = guest.connect(guest.discover().first().single())
        runCurrent()
        hostEvents.single().shouldBeInstanceOf<TransportEvent.Connected>()
        guestEvents.single() shouldBe TransportEvent.Connected(endpoint)
        guest.send(endpoint, byteArrayOf(1, 2, 3))
        runCurrent()
        (hostEvents.last() as TransportEvent.Received).bytes.toList() shouldBe listOf<Byte>(1, 2, 3)
        guest.disconnect(endpoint)
        runCurrent()
        guestEvents.last() shouldBe TransportEvent.Disconnected(endpoint)
        hostEvents.last().shouldBeInstanceOf<TransportEvent.Disconnected>()
        // Envio a quem caiu é descartado em silêncio (o reenvio é do protocolo).
        guest.send(endpoint, byteArrayOf(9))
    }

    @Test
    fun `mesa fora da busca nao conecta e mensagem acima do limite e recusada`() = runTest {
        val (_, guest) = node()
        shouldThrow<IllegalStateException> { guest.connect(advert) }
        shouldThrow<IllegalArgumentException> { guest.send(EndpointId("x"), ByteArray(1047553)) }
    }

    @Test
    fun `anfitriao caido avisa o convidado e a mesa some da busca`() = runTest {
        val (hostApi, host) = node()
        val (_, guest) = node()
        val guestEvents = events(guest)
        host.advertise(advert)
        val lists = mutableListOf<List<TableAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { guest.discover().collect { lists += it } }
        runCurrent()
        guest.connect(lists.last().single())
        network.vanish(hostApi.id)
        runCurrent()
        guestEvents.last().shouldBeInstanceOf<TransportEvent.Disconnected>()
        lists.last() shouldBe emptyList()
    }

    /** §16.2 a sala funciona de ponta a ponta sobre o transporte Nearby (o mesmo protocolo do transporte em memória). */
    @Test
    fun `convidado entra na sala do anfitriao pelo Nearby`() = runTest {
        val (_, hostTransport) = node()
        val (_, guestTransport) = node()
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val rules = TableRules("Mesa", GameMode.DUPLAS, RuleSet(), 1000, stake = 0, difficulty = "facil")
        // §16.2 plano de lugares: a Bia recrutada no lugar 1 e robôs nos demais.
        var layout = com.gtranca.net.TableLayout.initial(GameMode.DUPLAS).call(1, "kbia", "Bia")!!.accept("kbia")!!
        layout = layout.fillWithRobots(listOf("bolt", "domino", "turbo", "zen"), kotlin.random.Random(1))
        val host = HostSession(hostTransport, newTableId(), rules, "Ana", plan = com.gtranca.net.TablePlan(layout, listOf("bolt", "domino", "turbo", "zen"), 1))
        host.open(scope)
        val guest = GuestSession(guestTransport, "Bia")
        guest.join(scope, host.tableId, inviteKey = "kbia")
        advanceUntilIdle()
        guest.status.value shouldBe GuestStatus.Playing // depois do "Prepare-se!" o jogo começa sozinho
        host.roster.value.map { it.name } shouldContainExactly listOf("Ana", "Bia")
        scope.cancel()
    }

    private val wait = NearbyTransport.PRESENCE_REFRESH_MILLIS

    @Test
    fun `§16_2 §16_15 quem some sem avisar sai da lista depois de duas verificacoes e quem continua nao pisca`() = runTest {
        network.silentStop = true
        val (goneApi, gone) = node()
        val (_, stays) = node()
        val (_, me) = node()
        val bia = com.gtranca.net.PresenceAdvert("kbia", "Bia")
        val caio = com.gtranca.net.PresenceAdvert("kcaio", "Caio")
        gone.advertisePresence(bia)
        stays.advertisePresence(caio)
        val lists = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect { lists += it } }
        runCurrent()
        lists.last().toSet() shouldBe setOf(bia, caio)
        goneApi.stopAdvertising() // sumiu sem aviso (aparelho fora do alcance)
        advanceTimeBy(wait + NearbyTransport.PRESENCE_SWEEP_GRACE_MILLIS + 1)
        runCurrent()
        lists.last().toSet() shouldBe setOf(bia, caio) // uma verificação só não basta
        advanceTimeBy(wait)
        runCurrent()
        lists.last() shouldBe listOf(caio)
        lists.dropWhile { caio !in it }.all { caio in it } shouldBe true
        // Mesas não são varridas (a "mesa sumida" do sucessor, §16.10, depende só do onLost).
        val (_, host) = node()
        host.advertise(advert)
        host.stopAdvertising()
        advanceTimeBy(wait * 4)
        runCurrent()
        me.discover().first().map { it.tableId } shouldBe listOf(advert.tableId)
    }

    @Test
    fun `§16_2 §16_15 desligar o Wi-Fi do jogo anuncia saindo por 2 s e os outros tiram o jogador na hora`() = runTest {
        network.silentStop = true
        val (goneApi, gone) = node()
        val (_, me) = node()
        val bia = com.gtranca.net.PresenceAdvert("kbia", "Bia")
        gone.advertisePresence(bia)
        val lists = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect { lists += it } }
        runCurrent()
        lists.last() shouldBe listOf(bia)
        val stopping = backgroundScope.launch(StandardTestDispatcher(testScheduler)) { gone.stopPresence() }
        runCurrent()
        lists.last() shouldBe emptyList() // na hora
        goneApi.advertInfo!!.first().toInt() shouldBe AdvertCodec.PRESENCE_LEAVING_FORMAT
        advanceTimeBy(NearbyTransport.PRESENCE_LEAVING_MILLIS + 1)
        runCurrent()
        stopping.isCompleted shouldBe true
        goneApi.advertInfo shouldBe null
    }

    @Test
    fun `§16_2 falha ao religar a busca nao abandona a verificacao`() = runTest {
        network.silentStop = true
        val (goneApi, gone) = node()
        val (api, me) = node()
        gone.advertisePresence(com.gtranca.net.PresenceAdvert("kbia", "Bia"))
        val lists = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect { lists += it } }
        runCurrent()
        api.failNextDiscoveryStarts = 2
        goneApi.stopAdvertising()
        advanceTimeBy(wait * 4)
        runCurrent()
        lists.last() shouldBe emptyList()
        (api.discovery != null) shouldBe true // a busca voltou a ficar ligada
        // A busca de mesas também segue viva.
        val (_, host) = node()
        host.advertise(advert)
        runCurrent()
        me.discover().first().map { it.tableId } shouldBe listOf(advert.tableId)
    }

    @Test
    fun `§16_2 reiniciar a busca nao derruba a conexao de espera ja aberta`() = runTest {
        val (_, other) = node()
        val (api, me) = node()
        val bia = com.gtranca.net.PresenceAdvert("kbia", "Bia")
        other.advertisePresence(bia)
        val events = events(me)
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect {} }
        runCurrent()
        me.connectPresence(bia)
        advanceTimeBy(wait * 3)
        runCurrent()
        (api.discoveryStarts > 1) shouldBe true
        events.filterIsInstance<TransportEvent.Disconnected>() shouldBe emptyList()
    }

    @Test
    fun `§16_2 foto do jogador proximo pelo Nearby - conexao curta com a presenca`() = runTest {
        val (_, ana) = node()
        val (_, bia) = node()
        ana.advertisePresence(com.gtranca.net.PresenceAdvert("kana", "Ana"))
        bia.advertisePresence(com.gtranca.net.PresenceAdvert("kbia", "Bia"))
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val anaPhotos = com.gtranca.net.PresencePhotos(ana, "kana", "FOTO")
        val biaPhotos = com.gtranca.net.PresencePhotos(bia, "kbia", null)
        scope.launch { anaPhotos.serve() }
        scope.launch { biaPhotos.serve() }
        scope.launch { anaPhotos.fetchAll(ana.discoverPresence()) }
        scope.launch { biaPhotos.fetchAll(bia.discoverPresence()) }
        advanceTimeBy(400) // a calma de 0,25 s depois de trocar o anúncio, antes do pedido de conexão
        runCurrent()
        biaPhotos.photos.value shouldBe mapOf("kana" to "FOTO")
        anaPhotos.photos.value shouldBe mapOf("kbia" to "")
        scope.cancel()
    }

    private fun presence(key: String, name: String = key, hosting: Boolean = false) = com.gtranca.net.PresenceAdvert(key, name, hosting = hosting)

    @Test
    fun `§16_2 a mesma chave em dois endpoints aparece uma vez so`() = runTest {
        val (_, a1) = node()
        val (_, a2) = node()
        val (_, me) = node()
        a1.advertisePresence(presence("kx", "Xis"))
        a2.advertisePresence(presence("kx", "Xis"))
        runCurrent()
        me.discoverPresence().first { it.isNotEmpty() }.map { it.key } shouldBe listOf("kx")
    }

    @Test
    fun `§16_2 §16_15 quem para e reanuncia dentro da folga nao some da lista dos outros`() = runTest {
        val (hostApi, host) = node()
        val (_, me) = node()
        val bytes = AdvertCodec.encodePresence(presence("kx", "Xis"))
        host.advertisePresence(presence("kx", "Xis"))
        val lists = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect { lists += it } }
        runCurrent()
        lists.last().map { it.key } shouldBe listOf("kx")
        // Parar e voltar a anunciar (como a presença faz a cada mudança), com um intervalo de 2 s.
        hostApi.stopAdvertising()
        advanceTimeBy(2_000)
        hostApi.startAdvertising(bytes, object : ConnectionCallback {
            override fun onInitiated(endpointId: String) {}
            override fun onResult(endpointId: String, success: Boolean) {}
            override fun onDisconnected(endpointId: String) {}
        })
        advanceTimeBy(NearbyTransport.PRESENCE_LOST_GRACE_MILLIS * 2)
        runCurrent()
        lists.drop(1).none { it.isEmpty() } shouldBe true // nunca piscou
        lists.last().map { it.key } shouldBe listOf("kx")
        // Parou de vez: sai depois da folga.
        hostApi.stopAdvertising()
        advanceTimeBy(NearbyTransport.PRESENCE_LOST_GRACE_MILLIS - 1)
        runCurrent()
        lists.last().map { it.key } shouldBe listOf("kx")
        advanceTimeBy(2)
        runCurrent()
        lists.last() shouldBe emptyList()
    }

    @Test
    fun `§16_2 chave fixada pelo recrutamento nao e tirada pela varredura`() = runTest {
        network.silentStop = true
        val (goneApi, gone) = node()
        val (_, me) = node()
        gone.advertisePresence(presence("kx", "Xis"))
        val lists = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect { lists += it } }
        runCurrent()
        me.pinPresence(setOf("kx"))
        goneApi.stopAdvertising() // sumiu sem aviso
        advanceTimeBy(wait * 6)
        runCurrent()
        lists.last().map { it.key } shouldBe listOf("kx") // fixada: fica
        me.pinPresence(emptySet())
        advanceTimeBy(wait * 3)
        runCurrent()
        lists.last() shouldBe emptyList()
    }

    private fun TestScope.recruiter(transport: NearbyTransport, key: String, name: String, scope: CoroutineScope, logs: MutableList<String>): com.gtranca.net.Recruitment {
        val rec = com.gtranca.net.Recruitment(transport, scope, key, name, com.gtranca.net.PresencePhotos(transport, key, null), log = { logs += it }, clock = { testScheduler.currentTime })
        scope.launch { rec.run() }
        return rec
    }

    @Test
    fun `§16_2 o convite chega pela conexao de espera sem reanunciar a presenca e sobrevive ao reinicio da busca`() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job(backgroundScope.coroutineContext[Job]))
        val (hostApi, hostT) = node()
        val (bobApi, bobT) = node()
        val hostLogs = mutableListOf<String>()
        val bobLogs = mutableListOf<String>()
        val ana = recruiter(hostT, "ka", "Ana", scope, hostLogs)
        val bia = recruiter(bobT, "kb", "Bia", scope, bobLogs)
        bia.setFree(true)
        ana.openTable(com.gtranca.net.TableRules("Mesa", com.gtranca.engine.model.GameMode.DUPLAS, com.gtranca.engine.RuleSet.DEFAULT, 1000, 0, "facil"), "Ana")
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        // Bia já está ligada ao anfitrião (espera); o convite não depende do anúncio.
        hostLogs.any { it.startsWith("rec standby") } shouldBe true
        val advertsBefore = hostApi.advertiseStarts
        ana.call(2, com.gtranca.net.PresenceAdvert("kb", "Bia")) shouldBe true
        runCurrent()
        bia.status.value.shouldBeInstanceOf<com.gtranca.net.RecruitStatus.Invited>().hostName shouldBe "Ana"
        hostApi.advertiseStarts shouldBe advertsBefore // nada foi reanunciado para entregar o convite
        hostLogs.any { "invite sent via link" in it } shouldBe true
        // Reinício da busca (a cada 7,5 s no modo ativo) durante o recrutamento: convite e conexão intactos (dentro dos 25 s).
        advanceTimeBy(NearbyTransport.ACTIVE_REFRESH_MILLIS + 2_000)
        runCurrent()
        (bobApi.discoveryStarts > 1) shouldBe true
        bia.status.value.shouldBeInstanceOf<com.gtranca.net.RecruitStatus.Invited>()
        ana.layout.value!!.seatOf("kb") shouldBe 2
        bia.accept() shouldBe true
        runCurrent()
        advanceTimeBy(wait * 3)
        runCurrent()
        bia.status.value.shouldBeInstanceOf<com.gtranca.net.RecruitStatus.Joined>()
        ana.layout.value!!.slots[2] shouldBe com.gtranca.net.Slot.Recruited("kb", "Bia")
        scope.cancel()
    }

    @Test
    fun `§16_2 o recrutador reanunciar a presenca ao chamar outro nao cancela o convite do primeiro`() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job(backgroundScope.coroutineContext[Job]))
        val (_, hostT) = node()
        val (_, bobT) = node()
        val (_, caioT) = node()
        val ana = recruiter(hostT, "ka", "Ana", scope, mutableListOf())
        val bia = recruiter(bobT, "kb", "Bia", scope, mutableListOf())
        val caio = recruiter(caioT, "kc", "Caio", scope, mutableListOf())
        bia.setFree(true)
        caio.setFree(true)
        runCurrent()
        advanceTimeBy(1_000)
        ana.openTable(com.gtranca.net.TableRules("Mesa", com.gtranca.engine.model.GameMode.DUPLAS, com.gtranca.engine.RuleSet.DEFAULT, 1000, 0, "facil"), "Ana")
        runCurrent()
        ana.call(1, com.gtranca.net.PresenceAdvert("kb", "Bia")) shouldBe true
        advanceTimeBy(2_000)
        runCurrent()
        bia.status.value.shouldBeInstanceOf<com.gtranca.net.RecruitStatus.Invited>()
        ana.call(3, com.gtranca.net.PresenceAdvert("kc", "Caio")) shouldBe true
        advanceTimeBy(NearbyTransport.PRESENCE_LOST_GRACE_MILLIS * 2)
        runCurrent()
        bia.status.value.shouldBeInstanceOf<com.gtranca.net.RecruitStatus.Invited>() // não piscou
        caio.status.value.shouldBeInstanceOf<com.gtranca.net.RecruitStatus.Invited>()
        scope.cancel()
    }

    @Test
    fun `§16_2 §16_15 modo ativo - a busca recomeca a cada 7,5 s e quem some sem avisar sai em ate cerca de 16 s`() = runTest {
        network.silentStop = true
        val (goneApi, gone) = node()
        val (api, me) = node()
        val bia = com.gtranca.net.PresenceAdvert("kbia", "Bia")
        gone.advertisePresence(bia)
        val lists = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect { lists += it } }
        runCurrent()
        me.setActiveMode(true)
        runCurrent()
        lists.last() shouldBe listOf(bia)
        goneApi.stopAdvertising() // sumiu sem avisar
        advanceTimeBy(16_000)
        runCurrent()
        lists.last() shouldBe emptyList() // queda silenciosa no modo ativo: até ~16 s
        (api.discoveryStarts >= 3) shouldBe true
        // Fora das telas (modo econômico) o ritmo é de 15 s.
        me.setActiveMode(false)
        runCurrent()
        val starts = api.discoveryStarts
        advanceTimeBy(10_000)
        runCurrent()
        (api.discoveryStarts - starts) shouldBe 0
    }

    private fun TestScope.startsIn(api: FakeNearbyApi, millis: Long, every: Long = 500, onTick: () -> Unit = {}): List<Int> {
        val seen = mutableListOf(api.discoveryStarts)
        var t = 0L
        while (t < millis) {
            advanceTimeBy(every)
            onTick()
            runCurrent()
            seen += api.discoveryStarts
            t += every
        }
        return seen
    }

    @Test
    fun `§16_15 orcamento de buscas - em 30 s de modo ativo com rajadas repetidas nunca ha mais de 4 recomecos nem em menos de 2,5 s`() = runTest {
        val (api, me) = node()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect {} }
        runCurrent()
        me.setActiveMode(true)
        runCurrent()
        val seen = startsIn(api, 60_000, every = 500) { me.burst() } // o usuário toca atualizar o tempo todo
        // Janela móvel de 30 s: nunca mais que 4 inícios (o inicial conta).
        for (i in 0 until seen.size - 60) (seen[i + 60] - seen[i]) shouldBeLessThanOrEqual 4
        // Nunca dois inícios em menos de 2,5 s (5 amostras de 0,5 s).
        for (i in 0 until seen.size - 5) (seen[i + 4] - seen[i]) shouldBeLessThanOrEqual 1
    }

    @Test
    fun `§16_2 §16_15 rajada - ate 2 recomecos rapidos e toques repetidos sao ignorados`() = runTest {
        val (api, me) = node()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect {} }
        runCurrent()
        me.setActiveMode(true)
        runCurrent()
        advanceTimeBy(NearbyTransport.MIN_RESTART_GAP_MILLIS)
        val s0 = api.discoveryStarts
        me.burst()
        me.burst() // ignorado: já há rajada
        advanceTimeBy(5_100)
        runCurrent()
        (api.discoveryStarts - s0) shouldBe 2
    }

    @Test
    fun `§16_2 rajada fora do modo ativo nao faz nada`() = runTest {
        val (api, me) = node()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect {} }
        runCurrent()
        val s0 = api.discoveryStarts
        me.burst()
        advanceTimeBy(5_000)
        runCurrent()
        (api.discoveryStarts - s0) shouldBe 0
    }

    @Test
    fun `§16_15 recomeco suprimido pelo orcamento ou que falhou nunca remove quem esta no ar`() = runTest {
        val (api, me) = node()
        val (_, other) = node()
        val bia = com.gtranca.net.PresenceAdvert("kbia", "Bia")
        other.advertisePresence(bia)
        val lists = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect { lists += it } }
        runCurrent()
        me.setActiveMode(true)
        runCurrent()
        api.failNextDiscoveryStarts = 3 // o rádio recusa os próximos recomeços
        startsIn(api, 90_000, every = 1_000) { me.burst() }
        lists.drop(1).none { it.isEmpty() } shouldBe true // a lista nunca esvaziou
        lists.last() shouldBe listOf(bia)
    }

    @Test
    fun `§16_2 §16_15 pedido a um anuncio ja substituido e largado na hora e o jogador e achado no endpoint novo`() = runTest {
        val (hostApi, host) = node()
        val (guestApi, guest) = node()
        val ana = com.gtranca.net.PresenceAdvert("kkkkkk", "Ana", hosting = true)
        network.silentStop = true
        host.advertisePresence(ana)
        val seen = mutableListOf<List<com.gtranca.net.PresenceAdvert>>()
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { guest.discoverPresence().collect { seen += it } }
        runCurrent()
        guestApi.requestConnectionDelayMillis = 15_000 // o serviço insiste num anúncio que vai morrer
        var failedAt = -1L
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) {
            runCatching { guest.connectPresence(ana) }.onFailure { failedAt = testScheduler.currentTime }
        }
        advanceTimeBy(1_000)
        runCurrent()
        // O mesmo jogador reaparece com outro endpoint (reanunciou).
        val (_, again) = node()
        hostApi.advertInfo = null
        again.advertisePresence(ana)
        runCurrent()
        failedAt shouldBe 1_000L
        guestApi.requestConnectionDelayMillis = 0
        guest.connectPresence(ana).value shouldBe "n3"
    }

    @Test
    fun `§16_15 pedido de conexao preso adia o recomeco da busca por no maximo 8 s`() = runTest {
        val (_, host) = node()
        val (guestApi, guest) = node()
        val ana = com.gtranca.net.PresenceAdvert("kkkkkk", "Ana", hosting = true)
        host.advertisePresence(ana)
        guest.setActiveMode(true)
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { guest.discoverPresence().collect { } }
        runCurrent()
        advanceTimeBy(6_000)
        guestApi.failLowPower = true
        runCatching { guest.connectPresence(ana) } // a próxima usa qualquer meio, com o prazo longo
        guestApi.requestConnectionDelayMillis = 19_000
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { runCatching { guest.connectPresence(ana) } }
        advanceTimeBy(7_000)
        guestApi.discoveryStarts shouldBe 1 // adiado
        advanceTimeBy(3_000)
        (guestApi.discoveryStarts > 1) shouldBe true // o pedido segue preso, mas a busca já recomeçou
    }

    @Test
    fun `§16_15 anuncio que falhou e tentado de novo sozinho, com o conteudo mais recente`() = runTest {
        val (api, me) = node()
        api.failNextAdvertisingStarts = 2
        me.advertisePresence(com.gtranca.net.PresenceAdvert("kbia", "Bia"))
        api.advertInfo shouldBe null
        me.advertisePresence(com.gtranca.net.PresenceAdvert("kbia", "Bia", free = true)) // também falha; a tentativa anterior é descartada
        advanceTimeBy(1_100)
        runCurrent()
        AdvertCodec.decodePresence(api.advertInfo!!)?.free shouldBe true
        advanceTimeBy(30_000)
        runCurrent()
        api.advertiseStarts shouldBe 1
    }

    @Test
    fun `§16_15 parar a presenca cancela a nova tentativa do anuncio que falhou`() = runTest {
        val (api, me) = node()
        api.failNextAdvertisingStarts = 1
        me.advertisePresence(com.gtranca.net.PresenceAdvert("kbia", "Bia"))
        me.stopPresence()
        advanceTimeBy(30_000)
        runCurrent()
        api.advertInfo shouldBe null
        api.advertiseStarts shouldBe 0
    }

    @Test
    fun `§16_15 depois de uma falha so com BLE a conexao seguinte usa qualquer meio`() = runTest {
        val (_, host) = node()
        val (api, me) = node()
        val bia = com.gtranca.net.PresenceAdvert("kbia", "Bia")
        host.advertisePresence(bia)
        backgroundScope.launch(StandardTestDispatcher(testScheduler)) { me.discoverPresence().collect { } }
        runCurrent()
        api.failLowPower = true
        shouldThrow<IllegalStateException> { me.connectPresence(bia) }
        val endpoint = me.connectPresence(bia)
        api.requestLowPower shouldContainExactly listOf(true, false)
        // Conectou: a conta zera. Recusa logo depois de a conexão terminar é a antiga ainda aberta: continua no BLE.
        me.disconnect(endpoint)
        repeat(2) { shouldThrow<IllegalStateException> { me.connectPresence(bia) } }
        api.requestLowPower.takeLast(2) shouldContainExactly listOf(true, true)
        // Passados os 12 s, a falha volta a contar.
        advanceTimeBy(12_100)
        shouldThrow<IllegalStateException> { me.connectPresence(bia) }
        me.connectPresence(bia)
        api.requestLowPower.takeLast(2) shouldContainExactly listOf(true, false)
    }

    @Test
    fun `§16_2 §16_15 servico do Google lento ao ligar - o recrutamento se recupera sozinho e os dois se conectam`() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job(backgroundScope.coroutineContext[Job]))
        val clock = { testScheduler.currentTime }
        val (slowApi, slow) = node()
        val (_, other) = node()
        slowApi.startDiscoveryDelayMillis = 30_000
        slowApi.startAdvertisingDelayMillis = 30_000
        val a = com.gtranca.net.Recruitment(slow, scope, "ka", "Ana", null, clock = clock)
        val b = com.gtranca.net.Recruitment(other, scope, "kb", "Bia", null, clock = clock)
        listOf(a, b).forEach { r -> scope.launch { r.run() }; scope.launch { r.setFree(true) } }
        advanceTimeBy(20_000) // a busca (8 s) e o anúncio (5 s) já estouraram o prazo
        runCurrent()
        b.free.value.map { it.key } shouldBe emptyList()
        slowApi.startDiscoveryDelayMillis = 0
        slowApi.startAdvertisingDelayMillis = 0
        advanceTimeBy(30_000)
        runCurrent()
        a.free.value.map { it.key } shouldBe listOf("kb")
        b.free.value.map { it.key } shouldBe listOf("ka")
        a.connected.value.isNotEmpty() shouldBe true
        scope.cancel()
    }
}
