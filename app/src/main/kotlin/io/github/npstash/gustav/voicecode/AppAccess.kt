package io.github.npstash.gustav.voicecode

import android.app.Activity
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import io.github.npstash.gustav.voicecode.core.ports.AppExit
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.DeviceLock
import io.github.npstash.gustav.voicecode.core.ports.DisconnectAlert
import io.github.npstash.gustav.voicecode.core.ports.UnlockResult
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine

private const val ALERT_CHANNEL_ID: String = "disconnect"
private const val ALERT_NOTIFICATION_ID: Int = 2
private const val SAMPLE_RATE: Int = 44100
private const val TONE_MS: Int = 250
private const val FADE_MS: Int = 15
private const val FIRST_TONE_HZ: Double = 880.0
private const val SECOND_TONE_HZ: Double = 587.0
private const val TONE_LEVEL: Double = 0.5
private const val RELEASE_DELAY_MS: Long = 1000
private const val QUIT_DELAY_MS: Long = 500

/** The activity of the app while it is started. The prompt of the lock needs it. */
class ActivityHolder {
    val activity: MutableStateFlow<Activity?> = MutableStateFlow(null)
}

/**
 * Tells if the app is in the background after a stop of its activity. The screen off or locked with the app in front
 * is not the background.
 */
fun inBackgroundAfterStop(context: Context): Boolean {
    val interactive: Boolean = context.getSystemService(PowerManager::class.java).isInteractive
    val locked: Boolean = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    return interactive && !locked
}

/** The lock of the phone, with the prompt of the system: a biometric, the PIN, the pattern or the password. */
class PhoneLock(private val context: Context, private val holder: ActivityHolder, private val log: AppLog) : DeviceLock {
    override fun isSet(): Boolean = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    override suspend fun unlock(): UnlockResult {
        val activity: Activity = holder.activity.first { it != null } ?: return UnlockResult.Failed(reason = "no screen")
        return suspendCancellableCoroutine { continuation ->
            val cancel = CancellationSignal()
            continuation.invokeOnCancellation { cancel.cancel() }
            val prompt: BiometricPrompt = BiometricPrompt.Builder(activity)
                .setTitle(activity.getString(R.string.unlock_title, activity.applicationInfo.loadLabel(activity.packageManager)))
                .setSubtitle(activity.getString(R.string.unlock_subtitle))
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
                .build()
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) {
                        continuation.resume(UnlockResult.Unlocked)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // A single wrong try is no error: the prompt stays. An error ends the prompt.
                    log.info(message = "The prompt of the lock ended: $errorCode $errString")
                    if (continuation.isActive) {
                        continuation.resume(UnlockResult.Failed(reason = errString.toString()))
                    }
                }
            }
            prompt.authenticate(cancel, activity.mainExecutor, callback)
        }
    }
}

/** The disconnect sound and the notification of an end of the connection. */
class PhoneDisconnectAlert(private val context: Context, private val log: AppLog) : DisconnectAlert {
    override fun playSound() {
        val pcm: ShortArray = tones()
        val track: AudioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
        } catch (error: IllegalStateException) {
            log.warning(message = "The disconnect sound did not play: ${error.message}")
        }
        val length: Long = pcm.size * 1000L / SAMPLE_RATE
        Handler(Looper.getMainLooper()).postDelayed({ track.release() }, length + RELEASE_DELAY_MS)
    }

    override fun showNotification(reason: String) {
        val manager: NotificationManager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                ALERT_CHANNEL_ID,
                context.getString(R.string.disconnect_channel),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        val open: PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification: Notification = Notification.Builder(context, ALERT_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.disconnect_title))
            .setContentText(reason)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(ALERT_NOTIFICATION_ID, notification)
        } catch (error: SecurityException) {
            log.warning(message = "The notification of the end did not show: ${error.message}")
        }
    }

    /** Two falling tones with a short fade at each end. */
    private fun tones(): ShortArray {
        val toneSamples: Int = SAMPLE_RATE * TONE_MS / 1000
        val fadeSamples: Int = SAMPLE_RATE * FADE_MS / 1000
        return ShortArray(toneSamples * 2) { index: Int ->
            val frequency: Double = if (index < toneSamples) FIRST_TONE_HZ else SECOND_TONE_HZ
            val position: Int = index % toneSamples
            val fade: Double = min(1.0, min(position, toneSamples - 1 - position).toDouble() / fadeSamples)
            val value: Double = sin(2 * PI * frequency * index / SAMPLE_RATE) * TONE_LEVEL * fade
            (value * Short.MAX_VALUE).toInt().toShort()
        }
    }
}

/** Closes the screen of the app, or the app with its service and its process. */
class ActivityExit(private val context: Context, private val holder: ActivityHolder) : AppExit {
    override fun close() {
        holder.activity.value?.finish()
    }

    override fun quit() {
        // A start of the service that still waits would start the process again.
        context.stopService(Intent(context, VoiceService::class.java))
        for (task in context.getSystemService(ActivityManager::class.java).appTasks) {
            task.finishAndRemoveTask()
        }
        // The system gets the time to end the activity and the service before the process ends.
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, QUIT_DELAY_MS)
    }
}
