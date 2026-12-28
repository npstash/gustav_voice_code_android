package io.github.npstash.gustav.voicecode.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The distances of the layout. */
object Spacing {
    val xs: Dp = Tokens.spacingXs.dp
    val s: Dp = Tokens.spacingS.dp
    val m: Dp = Tokens.spacingM.dp
    val l: Dp = Tokens.spacingL.dp
    val xl: Dp = Tokens.spacingXl.dp
}

/** The colours that the Material theme does not have. */
data class SignalColors(val caution: Color)

private val colors: ColorScheme = darkColorScheme(
    primary = Color(Tokens.colorPrimary),
    onPrimary = Color(Tokens.colorOnPrimary),
    primaryContainer = Color(Tokens.colorPrimaryContainer),
    onPrimaryContainer = Color(Tokens.colorOnPrimaryContainer),
    secondary = Color(Tokens.colorPrimary),
    onSecondary = Color(Tokens.colorOnPrimary),
    secondaryContainer = Color(Tokens.colorPrimaryContainer),
    onSecondaryContainer = Color(Tokens.colorOnPrimaryContainer),
    surfaceContainer = Color(Tokens.colorSurfaceVariant),
    background = Color(Tokens.colorBackground),
    onBackground = Color(Tokens.colorOnBackground),
    surface = Color(Tokens.colorSurface),
    onSurface = Color(Tokens.colorOnSurface),
    surfaceVariant = Color(Tokens.colorSurfaceVariant),
    onSurfaceVariant = Color(Tokens.colorOnSurfaceVariant),
    outline = Color(Tokens.colorOutline),
    error = Color(Tokens.colorError),
    onError = Color(Tokens.colorOnError),
)

private val signals: SignalColors = SignalColors(caution = Color(Tokens.colorCaution))

/** The colours of the state of the agent in the status line. */
object AgentColors {
    val idle: Color = Color(Tokens.colorAgentIdle)
    val working: Color = Color(Tokens.colorAgentWorking)
    val stopped: Color = Color(Tokens.colorAgentStopped)

    /** Another state, or no connection to the agent. */
    val other: Color = Color(Tokens.colorAgentOther)
}

/** The colours of the view Conversation in one state: its background, and the animated circle on it. */
data class ToneLook(val background: Color, val circle: Color)

object ToneColors {
    val green: ToneLook = ToneLook(background = Color(Tokens.backgroundToneGreenFill), circle = Color(Tokens.backgroundToneGreenCircle))
    val lime: ToneLook = ToneLook(background = Color(Tokens.backgroundToneLimeFill), circle = Color(Tokens.backgroundToneLimeCircle))
    val red: ToneLook = ToneLook(background = Color(Tokens.backgroundToneRedFill), circle = Color(Tokens.backgroundToneRedCircle))
    val orange: ToneLook = ToneLook(background = Color(Tokens.backgroundToneOrangeFill), circle = Color(Tokens.backgroundToneOrangeCircle))
    val blue: ToneLook = ToneLook(background = Color(Tokens.backgroundToneBlueFill), circle = Color(Tokens.backgroundToneBlueCircle))
    val gray: ToneLook = ToneLook(background = Color(Tokens.backgroundToneGrayFill), circle = Color(Tokens.backgroundToneGrayCircle))
    val dark: ToneLook = ToneLook(background = Color(Tokens.backgroundToneDarkFill), circle = Color(Tokens.backgroundToneDarkCircle))
}

private fun style(size: Float, weight: Int): TextStyle = TextStyle(fontSize = size.sp, fontWeight = FontWeight(weight = weight))

private val typography: Typography = Typography(
    titleLarge = style(size = Tokens.textTitleLargeSize, weight = Tokens.textTitleLargeWeight),
    titleMedium = style(size = Tokens.textTitleMediumSize, weight = Tokens.textTitleMediumWeight),
    bodyLarge = style(size = Tokens.textBodyLargeSize, weight = Tokens.textBodyLargeWeight),
    bodyMedium = style(size = Tokens.textBodyMediumSize, weight = Tokens.textBodyMediumWeight),
    bodySmall = style(size = Tokens.textBodySmallSize, weight = Tokens.textBodySmallWeight),
    labelLarge = style(size = Tokens.textLabelLargeSize, weight = Tokens.textLabelLargeWeight),
    labelMedium = style(size = Tokens.textLabelMediumSize, weight = Tokens.textLabelMediumWeight),
    labelSmall = style(size = Tokens.textLabelSmallSize, weight = Tokens.textLabelSmallWeight),
)

private val shapes: Shapes = Shapes(
    small = RoundedCornerShape(size = Tokens.radiusS.dp),
    medium = RoundedCornerShape(size = Tokens.radiusM.dp),
    large = RoundedCornerShape(size = Tokens.radiusL.dp),
)

/** The theme of the app: the design tokens as the Material theme of Compose. The app is always dark. */
@Composable
fun VoiceCodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes) {
        // Without a surface above it, a text has the colour for the background.
        CompositionLocalProvider(LocalContentColor provides colors.onBackground, content = content)
    }
}

/** The signal colours of the theme. */
val signalColors: SignalColors = signals
