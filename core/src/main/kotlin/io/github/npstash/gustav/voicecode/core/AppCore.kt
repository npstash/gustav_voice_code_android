package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.access.AccessLogic
import io.github.npstash.gustav.voicecode.core.access.DisconnectAlerts
import io.github.npstash.gustav.voicecode.core.access.SessionLimits
import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.model.ConnectionChange
import io.github.npstash.gustav.voicecode.core.model.ContentItem
import io.github.npstash.gustav.voicecode.core.model.EntryItem
import io.github.npstash.gustav.voicecode.core.ports.AppExit
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.AudioDevices
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.core.ports.ConfigStore
import io.github.npstash.gustav.voicecode.core.ports.DeviceLock
import io.github.npstash.gustav.voicecode.core.ports.DisconnectAlert
import io.github.npstash.gustav.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustav.voicecode.core.ports.NetworkWatch
import io.github.npstash.gustav.voicecode.core.ports.Permissions
import io.github.npstash.gustav.voicecode.core.ports.ServiceLink
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.ports.SoundMeter
import io.github.npstash.gustav.voicecode.core.ports.VoiceGate
import io.github.npstash.gustav.voicecode.core.session.Session
import io.github.npstash.gustav.voicecode.core.view.CommandsLogic
import io.github.npstash.gustav.voicecode.core.view.ConversationLogic
import io.github.npstash.gustav.voicecode.core.view.DeviceMemory
import io.github.npstash.gustav.voicecode.core.view.DevicesLogic
import io.github.npstash.gustav.voicecode.core.view.NavigationLogic
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsLogic
import io.github.npstash.gustav.voicecode.core.view.SettingsLogic
import io.github.npstash.gustav.voicecode.core.view.SoundSource
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The implementations of the ports that the logic of the app needs from outside. */
class CorePorts(
    val serviceLink: ServiceLink,
    val audioDevices: AudioDevices,
    val voiceGate: VoiceGate,
    val networkWatch: NetworkWatch,
    val configStore: ConfigStore,
    val foregroundControl: ForegroundControl,
    val permissions: Permissions,
    val clock: Clock,
    val log: AppLog,
    val soundMeter: SoundMeter,
    val deviceLock: DeviceLock,
    val disconnectAlert: DisconnectAlert,
    val appExit: AppExit,
)

/**
 * The logic of the app: the session and the logic of each view.
 * All of it runs in the scope, on one thread.
 */
class AppCore(ports: CorePorts, private val scope: CoroutineScope, appVersion: String) {
    val configuration: Configuration = Configuration(store = ports.configStore)
    val session: Session = Session(
        link = ports.serviceLink,
        configuration = configuration,
        giveContent = ::giveContent,
        giveConnection = ::giveConnection,
        foreground = ports.foregroundControl,
        permissions = ports.permissions,
        gate = ports.voiceGate,
        network = ports.networkWatch,
        clock = ports.clock,
        log = ports.log,
        scope = scope,
        appVersion = appVersion,
    )
    val access: AccessLogic = AccessLogic(
        lock = ports.deviceLock,
        exit = ports.appExit,
        session = session,
        clock = ports.clock,
        log = ports.log,
        scope = scope,
    )
    val navigation: NavigationLogic = NavigationLogic(onQuit = ::quit)
    val settings: SettingsLogic = SettingsLogic(configuration = configuration) { key ->
        if (key == ConfigKey.GuardEnabled) {
            session.guardChanged()
        }
        sessionLimits.configChanged()
    }
    val serviceSettings: ServiceSettingsLogic = ServiceSettingsLogic(
        session = session,
        configuration = configuration,
        scope = scope,
        onPasswordStored = settings::reload,
    )
    val devices: DevicesLogic = DevicesLogic(
        devices = ports.audioDevices,
        memory = DeviceMemory(store = ports.configStore, log = ports.log),
        session = session,
        scope = scope,
    )
    val commands: CommandsLogic = CommandsLogic(session = session, scope = scope)
    val conversation: ConversationLogic = ConversationLogic(
        session = session,
        configuration = configuration,
        navigation = navigation,
        settings = settings,
        unlock = access::unlock,
        startedWithoutUnlock = access::connectStartedWithoutUnlock,
        clock = ports.clock,
        soundStarts = ports.soundMeter.serviceSoundStarts,
        scope = scope,
    )
    private val sessionLimits: SessionLimits = SessionLimits(
        session = session,
        conversation = conversation.state,
        visible = access.visible,
        carVisible = access.carVisible,
        configuration = configuration,
        clock = ports.clock,
        log = ports.log,
        scope = scope,
    )

    private val meter: SoundMeter = ports.soundMeter
    private val log: AppLog = ports.log
    private val exit: AppExit = ports.appExit
    private val clock: Clock = ports.clock

    /** The time of the clock of the app now: the view compares it with the start of a speech. */
    fun elapsed(): Duration = clock.elapsed()

    /** One item each time the call of the app in the call system of Android becomes active. */
    val callStarts: Flow<Unit> = ports.audioDevices.callStarts

    /** The sound that moves the background now. */
    fun sound(): SoundLevel = when (conversation.state.value.soundSource) {
        SoundSource.None -> SoundLevel.Silence
        // The microphone moves only the flames, and the speech of the service moves only the circle.
        SoundSource.Microphone -> SoundLevel(bands = meter.microphone(), speech = 0f)
        SoundSource.Service -> SoundLevel(bands = SoundLevel.Silence.bands, speech = meter.service())
    }

    init {
        DisconnectAlerts(session = session, alert = ports.disconnectAlert, log = ports.log, scope = scope)
        // The button of the car ends only the audio: the connection stays.
        scope.launch { ports.audioDevices.hangUps.collect { session.setVoice(on = false) } }
        conversation.showNotices(notices = sessionLimits.notice)
    }

    /** Ends the app after the end of the connection. A connection that does not end holds the app for QUIT_WAIT. */
    private fun quit() {
        scope.launch {
            withTimeoutOrNull(timeout = QUIT_WAIT) { session.disconnectAndWait() }
            exit.quit()
        }
    }

    private fun giveContent(item: ContentItem) {
        guarded(log = log, taker = "The view Conversation") { conversation.receive(item = item) }
        guarded(log = log, taker = "The view Commands") { commands.receive(item = item) }
        guarded(log = log, taker = "The view Settings") { serviceSettings.receive(item = item) }
        if (item is EntryItem) {
            guarded(log = log, taker = "The time limits") { sessionLimits.entryCame() }
        }
    }

    private fun giveConnection(change: ConnectionChange) {
        guarded(log = log, taker = "The view Conversation") { conversation.connectionChanged(change = change) }
        guarded(log = log, taker = "The view Commands") { commands.connectionChanged(change = change) }
        guarded(log = log, taker = "The view Settings") { serviceSettings.connectionChanged(change = change) }
    }
}

/** Runs one step of the hand-over of the session. A failure of the step does not stop the steps after it. */
internal fun guarded(log: AppLog, taker: String, step: () -> Unit) {
    try {
        step()
    } catch (error: Exception) {
        log.warning(message = "$taker failed on an item of the session: $error")
    }
}
