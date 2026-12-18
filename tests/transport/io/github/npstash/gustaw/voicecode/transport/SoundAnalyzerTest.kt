package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.SoundLevel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoundAnalyzerTest {
    private var now: Long = 0
    private var speech: Boolean = true
    private val analyzer = SoundAnalyzer(isSpeech = { speech }, range = SERVICE_SPEECH_RANGE, clock = { now })

    /** 200 ms of a tone in buffers of 10 ms. Each buffer moves the clock by 10 ms. */
    private fun feed(hz: Double, loudness: Double, rate: Int = 48_000, channels: Int = 1, into: SoundAnalyzer = analyzer) {
        val size: Int = rate / 100
        for (part in 0 until 20) {
            val buffer: ByteBuffer = ByteBuffer.allocateDirect(size * 2 * channels).order(ByteOrder.LITTLE_ENDIAN)
            for (index in 0 until size) {
                val value: Double = loudness * 32_000 * sin(x = 2 * PI * hz * (part * size + index) / rate)
                repeat(times = channels) { buffer.putShort(value.toInt().toShort()) }
            }
            into.feed(buffer = buffer, bytes = buffer.capacity(), channels = channels, rate = rate)
            now += 10_000_000
        }
    }

    private fun loudest(level: SoundLevel): Int = level.bands.indices.maxBy { level.bands[it] }

    @Test
    fun aToneIsInItsBandFromLowToHigh() {
        val found: List<Int> = listOf(120.0, 400.0, 1_000.0, 2_500.0, 6_500.0).map { hz ->
            feed(hz = hz, loudness = 0.3)
            loudest(level = analyzer.level())
        }
        assertEquals(expected = found.sorted().distinct(), actual = found)
        assertTrue(actual = found.first() <= 2 && found.last() >= 14, message = "$found")
        assertEquals(expected = SoundLevel.BANDS, actual = analyzer.level().bands.size)
    }

    @Test
    fun aLouderSoundHasHigherValuesAndEachRateAndChannelCountGivesTheSameBand() {
        feed(hz = 1_000.0, loudness = 0.01)
        val quiet: SoundLevel = analyzer.level()
        feed(hz = 1_000.0, loudness = 0.5)
        val loud: SoundLevel = analyzer.level()
        assertTrue(actual = loud.bands.max() > quiet.bands.max() && loud.speech > quiet.speech)
        assertTrue(actual = loud.bands.all { it in 0f..1f } && loud.speech in 0f..1f)
        feed(hz = 1_000.0, loudness = 0.5, rate = 16_000, channels = 2)
        assertEquals(expected = loudest(level = loud), actual = loudest(level = analyzer.level()))
    }

    @Test
    fun noSpeechSilenceAndAnOldSoundGiveNoStrength() {
        speech = false
        feed(hz = 300.0, loudness = 0.5)
        assertEquals(expected = 0f, actual = analyzer.level().speech)
        assertTrue(actual = analyzer.level().bands.max() > 0f)
        speech = true
        feed(hz = 300.0, loudness = 0.0)
        assertEquals(expected = 0f, actual = analyzer.level().speech)
        assertEquals(expected = 0f, actual = analyzer.level().bands.max())
        feed(hz = 300.0, loudness = 0.5)
        now += 300_000_000
        assertEquals(expected = 0f, actual = analyzer.level().bands.max())
    }

    @Test
    fun aQuietMicrophoneGivesAClearStrengthOfSpeech() {
        val microphone = SoundAnalyzer(isSpeech = { speech }, range = MICROPHONE_SPEECH_RANGE, clock = { now })
        // A sine with this amplitude has a loudness of about -45 dB, as speech on the raw audio of a phone.
        feed(hz = 300.0, loudness = 0.008, into = microphone)
        assertTrue(actual = microphone.level().speech > 0.4f, message = "microphone: ${microphone.level().speech}")
        feed(hz = 300.0, loudness = 0.008)
        assertTrue(actual = analyzer.level().speech < 0.2f, message = "service: ${analyzer.level().speech}")
    }

    @Test
    fun theStrengthOfSpeechStaysForAShortTimeAfterTheDetectorFoundSpeech() {
        feed(hz = 300.0, loudness = 0.5)
        val found: Float = analyzer.level().speech
        assertTrue(actual = found > 0f)
        speech = false
        // The 200 ms of the next sound are in the hold time.
        feed(hz = 300.0, loudness = 0.5)
        assertEquals(expected = found, actual = analyzer.level().speech, absoluteTolerance = 0.01f)
        // After 400 ms without speech the hold time is over.
        feed(hz = 300.0, loudness = 0.5)
        assertEquals(expected = 0f, actual = analyzer.level().speech)
    }
}
