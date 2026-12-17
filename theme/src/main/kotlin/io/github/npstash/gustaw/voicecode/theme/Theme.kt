package io.github.npstash.gustaw.voicecode.theme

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
data class SignalColors(
    val positive: Color,
    val caution: Color,
    /** The microphone is open. */
    val open: Color,
    /** The voice is on, and the audio device in use. */
    val active: Color,
    /** The text and the icons on the colours `open` and `active`. */
    val onSignal: Color,
)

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

private val signals: SignalColors = SignalColors(
    positive = Color(Tokens.colorPositive),
    caution = Color(Tokens.colorCaution),
    open = Color(Tokens.colorOpen),
    active = Color(Tokens.colorActive),
    onSignal = Color(Tokens.colorOnSignal),
)

/** The colours of the background of the view Conversation. */
object ToneColors {
    val green: Color = Color(Tokens.colorToneGreen)
    val red: Color = Color(Tokens.colorToneRed)
    val orange: Color = Color(Tokens.colorToneOrange)
    val blue: Color = Color(Tokens.colorToneBlue)
    val gray: Color = Color(Tokens.colorToneGray)
    val dark: Color = Color(Tokens.colorToneDark)
}

private val typography: Typography = Typography(
    titleLarge = TextStyle(fontSize = Tokens.fontSizeTitle.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = Tokens.fontSizeBody.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = Tokens.fontSizeBody.sp),
    bodyMedium = TextStyle(fontSize = Tokens.fontSizeLabel.sp),
    bodySmall = TextStyle(fontSize = Tokens.fontSizeSmall.sp),
    labelLarge = TextStyle(fontSize = Tokens.fontSizeLabel.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = Tokens.fontSizeSmall.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = Tokens.fontSizeSmall.sp),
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
