package io.github.npstash.gustav.voicecode.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import io.github.npstash.gustav.voicecode.theme.VoiceCodeTheme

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
    serviceSettings: ServiceSettingsState,
    sound: () -> SoundLevel,
    onNavigation: (NavigationAction) -> Unit,
    onConversation: (ConversationAction) -> Unit,
    onCommands: (CommandsAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
    onSettings: (SettingsAction) -> Unit,
    onServiceSettings: (ServiceSettingsAction) -> Unit,
) {
    VoiceCodeTheme {
        BackHandler(enabled = navigation.view != AppView.Conversation) { onNavigation(NavigationAction.Back) }
        // A window that is wider than high has the landscape layout: the bar of the views is at the left side.
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val landscape: Boolean = maxWidth > maxHeight
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (!landscape) {
                        NavigationBar(containerColor = Design.NavBar.fill) {
                            for (item in barItems) {
                                val selected: Boolean = item.view == navigation.view
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { onNavigation(NavigationAction.Open(view = item.view)) },
                                    icon = { Icon(imageVector = item.icon, contentDescription = null) },
                                    label = { Text(text = item.label, style = navLook(selected = selected).label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = Design.NavBar.selected.icon,
                                        selectedTextColor = Design.NavBar.selected.label.color,
                                        indicatorColor = Design.NavBar.selected.indicator,
                                        unselectedIconColor = Design.NavBar.unselected.icon,
                                        unselectedTextColor = Design.NavBar.unselected.label.color,
                                    ),
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                // The keyboard covers the bar: its space does not count again above the keyboard.
                if (navigation.view == AppView.Conversation) {
                    ConversationBackground(
                        conversation = conversation,
                        settings = settings,
                        sound = sound,
                        // The area of the slot of the background in the design: from the edges of the screen and from the bar.
                        modifier = if (landscape) {
                            Modifier.padding(paddingValues = Design.Landscape.background)
                        } else {
                            Modifier
                                .padding(bottom = padding.calculateBottomPadding())
                                .padding(paddingValues = Design.Screen.background)
                        },
                    )
                }
                Row(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    if (landscape) {
                        NavRail(view = navigation.view, onNavigation = onNavigation)
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (navigation.view) {
                            AppView.Conversation -> ConversationScreen(
                                state = conversation,
                                devices = devices,
                                onAction = onConversation,
                                onDevices = onDevices,
                                landscape = landscape,
                            )
                            AppView.Commands -> CommandsScreen(state = commands, onAction = onCommands)
                            AppView.Settings -> SettingsScreen(
                                state = settings,
                                service = serviceSettings,
                                devices = devices,
                                onAction = onSettings,
                                onService = onServiceSettings,
                                onDevices = onDevices,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The view Conversation alone, for a screen with no other view, e.g. a car screen. It has no bar of the views.
 * A window that is wider than high has the landscape layout.
 */
@Composable
fun ConversationUi(
    conversation: ConversationState,
    devices: DevicesState,
    settings: SettingsState,
    sound: () -> SoundLevel,
    onConversation: (ConversationAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
) {
    VoiceCodeTheme {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val landscape: Boolean = maxWidth > maxHeight
            Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
                // Without the bar, the background fills the window.
                ConversationBackground(conversation = conversation, settings = settings, sound = sound, modifier = Modifier)
                Box(modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                    ConversationScreen(
                        state = conversation,
                        devices = devices,
                        onAction = onConversation,
                        onDevices = onDevices,
                        landscape = landscape,
                    )
                }
            }
        }
    }
}

/** The background that the user selected, in the tone of the conversation. */
@Composable
private fun ConversationBackground(conversation: ConversationState, settings: SettingsState, sound: () -> SoundLevel, modifier: Modifier) {
    VoiceBackground(
        style = BackgroundStyle.entries.firstOrNull { it.id == settings.background } ?: BackgroundStyle.Plain,
        color = toneColor(tone = conversation.tone),
        flames = designFlames,
        moving = conversation.voiceActive,
        sound = { sound().let { SoundFrame(bands = it.bands, speech = it.speech) } },
        modifier = modifier,
    )
}

private fun navLook(selected: Boolean): Design.NavLook = if (selected) Design.NavBar.selected else Design.NavBar.unselected

/** The bar of the views at the left side in landscape, with the items in the middle of its height. */
@Composable
private fun NavRail(view: AppView, onNavigation: (NavigationAction) -> Unit) {
    NavigationRail(
        containerColor = Design.NavRail.fill,
        modifier = Modifier.width(Design.NavRail.width).fillMaxHeight(),
    ) {
        Spacer(modifier = Modifier.weight(1f))
        for (item in barItems) {
            val selected: Boolean = item.view == view
            NavigationRailItem(
                selected = selected,
                onClick = { onNavigation(NavigationAction.Open(view = item.view)) },
                icon = { Icon(imageVector = item.icon, contentDescription = null) },
                label = { Text(text = item.label, style = navLook(selected = selected).label, maxLines = 1) },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = Design.NavBar.selected.icon,
                    selectedTextColor = Design.NavBar.selected.label.color,
                    indicatorColor = Design.NavBar.selected.indicator,
                    unselectedIconColor = Design.NavBar.unselected.icon,
                    unselectedTextColor = Design.NavBar.unselected.label.color,
                ),
            )
        }
        Spacer(modifier = Modifier.weight(1f))
    }
}

private fun channels(color: Color): List<Float> = listOf(color.red, color.green, color.blue)

/** The flames in the colours and on the line of the design. */
private val designFlames: FlameStyle = FlameStyle(
    edge = channels(color = Design.Flames.edge),
    middle = channels(color = Design.Flames.middle),
    core = channels(color = Design.Flames.core),
    axis = Design.Flames.BASELINE,
)

private fun toneColor(tone: Tone): Color = when (tone) {
    Tone.Green -> ToneColors.green
    Tone.Lime -> ToneColors.lime
    Tone.Red -> ToneColors.red
    Tone.Orange -> ToneColors.orange
    Tone.Blue -> ToneColors.blue
    Tone.Gray -> ToneColors.gray
    Tone.Dark -> ToneColors.dark
}
