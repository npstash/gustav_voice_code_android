package io.github.npstash.gustaw.voicecode.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.npstash.gustaw.voicecode.background.BackgroundStyle
import io.github.npstash.gustaw.voicecode.background.SoundFrame
import io.github.npstash.gustaw.voicecode.background.VoiceBackground
import io.github.npstash.gustaw.voicecode.core.ports.SoundLevel
import io.github.npstash.gustaw.voicecode.core.view.AppView
import io.github.npstash.gustaw.voicecode.core.view.CommandsAction
import io.github.npstash.gustaw.voicecode.core.view.CommandsState
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import io.github.npstash.gustaw.voicecode.core.view.ConversationState
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import io.github.npstash.gustaw.voicecode.core.view.DevicesState
import io.github.npstash.gustaw.voicecode.core.view.NavigationAction
import io.github.npstash.gustaw.voicecode.core.view.NavigationState
import io.github.npstash.gustaw.voicecode.core.view.SettingsAction
import io.github.npstash.gustaw.voicecode.core.view.SettingsState
import io.github.npstash.gustaw.voicecode.core.view.Tone
import io.github.npstash.gustaw.voicecode.theme.ToneColors
import io.github.npstash.gustaw.voicecode.theme.VoiceCodeTheme

private class BarItem(val view: AppView, val label: String, val icon: ImageVector)

private val barItems: List<BarItem> = listOf(
    BarItem(view = AppView.Conversation, label = "Conversation", icon = Icons.Filled.Call),
    BarItem(view = AppView.Commands, label = "Commands", icon = Icons.AutoMirrored.Filled.List),
    BarItem(view = AppView.Settings, label = "Settings", icon = Icons.Filled.Settings),
)

/** The root of the UI. It draws the states of the views and sends the actions of the user. */
@Composable
fun AppUi(
    navigation: NavigationState,
    conversation: ConversationState,
    commands: CommandsState,
    devices: DevicesState,
    settings: SettingsState,
    sound: () -> SoundLevel,
    onNavigation: (NavigationAction) -> Unit,
    onConversation: (ConversationAction) -> Unit,
    onCommands: (CommandsAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
    onSettings: (SettingsAction) -> Unit,
) {
    VoiceCodeTheme {
        BackHandler(enabled = navigation.view != AppView.Conversation) { onNavigation(NavigationAction.Back) }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar {
                    for (item in barItems) {
                        NavigationBarItem(
                            selected = item.view == navigation.view,
                            onClick = { onNavigation(NavigationAction.Open(view = item.view)) },
                            icon = { Icon(imageVector = item.icon, contentDescription = null) },
                            label = { Text(text = item.label) },
                        )
                    }
                }
            },
        ) { padding ->
            // The keyboard covers the bar: its space does not count again above the keyboard.
            if (navigation.view == AppView.Conversation) {
                VoiceBackground(
                    style = BackgroundStyle.entries.firstOrNull { it.id == settings.background } ?: BackgroundStyle.Plain,
                    color = toneColor(tone = conversation.tone),
                    moving = conversation.voiceActive,
                    sound = { sound().let { SoundFrame(bands = it.bands, speech = it.speech) } },
                    modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
                )
            }
            Box(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                when (navigation.view) {
                    AppView.Conversation -> ConversationScreen(
                        state = conversation,
                        devices = devices,
                        onAction = onConversation,
                        onDevices = onDevices,
                    )
                    AppView.Commands -> CommandsScreen(state = commands, onAction = onCommands)
                    AppView.Settings -> SettingsScreen(
                        state = settings,
                        devices = devices,
                        onAction = onSettings,
                        onDevices = onDevices,
                    )
                }
            }
        }
    }
}

private fun toneColor(tone: Tone): Color = when (tone) {
    Tone.Green -> ToneColors.green
    Tone.Red -> ToneColors.red
    Tone.Orange -> ToneColors.orange
    Tone.Blue -> ToneColors.blue
    Tone.Gray -> ToneColors.gray
    Tone.Dark -> ToneColors.dark
}
