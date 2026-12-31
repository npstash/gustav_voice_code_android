package io.github.npstash.gustav.voicecode.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.GUARD_OFF
import io.github.npstash.gustav.voicecode.core.config.GUARD_ON
import io.github.npstash.gustav.voicecode.core.model.AgentChat
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.ports.AudioInput
import io.github.npstash.gustav.voicecode.core.view.AppView
import io.github.npstash.gustav.voicecode.core.view.CommandOutputView
import io.github.npstash.gustav.voicecode.core.view.CommandsAction
import io.github.npstash.gustav.voicecode.core.view.CommandsState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.NavigationAction
import io.github.npstash.gustav.voicecode.core.view.SettingsAction
import io.github.npstash.gustav.voicecode.core.view.SettingsState
import io.github.npstash.gustav.voicecode.theme.Design
import io.github.npstash.gustav.voicecode.theme.Spacing
import io.github.npstash.gustav.voicecode.theme.signalColors
import kotlin.time.Duration

/** The lists that a button of the bar opens. */
private enum class Popup { Devices, Chats, Menu }

private const val CHATS_COMMAND: String = "chats"
private const val NEW_CHAT_COMMAND: String = "new_chat"
private const val NEW_CHAT_IN_COMMAND: String = "new_chat_in"
private val chatCommands: Set<String> = setOf(CHATS_COMMAND, NEW_CHAT_COMMAND, NEW_CHAT_IN_COMMAND)
private const val BACK_CHOICE: Int = 0

/** The number of lines of the status above the conversation. */
internal const val SESSION_STATUS_LINES: Int = 3

/** The state of the service has no model, no effort and no context fill of the agent chat. */
private const val CHAT_DETAILS: String = "model unknown · effort unknown · context unknown"

/** The state of the service has no background tasks of the agent. */
private const val BACKGROUND_TASKS: String = "Background tasks unknown"

/** The three forms of the view Conversation. */
internal enum class ConversationLayout {
    /** The bar of the buttons is at the bottom. */
    Portrait,

    /** The bar of the buttons is at the right side. */
    Landscape,

    /** The screen of a car: larger entries without the icon Copy, no command field, and the bar at the bottom. */
    Car,
}

/**
 * The view Conversation with its bar of buttons and its popups. Without `onNavigation` the bar has no menu.
 * `elapsed` gives the time of the clock of the app for the highlight of the spoken words.
 */
@Composable
internal fun ConversationView(
    layout: ConversationLayout,
    state: ConversationState,
    commands: CommandsState,
    devices: DevicesState,
    settings: SettingsState,
    elapsed: () -> Duration,
    onNavigation: ((NavigationAction) -> Unit)?,
    onAction: (ConversationAction) -> Unit,
    onCommands: (CommandsAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
    onSettings: (SettingsAction) -> Unit,
) {
    var popup: Popup? by rememberSaveable { mutableStateOf(null) }
    if (popup != null && layout != ConversationLayout.Car) {
        BackHandler { popup = null }
    }
    val onSend: (String) -> Unit = { text -> onAction(ConversationAction.SendTyped(text = text)) }
    val input: CommandInput = rememberCommandInput()
    val focusManager: FocusManager = LocalFocusManager.current
    val typing: Boolean = layout != ConversationLayout.Car
    val keys: Modifier = if (typing) {
        // The view holds the focus while the command field has none: a key of a hardware keyboard then reaches it.
        LaunchedEffect(Unit) { input.screen.requestFocus() }
        Modifier
            .onPreviewKeyEvent { event -> input.onKey(event = event, canSend = state.canSend, onSend = onSend, focusManager = focusManager) }
            .focusRequester(focusRequester = input.screen)
            .focusable()
    } else {
        Modifier
    }
    val main: @Composable (Modifier) -> Unit = { modifier: Modifier ->
        MainPart(
            layout = layout,
            state = state,
            commands = commands,
            devices = devices,
            settings = settings,
            popup = popup,
            elapsed = elapsed,
            onClosePopup = { popup = null },
            input = if (typing) input else null,
            onNavigation = onNavigation,
            onAction = onAction,
            onSend = onSend,
            onCommands = onCommands,
            onDevices = onDevices,
            modifier = modifier,
        )
    }
    val buttons: List<@Composable (Dp) -> Unit> = barButtons(
        state = state,
        guard = settings.values.firstOrNull { it.key == ConfigKey.GuardEnabled }?.value,
        popup = popup,
        chatsAvailable = commands.available,
        hasMenu = onNavigation != null,
        onAction = onAction,
        onSettings = onSettings,
        onPopup = { asked: Popup ->
            popup = if (popup == asked) null else asked
            if (popup == Popup.Chats) {
                onCommands(CommandsAction.Run(commandId = CHATS_COMMAND))
            }
        },
    )
    when (layout) {
        ConversationLayout.Portrait -> Column(
            modifier = keys.fillMaxSize().imePadding().padding(paddingValues = Design.Portrait.padding),
            verticalArrangement = Arrangement.spacedBy(Design.Portrait.gap),
        ) {
            main(Modifier.weight(1f).fillMaxWidth())
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                // In a narrow window the buttons are smaller, so that each of them is visible.
                val size: Dp = minOf(Design.RoundButton.size, maxWidth / buttons.size)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (button in buttons) button(size)
                }
            }
        }
        ConversationLayout.Landscape -> Row(
            modifier = keys.fillMaxSize().padding(paddingValues = Design.Landscape.padding),
            horizontalArrangement = Arrangement.spacedBy(Design.Landscape.gap),
        ) {
            // The keyboard covers the lower buttons: they keep their places.
            main(Modifier.weight(1f).fillMaxHeight().imePadding())
            BoxWithConstraints(modifier = Modifier.fillMaxHeight()) {
                // In a low window the buttons are smaller, so that each of them is visible.
                val size: Dp = minOf(Design.RoundButton.size, maxHeight / buttons.size)
                Column(modifier = Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    for (button in buttons) button(size)
                }
            }
        }
        ConversationLayout.Car -> Column(
            modifier = Modifier.fillMaxSize().padding(paddingValues = Design.Car.padding),
            verticalArrangement = Arrangement.spacedBy(Design.Car.gap),
        ) {
            main(Modifier.weight(1f).fillMaxWidth())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(space = Design.Car.buttonGap, alignment = Alignment.CenterHorizontally),
            ) {
                for (button in buttons) button(Design.RoundButton.size)
            }
        }
    }
}

/** The status, the conversation and the command field, with the open popup above them. Without `input` there is no command field. */
@Composable
private fun MainPart(
    layout: ConversationLayout,
    state: ConversationState,
    commands: CommandsState,
    devices: DevicesState,
    settings: SettingsState,
    popup: Popup?,
    elapsed: () -> Duration,
    onClosePopup: () -> Unit,
    input: CommandInput?,
    onNavigation: ((NavigationAction) -> Unit)?,
    onAction: (ConversationAction) -> Unit,
    onSend: (String) -> Unit,
    onCommands: (CommandsAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
    modifier: Modifier,
) {
    val holes: PopupHoles = remember { PopupHoles() }
    val car: Boolean = layout == ConversationLayout.Car
    val gap: Dp = when (layout) {
        ConversationLayout.Portrait -> Design.Portrait.mainGap
        ConversationLayout.Landscape -> Design.Landscape.mainGap
        ConversationLayout.Car -> Design.Car.mainGap
    }
    Box(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize().withHoles(holes = holes), verticalArrangement = Arrangement.spacedBy(gap)) {
            SessionStatus(state = state, devices = devices)
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().dimmed(dim = popup != null),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                Entries(
                    state = state,
                    onAction = onAction,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    canCopy = !car,
                    scale = if (car) Design.Car.entryScale else 1f,
                    textScale = if (car) Design.Car.bubbleTextScale else 1f,
                    reach = settings.highlightReach,
                    elapsed = elapsed,
                ) {
                    WorkStatus(state = state, guardProblem = settings.errors.firstOrNull { it.key == ConfigKey.GuardEnabled }?.reason)
                }
                if (input != null) {
                    TypedCommandRow(input = input, canSend = state.canSend, onSend = onSend)
                }
            }
        }
        if (popup != null) {
            // The popup is above its button: a wide window has the buttons at the right side or in the middle.
            val place: Alignment = if (popup == Popup.Menu || layout == ConversationLayout.Landscape) Alignment.BottomEnd else Alignment.BottomCenter
            PopupArea(place = place, onClose = onClosePopup) {
                val wide: Modifier = Modifier.widthIn(max = Design.Popup.maxWidth).fillMaxWidth()
                when (popup) {
                    Popup.Devices -> GlowingDeviceLists(state = devices, holes = holes, onAction = onDevices, modifier = wide)
                    Popup.Chats -> PopupPanel(holes = holes, modifier = wide) {
                        ChatList(state = commands, chat = state.agentChat, canType = !car, onCommands = onCommands, onDone = onClosePopup)
                    }
                    Popup.Menu -> PopupPanel(holes = holes, modifier = Modifier.width(Design.Popup.menuWidth)) {
                        MenuItem(icon = Icons.AutoMirrored.Filled.List, label = "Commands") {
                            onNavigation?.invoke(NavigationAction.Open(view = AppView.Commands))
                        }
                        MenuItem(icon = Icons.Filled.Settings, label = "App settings") {
                            onNavigation?.invoke(NavigationAction.Open(view = AppView.Settings))
                        }
                        MenuItem(icon = Icons.Filled.Person, label = "User settings") {
                            onNavigation?.invoke(NavigationAction.Open(view = AppView.UserSettings))
                        }
                        MenuItem(icon = Icons.AutoMirrored.Filled.ExitToApp, label = "Exit application") {
                            onNavigation?.invoke(NavigationAction.Quit)
                        }
                    }
                }
            }
        }
    }
}

/** The bar of a view that has only the button Close: at the bottom, or at the right side in landscape. */
@Composable
internal fun CloseBar(landscape: Boolean, onClose: () -> Unit) {
    val side: Modifier = if (landscape) {
        Modifier.fillMaxHeight().background(color = Design.CloseBar.fill)
    } else {
        Modifier.fillMaxWidth().background(color = Design.CloseBar.fill).navigationBarsPadding()
    }
    Box(modifier = side.padding(paddingValues = Design.CloseBar.padding), contentAlignment = Alignment.Center) {
        RoundButton(icon = Icons.Filled.Close, description = "Close", state = null, circle = Circle.White, enabled = true, onClick = onClose)
    }
}

private fun accent(on: Boolean, circle: Circle): Circle = if (on) circle else Circle.White

private fun settingText(on: Boolean, active: Boolean): String = (if (on) "on" else "off") + if (on && !active) ", not active" else ""

/** The buttons of the bar in their order. Each of them gets its touch size. */
private fun barButtons(
    state: ConversationState,
    guard: String?,
    popup: Popup?,
    chatsAvailable: Boolean,
    hasMenu: Boolean,
    onAction: (ConversationAction) -> Unit,
    onSettings: (SettingsAction) -> Unit,
    onPopup: (Popup) -> Unit,
): List<@Composable (Dp) -> Unit> = listOfNotNull(
    { size: Dp ->
        RoundButton(
            icon = AudioIcons.plug,
            description = "Connection",
            state = connectionLabel(connection = state.connection),
            circle = when (state.connection) {
                ConnectionState.Connected -> Circle.Accent(color = Design.RoundButton.blue)
                ConnectionState.Connecting, ConnectionState.Reconnecting -> Circle.Blinking(color = Design.RoundButton.blue)
                else -> Circle.White
            },
            enabled = true,
            onClick = { onAction(if (state.canSetMic) ConversationAction.Disconnect else ConversationAction.Connect) },
            size = size,
        )
    },
    { size: Dp ->
        RoundButton(
            icon = if (state.micOn) AudioIcons.microphone else AudioIcons.microphoneCrossed,
            description = "Microphone",
            state = settingText(on = state.micOn, active = state.micActive),
            circle = accent(on = state.micActive, circle = Circle.Accent(color = Design.RoundButton.red)),
            enabled = state.canSetMic,
            onClick = { onAction(ConversationAction.SetMic(on = !state.micOn)) },
            size = size,
        )
    },
    { size: Dp ->
        RoundButton(
            icon = if (state.voiceOn) AudioIcons.voice else AudioIcons.voiceCrossed,
            description = "Voice",
            state = settingText(on = state.voiceOn, active = state.voiceActive),
            circle = accent(on = state.voiceActive, circle = Circle.Accent(color = Design.RoundButton.green)),
            enabled = state.canSetVoice,
            onClick = { onAction(ConversationAction.SetVoice(on = !state.voiceOn)) },
            size = size,
        )
    },
    { size: Dp ->
        RoundButton(
            icon = AudioIcons.bluetooth,
            description = "Audio devices",
            state = null,
            circle = accent(on = popup == Popup.Devices, circle = Circle.Accent(color = Design.RoundButton.green)),
            enabled = true,
            onClick = { onPopup(Popup.Devices) },
            size = size,
        )
    },
    { size: Dp ->
        RoundButton(
            icon = AudioIcons.exclamation,
            description = "Guard",
            state = guard,
            circle = accent(on = guard == GUARD_ON, circle = Circle.Accent(color = Design.RoundButton.red)),
            enabled = guard != null,
            onClick = { onSettings(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = if (guard == GUARD_ON) GUARD_OFF else GUARD_ON)) },
            size = size,
        )
    },
    { size: Dp ->
        RoundButton(
            icon = AudioIcons.chats,
            description = "Chats",
            state = null,
            circle = accent(on = popup == Popup.Chats, circle = Circle.Accent(color = Design.RoundButton.green)),
            enabled = chatsAvailable || popup == Popup.Chats,
            onClick = { onPopup(Popup.Chats) },
            size = size,
        )
    },
    if (hasMenu) {
        { size: Dp ->
            RoundButton(
                icon = Icons.Filled.Menu,
                description = "Menu",
                state = null,
                circle = accent(on = popup == Popup.Menu, circle = Circle.Accent(color = Design.RoundButton.green)),
                enabled = true,
                onClick = { onPopup(Popup.Menu) },
                size = size,
            )
        }
    } else {
        null
    },
)

/** The names of the current devices: one name when the output device brings its own microphone. */
private fun deviceNames(state: DevicesState): String {
    val output: String = state.devices.firstOrNull { it.selected }?.name
        ?: state.devices.firstOrNull { it.id == state.selectedByUser }?.name
        ?: "Automatic"
    return when {
        state.ownMicrophone != null -> output
        state.available || state.input == AudioInput.Phone -> "Phone mic · $output"
        else -> output
    }
}

/** The connection with the audio devices, the agent with the details of its chat, and the agent chat with its workspace. */
@Composable
private fun SessionStatus(state: ConversationState, devices: DevicesState) {
    val lines: List<String> = listOf(
        "${connectionLabel(connection = state.connection)} · ${deviceNames(state = devices)}",
        state.agent?.let { "$it · $CHAT_DETAILS" }.orEmpty(),
        state.agentChat?.let { chat -> listOfNotNull(chat.title ?: chat.id, chat.workspace).joinToString(separator = " · ") }.orEmpty(),
    )
    StatusBox(lines = SESSION_STATUS_LINES) {
        for (line in lines) {
            Text(
                text = line,
                style = Design.Status.session,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What the agent does now, the background tasks, and below them an error or a note. Only the line of the background tasks is always there. */
@Composable
private fun WorkStatus(state: ConversationState, guardProblem: String?) {
    val agentState: AgentState? = state.agentState
    val parts: List<AnnotatedString> = listOfNotNull(
        state.agent?.let {
            AnnotatedString(
                text = agentState?.let { known -> agentStateLabel(state = known) } ?: "no connection",
                spanStyle = SpanStyle(color = agentStateColor(state = agentState)),
            )
        },
        // The agent works: the phase says the same.
        state.shownPhase?.takeIf { it != ConversationPhase.Working || agentState != AgentState.Working }
            ?.let { AnnotatedString(text = phaseLabel(phase = it)) },
        state.status?.let { AnnotatedString(text = it, spanStyle = SpanStyle(fontStyle = FontStyle.Italic)) },
    )
    val work: AnnotatedString = buildAnnotatedString {
        parts.forEachIndexed { index: Int, part: AnnotatedString ->
            if (index > 0) append(" · ")
            append(part)
        }
    }
    val problems: String = listOfNotNull(state.connectionMessage, state.notice, guardProblem?.let { "Guard: $it" }).joinToString(separator = " · ")
    Column(modifier = Modifier.fillMaxWidth().padding(paddingValues = Design.Status.workPadding)) {
        if (work.isNotEmpty()) {
            Text(
                text = work,
                style = Design.Status.work,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // The line keeps its height without a text.
        Text(text = if (state.agent != null) BACKGROUND_TASKS else "", style = Design.Status.background, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (problems.isNotEmpty()) {
            Text(
                text = problems,
                style = Design.Status.error,
                color = if (state.connection == ConnectionState.Connected) signalColors.caution else Design.Status.error.color,
                maxLines = 1,
                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
            )
        }
    }
}

/** An area with a fixed number of lines: a new line does not move the parts around it. */
@Composable
private fun StatusBox(lines: Int, content: @Composable () -> Unit) {
    val height: Dp = with(LocalDensity.current) { Design.Status.session.lineHeight.toDp() * lines }
    Column(modifier = Modifier.fillMaxWidth().height(height)) { content() }
}

/** The area above the bar for a popup. A touch beside the popup closes it. */
@Composable
private fun PopupArea(place: Alignment, onClose: () -> Unit, content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = place) {
        // The area is behind the popup and not around it: a screen reader then reads the popup as its own parts.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClose)
                .semantics { contentDescription = "Close the popup" },
        )
        content()
    }
}

@Composable
private fun PopupPanel(holes: PopupHoles, modifier: Modifier, content: @Composable () -> Unit) {
    Column(modifier = Modifier.padding(paddingValues = Design.Popup.margin).then(modifier).popupPart(holes = holes, look = Design.Popup.look).padding(paddingValues = Design.Popup.padding)) {
        content()
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
        Text(text = label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * The commands for a new agent chat, and below them the agent chats or the workspaces that the service lists. After
 * the change of the chat the popup closes; a refusal stays with its reason. Without [canType] no choice needs a text.
 */
@Composable
private fun ChatList(state: CommandsState, chat: AgentChat?, canType: Boolean, onCommands: (CommandsAction) -> Unit, onDone: () -> Unit) {
    var chosen: Boolean by remember { mutableStateOf(false) }
    var naming: Int? by remember { mutableStateOf(null) }
    val first: String? = remember { chat?.id }
    // The output at the last touch: a call that fails leaves it in the state, and it is no answer to this touch.
    var before: CommandOutputView? by remember { mutableStateOf(null) }
    val output: CommandOutputView? = state.output?.takeIf { it.command in chatCommands && state.running == null }
    // The answer to a selected chat has no choices. A new chat shows only in the state of the conversation.
    LaunchedEffect(output, chosen, chat?.id) {
        val switched: Boolean = output != null && output !== before && output.command == CHATS_COMMAND && output.choices.isEmpty()
        if (chosen && (switched || chat?.id != first)) {
            onDone()
        }
    }
    val enabled: Boolean = state.available && state.running == null
    val run: (String) -> Unit = { command: String ->
        chosen = command == NEW_CHAT_COMMAND
        before = state.output
        onCommands(CommandsAction.Run(commandId = command))
    }
    val choose: (Int, String?) -> Unit = { number: Int, value: String? ->
        chosen = true
        before = state.output
        onCommands(CommandsAction.Choose(number = number, value = value))
    }
    Column(modifier = Modifier.fillMaxWidth().heightIn(max = Design.Popup.maxHeight)) {
        Text(text = "Chats", style = Design.DevicePanel.title, modifier = Modifier.padding(horizontal = Spacing.s))
        ChatAction(label = "New chat", enabled = enabled) { run(NEW_CHAT_COMMAND) }
        if (output?.command != NEW_CHAT_IN_COMMAND) {
            ChatAction(label = "New chat in…", enabled = enabled) { run(NEW_CHAT_IN_COMMAND) }
        }
        if (output != null && output.command != CHATS_COMMAND) {
            ChatAction(label = "Back to the chats", enabled = enabled) { run(CHATS_COMMAND) }
        }
        HorizontalDivider(modifier = Modifier.padding(horizontal = Spacing.s))
        Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (state.running != null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(Spacing.s))
            }
            for (line in listOfNotNull(state.error) + output?.lines.orEmpty()) {
                Text(text = line, style = MaterialTheme.typography.bodyMedium, color = signalColors.caution, modifier = Modifier.padding(Spacing.s))
            }
            for (choice in output?.choices.orEmpty().filter { it.number != BACK_CHOICE && (canType || !it.needsValue) }) {
                ChatRow(label = choice.label, enabled = enabled) {
                    if (choice.needsValue) naming = choice.number else choose(choice.number, null)
                }
            }
        }
    }
    naming?.let { number: Int ->
        WorkspaceDialog(
            onSet = { name: String ->
                naming = null
                choose(number, name)
            },
            onClose = { naming = null },
        )
    }
}

@Composable
private fun ChatAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else Design.DISABLED_OPACITY)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.s, vertical = Spacing.m),
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ChatRow(label: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.s, vertical = Spacing.m),
    )
}

/** Asks for the name of a new workspace. */
@Composable
private fun WorkspaceDialog(onSet: (String) -> Unit, onClose: () -> Unit) {
    var name: String by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(text = "New workspace") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text(text = "Name") }) },
        confirmButton = { TextButton(onClick = { onSet(name) }, enabled = name.isNotBlank()) { Text(text = "Make the chat") } },
        dismissButton = { TextButton(onClick = onClose) { Text(text = "Cancel") } },
    )
}
