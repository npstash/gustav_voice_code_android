package io.github.npstash.gustav.voicecode.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DeliveryStage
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

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** The entries of the conversation in their frame, with the footer below them. `scale` gives the size of the entries and of the footer. */
@Composable
internal fun Entries(
    state: ConversationState,
    onAction: (ConversationAction) -> Unit,
    modifier: Modifier,
    canCopy: Boolean,
    scale: Float,
    footer: @Composable () -> Unit,
) {
    val listState = rememberLazyListState()
    // The newest entry is at the bottom: the list follows it.
    LaunchedEffect(state.entries.size) {
        if (state.entries.isNotEmpty()) {
            listState.scrollToItem(index = state.entries.size - 1)
        }
    }
    // The list gets less height, e.g. for a new line of the footer: the newest entry stays visible if it was visible.
    LaunchedEffect(listState) {
        var height: Int = 0
        var atEnd: Boolean = true
        snapshotFlow { listState.layoutInfo.viewportSize.height to !listState.canScrollForward }.collect { (newHeight: Int, newAtEnd: Boolean) ->
            if (atEnd && newHeight < height) {
                listState.scrollBy(value = (height - newHeight).toFloat())
                atEnd = !listState.canScrollForward
            } else {
                atEnd = newAtEnd
            }
            height = newHeight
        }
    }
    val panel: BoxLook = Design.ConversationPanel.look
    val shape: RoundedCornerShape = RoundedCornerShape(size = panel.radius)
    val density: Density = LocalDensity.current
    val scaled: Density = Density(density = density.density * scale, fontScale = density.fontScale)
    Column(modifier = modifier.dottedGlow(look = panel).background(color = panel.fill, shape = shape).clip(shape = shape)) {
        if (state.entries.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (state.connection == ConnectionState.Connected) "No entries" else "No connection",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = Design.ConversationPanel.padding,
                verticalArrangement = Arrangement.spacedBy(space = Design.ConversationPanel.gap, alignment = Alignment.Bottom),
            ) {
                itemsIndexed(items = state.entries) { _, entry ->
                    CompositionLocalProvider(LocalDensity provides scaled) {
                        EntryRow(entry = entry, state = state, onAction = onAction, canCopy = canCopy)
                    }
                }
            }
        }
        CompositionLocalProvider(LocalDensity provides scaled) { footer() }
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
private fun EntryRow(entry: ConversationEntry, state: ConversationState, onAction: (ConversationAction) -> Unit, canCopy: Boolean) {
    val fromUser: Boolean = entry.kind == EntryKind.Spoken || entry.kind == EntryKind.Typed
    val look: Design.BubbleLook = Design.Bubble.look(kind = bubbleKind(kind = entry.kind))
    val alignment: Alignment = when {
        entry.kind == EntryKind.Notice || entry.kind == EntryKind.Unknown -> Alignment.Center
        fromUser -> Alignment.CenterEnd
        else -> Alignment.CenterStart
    }
    val size: Modifier = if (look.hugWidth) Modifier.widthIn(max = look.maxWidth) else Modifier.fillMaxWidth()
    // The icons below an entry that fills the row are at the start of its text.
    val columnAlignment: Alignment.Horizontal = when {
        alignment == Alignment.CenterEnd -> Alignment.End
        alignment == Alignment.Center && look.hugWidth -> Alignment.CenterHorizontally
        else -> Alignment.Start
    }
    Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = columnAlignment) {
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
        }
        if (entry.canCopy) {
            EntryActions(entry = entry, state = state, onAction = onAction, canCopy = canCopy)
        }
    }
}

/** The small icons of a text of the agent: copy, and speak again or stop. */
@Composable
private fun EntryActions(
    entry: ConversationEntry,
    state: ConversationState,
    onAction: (ConversationAction) -> Unit,
    canCopy: Boolean,
) {
    val clipboard: Clipboard = LocalClipboard.current
    val scope: CoroutineScope = rememberCoroutineScope()
    val icons: @Composable () -> Unit = {
        if (canCopy) {
            SmallIcon(icon = AudioIcons.copy, description = "Copy", enabled = true) {
                // The clipboard gets the text without the marks of Markdown.
                val text: String = if (isMarkdown(kind = entry.kind)) plainText(markdown = entry.text) else entry.text
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Voice Code", text))) }
            }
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
        modifier = Modifier.size(width = Design.Bubble.actionWidth, height = Design.Bubble.actionHeight),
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
internal fun TypedCommandRow(input: CommandInput, canSend: Boolean, onSend: (String) -> Unit) {
    val text: String = input.value.text
    val field: BoxLook = Design.CommandField.look
    val shape: RoundedCornerShape = RoundedCornerShape(size = field.radius)
    val placeholder: TextStyle = Design.CommandField.placeholder
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Design.Portrait.commandBarGap)) {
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
                        .dottedGlow(look = field)
                        // Without a text the background of the view is visible in the field.
                        .background(color = if (text.isEmpty()) Design.CommandField.emptyFill else field.fill, shape = shape)
                        .heightIn(min = Design.CommandField.height)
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
        RoundButton(
            icon = Icons.AutoMirrored.Filled.Send,
            description = "Send",
            state = null,
            circle = Circle.White,
            enabled = canSend && text.isNotBlank(),
            onClick = { input.send(canSend = canSend, onSend = onSend) },
            size = Design.Portrait.sendSize,
        )
    }
}

internal fun phaseLabel(phase: ConversationPhase): String = when (phase) {
    ConversationPhase.Listening -> "Listening"
    ConversationPhase.Transcribing -> "Transcribing"
    ConversationPhase.Working -> "Working"
    ConversationPhase.Speaking -> "Speaking"
    ConversationPhase.Unknown -> "Other state"
}

/** The bright colour of the state of the agent; null is no connection to the agent. */
internal fun agentStateColor(state: AgentState?): Color = when (state) {
    AgentState.Idle -> AgentColors.idle
    AgentState.Working -> AgentColors.working
    AgentState.Stopped -> AgentColors.stopped
    AgentState.Unknown, null -> AgentColors.other
}

internal fun agentStateLabel(state: AgentState): String = when (state) {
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
