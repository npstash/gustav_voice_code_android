package io.github.npstash.gustav.voicecode.ui

import android.graphics.RuntimeShader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.nativeCanvas
import io.github.npstash.gustav.voicecode.theme.BoxLook
import io.github.npstash.gustav.voicecode.theme.Design
import kotlin.math.roundToInt

/**
 * The program that draws the dots around a rounded rectangle, outside of its contour. The dots have the grid of the
 * buttons: each dot has eight empty places around it. They fade from the contour to the distance `reach`.
 */
internal const val GLOW_SHADER_SOURCE: String = """
    uniform float2 size;
    uniform float radius;
    uniform float reach;
    uniform float side;
    uniform float4 tint;

    half4 main(float2 xy) {
        float2 cell = floor(xy / side);
        if (mod(cell.x, 2.0) + mod(cell.y, 2.0) > 0.5) {
            return half4(0.0);
        }
        float2 q = abs((cell + 0.5) * side - 0.5 * size) - (0.5 * size - radius);
        float distance = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
        if (distance < 0.0 || distance > reach) {
            return half4(0.0);
        }
        float alpha = tint.a * (1.0 - distance / reach);
        return half4(half3(tint.rgb * alpha), alpha);
    }
"""

private fun compileGlow(): RuntimeShader? =
    try {
        RuntimeShader(GLOW_SHADER_SOURCE)
    } catch (_: RuntimeException) {
        null
    }

/** Draws a glow of dots that starts at the contour of the part and goes outwards. The part itself gets no line. */
@Composable
internal fun Modifier.dottedGlow(look: BoxLook): Modifier {
    val shader: RuntimeShader? = remember { compileGlow() }
    val brush: ShaderBrush? = remember(shader) { shader?.let { ShaderBrush(shader = it) } }
    return this.drawBehind {
        // A canvas without hardware acceleration refuses the program.
        if (shader != null && brush != null && drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            val reach: Float = look.glowReach.toPx()
            shader.setFloatUniform("size", floatArrayOf(size.width, size.height))
            shader.setFloatUniform("radius", floatArrayOf(look.radius.toPx()))
            shader.setFloatUniform("reach", floatArrayOf(reach))
            shader.setFloatUniform("side", floatArrayOf(Design.dotSize.toPx().roundToInt().coerceAtLeast(minimumValue = 1).toFloat()))
            shader.setFloatUniform("tint", floatArrayOf(look.glow.red, look.glow.green, look.glow.blue, look.glow.alpha))
            drawRect(
                brush = brush,
                topLeft = Offset(x = -reach, y = -reach),
                size = Size(width = size.width + 2 * reach, height = size.height + 2 * reach),
            )
        }
    }
}
