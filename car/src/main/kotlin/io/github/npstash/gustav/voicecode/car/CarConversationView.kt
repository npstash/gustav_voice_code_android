package io.github.npstash.gustav.voicecode.car

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import io.github.npstash.gustav.voicecode.background.BackgroundStyle
import io.github.npstash.gustav.voicecode.background.FlameStyle
import io.github.npstash.gustav.voicecode.background.SoundFrame
import io.github.npstash.gustav.voicecode.background.VoiceBackground
import io.github.npstash.gustav.voicecode.core.model.AgentChat
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.ports.SoundLevel
import io.github.npstash.gustav.voicecode.core.view.ConversationEntry
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.Tone
import io.github.npstash.gustav.voicecode.theme.AgentColors
import io.github.npstash.gustav.voicecode.theme.BoxLook
import io.github.npstash.gustav.voicecode.theme.Design
import io.github.npstash.gustav.voicecode.theme.ToneColors
import io.github.npstash.gustav.voicecode.theme.VoiceCodeTheme
import io.github.npstash.gustav.voicecode.theme.signalColors

/**
 * The factor of each size of the phone design on the car screen.
 * The body text of 16 sp of an entry becomes about 26 sp: a driver can read it with a short look.
 */
internal const val CAR_SCALE: Float = 1.6f

/**
 * Draws the conversation on the car screen. The background fills the whole surface.
 * The text stays in `visibleArea`, in pixels of the surface; null is the whole surface.
 * The newest entry is at the bottom. `entries` holds the position of the list: its first item is the newest entry.
 */
@Composable
internal fun CarConversationView(
    state: ConversationState,
    background: BackgroundStyle,
    sound: () -> SoundLevel,
    visibleArea: IntRect?,
    entries: LazyListState,
) {
    VoiceCodeTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            VoiceBackground(
                style = background,
                color = toneColor(tone = state.tone),
                flames = designFlames,
                moving = state.voiceActive,
                sound = { sound().let { SoundFrame(bands = it.bands, speech = it.speech) } },
            )
            val density: Density = LocalDensity.current
            val area: Modifier = if (visibleArea == null) {
                Modifier.fillMaxSize()
            } else {
                with(density) {
                    Modifier
                        .offset { IntOffset(x = visibleArea.left, y = visibleArea.top) }
                        .size(width = visibleArea.width.toDp(), height = visibleArea.height.toDp())
                }
            }
            // The area has the density of the surface. Only its content has the larger sizes.
            Box(modifier = area) {
                CompositionLocalProvider(LocalDensity provides Density(density = density.density * CAR_SCALE, fontScale = density.fontScale)) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(paddingValues = Design.Screen.padding),
                        verticalArrangement = Arrangement.spacedBy(Design.Screen.gap),
                    ) {
                        StateLines(state = state)
                        Entries(state = state, entries = entries, modifier = Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }
    }
}

/** The connection, the agent with its state and the phase, the chat of the agent, the latest action, and a note or an error. */
@Composable
private fun StateLines(state: ConversationState) {
    val agentState: AgentState? = state.agentState
    val parts: List<AnnotatedString> = listOfNotNull(
        AnnotatedString(text = connectionLabel(connection = state.connection)),
        state.agent?.let { AnnotatedString(text = it) },
        if (state.agent != null) {
            AnnotatedString(
                text = agentState?.let { agentStateLabel(state = it) } ?: "no connection",
                spanStyle = SpanStyle(color = agentStateColor(state = agentState)),
            )
        } else {
            null
        },
        // The agent works: the phase says the same.
        state.shownPhase?.takeIf { it != ConversationPhase.Working || agentState != AgentState.Working }
            ?.let { AnnotatedString(text = phaseLabel(phase = it)) },
    )
    val line: AnnotatedString = buildAnnotatedString {
        parts.forEachIndexed { index: Int, part: AnnotatedString ->
            if (index > 0) {
                append(" · ")
            }
            append(part)
        }
    }
    Column {
        StateLine(text = line, style = Design.Status.agent)
        state.agentChat?.let { chat: AgentChat ->
            StateLine(text = AnnotatedString(text = "${chat.title ?: chat.id} · ${chat.workspace}"), style = Design.Status.agent)
        }
        state.status?.let { StateLine(text = AnnotatedString(text = it), style = Design.Status.action) }
        listOfNotNull(state.connectionMessage, state.notice).joinToString(separator = " · ").ifEmpty { null }?.let { message: String ->
            val color: Color = if (state.connection == ConnectionState.Connected) signalColors.caution else Design.Status.error.color
            StateLine(text = AnnotatedString(text = message), style = Design.Status.error.copy(color = color))
        }
    }
}

@Composable
private fun StateLine(text: AnnotatedString, style: TextStyle) {
    Text(text = text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Entries(state: ConversationState, entries: LazyListState, modifier: Modifier) {
    val panel: BoxLook = Design.ConversationPanel.look
    val shape: RoundedCornerShape = RoundedCornerShape(size = panel.radius)
    val framed: Modifier = modifier
        .background(color = panel.fill, shape = shape)
        .border(width = panel.strokeWidth, color = panel.stroke, shape = shape)
    if (state.entries.isEmpty()) {
        Box(modifier = framed, contentAlignment = Alignment.Center) {
            Text(
                text = if (state.connection == ConnectionState.Connected) "No entries" else "No connection",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    // The list starts at the bottom with the newest entry. Thus a new entry shows when the list is at the bottom.
    LazyColumn(
        modifier = framed,
        state = entries,
        reverseLayout = true,
        contentPadding = Design.ConversationPanel.padding,
        verticalArrangement = Arrangement.spacedBy(space = Design.ConversationPanel.gap, alignment = Alignment.Bottom),
    ) {
        items(items = state.entries.asReversed()) { entry: ConversationEntry -> EntryRow(entry = entry) }
    }
}

@Composable
private fun EntryRow(entry: ConversationEntry) {
    val look: Design.BubbleLook = Design.Bubble.look(kind = bubbleKind(kind = entry.kind))
    val alignment: Alignment = when (entry.kind) {
        EntryKind.Notice, EntryKind.Unknown -> Alignment.Center
        EntryKind.Spoken, EntryKind.Typed -> Alignment.CenterEnd
        EntryKind.Reply -> Alignment.CenterStart
    }
    val size: Modifier = if (look.hugWidth) Modifier.widthIn(max = look.maxWidth) else Modifier.fillMaxWidth()
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Column(
            modifier = size
                .background(color = look.fill, shape = RoundedCornerShape(size = look.radius))
                .padding(paddingValues = look.padding),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text = entryLabel(kind = entry.kind), style = look.header)
            Text(text = entry.text, style = look.text)
        }
    }
}

private fun bubbleKind(kind: EntryKind): Design.BubbleKind = when (kind) {
    EntryKind.Spoken -> Design.BubbleKind.Spoken
    EntryKind.Typed -> Design.BubbleKind.Typed
    EntryKind.Reply -> Design.BubbleKind.Reply
    EntryKind.Notice, EntryKind.Unknown -> Design.BubbleKind.Notice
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

private fun phaseLabel(phase: ConversationPhase): String = when (phase) {
    ConversationPhase.Listening -> "Listening"
    ConversationPhase.Transcribing -> "Transcribing"
    ConversationPhase.Working -> "Working"
    ConversationPhase.Speaking -> "Speaking"
    ConversationPhase.Unknown -> "Other state"
}

private fun entryLabel(kind: EntryKind): String = when (kind) {
    EntryKind.Spoken -> "spoken"
    EntryKind.Typed -> "typed"
    EntryKind.Reply -> "reply"
    EntryKind.Notice -> "notice"
    EntryKind.Unknown -> "entry"
}

/** The state of the connection in words. The row Connection of the template uses the same words. */
internal fun connectionLabel(connection: ConnectionState): String = when (connection) {
    ConnectionState.Disconnected, ConnectionState.Failed, ConnectionState.Replaced -> "Disconnected"
    ConnectionState.Connecting -> "Connecting"
    ConnectionState.Connected -> "Connected"
    ConnectionState.Reconnecting -> "Reconnecting"
}
