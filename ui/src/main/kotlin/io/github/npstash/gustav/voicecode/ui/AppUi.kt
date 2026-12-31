package io.github.npstash.gustav.voicecode.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import io.github.npstash.gustav.voicecode.background.BackgroundStyle
import io.github.npstash.gustav.voicecode.background.FlameStyle
import io.github.npstash.gustav.voicecode.background.SoundFrame
import io.github.npstash.gustav.voicecode.background.VoiceBackground
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.AppView
import io.github.npstash.gustav.voicecode.core.view.CommandsAction
import io.github.npstash.gustav.voicecode.core.view.CommandsState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.NavigationAction
import io.github.npstash.gustav.voicecode.core.view.NavigationState
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsAction
import io.github.npstash.gustav.voicecode.core.view.ServiceSettingsState
import io.github.npstash.gustav.voicecode.core.view.SettingsAction
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import io.github.npstash.gustav.voicecode.core.view.Tone
import io.github.npstash.gustav.voicecode.theme.Design
import io.github.npstash.gustav.voicecode.theme.ToneColors
import io.github.npstash.gustav.voicecode.theme.ToneLook
import io.github.npstash.gustav.voicecode.theme.VoiceCodeTheme
import kotlin.time.Duration

/** The root of the UI. It draws the states of the views and sends the actions of the user. */
@Composable
fun AppUi(
    navigation: NavigationState,
    conversation: ConversationState,
    commands: CommandsState,
    devices: DevicesState,
    settings: SettingsState,
    serviceSettings: ServiceSettingsState,
    sound: () -> SoundLevel,
    elapsed: () -> Duration,
    onNavigation: (NavigationAction) -> Unit,
    onConversation: (ConversationAction) -> Unit,
    onCommands: (CommandsAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
    onSettings: (SettingsAction) -> Unit,
    onServiceSettings: (ServiceSettingsAction) -> Unit,
) {
    VoiceCodeTheme {
        val onClose: () -> Unit = { onNavigation(NavigationAction.Back) }
        BackHandler(enabled = navigation.view != AppView.Conversation, onBack = onClose)
        // A window that is wider than high has the landscape layout: the buttons are at the right side.
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val landscape: Boolean = maxWidth > maxHeight
            val closes: Boolean = navigation.view != AppView.Conversation
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (closes && !landscape) {
                        CloseBar(landscape = false, onClose = onClose)
                    }
                },
            ) { padding ->
                if (navigation.view == AppView.Conversation) {
                    // The background fills the screen, also below the buttons.
                    ConversationBackground(conversation = conversation, settings = settings, sound = sound)
                }
                // The keyboard covers the bar: its space does not count again above the keyboard.
                Row(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (navigation.view) {
                            AppView.Conversation -> ConversationView(
                                layout = if (landscape) ConversationLayout.Landscape else ConversationLayout.Portrait,
                                state = conversation,
                                commands = commands,
                                devices = devices,
                                settings = settings,
                                elapsed = elapsed,
                                onNavigation = onNavigation,
                                onAction = onConversation,
                                onCommands = onCommands,
                                onDevices = onDevices,
                                onSettings = onSettings,
                            )
                            AppView.Commands -> CommandsScreen(state = commands, onAction = onCommands)
                            AppView.Settings -> SettingsScreen(
                                state = settings,
                                devices = devices,
                                onAction = onSettings,
                                onDevices = onDevices,
                            )
                            AppView.UserSettings -> UserSettingsScreen(state = serviceSettings, onAction = onServiceSettings)
                        }
                    }
                    if (closes && landscape) {
                        CloseBar(landscape = true, onClose = onClose)
                    }
                }
            }
        }
    }
}

/** The view Conversation alone, for the screen of a car. It has no menu and no command field. Its size follows the area. */
@Composable
fun CarUi(
    conversation: ConversationState,
    commands: CommandsState,
    devices: DevicesState,
    settings: SettingsState,
    sound: () -> SoundLevel,
    elapsed: () -> Duration,
    onConversation: (ConversationAction) -> Unit,
    onCommands: (CommandsAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
    onSettings: (SettingsAction) -> Unit,
) {
    VoiceCodeTheme {
        Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
            ConversationBackground(conversation = conversation, settings = settings, sound = sound)
            BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                val scaled: Density = Density(
                    density = carDensity(width = constraints.maxWidth, height = constraints.maxHeight),
                    fontScale = LocalDensity.current.fontScale,
                )
                CompositionLocalProvider(LocalDensity provides scaled) {
                    ConversationView(
                        layout = ConversationLayout.Car,
                        state = conversation,
                        commands = commands,
                        devices = devices,
                        settings = settings,
                        elapsed = elapsed,
                        onNavigation = null,
                        onAction = onConversation,
                        onCommands = onCommands,
                        onDevices = onDevices,
                        onSettings = onSettings,
                    )
                }
            }
        }
    }
}

/** The buttons of the car view: the connection, the microphone, the voice, the audio devices, the guard and the chats. */
private const val CAR_BUTTONS: Int = 6

/** The density of an area without a size: a density must be more than 0. */
private const val MIN_DENSITY: Float = 0.1f

/**
 * The pixels for one dp on an area of a car screen, from its size in pixels. The area always has the height of the design.
 * The density of the car is not in use: it does not always agree with the screen. A narrow area gets a smaller
 * content, because the buttons need the width.
 */
private fun carDensity(width: Int, height: Int): Float =
    minOf(height / Design.Car.height.value, width / Design.Car.widthOf(buttons = CAR_BUTTONS).value).coerceAtLeast(minimumValue = MIN_DENSITY)

/** The background that the user selected, in the tone of the conversation. */
@Composable
private fun ConversationBackground(conversation: ConversationState, settings: SettingsState, sound: () -> SoundLevel) {
    val tone: ToneLook = toneLook(tone = conversation.tone)
    VoiceBackground(
        style = BackgroundStyle.entries.firstOrNull { it.id == settings.background } ?: BackgroundStyle.Plain,
        color = tone.background,
        circle = tone.circle,
        flames = designFlames,
        moving = conversation.voiceActive,
        sound = { sound().let { SoundFrame(bands = it.bands, speech = it.speech) } },
        modifier = Modifier,
    )
}

private fun channels(color: Color): List<Float> = listOf(color.red, color.green, color.blue)

/** The flames in the colours and on the line of the design. */
private val designFlames: FlameStyle = FlameStyle(
    edge = channels(color = Design.Flames.edge),
    middle = channels(color = Design.Flames.middle),
    core = channels(color = Design.Flames.core),
    axis = Design.Flames.BASELINE,
)

private fun toneLook(tone: Tone): ToneLook = when (tone) {
    Tone.Green -> ToneColors.green
    Tone.Lime -> ToneColors.lime
    Tone.Red -> ToneColors.red
    Tone.Orange -> ToneColors.orange
    Tone.Blue -> ToneColors.blue
    Tone.Gray -> ToneColors.gray
    Tone.Dark -> ToneColors.dark
}
