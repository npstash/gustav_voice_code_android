package io.github.npstash.gustav.voicecode.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.PowerManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/**
 * The wait in milliseconds after a picture. The next picture comes with the first display frame after it.
 * This gives about 30 pictures in one second on a display with 60, 90 or 120 frames in one second.
 */
internal const val FRAME_WAIT_MILLIS: Long = 25L

private const val NANOS_IN_SECOND: Float = 1_000_000_000f

/**
 * Draws the plain area in `color`, the circle in the tone of `circle` and the flames in the colours of `flames`. It reads `color`, `circle` and `sound` outside of the composition.
 * It draws only the plain colour if `moving` is false, in the power saving mode, or if the device refuses the program.
 */
@Composable
internal fun FlamesBackground(
    color: State<Color>,
    circle: State<Color>,
    flames: FlameStyle,
    moving: Boolean,
    sound: () -> SoundFrame,
    modifier: Modifier,
) {
    val shader: RuntimeShader? = remember(flames) { compileFlameShader(source = flameShaderSource(style = flames)) }
    val paint: Paint = remember(shader) { Paint().apply { setShader(shader) } }
    val motion: FlameMotion = remember { FlameMotion() }
    val uniforms: FlameUniforms = remember { FlameUniforms() }
    val picture: MutableLongState = remember { mutableLongStateOf(value = 0L) }
    val powerSaving: Boolean by rememberPowerSaveMode()
    val latestSound: () -> SoundFrame by rememberUpdatedState(newValue = sound)
    val active: Boolean = moving && !powerSaving && shader != null

    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        motion.reset()
        var last: Long = Long.MIN_VALUE
        while (true) {
            // The frame clock stops while the view is not in a started state. Then this loop waits here.
            withFrameNanos { now: Long ->
                val seconds: Float = if (last == Long.MIN_VALUE) 0f else (now - last) / NANOS_IN_SECOND
                last = now
                motion.advance(sound = latestSound(), seconds = seconds)
                picture.longValue = now
            }
            delay(timeMillis = FRAME_WAIT_MILLIS)
        }
    }

    Box(
        modifier = modifier.fillMaxSize().drawBehind {
            val base: Color = color.value
            val canvas: Canvas = drawContext.canvas.nativeCanvas
            // A canvas without hardware acceleration refuses the program, e.g. when a tool copies the view into a bitmap.
            if (!active || !canvas.isHardwareAccelerated) {
                drawRect(color = base)
            } else {
                // This read draws the next picture without a new composition.
                picture.longValue
                uniforms.apply(
                    shader = shader,
                    width = size.width,
                    height = size.height,
                    argb = base.toArgb(),
                    motion = motion,
                    circleArgb = circle.value.toArgb(),
                )
                canvas.drawRect(0f, 0f, size.width, size.height, paint)
            }
        },
    )
}

/** Gives the state of the power saving mode of the device and follows its changes. */
@Composable
private fun rememberPowerSaveMode(): State<Boolean> {
    val context: Context = LocalContext.current.applicationContext
    val power: PowerManager? = remember(context) { context.getSystemService(PowerManager::class.java) }
    val state: MutableState<Boolean> = remember(power) { mutableStateOf(value = power?.isPowerSaveMode == true) }
    DisposableEffect(context, power) {
        val receiver: BroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(received: Context?, intent: Intent?) {
                state.value = power?.isPowerSaveMode == true
            }
        }
        context.registerReceiver(
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        state.value = power?.isPowerSaveMode == true
        onDispose { context.unregisterReceiver(receiver) }
    }
    return state
}
