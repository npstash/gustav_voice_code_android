package io.github.npstash.gustav.voicecode

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.npstash.gustav.voicecode.core.AppCore
import io.github.npstash.gustav.voicecode.core.CorePorts
import io.github.npstash.gustav.voicecode.core.config.LoadedConfig
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.transport.Transport
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

private const val LOG_TAG: String = "VoiceCode"

private class LogcatLog : AppLog {
    override fun debug(message: String) {
        Log.d(LOG_TAG, message)
    }

    override fun info(message: String) {
        Log.i(LOG_TAG, message)
    }

    override fun warning(message: String) {
        Log.w(LOG_TAG, message)
    }
}

private class DeviceClock : Clock {
    override fun now(): Instant = Instant.now()

    override fun elapsed(): Duration = SystemClock.elapsedRealtime().milliseconds

    override suspend fun wait(duration: Duration) {
        delay(duration = duration)
    }
}

/** One object of each part for the process. It connects the ports of `core` to their implementations. */
class AppGraph(context: Context) {
    private val log: AppLog = LogcatLog()
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val transport: Transport = Transport(context = context, log = log, scope = scope)

    val wakeLock: ConnectionWakeLock = ConnectionWakeLock(context = context)
    val foreground: ServiceForegroundControl =
        ServiceForegroundControl(context = context, wakeLock = wakeLock, log = log)

    val permissions: AppPermissions = AppPermissions(context = context)
    val activities: ActivityHolder = ActivityHolder()
    val core: AppCore = AppCore(
        ports = CorePorts(
            serviceLink = transport.serviceLink,
            audioDevices = transport.audioDevices,
            voiceGate = transport.voiceGate,
            networkWatch = transport.networkWatch,
            configStore = transport.configStore,
            foregroundControl = foreground,
            permissions = permissions,
            clock = DeviceClock(),
            log = log,
            soundMeter = transport.soundMeter,
            deviceLock = PhoneLock(context = context, holder = activities, log = log),
            disconnectAlert = PhoneDisconnectAlert(context = context, log = log),
            appExit = ActivityExit(holder = activities),
        ),
        scope = scope,
        appVersion = BuildConfig.VERSION_NAME,
    )

    init {
        scope.launch {
            core.conversation.state
                .map { AudioActions(micOn = it.micOn, voiceOn = it.voiceOn, canSetVoice = it.canSetVoice) }
                .distinctUntilChanged()
                .collect { actions -> foreground.showAudioActions(actions = actions) }
        }
        scope.launch {
            // One start for each time that the phone or the car shows the app.
            merge(core.access.visible, core.access.carVisible).collect { visible -> if (visible) foreground.askForMicrophone() }
        }
        val loaded: LoadedConfig = core.configuration.load()
        log.info(message = "Version ${BuildConfig.VERSION_NAME}. Configuration: ${loaded.config}")
        for (problem in loaded.problems) {
            log.warning(message = "Configuration: ${problem.key?.wireName ?: "local file"}: ${problem.reason}")
        }
    }
}

class VoiceCodeApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(context = this)
        connectProjection(core = graph.core)
    }
}
