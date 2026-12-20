package io.github.npstash.gustav.voicecode.background

import kotlin.math.pow

/** The base colours of the app. */
internal val baseColors: List<Int> = listOf(0xFF11301F, 0xFF421D1D, 0xFF422C11, 0xFF112842, 0xFF1F2225, 0xFF080B0D, 0xFF34420F).map { it.toInt() }

/** Gives the red, green and blue channels of a colour, each from 0 to 1. */
internal fun channels(argb: Int): List<Float> = listOf(16, 8, 0).map { shift: Int -> ((argb shr shift) and 0xFF) / 255f }

/** Gives the relative luminance of a colour with channels from 0 to 1. */
internal fun luminance(rgb: List<Float>): Double {
    val linear: List<Double> = rgb.map { channel: Float ->
        val value: Double = channel.toDouble()
        if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]
}

/** Gives the contrast of white text against a colour. */
internal fun whiteContrast(rgb: List<Float>): Double = 1.05 / (luminance(rgb = rgb) + 0.05)
