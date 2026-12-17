package io.github.npstash.gustaw.voicecode.background

/** How much the full energy multiplies the base colour. */
internal const val GLOW_GAIN: Float = 0.40f

/** How much of the pure tone of the base colour the full energy adds. It makes the glow visible on a very dark colour. */
internal const val GLOW_LIFT: Float = 0.08f

/**
 * Gives one colour channel of a point with `energy` from 0 to 1. `maxChannel` is the largest channel of the base colour.
 * Each channel gets the same factor, thus the hue does not change. The shader uses the same formula.
 */
internal fun glowChannel(channel: Float, maxChannel: Float, energy: Float): Float {
    val tone: Float = if (maxChannel > 0.001f) channel / maxChannel else 1f
    val amount: Float = energy.coerceIn(minimumValue = 0f, maximumValue = 1f)
    return (channel + amount * (GLOW_GAIN * channel + GLOW_LIFT * tone)).coerceAtMost(maximumValue = 1f)
}
