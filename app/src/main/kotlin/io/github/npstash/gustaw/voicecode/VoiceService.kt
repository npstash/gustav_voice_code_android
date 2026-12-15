package io.github.npstash.gustaw.voicecode

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction

private const val CHANNEL_ID: String = "connection"
private const val NOTIFICATION_ID: Int = 1
private const val ACTION_SHOW: String = "io.github.npstash.gustaw.voicecode.SHOW"
private const val ACTION_END: String = "io.github.npstash.gustaw.voicecode.END"
private const val ACTION_DISCONNECT: String = "io.github.npstash.gustaw.voicecode.DISCONNECT"
private const val ACTION_USE_DEVICE: String = "io.github.npstash.gustaw.voicecode.USE_DEVICE"
private const val EXTRA_STATE: String = "state"
private const val EXTRA_DEVICE_ACTION: String = "device_action"
private const val WAKE_LOCK_TAG: String = "voicecode:connection"

private fun stateText(context: Context, state: ConnectionState): String = context.getString(
    when (state) {
        ConnectionState.Connecting -> R.string.state_connecting
        ConnectionState.Connected -> R.string.state_connected
        ConnectionState.Reconnecting -> R.string.state_reconnecting
        ConnectionState.Disconnected, ConnectionState.Replaced, ConnectionState.Failed -> R.string.state_other
    },
)

/** The notification of the connection. `deviceAction` is the label of the action for a device without a voice link. */
private fun notification(context: Context, state: ConnectionState, deviceAction: String?): Notification {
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
    val builder: Notification.Builder = Notification.Builder(context, CHANNEL_ID)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText(stateText(context = context, state = state))
        .setSmallIcon(R.drawable.ic_notification)
        .setContentIntent(open)
        .setOngoing(true)
        .addAction(
            Notification.Action.Builder(null, context.getString(R.string.notification_disconnect), disconnect).build(),
        )
    if (deviceAction != null) {
        val use: PendingIntent = PendingIntent.getService(
            context,
            2,
            Intent(context, VoiceService::class.java).setAction(ACTION_USE_DEVICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        builder.addAction(Notification.Action.Builder(null, deviceAction, use).build())
    }
    return builder.build()
}

/**
 * The foreground service of the type microphone. It keeps the process, the connection and the audio
 * while the app is connected or reconnecting, also with the screen off.
 */
class VoiceService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // An action of the notification has no state: the notification keeps the state of the session.
        val state: ConnectionState =
            intent?.getStringExtra(EXTRA_STATE)?.let { name -> ConnectionState.entries.firstOrNull { it.name == name } }
                ?: graph().core.session.state.value.connection
        // Each start of a foreground service must show its notification, also a start that ends the service.
        try {
            startForeground(
                NOTIFICATION_ID,
                notification(
                    context = this,
                    state = state,
                    deviceAction = graph().core.conversation.state.value.deviceAction,
                ),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } catch (error: IllegalStateException) {
            refused(error = error)
            return START_NOT_STICKY
        } catch (error: SecurityException) {
            refused(error = error)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_END -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_DISCONNECT -> graph().core.conversation.onAction(ConversationAction.Disconnect)
            ACTION_USE_DEVICE -> graph().core.conversation.onAction(ConversationAction.UseDevice)
            else -> holdWakeLock()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }

    private fun graph(): AppGraph = (application as VoiceCodeApp).graph

    /** The system did not allow the foreground service: the connection ends with the reason. */
    private fun refused(error: RuntimeException) {
        graph().core.session.fail(message = "The foreground service did not start: ${error.javaClass.simpleName}")
        stopSelf()
    }

    /** Keeps the processor on with the screen off, on battery too, while the service runs. */
    @SuppressLint("WakelockTimeout")
    private fun holdWakeLock() {
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
                .also { it.acquire() }
        }
    }
}

/** Starts and ends the foreground service, and updates its notification. */
class ServiceForegroundControl(private val context: Context, private val log: AppLog) : ForegroundControl {
    private var started: Boolean = false
    private var shown: ConnectionState = ConnectionState.Connecting
    private var deviceAction: String? = null

    /** Shows or removes the action for a device without a voice link in the notification. */
    fun showDeviceAction(label: String?) {
        deviceAction = label
        update(state = shown)
    }

    override fun start(state: ConnectionState): Boolean {
        started = false
        try {
            context.startForegroundService(intent(action = ACTION_SHOW, state = state))
            started = true
            log.info(message = "The foreground service starts")
        } catch (error: IllegalStateException) {
            log.warning(message = "The foreground service did not start: $error")
        } catch (error: SecurityException) {
            log.warning(message = "The foreground service did not start: $error")
        }
        return started
    }

    override fun update(state: ConnectionState) {
        shown = state
        if (started) {
            context.getSystemService(NotificationManager::class.java).notify(
                NOTIFICATION_ID,
                notification(context = context, state = state, deviceAction = deviceAction),
            )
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
