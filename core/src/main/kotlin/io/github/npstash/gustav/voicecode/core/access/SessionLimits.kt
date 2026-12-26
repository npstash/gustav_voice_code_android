package io.github.npstash.gustav.voicecode.core.access

import io.github.npstash.gustav.voicecode.core.config.AppConfig
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.core.session.Session
import io.github.npstash.gustav.voicecode.core.session.SessionState
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** One timer: it runs while its key is not null, and starts again from zero at each new key. */
private data class TimerKey(val generation: Long, val timeout: Duration)

/** The time limits, in the order of their effects when more than one is due at the same time. */
private enum class Limit {
    /** The voice was on without a reply: the voice goes off. */
    VoiceIdle,

    /** The voice was off: the app disconnects. */
    VoiceOff,

    /** The app was in the background: the app disconnects. */
    Background,
}

/** A limit whose time ended: its timeout, and the elapsed time of the clock at that end. */
private data class Due(val timeout: Duration, val since: Duration)

/**
 * The time limits of a connection: the voice goes off without replies, and the app disconnects after the
 * voice was off or after a time in the background.
 * The timers run also while the car view is visible. A limit that is due then waits until the car view goes away.
 * A held limit goes away when its timer starts again, e.g. after a new entry.
 */
class SessionLimits(
    private val session: Session,
    private val conversation: StateFlow<ConversationState>,
    private val visible: StateFlow<Boolean>,
    private val carVisible: StateFlow<Boolean>,
    private val configuration: Configuration,
    private val clock: Clock,
    private val log: AppLog,
    private val scope: CoroutineScope,
) {
    private val entries: MutableStateFlow<Long> = MutableStateFlow(0)
    private val config: MutableStateFlow<AppConfig> = MutableStateFlow(configuration.load().config)
    private val mutableNotice: MutableStateFlow<String?> = MutableStateFlow(null)

    /** The limits whose time ended. They take effect when the car view is not visible. */
    private val due: MutableStateFlow<Map<Limit, Due>> = MutableStateFlow(emptyMap())

    /** A note for the status area, e.g. that the voice went off without replies. */
    val notice: StateFlow<String?> = mutableNotice.asStateFlow()

    /** A new conversation entry came. */
    fun entryCame() {
        entries.value += 1
    }

    /** A value of the configuration changed: each running timer starts again from zero with the new value. */
    fun configChanged() {
        config.value = configuration.load().config
    }

    init {
        val connection: Flow<SessionState> = session.state
        // The voice without replies.
        watch(
            limit = Limit.VoiceIdle,
            key = combine(connection, conversation, entries, config) { state, view, count, values ->
                val busy: Boolean = view.conversationState == ConversationPhase.Working ||
                    view.conversationState == ConversationPhase.Speaking || view.agentState == AgentState.Working ||
                    view.replay != null
                val runs: Boolean = state.connection == ConnectionState.Connected && state.voiceOn && !state.callActive && !busy
                if (runs) TimerKey(generation = count, timeout = values.voiceIdleTimeout) else null
            },
        )
        // The voice off.
        watch(
            limit = Limit.VoiceOff,
            key = combine(connection, config) { state, values ->
                if (state.connection.active && !state.voiceOn) TimerKey(generation = 0, timeout = values.voiceOffTimeout) else null
            },
        )
        // The background.
        watch(
            limit = Limit.Background,
            key = combine(connection, visible, config) { state, shown, values ->
                if (state.connection.active && !shown) TimerKey(generation = 0, timeout = values.backgroundTimeMax) else null
            },
        )
        // One place applies each due limit, in the order of the limits, while the car view is not visible.
        scope.launch {
            combine(due, carVisible) { limits: Map<Limit, Due>, car: Boolean -> if (car) emptyMap() else limits }
                .collect { limits: Map<Limit, Due> ->
                    if (limits.isNotEmpty()) {
                        due.value -= limits.keys
                        apply(limits = limits)
                    }
                }
        }
        // The note of the voice goes away when the voice goes on, and at the next connect.
        scope.launch {
            connection.map { it.voiceOn || !it.connection.active }.distinctUntilChanged().collect { clear ->
                if (clear) {
                    mutableNotice.value = null
                }
            }
        }
    }

    /**
     * The voice goes off first. Then the app disconnects one time, with the reason of the limit whose time ended first.
     * Of two limits that ended at the same time, the voice off gives the reason.
     */
    private fun apply(limits: Map<Limit, Due>) {
        limits[Limit.VoiceIdle]?.let { idle: Due ->
            log.info(message = "No conversation entry for ${idle.timeout}: the voice goes off")
            session.setVoice(on = false)
            mutableNotice.value = "Voice off: no reply for ${idle.timeout.inWholeMinutes} min"
        }
        val voiceOff: Due? = limits[Limit.VoiceOff]
        val background: Due? = limits[Limit.Background]
        when {
            voiceOff != null && (background == null || voiceOff.since <= background.since) ->
                session.stop(message = "The voice was off for ${voiceOff.timeout.inWholeMinutes} min")
            background != null ->
                session.stop(message = "The app was in the background for ${background.timeout.inWholeMinutes} min")
        }
    }

    /** A new key ends the timer before it, and removes its limit from the due limits. */
    private fun watch(limit: Limit, key: Flow<TimerKey?>) {
        scope.launch {
            key.distinctUntilChanged().collectLatest { current: TimerKey? ->
                if (current != null) {
                    clock.wait(duration = current.timeout)
                    due.value += limit to Due(timeout = current.timeout, since = clock.elapsed())
                    try {
                        awaitCancellation()
                    } finally {
                        due.value -= limit
                    }
                }
            }
        }
    }
}
