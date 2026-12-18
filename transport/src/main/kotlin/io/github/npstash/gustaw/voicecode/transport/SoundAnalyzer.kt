package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.SoundLevel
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
internal const val STEP: Int = 320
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

/**
 * Makes the level of a sound for the picture: the energy in 16 frequency bands and, if `speech` is true, the
 * strength of the speech. Without `speech`, the strength is 0. It keeps no audio but the last window.
 * One audio thread feeds it, and the main thread reads the last level.
 */
internal class SoundAnalyzer(
    private val speech: Boolean,
    private val clock: () -> Long = System::nanoTime,
) {
    private class Timed(val level: SoundLevel, val at: Long)

    @Volatile
    private var last: Timed? = null
    private val step: ShortArray = ShortArray(size = STEP)
    private var filled: Int = 0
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
    private var sum: Int = 0
    private var summed: Int = 0

    fun level(): SoundLevel {
        val timed: Timed = last ?: return SoundLevel.Silence
        return if (clock() - timed.at > STALE_NANOS) SoundLevel.Silence else timed.level
    }

    /** Takes 16-bit samples with a rate that is a multiple of 16 kHz. Each other rate gives no level. */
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
        if (filled < STEP) {
            return
        }
        filled = 0
        window.copyInto(destination = window, destinationOffset = 0, startIndex = STEP)
        for (index in 0 until STEP) {
            window[WINDOW - STEP + index] = step[index] / FULL_SCALE
        }
        last = Timed(level = SoundLevel(bands = bands(), speech = if (speech) strength() else 0f), at = clock())
    }

    /** The loudness of the last step. */
    private fun strength(): Float {
        var power = 0.0
        for (sample in step) {
            power += (sample / FULL_SCALE).toDouble().pow(n = 2)
        }
        return scale(db = decibels(power = power / STEP), floor = SPEECH_FLOOR_DB, top = SPEECH_TOP_DB)
    }

    private fun bands(): List<Float> {
        for (index in 0 until WINDOW) {
            real[index] = window[index] * shape[index]
            imaginary[index] = 0f
        }
        transform()
        return List(size = SoundLevel.BANDS) { band ->
            var power = 0.0
            for (line in edges[band] until edges[band + 1]) {
                power += (real[line] * real[line] + imaginary[line] * imaginary[line]).toDouble()
            }
            // A full sine gives a line with a quarter of the window, because of the shape of the window.
            scale(db = decibels(power = power / (WINDOW / 4.0).pow(n = 2)), floor = BAND_FLOOR_DB, top = BAND_TOP_DB)
        }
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

    private fun decibels(power: Double): Double = 20 * log10(x = sqrt(x = power) + 1e-9)

    private fun scale(db: Double, floor: Double, top: Double): Float = ((db - floor) / (top - floor)).coerceIn(0.0, 1.0).toFloat()

    private companion object {
        const val FULL_SCALE: Float = 32_768f
    }
}
