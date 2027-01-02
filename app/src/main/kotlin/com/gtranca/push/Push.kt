package com.gtranca.push

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.gtranca.BuildConfig
import com.gtranca.MainActivity
import com.gtranca.R
import com.gtranca.data.Settings
import com.gtranca.game.appData
import com.gtranca.online.contracts.NoticeFields
import com.gtranca.online.contracts.NoticeTypes
import com.gtranca.ui.online.NoticeLink
import com.gtranca.ui.online.accountFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** O código deste aparelho no serviço de avisos (§18.13). Nenhuma função lança: sem rede ou sem Play Services, `null`. */
interface PushDevice {
    /** O app foi gerado com o Firebase configurado. */
    val available: Boolean

    /** O código do aparelho, criado agora se preciso: só chame depois de o jogador ativar os avisos. */
    suspend fun token(): String?

    /** Invalida o código: o que o servidor ainda mandar para ele não chega. */
    suspend fun forget()
}

/** Sem avisos (testes e app gerado sem o Firebase). */
object NoPush : PushDevice {
    override val available = false
    override suspend fun token(): String? = null
    override suspend fun forget() = Unit
}

object FirebasePush : PushDevice {
    override val available = BuildConfig.FIREBASE_APP.isNotEmpty()

    fun init(context: Context) {
        if (!available) return
        FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder().setProjectId(BuildConfig.FIREBASE_PROJECT).setGcmSenderId(BuildConfig.FIREBASE_SENDER)
                .setApplicationId(BuildConfig.FIREBASE_APP).setApiKey(BuildConfig.FIREBASE_KEY).build(),
        )
    }

    override suspend fun token(): String? = ask { it.token }
    override suspend fun forget() {
        ask { it.deleteToken() }
    }

    private suspend fun <T> ask(request: (FirebaseMessaging) -> Task<T>): T? {
        if (!available) return null
        return try {
            withTimeoutOrNull(TIMEOUT_MS) {
                suspendCancellableCoroutine { c -> request(FirebaseMessaging.getInstance()).addOnCompleteListener { c.resume(if (it.isSuccessful) it.result else null) } }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private const val TIMEOUT_MS = 10_000L
}

/** O Firebase entrega mensagens com o app fechado: precisa estar pronto antes de qualquer tela. */
class TrancaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FirebasePush.init(this)
        registerActivityLifecycleCallbacks(AppInFront)
    }
}

/** O app está na frente? Se estiver, as próprias telas mostram convites e pedidos (§18.13). */
internal object AppInFront : Application.ActivityLifecycleCallbacks {
    @Volatile
    private var started = 0
    val now: Boolean get() = started > 0

    override fun onActivityStarted(activity: Activity) {
        started++
    }

    override fun onActivityStopped(activity: Activity) {
        started--
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

/** Um aviso pronto para mostrar. */
internal data class Notice(val type: String, val name: String = "", val coins: Long = 0)

/** O que fazer com a mensagem recebida (§18.13); `null` = nada: desligado, de outra conta, com o app aberto ou de um tipo novo. */
internal fun noticeOf(data: Map<String, String>, settings: Settings, appInFront: Boolean): Notice? {
    val me = settings.onlineGuest?.id ?: return null
    if (appInFront || settings.onlineNotices != true || data[NoticeFields.ACCOUNT] != me) return null
    // O nome vem de outro jogador: uma linha, com tamanho de nome.
    val name = data[NoticeFields.NAME].orEmpty().filterNot { it.isISOControl() }.trim().take(MAX_NAME)
    return when (val type = data[NoticeFields.TYPE]) {
        NoticeTypes.TABLE_INVITE, NoticeTypes.FRIEND_REQUEST -> name.takeIf { it.isNotEmpty() }?.let { Notice(type, it) }
        NoticeTypes.DAILY_REMINDER -> Notice(type, coins = data[NoticeFields.COINS]?.toLongOrNull() ?: 0)
        else -> null
    }
}

private const val MAX_NAME = 40

class PushService : FirebaseMessagingService() {
    private val data by lazy { appData(this) }

    // As duas funções rodam numa thread do Firebase, que espera o fim delas para deixar o app dormir de novo.
    override fun onMessageReceived(message: RemoteMessage) {
        val settings = runBlocking { withTimeoutOrNull(5_000) { data.settings.settings.first() } } ?: return
        noticeOf(message.data, settings, AppInFront.now)?.let { NoticeBoard.show(this, it) }
    }

    /** O Google trocou o código do aparelho: o servidor precisa do novo. Se falhar, vai ao abrir Jogar online. */
    override fun onNewToken(token: String) {
        runBlocking {
            withTimeoutOrNull(8_000) {
                val settings = data.settings.settings.first()
                if (settings.onlineNotices != true) return@withTimeoutOrNull
                val online = accountFor(data, getString(R.string.online_default_name), settings.onlineServer) ?: return@withTimeoutOrNull
                try {
                    if (online.account.hasOpenAccount()) online.account.call { api, me -> api.registerDevice(me.token, token) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Sem rede ou sessão terminada.
                }
            }
        }
    }
}

internal object NoticeBoard {
    private const val FRIENDS = "amigos"
    private const val REMINDER = "lembrete"

    /** Validade do convite (§18.13): depois dela, o aviso some sozinho. */
    private const val INVITE_MS = 10 * 60_000L

    fun show(context: Context, notice: Notice) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        val reminder = notice.type == NoticeTypes.DAILY_REMINDER
        manager.createNotificationChannel(
            if (reminder) NotificationChannel(REMINDER, context.getString(R.string.notices_channel_reminder), NotificationManager.IMPORTANCE_DEFAULT)
            else NotificationChannel(FRIENDS, context.getString(R.string.notices_channel_friends), NotificationManager.IMPORTANCE_HIGH),
        )
        val (title, text) = when (notice.type) {
            NoticeTypes.TABLE_INVITE -> context.getString(R.string.notice_invite_title, notice.name) to context.getString(R.string.notice_invite_text)
            NoticeTypes.FRIEND_REQUEST -> context.getString(R.string.notice_request_title, notice.name) to context.getString(R.string.notice_request_text)
            else -> context.getString(R.string.notice_reminder_title) to
                if (notice.coins > 0) context.getString(R.string.notice_reminder_text, notice.coins) else context.getString(R.string.notice_reminder_plain)
        }
        val open = PendingIntent.getActivity(
            context, notice.type.hashCode(),
            Intent(context, MainActivity::class.java).putExtra(NoticeLink.EXTRA, notice.type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val built = NotificationCompat.Builder(context, if (reminder) REMINDER else FRIENDS)
            .setSmallIcon(R.drawable.ic_notice)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .apply { if (notice.type == NoticeTypes.TABLE_INVITE) setTimeoutAfter(INVITE_MS) }
            .build()
        try {
            // Um de cada tipo por pessoa; o lembrete novo troca o de ontem.
            manager.notify(notice.type + notice.name, 1, built)
        } catch (_: SecurityException) {
            // A permissão foi retirada neste instante.
        }
    }
}
