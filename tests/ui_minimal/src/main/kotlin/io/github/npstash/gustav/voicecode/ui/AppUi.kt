package io.github.npstash.gustav.voicecode.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import io.github.npstash.gustav.voicecode.theme.VoiceCodeTheme
import kotlin.time.Duration

/**
 * A second UI on the same states and actions: one screen with all views as text.
 * It shows that a UI module can replace the default one.
 */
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
        Column(modifier = Modifier.safeDrawingPadding()) {
            Text(text = "Sound ${sound().speech}")
            Text(text = "Clock ${elapsed()}")
            Text(text = "${navigation.view}: ${conversation.connection} ${conversation.connectionMessage.orEmpty()}")
            Button(onClick = { onConversation(ConversationAction.Connect) }) { Text(text = "Connect") }
            Button(onClick = { onConversation(ConversationAction.Disconnect) }) { Text(text = "Disconnect") }
            Button(onClick = { onNavigation(NavigationAction.Open(view = AppView.Conversation)) }) { Text(text = "Home") }
            for (entry in conversation.entries.takeLast(5)) {
                Text(text = "${entry.kind}: ${entry.text}")
            }
            for (command in commands.commands) {
                Button(onClick = { onCommands(CommandsAction.Run(commandId = command.id)) }) { Text(text = command.title) }
            }
            for (line in commands.output?.lines.orEmpty()) {
                Text(text = line)
            }
            for (device in devices.devices) {
                Button(onClick = { onDevices(DevicesAction.Select(deviceId = device.id)) }) { Text(text = device.name) }
            }
            for (value in settings.values) {
                Button(onClick = { onSettings(SettingsAction.Reset(key = value.key)) }) {
                    Text(text = "${value.key.wireName} = ${value.value} (${value.source})")
                }
            }
        }
    }
}
