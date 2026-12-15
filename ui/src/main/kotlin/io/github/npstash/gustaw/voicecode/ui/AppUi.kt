package io.github.npstash.gustaw.voicecode.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.vector.ImageVector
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
                    // The view Devices opens from the view Conversation.
                    val shown: AppView =
                        if (navigation.view == AppView.Devices) AppView.Conversation else navigation.view
                    for (item in barItems) {
                        NavigationBarItem(
                            selected = item.view == shown,
                            onClick = { onNavigation(NavigationAction.Open(view = item.view)) },
                            icon = { Icon(imageVector = item.icon, contentDescription = null) },
                            label = { Text(text = item.label) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                when (navigation.view) {
                    AppView.Conversation -> ConversationScreen(state = conversation, onAction = onConversation)
                    AppView.Commands -> CommandsScreen(state = commands, onAction = onCommands)
                    AppView.Devices -> DevicesScreen(
                        state = devices,
                        onAction = onDevices,
                        onBack = { onNavigation(NavigationAction.Back) },
                    )
                    AppView.Settings -> SettingsScreen(state = settings, onAction = onSettings)
                }
            }
        }
    }
}
