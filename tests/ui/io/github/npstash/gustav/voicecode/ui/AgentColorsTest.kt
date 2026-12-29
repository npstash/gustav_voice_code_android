package io.github.npstash.gustav.voicecode.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.github.npstash.gustav.voicecode.theme.AgentColors
import io.github.npstash.gustav.voicecode.theme.ToneColors
import kotlin.test.Test
import kotlin.test.assertTrue

/** Checks that the colour of each state of the agent is readable on each tone of the background. */
class AgentColorsTest {
    private val agentColors: Map<String, Color> = mapOf(
        "idle" to AgentColors.idle,
        "working" to AgentColors.working,
        "stopped" to AgentColors.stopped,
        "other" to AgentColors.other,
    )
    private val tones: Map<String, Color> = mapOf(
        "green" to ToneColors.green.circle,
        "lime" to ToneColors.lime.circle,
        "red" to ToneColors.red.circle,
        "orange" to ToneColors.orange.circle,
        "blue" to ToneColors.blue.circle,
        "gray" to ToneColors.gray.circle,
        "dark" to ToneColors.dark.circle,
    )

    private fun contrast(text: Color, background: Color): Float =
        (maxOf(text.luminance(), background.luminance()) + 0.05f) / (minOf(text.luminance(), background.luminance()) + 0.05f)

    @Test
    fun eachAgentColourHasAContrastOfAtLeastThreeOnEachTone() {
        for ((state: String, color: Color) in agentColors) {
            for ((tone: String, background: Color) in tones) {
                val value: Float = contrast(text = color, background = background)
                assertTrue(value >= 3f, "contrast ${"%.2f".format(value)} of $state on $tone")
            }
        }
    }
}
