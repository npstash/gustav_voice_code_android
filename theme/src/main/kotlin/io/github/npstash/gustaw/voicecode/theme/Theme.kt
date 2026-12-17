package io.github.npstash.gustaw.voicecode.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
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

private val lightColors: ColorScheme = lightColorScheme(
    primary = Color(Tokens.colorLightPrimary),
    onPrimary = Color(Tokens.colorLightOnPrimary),
    primaryContainer = Color(Tokens.colorLightPrimaryContainer),
    onPrimaryContainer = Color(Tokens.colorLightOnPrimaryContainer),
    secondary = Color(Tokens.colorLightPrimary),
    onSecondary = Color(Tokens.colorLightOnPrimary),
    secondaryContainer = Color(Tokens.colorLightPrimaryContainer),
    onSecondaryContainer = Color(Tokens.colorLightOnPrimaryContainer),
    surfaceContainer = Color(Tokens.colorLightSurfaceVariant),
    background = Color(Tokens.colorLightBackground),
    onBackground = Color(Tokens.colorLightOnBackground),
    surface = Color(Tokens.colorLightSurface),
    onSurface = Color(Tokens.colorLightOnSurface),
    surfaceVariant = Color(Tokens.colorLightSurfaceVariant),
    onSurfaceVariant = Color(Tokens.colorLightOnSurfaceVariant),
    outline = Color(Tokens.colorLightOutline),
    error = Color(Tokens.colorLightError),
    onError = Color(Tokens.colorLightOnError),
)

private val darkColors: ColorScheme = darkColorScheme(
    primary = Color(Tokens.colorDarkPrimary),
    onPrimary = Color(Tokens.colorDarkOnPrimary),
    primaryContainer = Color(Tokens.colorDarkPrimaryContainer),
    onPrimaryContainer = Color(Tokens.colorDarkOnPrimaryContainer),
    secondary = Color(Tokens.colorDarkPrimary),
    onSecondary = Color(Tokens.colorDarkOnPrimary),
    secondaryContainer = Color(Tokens.colorDarkPrimaryContainer),
    onSecondaryContainer = Color(Tokens.colorDarkOnPrimaryContainer),
    surfaceContainer = Color(Tokens.colorDarkSurfaceVariant),
    background = Color(Tokens.colorDarkBackground),
    onBackground = Color(Tokens.colorDarkOnBackground),
    surface = Color(Tokens.colorDarkSurface),
    onSurface = Color(Tokens.colorDarkOnSurface),
    surfaceVariant = Color(Tokens.colorDarkSurfaceVariant),
    onSurfaceVariant = Color(Tokens.colorDarkOnSurfaceVariant),
    outline = Color(Tokens.colorDarkOutline),
    error = Color(Tokens.colorDarkError),
    onError = Color(Tokens.colorDarkOnError),
)

private val lightSignals: SignalColors = SignalColors(
    positive = Color(Tokens.colorLightPositive),
    caution = Color(Tokens.colorLightCaution),
    open = Color(Tokens.colorLightOpen),
    active = Color(Tokens.colorLightActive),
    onSignal = Color(Tokens.colorLightOnSignal),
)

private val darkSignals: SignalColors = SignalColors(
    positive = Color(Tokens.colorDarkPositive),
    caution = Color(Tokens.colorDarkCaution),
    open = Color(Tokens.colorDarkOpen),
    active = Color(Tokens.colorDarkActive),
    onSignal = Color(Tokens.colorDarkOnSignal),
)

private val localSignals = staticCompositionLocalOf { lightSignals }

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

/** The theme of the app: the design tokens as the Material theme of Compose. */
@Composable
fun VoiceCodeTheme(content: @Composable () -> Unit) {
    val dark: Boolean = isSystemInDarkTheme()
    CompositionLocalProvider(localSignals provides if (dark) darkSignals else lightSignals) {
        MaterialTheme(
            colorScheme = if (dark) darkColors else lightColors,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}

/** The signal colours of the current theme. */
val signalColors: SignalColors
    @Composable
    @ReadOnlyComposable
    get() = localSignals.current
