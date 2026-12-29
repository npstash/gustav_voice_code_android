package io.github.npstash.gustav.voicecode.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import io.github.npstash.gustav.voicecode.theme.Design
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The time of one half of a blink. */
private const val BLINK_MILLIS: Int = 500

/** The circle behind a button: white, in an accent colour, or in a change between the two. */
internal sealed interface Circle {
    data object White : Circle

    data class Accent(val color: Color) : Circle

    data class Blinking(val color: Color) : Circle
}

/**
 * A button of the bar: an icon on a circle of dots, with an optional small mark at its lower edge.
 */
@Composable
internal fun RoundButton(
    icon: ImageVector,
    description: String,
    state: String?,
    circle: Circle,
    enabled: Boolean,
    onClick: () -> Unit,
    mark: String? = null,
    size: Dp = Design.RoundButton.size,
) {
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                alpha = if (enabled) 1f else Design.DISABLED_OPACITY
                // The other strategies cut the circle at the edge of the button.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(bounded = false, radius = size / 2),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = description
                state?.let { stateDescription = it }
            },
        contentAlignment = Alignment.Center,
    ) {
        when (circle) {
            is Circle.White -> Dots(color = Design.RoundButton.white, modifier = Modifier)
            is Circle.Accent -> Dots(color = circle.color, modifier = Modifier)
            is Circle.Blinking -> BlinkingDots(color = circle.color)
        }
        Icon(imageVector = icon, contentDescription = null, tint = Design.RoundButton.icon, modifier = Modifier.size(Design.RoundButton.iconSize))
        if (mark != null) {
            Text(text = mark, style = Design.RoundButton.mark, maxLines = 1, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun BlinkingDots(color: Color) {
    val level: State<Float> = rememberInfiniteTransition(label = "blink").animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = BLINK_MILLIS), repeatMode = RepeatMode.Reverse),
        label = "blink level",
    )
    Dots(color = color, modifier = Modifier.graphicsLayer {
            alpha = level.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
        })
}

/** Dots in a square grid. Each dot has eight empty places of its own size around it. The dots fade from the end of
 * the opaque core to the edge. */
@Composable
private fun Dots(color: Color, modifier: Modifier) {
    Box(
        modifier = modifier.requiredSize(Design.RoundButton.circleSize).drawWithCache {
            val radius: Float = this.size.minDimension / 2f
            val dot: Int = Design.dotSize.toPx().roundToInt().coerceAtLeast(minimumValue = 1)
            val count: Int = ceil(radius / (2 * dot)).toInt()
            val middle: Offset = Offset(x = this.size.width / 2f, y = this.size.height / 2f)
            val path: Path = Path()
            for (row in -count..count) {
                for (column in -count..count) {
                    val left: Float = (middle.x + column * 2 * dot - dot / 2f).roundToInt().toFloat()
                    val top: Float = (middle.y + row * 2 * dot - dot / 2f).roundToInt().toFloat()
                    path.addRect(rect = Rect(left = left, top = top, right = left + dot, bottom = top + dot))
                }
            }
            val brush: Brush = Brush.radialGradient(0f to color, Design.RoundButton.CORE to color, 1f to color.copy(alpha = 0f), center = middle, radius = radius)
            onDrawBehind { drawPath(path = path, brush = brush) }
        },
    )
}
