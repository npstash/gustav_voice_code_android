package io.github.npstash.gustaw.voicecode

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction

private const val CHANNEL_ID: String = "connection"
private const val NOTIFICATION_ID: Int = 1
private const val ACTION_SHOW: String = "io.github.npstash.gustaw.voicecode.SHOW"
private const val ACTION_END: String = "io.github.npstash.gustaw.voicecode.END"
private const val ACTION_DISCONNECT: String = "io.github.npstash.gustaw.voicecode.DISCONNECT"
private const val EXTRA_STATE: String = "state"

private fun stateText(context: Context, state: ConnectionState): String = context.getString(
    when (state) {
        ConnectionState.Connecting -> R.string.state_connecting
        ConnectionState.Connected -> R.string.state_connected
        ConnectionState.Reconnecting -> R.string.state_reconnecting
        ConnectionState.Disconnected, ConnectionState.Replaced, ConnectionState.Failed -> R.string.state_other
    },
)

private fun notification(context: Context, state: ConnectionState): Notification {
    val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, context.getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW),
    )
    val open: PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val disconnect: PendingIntent = PendingIntent.getService(
        context,
        1,
        Intent(context, VoiceService::class.java).setAction(ACTION_DISCONNECT),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return Notification.Builder(context, CHANNEL_ID)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText(stateText(context = context, state = state))
        .setSmallIcon(R.drawable.ic_notification)
        .setContentIntent(open)
        .setOngoing(true)
        .addAction(
            Notification.Action.Builder(null, context.getString(R.string.notification_disconnect), disconnect).build(),
        )
        .build()
}

/**
 * The foreground service of the type microphone. It keeps the process, the connection and the audio
 * while the app is connected or reconnecting, also with the screen off.
 */
class VoiceService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val state: ConnectionState =
            intent?.getStringExtra(EXTRA_STATE)?.let { name -> ConnectionState.entries.firstOrNull { it.name == name } }
                ?: ConnectionState.Connecting
        // Each start of a foreground service must show its notification, also a start that ends the service.
        startForeground(NOTIFICATION_ID, notification(context = this, state = state), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        when (intent?.action) {
            ACTION_END -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_DISCONNECT ->
                (application as VoiceCodeApp).graph.core.conversation.onAction(ConversationAction.Disconnect)
        }
        return START_NOT_STICKY
    }
}

/** Starts and ends the foreground service, and updates its notification. */
class ServiceForegroundControl(private val context: Context, private val log: AppLog) : ForegroundControl {
    private var started: Boolean = false

    override fun start(state: ConnectionState) {
        try {
            context.startForegroundService(intent(action = ACTION_SHOW, state = state))
            started = true
            log.info(message = "The foreground service starts")
        } catch (error: IllegalStateException) {
            log.warning(message = "The foreground service did not start: $error")
        } catch (error: SecurityException) {
            log.warning(message = "The foreground service did not start: $error")
        }
    }

    override fun update(state: ConnectionState) {
        if (started) {
            context.getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, notification(context = context, state = state))
        }
    }

    override fun stop() {
        if (!started) {
            return
        }
        started = false
        try {
            context.startService(intent(action = ACTION_END, state = ConnectionState.Disconnected))
        } catch (_: IllegalStateException) {
            context.stopService(Intent(context, VoiceService::class.java))
        }
        log.info(message = "The foreground service ends")
    }

    private fun intent(action: String, state: ConnectionState): Intent =
        Intent(context, VoiceService::class.java).setAction(action).putExtra(EXTRA_STATE, state.name)
}
