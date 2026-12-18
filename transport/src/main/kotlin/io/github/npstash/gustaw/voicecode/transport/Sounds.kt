package io.github.npstash.gustaw.voicecode.transport

import com.konovalov.vad.webrtc.VadWebRTC
import com.konovalov.vad.webrtc.config.FrameSize
import com.konovalov.vad.webrtc.config.Mode
import com.konovalov.vad.webrtc.config.SampleRate
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.SoundLevel
import io.github.npstash.gustaw.voicecode.core.ports.SoundMeter
import java.nio.ByteBuffer

/**
 * The level of the sound of the microphone and of the service, for the picture. Only the microphone needs the
 * speech detector: the sound of the service is speech. The result goes to no other part of the app.
 */
internal class Sounds(private val log: AppLog) : SoundMeter {
    private var detector: VadWebRTC? = null
    private var detectorFailed: Boolean = false
    private val input: SoundAnalyzer = SoundAnalyzer(isSpeech = { samples -> detect(samples = samples) }, range = MICROPHONE_SPEECH_RANGE)
    private val output: SoundAnalyzer = SoundAnalyzer(isSpeech = { true }, range = SERVICE_SPEECH_RANGE)

    override fun microphone(): SoundLevel = input.level()

    override fun service(): SoundLevel = output.level()

    fun onMicrophone(buffer: ByteBuffer, bytes: Int, channels: Int, rate: Int) =
        input.feed(buffer = buffer, bytes = bytes, channels = channels, rate = rate)

    fun onService(data: ByteArray, channels: Int, rate: Int) =
        output.feed(buffer = ByteBuffer.wrap(data), bytes = data.size, channels = channels, rate = rate)

    /** Runs on the thread of the recorder only. Without the detector, the loudness alone counts. */
    private fun detect(samples: ShortArray): Boolean {
        if (detectorFailed) {
            return true
        }
        return try {
            val used: VadWebRTC = detector ?: VadWebRTC(
                sampleRate = SampleRate.SAMPLE_RATE_16K,
                frameSize = FrameSize.FRAME_SIZE_320,
                mode = Mode.VERY_AGGRESSIVE,
            ).also { detector = it }
            used.isSpeech(audioData = samples)
        } catch (error: UnsatisfiedLinkError) {
            failed(error = error)
        } catch (error: IllegalArgumentException) {
            failed(error = error)
        }
    }

    private fun failed(error: Throwable): Boolean {
        detectorFailed = true
        log.warning(message = "The speech detector of the picture does not start: $error")
        return true
    }
}
