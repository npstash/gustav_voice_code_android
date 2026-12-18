package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.SoundLevel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoundMetersTest {
    private var now: Long = 0
    private val bandMeter: BandMeter = BandMeter(clock = { now })
    private val speechMeter: SpeechMeter = SpeechMeter(clock = { now })

    /** 200 ms of a tone in buffers of 10 ms, to the two meters. */
    private fun feed(hz: Double, loudness: Double, rate: Int = 48_000, channels: Int = 1) {
        val size: Int = rate / 100
        for (part in 0 until 20) {
            val buffer: ByteBuffer = ByteBuffer.allocateDirect(size * 2 * channels).order(ByteOrder.LITTLE_ENDIAN)
            for (index in 0 until size) {
                val value: Double = loudness * 32_000 * sin(x = 2 * PI * hz * (part * size + index) / rate)
                repeat(times = channels) { buffer.putShort(value.toInt().toShort()) }
            }
            bandMeter.feed(buffer = buffer, bytes = buffer.capacity(), channels = channels, rate = rate)
            speechMeter.feed(buffer = buffer, bytes = buffer.capacity(), channels = channels, rate = rate)
        }
    }

    private fun loudest(bands: List<Float>): Int = bands.indices.maxBy { bands[it] }

    @Test
    fun aToneIsInItsBandFromLowToHigh() {
        val found: List<Int> = listOf(120.0, 400.0, 1_000.0, 2_500.0, 6_500.0).map { hz ->
            feed(hz = hz, loudness = 0.3)
            loudest(bands = bandMeter.bands())
        }
        assertEquals(expected = found.sorted().distinct(), actual = found)
        assertTrue(actual = found.first() <= 2 && found.last() >= 14, message = "$found")
        assertEquals(expected = SoundLevel.BANDS, actual = bandMeter.bands().size)
    }

    @Test
    fun aLouderSoundHasHigherValuesAndEachRateAndChannelCountGivesTheSameBand() {
        feed(hz = 1_000.0, loudness = 0.01)
        val quietBands: List<Float> = bandMeter.bands()
        val quietStrength: Float = speechMeter.strength()
        feed(hz = 1_000.0, loudness = 0.5)
        val loudBands: List<Float> = bandMeter.bands()
        val loudStrength: Float = speechMeter.strength()
        assertTrue(actual = loudBands.max() > quietBands.max() && loudStrength > quietStrength)
        assertTrue(actual = loudBands.all { it in 0f..1f } && loudStrength in 0f..1f)
        feed(hz = 1_000.0, loudness = 0.5, rate = 16_000, channels = 2)
        assertEquals(expected = loudest(bands = loudBands), actual = loudest(bands = bandMeter.bands()))
    }

    @Test
    fun silenceAndAnOldSoundGiveNothing() {
        feed(hz = 300.0, loudness = 0.0)
        assertEquals(expected = 0f, actual = bandMeter.bands().max())
        assertEquals(expected = 0f, actual = speechMeter.strength())
        feed(hz = 300.0, loudness = 0.5)
        assertTrue(actual = bandMeter.bands().max() > 0f && speechMeter.strength() > 0f)
        now += 300_000_000
        assertEquals(expected = 0f, actual = bandMeter.bands().max())
        assertEquals(expected = 0f, actual = speechMeter.strength())
    }

    @Test
    fun anUnsupportedRateGivesSilence() {
        feed(hz = 1_000.0, loudness = 0.5, rate = 44_100)
        assertEquals(expected = SoundLevel.Silence.bands, actual = bandMeter.bands())
        assertEquals(expected = 0f, actual = speechMeter.strength())
    }
}
