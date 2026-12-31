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
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.isSpecified
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.model.SpokenWord
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.DeliveryStage
import io.github.npstash.gustav.voicecode.core.view.EntryDelivery
import io.github.npstash.gustav.voicecode.core.view.HighlightLayout
import io.github.npstash.gustav.voicecode.core.view.SpeechHighlight
import io.github.npstash.gustav.voicecode.theme.AgentColors
import io.github.npstash.gustav.voicecode.theme.Axis
import io.github.npstash.gustav.voicecode.theme.BoxLook
import io.github.npstash.gustav.voicecode.theme.Design
import io.github.npstash.gustav.voicecode.theme.signalColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** The places in the window of the list and of the text of the spoken entry, from their last layout. */
private class TextPlace(var listTop: Float = 0f, var top: Float = 0f, var height: Float = 0f)

/** The size and the position of the list in one layout. `atEnd`: the end of the newest entry is visible. */
private data class ListPlace(val size: IntSize, val count: Int, val first: Int, val offset: Int, val atEnd: Boolean)

/** The part of the height of the frame at which the line that the speech reads stays while the text scrolls. */
private const val READING_LINE: Float = 1f / 3f

/**
 * The entries of the conversation in their frame, with the footer below them. `scale` gives the size of the entries
 * and of the footer; `textScale` makes the text of each bubble larger by one more factor. The spoken words of the speech of the state get the highlight with `reach` characters on each
 * side of its peak; `elapsed` gives the time of the clock of the app.
 */
@Composable
internal fun Entries(
    state: ConversationState,
    onAction: (ConversationAction) -> Unit,
    modifier: Modifier,
    canCopy: Boolean,
    scale: Float,
    textScale: Float,
    reach: Int,
    elapsed: () -> Duration,
    footer: @Composable () -> Unit,
) {
    val listState = rememberLazyListState()
    val speech: SpeechHighlight? = state.speech
    val spoken: ConversationEntry? = speech?.let { current -> state.entries.lastOrNull { it.id == current.entryId && isMarkdown(kind = it.kind) } }
    val words: List<SpokenWord>? = speech?.words
    val layout: HighlightLayout? = remember(spoken?.text, words) {
        if (spoken != null && words != null) {
            HighlightLayout(text = spoken.text, shown = shownPositions(markdown = spoken.text), words = words)
        } else {
            null
        }
    }
    val startedAt: Duration? = speech?.startedAt
    val peak: MutableState<Double?> = remember { mutableStateOf(null) }
    // The peak follows the clock at each frame until the gradient left the known words. New words give a new layout:
    // the peak follows the clock again.
    LaunchedEffect(layout, startedAt, reach) {
        if (layout == null || startedAt == null) {
            peak.value = null
            return@LaunchedEffect
        }
        while (true) {
            val now: Double? = layout.peak(elapsedMs = (elapsed() - startedAt).inWholeMicroseconds / 1000.0, reach = reach)
            peak.value = now
            if (now == null) {
                break
            }
            withFrameMillis { }
        }
    }
    val highlight: TextHighlight? = remember(layout, reach) { layout?.let { TextHighlight(layout = it, peak = peak, reach = reach) } }
    // The speech plays from its first sound until the state removes it, also in a pause between two sentences.
    val playing: Boolean = startedAt != null
    val currentLayout: HighlightLayout? by rememberUpdatedState(newValue = layout)
    val currentEntries: List<ConversationEntry> by rememberUpdatedState(newValue = state.entries)
    val textPlace: TextPlace = remember { TextPlace() }
    // A scroll of the user stops the automatic scroll until the next reply or replay. Each scroll of the user goes
    // through the nested scroll, also with a mouse wheel or a rotary control; a scroll of the code does not.
    val userScrolled: MutableState<Boolean> = remember { mutableStateOf(false) }
    val userScroll: NestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                userScrolled.value = true
                return Offset.Zero
            }
        }
    }
    var jumpLater: Boolean by remember { mutableStateOf(false) }
    // The newest entry is at the bottom: the list follows it. While a speech plays, the list goes there after its end.
    LaunchedEffect(state.entries.size) {
        if (state.entries.isNotEmpty()) {
            if (playing) {
                jumpLater = true
            } else {
                listState.scrollToItem(index = state.entries.size - 1)
            }
        }
    }
    LaunchedEffect(speech == null) {
        if (speech == null && jumpLater) {
            jumpLater = false
            if (!userScrolled.value && currentEntries.isNotEmpty()) {
                listState.scrollToItem(index = currentEntries.size - 1)
            }
        }
    }
    // A reply, a notice or a replay starts: its bubble shows, with its top first if it is higher than the frame. Then
    // the line that the speech reads goes down to a third of the frame and stays there while the text scrolls.
    val spokenIndex: Int = spoken?.let { state.entries.lastIndexOf(element = it) } ?: -1
    val spokenId: Long? = spoken?.id
    LaunchedEffect(spokenId, startedAt) {
        // A change of the list, e.g. an entry that the list drops, does not start this again: it finds the entry by its ID.
        fun index(): Int = currentEntries.indexOfLast { it.id == spokenId && isMarkdown(kind = it.kind) }
        if (spokenId == null || startedAt == null || index() < 0) {
            return@LaunchedEffect
        }
        userScrolled.value = false
        val info: LazyListLayoutInfo = listState.layoutInfo
        val shown: LazyListItemInfo? = info.visibleItemsInfo.firstOrNull { it.index == index() }
        val visible: Boolean = shown != null && shown.offset >= info.viewportStartOffset &&
            shown.offset + shown.size <= info.viewportEndOffset
        if (!visible) {
            listState.scrollToItem(index = index())
        }
        snapshotFlow { peak.value }.collect { current: Double? ->
            val item: LazyListItemInfo? = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index() }
            val height: Int = listState.layoutInfo.viewportSize.height
            val count: Int = currentLayout?.count ?: 0
            if (current == null || userScrolled.value || item == null || item.size <= height || count == 0) {
                return@collect
            }
            val line: Float = textPlace.top - textPlace.listTop + textPlace.height * (current / count).coerceIn(0.0, 1.0).toFloat()
            val beyond: Float = line - height * READING_LINE
            if (beyond > 0f) {
                listState.scrollBy(value = beyond)
            }
        }
    }
    // The list gets another size or its entries get higher, e.g. for a new line of the footer or a new area on the screen
    // of a car: the end of the newest entry stays visible if it was visible. A scroll and a new entry do not start this.
    LaunchedEffect(listState) {
        var last: ListPlace? = null
        snapshotFlow {
            val info: LazyListLayoutInfo = listState.layoutInfo
            ListPlace(
                size = info.viewportSize,
                count = info.totalItemsCount,
                first = listState.firstVisibleItemIndex,
                offset = listState.firstVisibleItemScrollOffset,
                atEnd = !listState.canScrollForward,
            )
        }.collect { place: ListPlace ->
            val before: ListPlace? = last
            val sameEntries: Boolean = before != null && before.size != IntSize.Zero && before.count == place.count
            val scrolled: Boolean = before != null && before.size == place.size && (before.first != place.first || before.offset != place.offset)
            if (before != null && before.atEnd && !place.atEnd && sameEntries && !scrolled) {
                while (listState.canScrollForward && listState.scrollBy(value = place.size.height.toFloat()) > 0f) {
                    // Each step measures the entries that it shows.
                }
                last = place.copy(first = listState.firstVisibleItemIndex, offset = listState.firstVisibleItemScrollOffset, atEnd = !listState.canScrollForward)
            } else {
                last = place
            }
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
                modifier = Modifier.weight(1f).fillMaxWidth().nestedScroll(connection = userScroll).onGloballyPositioned { coordinates: LayoutCoordinates ->
                    textPlace.listTop = coordinates.positionInRoot().y
                },
                state = listState,
                contentPadding = Design.ConversationPanel.padding,
                verticalArrangement = Arrangement.spacedBy(space = Design.ConversationPanel.gap, alignment = Alignment.Bottom),
            ) {
                itemsIndexed(items = state.entries) { index: Int, entry: ConversationEntry ->
                    CompositionLocalProvider(LocalDensity provides scaled) {
                        EntryRow(
                            entry = entry,
                            state = state,
                            onAction = onAction,
                            canCopy = canCopy,
                            textScale = textScale,
                            highlight = if (index == spokenIndex) highlight else null,
                            textPlace = if (index == spokenIndex) textPlace else null,
                        )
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
private fun EntryRow(
    entry: ConversationEntry,
    state: ConversationState,
    onAction: (ConversationAction) -> Unit,
    canCopy: Boolean,
    textScale: Float,
    highlight: TextHighlight?,
    textPlace: TextPlace?,
) {
    val fromUser: Boolean = entry.kind == EntryKind.Spoken || entry.kind == EntryKind.Typed
    val look: Design.BubbleLook = Design.Bubble.look(kind = bubbleKind(kind = entry.kind))
    // The text of the bubble can be larger than the rest of the entry, e.g. in a car.
    val bodyText: TextStyle = if (textScale == 1f) {
        look.text
    } else {
        look.text.copy(
            fontSize = look.text.fontSize * textScale,
            lineHeight = if (look.text.lineHeight.isSpecified) look.text.lineHeight * textScale else look.text.lineHeight,
        )
    }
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
                    // The place of the text gives the line that the speech reads.
                    val place: Modifier = if (textPlace == null) {
                        Modifier
                    } else {
                        Modifier.onGloballyPositioned { coordinates: LayoutCoordinates ->
                            textPlace.top = coordinates.positionInRoot().y
                            textPlace.height = coordinates.size.height.toFloat()
                        }
                    }
                    MarkdownText(text = entry.text, style = bodyText, modifier = place, highlight = highlight)
                } else {
                    Text(text = entry.text, style = bodyText)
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
