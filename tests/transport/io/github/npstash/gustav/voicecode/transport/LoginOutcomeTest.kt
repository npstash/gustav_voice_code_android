package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.ports.LoginOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LoginOutcomeTest {
    private fun outcome(status: Int, body: String, retryAfter: String? = null): LoginOutcome =
        loginOutcome(answer = HttpAnswer(status = status, body = body, retryAfter = retryAfter))

    @Test
    fun eachAnswerOfTheLoginEndpointGivesItsOutcome() {
        val success: LoginOutcome = outcome(
            status = 200,
            body = """{"url": "wss://livekit.example.org", "room": "voice_code.tester", "identity": "tester",
                "token": "example-token", "session": "example-session", "expires_in_s": 60}""",
        )
        assertIs<LoginOutcome.Success>(success)
        assertEquals(expected = "voice_code.tester", actual = success.result.room)
        assertTrue(actual = "example-token" !in success.toString() && "example-session" !in success.toString())

        assertEquals(
            expected = LoginOutcome.BadRequest(message = "The username is not valid"),
            actual = outcome(status = 400, body = """{"error": "bad_request", "message": "The username is not valid"}"""),
        )
        assertEquals(
            expected = LoginOutcome.Rejected(message = "Unknown user or wrong password"),
            actual = outcome(
                status = 401,
                body = """{"error": "invalid_login", "message": "Unknown user or wrong password"}""",
            ),
        )
        assertEquals(
            expected = LoginOutcome.Blocked(message = "Blocked", retryAfterS = 1700),
            actual = outcome(
                status = 429,
                body = """{"error": "blocked", "message": "Blocked", "retry_after_s": 1700}""",
                retryAfter = "1699",
            ),
        )
        // Without the field of the body, the header gives the time.
        assertEquals(
            expected = LoginOutcome.Blocked(message = "Blocked", retryAfterS = 1699),
            actual = outcome(status = 429, body = """{"error": "blocked", "message": "Blocked"}""", retryAfter = "1699"),
        )
        assertEquals(
            expected = LoginOutcome.Unavailable(message = "No connection to the LiveKit server"),
            actual = outcome(
                status = 503,
                body = """{"error": "unavailable", "message": "No connection to the LiveKit server"}""",
            ),
        )
    }

    @Test
    fun anAnswerThatIsNotOfTheServiceGivesNotAvailable() {
        assertEquals(
            expected = LoginOutcome.Unavailable(message = "HTTP 502"),
            actual = outcome(status = 502, body = "<html>Bad Gateway</html>"),
        )
        assertEquals(expected = LoginOutcome.Unavailable(message = "HTTP 404"), actual = outcome(status = 404, body = ""))
        assertEquals(
            expected = LoginOutcome.Unavailable(message = "The answer of the service is not valid"),
            actual = outcome(status = 200, body = """{"url": "wss://livekit.example.org"}"""),
        )
        assertEquals(expected = LoginOutcome.Rejected(message = "HTTP 401"), actual = outcome(status = 401, body = ""))
    }
}
