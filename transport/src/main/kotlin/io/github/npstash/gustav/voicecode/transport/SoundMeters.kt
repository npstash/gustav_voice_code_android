package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val RATE: Int = 16_000

/** The samples of one step: 20 ms. */
private const val STEP: Int = 320
private const val WINDOW: Int = 512
private const val LOWEST_HZ: Double = 80.0
private const val HIGHEST_HZ: Double = 7_600.0

/** The range of the loudness that the picture shows, in decibels below the maximum. */
private const val BAND_FLOOR_DB: Double = -70.0
private const val BAND_TOP_DB: Double = -20.0
private const val SPEECH_FLOOR_DB: Double = -50.0
private const val SPEECH_TOP_DB: Double = -15.0

/** A sound that is older than this is over. */
private const val STALE_NANOS: Long = 200_000_000

/** The strength of speech from which a step has sound, and the steps without sound before a start of a sound. */
private const val START_LEVEL: Float = 0.15f
private const val QUIET_STEPS: Int = 5

private const val FULL_SCALE: Float = 32_768f

private fun decibels(power: Double): Double = 20 * log10(x = sqrt(x = power) + 1e-9)

private fun scale(db: Double, floor: Double, top: Double): Float = ((db - floor) / (top - floor)).coerceIn(0.0, 1.0).toFloat()

/**
 * Cuts 16-bit samples into steps of 20 ms at 16 kHz and gives each step to `onStep`.
 * The rate must be a multiple of 16 kHz. Each other rate gives no step. One audio thread feeds it.
 */
private class Steps(private val onStep: (ShortArray) -> Unit) {
    private val step: ShortArray = ShortArray(size = STEP)
    private var filled: Int = 0
    private var sum: Int = 0
    private var summed: Int = 0

    fun feed(buffer: ByteBuffer, bytes: Int, channels: Int, rate: Int) {
        if (channels < 1 || rate < RATE || rate % RATE != 0) {
            return
        }
        val samples: ByteBuffer = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val join: Int = rate / RATE
        var at = 0
        while (at + 1 < minOf(bytes, samples.capacity())) {
            sum += samples.getShort(at)
            at += 2 * channels
            summed += 1
            if (summed == join) {
                take(sample = (sum / join).toShort())
                sum = 0
                summed = 0
            }
        }
    }

    private fun take(sample: Short) {
        step[filled] = sample
        filled += 1
        if (filled == STEP) {
            filled = 0
            onStep(step)
        }
    }
}

/** The last value and its time. The main thread reads it; after STALE_NANOS it gives `silence`. */
private class Latest<T>(private val silence: T, private val clock: () -> Long) {
    private class Timed<T>(val value: T, val at: Long)

    @Volatile
    private var last: Timed<T>? = null

    fun set(value: T) {
        last = Timed(value = value, at = clock())
    }

    fun get(): T {
        val timed: Timed<T> = last ?: return silence
        return if (clock() - timed.at > STALE_NANOS) silence else timed.value
    }
}

/** Makes the energy in 16 frequency bands of a sound, for the flames. It keeps no audio but the last window. */
internal class BandMeter(clock: () -> Long = System::nanoTime) {
    private val latest: Latest<List<Float>> = Latest(silence = SoundLevel.Silence.bands, clock = clock)
    private val steps: Steps = Steps(onStep = { step -> take(step = step) })
    private val window: FloatArray = FloatArray(size = WINDOW)
    private val shape: FloatArray = FloatArray(size = WINDOW) { (0.5 - 0.5 * cos(x = 2 * PI * it / WINDOW)).toFloat() }
    private val real: FloatArray = FloatArray(size = WINDOW)
    private val imaginary: FloatArray = FloatArray(size = WINDOW)

    /** The first frequency line of each band, and the end of the last one. */
    private val edges: IntArray = IntArray(size = SoundLevel.BANDS + 1).also { edges ->
        for (band in edges.indices) {
            val hz: Double = LOWEST_HZ * (HIGHEST_HZ / LOWEST_HZ).pow(x = band.toDouble() / SoundLevel.BANDS)
            val line: Int = (hz * WINDOW / RATE).toInt()
            edges[band] = if (band == 0) maxOf(1, line) else maxOf(edges[band - 1] + 1, line)
        }
    }

    /** The energy of each band from 0 to 1, the lowest band first. */
    fun bands(): List<Float> = latest.get()

    fun feed(buffer: ByteBuffer, bytes: Int, channels: Int, rate: Int): Unit =
        steps.feed(buffer = buffer, bytes = bytes, channels = channels, rate = rate)

    private fun take(step: ShortArray) {
        window.copyInto(destination = window, destinationOffset = 0, startIndex = STEP)
        for (index in 0 until STEP) {
            window[WINDOW - STEP + index] = step[index] / FULL_SCALE
        }
        for (index in 0 until WINDOW) {
            real[index] = window[index] * shape[index]
            imaginary[index] = 0f
        }
        transform()
        latest.set(
            value = List(size = SoundLevel.BANDS) { band ->
                var power = 0.0
                for (line in edges[band] until edges[band + 1]) {
                    power += (real[line] * real[line] + imaginary[line] * imaginary[line]).toDouble()
                }
                // A full sine gives a line with a quarter of the window, because of the shape of the window.
                scale(db = decibels(power = power / (WINDOW / 4.0).pow(n = 2)), floor = BAND_FLOOR_DB, top = BAND_TOP_DB)
            },
        )
    }

    /** The fast Fourier transform of the window, in place. */
    private fun transform() {
        var swap = 0
        for (index in 1 until WINDOW) {
            var bit: Int = WINDOW shr 1
            while (swap and bit != 0) {
                swap = swap xor bit
                bit = bit shr 1
            }
            swap = swap xor bit
            if (index < swap) {
                real[index] = real[swap].also { real[swap] = real[index] }
            }
        }
        var size = 2
        while (size <= WINDOW) {
            val angle: Double = -2 * PI / size
            for (start in 0 until WINDOW step size) {
                for (offset in 0 until size / 2) {
                    val turnReal: Float = cos(x = angle * offset).toFloat()
                    val turnImaginary: Float = sin(x = angle * offset).toFloat()
                    val low: Int = start + offset
                    val high: Int = low + size / 2
                    val partReal: Float = real[high] * turnReal - imaginary[high] * turnImaginary
                    val partImaginary: Float = real[high] * turnImaginary + imaginary[high] * turnReal
                    real[high] = real[low] - partReal
                    imaginary[high] = imaginary[low] - partImaginary
                    real[low] += partReal
                    imaginary[low] += partImaginary
                }
            }
            size *= 2
        }
    }
}

/**
 * Finds each start of a sound: a step with sound after QUIET_STEPS steps without sound. The first step with sound
 * is a start too.
 */
internal class SoundStarts(private val onStart: () -> Unit) {
    private var quiet: Int = QUIET_STEPS

    fun take(strength: Float) {
        if (strength >= START_LEVEL) {
            if (quiet >= QUIET_STEPS) {
                onStart()
            }
            quiet = 0
        } else if (quiet < QUIET_STEPS) {
            quiet += 1
        }
    }
}

/**
 * Makes the strength of speech from the loudness of each step, for the circle. `onStart` gets each start of a
 * sound after a silence, on the thread of the audio, at the end of its first step.
 */
internal class SpeechMeter(clock: () -> Long = System::nanoTime, onStart: () -> Unit = {}) {
    private val latest: Latest<Float> = Latest(silence = 0f, clock = clock)
    private val steps: Steps = Steps(onStep = { step -> take(step = step) })
    private val starts: SoundStarts = SoundStarts(onStart = onStart)

    /** The strength of speech from 0 to 1. */
    fun strength(): Float = latest.get()

    fun feed(buffer: ByteBuffer, bytes: Int, channels: Int, rate: Int): Unit =
        steps.feed(buffer = buffer, bytes = bytes, channels = channels, rate = rate)

    private fun take(step: ShortArray) {
        var power = 0.0
        for (sample in step) {
            power += (sample / FULL_SCALE).toDouble().pow(n = 2)
        }
        val strength: Float = scale(db = decibels(power = power / STEP), floor = SPEECH_FLOOR_DB, top = SPEECH_TOP_DB)
        latest.set(value = strength)
        starts.take(strength = strength)
    }
}
