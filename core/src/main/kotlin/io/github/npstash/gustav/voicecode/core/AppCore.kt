package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.channel.ContentChannel
import io.github.npstash.gustav.voicecode.core.channel.ContentReceiver
import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.AudioDevices
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.core.ports.ConfigStore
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
import io.github.npstash.gustav.voicecode.core.view.SettingsLogic
import io.github.npstash.gustav.voicecode.core.view.SoundSource
import kotlinx.coroutines.CoroutineScope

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
)

/**
 * The logic of the app: the session, the content channel and the logic of each view.
 * All of it runs in the scope, on one thread.
 */
class AppCore(ports: CorePorts, scope: CoroutineScope, appVersion: String) {
    val configuration: Configuration = Configuration(store = ports.configStore)
    val contentChannel: ContentChannel = ContentChannel(scope = scope, log = ports.log)
    val session: Session = Session(
        link = ports.serviceLink,
        configuration = configuration,
        channel = contentChannel,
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
    val settings: SettingsLogic = SettingsLogic(configuration = configuration) { key ->
        if (key == ConfigKey.GuardEnabled || key == ConfigKey.GuardPhrase) {
            session.guardChanged()
        }
    }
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
        SoundSource.Microphone -> SoundLevel(bands = meter.microphone(), speech = 0f)
        SoundSource.Service -> SoundLevel(bands = SoundLevel.Silence.bands, speech = meter.service())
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
