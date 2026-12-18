package io.github.npstash.gustaw.voicecode.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.npstash.gustaw.voicecode.core.model.AgentState
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ConversationPhase
import io.github.npstash.gustaw.voicecode.core.model.EntryKind
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import io.github.npstash.gustaw.voicecode.core.view.ConversationEntry
import io.github.npstash.gustaw.voicecode.core.view.ConversationState
import io.github.npstash.gustaw.voicecode.core.view.DeliveryStage
import io.github.npstash.gustaw.voicecode.core.view.DevicesAction
import io.github.npstash.gustaw.voicecode.core.view.DevicesState
import io.github.npstash.gustaw.voicecode.core.view.EntryDelivery
import io.github.npstash.gustaw.voicecode.core.view.RETRY_TEXT
import io.github.npstash.gustaw.voicecode.theme.Spacing
import io.github.npstash.gustaw.voicecode.theme.signalColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The height of one status line. */
private val STATUS_LINE_HEIGHT: TextUnit = 16.sp

/** The number of lines of the status area. */
private const val STATUS_LINES: Int = 3

/** The background of an entry and of a device list lets the picture behind it through. Its text does not. */
internal const val PANEL_ALPHA: Float = 0.3f

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun ConversationScreen(
    state: ConversationState,
    devices: DevicesState,
    onAction: (ConversationAction) -> Unit,
    onDevices: (DevicesAction) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().imePadding().padding(Spacing.m)) {
        StatusLines(state = state, onAction = onAction)
        Spacer(modifier = Modifier.size(Spacing.s))
        ButtonRow(state = state, onAction = onAction)
        Spacer(modifier = Modifier.size(Spacing.s))
        DeviceLists(state = devices, onAction = onDevices)
        Spacer(modifier = Modifier.size(Spacing.s))
        Entries(state = state, onAction = onAction, modifier = Modifier.weight(1f).fillMaxWidth())
        Spacer(modifier = Modifier.size(Spacing.s))
        TypedCommandRow(canSend = state.canSend, onSend = { text -> onAction(ConversationAction.SendTyped(text = text)) })
    }
}

/**
 * Up to three small lines: the agent and its chat, the latest action of the agent, and an error.
 * The area always has the height of three lines, thus a new line does not move the parts below it.
 */
@Composable
private fun StatusLines(state: ConversationState, onAction: (ConversationAction) -> Unit) {
    val agent: String? = state.agent
    val parts: List<String> = listOfNotNull(
        agent,
        if (agent != null) state.agentState?.let { agentStateLabel(it) } ?: "no connection" else null,
        // The agent works: the phase says the same.
        state.shownPhase?.takeIf { it != ConversationPhase.Working || state.agentState != AgentState.Working }?.let { phaseLabel(it) },
        state.agentChat?.let { it.title ?: it.id },
        state.agentChat?.workspace,
    )
    val style: TextStyle = MaterialTheme.typography.bodySmall.copy(lineHeight = STATUS_LINE_HEIGHT)
    val height: Dp = with(LocalDensity.current) { (STATUS_LINE_HEIGHT * STATUS_LINES).toDp() }
    val status: String? = state.status
    Row(modifier = Modifier.fillMaxWidth().height(height).clipToBounds()) {
        Column(modifier = Modifier.weight(1f)) {
            StatusLine(text = parts.joinToString(separator = " · "), style = style)
            status?.let { StatusLine(text = it, style = style, italic = true) }
            state.connectionMessage?.let { message: String ->
                Text(
                    text = message,
                    style = style,
                    color = if (state.connection == ConnectionState.Connected) signalColors.caution else MaterialTheme.colorScheme.error,
                    // One line: a long error scrolls from right to left, thus no part of it is cut away.
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE),
                )
            }
        }
        if (state.canRetry) {
            // The touch area has the full height of the status area. A button is higher than the area.
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(role = Role.Button, onClick = { onAction(ConversationAction.Connect) })
                    .padding(horizontal = Spacing.m),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = RETRY_TEXT,
                    style = style,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StatusLine(text: String, style: TextStyle, italic: Boolean = false) {
    Text(
        text = text,
        style = style,
        fontStyle = if (italic) FontStyle.Italic else null,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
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
    if (state.entries.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = if (state.connection == ConnectionState.Connected) "No entries" else "No connection",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(modifier = modifier, state = listState, verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        itemsIndexed(items = state.entries) { _, entry -> EntryRow(entry = entry, state = state, onAction = onAction) }
    }
}

@Composable
private fun EntryRow(entry: ConversationEntry, state: ConversationState, onAction: (ConversationAction) -> Unit) {
    val fromUser: Boolean =
        entry.kind == EntryKind.Spoken || entry.kind == EntryKind.Typed || entry.kind == EntryKind.NotSent
    val alignment: Alignment = when {
        entry.kind == EntryKind.Notice || entry.kind == EntryKind.Unknown -> Alignment.Center
        fromUser -> Alignment.CenterEnd
        else -> Alignment.CenterStart
    }
    val background: Color = when {
        entry.kind == EntryKind.Notice -> Color.Transparent
        fromUser -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = PANEL_ALPHA)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = PANEL_ALPHA)
    }
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .background(color = background, shape = MaterialTheme.shapes.medium)
                .padding(horizontal = Spacing.m, vertical = Spacing.s),
        ) {
            Text(
                text = listOfNotNull(entry.title ?: entryLabel(entry.kind), clockTime(entry.time))
                    .joinToString(separator = " · "),
                style = MaterialTheme.typography.labelMedium,
                color = if (entry.kind == EntryKind.NotSent) signalColors.caution else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = entry.text,
                style = if (entry.kind == EntryKind.Notice) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge,
            )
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        SmallIcon(icon = AudioIcons.copy, description = "Copy", enabled = true) {
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Voice Code", entry.text))) }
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
        state.replayFailure?.takeIf { it.entryId == id }?.let { failure ->
            Text(
                text = "No replay: ${failure.message}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun SmallIcon(icon: ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(imageVector = icon, contentDescription = description, modifier = Modifier.size(18.dp))
    }
}

/** The caption of a typed command: only a command that waits or that failed has one. */
private fun deliveryCaption(delivery: EntryDelivery): String? = when (delivery.stage) {
    DeliveryStage.Waiting -> "waits"
    DeliveryStage.Failed -> "failed" + delivery.reason?.let { ": $it" }.orEmpty()
    DeliveryStage.Sending, DeliveryStage.Accepted -> null
}

@Composable
private fun TypedCommandRow(canSend: Boolean, onSend: (String) -> Unit) {
    var text: String by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text(text = if (canSend) "Type a command" else "Connect to send a command") },
            maxLines = 4,
        )
        Spacer(modifier = Modifier.width(Spacing.s))
        FilledIconButton(
            onClick = {
                // Without a connection the text stays in the field.
                onSend(text)
                text = ""
            },
            enabled = canSend && text.isNotBlank(),
        ) {
            Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
        }
    }
}

private fun phaseLabel(phase: ConversationPhase): String = when (phase) {
    ConversationPhase.Listening -> "Listening"
    ConversationPhase.Working -> "Working"
    ConversationPhase.Speaking -> "Speaking"
    ConversationPhase.Unknown -> "Other state"
}

private fun agentStateLabel(state: AgentState): String = when (state) {
    AgentState.Idle -> "idle"
    AgentState.Working -> "working"
    AgentState.Stopped -> "stopped"
    AgentState.Unknown -> "other state"
}

private fun entryLabel(kind: EntryKind): String = when (kind) {
    EntryKind.Spoken -> "spoken"
    EntryKind.NotSent -> "not sent"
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
