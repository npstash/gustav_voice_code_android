package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.SoundLevel
import io.github.npstash.gustaw.voicecode.core.ports.SoundMeter
import java.nio.ByteBuffer

/**
 * The level of the sound of the microphone and of the service, for the picture. Only the sound of the service
 * has a speech strength: it is speech. The result goes to no other part of the app.
 */
internal class Sounds : SoundMeter {
    private val input: SoundAnalyzer = SoundAnalyzer(speech = false)
    private val output: SoundAnalyzer = SoundAnalyzer(speech = true)

    override fun microphone(): List<Float> = input.level().bands

    override fun service(): SoundLevel = output.level()

    fun onMicrophone(buffer: ByteBuffer, bytes: Int, channels: Int, rate: Int) =
        input.feed(buffer = buffer, bytes = bytes, channels = channels, rate = rate)

    fun onService(data: ByteArray, channels: Int, rate: Int) =
        output.feed(buffer = ByteBuffer.wrap(data), bytes = data.size, channels = channels, rate = rate)
}
