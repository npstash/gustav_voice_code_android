package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.channel.ContentChannel
import io.github.npstash.gustaw.voicecode.core.channel.ContentReceiver
import io.github.npstash.gustaw.voicecode.core.config.Configuration
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevices
import io.github.npstash.gustaw.voicecode.core.ports.Clock
import io.github.npstash.gustaw.voicecode.core.ports.ConfigStore
import io.github.npstash.gustaw.voicecode.core.ports.ForegroundControl
import io.github.npstash.gustaw.voicecode.core.ports.NetworkWatch
import io.github.npstash.gustaw.voicecode.core.ports.Permissions
import io.github.npstash.gustaw.voicecode.core.ports.ServiceLink
import io.github.npstash.gustaw.voicecode.core.ports.SoundLevel
import io.github.npstash.gustaw.voicecode.core.ports.SoundMeter
import io.github.npstash.gustaw.voicecode.core.ports.SoundPlayer
import io.github.npstash.gustaw.voicecode.core.ports.SpeechEngine
import io.github.npstash.gustaw.voicecode.core.ports.VoiceGate
import io.github.npstash.gustaw.voicecode.core.session.Session
import io.github.npstash.gustaw.voicecode.core.speech.SpeechPlayer
import io.github.npstash.gustaw.voicecode.core.view.CommandsLogic
import io.github.npstash.gustaw.voicecode.core.view.ConversationLogic
import io.github.npstash.gustaw.voicecode.core.view.DeviceMemory
import io.github.npstash.gustaw.voicecode.core.view.DevicesLogic
import io.github.npstash.gustaw.voicecode.core.view.NavigationLogic
import io.github.npstash.gustaw.voicecode.core.view.SettingsLogic
import io.github.npstash.gustaw.voicecode.core.view.SoundSource
import kotlinx.coroutines.CoroutineScope

/** The implementations of the ports that the logic of the app needs from outside. */
class CorePorts(
    val serviceLink: ServiceLink,
    val audioDevices: AudioDevices,
    val speechEngine: SpeechEngine,
    val soundPlayer: SoundPlayer,
    val voiceGate: VoiceGate,
    val networkWatch: NetworkWatch,
    val configStore: ConfigStore,
    val foregroundControl: ForegroundControl,
    val permissions: Permissions,
    val clock: Clock,
    val log: AppLog,
    val soundMeter: SoundMeter,
)

/**
 * The logic of the app: the session, the content channel and the logic of each view.
 * All of it runs in the scope, on one thread.
 */
class AppCore(ports: CorePorts, scope: CoroutineScope, appVersion: String) {
    val configuration: Configuration = Configuration(store = ports.configStore)
    val contentChannel: ContentChannel = ContentChannel(scope = scope, log = ports.log)
    private val speechPlayer: SpeechPlayer = SpeechPlayer(
        engine = ports.speechEngine,
        sounds = ports.soundPlayer,
        clock = ports.clock,
        scope = scope,
        log = ports.log,
    )
    val session: Session = Session(
        link = ports.serviceLink,
        configuration = configuration,
        channel = contentChannel,
        speech = speechPlayer,
        foreground = ports.foregroundControl,
        permissions = ports.permissions,
        gate = ports.voiceGate,
        network = ports.networkWatch,
        clock = ports.clock,
        log = ports.log,
        scope = scope,
        appVersion = appVersion,
    )
    val navigation: NavigationLogic = NavigationLogic()
    val settings: SettingsLogic = SettingsLogic(configuration = configuration, speechEngine = session.speechEngine, scope = scope)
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
        scope = scope,
    )

    private val meter: SoundMeter = ports.soundMeter

    /** The sound that moves the background now. */
    fun sound(): SoundLevel = when (conversation.state.value.soundSource) {
        SoundSource.None -> SoundLevel.Silence
        // The microphone moves only the flames, and the speech of the service moves only the circle.
        SoundSource.Microphone -> SoundLevel(bands = meter.microphone().bands, speech = 0f)
        SoundSource.Service -> SoundLevel(bands = SoundLevel.Silence.bands, speech = meter.service().speech)
    }

    init {
        // The views of the phone are one receiver of the content channel: the receiver of the screen.
        contentChannel.register(
            receiver = ContentReceiver { item ->
                conversation.receive(item = item)
                commands.receive(item = item)
            },
            essential = true,
        )
    }
}
