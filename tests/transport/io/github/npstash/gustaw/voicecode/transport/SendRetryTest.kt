package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.RpcOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

private val notSent: RpcOutcome = RpcOutcome.Error(code = SEND_FAILED, message = "Failed to send")

class SendRetryTest {
    @Test
    fun aRequestBeforeTheDataChannelIsOpenGoesOutWhenItOpens() = runTest {
        var calls = 0
        val outcome: RpcOutcome = sendWhenOpen {
            calls += 1
            if (calls <= 3) notSent else RpcOutcome.Answer(payload = "welcome")
        }
        assertEquals(expected = RpcOutcome.Answer(payload = "welcome"), actual = outcome)
        assertEquals(expected = 4, actual = calls)
        assertEquals(expected = 600L, actual = currentTime)
    }

    @Test
    fun aDataChannelThatDoesNotOpenGivesTheErrorAfterTheMaximumTime() = runTest {
        val outcome: RpcOutcome = sendWhenOpen { notSent }
        assertEquals(expected = notSent, actual = outcome)
        assertEquals(expected = SEND_WAIT_MAX.inWholeMilliseconds, actual = currentTime)
    }

    @Test
    fun anErrorOfARequestThatWentOutIsNotRepeated() = runTest {
        var calls = 0
        val timeout: RpcOutcome = RpcOutcome.Error(code = 1502, message = "Response timeout")
        val outcome: RpcOutcome = sendWhenOpen {
            calls += 1
            timeout
        }
        assertEquals(expected = timeout, actual = outcome)
        assertEquals(expected = 1, actual = calls)
    }
}
