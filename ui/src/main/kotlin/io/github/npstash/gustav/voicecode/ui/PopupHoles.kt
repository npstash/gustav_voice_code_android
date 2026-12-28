package io.github.npstash.gustav.voicecode.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.geometry.translate
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.toSize
import io.github.npstash.gustav.voicecode.theme.BoxLook
import io.github.npstash.gustav.voicecode.theme.Design

/** Identifies one part of a popup. */
internal class PopupPart

/** The places of the parts of the open popup with their corners, in the coordinates of the window. */
internal class PopupHoles {
    val parts: SnapshotStateMap<PopupPart, RoundRect> = mutableStateMapOf()
}

/** Does not draw the content where a part of a popup is: only the background of the app is visible through the popup. */
@Composable
internal fun Modifier.withHoles(holes: PopupHoles): Modifier {
    var origin: Offset by remember { mutableStateOf(Offset.Zero) }
    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawWithContent {
            val path: Path = Path()
            for (part in holes.parts.values) {
                path.addRoundRect(roundRect = part.translate(offset = -origin))
            }
            clipPath(path = path, clipOp = ClipOp.Difference) { this@drawWithContent.drawContent() }
        }
}

private val glowReach: Dp = maxOf(Design.ConversationPanel.look.glowReach, Design.CommandField.look.glowReach)

/** Dims the content behind an open popup. The layer is larger than the content, so that it does not cut the glow. */
internal fun Modifier.dimmed(dim: Boolean): Modifier = if (!dim) this else drawWithContent {
    drawIntoCanvas { canvas ->
        canvas.saveLayer(bounds = size.toRect().inflate(delta = 2 * glowReach.toPx()), paint = Paint().apply { alpha = Design.Popup.BEHIND_OPACITY })
        drawContent()
        canvas.restore()
    }
}

/** The look of a part of a popup: its glow and its fill. A touch between its entries does not close the popup. */
@Composable
internal fun Modifier.popupPart(holes: PopupHoles, look: BoxLook): Modifier {
    val part: PopupPart = remember { PopupPart() }
    val radius: Float = with(LocalDensity.current) { look.radius.toPx() }
    DisposableEffect(holes) { onDispose { holes.parts.remove(key = part) } }
    return this
        .onGloballyPositioned { place ->
            val size: Size = place.size.toSize()
            holes.parts[part] = RoundRect(rect = Rect(offset = place.positionInRoot(), size = size), cornerRadius = CornerRadius(radius))
        }
        .dottedGlow(look = look)
        .background(color = look.fill, shape = RoundedCornerShape(size = look.radius))
        .pointerInput(Unit) { detectTapGestures {} }
}
