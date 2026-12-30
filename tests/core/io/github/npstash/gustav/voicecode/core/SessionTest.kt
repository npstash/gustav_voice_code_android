package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.config.Configuration
import io.github.npstash.gustav.voicecode.core.model.ConnectionChange
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ContentItem
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.EntryItem
import io.github.npstash.gustav.voicecode.core.model.ServiceErrorCode
import io.github.npstash.gustav.voicecode.core.ports.AppAttribute
import io.github.npstash.gustav.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustav.voicecode.core.ports.JoinOutcome
import io.github.npstash.gustav.voicecode.core.ports.LinkEvent
import io.github.npstash.gustav.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustav.voicecode.core.ports.PermissionAnswer
import io.github.npstash.gustav.voicecode.core.ports.RpcMethod
import io.github.npstash.gustav.voicecode.core.ports.RpcOutcome
import io.github.npstash.gustav.voicecode.core.session.CallResult
import io.github.npstash.gustav.voicecode.core.session.ConnectStart
import io.github.npstash.gustav.voicecode.core.session.NO_SPEECH_TEXT
import io.github.npstash.gustav.voicecode.core.session.Session
import io.github.npstash.gustav.voicecode.core.session.SessionState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.SettingsAction
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class SessionTest {
    /** One thing that the session gave: a content item or a change of the connection state. */
    private sealed interface Given {
        /** The `seq` of a content item, or null for a change of the connection state. */
        val seq: Long?
        val load: Int

        data class Content(val item: ContentItem) : Given {
            override val seq: Long
                get() = item.seq
            override val load: Int
                get() = item.load
        }

        data class Connection(val change: ConnectionChange) : Given {
            override val seq: Long?
                get() = null
            override val load: Int
                get() = change.load
        }
    }

    /**
     * The session of the app with a fake of each port. With [items], the session is alone and the setup keeps
     * what the session gives: no view logic gets it.
     */
    private class Setup(scope: TestScope, items: Boolean = false) {
        val app: TestApp = TestApp(scope = scope)

        /** What the session gave, in its order. */
        val given: MutableList<Given> = mutableListOf()
        val session: Session = if (items) {
            Session(
                link = app.link,
                configuration = Configuration(store = app.configStore),
                giveContent = { item -> given += Given.Content(item = item) },
                giveConnection = { change -> given += Given.Connection(change = change) },
                foreground = app.foreground,
                permissions = app.permissions,
                gate = app.gate,
                network = app.network,
                clock = app.clock,
                log = app.log,
                scope = scope.backgroundScope,
                appVersion = "0.0.0-test",
            )
        } else {
            app.core.session
        }

        val state: SessionState
            get() = session.state.value

        /** The connection states that the session gave, in their order. */
        val connections: List<ConnectionState>
            get() = given.filterIsInstance<Given.Connection>().map { it.change.connection }

        val content: List<ContentItem>
            get() = given.filterIsInstance<Given.Content>().map { it.item }
    }

    private fun TestScope.connected(items: Boolean = false): Setup {
        val setup = Setup(scope = this, items = items)
        assertEquals(expected = ConnectStart.Started, actual = setup.session.connect())
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        // Each Connect starts with the voice off: the tests of the audio switch it on.
        setup.session.setVoice(on = true)
        runCurrent()
        return setup
    }

    @Test
    fun aConnectCallsLoginJoinAndHelloInThisOrder() = runTest {
        val setup = Setup(scope = this, items = true)
        assertEquals(expected = ConnectStart.Started, actual = setup.session.connect())
        assertEquals(expected = ConnectStart.Active, actual = setup.session.connect())
        runCurrent()

        // Each Connect starts with the voice off: the track stays muted, and the attributes before the Hello hold
        // the speech of the service.
        assertEquals(
            expected = listOf("voice:false", "login", "join", "attributes", "call:voice_code.hello", "startAudio",
                "mute:true", "attributes"),
            actual = setup.app.link.calls,
        )
        assertEquals(
            expected = mapOf(AppAttribute.HOLD to "true", AppAttribute.GUARD_ENABLED to ""),
            actual = setup.app.link.attributes.first(),
        )
        assertFalse(actual = setup.state.voiceOn)
        assertTrue(actual = setup.state.micOn)
        assertEquals(expected = "tester", actual = setup.app.link.loginRequests.single().username)
        val hello: JsonObject = Json.parseToJsonElement(setup.app.link.rpc(method = RpcMethod.Hello).single()).jsonObject
        assertEquals(expected = Json.parseToJsonElement("""{"protocol": 1, "session": "session-1", "app_version": "0.0.0-test"}"""), actual = hello)
        assertEquals(expected = listOf("start", "update:Connected"), actual = setup.app.foreground.calls)

        // The start items follow the change Connected, in their order.
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.app.link.content(json = Examples.state(seq = 2))
        setup.app.link.content(json = Examples.entry(seq = 3, history = true))
        setup.app.link.content(json = Examples.historyEnd(seq = 4, count = 1))
        runCurrent()
        assertEquals(expected = listOf(ConnectionState.Connecting, ConnectionState.Connected), actual = setup.connections)
        val connected: ConnectionChange = setup.given.filterIsInstance<Given.Connection>().last().change
        assertEquals(expected = "tester", actual = connected.username)
        assertEquals(expected = listOf<Long?>(1L, 2L, 3L, 4L), actual = setup.given.drop(2).map { it.seq })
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
            setup.session.connect()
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
    fun aServiceThatIsNotAvailableGivesTriesWithGrowingWaits() = runTest {
        val setup = Setup(scope = this)
        setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "HTTP 503")
        // No answer: the login ends after LOGIN_TIMEOUT.
        setup.app.link.loginAnswers += null
        setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "no route to the host")
        setup.session.connect()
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

        // The second login has no answer for LOGIN_TIMEOUT (10 s). The third one starts 10 s later: the wait grows.
        // A Connect of the user during a login does not shorten the wait after it.
        assertEquals(expected = ConnectStart.Active, actual = setup.session.connect())
        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(expected = "The service did not answer in 10 s", actual = setup.state.message)
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 9700.milliseconds)
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 400.milliseconds)
        runCurrent()
        assertEquals(expected = 3, actual = setup.app.link.count(call = "login"))

        // The fourth login comes 20 s later, and it works.
        advanceTimeBy(delayTime = 19.seconds)
        runCurrent()
        assertEquals(expected = 3, actual = setup.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = null, actual = setup.state.message)
        assertEquals(expected = 4, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 1, actual = setup.app.link.count(call = "join"))
    }

    @Test
    fun aLostConnectionGivesALoginAndAJoinWithGrowingWaitsUntilOneWorks() = runTest {
        val setup: Setup = connected(items = true)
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

        // The connection was shorter than REJOIN_STABLE_TIME: the next waits are 10 s and 20 s.
        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(expected = 3, actual = setup.app.link.count(call = "login"))
        setup.app.link.joinOutcome = JoinOutcome.Joined
        advanceTimeBy(delayTime = 19.seconds)
        runCurrent()
        assertEquals(expected = 3, actual = setup.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 4, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 2, actual = setup.app.link.count(call = "call:voice_code.hello"))
        assertTrue(actual = setup.app.foreground.running)

        // The start items of the new Hello have the new load and `seq` from 1 again.
        setup.app.link.content(json = Examples.catalog(seq = 1, load = 2))
        runCurrent()
        assertTrue(actual = "A new try follows: The join of the room failed: no answer" in setup.app.log.warnings)
        assertEquals(expected = 2, actual = setup.content.size)
    }

    @Test
    fun aConnectionThatEndsAtOnceGivesLoginsWithGrowingWaits() = runTest {
        val setup: Setup = connected()
        // Each connect works and the connection ends at once, e.g. the server closes it each time.
        listOf(5, 10, 20, 30, 30).forEachIndexed { number, wait ->
            setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")))
            runCurrent()
            assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
            assertEquals(expected = "The connection ended: SIGNAL_CLOSE", actual = setup.state.message)
            advanceTimeBy(delayTime = wait.seconds - 300.milliseconds)
            runCurrent()
            assertEquals(expected = number + 1, actual = setup.app.link.count(call = "login"))
            advanceTimeBy(delayTime = 300.milliseconds)
            runCurrent()
            assertEquals(expected = number + 2, actual = setup.app.link.count(call = "login"))
            assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        }
        assertEquals(expected = 5, actual = setup.app.link.count(call = "leave"))
    }

    @Test
    fun disconnectStopsTheTries() = runTest {
        val setup = Setup(scope = this, items = true)
        repeat(times = 3) { setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "HTTP 503") }
        setup.session.connect()
        runCurrent()
        advanceTimeBy(delayTime = 5.seconds)
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))

        setup.session.disconnect()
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
        assertEquals(expected = ConnectStart.Started, actual = setup.session.connect())
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    @Test
    fun afterAReconnectOfTheSdkTheAppSendsHelloAgain() = runTest {
        val setup: Setup = connected(items = true)
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.app.link.content(json = Examples.state(seq = 2))
        runCurrent()
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = "tester", actual = setup.state.username)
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
        // The start items of the second Hello have the new load and `seq` from 1 again. They go to the channel.
        setup.app.link.content(json = Examples.catalog(seq = 1, load = 2))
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
        val first: CallResult = setup.session.sendTyped(request = "r-1", text = "a command")
        assertEquals(expected = CallResult.Done, actual = first)
        assertEquals(
            expected = listOf(
                "voice_code.hello", "voice_code.typed", "voice_code.hello", "voice_code.typed",
            ),
            actual = setup.app.link.rpcCalls.map { it.method.wireName },
        )
        // The call comes again one time only.
        setup.app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Typed) RpcOutcome.Error(code = 2002, message = "No Hello") else null
        }
        val second: CallResult = setup.session.sendTyped(request = "r-2", text = "a command")
        assertEquals(expected = CallResult.Failed(message = "No Hello"), actual = second)
        assertEquals(expected = 2, actual = setup.app.link.rpc(method = RpcMethod.Typed).size - 2)
    }

    @Test
    fun aSecondDeviceGivesReplacedWithoutARejoin() = runTest {
        val setup: Setup = connected(items = true)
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
    fun contentItemsThatComeOutOfOrderAreGivenInTheOrderOfSeq() = runTest {
        val setup: Setup = connected(items = true)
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
        val setup: Setup = connected(items = true)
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
        setup.app.link.content(json = Examples.entry(seq = 7))
        runCurrent()
        assertEquals(expected = listOf(1L, 2L, 5L, 6L, 7L), actual = setup.content.map { it.seq })
        assertEquals(expected = 5, actual = setup.app.log.warnings.size)
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    @Test
    fun aRefusedHelloGivesFailedAndAnotherErrorGivesANewTry() = runTest {
        val setup = Setup(scope = this)
        setup.app.link.rpcAnswer = { RpcOutcome.Error(code = 2003, message = "The protocol version is not supported") }
        setup.session.connect()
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
        retry.session.connect()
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
        soon.session.connect()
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
        never.session.connect()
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
        login.session.connect()
        runCurrent()
        val room = Setup(scope = this)
        room.app.link.joinOutcome = JoinOutcome.NotPossible(message = "The address of the room is not a wss:// address")
        room.session.connect()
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
        refused.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = refused.state.connection)
        assertEquals(expected = "The foreground service did not start", actual = refused.state.message)
        assertEquals(expected = listOf("voice:false"), actual = refused.app.link.calls)

        // The system ends the service later: the app tells the session.
        val later: Setup = connected()
        later.session.fail(message = "The foreground service did not start: not allowed")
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
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.session.setMic(on = false)
        runCurrent()
        // The first value is from the connect with the voice off.
        assertEquals(expected = listOf(true, false, true), actual = setup.app.link.muted)
        advanceTimeBy(delayTime = 10.seconds)
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 2, actual = setup.app.link.count(call = "join"))
        // The automatic rejoin does not switch the microphone on.
        assertFalse(actual = setup.state.micOn)
        assertEquals(expected = listOf(true, false, true, true), actual = setup.app.link.muted)

        // A reconnect of the SDK keeps the switch too.
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertFalse(actual = setup.state.micOn)
        assertEquals(expected = true, actual = setup.app.link.muted.last())

        // A Connect of the user keeps the microphone switch, and sets the voice off.
        setup.session.disconnect()
        runCurrent()
        setup.session.connect()
        runCurrent()
        assertFalse(actual = setup.state.micOn)
        assertFalse(actual = setup.state.voiceOn)
        assertEquals(expected = true, actual = setup.app.link.muted.last())
    }

    @Test
    fun aConnectNeedsTheConfigurationAndThePermissionToRecord() = runTest {
        val missing = Setup(scope = this)
        missing.app.configStore.local = """{"username": "tester"}"""
        assertEquals(
            expected = ConnectStart.Missing(keys = listOf(ConfigKey.ServiceUrl, ConfigKey.Password)),
            actual = missing.session.connect(),
        )
        runCurrent()
        assertEquals(expected = emptyList(), actual = missing.app.link.calls)
        assertEquals(expected = ConnectionState.Disconnected, actual = missing.state.connection)

        val refused = Setup(scope = this)
        refused.app.permissions.answer = PermissionAnswer(recordAudio = false, notifications = true, bluetooth = true)
        refused.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = refused.state.connection)
        assertEquals(expected = "No permission to record audio", actual = refused.state.message)
        assertEquals(expected = listOf("voice:false"), actual = refused.app.link.calls)
        assertEquals(expected = emptyList(), actual = refused.app.foreground.calls)

        val partly = Setup(scope = this)
        partly.app.permissions.answer = PermissionAnswer(recordAudio = true, notifications = false, bluetooth = false)
        partly.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = partly.state.connection)
        assertEquals(expected = "No permission for notifications and Bluetooth devices", actual = partly.state.message)
    }

    @Test
    fun noLogLineHasThePasswordOrTheToken() = runTest {
        val setup: Setup = connected(items = true)
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        val lines: List<String> = setup.app.log.warnings + setup.app.log.infos +
            setup.given.map { it.toString() } + listOf(setup.state.toString())
        assertTrue(actual = lines.isNotEmpty())
        assertTrue(actual = lines.none { "example-password" in it || "example-token" in it })
    }

    @Test
    fun anItemOfTheLoadBeforeIsDroppedAndDoesNotBreakTheNewLoad() = runTest {
        val setup: Setup = connected(items = true)
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.app.link.content(json = Examples.state(seq = 2))
        setup.app.link.content(json = Examples.historyEnd(seq = 3, count = 0))
        for (seq in 4..119) {
            setup.app.link.content(json = Examples.entry(seq = seq, text = "old $seq"))
        }
        runCurrent()
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        setup.app.link.emit(event = LinkEvent.Reconnected)
        // The service sent this item before it got the new Hello: it has the load before.
        setup.app.link.content(json = Examples.entry(seq = 120, text = "stale"))
        setup.app.link.content(json = Examples.catalog(seq = 1, load = 2))
        setup.app.link.content(json = Examples.state(seq = 2, load = 2))
        setup.app.link.content(json = Examples.historyEnd(seq = 3, count = 0, load = 2))
        runCurrent()
        advanceTimeBy(delayTime = 3.seconds)
        runCurrent()
        setup.app.link.content(json = Examples.entry(seq = 4, text = "new 4", load = 2))
        setup.app.link.content(json = Examples.state(seq = 5, state = "Working", load = 2))
        runCurrent()

        val after: List<Given> = setup.given.dropWhile { it !is Given.Connection || it.load != 2 }
        assertEquals(expected = listOf(null, 1L, 2L, 3L, 4L, 5L), actual = after.map { it.seq })
        assertTrue(actual = after.all { it.load == 2 })
        assertEquals(expected = emptyList(), actual = setup.app.log.warnings)
        assertEquals(expected = 1, actual = setup.app.log.debugs.size)
        assertTrue(actual = setup.content.none { it is EntryItem && it.text == "stale" })
    }

    @Test
    fun theItemsOfTheNewLoadThatComeBeforeTheWelcomeAreKept() = runTest {
        val setup: Setup = connected(items = true)
        setup.app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        // The service lost the Hello: it refuses a call. The answer to the new Hello needs 500 ms.
        var refusals = 2
        setup.app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Typed && refusals > 0) {
                refusals -= 1
                RpcOutcome.Error(code = 2002, message = "No Hello")
            } else {
                null
            }
        }
        setup.app.link.helloTime = 500.milliseconds
        // Two calls get the refusal at the same time: only one Hello goes out.
        val first = async { setup.session.sendTyped(request = "r-1", text = "one") }
        val second = async { setup.session.sendTyped(request = "r-2", text = "two") }
        runCurrent()
        // The start items of the new load come before the answer Welcome; an item of the old load comes too.
        setup.app.link.content(json = Examples.state(seq = 2, load = 2))
        setup.app.link.content(json = Examples.entry(seq = 2, text = "old load"))
        setup.app.link.content(json = Examples.catalog(seq = 1, load = 2))
        setup.app.link.content(json = Examples.entry(seq = 9, text = "another load", load = 9))
        runCurrent()
        assertEquals(expected = listOf("old load"), actual = setup.content.filterIsInstance<EntryItem>().map { it.text })
        advanceTimeBy(delayTime = 600.milliseconds)
        runCurrent()

        assertEquals(expected = CallResult.Done, actual = first.await())
        assertEquals(expected = CallResult.Done, actual = second.await())
        assertEquals(expected = 2, actual = setup.app.link.count(call = "call:voice_code.hello"))
        val after: List<Given> = setup.given.dropWhile { it !is Given.Connection || it.load != 2 }
        assertEquals(expected = listOf(null, 1L, 2L), actual = after.map { it.seq })
        assertTrue(actual = setup.content.none { it is EntryItem && it.text == "another load" })
        assertEquals(expected = 1, actual = setup.app.log.debugs.size)
    }

    @Test
    fun aMuteAppliesAtOnceAndAnUnmuteWaitsForTheWelcome() = runTest {
        val setup: Setup = connected()
        setup.app.link.helloTime = 500.milliseconds
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        runCurrent()
        // No audio goes out while the connection is not sure. The first value is from the connect with the voice off.
        assertEquals(expected = listOf(true, false, true), actual = setup.app.link.muted)
        setup.session.setMic(on = true)
        setup.session.setMic(on = false)
        runCurrent()
        assertEquals(expected = listOf(true, false, true, true, true), actual = setup.app.link.muted)

        // The SDK connected again: the track stays muted until the Welcome, and after it for a switch that is off.
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        setup.session.setMic(on = true)
        runCurrent()
        assertEquals(expected = true, actual = setup.app.link.muted.last())
        advanceTimeBy(delayTime = 600.milliseconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = false, actual = setup.app.link.muted.last())
        assertFalse(actual = false in setup.app.link.muted.drop(2).dropLast(1))
    }

    @Test
    fun aFullQueueOfTheRoomEventsNeverLosesTheEndOfTheConnection() = runTest {
        val setup: Setup = connected()
        advanceTimeBy(delayTime = 10.seconds)
        // The session did not run: the queue of the room events fills.
        repeat(times = 5100) { number ->
            setup.app.link.content(json = Examples.entry(seq = number + 1))
        }
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        assertTrue(actual = setup.app.log.warnings.any { "queue of the room events is full" in it })
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
    }

    @Test
    fun aLoadWithoutItsFirstItemGivesANewHelloThenARejoin() = runTest {
        // The service lost the start items of an early Hello: the second load has them.
        val lost: Setup = connected()
        lost.app.link.content(json = Examples.state(seq = 2))
        advanceTimeBy(delayTime = 4900.milliseconds)
        runCurrent()
        assertEquals(expected = 1, actual = lost.app.link.count(call = "call:voice_code.hello"))
        advanceTimeBy(delayTime = 200.milliseconds)
        runCurrent()
        assertEquals(expected = 2, actual = lost.app.link.count(call = "call:voice_code.hello"))
        assertEquals(expected = ConnectionState.Connected, actual = lost.state.connection)
        lost.app.link.content(json = Examples.catalog(seq = 1, load = 2))
        advanceTimeBy(delayTime = 60.seconds)
        runCurrent()
        assertEquals(expected = 2, actual = lost.app.link.count(call = "call:voice_code.hello"))
        assertEquals(expected = 1, actual = lost.app.link.count(call = "login"))

        // No load has a first item: after LOAD_TRIES (3) loads the app logs in again.
        val never: Setup = connected()
        advanceTimeBy(delayTime = 14900.milliseconds)
        runCurrent()
        assertEquals(expected = 3, actual = never.app.link.count(call = "call:voice_code.hello"))
        assertEquals(expected = 1, actual = never.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 200.milliseconds)
        runCurrent()
        assertEquals(expected = 2, actual = never.app.link.count(call = "login"))
        assertEquals(expected = 4, actual = never.app.link.count(call = "call:voice_code.hello"))
    }

    @Test
    fun aServiceThatLeavesAndJoinsAgainGetsAHelloInTheSameRoom() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.app.link.content(json = Examples.entry(seq = 2, text = "Before the restart"))
        setup.app.link.emit(event = LinkEvent.ServiceLeft)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = "The service left the room", actual = setup.state.message)
        assertEquals(expected = true, actual = setup.app.link.muted.last())

        // The service started again: its load numbers start again too.
        setup.app.link.load = 0
        advanceTimeBy(delayTime = 2.seconds)
        setup.app.link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = false, actual = setup.app.link.muted.last())
        assertEquals(expected = 2, actual = setup.app.link.count(call = "call:voice_code.hello"))
        assertEquals(expected = emptyList(), actual = setup.app.core.conversation.state.value.entries)
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 60.seconds)
        runCurrent()
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 2, actual = setup.app.link.count(call = "call:voice_code.hello"))
    }

    @Test
    fun aJoinOfTheServiceBeforeItsLeaveKeepsTheRoomIfTheServiceAnswers() = runTest {
        val there: Setup = connected()
        there.app.link.content(json = Examples.entry(seq = 1, text = "Before the restart"))
        runCurrent()
        there.app.link.load = 0
        there.app.link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        // The number of the load is the same as before: the views still start again.
        assertEquals(expected = emptyList(), actual = there.app.core.conversation.state.value.entries)
        there.app.link.emit(event = LinkEvent.ServiceLeft)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = there.state.connection)
        assertEquals(expected = 3, actual = there.app.link.count(call = "call:voice_code.hello"))
        there.app.link.content(json = Examples.catalog(seq = 1, load = 2))
        advanceTimeBy(delayTime = 60.seconds)
        runCurrent()
        assertEquals(expected = 1, actual = there.app.link.count(call = "login"))

        // The service is really gone: the Hello fails and the app logs in again.
        val gone: Setup = connected()
        gone.app.link.content(json = Examples.catalog(seq = 1))
        gone.app.link.emit(event = LinkEvent.ServiceJoined)
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        gone.app.link.rpcAnswer = { RpcOutcome.Error(code = 1502, message = "The service is not in the room") }
        gone.app.link.emit(event = LinkEvent.ServiceLeft)
        advanceTimeBy(delayTime = 4500.milliseconds)
        runCurrent()
        assertEquals(expected = 2, actual = gone.app.link.count(call = "login"))
    }

    @Test
    fun aServiceThatDoesNotComeBackGivesANewLogin() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 20.seconds)
        setup.app.link.emit(event = LinkEvent.ServiceLeft)
        advanceTimeBy(delayTime = 4900.milliseconds)
        runCurrent()
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 0, actual = setup.app.link.count(call = "leave"))
        advanceTimeBy(delayTime = 200.milliseconds)
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    @Test
    fun aJoinOfTheServiceDuringAReconnectOfTheSdkWaitsForItsEnd() = runTest {
        val setup: Setup = connected()
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        setup.app.link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        assertEquals(expected = 1, actual = setup.app.link.count(call = "call:voice_code.hello"))
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.count(call = "call:voice_code.hello"))
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    /** Lets the service refuse the first typed command with "no Hello". The answer to each later Hello needs 500 ms. */
    private fun refuseOneCommand(setup: Setup) {
        var refusals = 1
        setup.app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Typed && refusals > 0) {
                refusals -= 1
                RpcOutcome.Error(code = 2002, message = "No Hello")
            } else {
                null
            }
        }
        setup.app.link.helloTime = 500.milliseconds
    }

    @Test
    fun aHelloOfACallThatEndsAfterTheConnectionChangesNothing() = runTest {
        val left: Setup = connected(items = true)
        left.app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        refuseOneCommand(setup = left)
        val call = async { left.session.sendTyped(request = "r-1", text = "one") }
        advanceTimeBy(delayTime = 100.milliseconds)
        left.session.disconnect()
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Disconnected, actual = left.state.connection)
        assertEquals(expected = ConnectionState.Disconnected, actual = left.connections.last())
        assertEquals(expected = CallResult.Failed(message = "The connection ended"), actual = call.await())
        // The command does not go out again: no room is there.
        assertEquals(expected = 1, actual = left.app.link.count(call = "call:voice_code.typed"))

        // The connection is lost: the state stays Reconnecting until the next login.
        val lost: Setup = connected(items = true)
        lost.app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        refuseOneCommand(setup = lost)
        val second = async { lost.session.sendTyped(request = "r-1", text = "one") }
        advanceTimeBy(delayTime = 100.milliseconds)
        lost.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = lost.state.connection)
        assertEquals(expected = CallResult.Failed(message = "The connection ended"), actual = second.await())
        assertEquals(expected = 1, actual = lost.app.link.count(call = "login"))
    }

    @Test
    fun aHelloOfACallDoesNotGiveConnectedDuringAReconnectOfTheSdk() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        refuseOneCommand(setup = setup)
        val call = async { setup.session.sendTyped(request = "r-1", text = "one") }
        advanceTimeBy(delayTime = 100.milliseconds)
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = true, actual = setup.app.link.muted.last())
        assertEquals(expected = CallResult.Failed(message = "The connection ended"), actual = call.await())
        setup.app.link.emit(event = LinkEvent.Reconnected)
        advanceTimeBy(delayTime = 600.milliseconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = false, actual = setup.app.link.muted.last())
    }

    @Test
    fun theItemsThatWaitForAHelloEndWithTheirConnection() = runTest {
        val setup: Setup = connected(items = true)
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 10.seconds)
        refuseOneCommand(setup = setup)
        val call = async { setup.session.sendTyped(request = "r-1", text = "one") }
        runCurrent()
        // This item waits for the answer of the Hello. Then the connection ends.
        setup.app.link.content(json = Examples.entry(seq = 1, text = "of the old connection", load = 3))
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        advanceTimeBy(delayTime = 2.seconds)
        runCurrent()
        assertTrue(actual = call.await() is CallResult.Failed)
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 3, actual = setup.session.load)
        assertEquals(expected = emptyList(), actual = setup.content.filterIsInstance<EntryItem>())
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
    }

    @Test
    fun anItemThatTheAppCannotUseCountsInTheOrder() = runTest {
        val firstItems: List<String> = listOf(
            """{"type": "later_type", "seq": 1, "time": "${Examples.TIME}", "load": 1}""",
            """{"type": "entry", "seq": 1, "load": 1}""",
        )
        for (first in firstItems) {
            val setup: Setup = connected(items = true)
            setup.app.link.content(json = first)
            setup.app.link.content(json = Examples.state(seq = 2))
            runCurrent()
            // The next item does not wait, and the load has its start.
            assertEquals(expected = listOf(2L), actual = setup.content.map { it.seq })
            advanceTimeBy(delayTime = 60.seconds)
            runCurrent()
            assertEquals(expected = 1, actual = setup.app.link.count(call = "call:voice_code.hello"))
            assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
            assertEquals(expected = 1, actual = setup.app.log.warnings.size)
        }
    }

    @Test
    fun aHelloBeforeTheServiceRegisteredItsMethodsComesAgain() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 20.seconds)
        setup.app.link.emit(event = LinkEvent.ServiceLeft)
        advanceTimeBy(delayTime = 1.seconds)
        var refusals = 1
        setup.app.link.rpcAnswer = {
            if (refusals > 0) {
                refusals -= 1
                RpcOutcome.Error(code = 1400, message = "Method not supported at destination")
            } else {
                null
            }
        }
        setup.app.link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        advanceTimeBy(delayTime = 1100.milliseconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 3, actual = setup.app.link.count(call = "call:voice_code.hello"))
    }

    @Test
    fun theWaitForTheServiceDoesNotEndAReconnectOfTheSdk() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 20.seconds)
        // A full reconnect of the SDK removes each participant of the room.
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        setup.app.link.emit(event = LinkEvent.ServiceLeft)
        advanceTimeBy(delayTime = 12.seconds)
        runCurrent()
        assertEquals(expected = 0, actual = setup.app.link.count(call = "leave"))
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        setup.app.link.emit(event = LinkEvent.ServiceJoined)
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
    }

    @Test
    fun aReconnectOfTheSdkWithoutItsEndGivesANewJoin() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 20.seconds)
        // The SDK starts a full reconnect, and gives no event after it.
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        setup.app.link.emit(event = LinkEvent.ServiceLeft)
        advanceTimeBy(delayTime = 89.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = 0, actual = setup.app.link.count(call = "leave"))
        assertEquals(expected = 1, actual = setup.app.link.count(call = "login"))
        advanceTimeBy(delayTime = 2.seconds)
        runCurrent()
        assertEquals(expected = 1, actual = setup.app.link.count(call = "leave"))
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = 2, actual = setup.app.link.count(call = "join"))
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertTrue(actual = setup.app.log.warnings.any { it.contains(other = "the reconnect of the SDK did not end") })

        // A reconnect that ends in time starts no new join later.
        setup.app.link.content(json = Examples.catalog(seq = 1, load = setup.app.link.load))
        setup.app.link.emit(event = LinkEvent.Reconnecting)
        advanceTimeBy(delayTime = 60.seconds)
        setup.app.link.emit(event = LinkEvent.Reconnected)
        runCurrent()
        setup.app.link.content(json = Examples.catalog(seq = 1, load = setup.app.link.load))
        advanceTimeBy(delayTime = 120.seconds)
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.count(call = "login"))
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    @Test
    fun theStateConnectedShowsNoReasonOfTheStateBefore() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.app.link.emit(event = LinkEvent.ServiceLeft)
        runCurrent()
        assertEquals(expected = "The service left the room", actual = setup.state.message)
        advanceTimeBy(delayTime = 2.seconds)
        setup.app.link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertNull(actual = setup.state.message)
        assertNull(actual = setup.app.core.conversation.state.value.connectionMessage)

        // The note about a refused permission is of the state Connected: it stays.
        val noted = Setup(scope = this)
        noted.app.permissions.answer = PermissionAnswer(recordAudio = true, notifications = true, bluetooth = false)
        noted.session.connect()
        runCurrent()
        assertEquals(expected = "No permission for Bluetooth devices", actual = noted.state.message)
        noted.app.link.content(json = Examples.catalog(seq = 1))
        noted.app.link.emit(event = LinkEvent.ServiceLeft)
        advanceTimeBy(delayTime = 2.seconds)
        noted.app.link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = noted.state.connection)
        assertEquals(expected = "No permission for Bluetooth devices", actual = noted.state.message)
    }

    @Test
    fun aTryThatFailsBeforeTheWelcomeStartsNoAudio() = runTest {
        // Three logins fail.
        val login = Setup(scope = this)
        repeat(times = 3) { login.app.link.loginAnswers += LoginOutcome.Unavailable(message = "HTTP 503") }
        login.session.connect()
        advanceTimeBy(delayTime = 16.seconds)
        assertEquals(expected = 3, actual = login.app.link.count(call = "login"))
        assertEquals(expected = 0, actual = login.app.link.count(call = "startAudio"))
        assertFalse(actual = login.app.link.audioOn)
        assertTrue(actual = login.app.foreground.running)

        // Three joins fail.
        val join = Setup(scope = this)
        join.app.link.joinOutcome = JoinOutcome.Failed(message = "no answer")
        join.session.connect()
        advanceTimeBy(delayTime = 16.seconds)
        assertEquals(expected = 3, actual = join.app.link.count(call = "join"))
        assertEquals(expected = 0, actual = join.app.link.count(call = "startAudio"))
        assertEquals(expected = 0, actual = join.app.link.muted.size)

        // Three times the service does not answer the Hello with a Welcome.
        val hello = Setup(scope = this)
        var refused = 0
        hello.app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Hello && refused < 3) {
                refused += 1
                RpcOutcome.Error(code = 1500, message = "no answer")
            } else {
                null
            }
        }
        hello.session.connect()
        advanceTimeBy(delayTime = 16.seconds)
        assertEquals(expected = 3, actual = hello.app.link.count(call = "call:voice_code.hello"))
        assertEquals(expected = 3, actual = hello.app.link.count(call = "leave"))
        assertEquals(expected = 0, actual = hello.app.link.count(call = "startAudio"))
        assertEquals(expected = 0, actual = hello.app.link.muted.size)
        assertEquals(expected = ConnectionState.Reconnecting, actual = hello.state.connection)

        // The fourth Hello gets the Welcome: the audio starts after it. The voice is off: the track stays muted.
        advanceTimeBy(delayTime = 20.seconds)
        assertEquals(expected = ConnectionState.Connected, actual = hello.state.connection)
        assertEquals(
            expected = listOf("login", "join", "attributes", "call:voice_code.hello", "startAudio", "mute:true", "attributes"),
            actual = hello.app.link.calls.takeLast(n = 7),
        )
        assertTrue(actual = hello.app.link.audioOn)

        // The audio does not start: the app leaves the room and tries again.
        val audio = Setup(scope = this)
        audio.app.link.audioOutcome = JoinOutcome.Failed(message = "no publication")
        audio.session.connect()
        runCurrent()
        assertEquals(expected = ConnectionState.Reconnecting, actual = audio.state.connection)
        assertEquals(expected = "The audio did not start: no publication", actual = audio.state.message)
        assertEquals(expected = 1, actual = audio.app.link.count(call = "leave"))
        assertEquals(expected = 0, actual = audio.app.link.muted.size)
    }

    @Test
    fun aLostConnectionKeepsTheAudioForALimitedTime() = runTest {
        // The connection comes back in time.
        val back: Setup = connected()
        back.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 40.seconds)
        back.app.link.joinOutcome = JoinOutcome.Failed(message = "no answer")
        back.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")))
        advanceTimeBy(delayTime = 20.seconds)
        assertEquals(expected = ConnectionState.Reconnecting, actual = back.state.connection)
        assertEquals(expected = 1, actual = back.app.link.count(call = "leave"))
        assertEquals(expected = 0, actual = back.app.link.count(call = "stopAudio"))
        assertTrue(actual = back.app.link.audioOn)
        back.app.link.joinOutcome = JoinOutcome.Joined
        advanceTimeBy(delayTime = 20.seconds)
        assertEquals(expected = ConnectionState.Connected, actual = back.state.connection)
        // The new room gets its microphone. The audio was on the whole time.
        assertEquals(expected = 2, actual = back.app.link.count(call = "startAudio"))
        back.app.link.content(json = Examples.catalog(seq = 1, load = back.app.link.load))
        advanceTimeBy(delayTime = 10.minutes)
        assertEquals(expected = 0, actual = back.app.link.count(call = "stopAudio"))
        assertTrue(actual = back.app.link.audioOn)
        // Disconnect switches the audio off.
        back.session.disconnect()
        runCurrent()
        assertEquals(expected = 1, actual = back.app.link.count(call = "stopAudio"))

        // The link owns the time limit of the kept audio: the session sends no stop while it joins again.
        val late: Setup = connected()
        late.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 40.seconds)
        late.app.link.joinOutcome = JoinOutcome.Failed(message = "no answer")
        late.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")))
        advanceTimeBy(delayTime = 3.minutes)
        assertEquals(expected = 0, actual = late.app.link.count(call = "stopAudio"))
        assertEquals(expected = ConnectionState.Reconnecting, actual = late.state.connection)
        assertTrue(actual = late.app.foreground.running)
        late.app.link.joinOutcome = JoinOutcome.Joined
        advanceTimeBy(delayTime = 6.seconds)
        assertEquals(expected = ConnectionState.Connected, actual = late.state.connection)
        assertEquals(expected = 2, actual = late.app.link.count(call = "startAudio"))
    }

    @Test
    fun theWaitsBetweenTwoLoginsGrowAndStartAgainAfterAConnectionThatWorked() = runTest {
        val setup = Setup(scope = this)
        val times: MutableList<Long> = mutableListOf()
        fun logins(): Int = setup.app.link.count(call = "login")
        repeat(times = 6) { setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "HTTP 503") }
        setup.session.connect()
        var seen = 0
        repeat(times = 127) {
            runCurrent()
            if (logins() > seen) {
                seen = logins()
                times += testScheduler.currentTime / 1000
            }
            advanceTimeBy(delayTime = 1.seconds)
        }
        // The waits: 5 s, 10 s, 20 s, then REJOIN_WAIT_MAX (30 s). The seventh login works.
        assertEquals(expected = listOf(0L, 5L, 15L, 35L, 65L, 95L, 125L), actual = times)
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)

        // The connection worked for REJOIN_STABLE_TIME (30 s): the login comes at once, and the next wait is 5 s.
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 31.seconds)
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        repeat(times = 2) { setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "HTTP 503") }
        val before: Int = logins()
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")))
        runCurrent()
        assertEquals(expected = before + 1, actual = logins())
        advanceTimeBy(delayTime = 4900.milliseconds)
        assertEquals(expected = before + 1, actual = logins())
        advanceTimeBy(delayTime = 200.milliseconds)
        assertEquals(expected = before + 2, actual = logins())
        advanceTimeBy(delayTime = 10.seconds)
        assertEquals(expected = before + 3, actual = logins())
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    @Test
    fun aChangeOfTheNetworkGivesALoginAtOnceAndAConnectOfTheUserDoesNot() = runTest {
        val setup = Setup(scope = this)
        fun logins(): Int = setup.app.link.count(call = "login")
        repeat(times = 4) { setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "no network") }
        setup.app.link.loginAnswers += null
        setup.session.connect()
        advanceTimeBy(delayTime = 6.seconds)
        // The app waits 10 s for the third login.
        assertEquals(expected = 2, actual = logins())

        // The network returns: the login comes at once.
        setup.app.network.change()
        runCurrent()
        assertEquals(expected = 3, actual = logins())

        // The user selects Connect during the next wait: no login comes. A change of the network gives it at once.
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = 3, actual = logins())
        assertEquals(expected = ConnectStart.Active, actual = setup.session.connect())
        runCurrent()
        assertEquals(expected = 3, actual = logins())
        setup.app.network.change()
        runCurrent()
        assertEquals(expected = 4, actual = logins())

        // The fifth login has no answer for LOGIN_TIMEOUT (10 s). A Connect and a change of the network come in
        // this time: the Connect starts nothing, and the change of the network gives the next login with no wait.
        advanceTimeBy(delayTime = 31.seconds)
        assertEquals(expected = 5, actual = logins())
        setup.session.connect()
        advanceTimeBy(delayTime = 3.seconds)
        setup.app.network.change()
        advanceTimeBy(delayTime = 5.seconds)
        assertEquals(expected = 5, actual = logins())
        advanceTimeBy(delayTime = 1100.milliseconds)
        assertEquals(expected = 6, actual = logins())
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)

        // During a connection, a change of the network and a Connect start no login.
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.app.network.change()
        setup.session.connect()
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = 6, actual = logins())
    }

    @Test
    fun aConnectAfterADisconnectDuringTheTriesHasTheFullTimeOfTheTimedTries() = runTest {
        val setup = Setup(scope = this)
        fun logins(): Int = setup.app.link.count(call = "login")
        repeat(times = 100) { setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "no network") }
        setup.session.connect()
        advanceTimeBy(delayTime = 4.minutes + 50.seconds)
        setup.session.disconnect()
        runCurrent()
        assertEquals(expected = ConnectionState.Disconnected, actual = setup.state.connection)
        // The new connect has REJOIN_TIME_MAX (5 min) again: the tries come at 0, 5, 15, 35 s, then each 30 s.
        val before: Int = logins()
        setup.session.connect()
        advanceTimeBy(delayTime = 5.minutes - 1.seconds)
        assertEquals(expected = 12, actual = logins() - before)
        assertFalse(actual = setup.app.foreground.calls.contains("idle:true"))
        advanceTimeBy(delayTime = 10.seconds)
        assertEquals(expected = "idle:true", actual = setup.app.foreground.calls.last())
    }

    @Test
    fun theTimedTriesStopAfterFiveMinutesAndANetworkChangeStartsOneRound() = runTest {
        val setup = Setup(scope = this)
        fun logins(): Int = setup.app.link.count(call = "login")
        repeat(times = 100) { setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "no network") }
        setup.session.connect()
        runCurrent()
        // With the voice on, the time limit of the voice off does not end the tries.
        setup.session.setVoice(on = true)
        // REJOIN_TIME_MAX (5 min): the tries come at 0, 5, 15, 35 s, then each 30 s, until 4 min 35 s.
        advanceTimeBy(delayTime = 5.minutes - 1.seconds)
        assertEquals(expected = 12, actual = logins())
        assertFalse(actual = setup.app.foreground.calls.contains("idle:true"))
        // The wait that started before the end of the time gives the last try, at 5 min 5 s.
        advanceTimeBy(delayTime = 10.seconds)
        assertEquals(expected = 13, actual = logins())
        assertEquals(expected = "idle:true", actual = setup.app.foreground.calls.last())
        assertEquals(expected = ConnectionState.Reconnecting, actual = setup.state.connection)
        assertEquals(expected = "No connection. The app waits for the network.", actual = setup.state.message)
        assertTrue(actual = setup.app.foreground.running)
        advanceTimeBy(delayTime = 2.hours)
        assertEquals(expected = 13, actual = logins())
        runCurrent()
        assertEquals(
            expected = "No connection. The app waits for the network.",
            actual = setup.app.core.conversation.state.value.connectionMessage,
        )

        // The network returns: one round of REJOIN_ROUND_TIME (1 min) with the waits from 5 s, then no try again.
        setup.app.network.change()
        runCurrent()
        assertEquals(expected = 14, actual = logins())
        assertEquals(expected = "idle:false", actual = setup.app.foreground.calls.last { it.startsWith("idle") })
        assertEquals(expected = "The service is not available: no network", actual = setup.state.message)
        advanceTimeBy(delayTime = 2.hours)
        // The tries of the round: 0, 5, 15, 35 and 65 s after the change.
        assertEquals(expected = 18, actual = logins())
        assertEquals(expected = "idle:true", actual = setup.app.foreground.calls.last { it.startsWith("idle") })

        // A Connect of the user in the idle state starts no login.
        setup.app.link.loginAnswers.clear()
        setup.app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = 18, actual = logins())

        // The network changes again: the next round. A try that works ends it.
        setup.app.network.change()
        runCurrent()
        assertEquals(expected = 19, actual = logins())
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertEquals(expected = "idle:false", actual = setup.app.foreground.calls.last { it.startsWith("idle") })

        // A connection that is lost has the full time of the timed tries again.
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 1.minutes)
        repeat(times = 100) { setup.app.link.loginAnswers += LoginOutcome.Unavailable(message = "no network") }
        val lost: Int = logins()
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")))
        advanceTimeBy(delayTime = 4.minutes)
        assertFalse(actual = setup.state.message == "No connection. The app waits for the network.")
        assertTrue(actual = logins() - lost >= 10)
        advanceTimeBy(delayTime = 2.hours)
        val stopped: Int = logins()
        advanceTimeBy(delayTime = 2.hours)
        assertEquals(expected = stopped, actual = logins())

        // Disconnect during the idle time ends the foreground service.
        setup.session.disconnect()
        runCurrent()
        assertFalse(actual = setup.app.foreground.running)
        assertEquals(expected = ConnectionState.Disconnected, actual = setup.state.connection)
    }

    @Test
    fun aUserSessionThatEndedGivesANewLoginAndTheHelloHasItsSession() = runTest {
        fun sessions(setup: Setup): List<String> = setup.app.link.rpc(method = RpcMethod.Hello)
            .map { Json.parseToJsonElement(it).jsonObject.getValue("session").toString().trim('"') }

        // The service refuses a call.
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 1.minutes)
        setup.app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Hello) null else RpcOutcome.Error(code = ServiceErrorCode.SESSION_ENDED, message = "Log in again")
        }
        assertEquals(
            expected = CallResult.Failed(message = "Log in again"),
            actual = setup.session.sendTyped(request = setup.session.newRequest(), text = "hello"),
        )
        runCurrent()
        assertEquals(expected = 2, actual = setup.app.link.loginRequests.size)
        assertEquals(expected = listOf("session-1", "session-2"), actual = sessions(setup = setup))
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)

        // The service started again: it does not know the session of the Hello.
        setup.app.link.content(json = Examples.catalog(seq = 1, load = 2))
        advanceTimeBy(delayTime = 1.minutes)
        setup.app.link.rpcAnswer = { call ->
            if (call.method == RpcMethod.Hello && "session-2" in call.payload) {
                RpcOutcome.Error(code = ServiceErrorCode.SESSION_ENDED, message = "Log in again")
            } else {
                null
            }
        }
        setup.app.link.emit(event = LinkEvent.ServiceLeft)
        setup.app.link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        assertEquals(expected = listOf("session-1", "session-2", "session-2", "session-3"), actual = sessions(setup = setup))
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
    }

    @Test
    fun aUserSessionThatEndedWithAChangedPasswordGivesFailed() = runTest {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 1.minutes)
        setup.app.link.loginAnswers += LoginOutcome.Rejected(message = "Unknown user or wrong password")
        setup.app.link.rpcAnswer = { RpcOutcome.Error(code = ServiceErrorCode.SESSION_ENDED, message = "Log in again") }
        setup.session.sendTyped(request = setup.session.newRequest(), text = "hello")
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = setup.state.connection)
        assertEquals(expected = "Login failed", actual = setup.state.message)
    }

    @Test
    fun aChangeOfTheGuardInTheSettingsGoesToTheServiceAtOnceWithoutAConnect() = runTest {
        val setup: Setup = connected()
        val link = setup.app.link
        val settings = setup.app.core.settings
        link.attributes.clear()
        settings.onAction(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "on"))
        runCurrent()
        assertFalse(actual = settings.state.value.pendingConnect)
        assertEquals(
            expected = listOf(mapOf(AppAttribute.HOLD to "false", AppAttribute.GUARD_ENABLED to "true")),
            actual = link.attributes,
        )

        // A value that is not valid is not written and goes nowhere. A reset gives the value of the service again.
        settings.onAction(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "maybe"))
        assertEquals(expected = 1, actual = link.attributes.size)
        settings.onAction(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "off"))
        settings.onAction(SettingsAction.Reset(key = ConfigKey.GuardEnabled))
        runCurrent()
        assertEquals(expected = "false", actual = link.attributes[1][AppAttribute.GUARD_ENABLED])
        assertEquals(
            expected = mapOf(AppAttribute.HOLD to "false", AppAttribute.GUARD_ENABLED to ""),
            actual = link.attributes.last(),
        )
        assertFalse(actual = settings.state.value.pendingConnect)

        // Without a connection, the next Hello takes the values.
        setup.session.disconnect()
        runCurrent()
        val before: Int = link.attributes.size
        settings.onAction(SettingsAction.Set(key = ConfigKey.GuardEnabled, value = "on"))
        assertEquals(expected = before, actual = link.attributes.size)
        setup.session.connect()
        runCurrent()
        assertEquals(expected = "true", actual = link.attributes[before][AppAttribute.GUARD_ENABLED])
    }

    @Test
    fun theServiceDropsItsSpeechWhileTheVoiceGateIsClosed() = runTest {
        val setup: Setup = connected()
        val link = setup.app.link
        link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        // The hold of the connect with the voice off and its end with the voice on do not count here.
        assertEquals(expected = "false", actual = link.holds().last())
        link.attributes.clear()

        // A call of the system starts and ends.
        setup.app.gate.open.value = false
        runCurrent()
        assertEquals(expected = listOf("true"), actual = link.holds())
        setup.app.gate.open.value = true
        runCurrent()
        assertEquals(expected = listOf("true", "false"), actual = link.holds())

        // A new Welcome during a call: the attributes go again before the Hello, with the hold.
        setup.app.gate.open.value = false
        runCurrent()
        val before: Int = link.holds().size
        setup.app.link.emit(event = LinkEvent.ServiceLeft)
        setup.app.link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertTrue(actual = link.holds().size > before)
        assertTrue(actual = link.holds().drop(n = before - 1).all { it == "true" })
        assertEquals(expected = "attributes", actual = link.calls[link.calls.lastIndexOf("call:voice_code.hello") - 1])

        // The connection ends for good during the call, and the app joins again: the hold goes before the Hello.
        setup.app.link.content(json = Examples.catalog(seq = 1, load = setup.app.link.load))
        advanceTimeBy(delayTime = 1.minutes)
        val lost: Int = link.holds().size
        setup.app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")))
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertTrue(actual = link.holds().size > lost)
        assertTrue(actual = link.holds().drop(n = lost).all { it == "true" })
        assertEquals(expected = "attributes", actual = link.calls[link.calls.lastIndexOf("call:voice_code.hello") - 1])
    }

    @Test
    fun theVoiceOffDropsTheSpeechAndStaysOffAcrossACallAndARejoin() = runTest {
        val setup: Setup = connected()
        val link = setup.app.link
        fun holds(): List<String?> = link.holds()
        link.content(json = Examples.catalog(seq = 1))
        runCurrent()
        link.calls.clear()
        link.attributes.clear()
        setup.session.setVoice(on = false)
        setup.session.setVoice(on = false)
        runCurrent()
        // The connection stays. The service drops its speech, the microphone is muted and the audio is off.
        assertEquals(expected = setOf("mute:true", "voice:false", "attributes"), actual = link.calls.toSet())
        assertEquals(expected = 3, actual = link.calls.size)
        assertEquals(expected = listOf("true"), actual = holds())
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        // The setting of the microphone changes nothing now.
        setup.session.setMic(on = false)
        setup.session.setMic(on = true)
        runCurrent()
        assertEquals(expected = true, actual = link.muted.last())

        // A call starts and ends: the voice stays off, and the hold stays.
        setup.app.gate.open.value = false
        runCurrent()
        setup.session.setVoice(on = true)
        setup.app.gate.open.value = true
        runCurrent()
        assertFalse(actual = setup.state.voiceOn)
        assertEquals(expected = 1, actual = holds().size)

        // A rejoin keeps the voice off: the hold goes before the Hello.
        advanceTimeBy(delayTime = 1.minutes)
        link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertFalse(actual = setup.state.voiceOn)
        assertTrue(actual = holds().size > 1 && holds().all { it == "true" })
        assertEquals(expected = false, actual = link.voiceOn)
        assertEquals(expected = true, actual = link.muted.last())

        // The voice on: the microphone follows its setting, and the hold ends one time. The start of the audio
        // closes the gate until its first reading.
        link.onVoice = { on ->
            if (on) {
                setup.app.gate.open.value = false
                setup.app.gate.open.value = true
            }
        }
        val before: Int = holds().size
        setup.session.setVoice(on = true)
        runCurrent()
        assertEquals(expected = before + 1, actual = holds().size)
        assertEquals(expected = "false", actual = holds().last())
        assertEquals(expected = true, actual = link.voiceOn)
        assertEquals(expected = false, actual = link.muted.last())

        // A Connect of the user starts with the voice off, also after a connection with the voice on.
        setup.session.disconnect()
        runCurrent()
        setup.session.connect()
        runCurrent()
        assertFalse(actual = setup.state.voiceOn)
        assertEquals(expected = false, actual = link.voiceOn)
    }

    @Test
    fun theHoldEndsOnlyWhenTheTrackSpeechIsBackOrAfterTheWait() = runTest {
        val setup: Setup = connected()
        val link = setup.app.link
        fun holds(): List<String?> = link.holds()
        link.content(json = Examples.catalog(seq = 1))
        setup.session.setVoice(on = false)
        runCurrent()
        link.reportsSpeechTrack = false
        link.attributes.clear()

        // The voice goes on: the hold waits for the track `speech`.
        setup.session.setVoice(on = true)
        runCurrent()
        assertEquals(expected = emptyList(), actual = holds())
        link.emit(event = LinkEvent.ServiceTrack(playing = true))
        runCurrent()
        assertEquals(expected = listOf("false"), actual = holds())

        // Without the track, the hold ends after SPEECH_TRACK_WAIT.
        setup.session.setVoice(on = false)
        link.emit(event = LinkEvent.ServiceTrack(playing = false))
        runCurrent()
        setup.session.setVoice(on = true)
        advanceTimeBy(delayTime = SPEECH_TRACK_WAIT - 100.milliseconds)
        assertEquals(expected = 2, actual = holds().size)
        advanceTimeBy(delayTime = 200.milliseconds)
        assertEquals(expected = "false", actual = holds().last())
        assertEquals(expected = 3, actual = holds().size)
    }

    /** Connected with the voice on, in a room that does not give the track `speech`. */
    private fun TestScope.connectedWithoutSpeech(): Setup {
        val setup: Setup = connected()
        setup.app.link.content(json = Examples.catalog(seq = 1))
        setup.session.setVoice(on = false)
        runCurrent()
        setup.app.link.reportsSpeechTrack = false
        setup.session.setVoice(on = true)
        runCurrent()
        return setup
    }

    @Test
    fun aMissingTrackSpeechGivesOneRejoinAndThenANote() = runTest {
        val setup: Setup = connectedWithoutSpeech()
        val link = setup.app.link
        assertEquals(expected = 1, actual = link.count(call = "join"))
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT - 100.milliseconds)
        assertEquals(expected = 1, actual = link.count(call = "join"))
        advanceTimeBy(delayTime = 200.milliseconds)
        assertEquals(expected = 2, actual = link.count(call = "join"))
        assertEquals(expected = ConnectionState.Connected, actual = setup.state.connection)
        assertTrue(actual = setup.state.voiceOn)
        assertEquals(expected = null, actual = setup.state.message)

        // The track does not come in the new room either: a note, and no other join.
        link.content(json = Examples.catalog(seq = 1, load = link.load))
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT + 100.milliseconds)
        assertEquals(expected = NO_SPEECH_TEXT, actual = setup.state.message)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = 2, actual = link.count(call = "join"))

        // The track comes: the note goes away, and a later loss can give a join again.
        link.emit(event = LinkEvent.ServiceTrack(playing = true))
        runCurrent()
        assertEquals(expected = null, actual = setup.state.message)
        link.emit(event = LinkEvent.ServiceTrack(playing = false))
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT + 100.milliseconds)
        assertEquals(expected = 3, actual = link.count(call = "join"))
    }

    @Test
    fun noRejoinFollowsWhileTheAppDoesNotNeedTheTrackSpeech() = runTest {
        // The track comes in time.
        val setup: Setup = connectedWithoutSpeech()
        val link = setup.app.link
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT - 100.milliseconds)
        link.emit(event = LinkEvent.ServiceTrack(playing = true))
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = 1, actual = link.count(call = "join"))

        // The voice is off.
        link.emit(event = LinkEvent.ServiceTrack(playing = false))
        setup.session.setVoice(on = false)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = 1, actual = link.count(call = "join"))

        // A call has the audio.
        setup.session.setVoice(on = true)
        setup.app.gate.open.value = false
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = 1, actual = link.count(call = "join"))

        // The service has no track in the room. It publishes one, and the app does not get it.
        link.serviceTrack = false
        setup.app.gate.open.value = true
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = 1, actual = link.count(call = "join"))
        link.serviceTrack = true
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT + 600.milliseconds)
        assertEquals(expected = 2, actual = link.count(call = "join"))
    }

    @Test
    fun theTrackSpeechOfTheRoomBeforeDoesNotCountInANewRoom() = runTest {
        val setup: Setup = connected()
        val link = setup.app.link
        link.content(json = Examples.catalog(seq = 1))
        advanceTimeBy(delayTime = 1.minutes)
        link.reportsSpeechTrack = false
        link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "lost")))
        runCurrent()
        assertEquals(expected = 2, actual = link.count(call = "join"))
        link.content(json = Examples.catalog(seq = 1, load = link.load))
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT + 100.milliseconds)
        assertEquals(expected = 3, actual = link.count(call = "join"))
    }

    @Test
    fun theWaitForTheTrackSpeechStartsWhenTheServicePublishesIt() = runTest {
        val setup: Setup = connected()
        val link = setup.app.link
        link.content(json = Examples.catalog(seq = 1))
        setup.session.setVoice(on = false)
        runCurrent()
        link.reportsSpeechTrack = false
        link.serviceTrack = false
        setup.session.setVoice(on = true)

        // The service publishes the track just before the end of the first wait, and the app gets it a short time later.
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT - 100.milliseconds)
        link.serviceTrack = true
        advanceTimeBy(delayTime = 1.seconds)
        assertEquals(expected = 1, actual = link.count(call = "join"))
        link.emit(event = LinkEvent.ServiceTrack(playing = true))
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = 1, actual = link.count(call = "join"))
    }

    @Test
    fun theNoteOfTheMissingAudioStaysInANewLoadAndEndsWithTheVoice() = runTest {
        val setup: Setup = connectedWithoutSpeech()
        val link = setup.app.link
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT + 100.milliseconds)
        link.content(json = Examples.catalog(seq = 1, load = link.load))
        advanceTimeBy(delayTime = SPEECH_TRACK_MISSING_WAIT + 100.milliseconds)
        assertEquals(expected = NO_SPEECH_TEXT, actual = setup.state.message)

        // A new Hello in the same room gives a new load.
        val load: Int = link.load
        link.emit(event = LinkEvent.ServiceJoined)
        runCurrent()
        assertEquals(expected = load + 1, actual = link.load)
        assertEquals(expected = NO_SPEECH_TEXT, actual = setup.state.message)

        setup.session.setVoice(on = false)
        runCurrent()
        assertEquals(expected = null, actual = setup.state.message)
    }
}
