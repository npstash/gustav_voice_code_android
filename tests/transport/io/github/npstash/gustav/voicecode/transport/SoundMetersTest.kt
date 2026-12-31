package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SoundMetersTest {
    private var now: Long = 0
    private var starts: Int = 0
    private val bandMeter: BandMeter = BandMeter(clock = { now })
    private val speechMeter: SpeechMeter = SpeechMeter(clock = { now }, onStart = { starts += 1 })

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
    fun theFirstSoundAndEachSoundAfterASilenceIsAStart() {
        feed(hz = 300.0, loudness = 0.0)
        assertEquals(expected = 0, actual = starts)
        feed(hz = 300.0, loudness = 0.5)
        assertEquals(expected = 1, actual = starts)
        // More sound is no new start, and a quiet sound is no sound.
        feed(hz = 500.0, loudness = 0.5)
        feed(hz = 500.0, loudness = 0.001)
        assertEquals(expected = 1, actual = starts)
        feed(hz = 300.0, loudness = 0.5)
        assertEquals(expected = 2, actual = starts)
    }

    @Test
    fun aShortPauseInTheSoundIsNoNewStart() {
        val steps = SoundStarts(onStart = { starts += 1 })
        steps.take(strength = 0.8f)
        repeat(times = 4) { steps.take(strength = 0f) }
        steps.take(strength = 0.8f)
        assertEquals(expected = 1, actual = starts)
        repeat(times = 5) { steps.take(strength = 0f) }
        steps.take(strength = 0.8f)
        assertEquals(expected = 2, actual = starts)
    }

    @Test
    fun theServiceGivesEachStartOfItsSoundWithItsTime() = runTest {
        var clock: Duration = 10.seconds
        val sounds = Sounds(now = { clock })
        val given: MutableList<Duration> = mutableListOf()
        val job: Job = backgroundScope.launch { sounds.serviceSoundStarts.collect { given += it } }
        runCurrent()
        val buffer: ByteBuffer = ByteBuffer.allocate(640).order(ByteOrder.LITTLE_ENDIAN)
        for (index in 0 until 320) {
            buffer.putShort((16_000 * sin(x = 2 * PI * 300.0 * index / 16_000)).toInt().toShort())
        }
        sounds.onService(data = buffer.array(), channels = 1, rate = 16_000)
        runCurrent()
        // The time is the end of the first step with the sound.
        assertEquals(expected = listOf(10.seconds), actual = given)
        clock = 11.seconds
        sounds.onService(data = buffer.array(), channels = 1, rate = 16_000)
        runCurrent()
        assertEquals(expected = 1, actual = given.size)
        job.cancel()
    }

    @Test
    fun anUnsupportedRateGivesSilence() {
        feed(hz = 1_000.0, loudness = 0.5, rate = 44_100)
        assertEquals(expected = SoundLevel.Silence.bands, actual = bandMeter.bands())
        assertEquals(expected = 0f, actual = speechMeter.strength())
    }
}
