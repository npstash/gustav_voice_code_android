package io.github.npstash.gustav.voicecode.transport

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

class SdkLogTest {
    @Test
    fun theReasonOfARefusedAnswerStays() {
        val message = "error setting remote description for answer: Old offer, ignoring. Expected: 3, actual: 2 "
        assertEquals(expected = message.trim(), actual = sdkLogText(message = message, error = null))
    }

    @Test
    fun theDataOfEachOtherMessageGoesAway() {
        listOf(
            "Received response while not connected. refresh_token: \"example-token\"" to "Received response while not connected",
            "error sending request: example-token" to "error sending request",
            "not connected, could not send request offer {\n sdp: \"example\"" to "not connected, could not send request offer",
        ).forEach { (message, expected) ->
            assertEquals(expected = expected, actual = sdkLogText(message = message, error = null))
        }
        assertEquals(
            expected = "websocket failure (IOException)",
            actual = sdkLogText(message = "websocket failure: x", error = IOException("example-token")),
        )
    }
}
