package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.ports.SoundMeter
import java.nio.ByteBuffer

/**
 * The level of the sound of the microphone and of the service, for the picture: the bands of the microphone and the
 * strength of the speech of the service. The result goes to no other part of the app.
 */
internal class Sounds : SoundMeter {
    private val input: BandMeter = BandMeter()
    private val output: SpeechMeter = SpeechMeter()

    override fun microphone(): List<Float> = input.bands()

    override fun service(): Float = output.strength()

    fun onMicrophone(buffer: ByteBuffer, bytes: Int, channels: Int, rate: Int) =
        input.feed(buffer = buffer, bytes = bytes, channels = channels, rate = rate)

    fun onService(data: ByteArray, channels: Int, rate: Int) =
        output.feed(buffer = ByteBuffer.wrap(data), bytes = data.size, channels = channels, rate = rate)
}
