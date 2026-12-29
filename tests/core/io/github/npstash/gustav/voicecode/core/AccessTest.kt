package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.config.ConfigKey
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustav.voicecode.core.ports.LinkEvent
import io.github.npstash.gustav.voicecode.core.ports.LoginOutcome
import io.github.npstash.gustav.voicecode.core.ports.UnlockResult
import io.github.npstash.gustav.voicecode.core.session.SessionState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.NavigationAction
import io.github.npstash.gustav.voicecode.core.view.SettingsAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The unlock, the time limits of a connection and the disconnect alert. */
class AccessTest {
    private val TestApp.state: SessionState
        get() = core.session.state.value

    private fun TestScope.app(lock: Boolean = false): TestApp = TestApp(scope = this).also { it.lock.set = lock }

    /** The next number of a content item of the current load. */
    private var seq: Int = 0

    /** Sends a content item of the current load: the builder gets the number and the load. */
    private fun TestScope.send(app: TestApp, item: (Int, Int) -> String) {
        seq += 1
        app.link.content(json = item(seq, app.link.load))
        runCurrent()
    }

    private fun TestScope.entry(app: TestApp) {
        send(app = app) { number, load -> Examples.entry(seq = number, load = load) }
    }

    private fun TestScope.phase(app: TestApp, phase: String) {
        send(app = app) { number, load -> Examples.state(seq = number, state = phase, load = load) }
    }

    /** Connects through the action of the view, as the user does, and gives the content of the start. */
    private fun TestScope.connect(app: TestApp, voiceOn: Boolean = true) {
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        seq = 0
        send(app = app) { number, load -> Examples.catalog(seq = number, load = load) }
        phase(app = app, phase = "Listening")
        send(app = app) { number, load -> Examples.historyEnd(seq = number, count = 0, load = load) }
        if (voiceOn) {
            app.core.session.setVoice(on = true)
            runCurrent()
        }
    }

    @Test
    fun withoutALockOfThePhoneTheAppAsksForNothing() = runTest {
        val app: TestApp = app(lock = false)
        app.core.access.appStarted()
        connect(app = app)
        advanceTimeBy(delayTime = 13.hours)
        runCurrent()
        assertEquals(expected = 0, actual = app.lock.requests)
        assertEquals(expected = 0, actual = app.exit.closes)
    }

    @Test
    fun theStartAndTheConnectAskForTheLockAndAnUnlockIsValidFor30Minutes() = runTest {
        val app: TestApp = app(lock = true)
        app.core.access.appStarted()
        app.core.access.appStarted()
        runCurrent()
        assertEquals(expected = 1, actual = app.lock.requests)
        // A Connect in the time of the unlock asks for nothing.
        advanceTimeBy(delayTime = 29.minutes)
        connect(app = app)
        assertEquals(expected = 1, actual = app.lock.requests)
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        // After UNLOCK_VALID_TIME a Connect asks again, before the login.
        advanceTimeBy(delayTime = 2.minutes)
        val logins: Int = app.link.count(call = "login")
        connect(app = app)
        assertEquals(expected = 2, actual = app.lock.requests)
        assertEquals(expected = logins + 1, actual = app.link.count(call = "login"))
    }

    @Test
    fun aFailedUnlockAtConnectGivesNoLoginAndClosesTheApp() = runTest {
        val app: TestApp = app(lock = true)
        app.lock.results += UnlockResult.Failed(reason = "Cancelled")
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = 0, actual = app.link.count(call = "login"))
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = 1, actual = app.exit.closes)
    }

    /** Lets the time pass with a new entry each 10 min: the voice stays on. */
    private fun TestScope.pass(app: TestApp, time: Duration) {
        var left: Duration = time
        while (left > Duration.ZERO) {
            val step: Duration = minOf(left, 10.minutes)
            advanceTimeBy(delayTime = step)
            entry(app = app)
            left -= step
        }
    }

    @Test
    fun theExitEndsTheConnectionAndTheServiceBeforeTheApp() = runTest {
        val app: TestApp = app(lock = false)
        connect(app = app)
        app.core.navigation.onAction(NavigationAction.Quit)
        assertEquals(expected = 0, actual = app.exit.quits)
        runCurrent()
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = 1, actual = app.exit.quits)
        assertEquals(expected = emptyList<String>(), actual = app.alert.calls)
    }

    @Test
    fun theExitDoesNotWaitLongerThanTheLimitForTheEndOfTheConnection() = runTest {
        val app: TestApp = app(lock = false)
        connect(app = app)
        app.link.leaveHangs = true
        app.core.navigation.onAction(NavigationAction.Quit)
        advanceTimeBy(delayTime = QUIT_WAIT - 1.milliseconds)
        runCurrent()
        assertEquals(expected = 0, actual = app.exit.quits)
        advanceTimeBy(delayTime = 1.milliseconds)
        runCurrent()
        assertEquals(expected = 1, actual = app.exit.quits)
    }

    @Test
    fun theExitWithoutAConnectionEndsTheApp() = runTest {
        val app: TestApp = app(lock = false)
        app.core.navigation.onAction(NavigationAction.Quit)
        runCurrent()
        assertEquals(expected = 1, actual = app.exit.quits)
    }

    @Test
    fun aConnectedAppAsksAgainAfter12HoursOnlyInTheForeground() = runTest {
        val app: TestApp = app(lock = true)
        app.core.settings.onAction(SettingsAction.Set(key = ConfigKey.BackgroundTimeMaxMin, value = "240"))
        connect(app = app)
        assertEquals(expected = 1, actual = app.lock.requests)
        app.core.access.setVisible(visible = false)
        pass(app = app, time = 3.hours)
        app.core.access.setVisible(visible = true)
        pass(app = app, time = 9.hours - 1.minutes)
        assertEquals(expected = 1, actual = app.lock.requests)
        pass(app = app, time = 2.minutes)
        assertEquals(expected = 2, actual = app.lock.requests)
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        // The time passes in the background: the app asks when it comes to the front.
        pass(app = app, time = 10.hours)
        app.core.access.setVisible(visible = false)
        pass(app = app, time = 3.hours)
        assertEquals(expected = 2, actual = app.lock.requests)
        app.core.access.setVisible(visible = true)
        runCurrent()
        assertEquals(expected = 3, actual = app.lock.requests)
        // A disconnected app does not ask.
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        advanceTimeBy(delayTime = 13.hours)
        runCurrent()
        assertEquals(expected = 3, actual = app.lock.requests)
    }

    @Test
    fun aFailedRenewalDisconnectsWithTheSoundAndClosesTheApp() = runTest {
        val app: TestApp = app(lock = true)
        app.core.settings.onAction(SettingsAction.Set(key = ConfigKey.VoiceIdleTimeoutMin, value = "60"))
        connect(app = app)
        app.lock.results += UnlockResult.Failed(reason = "Too many attempts")
        repeat(times = 12) { _: Int ->
            advanceTimeBy(delayTime = 59.minutes)
            entry(app = app)
        }
        advanceTimeBy(delayTime = 13.minutes)
        runCurrent()
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The unlock failed: Too many attempts", actual = app.state.message)
        assertEquals(expected = 1, actual = app.exit.closes)
        assertEquals(expected = listOf("sound"), actual = app.alert.calls)
    }

    @Test
    fun theVoiceGoesOffWithoutANewEntryAndNotWhileTheAgentWorks() = runTest {
        val app: TestApp = app()
        connect(app = app)
        advanceTimeBy(delayTime = 14.minutes)
        entry(app = app)
        advanceTimeBy(delayTime = 14.minutes)
        runCurrent()
        assertTrue(actual = app.state.voiceOn)
        // While the agent works, the time stops; at the end it starts from zero.
        phase(app = app, phase = "Working")
        advanceTimeBy(delayTime = 30.minutes)
        runCurrent()
        assertTrue(actual = app.state.voiceOn)
        phase(app = app, phase = "Listening")
        advanceTimeBy(delayTime = 15.minutes - 1.seconds)
        runCurrent()
        assertTrue(actual = app.state.voiceOn)
        advanceTimeBy(delayTime = 2.seconds)
        runCurrent()
        assertFalse(actual = app.state.voiceOn)
        assertEquals(expected = "Voice off: no reply for 15 min", actual = app.core.conversation.state.value.notice)
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        // The voice on removes the note.
        app.core.session.setVoice(on = true)
        runCurrent()
        assertNull(actual = app.core.conversation.state.value.notice)
    }

    @Test
    fun theAppDisconnectsAfterTheVoiceWasOffAlsoFromTheConnect() = runTest {
        val app: TestApp = app()
        connect(app = app, voiceOn = false)
        advanceTimeBy(delayTime = 15.minutes - 1.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        advanceTimeBy(delayTime = 2.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The voice was off for 15 min", actual = app.state.message)
        // The voice was off: a notification in place of the sound.
        assertEquals(expected = listOf("notification:The voice was off for 15 min"), actual = app.alert.calls)
    }

    @Test
    fun aCallDoesNotChangeTheTimeOfTheVoiceOff() = runTest {
        val app: TestApp = app()
        connect(app = app)
        app.gate.open.value = false
        runCurrent()
        advanceTimeBy(delayTime = 20.minutes)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        assertTrue(actual = app.state.voiceOn)
    }

    @Test
    fun theAppDisconnectsAfterTheTimeInTheBackgroundAndTheFrontStartsTheTimeAgain() = runTest {
        val app: TestApp = app()
        app.core.settings.onAction(SettingsAction.Set(key = ConfigKey.VoiceIdleTimeoutMin, value = "60"))
        connect(app = app)
        app.core.access.setVisible(visible = false)
        advanceTimeBy(delayTime = 50.minutes)
        app.core.access.setVisible(visible = true)
        entry(app = app)
        app.core.access.setVisible(visible = false)
        advanceTimeBy(delayTime = 59.minutes)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        entry(app = app)
        // A change of the value applies at once and starts the time again.
        app.core.settings.onAction(SettingsAction.Set(key = ConfigKey.BackgroundTimeMaxMin, value = "5"))
        runCurrent()
        advanceTimeBy(delayTime = 5.minutes + 1.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The app was in the background for 5 min", actual = app.state.message)
        assertEquals(expected = listOf("sound"), actual = app.alert.calls)
    }

    @Test
    fun onlyAnEndWithoutTheDisconnectOfTheUserGivesTheAlert() = runTest {
        val app: TestApp = app()
        connect(app = app)
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        assertEquals(expected = emptyList(), actual = app.alert.calls)
        // Replaced by a second device, with the voice on.
        connect(app = app)
        app.link.emit(event = LinkEvent.Disconnected(reason = DisconnectReason.DuplicateIdentity))
        runCurrent()
        assertEquals(expected = ConnectionState.Replaced, actual = app.state.connection)
        assertEquals(expected = listOf("sound"), actual = app.alert.calls)
        // A refused login, with the voice off of the connect.
        app.link.loginAnswers += LoginOutcome.Rejected(message = "Unknown user or wrong password")
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = ConnectionState.Failed, actual = app.state.connection)
        assertEquals(expected = listOf("sound", "notification:Login failed"), actual = app.alert.calls)
    }
}
