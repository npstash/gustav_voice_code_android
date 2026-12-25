package io.github.npstash.gustav.voicecode.core.access

import io.github.npstash.gustav.voicecode.core.UNLOCK_RENEW_TIME
import io.github.npstash.gustav.voicecode.core.UNLOCK_VALID_TIME
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.ports.AppExit
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.Clock
import io.github.npstash.gustav.voicecode.core.ports.DeviceLock
import io.github.npstash.gustav.voicecode.core.ports.UnlockResult
import io.github.npstash.gustav.voicecode.core.session.Session
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The connection is active: the app connects, is connected or connects again. */
internal val ConnectionState.active: Boolean
    get() = this == ConnectionState.Connecting || this == ConnectionState.Connected || this == ConnectionState.Reconnecting

/**
 * The unlock of the app with the lock of the phone (REQ-031), and the visibility of the app.
 * A successful unlock approves each later request for UNLOCK_VALID_TIME. It does not survive a restart.
 */
class AccessLogic(
    private val lock: DeviceLock,
    private val exit: AppExit,
    private val session: Session,
    private val clock: Clock,
    private val log: AppLog,
    private val scope: CoroutineScope,
) {
    private val prompt: Mutex = Mutex()
    private val mutableVisible: MutableStateFlow<Boolean> = MutableStateFlow(false)
    private val mutableCarVisible: MutableStateFlow<Boolean> = MutableStateFlow(false)
    private val lastUnlock: MutableStateFlow<Duration?> = MutableStateFlow(null)

    /** The connection started without an unlock, from the car view, and no unlock came after it. */
    private val withoutUnlock: MutableStateFlow<Boolean> = MutableStateFlow(false)
    private var started: Boolean = false

    /** Another app or the Home screen is not in front of the app. The screen off or locked does not change it. */
    val visible: StateFlow<Boolean> = mutableVisible.asStateFlow()

    /** The car view is on the screen of a car. It does not change [visible]. */
    val carVisible: StateFlow<Boolean> = mutableCarVisible.asStateFlow()

    private fun watchRenewal() {
        scope.launch {
            combine(mutableVisible, session.state, lastUnlock) { visible: Boolean, state, last: Duration? ->
                if (visible && state.connection.active) last else null
            }.distinctUntilChanged().collectLatest { last: Duration? ->
                if (last == null) {
                    return@collectLatest
                }
                val waited: Duration = clock.elapsed() - last
                if (waited < UNLOCK_RENEW_TIME) {
                    clock.wait(duration = UNLOCK_RENEW_TIME - waited)
                }
                log.info(message = "UNLOCK_RENEW_TIME passed since the last unlock: the app asks for the lock")
                request(renew = true)
            }
        }
    }

    /** The phone screen comes to the front during a connection without an unlock: the app asks for the lock. */
    private fun watchConnectionWithoutUnlock() {
        scope.launch {
            combine(mutableVisible, session.state, withoutUnlock) { visible: Boolean, state, without: Boolean ->
                visible && state.connection.active && without
            }.distinctUntilChanged().collect { ask: Boolean ->
                if (ask) {
                    log.info(message = "The phone screen shows a connection without an unlock: the app asks for the lock")
                    request(renew = false, onlyWithoutUnlock = true)
                }
            }
        }
    }

    init {
        watchRenewal()
        watchConnectionWithoutUnlock()
    }

    /** The screen of the app starts for the first time in this process: the app asks for the lock. */
    fun appStarted() {
        if (started) {
            return
        }
        started = true
        scope.launch { unlock() }
    }

    fun setVisible(visible: Boolean) {
        mutableVisible.value = visible
    }

    fun setCarVisible(visible: Boolean) {
        mutableCarVisible.value = visible
    }

    /** A connect started without an unlock. The next unlock of the phone screen approves the connection. */
    fun connectStartedWithoutUnlock() {
        withoutUnlock.value = true
    }

    /** Gives true if the app is unlocked: by a valid earlier unlock, without a lock of the phone, or by the user now. */
    suspend fun unlock(): Boolean = request(renew = false)

    /**
     * Each request that gives true approves the connection. With [onlyWithoutUnlock], the request asks only if the
     * connection still has no unlock: an earlier request can have approved or stopped it.
     */
    private suspend fun request(renew: Boolean, onlyWithoutUnlock: Boolean = false): Boolean = prompt.withLock {
        if (onlyWithoutUnlock && !withoutUnlock.value) {
            return@withLock true
        }
        val approved: Boolean = ask(renew = renew)
        withoutUnlock.value = false
        approved
    }

    private suspend fun ask(renew: Boolean): Boolean {
        val now: Duration = clock.elapsed()
        val last: Duration? = lastUnlock.value
        if (!lock.isSet()) {
            lastUnlock.value = now
            return true
        }
        val valid: Duration = if (renew) UNLOCK_RENEW_TIME else UNLOCK_VALID_TIME
        if (last != null && now - last < valid) {
            return true
        }
        return when (val result: UnlockResult = lock.unlock()) {
            is UnlockResult.Unlocked -> {
                log.info(message = "The user unlocked the app")
                lastUnlock.value = clock.elapsed()
                true
            }
            is UnlockResult.Failed -> {
                // The stop does nothing if the connection ended during the prompt.
                log.warning(message = "The unlock failed: ${result.reason}")
                session.stop(message = "The unlock failed: ${result.reason}")
                exit.close()
                false
            }
        }
    }
}
