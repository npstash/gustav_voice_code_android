package io.github.npstash.gustav.voicecode.transport

import android.content.Context
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.AudioDevices
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.core.ports.ConfigStore
import io.github.npstash.gustav.voicecode.core.ports.NetworkWatch
import io.github.npstash.gustav.voicecode.core.ports.ServiceLink
import io.github.npstash.gustav.voicecode.core.ports.SoundMeter
import io.github.npstash.gustav.voicecode.core.ports.VoiceGate
import kotlinx.coroutines.CoroutineScope

/** The implementations of the ports of `core` that use Android and the LiveKit SDK. */
class Transport(context: Context, log: AppLog, clock: Clock, scope: CoroutineScope) {
    private val sounds: Sounds = Sounds(now = clock::elapsed)
    private val callAudio: CallAudio = CallAudio(context = context.applicationContext, log = log, scope = scope)

    val serviceLink: ServiceLink =
        RoomLink(context = context.applicationContext, audio = callAudio, sounds = sounds, log = log, scope = scope)
    val soundMeter: SoundMeter = sounds
    val audioDevices: AudioDevices = callAudio
    val voiceGate: VoiceGate = callAudio.gate
    val networkWatch: NetworkWatch = AndroidNetwork(context = context.applicationContext)
    val configStore: ConfigStore = configFiles(context = context.applicationContext)
}
