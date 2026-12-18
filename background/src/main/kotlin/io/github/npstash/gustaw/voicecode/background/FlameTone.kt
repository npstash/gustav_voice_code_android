package io.github.npstash.gustaw.voicecode.background

import kotlin.math.exp
import kotlin.math.pow

/** How much the full energy of the circle multiplies the base colour. */
internal const val GLOW_GAIN: Float = 1.07f

/** How much of the pure tone of the base colour the full energy adds. It makes the glow visible on a very dark colour. */
internal const val GLOW_LIFT: Float = 0.375f

/** The lowest contrast of white text against a point of the glow. The part above 3 is for the steps of a display colour. */
internal const val GLOW_TEXT_CONTRAST: Double = 3.05

/** The part of the way from the base colour to the limit of the glow from which the glow rises more slowly. */
internal const val GLOW_KNEE: Float = 0.92f

/** The colour at the edge of a flame: red, green and blue, each from 0 to 1. */
internal val FLAME_EDGE_COLOR: List<Float> = listOf(0.44f, 0.056f, 0.024f)

/** The colour between the edge and the core of a flame. */
internal val FLAME_MIDDLE_COLOR: List<Float> = listOf(0.64f, 0.24f, 0.032f)

/** The colour in the core of a loud flame. A brighter yellow makes white text hard to read. */
internal val FLAME_CORE_COLOR: List<Float> = listOf(0.624f, 0.40f, 0.048f)

/** The heat at which a flame has the middle colour. */
internal const val FLAME_MIDDLE_HEAT: Float = 0.40f

/** The heat from which a flame has the core colour. */
internal const val FLAME_CORE_HEAT: Float = 0.85f

private fun linearLight(channel: Float): Double {
    val value: Double = channel.toDouble()
    return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
}

private fun whiteTextContrast(red: Float, green: Float, blue: Float): Double =
    1.05 / (0.2126 * linearLight(channel = red) + 0.7152 * linearLight(channel = green) + 0.0722 * linearLight(channel = blue) + 0.05)

/**
 * Gives the limit of the glow of a base colour: the largest value of its largest channel with which white text stays readable.
 * A brighter base colour gets less glow. The limit is not below the largest channel of the base colour.
 */
internal fun glowLimit(red: Float, green: Float, blue: Float): Float {
    val top: Float = maxOf(red, green, blue)
    val scale: Float = if (top > 0.001f) 1f / top else 0f
    val grey: Float = if (top > 0.001f) 0f else 1f
    var low: Float = top
    var high: Float = 1f
    repeat(times = 16) {
        val middle: Float = (low + high) / 2f
        val level: Float = middle * scale
        val contrast: Double = whiteTextContrast(
            red = red * level + grey * middle,
            green = green * level + grey * middle,
            blue = blue * level + grey * middle,
        )
        if (contrast >= GLOW_TEXT_CONTRAST) low = middle else high = middle
    }
    return low
}

/**
 * Gives one colour channel of a point with `energy` from 0 to 1. `maxChannel` is the largest channel of the base colour.
 * `limit` is the result of glowLimit for the base colour. The glow comes near to it smoothly and does not pass it.
 * Each channel gets the same factor, thus the hue does not change. The shader uses the same formula.
 */
internal fun glowChannel(channel: Float, maxChannel: Float, limit: Float, energy: Float): Float {
    val tone: Float = if (maxChannel > 0.001f) channel / maxChannel else 1f
    val amount: Float = energy.coerceIn(minimumValue = 0f, maximumValue = 1f)
    val room: Float = (limit - maxChannel).coerceAtLeast(minimumValue = 0f)
    val knee: Float = GLOW_KNEE * room
    val soft: Float = room - knee
    val wanted: Float = amount * (GLOW_GAIN * maxChannel + GLOW_LIFT)
    val over: Float = ((wanted - knee) / soft.coerceAtLeast(minimumValue = 0.0001f)).coerceAtMost(maximumValue = 30f)
    val added: Float = if (wanted <= knee) wanted else knee + soft * (1f - exp(-over))
    return (channel + added * tone).coerceAtMost(maximumValue = 1f)
}

private fun smoothStep(from: Float, to: Float, value: Float): Float {
    val part: Float = ((value - from) / (to - from)).coerceIn(minimumValue = 0f, maximumValue = 1f)
    return part * part * (3f - 2f * part)
}

/**
 * Gives the colour of a flame with `heat` from 0 (the edge) to 1 (the core of a loud flame).
 * The colour does not depend on the base colour. The shader uses the same formula.
 */
internal fun flameColor(heat: Float): List<Float> {
    val toMiddle: Float = smoothStep(from = 0f, to = FLAME_MIDDLE_HEAT, value = heat)
    val toCore: Float = smoothStep(from = FLAME_MIDDLE_HEAT, to = FLAME_CORE_HEAT, value = heat)
    return List(size = 3) { index: Int ->
        val outer: Float = FLAME_EDGE_COLOR[index] + (FLAME_MIDDLE_COLOR[index] - FLAME_EDGE_COLOR[index]) * toMiddle
        outer + (FLAME_CORE_COLOR[index] - outer) * toCore
    }
}
