package io.github.npstash.gustav.voicecode.background

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** The time in seconds in which a value goes most of the way up to a higher input. */
internal const val ATTACK_SECONDS: Float = 0.04f

/** The time in seconds in which a value goes most of the way down to a lower input. */
internal const val RELEASE_SECONDS: Float = 0.30f

/** The pulses of the circle in one second without speech. */
internal const val IDLE_PULSE_HZ: Float = 0.2f

/** The pulses of the circle in one second that the full speech adds. */
internal const val SPEECH_PULSE_HZ: Float = 1.0f

/** The longest step in seconds. A longer pause between two pictures does not make a jump. */
internal const val MAX_STEP_SECONDS: Float = 0.1f

private const val TWO_PI: Float = (2.0 * PI).toFloat()

/**
 * Moves `current` to `target` for a step of `seconds`. The way up is fast and the way down is slow.
 * Two short steps give the same result as one step of the same total time.
 */
internal fun smooth(current: Float, target: Float, seconds: Float): Float {
    val goal: Float = if (target.isNaN()) 0f else target.coerceIn(minimumValue = 0f, maximumValue = 1f)
    if (seconds <= 0f) return current
    val constant: Float = if (goal > current) ATTACK_SECONDS else RELEASE_SECONDS
    val part: Float = 1f - exp(-seconds / constant)
    return current + (goal - current) * part
}

/**
 * The values that change from picture to picture. They follow the sound smoothly.
 * The class does not use the Android platform and does not depend on the rate of the pictures.
 */
internal class FlameMotion {
    /** The smooth energy of each band. */
    val bands: FloatArray = FloatArray(size = BAND_COUNT)

    /** The smooth strength of the speech. */
    var speech: Float = 0f
        private set

    /** The time in seconds that moves the flames. */
    var time: Float = 0f
        private set

    /** The position of the circle in its pulse, from -1 (small) to 1 (large). */
    var pulse: Float = 0f
        private set

    private var phase: Float = 0f

    /** Moves each value by a step of `seconds` to the values of `sound`. */
    fun advance(sound: SoundFrame, seconds: Float) {
        val step: Float = if (seconds.isNaN()) 0f else seconds.coerceIn(minimumValue = 0f, maximumValue = MAX_STEP_SECONDS)
        val inputs: List<Float> = sound.bands
        for (index: Int in 0 until BAND_COUNT) {
            val target: Float = if (index < inputs.size) inputs[index] else 0f
            bands[index] = smooth(current = bands[index], target = target, seconds = step)
        }
        speech = smooth(current = speech, target = sound.speech, seconds = step)
        time += step
        phase = (phase + step * TWO_PI * (IDLE_PULSE_HZ + SPEECH_PULSE_HZ * speech)) % TWO_PI
        pulse = sin(phase)
    }

    /** Sets each value to the state without sound. */
    fun reset() {
        bands.fill(element = 0f)
        speech = 0f
        time = 0f
        phase = 0f
        pulse = 0f
    }
}
