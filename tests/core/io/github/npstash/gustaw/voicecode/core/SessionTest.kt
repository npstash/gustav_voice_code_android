package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.model.ConnectionItem
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ContentItem
import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import io.github.npstash.gustaw.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustaw.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustaw.voicecode.core.ports.RpcMethod
import io.github.npstash.gustaw.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustaw.voicecode.core.session.ConnectStart
import io.github.npstash.gustaw.voicecode.core.session.SessionState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class SessionTest {
    private class Setup(scope: TestScope) {
        val app: TestApp = TestApp(scope = scope)
        val receiver: ListReceiver = ListReceiver()

        init {
            app.core.contentChannel.register(receiver = receiver)
        }

        val state: SessionState
            get() = app.core.session.state.value

        /** The connection states that the channel got, in their order. */
        val connections: List<ConnectionState>
            get() = receiver.items.filterIsInstance<ConnectionItem>().map { it.connection }

        val content: List<ContentItem>
            get() = receiver.items.filter { it !is ConnectionItem }
    }

    private fun TestScope.connected(): Setup {
        val setup = Setup(scope = this)
        assertEquals(expected = ConnectStart.Started, actual = setup.app.core.session.connect())
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        return setup
    }

    @Test
    fun aConnectCallsLoginJoinAndHelloInThisOrder() = runTest {
        val setup = Setup(scope = this)
        setup.app.configStore.local =
            """{"service_url": "https://voice-code.example.org", "user": "tester", "password": "example-password",
                "speech_side": "app"}"""
        assertEquals(expected = ConnectStart.Started, actual = setup.app.core.session.connect())
        assertEquals(expected = ConnectStart.Active, actual = setup.app.core.session.connect())
        runCurrent()

        assertEquals(
            expected = listOf("login", "join", "call:voice_code.hello", "mute:false"),
            actual = setup.app.link.calls,
        )
        assertEquals(expected = "tester", actual = setup.app.link.loginRequests.single().user)
        val hello: JsonObject = Json.parseToJsonElement(setup.app.link.rpc(method = RpcMethod.Hello).single()).jsonObject
        assertEquals(
            expected = Json.parseToJsonElement("""{"protocol": 1, "speech_side": "app", "app_version": "0.0.0-test"}"""),
            actual = hello,
        )
        assertEquals(expected = listOf("start", "update:Connected"), actual = setup.app.foreground.calls)

        // The start items follow the item Connected, in their order.
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.app.link.content(json = Examples.state(seq = 2))
        setup.app.link.content(json = Examples.entry(seq = 3, history = true))
        setup.app.link.content(json = Examples.historyEnd(seq = 4, count = 1))
        runCurrent()
        assertEquals(expected = listOf(ConnectionState.Connecting, ConnectionState.Connected), actual = setup.connections)
        val connected: ConnectionItem = setup.receiver.items.filterIsInstance<ConnectionItem>().last()
        assertEquals(expected = "tester", actual = connected.user)
        assertEquals(expected = true, actual = connected.administrator)
        assertEquals(expected = "1970-01-01T00:00:00.000Z", actual = connected.time)
        assertEquals(expected = listOf(1L, 2L, 3L, 4L), actual = setup.receiver.items.drop(2).map { it.seq })
        assertEquals(expected = emptyList(), actual = setup.app.log.warnings)
    }

    @Test
    fun aRefusedLoginAndABlockGiveFailedWithoutANewTry() = runTest {
        val cases: Map<LoginOutcome, String> = mapOf(
            LoginOutcome.Rejected(message = "Unknown user or wrong password") to "Login failed",
            LoginOutcome.Blocked(message = "Blocked", retryAfterS = 1741) to "Blocked for 30 min",
            LoginOutcome.Blocked(message = "Blocked", retryAfterS = 42) to "Blocked for 42 s",
            LoginOutcome.BadRequest(message = "The user ID is not valid") to
                "The service refused the login: The user ID is not valid",
        )
        for ((outcome, message) in cases) {
            val setup = Setup(scope = this)
            setup.app.link.loginAnswers += outcome
            setup.app.core.session.connect()
            runCurrent()
            assertEquals(expected = ConnectionState.Failed, actual = setup.state.connection)
            assertEquals(expected = message, actual = setup.state.message)
            advanceTimeBy(delayTime = 60.seconds)
            runCurrent()
            assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
            assertEquals(expected = 0, actual = setup.app.link.count(call = "join"))
            assertFalse(actual = setup.app.foreground.running)
        }
    }

    @Test
    fun aServiceThatIsNotAvailableGivesATryEachRejoinInterval() = runTest {
        val setup = Setup(scope = this)
        setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "HTTP 503")
        // No answer: the login ends after LOGIN_TIMEOUT.
        setup.app.link.loginAnswers += null
        setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "no route to the host")
        setup.app.core.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = "The service is not available: HTTP 503", actual = setup.state.message)
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        assertTrue(actual = setup.app.foreground.running)

        advanceTimeBy(delayTime = 4900.milliseconds)
        runCurrent()
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 200.milliseconds)
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))

        // The second login has no answer for LOGIN_TIMEOUT (10 s). The third one starts REJOIN_INTERVAL (5 s) later.
        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(expected = "The service did not answer in 10 s", actual = setup.state.message)
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 5.seconds)
        runCurrent()
        assertEquals(expected = 3, actual = setup.app.link.count(call = "login"))

        // The fourth login works.
        advanceTimeBy(delayTime = 5.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = null, actual = setup.state.message)
        assertEquals(expected = 4, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 1, actual = setup.app.link.count(call = "join"))
    }

    @Test
    fun aLostConnectionGivesALoginAndAJoinEachRejoinIntervalUntilOneWorks() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.state(seq = 1))
        runCurrent()
        setup.app.link.joinOutcome = JoinOutcome.Failed(message = "no answer")
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")))
        runCurrent()
        // The first try comes at once.
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 2, actual = setup.app.link.count(call = "join"))
        assertEquals(expected = 1, actual = setup.app.link.count(call = "call:voice_code.hello"))

        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(expected = 4, actual = setup.app.link.count(call = "login"))
        setup.app.link.joinOutcome = JoinOutcome.Joined
        advanceTimeBy(delayTime = 5.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 5, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 2, actual = setup.app.link.count(call = "call:voice_code.hello"))
        assertTrue(actual = setup.app.foreground.running)

        // The start items of the new Hello have `seq` from 1 again.
        setup.app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        assertTrue(actual = "A new try follows: The join of the room failed: no answer" in setup.app.log.warnings)
        assertEquals(expected = 2, actual = setup.content.size)
    }

    @Test
    fun disconnectStopsTheTries() = runTest {
        val setup = Setup(scope = this)
        repeat(times = 3) { setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "HTTP 503") }
        setup.app.core.session.connect()
        runCurrent()
        advanceTimeBy(delayTime = 5.seconds)
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))

        setup.app.core.session.disconnect()
        runCurrent()
        advanceTimeBy(delayTime = 60.seconds)
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = SessionState(), actual = setup.state)
        assertEquals(expected = ConnectionState.Disconnected, actual = setup.connections.last())
        assertFalse(actual = setup.app.foreground.running)
        assertEquals(expected = "leave", actual = setup.app.link.calls.last())

        // A new connect works after the disconnect.
        setup.app.link.loginAnswers.clear()
        assertEquals(expected = ConnectStart.Started, actual = setup.app.core.session.connect())
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    @Test
    fun theSdkResumeKeepsTheConnection() = runTest {
        val setup: Setup = connected()
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = "tester", actual = setup.state.user)
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 1, actual = setup.app.link.count(call = "call:voice_code.hello"))
        assertEquals(
            expected = listOf("start", "update:Connected", "update:Reconnecting", "update:Connected"),
            actual = setup.app.foreground.calls,
        )
    }

    @Test
    fun aSecondDeviceGivesReplacedWithoutARejoin() = runTest {
        val setup: Setup = connected()
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.DuplicateIdentity))
        runCurrent()
        assertEquals(expected = ConnectionState.Replaced, actual = setup.state.connection)
        assertEquals(expected = "Replaced by another device", actual = setup.state.message)
        assertEquals(expected = ConnectionState.Replaced, actual = setup.connections.last())
        assertFalse(actual = setup.app.foreground.running)
        advanceTimeBy(delayTime = 60.seconds)
        runCurrent()
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 1, actual = setup.app.link.count(call = "join"))
    }

    @Test
    fun aGapInSeqGivesAWarningAndEachItemGoesToTheChannel() = runTest {
        val setup: Setup = connected()
        for (seq in listOf(1, 2, 5, 6)) {
            setup.app.link.content(json = Examples.entry(seq = seq))
        }
        setup.app.link.content(json = """{"type": "later_type", "seq": 7, "time": "${Examples.TIME}"}""")
        setup.app.link.content(json = """{"type": "entry", "seq": 7}""")
        setup.app.link.content(json = """{"type": "app.connection", "seq": 0, "time": "${Examples.TIME}",
            "connection": "Disconnected"}""")
        setup.app.link.content(json = Examples.entry(seq = 7))
        runCurrent()
        assertEquals(expected = listOf(1L, 2L, 5L, 6L, 7L), actual = setup.content.map { it.seq })
        assertEquals(expected = 4, actual = setup.app.log.warnings.size)
        assertEquals(
            expected = "Content items: seq 5 came, seq 3 was expected",
            actual = setup.app.log.warnings.first(),
        )
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    @Test
    fun aRefusedHelloGivesFailedAndAnotherErrorGivesANewTry() = runTest {
        val setup = Setup(scope = this)
        setup.app.link.rpcAnswer = { RpcOutcome.Error(code = 2003, message = "The protocol version is not supported") }
        setup.app.core.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = setup.state.connection)
        assertEquals(expected = "The protocol version is not supported", actual = setup.state.message)
        assertEquals(expected = "leave", actual = setup.app.link.calls.last())

        val retry = Setup(scope = this)
        var answers = 0
        retry.app.link.rpcAnswer = {
            answers += 1
            if (answers == 1) RpcOutcome.Error(code = 1502, message = "The service is not in the room") else null
        }
        retry.app.core.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = retry.state.connection)
        advanceTimeBy(delayTime = 5.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = retry.state.connection)
    }

    @Test
    fun aConnectNeedsTheConfigurationAndThePermissionToRecord() = runTest {
        val missing = Setup(scope = this)
        missing.app.configStore.local = """{"user": "tester"}"""
        assertEquals(
            expected = ConnectStart.Missing(keys = listOf(ConfigKey.ServiceUrl, ConfigKey.Password)),
            actual = missing.app.core.session.connect(),
        )
        runCurrent()
        assertEquals(expected = emptyList(), actual = missing.app.link.calls)
        assertEquals(expected = ConnectionState.Disconnected, actual = missing.state.connection)

        val refused = Setup(scope = this)
        refused.app.permissions.answer = PermissionAnswer(recordAudio = false, notifications = true, bluetooth = true)
        refused.app.core.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = refused.state.connection)
        assertEquals(expected = "No permission to record audio", actual = refused.state.message)
        assertEquals(expected = emptyList(), actual = refused.app.link.calls)
        assertEquals(expected = emptyList(), actual = refused.app.foreground.calls)

        val partly = Setup(scope = this)
        partly.app.permissions.answer = PermissionAnswer(recordAudio = true, notifications = false, bluetooth = false)
        partly.app.core.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = partly.state.connection)
        assertEquals(expected = "No permission for notifications and Bluetooth devices", actual = partly.state.message)
    }

    @Test
    fun noLogLineHasThePasswordOrTheToken() = runTest {
        val setup: Setup = connected()
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        val lines: List<String> = setup.app.log.warnings + setup.app.log.infos +
            setup.receiver.items.map { it.toString() } + listOf(setup.state.toString())
        assertTrue(actual = lines.isNotEmpty())
        assertTrue(actual = lines.none { "example-password" in it || "example-token" in it })
    }
}
