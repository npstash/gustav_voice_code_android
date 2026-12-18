package io.github.npstash.gustaw.voicecode.background

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Checks the colour of a point: the tone of the base colour, the colours of a flame, and that white text stays readable. */
class FlameToneTest {
    private fun glow(rgb: List<Float>, energy: Float): List<Float> {
        val limit: Float = glowLimit(red = rgb[0], green = rgb[1], blue = rgb[2])
        return rgb.map { channel: Float -> glowChannel(channel = channel, maxChannel = rgb.max(), limit = limit, energy = energy) }
    }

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
    fun halfOfTheEnergyGivesAStrongGlowOnEachBaseColour() {
        for (color: Int in baseColors) {
            val base: Double = luminance(rgb = channels(argb = color))
            val added: Double = luminance(rgb = glow(rgb = channels(argb = color), energy = 0.5f)) - base
            assertTrue(added > base * 3.5, "the glow adds $added to $base of ${Integer.toHexString(color)}")
        }
    }

    @Test
    fun theGlowRisesWithEachStepOfTheEnergyAndStaysBelowItsLimit() {
        for (color: Int in baseColors) {
            val base: List<Float> = channels(argb = color)
            val limit: Float = glowLimit(red = base[0], green = base[1], blue = base[2])
            val steps: List<Float> = List(size = 41) { index: Int -> glow(rgb = base, energy = index / 40f).max() }
            for (index: Int in 1 until steps.size) {
                assertTrue(steps[index] > steps[index - 1], "brighter at step $index of ${Integer.toHexString(color)}")
            }
            assertTrue(steps.last() <= limit, "the glow ${steps.last()} is not above the limit $limit")
        }
        // A colour that is brighter than its limit gets no glow.
        val bright: List<Float> = listOf(0.9f, 0.9f, 0.9f)
        assertEquals(expected = bright, actual = glow(rgb = bright, energy = 1f))
    }

    @Test
    fun blackGetsAGreyGlow() {
        assertEquals(expected = listOf(GLOW_LIFT, GLOW_LIFT, GLOW_LIFT), actual = glow(rgb = listOf(0f, 0f, 0f), energy = 1f))
    }

    @Test
    fun aFlameIsRedAtItsEdgeAndYellowInItsCore() {
        val edge: List<Float> = flameColor(heat = 0f)
        val core: List<Float> = flameColor(heat = 1f)
        assertEquals(expected = FLAME_EDGE_COLOR, actual = edge)
        assertEquals(expected = FLAME_CORE_COLOR, actual = core)
        assertEquals(expected = core, actual = flameColor(heat = 7f), message = "the heat has a limit")
        assertTrue(edge[0] > 0.4f && edge[0] < 0.5f && edge[1] < edge[0] * 0.2f && edge[2] < edge[0] * 0.2f, "red: $edge")
        assertTrue(core[0] > 0.55f && core[0] < 0.7f && core[1] > core[0] * 0.6f && core[2] < core[0] * 0.2f, "yellow: $core")
        // The colour goes from red to yellow: the part of green grows with the heat.
        val steps: List<List<Float>> = List(size = 21) { index: Int -> flameColor(heat = index / 20f) }
        for (index: Int in 1 until steps.size) {
            assertTrue(steps[index][1] / steps[index][0] >= steps[index - 1][1] / steps[index - 1][0], "more yellow at step $index")
        }
        // A flame is not bright: its luminance stays low at each heat.
        for (step: List<Float> in steps) {
            assertTrue(luminance(rgb = step) < 0.2, "not bright: $step")
        }
    }

    @Test
    fun whiteTextIsReadableOnEachColourOfAFlame() {
        for (index: Int in 0..100) {
            val contrast: Double = whiteContrast(rgb = flameColor(heat = index / 100f))
            assertTrue(contrast >= 3.1, "contrast ${"%.2f".format(contrast)} at the heat ${index / 100f}")
        }
    }
}
