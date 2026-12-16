package io.github.npstash.gustaw.voicecode.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.npstash.gustaw.voicecode.core.model.AgentState
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ConversationPhase
import io.github.npstash.gustaw.voicecode.core.model.EntryKind
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import io.github.npstash.gustaw.voicecode.core.view.ConversationEntry
import io.github.npstash.gustaw.voicecode.core.view.ConversationState
import io.github.npstash.gustaw.voicecode.core.view.DeliveryStage
import io.github.npstash.gustaw.voicecode.core.view.EntryDelivery
import io.github.npstash.gustaw.voicecode.core.view.MICROPHONE_OFF_TEXT
import io.github.npstash.gustaw.voicecode.core.view.RETRY_TEXT
import io.github.npstash.gustaw.voicecode.theme.Spacing
import io.github.npstash.gustaw.voicecode.theme.signalColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun ConversationScreen(state: ConversationState, onAction: (ConversationAction) -> Unit) {
    Column(modifier = Modifier.fillMaxSize().imePadding().padding(Spacing.m)) {
        StatusCard(state = state, onAction = onAction)
        Spacer(modifier = Modifier.size(Spacing.s))
        Entries(state = state, modifier = Modifier.weight(1f).fillMaxWidth())
        Spacer(modifier = Modifier.size(Spacing.s))
        TypedCommandRow(canSend = state.canSend, onSend = { text -> onAction(ConversationAction.SendTyped(text = text)) })
    }
}

@Composable
private fun StatusCard(state: ConversationState, onAction: (ConversationAction) -> Unit) {
    val idle: Boolean = state.connection == ConnectionState.Disconnected ||
        state.connection == ConnectionState.Failed || state.connection == ConnectionState.Replaced
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(Spacing.l), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.size(12.dp).background(color = connectionColor(state.connection), shape = CircleShape))
                Spacer(modifier = Modifier.width(Spacing.s))
                Text(
                    text = connectionLabel(state.connection),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                if (idle) {
                    Button(onClick = { onAction(ConversationAction.Connect) }) { Text(text = "Connect") }
                } else {
                    OutlinedButton(onClick = { onAction(ConversationAction.Disconnect) }) { Text(text = "Disconnect") }
                }
            }
            if (state.connectionMessage != null || state.canRetry) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = state.connectionMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.connection == ConnectionState.Connected) {
                            signalColors.caution
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (state.canRetry) {
                        Spacer(modifier = Modifier.width(Spacing.s))
                        Button(onClick = { onAction(ConversationAction.Connect) }) { Text(text = RETRY_TEXT) }
                    }
                }
            }
            if (state.conversationState != null || state.agent != null || state.microphoneOff) {
                ConversationLine(state = state)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = state.micOn,
                    onCheckedChange = { on -> onAction(ConversationAction.SetMic(on = on)) },
                    enabled = !idle,
                    colors = SwitchDefaults.colors(
                        uncheckedThumbColor = MaterialTheme.colorScheme.surface,
                        uncheckedTrackColor = signalColors.caution,
                        uncheckedBorderColor = signalColors.caution,
                    ),
                )
                Spacer(modifier = Modifier.width(Spacing.s))
                Text(
                    text = state.microphoneText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (state.microphoneOff) FontWeight.Bold else null,
                    color = if (state.microphoneOff) signalColors.caution else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { onAction(ConversationAction.OpenDevices) }) {
                    Text(text = state.device ?: "Audio device", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            state.releaseAction?.let { label ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { onAction(ConversationAction.ReleaseDevice) }) {
                        Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            state.deviceNote?.let { note ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = signalColors.caution,
                        modifier = Modifier.weight(1f),
                    )
                    state.deviceAction?.let { label ->
                        Spacer(modifier = Modifier.width(Spacing.s))
                        Button(onClick = { onAction(ConversationAction.UseDevice) }) {
                            Text(text = label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationLine(state: ConversationState) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            if (state.microphoneOff) {
                Text(
                    text = MICROPHONE_OFF_TEXT,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .background(color = signalColors.caution, shape = MaterialTheme.shapes.small)
                        .padding(horizontal = Spacing.s, vertical = Spacing.xs),
                )
            }
            state.shownPhase?.let { phase ->
                Text(
                    text = phaseLabel(phase),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .background(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small)
                        .padding(horizontal = Spacing.s, vertical = Spacing.xs),
                )
            }
            state.agent?.let { agent ->
                val agentState: String = state.agentState?.let { " · " + agentStateLabel(it) } ?: " · no connection"
                Text(text = "Agent $agent$agentState", style = MaterialTheme.typography.bodyMedium)
            }
        }
        state.agentChat?.let { chat ->
            Text(
                text = "Chat: ${chat.title ?: chat.id} · ${chat.workspace}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        state.status?.let { status ->
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Entries(state: ConversationState, modifier: Modifier) {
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
        itemsIndexed(items = state.entries) { _, entry -> EntryRow(entry = entry) }
    }
}

@Composable
private fun EntryRow(entry: ConversationEntry) {
    val fromUser: Boolean =
        entry.kind == EntryKind.Spoken || entry.kind == EntryKind.Typed || entry.kind == EntryKind.NotSent
    val alignment: Alignment = when {
        entry.kind == EntryKind.Notice || entry.kind == EntryKind.Unknown -> Alignment.Center
        fromUser -> Alignment.CenterEnd
        else -> Alignment.CenterStart
    }
    val background: Color = when {
        entry.kind == EntryKind.Notice -> Color.Transparent
        fromUser -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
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
        }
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

@Composable
private fun connectionColor(connection: ConnectionState): Color = when (connection) {
    ConnectionState.Connected -> signalColors.positive
    ConnectionState.Connecting, ConnectionState.Reconnecting -> signalColors.caution
    ConnectionState.Failed, ConnectionState.Replaced -> MaterialTheme.colorScheme.error
    ConnectionState.Disconnected -> MaterialTheme.colorScheme.outline
}

private fun connectionLabel(connection: ConnectionState): String = when (connection) {
    ConnectionState.Disconnected -> "Disconnected"
    ConnectionState.Connecting -> "Connecting"
    ConnectionState.Connected -> "Connected"
    ConnectionState.Reconnecting -> "Reconnecting"
    ConnectionState.Replaced -> "Replaced"
    ConnectionState.Failed -> "Not connected"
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
