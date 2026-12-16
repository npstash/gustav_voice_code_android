package io.github.npstash.gustaw.voicecode.transport

import android.content.Context
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.AudioDevices
import io.github.npstash.gustaw.voicecode.core.ports.ConfigStore
import io.github.npstash.gustaw.voicecode.core.ports.NetworkWatch
import io.github.npstash.gustaw.voicecode.core.ports.ServiceLink
import io.github.npstash.gustaw.voicecode.core.ports.SoundPlayer
import io.github.npstash.gustaw.voicecode.core.ports.SpeechEngine
import io.github.npstash.gustaw.voicecode.core.ports.VoiceGate
import kotlinx.coroutines.CoroutineScope

/** The implementations of the ports of `core` that use Android and the LiveKit SDK. */
class Transport(context: Context, log: AppLog, scope: CoroutineScope) {
    private val callAudio: CallAudio = CallAudio(context = context.applicationContext, log = log, scope = scope)

    val serviceLink: ServiceLink =
        RoomLink(context = context.applicationContext, audio = callAudio, log = log, scope = scope)
    val audioDevices: AudioDevices = callAudio
    val speechEngine: SpeechEngine = AndroidSpeechEngine(context = context.applicationContext, log = log)
    val soundPlayer: SoundPlayer = AndroidSoundPlayer(log = log)
    val voiceGate: VoiceGate = callAudio.gate
    val networkWatch: NetworkWatch = AndroidNetwork(context = context.applicationContext)
    val configStore: ConfigStore = configFiles(context = context.applicationContext)
}
