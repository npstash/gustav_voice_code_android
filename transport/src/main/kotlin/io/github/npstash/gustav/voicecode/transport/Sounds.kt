package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.ports.SoundMeter
import java.nio.ByteBuffer
import kotlin.time.Duration
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * The level of the sound of the microphone and of the service for the picture: the bands of the microphone and the
 * strength of the speech of the service. Also the starts of the sound of the service, with their times from `now`,
 * for the highlight of the spoken words. Nothing of it goes to the service.
 */
internal class Sounds(private val now: () -> Duration) : SoundMeter {
    private val starts: MutableSharedFlow<Duration> =
        MutableSharedFlow(extraBufferCapacity = START_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val input: BandMeter = BandMeter()

    // The time is the end of the first step with the sound: the audio plays a short time after the SDK gives it.
    private val output: SpeechMeter = SpeechMeter(onStart = { starts.tryEmit(now()) })

    override fun microphone(): List<Float> = input.bands()

    override fun service(): Float = output.strength()

    override val serviceSoundStarts: Flow<Duration> = starts

    fun onMicrophone(buffer: ByteBuffer, bytes: Int, channels: Int, rate: Int) =
        input.feed(buffer = buffer, bytes = bytes, channels = channels, rate = rate)

    fun onService(data: ByteArray, channels: Int, rate: Int) =
        output.feed(buffer = ByteBuffer.wrap(data), bytes = data.size, channels = channels, rate = rate)

    private companion object {
        const val START_BUFFER: Int = 16
    }
}
