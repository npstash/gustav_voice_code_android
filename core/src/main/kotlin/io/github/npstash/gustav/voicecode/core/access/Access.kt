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
    private val lastUnlock: MutableStateFlow<Duration?> = MutableStateFlow(null)
    private var started: Boolean = false

    /** Another app or the Home screen is not in front of the app. The screen off or locked does not change it. */
    val visible: StateFlow<Boolean> = mutableVisible.asStateFlow()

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

    init {
        watchRenewal()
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

    /** Gives true if the app is unlocked: by a valid earlier unlock, without a lock of the phone, or by the user now. */
    suspend fun unlock(): Boolean = request(renew = false)

    private suspend fun request(renew: Boolean): Boolean = prompt.withLock {
        val now: Duration = clock.elapsed()
        val last: Duration? = lastUnlock.value
        if (!lock.isSet()) {
            lastUnlock.value = now
            return@withLock true
        }
        val valid: Duration = if (renew) UNLOCK_RENEW_TIME else UNLOCK_VALID_TIME
        if (last != null && now - last < valid) {
            return@withLock true
        }
        when (val result: UnlockResult = lock.unlock()) {
            is UnlockResult.Unlocked -> {
                log.info(message = "The user unlocked the app")
                lastUnlock.value = clock.elapsed()
                true
            }
            is UnlockResult.Failed -> {
                log.warning(message = "The unlock failed: ${result.reason}")
                session.stop(message = "The unlock failed: ${result.reason}")
                exit.close()
                false
            }
        }
    }
}
