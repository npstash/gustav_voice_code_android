package io.github.npstash.gustaw.voicecode.background

/** How much the full energy of the circle multiplies the base colour. */
internal const val GLOW_GAIN: Float = 0.80f

/** How much of the pure tone of the base colour the full energy adds. It makes the glow visible on a very dark colour. */
internal const val GLOW_LIFT: Float = 0.28f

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

/**
 * Gives one colour channel of a point with `energy` from 0 to 1. `maxChannel` is the largest channel of the base colour.
 * Each channel gets the same factor, thus the hue does not change. The shader uses the same formula.
 */
internal fun glowChannel(channel: Float, maxChannel: Float, energy: Float): Float {
    val tone: Float = if (maxChannel > 0.001f) channel / maxChannel else 1f
    val amount: Float = energy.coerceIn(minimumValue = 0f, maximumValue = 1f)
    return (channel + amount * (GLOW_GAIN * channel + GLOW_LIFT * tone)).coerceAtMost(maximumValue = 1f)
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
