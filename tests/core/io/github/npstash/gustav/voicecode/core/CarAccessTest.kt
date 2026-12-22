package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.ports.UnlockResult
import io.github.npstash.gustav.voicecode.core.session.SessionEnd
import io.github.npstash.gustav.voicecode.core.session.SessionState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** The unlock (REQ-031) and the time limits (REQ-032 to REQ-034) with the car view. */
class CarAccessTest {
    private val TestApp.state: SessionState
        get() = core.session.state.value

    /** An app whose phone screen is not in front, as in a car with the phone in a holder. */
    private fun TestScope.app(lock: Boolean = true): TestApp = TestApp(scope = this).also {
        it.lock.set = lock
        it.core.access.setVisible(visible = false)
    }

    /** The next number of a content item of the current load. */
    private var seq: Int = 0

    private fun TestScope.send(app: TestApp, item: (Int, Int) -> String) {
        seq += 1
        app.link.content(json = item(seq, app.link.load))
        runCurrent()
    }

    private fun TestScope.entry(app: TestApp) {
        send(app = app) { number, load -> Examples.entry(seq = number, load = load) }
    }

    /** Connects with the given action and gives the content of the start. */
    private fun TestScope.connect(app: TestApp, action: ConversationAction, voiceOn: Boolean = true) {
        app.core.conversation.onAction(action)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        seq = 0
        send(app = app) { number, load -> Examples.catalog(seq = number, load = load) }
        send(app = app) { number, load -> Examples.state(seq = number, state = "Listening", load = load) }
        send(app = app) { number, load -> Examples.historyEnd(seq = number, count = 0, load = load) }
        if (voiceOn) {
            app.core.session.setVoice(on = true)
            runCurrent()
        }
    }

    private fun TestScope.connectFromCar(app: TestApp, voiceOn: Boolean = true) {
        connect(app = app, action = ConversationAction.ConnectWithoutUnlock, voiceOn = voiceOn)
    }

    private fun TestScope.carVisible(app: TestApp, visible: Boolean) {
        app.core.access.setCarVisible(visible = visible)
        runCurrent()
    }

    private fun TestScope.wait(minutes: Int) {
        advanceTimeBy(delayTime = minutes.minutes)
        runCurrent()
    }

    /** Collects each end of a connection that the session gives. */
    private fun TestScope.ends(app: TestApp): List<SessionEnd> {
        val ends: MutableList<SessionEnd> = mutableListOf()
        backgroundScope.launch { app.core.session.ends.collect { ends += it } }
        runCurrent()
        return ends
    }

    @Test
    fun aConnectOfTheCarViewAsksForNoLockAndGivesNoUnlock() = runTest {
        val app: TestApp = app()
        connectFromCar(app = app)
        assertEquals(expected = 0, actual = app.lock.requests)
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        // The car Connect did not unlock the app: a Connect of the phone asks.
        connect(app = app, action = ConversationAction.Connect)
        assertEquals(expected = 1, actual = app.lock.requests)
    }

    @Test
    fun thePhoneScreenAsksForTheLockDuringAConnectionOfTheCarView() = runTest {
        val app: TestApp = app()
        connectFromCar(app = app)
        app.core.access.setVisible(visible = true)
        runCurrent()
        assertEquals(expected = 1, actual = app.lock.requests)
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        // After the unlock, the connection is as one of the phone.
        app.core.access.setVisible(visible = false)
        runCurrent()
        wait(minutes = 40)
        app.core.access.setVisible(visible = true)
        runCurrent()
        assertEquals(expected = 1, actual = app.lock.requests)
    }

    @Test
    fun aFailedUnlockOfThePhoneScreenStopsTheConnectionOfTheCarView() = runTest {
        val app: TestApp = app()
        connectFromCar(app = app)
        app.lock.results += UnlockResult.Failed(reason = "Cancelled")
        app.core.access.setVisible(visible = true)
        runCurrent()
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The unlock failed: Cancelled", actual = app.state.message)
        assertEquals(expected = 1, actual = app.exit.closes)
    }

    @Test
    fun aValidUnlockApprovesTheConnectionOfTheCarViewWithoutAPrompt() = runTest {
        val app: TestApp = app()
        connect(app = app, action = ConversationAction.Connect)
        assertEquals(expected = 1, actual = app.lock.requests)
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        wait(minutes = 10)
        connectFromCar(app = app)
        app.core.access.setVisible(visible = true)
        runCurrent()
        assertEquals(expected = 1, actual = app.lock.requests)
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
    }

    @Test
    fun aConnectionOfThePhoneGivesNoPromptWhenThePhoneScreenComesBack() = runTest {
        val app: TestApp = app()
        app.core.access.setVisible(visible = true)
        connect(app = app, action = ConversationAction.Connect)
        app.core.access.setVisible(visible = false)
        repeat(times = 4) { _: Int ->
            wait(minutes = 10)
            entry(app = app)
        }
        app.core.access.setVisible(visible = true)
        runCurrent()
        assertEquals(expected = 1, actual = app.lock.requests)
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
    }

    @Test
    fun theFirstStartDuringAConnectionOfTheCarViewAsksOneTime() = runTest {
        val app: TestApp = app()
        connectFromCar(app = app)
        app.core.access.appStarted()
        app.core.access.setVisible(visible = true)
        runCurrent()
        assertEquals(expected = 1, actual = app.lock.requests)
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        // A failed first prompt also gives one prompt only.
        val failed: TestApp = app()
        connectFromCar(app = failed)
        failed.lock.results += UnlockResult.Failed(reason = "Cancelled")
        failed.core.access.appStarted()
        failed.core.access.setVisible(visible = true)
        runCurrent()
        assertEquals(expected = 1, actual = failed.lock.requests)
        assertEquals(expected = 1, actual = failed.exit.closes)
        assertEquals(expected = ConnectionState.Disconnected, actual = failed.state.connection)
    }

    @Test
    fun theVoiceWithoutRepliesGoesOffOnlyWhenTheCarViewGoesAway() = runTest {
        val app: TestApp = app(lock = false)
        connectFromCar(app = app)
        carVisible(app = app, visible = true)
        wait(minutes = 16)
        assertTrue(actual = app.state.voiceOn)
        carVisible(app = app, visible = false)
        assertFalse(actual = app.state.voiceOn)
        assertEquals(expected = "Voice off: no reply for 15 min", actual = app.core.conversation.state.value.notice)
    }

    @Test
    fun theVoiceOffDisconnectsOnlyWhenTheCarViewGoesAway() = runTest {
        val app: TestApp = app(lock = false)
        connectFromCar(app = app, voiceOn = false)
        carVisible(app = app, visible = true)
        wait(minutes = 16)
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        carVisible(app = app, visible = false)
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The voice was off for 15 min", actual = app.state.message)
        assertEquals(expected = listOf("notification:The voice was off for 15 min"), actual = app.alert.calls)
    }

    @Test
    fun theBackgroundDisconnectsOnlyWhenTheCarViewGoesAway() = runTest {
        val app: TestApp = app(lock = false)
        connectFromCar(app = app)
        carVisible(app = app, visible = true)
        // A new entry each 10 min keeps the voice on.
        repeat(times = 6) { _: Int ->
            wait(minutes = 10)
            entry(app = app)
        }
        wait(minutes = 1)
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        assertTrue(actual = app.state.voiceOn)
        carVisible(app = app, visible = false)
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The app was in the background for 60 min", actual = app.state.message)
        assertEquals(expected = listOf("sound"), actual = app.alert.calls)
    }

    @Test
    fun aNewEntryRemovesTheHeldVoiceOffAndTheTimeStartsAgain() = runTest {
        val app: TestApp = app(lock = false)
        connectFromCar(app = app)
        carVisible(app = app, visible = true)
        wait(minutes = 16)
        entry(app = app)
        carVisible(app = app, visible = false)
        assertTrue(actual = app.state.voiceOn)
        advanceTimeBy(delayTime = 15.minutes - 1.seconds)
        runCurrent()
        assertTrue(actual = app.state.voiceOn)
        advanceTimeBy(delayTime = 2.seconds)
        runCurrent()
        assertFalse(actual = app.state.voiceOn)
    }

    @Test
    fun afterAHeldVoiceOffTheTimeOfTheVoiceOffStartsWhenTheCarViewGoesAway() = runTest {
        val app: TestApp = app(lock = false)
        connectFromCar(app = app)
        carVisible(app = app, visible = true)
        wait(minutes = 40)
        carVisible(app = app, visible = false)
        assertFalse(actual = app.state.voiceOn)
        advanceTimeBy(delayTime = 15.minutes - 1.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.state.connection)
        advanceTimeBy(delayTime = 2.seconds)
        runCurrent()
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The voice was off for 15 min", actual = app.state.message)
    }

    @Test
    fun theVoiceWithoutRepliesAndTheBackgroundGiveTheVoiceOffAndOneDisconnect() = runTest {
        val app: TestApp = app(lock = false)
        val ends: List<SessionEnd> = ends(app = app)
        connectFromCar(app = app)
        carVisible(app = app, visible = true)
        wait(minutes = 61)
        assertTrue(actual = app.state.voiceOn)
        carVisible(app = app, visible = false)
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The app was in the background for 60 min", actual = app.state.message)
        assertEquals(expected = 1, actual = ends.size)
        val voiceOff: Int = app.log.infos.indexOf("The user switched the voice off")
        val stop: Int = app.log.infos.indexOf("The app ends the connection: The app was in the background for 60 min")
        assertTrue(actual = voiceOff in 0 until stop, message = "The voice goes off before the disconnect")
        // The voice went off first: a notification in place of the sound.
        assertEquals(expected = listOf("notification:The app was in the background for 60 min"), actual = app.alert.calls)
        wait(minutes = 30)
        assertEquals(expected = 1, actual = ends.size)
        assertEquals(expected = 1, actual = app.alert.calls.size)
    }

    @Test
    fun theVoiceOffAndTheBackgroundGiveOneDisconnectWithTheReasonOfTheLimitThatEndedFirst() = runTest {
        val app: TestApp = app(lock = false)
        val ends: List<SessionEnd> = ends(app = app)
        connectFromCar(app = app, voiceOn = false)
        carVisible(app = app, visible = true)
        wait(minutes = 61)
        carVisible(app = app, visible = false)
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The voice was off for 15 min", actual = app.state.message)
        assertEquals(expected = 1, actual = ends.size)
        assertEquals(expected = listOf("notification:The voice was off for 15 min"), actual = app.alert.calls)

        // The voice goes on and off after 50 min: its time ends after the time of the background.
        val late: TestApp = app(lock = false)
        val lateEnds: List<SessionEnd> = ends(app = late)
        connectFromCar(app = late, voiceOn = false)
        carVisible(app = late, visible = true)
        wait(minutes = 50)
        late.core.conversation.onAction(ConversationAction.SetVoice(on = true))
        runCurrent()
        late.core.conversation.onAction(ConversationAction.SetVoice(on = false))
        wait(minutes = 16)
        carVisible(app = late, visible = false)
        assertEquals(expected = "The app was in the background for 60 min", actual = late.state.message)
        assertEquals(expected = 1, actual = lateEnds.size)
        assertEquals(expected = listOf("notification:The app was in the background for 60 min"), actual = late.alert.calls)
    }

    @Test
    fun theCarViewDoesNotStartTheTimersAgain() = runTest {
        val app: TestApp = app(lock = false)
        connectFromCar(app = app)
        wait(minutes = 10)
        carVisible(app = app, visible = true)
        wait(minutes = 2)
        carVisible(app = app, visible = false)
        advanceTimeBy(delayTime = 3.minutes - 1.seconds)
        runCurrent()
        assertTrue(actual = app.state.voiceOn)
        advanceTimeBy(delayTime = 2.seconds)
        runCurrent()
        assertFalse(actual = app.state.voiceOn)
    }

    /** The car view goes away when the phone screen comes to the front, with a held disconnect and an open prompt. */
    private fun TestScope.heldDisconnectWithAnOpenPrompt(result: UnlockResult, phoneFirst: Boolean): TestApp {
        val app: TestApp = app()
        val prompt: CompletableDeferred<UnlockResult> = CompletableDeferred()
        app.lock.open = prompt
        connectFromCar(app = app, voiceOn = false)
        carVisible(app = app, visible = true)
        wait(minutes = 16)
        val logins: Int = app.link.count(call = "login")
        if (phoneFirst) {
            app.core.access.setVisible(visible = true)
            app.core.access.setCarVisible(visible = false)
        } else {
            app.core.access.setCarVisible(visible = false)
            app.core.access.setVisible(visible = true)
        }
        runCurrent()
        assertEquals(expected = 1, actual = app.lock.requests)
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        prompt.complete(value = result)
        runCurrent()
        wait(minutes = 60)
        assertEquals(expected = ConnectionState.Disconnected, actual = app.state.connection)
        assertEquals(expected = "The voice was off for 15 min", actual = app.state.message)
        assertEquals(expected = logins, actual = app.link.count(call = "login"))
        assertEquals(expected = listOf("notification:The voice was off for 15 min"), actual = app.alert.calls)
        assertEquals(expected = 1, actual = app.lock.requests)
        return app
    }

    @Test
    fun aHeldDisconnectDuringThePromptOfThePhoneScreenWins() = runTest {
        for (phoneFirst in listOf(true, false)) {
            val unlocked: TestApp = heldDisconnectWithAnOpenPrompt(result = UnlockResult.Unlocked, phoneFirst = phoneFirst)
            assertEquals(expected = 0, actual = unlocked.exit.closes)
            val failed: TestApp = heldDisconnectWithAnOpenPrompt(result = UnlockResult.Failed(reason = "Cancelled"), phoneFirst = phoneFirst)
            assertEquals(expected = 1, actual = failed.exit.closes)
        }
    }
}
