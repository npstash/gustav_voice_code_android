package io.github.npstash.gustav.voicecode.background

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color

/** The time in milliseconds of the fade to a new base colour. */
internal const val COLOR_FADE_MILLIS: Int = 300

/** The number of frequency bands of a sound. */
const val BAND_COUNT: Int = 16

/**
 * The sound at one time. Each value is from 0 to 1.
 * `bands`: the energy of each of the BAND_COUNT frequency bands, the lowest one first.
 * `speech`: the strength of the speech, or 0 without speech.
 */
class SoundFrame(val bands: List<Float>, val speech: Float) {
    companion object {
        val Silence: SoundFrame = SoundFrame(bands = List(size = BAND_COUNT) { 0f }, speech = 0f)
    }
}

/** The backgrounds that the user can select. `id` is the value in the configuration. */
enum class BackgroundStyle(val id: String, val title: String) {
    Flames(id = "flames", title = "Flames"),
    Plain(id = "plain", title = "Plain"),
}

/**
 * Draws the background of a view. `color` is the base colour: a change of it fades.
 * `circle` is the colour from which the circle gets its tone and its brightness.
 * `flames` gives the look of the flames.
 * `moving`: false stops the picture. `sound` gives the latest sound: the background reads it for each picture.
 */
@Composable
fun VoiceBackground(
    style: BackgroundStyle,
    color: Color,
    flames: FlameStyle,
    moving: Boolean,
    sound: () -> SoundFrame,
    modifier: Modifier = Modifier,
    circle: Color = color,
) {
    // The views read this state only when they draw. Thus the fade causes no composition for each picture.
    val shown: State<Color> = animateColorAsState(
        targetValue = color,
        animationSpec = tween(durationMillis = COLOR_FADE_MILLIS, easing = LinearEasing),
        label = "background colour",
    )
    val shownCircle: State<Color> = animateColorAsState(
        targetValue = circle,
        animationSpec = tween(durationMillis = COLOR_FADE_MILLIS, easing = LinearEasing),
        label = "circle colour",
    )
    when (style) {
        BackgroundStyle.Flames -> FlamesBackground(
            color = shown,
            circle = shownCircle,
            flames = flames,
            moving = moving,
            sound = sound,
            modifier = modifier,
        )
        BackgroundStyle.Plain -> Box(modifier = modifier.fillMaxSize().drawBehind { drawRect(color = shown.value) })
    }
}
