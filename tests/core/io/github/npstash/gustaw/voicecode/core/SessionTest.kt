package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.channel.ContentChannel
import io.github.npstash.gustaw.voicecode.core.channel.ContentReceiver
import io.github.npstash.gustaw.voicecode.core.config.ConfigKey
import io.github.npstash.gustaw.voicecode.core.model.ConnectionItem
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ContentItem
import io.github.npstash.gustaw.voicecode.core.model.ConversationPhase
import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import io.github.npstash.gustaw.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustaw.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustaw.voicecode.core.ports.RpcMethod
import io.github.npstash.gustaw.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustaw.voicecode.core.ports.SERVICE_LEFT
import io.github.npstash.gustaw.voicecode.core.session.CallResult
import io.github.npstash.gustaw.voicecode.core.session.ConnectStart
import io.github.npstash.gustaw.voicecode.core.session.SessionState
import io.github.npstash.gustaw.voicecode.core.view.ConversationAction
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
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
        // The connection lasts longer than REJOIN_INTERVAL: the first try comes at once.
        advanceTimeBy(delayTime = 20.seconds)
        setup.app.link.joinOutcome = JoinOutcome.Failed(message = "no answer")
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")))
        runCurrent()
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
    fun aConnectionThatEndsAtOnceGivesOneLoginEachRejoinInterval() = runTest {
        val setup: Setup = connected()
        // Each connect works and the connection ends at once, e.g. the service leaves the room each time.
        repeat(times = 4) {
            setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = SERVICE_LEFT)))
            runCurrent()
            assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
            assertEquals(expected = "The connection ended: the service left the room", actual = setup.state.message)
            advanceTimeBy(delayTime = 4700.milliseconds)
            runCurrent()
            assertEquals(expected = it + 1, actual = setup.app.link.count(call = "login"))
            advanceTimeBy(delayTime = 300.milliseconds)
            runCurrent()
            assertEquals(expected = it + 2, actual = setup.app.link.count(call = "login"))
            assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        }
        assertEquals(expected = 4, actual = setup.app.link.count(call = "leave"))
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
    fun afterAReconnectOfTheSdkTheAppSendsHelloAgain() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.app.link.content(json = Examples.state(seq = 2))
        runCurrent()
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = "tester", actual = setup.state.user)
        // The reconnect of the SDK can be a new join at the server: the service then waits for a Hello.
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 2, actual = setup.app.link.count(call = "call:voice_code.hello"))
        assertEquals(
            expected = listOf("start", "update:Connected", "update:Reconnecting", "update:Connected"),
            actual = setup.app.foreground.calls,
        )
        // The start items of the second Hello have `seq` from 1 again and go to the channel.
        setup.app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        assertEquals(expected = listOf(1L, 2L, 1L), actual = setup.content.map { it.seq })
        assertEquals(expected = emptyList(), actual = setup.app.log.warnings)

        // A Hello that fails after the reconnect gives a rejoin with a new login.
        advanceTimeBy(delayTime = 10.seconds)
        setup.app.link.rpcAnswer = { RpcOutcome.Error(code = 1502, message = "The service is not in the room") }
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
    }

    @Test
    fun aCallThatTheServiceRefusesForAMissingHelloComesAgainAfterAHello() = runTest {
        val setup: Setup = connected()
        var refusals = 1
        setup.app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Typed && refusals > 0) {
                refusals -= 1
                RpcOutcome.Error(code = 2002, message = "No Hello")
            } else {
                null
            }
        }
        val first: CallResult = setup.app.core.session.sendTyped(request = "r-1", text = "a command")
        assertEquals(expected = CallResult.Done, actual = first)
        assertEquals(
            expected = listOf("voice_code.hello", "voice_code.typed", "voice_code.hello", "voice_code.typed"),
            actual = setup.app.link.rpcCalls.map { it.method.wireName },
        )
        // The call comes again one time only.
        setup.app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Typed) RpcOutcome.Error(code = 2002, message = "No Hello") else null
        }
        val second: CallResult = setup.app.core.session.sendTyped(request = "r-2", text = "a command")
        assertEquals(expected = CallResult.Failed(message = "No Hello"), actual = second)
        assertEquals(expected = 2, actual = setup.app.link.rpc(method = RpcMethod.Typed).size - 2)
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
    fun contentItemsThatComeOutOfOrderGoToTheChannelInTheOrderOfSeq() = runTest {
        val setup: Setup = connected()
        val random = Random(seed = 7)
        var seq = 1
        // Bursts of items: the carrier gives each burst in a random order.
        repeat(times = 200) {
            val burst: List<Int> = (seq until seq + 10).toList()
            seq += 10
            for (number in burst.shuffled(random = random)) {
                setup.app.link.content(json = Examples.entry(seq = number, text = "Entry $number"))
            }
            runCurrent()
        }
        assertEquals(expected = (1L..2000L).toList(), actual = setup.content.map { it.seq })
        assertEquals(expected = emptyList(), actual = setup.app.log.warnings)
        assertEquals(expected = 0L, actual = currentTime)
    }

    @Test
    fun theStartItemsInAWrongOrderDoNotLoseAnItem() = runTest {
        val app = TestApp(scope = this)
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        // `history_end` comes before the last history entry, and `state` before `catalog`.
        app.link.content(json = Examples.state(seq = 2, state = "Working"))
        app.link.content(json = Examples.catalog(seq = 1))
        app.link.content(json = Examples.entry(seq = 3, text = "Old command", history = true))
        app.link.content(json = Examples.historyEnd(seq = 5, count = 2))
        app.link.content(json = Examples.entry(seq = 4, text = "Old reply", history = true))
        runCurrent()
        assertEquals(expected = ConversationPhase.Working, actual = app.core.conversation.state.value.conversationState)
        assertEquals(
            expected = listOf("Old command", "Old reply"),
            actual = app.core.conversation.state.value.entries.map { it.text },
        )
        assertFalse(actual = app.core.conversation.state.value.historyLoading)
        assertEquals(expected = 3, actual = app.core.commands.state.value.commands.size)
    }

    @Test
    fun aRealGapInSeqIsAcceptedAfterTheOrderWaitWithAWarning() = runTest {
        val setup: Setup = connected()
        for (seq in listOf(1, 2, 5, 6)) {
            setup.app.link.content(json = Examples.entry(seq = seq))
        }
        runCurrent()
        assertEquals(expected = listOf(1L, 2L), actual = setup.content.map { it.seq })
        advanceTimeBy(delayTime = 1900.milliseconds)
        runCurrent()
        assertEquals(expected = listOf(1L, 2L), actual = setup.content.map { it.seq })
        assertEquals(expected = emptyList(), actual = setup.app.log.warnings)
        // After ITEM_ORDER_WAIT (2 s) the app accepts the gap.
        advanceTimeBy(delayTime = 200.milliseconds)
        runCurrent()
        assertEquals(expected = listOf(1L, 2L, 5L, 6L), actual = setup.content.map { it.seq })
        assertEquals(expected = listOf("Content items: seq 5 came, seq 3 was expected"), actual = setup.app.log.warnings)

        // An item that comes too late or again is dropped. Other items that are not valid are dropped too.
        setup.app.link.content(json = Examples.entry(seq = 3))
        setup.app.link.content(json = Examples.entry(seq = 6))
        setup.app.link.content(json = """{"type": "later_type", "seq": 7, "time": "${Examples.TIME}"}""")
        setup.app.link.content(json = """{"type": "entry", "seq": 7}""")
        setup.app.link.content(json = """{"type": "app.connection", "seq": 0, "time": "${Examples.TIME}",
            "connection": "Disconnected"}""")
        setup.app.link.content(json = Examples.entry(seq = 7))
        runCurrent()
        assertEquals(expected = listOf(1L, 2L, 5L, 6L, 7L), actual = setup.content.map { it.seq })
        assertEquals(expected = 6, actual = setup.app.log.warnings.size)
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
        assertEquals(expected = 1, actual = setup.app.link.count(call = "call:voice_code.hello"))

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
    fun aHelloThatTheServiceDoesNotAcceptYetComesAgainThenTheAppJoinsAgain() = runTest {
        // The service does not see the app in the room yet: it answers "bad request" two times.
        val soon = Setup(scope = this)
        var refusals = 2
        soon.app.link.rpcAnswer = {
            if (refusals > 0) {
                refusals -= 1
                RpcOutcome.Error(code = 2001, message = "The app is not in the room")
            } else {
                null
            }
        }
        soon.app.core.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Connecting, actual = soon.state.connection)
        assertEquals(expected = 1, actual = soon.app.link.count(call = "call:voice_code.hello"))
        advanceTimeBy(delayTime = 2100.milliseconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = soon.state.connection)
        assertEquals(expected = 3, actual = soon.app.link.count(call = "call:voice_code.hello"))
        assertEquals(expected = 1, actual = soon.app.link.count(call = "login"))

        // After HELLO_TRIES (3) tries the app leaves the room and logs in again.
        val never = Setup(scope = this)
        never.app.link.rpcAnswer = { RpcOutcome.Error(code = 2001, message = "The app is not in the room") }
        never.app.core.session.connect()
        advanceTimeBy(delayTime = 2100.milliseconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = never.state.connection)
        assertEquals(expected = "The service did not accept Hello: The app is not in the room", actual = never.state.message)
        assertEquals(expected = 3, actual = never.app.link.count(call = "call:voice_code.hello"))
        assertEquals(expected = 1, actual = never.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 5.seconds)
        runCurrent()
        assertEquals(expected = 2, actual = never.app.link.count(call = "login"))
    }

    @Test
    fun anAddressThatTheAppCannotUseGivesFailedWithoutANewTry() = runTest {
        val login = Setup(scope = this)
        login.app.link.loginAnswers +=
            LoginOutcome.NotPossible(message = "The address of the service is not an https:// address")
        login.app.core.session.connect()
        runCurrent()
        val room = Setup(scope = this)
        room.app.link.joinOutcome = JoinOutcome.NotPossible(message = "The address of the room is not a wss:// address")
        room.app.core.session.connect()
        runCurrent()
        advanceTimeBy(delayTime = 60.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = login.state.connection)
        assertEquals(expected = "The address of the service is not an https:// address", actual = login.state.message)
        assertEquals(expected = 1, actual = login.app.link.count(call = "login"))
        assertEquals(expected = ConnectionState.Failed, actual = room.state.connection)
        assertEquals(expected = "The address of the room is not a wss:// address", actual = room.state.message)
        assertEquals(expected = 1, actual = room.app.link.count(call = "login"))
        assertFalse(actual = room.app.foreground.running)
    }

    @Test
    fun aForegroundServiceThatDoesNotStartGivesFailed() = runTest {
        val refused = Setup(scope = this)
        refused.app.foreground.startWorks = false
        refused.app.core.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = refused.state.connection)
        assertEquals(expected = "The foreground service did not start", actual = refused.state.message)
        assertEquals(expected = emptyList(), actual = refused.app.link.calls)

        // The system ends the service later: the app tells the session.
        val later: Setup = connected()
        later.app.core.session.fail(message = "The foreground service did not start: not allowed")
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = later.state.connection)
        assertEquals(expected = "The foreground service did not start: not allowed", actual = later.state.message)
        assertEquals(expected = "leave", actual = later.app.link.calls.last())
        advanceTimeBy(delayTime = 60.seconds)
        runCurrent()
        assertEquals(expected = 1, actual = later.app.link.count(call = "login"))
    }

    @Test
    fun aRejoinKeepsTheMicrophoneSwitchOfTheUser() = runTest {
        val setup: Setup = connected()
        setup.app.core.session.setMic(on = false)
        runCurrent()
        assertEquals(expected = listOf(false, true), actual = setup.app.link.muted)
        advanceTimeBy(delayTime = 10.seconds)
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 2, actual = setup.app.link.count(call = "join"))
        // The automatic rejoin does not switch the microphone on.
        assertFalse(actual = setup.state.micOn)
        assertEquals(expected = listOf(false, true, true), actual = setup.app.link.muted)

        // A reconnect of the SDK keeps the switch too.
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertFalse(actual = setup.state.micOn)
        assertEquals(expected = true, actual = setup.app.link.muted.last())

        // A Connect of the user switches the microphone on.
        setup.app.core.session.disconnect()
        runCurrent()
        setup.app.core.session.connect()
        runCurrent()
        assertTrue(actual = setup.state.micOn)
        assertEquals(expected = false, actual = setup.app.link.muted.last())
    }

    @Test
    fun aFullQueueOfTheContentChannelRemovesTheSlowReceiver() = runTest {
        val log = ListLog()
        val channel = ContentChannel(scope = backgroundScope, log = log, queueMax = 20)
        val normal = ListReceiver()
        val slowItems: MutableList<ContentItem> = mutableListOf()
        channel.register(receiver = normal)
        channel.register(
            receiver = ContentReceiver { item ->
                delay(duration = 1.seconds)
                slowItems += item
            },
        )
        runCurrent()
        repeat(times = 5) { burst ->
            repeat(times = 10) { number ->
                channel.publish(item = ConnectionItem(time = "t-$burst-$number", connection = ConnectionState.Reconnecting))
            }
            runCurrent()
        }
        advanceTimeBy(delayTime = 120.seconds)
        runCurrent()
        assertEquals(expected = 50, actual = normal.items.size)
        // The slow receiver had one item in work and 20 in its queue when the next item came.
        assertTrue(actual = slowItems.size < 50)
        assertEquals(expected = 1, actual = log.warnings.count { "too slow" in it })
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
