package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.RpcOutcome
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/** The RPC error code of the SDK for a request that did not leave the phone. */
internal const val SEND_FAILED: Int = 1505

/** The wait between two tries to send a request. */
internal val SEND_RETRY_WAIT: Duration = 200.milliseconds

/** The maximum time in which the app tries to send a request. */
internal val SEND_WAIT_MAX: Duration = 10.seconds

/**
 * Sends a request again while the data channel of the room is not open. After a join, the SDK gives the room as
 * connected before this channel is open, and a request fails at once. The service never got such a request.
 */
internal suspend fun sendWhenOpen(send: suspend () -> RpcOutcome): RpcOutcome {
    var waited: Duration = Duration.ZERO
    while (true) {
        val outcome: RpcOutcome = send()
        if (outcome !is RpcOutcome.Error || outcome.code != SEND_FAILED || waited >= SEND_WAIT_MAX) {
            return outcome
        }
        delay(duration = SEND_RETRY_WAIT)
        waited += SEND_RETRY_WAIT
    }
}
