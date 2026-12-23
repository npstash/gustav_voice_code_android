package io.github.npstash.gustav.voicecode.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DeliveryStage
import io.github.npstash.gustav.voicecode.core.view.DevicesAction
import io.github.npstash.gustav.voicecode.core.view.DevicesState
import io.github.npstash.gustav.voicecode.core.view.EntryDelivery
import io.github.npstash.gustav.voicecode.theme.AgentColors
import io.github.npstash.gustav.voicecode.theme.Axis
import io.github.npstash.gustav.voicecode.theme.BoxLook
import io.github.npstash.gustav.voicecode.theme.Design
import io.github.npstash.gustav.voicecode.theme.signalColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The height of one status line. */
internal val STATUS_LINE_HEIGHT: TextUnit = Design.Status.lineHeight.sp

/** The number of lines of the status area. */
internal const val STATUS_LINES: Int = 3

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun ConversationScreen(
    state: ConversationState,
    devices: DevicesState,
    onAction: (ConversationAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
    landscape: Boolean,
) {
    val onSend: (String) -> Unit = { text -> onAction(ConversationAction.SendTyped(text = text)) }
    val input: CommandInput = rememberCommandInput()
    val focusManager: FocusManager = LocalFocusManager.current
    // The view holds the focus while the command field has none: a key of a hardware keyboard then reaches it.
    LaunchedEffect(Unit) { input.screen.requestFocus() }
    val keys: Modifier = Modifier
        .onPreviewKeyEvent { event -> input.onKey(event = event, canSend = state.canSend, onSend = onSend, focusManager = focusManager) }
        .focusRequester(focusRequester = input.screen)
        .focusable()
    if (landscape) {
        // From left to right: the status and the conversation, the device lists, and the buttons.
        Row(
            modifier = keys.fillMaxSize().imePadding().padding(paddingValues = Design.Landscape.padding),
            horizontalArrangement = Arrangement.spacedBy(Design.Landscape.gap),
        ) {
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(Design.Landscape.mainColumnGap),
            ) {
                StatusLines(state = state)
                Entries(state = state, onAction = onAction, modifier = Modifier.weight(1f).fillMaxWidth())
                TypedCommandRow(input = input, canSend = state.canSend, onSend = onSend)
            }
            DeviceColumn(state = devices, onAction = onDevices, modifier = Modifier.width(Design.Landscape.deviceColumnWidth).fillMaxHeight())
            ButtonColumn(state = state, onAction = onAction, modifier = Modifier.width(Design.Landscape.buttonColumnWidth))
        }
        return
    }
    Column(
        modifier = keys.fillMaxSize().imePadding().padding(paddingValues = Design.Screen.padding),
        verticalArrangement = Arrangement.spacedBy(Design.Screen.gap),
    ) {
        StatusLines(state = state)
        ButtonRow(state = state, onAction = onAction)
        DeviceLists(state = devices, onAction = onDevices)
        Entries(state = state, onAction = onAction, modifier = Modifier.weight(1f).fillMaxWidth())
        TypedCommandRow(input = input, canSend = state.canSend, onSend = onSend)
    }
}

/**
 * Up to three small lines: the agent and its chat, the latest action of the agent, and an error.
 * The area always has the height of three lines, thus a new line does not move the parts below it.
 */
@Composable
private fun StatusLines(state: ConversationState) {
    val agent: String? = state.agent
    val agentState: AgentState? = state.agentState
    val parts: List<AnnotatedString> = listOfNotNull(
        agent?.let { AnnotatedString(text = it) },
        if (agent != null) {
            AnnotatedString(
                text = agentState?.let { agentStateLabel(it) } ?: "no connection",
                spanStyle = SpanStyle(color = agentStateColor(state = agentState)),
            )
        } else {
            null
        },
        // The agent works: the phase says the same.
        state.shownPhase?.takeIf { it != ConversationPhase.Working || agentState != AgentState.Working }?.let { AnnotatedString(text = phaseLabel(it)) },
        state.agentChat?.let { AnnotatedString(text = it.title ?: it.id) },
        state.agentChat?.workspace?.let { AnnotatedString(text = it) },
    )
    val agentLine: AnnotatedString = buildAnnotatedString {
        parts.forEachIndexed { index: Int, part: AnnotatedString ->
            if (index > 0) {
                append(" · ")
            }
            append(part)
        }
    }
    val height: Dp = with(LocalDensity.current) { STATUS_LINE_HEIGHT.toDp() * STATUS_LINES }
    val status: String? = state.status
    Row(modifier = Modifier.fillMaxWidth().height(height).clipToBounds()) {
        Column(modifier = Modifier.weight(1f)) {
            StatusLine(text = agentLine, style = Design.Status.agent.copy(lineHeight = STATUS_LINE_HEIGHT))
            status?.let { StatusLine(text = AnnotatedString(text = it), style = Design.Status.action.copy(lineHeight = STATUS_LINE_HEIGHT)) }
            listOfNotNull(state.connectionMessage, state.notice).joinToString(separator = " · ").ifEmpty { null }?.let { message: String ->
                Text(
                    text = message,
                    style = Design.Status.error.copy(lineHeight = STATUS_LINE_HEIGHT),
                    color = if (state.connection == ConnectionState.Connected) signalColors.caution else Design.Status.error.color,
                    // One line: a long error scrolls from right to left, thus no part of it is cut away.
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                )
            }
        }
    }
}

@Composable
private fun StatusLine(text: AnnotatedString, style: TextStyle) {
    Text(text = text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Entries(state: ConversationState, onAction: (ConversationAction) -> Unit, modifier: Modifier) {
    val listState = rememberLazyListState()
    // The newest entry is at the bottom: the list follows it.
    LaunchedEffect(state.entries.size) {
        if (state.entries.isNotEmpty()) {
            listState.scrollToItem(index = state.entries.size - 1)
        }
    }
    val panel: BoxLook = Design.ConversationPanel.look
    val shape: RoundedCornerShape = RoundedCornerShape(size = panel.radius)
    val framed: Modifier = modifier
        .background(color = panel.fill, shape = shape)
        .border(width = panel.strokeWidth, color = panel.stroke, shape = shape)
        .clip(shape = shape)
    if (state.entries.isEmpty()) {
        Box(modifier = framed, contentAlignment = Alignment.Center) {
            Text(
                text = if (state.connection == ConnectionState.Connected) "No entries" else "No connection",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(
        modifier = framed,
        state = listState,
        contentPadding = Design.ConversationPanel.padding,
        verticalArrangement = Arrangement.spacedBy(space = Design.ConversationPanel.gap, alignment = Alignment.Bottom),
    ) {
        itemsIndexed(items = state.entries) { _, entry -> EntryRow(entry = entry, state = state, onAction = onAction) }
    }
}

/** A reply and a notice of the service are Markdown. */
private fun isMarkdown(kind: EntryKind): Boolean = kind == EntryKind.Reply || kind == EntryKind.Notice

private fun bubbleKind(kind: EntryKind): Design.BubbleKind = when (kind) {
    EntryKind.Spoken -> Design.BubbleKind.Spoken
    EntryKind.Typed -> Design.BubbleKind.Typed
    EntryKind.Reply -> Design.BubbleKind.Reply
    EntryKind.Notice, EntryKind.Unknown -> Design.BubbleKind.Notice
}

@Composable
private fun EntryRow(entry: ConversationEntry, state: ConversationState, onAction: (ConversationAction) -> Unit) {
    val fromUser: Boolean = entry.kind == EntryKind.Spoken || entry.kind == EntryKind.Typed
    val look: Design.BubbleLook = Design.Bubble.look(kind = bubbleKind(kind = entry.kind))
    val alignment: Alignment = when {
        entry.kind == EntryKind.Notice || entry.kind == EntryKind.Unknown -> Alignment.Center
        fromUser -> Alignment.CenterEnd
        else -> Alignment.CenterStart
    }
    val size: Modifier = if (look.hugWidth) Modifier.widthIn(max = look.maxWidth) else Modifier.fillMaxWidth()
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Row(
            modifier = size
                .background(color = look.fill, shape = RoundedCornerShape(size = look.radius))
                .padding(paddingValues = look.padding),
        ) {
            Column(modifier = if (look.hugWidth) Modifier.weight(weight = 1f, fill = false) else Modifier.weight(weight = 1f)) {
                Text(
                    text = listOfNotNull(entryLabel(entry.kind), clockTime(entry.time))
                        .joinToString(separator = " · "),
                    style = look.header,
                )
                if (isMarkdown(kind = entry.kind)) {
                    MarkdownText(text = entry.text, style = look.text, modifier = Modifier)
                } else {
                    Text(text = entry.text, style = look.text)
                }
                val original: String? = entry.original
                if (original != null && original != entry.text) {
                    Text(
                        text = original,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                entry.delivery?.let { delivery -> deliveryCaption(delivery = delivery) }?.let { caption ->
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (entry.delivery?.stage == DeliveryStage.Failed) {
                            MaterialTheme.colorScheme.error
                        } else {
                            signalColors.caution
                        },
                    )
                }
                state.replayFailure?.takeIf { entry.id != null && it.entryId == entry.id }?.let { failure ->
                    Text(
                        text = "No replay: ${failure.message}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (entry.canCopy) {
                EntryActions(entry = entry, state = state, onAction = onAction)
            }
        }
    }
}

/** The small icons of a text of the agent: copy, and speak again or stop. */
@Composable
private fun EntryActions(entry: ConversationEntry, state: ConversationState, onAction: (ConversationAction) -> Unit) {
    val clipboard: Clipboard = LocalClipboard.current
    val scope: CoroutineScope = rememberCoroutineScope()
    val icons: @Composable () -> Unit = {
        SmallIcon(icon = AudioIcons.copy, description = "Copy", enabled = true) {
            // The clipboard gets the text without the marks of Markdown.
            val text: String = if (isMarkdown(kind = entry.kind)) plainText(markdown = entry.text) else entry.text
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Voice Code", text))) }
        }
        val id: Long? = entry.id
        if (id != null && entry.hasReplay) {
            val replayed: Boolean = state.replay == id
            SmallIcon(
                icon = if (replayed) AudioIcons.stop else AudioIcons.replay,
                description = if (replayed) "Stop the replay" else "Replay",
                enabled = state.canReplay,
            ) {
                onAction(ConversationAction.Replay(entryId = id))
            }
        }
    }
    when (Design.Bubble.actionsAxis) {
        Axis.Column -> Column(verticalArrangement = Arrangement.spacedBy(Design.Bubble.actionsGap)) { icons() }
        Axis.Row -> Row(horizontalArrangement = Arrangement.spacedBy(Design.Bubble.actionsGap)) { icons() }
    }
}

@Composable
private fun SmallIcon(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(Design.Bubble.actionSize),
        colors = IconButtonDefaults.iconButtonColors(contentColor = Design.Bubble.actionsColor),
    ) {
        Icon(imageVector = icon, contentDescription = description, modifier = Modifier.size(Design.Bubble.actionIconSize))
    }
}

/** The caption of a typed command: only a command that waits or that failed has one. */
private fun deliveryCaption(delivery: EntryDelivery): String? = when (delivery.stage) {
    DeliveryStage.Waiting -> "waits"
    DeliveryStage.Failed -> "failed" + delivery.reason?.let { ": $it" }.orEmpty()
    DeliveryStage.Sending, DeliveryStage.Accepted -> null
}

@Composable
private fun TypedCommandRow(input: CommandInput, canSend: Boolean, onSend: (String) -> Unit) {
    val text: String = input.value.text
    val field: BoxLook = Design.CommandField.look
    val shape: RoundedCornerShape = RoundedCornerShape(size = field.radius)
    val placeholder: TextStyle = Design.CommandField.placeholder
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Design.Screen.commandBarGap)) {
        BasicTextField(
            value = input.value,
            onValueChange = { value: TextFieldValue -> input.value = value },
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester = input.field)
                .onFocusChanged { focus -> input.fieldFocused = focus.isFocused },
            onTextLayout = { layout -> input.layout = layout },
            textStyle = placeholder.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            maxLines = 4,
            decorationBox = { input: @Composable () -> Unit ->
                Box(
                    modifier = Modifier
                        .heightIn(min = Design.CommandField.height)
                        .background(color = field.fill, shape = shape)
                        .border(width = field.strokeWidth, color = field.stroke, shape = shape)
                        .padding(paddingValues = Design.CommandField.padding),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) {
                        Text(text = if (canSend) "Type a command" else "Connect to send a command", style = placeholder)
                    }
                    input()
                }
            },
        )
        FilledIconButton(
            onClick = { input.send(canSend = canSend, onSend = onSend) },
            enabled = canSend && text.isNotBlank(),
            modifier = Modifier.size(Design.SendButton.size),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = Design.SendButton.enabledFill,
                contentColor = Design.SendButton.enabledIcon,
                disabledContainerColor = Design.SendButton.disabledFill,
                disabledContentColor = Design.SendButton.disabledIcon,
            ),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Send",
                modifier = Modifier.size(Design.SendButton.iconSize),
            )
        }
    }
}

private fun phaseLabel(phase: ConversationPhase): String = when (phase) {
    ConversationPhase.Listening -> "Listening"
    ConversationPhase.Transcribing -> "Transcribing"
    ConversationPhase.Working -> "Working"
    ConversationPhase.Speaking -> "Speaking"
    ConversationPhase.Unknown -> "Other state"
}

/** The bright colour of the state of the agent; null is no connection to the agent. */
private fun agentStateColor(state: AgentState?): Color = when (state) {
    AgentState.Idle -> AgentColors.idle
    AgentState.Working -> AgentColors.working
    AgentState.Stopped -> AgentColors.stopped
    AgentState.Unknown, null -> AgentColors.other
}

private fun agentStateLabel(state: AgentState): String = when (state) {
    AgentState.Idle -> "idle"
    AgentState.Working -> "working"
    AgentState.Stopped -> "stopped"
    AgentState.Unknown -> "other state"
}

private fun entryLabel(kind: EntryKind): String = when (kind) {
    EntryKind.Spoken -> "spoken"
    EntryKind.Typed -> "typed"
    EntryKind.Reply -> "reply"
    EntryKind.Notice -> "notice"
    EntryKind.Unknown -> "entry"
}

private fun clockTime(time: String?): String? {
    if (time == null) {
        return null
    }
    return try {
        clockFormat.format(Instant.parse(time).atZone(ZoneId.systemDefault()))
    } catch (_: DateTimeParseException) {
        null
    }
}
