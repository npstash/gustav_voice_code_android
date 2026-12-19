package io.github.npstash.gustav.voicecode.background

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks that the values follow the sound smoothly and do not depend on the rate of the pictures. */
class FlameMotionTest {
    private fun frame(level: Float, speech: Float = 0f): SoundFrame =
        SoundFrame(bands = List(size = BAND_COUNT) { level }, speech = speech)

    @Test
    fun theWayUpIsFastAndTheWayDownIsSlow() {
        val up: Float = smooth(current = 0f, target = 1f, seconds = 0.1f)
        val down: Float = smooth(current = 1f, target = 0f, seconds = 0.1f)
        assertTrue(up > 0.9f, "after 100 ms the value is near the higher input: $up")
        assertTrue(down > 0.6f, "after 100 ms the value is still far from the lower input: $down")
        assertTrue(smooth(current = 1f, target = 0f, seconds = 1.5f) < 0.01f, "the value goes down in the end")
    }

    @Test
    fun oneStepDoesNotJump() {
        val first: Float = smooth(current = 0f, target = 1f, seconds = 1f / 30f)
        assertTrue(first > 0.3f && first < 0.8f, "one picture goes a part of the way: $first")
    }

    @Test
    fun theResultDoesNotDependOnTheRate() {
        for (target: Float in listOf(0f, 1f)) {
            val start: Float = 1f - target
            val one: Float = smooth(current = start, target = target, seconds = 0.2f)
            var many: Float = start
            repeat(times = 24) { many = smooth(current = many, target = target, seconds = 0.2f / 24f) }
            assertEquals(expected = one, actual = many, absoluteTolerance = 0.0005f)
        }
    }

    @Test
    fun theValueStaysBetweenTheOldValueAndTheInput() {
        var value: Float = 0.2f
        for (target: Float in listOf(1f, 0f, 0.7f, 0.1f, 5f, -3f, Float.NaN)) {
            val next: Float = smooth(current = value, target = target, seconds = 0.03f)
            val goal: Float = if (target.isNaN()) 0f else target.coerceIn(minimumValue = 0f, maximumValue = 1f)
            assertTrue(next in minOf(value, goal)..maxOf(value, goal), "$value to $target gave $next")
            value = next
        }
        assertEquals(expected = 0.5f, actual = smooth(current = 0.5f, target = 1f, seconds = 0f))
    }

    @Test
    fun theMotionFollowsTheBandsAndTheSpeech() {
        val motion = FlameMotion()
        val sound = SoundFrame(bands = List(size = BAND_COUNT) { index: Int -> if (index == 3) 1f else 0f }, speech = 0.5f)
        repeat(times = 30) { motion.advance(sound = sound, seconds = 1f / 30f) }
        assertEquals(expected = 1f, actual = motion.bands[3], absoluteTolerance = 0.01f)
        assertEquals(expected = 0f, actual = motion.bands[4])
        assertEquals(expected = 0.5f, actual = motion.speech, absoluteTolerance = 0.01f)
        assertEquals(expected = 1f, actual = motion.time, absoluteTolerance = 0.001f)

        motion.advance(sound = SoundFrame.Silence, seconds = 1f / 30f)
        assertTrue(motion.bands[3] > 0.8f, "the flame does not drop at once: ${motion.bands[3]}")
        repeat(times = 60) { motion.advance(sound = SoundFrame.Silence, seconds = 1f / 30f) }
        assertTrue(motion.bands[3] < 0.01f && motion.speech < 0.01f)
    }

    @Test
    fun aSoundWithTooFewBandsIsSilentInTheOtherBands() {
        val motion = FlameMotion()
        repeat(times = 10) { motion.advance(sound = SoundFrame(bands = listOf(1f, 1f), speech = 0f), seconds = 0.03f) }
        assertTrue(motion.bands[1] > 0.9f)
        assertEquals(expected = 0f, actual = motion.bands[2])
        assertEquals(expected = 0f, actual = motion.bands[BAND_COUNT - 1])
    }

    @Test
    fun aLongPauseIsOneShortStep() {
        val motion = FlameMotion()
        motion.advance(sound = frame(level = 0f), seconds = 3600f)
        assertEquals(expected = MAX_STEP_SECONDS, actual = motion.time)
    }

    @Test
    fun theCirclePulsesSlowlyWithoutSpeechAndFasterWithSpeech() {
        assertEquals(expected = 1, actual = pulses(speech = 0f, seconds = 5), message = "one slow pulse in 5 seconds")
        assertEquals(expected = 6, actual = pulses(speech = 1f, seconds = 5))
    }

    /** Counts how many times the pulse goes from the small side to the large side. */
    private fun pulses(speech: Float, seconds: Int): Int {
        val motion = FlameMotion()
        val sound: SoundFrame = frame(level = 0f, speech = speech)
        repeat(times = 60) { motion.advance(sound = sound, seconds = 1f / 30f) }
        var count: Int = 0
        var before: Float = motion.pulse
        repeat(times = seconds * 30) {
            motion.advance(sound = sound, seconds = 1f / 30f)
            assertTrue(abs(motion.pulse - before) < 0.35f, "the pulse does not jump")
            if (before < 0f && motion.pulse >= 0f) count++
            before = motion.pulse
        }
        return count
    }

    @Test
    fun resetGivesTheStateWithoutSound() {
        val motion = FlameMotion()
        repeat(times = 10) { motion.advance(sound = frame(level = 1f, speech = 1f), seconds = 0.03f) }
        motion.reset()
        assertTrue(motion.bands.all { value: Float -> value == 0f })
        assertEquals(expected = 0f, actual = motion.speech + motion.time + motion.pulse)
    }
}
