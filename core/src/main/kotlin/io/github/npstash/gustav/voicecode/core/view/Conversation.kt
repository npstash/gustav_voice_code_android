package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.access.active
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.model.AgentChat
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionChange
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ContentItem
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.DeliveryItem
import io.github.npstash.gustav.voicecode.core.model.DeliveryResult
import io.github.npstash.gustav.voicecode.core.model.EntryItem
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.model.HistoryEndItem
import io.github.npstash.gustav.voicecode.core.model.SpeechTimingItem
import io.github.npstash.gustav.voicecode.core.model.SpokenWord
import io.github.npstash.gustav.voicecode.core.model.StateItem
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.core.session.CallResult
import io.github.npstash.gustav.voicecode.core.session.ConnectStart
import io.github.npstash.gustav.voicecode.core.session.Session
import io.github.npstash.gustav.voicecode.core.session.SessionState
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The longest time by which the first sound of a speech can come before its first word times. */
val SOUND_EARLY_MAX: Duration = 1.seconds

enum class DeliveryStage {
    /** The call with the typed command has no answer yet. */
    Sending,
    Waiting,
    Accepted,
    Failed,
}

data class EntryDelivery(
    val stage: DeliveryStage,
    val reason: String? = null,
)

data class ConversationEntry(
    val id: Long?,
    val kind: EntryKind,
    val text: String,
    val original: String? = null,
    val language: String? = null,
    val noticeKind: String? = null,
    val agent: String? = null,
    val time: String? = null,
    val history: Boolean = false,
    /** The request of a typed command of this connection. */
    val request: String? = null,
    val delivery: EntryDelivery? = null,
    /** The entry is from the app: the service did not send it yet. */
    val local: Boolean = false,
) {
    /** The entry is a text of the agent: the user can copy it. */
    val canCopy: Boolean
        get() = kind == EntryKind.Reply || kind == EntryKind.Notice

    /** The service can speak the entry again: a text of the agent that the history of the service has. */
    val hasReplay: Boolean
        get() = canCopy && id != null
}

/** A replay that the service did not start. */
data class ReplayFailure(val entryId: Long, val message: String)

data class ConversationState(
    val connection: ConnectionState = ConnectionState.Disconnected,
    val connectionMessage: String? = null,
    /** A note of the app for the status area, e.g. that the voice went off without replies. */
    val notice: String? = null,
    /** The setting of the microphone. It can differ from the fact, e.g. while the voice is off. */
    val micOn: Boolean = true,
    /** The setting of the audio in both directions. */
    val voiceOn: Boolean = true,
    /** A call of the phone or of another app has the audio. */
    val callActive: Boolean = false,
    val conversationState: ConversationPhase? = null,
    val agent: String? = null,
    val agentState: AgentState? = null,
    val agentChat: AgentChat? = null,
    val status: String? = null,
    val entries: List<ConversationEntry> = emptyList(),
    val historyLoading: Boolean = false,
    /** The ID of the entry that the service speaks again, or that waits for it. */
    val replay: Long? = null,
    val replayFailure: ReplayFailure? = null,
    val canSend: Boolean = false,
    /** The load of the content: the load of the last change `Connected`. */
    val load: Int = 0,
    /** The speech of a reply, a notice or a replay whose words the view highlights, or null. */
    val speech: SpeechHighlight? = null,
) {
    /** The app connects or is connected: the user can change the settings of the audio. */
    val canSetMic: Boolean
        get() = connection == ConnectionState.Connecting || connection == ConnectionState.Connected ||
            connection == ConnectionState.Reconnecting

    /** During a call, the voice cannot go on. */
    val canSetVoice: Boolean
        get() = canSetMic && (voiceOn || !callActive)

    /** The fact: the app can play the speech of the service. */
    val voiceActive: Boolean
        get() = connection == ConnectionState.Connected && voiceOn && !callActive

    /** The fact: the audio of the microphone goes to the service. */
    val micActive: Boolean
        get() = voiceActive && micOn

    /** The colour of the background. */
    val tone: Tone
        get() = tone(state = this)

    /** The sound that moves the background. */
    val soundSource: SoundSource
        get() = soundSource(state = this)

    /** The service can speak an entry again. */
    val canReplay: Boolean
        get() = voiceActive

    /** The phase of the conversation for the state line. Without audio of the microphone, the service does not listen. */
    val shownPhase: ConversationPhase?
        get() = if (!micActive && conversationState == ConversationPhase.Listening) null else conversationState
}

sealed interface ConversationAction {
    data object Connect : ConversationAction

    /** A Connect of a view that needs no unlock, e.g. the car view. The phone screen asks for the lock later. */
    data object ConnectWithoutUnlock : ConversationAction

    data object Disconnect : ConversationAction

    data class SetMic(val on: Boolean) : ConversationAction

    data class SendTyped(val text: String) : ConversationAction

    /** Switches the audio in both directions off or on. */
    data class SetVoice(val on: Boolean) : ConversationAction

    /** Speaks the entry again. If the entry is spoken again now, or waits for it, stops that. */
    data class Replay(val entryId: Long) : ConversationAction
}

/** The logic of the view Conversation: turns the actions and the content items into states. */
class ConversationLogic(
    private val session: Session,
    private val configuration: Configuration,
    private val navigation: NavigationLogic,
    private val settings: SettingsLogic,
    private val unlock: suspend () -> Boolean,
    private val startedWithoutUnlock: () -> Unit,
    private val clock: Clock,
    soundStarts: Flow<Duration>,
    private val scope: CoroutineScope,
) {
    private val mutableState: MutableStateFlow<ConversationState> = MutableStateFlow(ConversationState())
    private val calls: ViewCalls = ViewCalls(session = session)
    private var entriesMax: Int = configuration.load().config.chatEntriesMax

    /** The time at which the first words of the current speech came. Its first sound from SOUND_EARLY_MAX before it starts it. */
    private var speechCame: Duration = Duration.ZERO

    /**
     * The starts of the sound of the service in the last SOUND_EARLY_MAX, the oldest first. A start while another
     * speech plays belongs to that speech: it is not in the list.
     */
    private val recentStarts: ArrayDeque<Duration> = ArrayDeque()

    val state: StateFlow<ConversationState> = mutableState.asStateFlow()

    init {
        // The session is the only owner of the settings of the user.
        scope.launch {
            session.state.collect { current: SessionState ->
                mutableState.update { it.copy(
                        micOn = current.micOn,
                        voiceOn = current.voiceOn,
                        callActive = current.callActive,
                    )
                }
            }
        }
        // The first sound of the service after the first words of a speech starts the time of its words, one time.
        scope.launch {
            soundStarts.collect { start: Duration ->
                val current: ConversationState = mutableState.value
                val othersPlay: Boolean = current.speech?.startedAt != null && current.conversationState == ConversationPhase.Speaking
                if (!othersPlay) {
                    recentStarts.addLast(start)
                }
                while (recentStarts.isNotEmpty() && recentStarts.first() < start - SOUND_EARLY_MAX) {
                    recentStarts.removeFirst()
                }
                mutableState.update { state ->
                    val speech: SpeechHighlight? = state.speech
                    if (speech != null && speech.startedAt == null && start >= speechCame - SOUND_EARLY_MAX) {
                        state.copy(speech = speech.copy(startedAt = start))
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun onAction(action: ConversationAction) {
        when (action) {
            is ConversationAction.Connect -> connect()
            is ConversationAction.ConnectWithoutUnlock -> connectWithoutUnlock()
            is ConversationAction.Disconnect -> session.disconnect()
            is ConversationAction.SetMic -> session.setMic(on = action.on)
            is ConversationAction.SendTyped -> sendTyped(text = action.text.trim())
            is ConversationAction.SetVoice -> session.setVoice(on = action.on)
            is ConversationAction.Replay -> replay(entryId = action.entryId)
        }
    }

    /** Shows each note of the app in the status area. */
    fun showNotices(notices: StateFlow<String?>) {
        scope.launch { notices.collect { text -> mutableState.update { it.copy(notice = text) } } }
    }

    /** Gets one content item of the service. */
    fun receive(item: ContentItem) {
        mutableState.update { reduce(state = it, item = item) }
    }

    /** Gets one change of the connection state. */
    fun connectionChanged(change: ConnectionChange) {
        mutableState.update { onConnection(state = it, change = change) }
    }

    private fun connect() {
        settings.reload()
        val ready: Boolean = !session.state.value.connection.active &&
            configuration.load().config.missingForConnect.isEmpty()
        if (!ready) {
            start()
            return
        }
        // A Connect asks for the lock of the phone.
        scope.launch {
            if (unlock()) {
                start()
            }
        }
    }

    private fun connectWithoutUnlock() {
        settings.reload()
        if (start() is ConnectStart.Started) {
            startedWithoutUnlock()
        }
    }

    private fun start(): ConnectStart {
        val start: ConnectStart = session.connect()
        when (start) {
            is ConnectStart.Missing -> {
                settings.showMissing(keys = start.keys)
                navigation.onAction(NavigationAction.Open(view = AppView.Settings))
            }
            is ConnectStart.Started -> settings.connectStarted()
            is ConnectStart.Active -> Unit
        }
        return start
    }

    private fun sendTyped(text: String) {
        if (text.isEmpty() || !mutableState.value.canSend) {
            return
        }
        val request: String = session.newRequest()
        val entry = ConversationEntry(
            id = null,
            kind = EntryKind.Typed,
            text = text,
            request = request,
            delivery = EntryDelivery(stage = DeliveryStage.Sending),
            local = true,
        )
        calls.start(request = request)
        mutableState.update { it.copy(entries = trim(entries = it.entries + entry)) }
        scope.launch {
            val result: CallResult = session.sendTyped(request = request, text = text)
            calls.end(request = request, result = result)
            if (result is CallResult.Failed) {
                setDelivery(
                    request = request,
                    delivery = EntryDelivery(stage = DeliveryStage.Failed, reason = result.message),
                )
            }
        }
    }

    private fun replay(entryId: Long) {
        val state: ConversationState = mutableState.value
        val start: Boolean = state.replay != entryId
        if (!state.canReplay || (start && state.entries.none { it.id == entryId && it.hasReplay })) {
            return
        }
        // The state of the service follows: a second tap before it must stop the replay.
        mutableState.update { it.copy(replay = if (start) entryId else null, replayFailure = null) }
        scope.launch {
            val result: CallResult = session.replay(entry = entryId, active = start)
            if (start && result is CallResult.Failed) {
                mutableState.update {
                    it.copy(
                        replay = if (it.replay == entryId) null else it.replay,
                        replayFailure = ReplayFailure(entryId = entryId, message = result.message),
                    )
                }
            }
        }
    }

    private fun setDelivery(request: String, delivery: EntryDelivery) {
        mutableState.update { state ->
            state.copy(entries = state.entries.map { if (it.request == request) it.copy(delivery = delivery) else it })
        }
    }

    private fun reduce(state: ConversationState, item: ContentItem): ConversationState {
        val start: ConversationState = state
        return when (item) {
            is StateItem -> start.copy(
                conversationState = item.state,
                agent = item.agent,
                agentState = item.agentState,
                agentChat = item.chat,
                status = item.status,
                replay = item.replay,
                // The end of the phase Speaking ends the speech at once, also one that did not get its sound.
                speech = start.speech.takeUnless {
                    start.conversationState == ConversationPhase.Speaking && item.state != ConversationPhase.Speaking
                },
            )
            is SpeechTimingItem -> start.copy(speech = onSpeechTiming(speech = start.speech, item = item))
            is EntryItem -> {
                // An entry with another ID ends a speech that did not get its sound: no later sound belongs to it.
                val pending: SpeechHighlight? = start.speech
                val ends: Boolean = pending != null && pending.startedAt == null && !item.history && item.id != pending.entryId
                onEntry(state = if (ends) start.copy(speech = null) else start, item = item)
            }
            is HistoryEndItem -> start.copy(historyLoading = false)
            is DeliveryItem -> onDelivery(state = start, item = item)
            else -> start
        }
    }

    private fun onConnection(state: ConversationState, change: ConnectionChange): ConversationState {
        val connected: Boolean = change.connection == ConnectionState.Connected
        val keepsContent: Boolean = connected || change.connection == ConnectionState.Reconnecting
        if (change.connection == ConnectionState.Connecting) {
            entriesMax = configuration.load().config.chatEntriesMax
        }
        // The answer Welcome starts a load: the state Connected has a new load, and the content starts again.
        val newLoad: Boolean = connected && change.load != state.load
        val base: ConversationState = when {
            !keepsContent -> clearContent(state = state)
            newLoad -> {
                // A typed command without its result stays, so that the user sees a failure of it.
                val kept: Set<String> = calls.keptIn(load = change.load)
                clearContent(state = state).copy(entries = state.entries.filter { it.local && it.request in kept })
            }
            else -> state
        }
        return base.copy(
            connection = change.connection,
            connectionMessage = change.message,
            canSend = connected,
            load = change.load,
        )
    }

    private fun clearContent(state: ConversationState): ConversationState = state.copy(
        conversationState = null,
        agent = null,
        agentState = null,
        agentChat = null,
        status = null,
        replay = null,
        replayFailure = null,
        entries = emptyList(),
        historyLoading = false,
        speech = null,
    )

    /**
     * The words of one sentence of a speech. The words of another entry, or words that start at or before the start of
     * the last known word, start a new speech: e.g. a replay of the same entry.
     */
    private fun onSpeechTiming(speech: SpeechHighlight?, item: SpeechTimingItem): SpeechHighlight? {
        if (item.words.isEmpty()) {
            return speech
        }
        val known: List<SpokenWord> = speech?.takeIf { it.entryId == item.entry }?.words.orEmpty()
        val firstStart: Int = item.words.minOf { it.startMs }
        val continues: Boolean = speech != null && known.isNotEmpty() && firstStart > known.maxOf { it.startMs }
        if (speech != null && continues) {
            return speech.copy(words = (known + item.words).sortedBy { it.startMs })
        }
        speechCame = clock.elapsed()
        // The sound can start a short time before its words come: the newest start before them is its start.
        val early: Duration? = recentStarts.lastOrNull { it >= speechCame - SOUND_EARLY_MAX && it <= speechCame }
        return SpeechHighlight(entryId = item.entry, words = item.words.sortedBy { it.startMs }, startedAt = early)
    }

    private fun onEntry(state: ConversationState, item: EntryItem): ConversationState {
        val entry = ConversationEntry(
            id = item.id,
            kind = item.kind,
            text = item.text,
            original = item.original,
            language = item.language,
            noticeKind = item.noticeKind,
            agent = item.agent,
            time = item.time,
            history = item.history,
        )
        if (item.history) {
            // The first entry of the history replaces the entries of the service. The entries of the app stay after it.
            val (own: List<ConversationEntry>, others: List<ConversationEntry>) = state.entries.partition { it.local }
            val before: List<ConversationEntry> = if (state.historyLoading) others else emptyList()
            if (item.kind == EntryKind.Typed) {
                // The history has a typed command of the app that waits for its result: its entry takes the place
                // of the entry of the app. The newest entry of the history with the text is the command.
                val waiting: ConversationEntry? = own.firstOrNull { it.text == item.text }
                    ?: before.lastOrNull { it.history && it.request != null && it.text == item.text }
                if (waiting != null) {
                    val merged: ConversationEntry = entry.copy(request = waiting.request, delivery = waiting.delivery)
                    val earlier: List<ConversationEntry> =
                        before.map { if (it === waiting) it.copy(request = null, delivery = null) else it }
                    return state.copy(
                        entries = trim(entries = earlier + merged + own.filter { it !== waiting }),
                        historyLoading = true,
                    )
                }
            }
            return state.copy(entries = trim(entries = before + entry + own), historyLoading = true)
        }
        if (item.kind != EntryKind.Typed) {
            return state.copy(entries = trim(entries = state.entries + entry))
        }
        // The service sent a typed command of the app: its entry takes the place of the entry of the app.
        val local: Int = state.entries.indexOfFirst { it.local && it.text == item.text }
        if (local < 0) {
            return state.copy(entries = trim(entries = state.entries + entry))
        }
        val sent: ConversationEntry = state.entries[local]
        val merged: ConversationEntry = entry.copy(request = sent.request, delivery = sent.delivery)
        return state.copy(entries = state.entries.toMutableList().also { it[local] = merged })
    }

    private fun ended(entry: ConversationEntry): Boolean =
        entry.delivery?.stage == DeliveryStage.Accepted || entry.delivery?.stage == DeliveryStage.Failed

    private fun onDelivery(state: ConversationState, item: DeliveryItem): ConversationState {
        val delivery = EntryDelivery(stage = stage(result = item.result), reason = item.reason)
        val own: Int = state.entries.indexOfFirst { it.request == item.request }
        if (own < 0) {
            return state
        }
        val entries: MutableList<ConversationEntry> = state.entries.toMutableList()
        entries[own] = entries[own].copy(delivery = delivery)
        // The delivery ended and the entry of the app is still there: a typed entry of the service that came
        // after it, with another text, is the same command. The entry of the app goes away.
        val later: Int = if (entries[own].local && ended(entry = entries[own])) {
            (own + 1 until entries.size).firstOrNull { index ->
                val entry: ConversationEntry = entries[index]
                entry.kind == EntryKind.Typed && !entry.local && !entry.history && entry.request == null
            } ?: -1
        } else {
            -1
        }
        if (later >= 0) {
            entries[later] = entries[later].copy(request = item.request, delivery = delivery)
            entries.removeAt(own)
        }
        return state.copy(entries = entries)
    }

    private fun trim(entries: List<ConversationEntry>): List<ConversationEntry> = entries.takeLast(entriesMax)

    private fun stage(result: DeliveryResult): DeliveryStage = when (result) {
        DeliveryResult.Waiting -> DeliveryStage.Waiting
        DeliveryResult.Accepted -> DeliveryStage.Accepted
        DeliveryResult.Failed -> DeliveryStage.Failed
        // A result that the app does not know: the delivery did not end.
        DeliveryResult.Unknown -> DeliveryStage.Waiting
    }
}
