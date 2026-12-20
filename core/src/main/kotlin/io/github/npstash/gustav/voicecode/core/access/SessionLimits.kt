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

/**
 * The time limits of a connection: the voice goes off without replies (REQ-032), and the app disconnects after the
 * voice was off (REQ-033) or after a time in the background (REQ-034).
 */
class SessionLimits(
    private val session: Session,
    private val conversation: StateFlow<ConversationState>,
    private val visible: StateFlow<Boolean>,
    private val configuration: Configuration,
    private val clock: Clock,
    private val log: AppLog,
    private val scope: CoroutineScope,
) {
    private val entries: MutableStateFlow<Long> = MutableStateFlow(0)
    private val config: MutableStateFlow<AppConfig> = MutableStateFlow(configuration.load().config)
    private val mutableNotice: MutableStateFlow<String?> = MutableStateFlow(null)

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
            key = combine(connection, conversation, entries, config) { state, view, count, values ->
                val busy: Boolean = view.conversationState == ConversationPhase.Working ||
                    view.conversationState == ConversationPhase.Speaking || view.agentState == AgentState.Working ||
                    view.replay != null
                val runs: Boolean = state.connection == ConnectionState.Connected && state.voiceOn && !state.callActive && !busy
                if (runs) TimerKey(generation = count, timeout = values.voiceIdleTimeout) else null
            },
        ) { timeout: Duration ->
            log.info(message = "No conversation entry for $timeout: the voice goes off")
            session.setVoice(on = false)
            mutableNotice.value = "Voice off: no reply for ${timeout.inWholeMinutes} min"
        }
        // The voice off.
        watch(
            key = combine(connection, config) { state, values ->
                if (state.connection.active && !state.voiceOn) TimerKey(generation = 0, timeout = values.voiceOffTimeout) else null
            },
        ) { timeout: Duration ->
            session.stop(message = "The voice was off for ${timeout.inWholeMinutes} min")
        }
        // The background.
        watch(
            key = combine(connection, visible, config) { state, shown, values ->
                if (state.connection.active && !shown) TimerKey(generation = 0, timeout = values.backgroundTimeMax) else null
            },
        ) { timeout: Duration ->
            session.stop(message = "The app was in the background for ${timeout.inWholeMinutes} min")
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

    private fun watch(key: Flow<TimerKey?>, expired: (Duration) -> Unit) {
        scope.launch {
            key.distinctUntilChanged().collectLatest { current: TimerKey? ->
                if (current != null) {
                    clock.wait(duration = current.timeout)
                    expired(current.timeout)
                }
            }
        }
    }
}
