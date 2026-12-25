package io.github.npstash.gustav.voicecode

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustav.voicecode.core.view.ConversationAction

private const val CHANNEL_ID: String = "connection"
private const val NOTIFICATION_ID: Int = 1
private const val ACTION_SHOW: String = "io.github.npstash.gustav.voicecode.SHOW"
private const val ACTION_END: String = "io.github.npstash.gustav.voicecode.END"
private const val ACTION_DISCONNECT: String = "io.github.npstash.gustav.voicecode.DISCONNECT"
private const val ACTION_MIC: String = "io.github.npstash.gustav.voicecode.MIC"
private const val ACTION_VOICE: String = "io.github.npstash.gustav.voicecode.VOICE"
private const val EXTRA_ON: String = "on"
private const val EXTRA_STATE: String = "state"
private const val WAKE_LOCK_TAG: String = "voicecode:connection"

private fun stateText(context: Context, state: ConnectionState): String = context.getString(
    when (state) {
        ConnectionState.Connecting -> R.string.state_connecting
        ConnectionState.Connected -> R.string.state_connected
        ConnectionState.Reconnecting -> R.string.state_reconnecting
        ConnectionState.Disconnected, ConnectionState.Replaced, ConnectionState.Failed -> R.string.state_other
    },
)

/** The settings of the audio, for the actions of the notification. */
data class AudioActions(val micOn: Boolean = true, val voiceOn: Boolean = true, val canSetVoice: Boolean = true)

/**
 * What the notification shows beside the state of the connection: the actions for the audio, and if the app makes
 * no timed try to connect.
 */
data class NotificationContent(
    val audio: AudioActions = AudioActions(),
    val idle: Boolean = false,
)

/** Keeps the processor on with the screen off, on battery too, while the app connects or is connected. */
class ConnectionWakeLock(private val context: Context) {
    private var lock: PowerManager.WakeLock? = null

    @SuppressLint("WakelockTimeout")
    fun hold() {
        if (lock == null) {
            lock = context.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
                .also { it.acquire() }
        }
    }

    fun release() {
        lock?.let { if (it.isHeld) it.release() }
        lock = null
    }
}

private fun serviceAction(context: Context, request: Int, action: String, label: Int, on: Boolean = false): Notification.Action {
    val intent: PendingIntent = PendingIntent.getService(
        context,
        request,
        Intent(context, VoiceService::class.java).setAction(action).putExtra(EXTRA_ON, on),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    return Notification.Action.Builder(null, context.getString(label), intent).build()
}

private fun notification(context: Context, state: ConnectionState, content: NotificationContent): Notification {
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
    val builder: Notification.Builder = Notification.Builder(context, CHANNEL_ID)
        .setContentTitle(context.applicationInfo.loadLabel(context.packageManager))
        .setContentText(
            if (content.idle) context.getString(R.string.state_idle) else stateText(context = context, state = state),
        )
        .setSmallIcon(R.drawable.ic_notification)
        .setContentIntent(open)
        .setOngoing(true)
        .addAction(
            serviceAction(
                context = context,
                request = 1,
                action = ACTION_DISCONNECT,
                label = R.string.notification_disconnect,
            ),
        )
    val audio: AudioActions = content.audio
    builder.addAction(
        serviceAction(
            context = context,
            request = 2,
            action = ACTION_MIC,
            label = if (audio.micOn) R.string.notification_mute else R.string.notification_unmute,
            on = !audio.micOn,
        ),
    )
    if (audio.canSetVoice) {
        builder.addAction(
            serviceAction(
                context = context,
                request = 3,
                action = ACTION_VOICE,
                label = if (audio.voiceOn) R.string.notification_voice_off else R.string.notification_voice_on,
                on = !audio.voiceOn,
            ),
        )
    }
    return builder.build()
}

/**
 * The foreground service of the types microphone and phone call. It keeps the process, the connection and the audio
 * while the app is connected or reconnecting, also with the screen off.
 */
class VoiceService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // An action of the notification has no state: the notification keeps the state of the session.
        val state: ConnectionState =
            intent?.getStringExtra(EXTRA_STATE)?.let { name -> ConnectionState.entries.firstOrNull { it.name == name } }
                ?: graph().core.session.state.value.connection
        // Each start of a foreground service must show its notification, also a start that ends the service.
        val refusal: RuntimeException? = show(state = state)
        if (refusal != null) {
            refused(error = refusal)
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_END -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_DISCONNECT -> graph().core.conversation.onAction(ConversationAction.Disconnect)
            ACTION_MIC -> graph().core.conversation.onAction(ConversationAction.SetMic(on = intent.getBooleanExtra(EXTRA_ON, false)))
            ACTION_VOICE -> graph().core.conversation.onAction(ConversationAction.SetVoice(on = intent.getBooleanExtra(EXTRA_ON, false)))
            else -> graph().wakeLock.hold()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        graph().wakeLock.release()
        super.onDestroy()
    }

    private fun graph(): AppGraph = (application as VoiceCodeApp).graph

    /** Shows the notification. Gives the reason if the system allows no type of the service. */
    private fun show(state: ConnectionState): RuntimeException? {
        val shown: Notification = notification(context = this, state = state, content = graph().foreground.content)
        return try {
            startForeground(NOTIFICATION_ID, shown, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            graph().foreground.onMicrophone(allowed = true)
            null
        } catch (error: SecurityException) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                return error
            }
            // The app is not visible, e.g. the user connects from the car. Android gives the microphone while the car shows the app.
            graph().foreground.onMicrophone(allowed = false)
            try {
                startForeground(NOTIFICATION_ID, shown, ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
                null
            } catch (error: IllegalStateException) {
                error
            } catch (error: SecurityException) {
                error
            }
        } catch (error: IllegalStateException) {
            error
        }
    }

    /** The system did not allow the foreground service: the connection ends with the reason. */
    private fun refused(error: RuntimeException) {
        graph().core.session.fail(message = "The foreground service did not start: ${error.javaClass.simpleName}")
        stopSelf()
    }
}

/** Starts and ends the foreground service, and updates its notification. */
class ServiceForegroundControl(
    private val context: Context,
    private val wakeLock: ConnectionWakeLock,
    private val log: AppLog,
) : ForegroundControl {
    private var started: Boolean = false
    private var shown: ConnectionState = ConnectionState.Connecting
    private var microphone: Boolean = true

    var content: NotificationContent = NotificationContent()
        private set

    /** Shows the settings of the audio in the actions of the notification. */
    fun showAudioActions(actions: AudioActions) {
        content = content.copy(audio = actions)
        update(state = shown)
    }

    /** The system gave the microphone to the service, or refused it because the app is not visible. */
    fun onMicrophone(allowed: Boolean) {
        if (allowed != microphone) {
            log.info(message = "The foreground service ${if (allowed) "has" else "does not have"} the microphone")
        }
        microphone = allowed
    }

    /**
     * The phone or the car shows the app. On the phone, the system allows the type microphone from now. In the car, the
     * start makes the system give the microphone again that the app has only while the car shows it.
     */
    fun askForMicrophone() {
        if (!started || microphone) {
            return
        }
        try {
            context.startService(intent(action = ACTION_SHOW, state = shown))
        } catch (error: IllegalStateException) {
            log.warning(message = "The foreground service did not ask for the microphone: $error")
        }
    }

    /** The service stays, so that a change of the network and the notification can start a try. */
    override fun setIdle(idle: Boolean) {
        if (idle == content.idle) {
            return
        }
        content = content.copy(idle = idle)
        if (started) {
            if (idle) wakeLock.release() else wakeLock.hold()
        }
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
                notification(context = context, state = state, content = content),
            )
        }
    }

    override fun stop() {
        content = content.copy(idle = false)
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
