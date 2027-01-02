package com.gtranca.ui.online

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.gtranca.BuildConfig
import com.gtranca.R
import com.gtranca.data.GameData
import com.gtranca.game.PlayerProfile
import com.gtranca.push.FirebasePush
import com.gtranca.online.client.OnlineClient
import com.gtranca.online.client.OnlineEndpoint
import com.gtranca.ui.ProfileRoute
import com.gtranca.ui.profile.ProfileOnline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Rotas do jogo online (docs/telas.md 3.21 e 3.23; sem criar mesa nem entrar por id nesta fase, §18.2). */
@Serializable
object OnlineHomeRoute

@Serializable
data class OnlineRoomRoute(
    val tableId: String,
    /** Amigo a convidar assim que a sala abrir (3.21f). */
    val inviteId: String? = null,
)

/** A partida online da mesa (etapa B, §18.3). */
@Serializable
data class OnlineGameRoute(val tableId: String)

/** §18.1 *Conta online* (docs/telas.md 3.22), aberta de [OnlineHomeRoute] enquanto a conta ainda é convidado. */
@Serializable
data class OnlineAccountRoute(
    /** Abre já em **Excluir minha conta**. */
    val delete: Boolean = false,
)

/** §18.9 fase 4 *Amigos* (docs/telas-app.md 3.21a), aberta de [OnlineHomeRoute]; só conta por e-mail. */
@Serializable
object OnlineFriendsRoute

/** §18.11 *Página do amigo* (docs/telas-app.md 3.21f), aberta de [OnlineFriendsRoute]; só conta. */
@Serializable
data class OnlineFriendRoute(val friendId: String)

/** Fase 5 *Ranking entre amigos* (docs/telas-app.md 3.21b, `docs/plano-xp.md`), aberta de [OnlineFriendsRoute]; só conta por e-mail. */
@Serializable
object OnlineRankingRoute

/** §18.10 *Meus jogos online* (docs/telas-app.md 3.21e), aberta de [OnlineHomeRoute]; só conta. */
@Serializable
object OnlineHistoryRoute

/** §18.12 *Missões* (docs/telas-app.md 3.21g), aberta de [OnlineHomeRoute]; só conta. */
@Serializable
object OnlineMissionsRoute

/** §18.2 (09/12/2026) *Criar mesa* (docs/telas-app.md 3.21d), aberta de [OnlineHomeRoute]. */
@Serializable
data class OnlineCreateTableRoute(val inviteId: String? = null)

/** Chave, na entrada de [OnlineHomeRoute], do aviso de volta de uma sala (um [OnlineRoomEnd]). */
private const val ONLINE_NOTICE = "online-notice"

/**
 * Cliente do servidor informado no Perfil (§18.1). Texto puro (`http`/`ws`) só no build de teste (debug); o release usa
 * sempre TLS. Um cliente por endereço; trocar o endereço fecha o anterior.
 */
internal object OnlineServices {
    private var cached: OnlineClient? = null

    /** A sessão online é uma só, para todas as telas (§18.1, docs/telas-app.md 3.21 "Fim da sessão"). */
    val session = OnlineSession()

    @Synchronized
    fun client(server: String): OnlineClient? {
        // Sempre HTTPS/WSS (20/12/2026): o servidor é fixo e público ([com.gtranca.data.OnlineDefaults.SERVER]), também
        // no debug; antes o debug falava HTTP puro, o que fazia o release (só HTTPS) falhar sem ninguém notar no teste.
        val endpoint = OnlineEndpoint.parse(server, cleartext = false) ?: return null
        cached?.takeIf { it.endpoint == endpoint }?.let { return it }
        cached?.shutdown()
        // §18.2: a chave do aplicativo (local.properties, fora do git) assina cada pedido.
        val appKey = BuildConfig.ONLINE_APP_KEY.takeIf { it.isNotBlank() }
        return OnlineClient(endpoint, OnlineClient.newHttpClient(), appKey = appKey).also { cached = it }
    }
}

/** Conta e endereço para o servidor atual do Perfil. */
internal class OnlineEnv(val account: OnlineAccount, val endpoint: OnlineEndpoint, val client: OnlineClient)

// internal (não private): reaproveitado também por OnlineInviteBanner.kt (outro arquivo do mesmo módulo, docs/telas-app.md 3.21c).
internal fun accountFor(data: GameData, defaultName: String, server: String): OnlineEnv? {
    val client = OnlineServices.client(server) ?: return null
    val account = OnlineAccount(client, data.settings, OnlineServices.session, FirebasePush) {
        PlayerProfile.decode(data.settings.settings.first().profileId).name.trim().ifBlank { defaultName }
    }
    return OnlineEnv(account, client.endpoint, client)
}

/** Mandar ao servidor o que o Perfil acabou de gravar não depende de a tela seguir aberta. */
private val profileScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** §18.1 a conta online vista pelo Perfil (docs/telas-app.md 3.6). O servidor é fixo ([com.gtranca.data.OnlineDefaults]). */
internal fun profileOnline(data: GameData, context: Context): ProfileOnline? {
    val env = accountFor(data, context.getString(R.string.online_default_name), com.gtranca.data.OnlineDefaults.SERVER) ?: return null
    return ProfileOnline(data.settings, env.client, env.client, env.account, profileScope) { myPhoto(data, context) }
}

/** A foto do Perfil reduzida para enviar (§18.2); `null` = sem foto. */
private suspend fun myPhoto(data: GameData, context: Context): String? {
    val profile = PlayerProfile.decode(data.settings.settings.catch { emit(com.gtranca.data.Settings()) }.first().profileId)
    return withContext(Dispatchers.Default) { com.gtranca.multiplayer.SharedPhoto.encode(context, profile) }
}

/** Lê o servidor do Perfil uma vez; `null` enquanto carrega e `Unit`-vazio se o online está desligado.
 * `internal` (não `private`): o Inventário (docs/telas-app.md 3.18, [com.gtranca.ui.inventory.InventoryScreen])
 * também usa, de fora deste pacote, para saber se o grupo online do armário deve aparecer. */
@Composable
internal fun rememberOnlineEnv(data: GameData): Result<OnlineEnv?>? {
    val defaultName = LocalContext.current.getString(R.string.online_default_name)
    val env by produceState<Result<OnlineEnv?>?>(null, data) {
        val server = data.settings.settings.catch { emit(com.gtranca.data.Settings()) }.first().onlineServer
        value = Result.success(server.takeIf { it.isNotBlank() }?.let { accountFor(data, defaultName, it) })
    }
    return env
}

/** Registra as telas online no NavHost do app (um único ponto de contato com [com.gtranca.ui.AppNavHost]). */
/** O próprio jogador (nome e foto do Perfil) para o lugar dele nas mesas online. */
@Composable
private fun rememberSelf(data: GameData): com.gtranca.game.Persona {
    val context = LocalContext.current
    val photo = remember { com.gtranca.ui.profile.ProfilePhoto.savedPath(context) }
    val profileId by data.settings.settings.collectAsStateWithLifecycle(initialValue = com.gtranca.data.Settings())
    return PlayerProfile.decode(profileId.profileId).persona(PlayerProfile.DEFAULT_NAME, photo)
}

/** §18.13 avisos no celular, para 3.21 e Minha conta; `null` enquanto o servidor do Perfil não foi lido. */
@Composable
private fun rememberNotices(data: GameData): OnlineNoticesViewModel? {
    val online = rememberOnlineEnv(data)?.getOrNull() ?: return null
    return viewModel { OnlineNoticesViewModel(online.account, data.settings, FirebasePush) }
}

private const val INVITED = "invited"

fun NavGraphBuilder.onlineGraph(navController: NavHostController, data: GameData) {
    composable<OnlineHomeRoute> { entry ->
        TermsGate(data.settings, onDecline = { navController.popBackStack() }) {
            val defaultName = LocalContext.current.getString(R.string.online_default_name)
            val notice by entry.savedStateHandle.getStateFlow<String?>(ONLINE_NOTICE, null).collectAsStateWithLifecycle()
            val context = LocalContext.current.applicationContext
            val vm = viewModel {
                OnlineHomeViewModel(
                    data.settings,
                    myPhoto = { myPhoto(data, context) },
                    accountFor = { server -> accountFor(data, defaultName, server)?.account },
                    // §18.5: a mesma conexão (OnlineClient) também fala com o economy-service.
                    economyFor = { server -> accountFor(data, defaultName, server)?.client },
                )
            }
            // Voltando do Perfil (servidor trocado) ou de uma sala: lê de novo.
            LaunchedEffect(Unit) { vm.refresh() }
            OnlineHomeScreen(
                vm,
                self = rememberSelf(data),
                onJoined = { id ->
                    entry.savedStateHandle[ONLINE_NOTICE] = null
                    navController.navigate(OnlineRoomRoute(id)) { launchSingleTop = true }
                },
                onProfile = { navController.navigate(ProfileRoute) { launchSingleTop = true } },
                onBack = { navController.popBackStack() },
                onLogin = { navController.navigate(OnlineAccountRoute()) { launchSingleTop = true } },
                onDeleteAccount = { navController.navigate(OnlineAccountRoute(delete = true)) { launchSingleTop = true } },
                onFriends = { navController.navigate(OnlineFriendsRoute) { launchSingleTop = true } },
                onHistory = { navController.navigate(OnlineHistoryRoute) { launchSingleTop = true } },
                onMissions = { navController.navigate(OnlineMissionsRoute) { launchSingleTop = true } },
                onCreateTable = { navController.navigate(OnlineCreateTableRoute()) { launchSingleTop = true } },
                notice = notice?.let { name -> OnlineRoomEnd.entries.firstOrNull { it.name == name } },
                notices = { rememberNotices(data)?.let { NoticesInvite(it) } },
            )
        }
    }
    composable<OnlineCreateTableRoute> { entry ->
        TermsGate(data.settings, onDecline = { navController.popBackStack() }) {
            val env = rememberOnlineEnv(data)
            env?.getOrNull()?.let { online ->
                val vm = viewModel { OnlineCreateTableViewModel(online.account, data.settings) }
                // Voltando do editor de regras (09/12/2026): relê "Minhas regras" e escolhe "Personalizada", igual a 3.2.
                val saved by entry.savedStateHandle.getStateFlow(com.gtranca.ui.CUSTOM_RULES_SAVED, false).collectAsStateWithLifecycle()
                LaunchedEffect(saved) {
                    if (saved) {
                        entry.savedStateHandle[com.gtranca.ui.CUSTOM_RULES_SAVED] = false
                        vm.reloadCustomRules(select = true)
                    }
                }
                OnlineCreateTableScreen(
                    vm,
                    onCreated = { id -> navController.navigate(OnlineRoomRoute(id, entry.toRoute<OnlineCreateTableRoute>().inviteId)) { launchSingleTop = true } },
                    onCustomize = { navController.navigate(com.gtranca.ui.RulesEditorRoute(fromCreate = true)) { launchSingleTop = true } },
                    onBack = { navController.popBackStack() },
                )
            } ?: env?.let { LaunchedEffect(Unit) { navController.popBackStack() } }
        }
    }
    composable<OnlineFriendsRoute> {
        TermsGate(data.settings, onDecline = { navController.popBackStack() }) {
            val env = rememberOnlineEnv(data)
            env?.getOrNull()?.let { online ->
                val vm = viewModel { OnlineFriendsViewModel(online.account) }
                val link by FriendLink.pending.collectAsStateWithLifecycle()
                LaunchedEffect(link) { FriendLink.take()?.let(vm::onLink) }
                OnlineFriendsScreen(
                    vm,
                    onBack = { navController.popBackStack() },
                    onJoined = { id -> navController.navigate(OnlineRoomRoute(id)) { launchSingleTop = true } },
                    onRanking = { navController.navigate(OnlineRankingRoute) { launchSingleTop = true } },
                    onFriend = { id -> navController.navigate(OnlineFriendRoute(id)) { launchSingleTop = true } },
                )
            } ?: env?.let { LaunchedEffect(Unit) { navController.popBackStack() } }
        }
    }
    composable<OnlineFriendRoute> { entry ->
        TermsGate(data.settings, onDecline = { navController.popBackStack() }) {
            val friendId = entry.toRoute<OnlineFriendRoute>().friendId
            val env = rememberOnlineEnv(data)
            env?.getOrNull()?.let { online ->
                val vm = viewModel { OnlineFriendViewModel(online.account, friendId) }
                OnlineFriendScreen(
                    vm,
                    onBack = { navController.popBackStack() },
                    onInvite = { navController.navigate(OnlineCreateTableRoute(friendId)) { launchSingleTop = true } },
                )
            } ?: env?.let { LaunchedEffect(Unit) { navController.popBackStack() } }
        }
    }
    composable<OnlineRankingRoute> {
        TermsGate(data.settings, onDecline = { navController.popBackStack() }) {
            val env = rememberOnlineEnv(data)
            env?.getOrNull()?.let { online ->
                val vm = viewModel { OnlineRankingViewModel(online.account) }
                OnlineRankingScreen(vm, onBack = { navController.popBackStack() })
            } ?: env?.let { LaunchedEffect(Unit) { navController.popBackStack() } }
        }
    }
    composable<OnlineHistoryRoute> {
        TermsGate(data.settings, onDecline = { navController.popBackStack() }) {
            val env = rememberOnlineEnv(data)
            env?.getOrNull()?.let { online ->
                val vm = viewModel { OnlineHistoryViewModel(online.account) }
                OnlineHistoryScreen(vm, onBack = { navController.popBackStack() })
            } ?: env?.let { LaunchedEffect(Unit) { navController.popBackStack() } }
        }
    }
    composable<OnlineMissionsRoute> {
        TermsGate(data.settings, onDecline = { navController.popBackStack() }) {
            val env = rememberOnlineEnv(data)
            env?.getOrNull()?.let { online ->
                val vm = viewModel { OnlineMissionsViewModel(online.account) }
                OnlineMissionsScreen(vm, onBack = { navController.popBackStack() })
            } ?: env?.let { LaunchedEffect(Unit) { navController.popBackStack() } }
        }
    }
    composable<OnlineAccountRoute> { entry ->
        TermsGate(data.settings, onDecline = { navController.popBackStack() }, accountPasses = true) {
            val delete = entry.toRoute<OnlineAccountRoute>().delete
            val env = rememberOnlineEnv(data)
            env?.getOrNull()?.let { online ->
                val vm = viewModel { OnlineAccountViewModel(online.account, online.client, startDeleting = delete) }
                OnlineAccountScreen(vm, onDone = { navController.popBackStack() }, onBack = { navController.popBackStack() }) {
                    rememberNotices(data)?.let { NoticesSection(it) }
                }
            } ?: env?.let { LaunchedEffect(Unit) { navController.popBackStack() } }
        }
    }
    composable<OnlineRoomRoute> { entry ->
        TermsGate(data.settings, onDecline = { navController.popBackStack() }) {
            val route = entry.toRoute<OnlineRoomRoute>()
            val env = rememberOnlineEnv(data)
            env?.getOrNull()?.let { online ->
                val vm = viewModel {
                    // Uma vez só: se o Android fechar o app e reabrir a sala, não convida de novo.
                    val invite = route.inviteId.takeIf { entry.savedStateHandle.get<Boolean>(INVITED) == null }
                    entry.savedStateHandle[INVITED] = true
                    OnlineRoomViewModel(online.account, route.tableId, inviteOnOpen = invite)
                }
                val state by vm.uiState.collectAsStateWithLifecycle()
                val leaveRoom = {
                    // Voltar sai da mesa (o anfitrião também: o cargo passa ao próximo, §18.2); assim ninguém fica esquecido nela.
                    when {
                        // Jogo iniciado, ou sem rede (sair não chegaria ao servidor): volta direto; a sala esvazia sozinha.
                        state.started || state.connectionLost || state.problem == OnlineProblem.NETWORK || state.problem == OnlineProblem.MAINTENANCE ->
                            navController.popBackStack(OnlineHomeRoute, inclusive = false)
                        else -> vm.onLeave()
                    }
                    Unit
                }
                BackHandler(enabled = state.ended == null, onBack = leaveRoom)
                OnlineRoomScreen(
                    vm,
                    self = rememberSelf(data),
                    onEnded = { end ->
                        runCatching { navController.getBackStackEntry<OnlineHomeRoute>() }.getOrNull()
                            ?.savedStateHandle?.set(ONLINE_NOTICE, end.name)
                        if (!navController.popBackStack(OnlineHomeRoute, inclusive = false)) {
                            navController.navigate(OnlineHomeRoute) { popUpTo(OnlineRoomRoute(route.tableId)) { inclusive = true } }
                        }
                    },
                    onBack = { navController.popBackStack(OnlineHomeRoute, inclusive = false) },
                    // §18.3 o anfitrião iniciou: todos vão à mesa de jogo.
                    onStarted = {
                        navController.navigate(OnlineGameRoute(route.tableId)) { popUpTo(OnlineRoomRoute(route.tableId)) { inclusive = true } }
                    },
                )
            } ?: env?.let { LaunchedEffect(Unit) { navController.popBackStack() } }
        }
    }
    composable<OnlineGameRoute> { entry ->
        val route = entry.toRoute<OnlineGameRoute>()
        val env = rememberOnlineEnv(data)
        val leave: () -> Unit = {
            if (!navController.popBackStack(OnlineHomeRoute, inclusive = false)) {
                navController.navigate(OnlineHomeRoute) { popUpTo(OnlineGameRoute(route.tableId)) { inclusive = true } }
            }
        }
        env?.getOrNull()?.let { online ->
            OnlineGameDestination(data, online.client, online.account, route.tableId, navController, entry, onExit = { leave() })
        } ?: env?.let { LaunchedEffect(Unit) { leave() } }
    }
}
