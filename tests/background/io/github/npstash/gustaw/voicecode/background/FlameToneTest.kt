package io.github.npstash.gustaw.voicecode.background

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks the colour of a point: the tone of the base colour, and a glow that keeps white text readable. */
class FlameToneTest {
    private fun glow(rgb: List<Float>, energy: Float): List<Float> =
        rgb.map { channel: Float -> glowChannel(channel = channel, maxChannel = rgb.max(), energy = energy) }

    @Test
    fun noEnergyGivesTheBaseColour() {
        for (color: Int in baseColors) {
            assertEquals(expected = channels(argb = color), actual = glow(rgb = channels(argb = color), energy = 0f))
        }
    }

    @Test
    fun whiteTextIsReadableOnTheBrightestPoint() {
        for (color: Int in baseColors) {
            val contrast: Double = whiteContrast(rgb = glow(rgb = channels(argb = color), energy = 1f))
            assertTrue(contrast >= 3.0, "contrast ${"%.2f".format(contrast)} of ${Integer.toHexString(color)}")
        }
    }

    @Test
    fun moreEnergyIsBrighterAndKeepsTheHue() {
        for (color: Int in baseColors) {
            val base: List<Float> = channels(argb = color)
            val half: List<Float> = glow(rgb = base, energy = 0.5f)
            val full: List<Float> = glow(rgb = base, energy = 1f)
            assertTrue(luminance(rgb = half) > luminance(rgb = base) && luminance(rgb = full) > luminance(rgb = half))
            assertEquals(expected = full, actual = glow(rgb = base, energy = 7f), message = "the energy has a limit")
            // The same factor on each channel keeps the hue and the saturation.
            val factor: Float = full[0] / base[0]
            for (index: Int in 1..2) {
                assertEquals(expected = factor, actual = full[index] / base[index], absoluteTolerance = 0.001f)
            }
        }
    }

    @Test
    fun blackGetsAGreyGlow() {
        assertEquals(expected = listOf(GLOW_LIFT, GLOW_LIFT, GLOW_LIFT), actual = glow(rgb = listOf(0f, 0f, 0f), energy = 1f))
    }
}
