package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.ports.AppLog
import io.github.npstash.gustav.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustav.voicecode.core.ports.LinkEvent
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

private object NoLog : AppLog {
    override fun debug(message: String) = Unit

    override fun info(message: String) = Unit

    override fun warning(message: String) = Unit
}

/**
 * The room of the SDK 2.32.0 for the microphone track. A full reconnect removes the publications. After it, the SDK
 * publishes again only the tracks whose removed publication is not muted.
 *
 * The recorder follows the order of the SDK on an S23: it starts when the room starts to send the track, also
 * when the track is off. It stops only at a change of the track from on to off while the room sends the track,
 * and when the room sends the track no more. It reports each change some time later.
 */
private class FakeRoom(private val scope: TestScope) : MicrophoneTrack {
    private inner class Publication : MicrophonePublication {
        override var muted: Boolean = false
            set(value) {
                // The SDK does nothing for the same value, and it switches its track itself for a new one.
                if (value != field) {
                    sdkTrack = !value
                    field = value
                }
            }
    }

    /** The audio of the microphone went to the room. */
    var heard: Boolean = false
    private var removed: MicrophonePublication? = null

    /** The recorder of the SDK runs. */
    var recorder: Boolean = false
        private set

    /** The number of the calls that stop the recorder with the track off. */
    var forcedStops: Int = 0

    /** Gets each report of the recorder. */
    var onRecorder: (Boolean) -> Unit = {}

    /** The gate of the app for the buffers of the recorder: the real class. */
    private val gate: SilenceGate = SilenceGate(setTrack = { on -> sdkTrack = on })

    /** The track of the SDK. The SDK and the server can switch it without the gate. */
    private var sdkTrack: Boolean = false
        set(value) {
            val before: Boolean = field
            field = value
            listen()
            if (publication != null && before != value) {
                setRecorder(runs = value)
            }
        }

    override var enabled: Boolean
        get() = sdkTrack
        set(value) {
            gate.switch(on = value)
            listen()
        }

    override var publication: MicrophonePublication? = Publication()
        private set

    init {
        // The room started to send the track.
        setRecorder(runs = true)
    }

    override fun stopRecorder() {
        forcedStops += 1
        gate.stopRecorder()
        listen()
    }

    /** The server mutes or unmutes the publication: the SDK switches its track. */
    fun serverMute(muted: Boolean) {
        publication?.muted = muted
        listen()
    }

    /** The room sends the buffer of the recorder now: tells if the sound of the microphone is in it. */
    fun hearsNow(): Boolean {
        if (!sdkTrack || publication == null) {
            return false
        }
        val buffer: ByteBuffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
        for (index in 0 until BUFFER_SIZE) {
            buffer.put(index, 1)
        }
        gate.filter(buffer = buffer, bytesRead = BUFFER_SIZE)
        return (0 until BUFFER_SIZE).any { buffer.get(it) != 0.toByte() }
    }

    /** The recorder starts by itself, e.g. after a change of the audio of the system. */
    fun startRecorder() = setRecorder(runs = true)

    private fun setRecorder(runs: Boolean) {
        if (runs == recorder) {
            return
        }
        recorder = runs
        scope.backgroundScope.launch {
            delay(duration = 50.milliseconds)
            onRecorder(runs)
        }
    }

    private fun listen() {
        heard = heard || hearsNow()
    }

    fun removePublication() {
        removed = publication
        publication = null
        setRecorder(runs = false)
    }

    fun publishAgain() {
        if (removed?.muted == false) {
            publication = Publication()
            listen()
            setRecorder(runs = true)
        }
        removed = null
    }

    private companion object {
        const val BUFFER_SIZE: Int = 8
    }
}

class MicrophoneTest {
    private class Setup(scope: TestScope) {
        val room: FakeRoom = FakeRoom(scope = scope)
        val events: MutableList<LinkEvent> = mutableListOf()
        val microphone: Microphone =
            Microphone(track = room, scope = scope.backgroundScope, log = NoLog, onEvent = { events += it })

        init {
            room.onRecorder = { runs -> microphone.onRecorder(running = runs) }
            microphone.setMuted(muted = true)
            microphone.onPublicationChanged()
        }

        fun removePublication() {
            room.removePublication()
            microphone.onPublicationChanged()
        }

        fun publishAgain() {
            room.publishAgain()
            microphone.onPublicationChanged()
        }
    }

    private val lost: LinkEvent =
        LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "the microphone track is not published"))

    @Test
    fun noRecorderRunsWhileTheMicrophoneIsOff() = runTest {
        // The room starts to send the track while it is off: the SDK starts its recorder.
        val setup = Setup(scope = this)
        assertTrue(actual = setup.room.recorder)
        advanceTimeBy(delayTime = 400.milliseconds)
        assertFalse(actual = setup.room.recorder)
        assertEquals(expected = 1, actual = setup.room.forcedStops)
        assertFalse(actual = setup.room.heard)

        // The switch of the user: the SDK starts and stops the recorder itself, and the app does nothing more.
        setup.microphone.setMuted(muted = false)
        assertTrue(actual = setup.room.recorder)
        advanceTimeBy(delayTime = 1.seconds)
        setup.microphone.setMuted(muted = true)
        assertFalse(actual = setup.room.recorder)
        // A fast change: the reports of the start and of the stop come after it.
        setup.microphone.setMuted(muted = false)
        setup.microphone.setMuted(muted = true)
        advanceTimeBy(delayTime = 2.seconds)
        assertFalse(actual = setup.room.recorder)
        assertEquals(expected = 1, actual = setup.room.forcedStops)

        // A full reconnect of the SDK with the microphone off: the new connection starts the recorder again.
        setup.microphone.onReconnecting()
        setup.removePublication()
        setup.microphone.onReconnected()
        setup.publishAgain()
        assertTrue(actual = setup.room.recorder)
        advanceTimeBy(delayTime = 400.milliseconds)
        assertFalse(actual = setup.room.recorder)
        assertEquals(expected = 2, actual = setup.room.forcedStops)

        // The recorder starts by itself while the microphone is off, e.g. after a call.
        setup.room.startRecorder()
        advanceTimeBy(delayTime = 400.milliseconds)
        assertFalse(actual = setup.room.recorder)
        assertEquals(expected = 3, actual = setup.room.forcedStops)
        advanceTimeBy(delayTime = 1.minutes)
        assertEquals(expected = 3, actual = setup.room.forcedStops)
        // No audio of the microphone went out in these changes, except while the switch was on.
        val quiet = Setup(scope = this)
        advanceTimeBy(delayTime = 1.seconds)
        assertFalse(actual = quiet.room.recorder)
        assertFalse(actual = quiet.room.heard)
    }

    @Test
    fun aMuteOfTheServerWithTheSwitchOnGetsNoStopOfTheAppAndTheSoundComesBack() = runTest {
        val setup = Setup(scope = this)
        advanceTimeBy(delayTime = 1.seconds)
        setup.microphone.setMuted(muted = false)
        assertTrue(actual = setup.room.hearsNow())
        val stops: Int = setup.room.forcedStops

        // The server mutes the track. The recorder starts by itself in this time.
        setup.room.serverMute(muted = true)
        assertFalse(actual = setup.room.hearsNow())
        setup.room.startRecorder()
        advanceTimeBy(delayTime = 2.seconds)
        // The switch of the user is on: the app does not stop the recorder, and it starts no silence.
        assertEquals(expected = stops, actual = setup.room.forcedStops)
        setup.room.serverMute(muted = false)
        assertTrue(actual = setup.room.hearsNow())
    }

    @Test
    fun theMicrophoneWorksAgainAfterAFullReconnect() = runTest {
        // The user had the microphone on, or off: the SDK publishes the track again in the two cases.
        for (muted in listOf(false, true)) {
            val setup = Setup(scope = this)
            setup.microphone.setMuted(muted = muted)
            setup.room.heard = false
            setup.microphone.onReconnecting()
            setup.removePublication()
            setup.microphone.onReconnected()
            // The SDK publishes the track only after its event: the session does not get the event before.
            assertEquals(expected = listOf<LinkEvent>(LinkEvent.Reconnecting), actual = setup.events)
            setup.publishAgain()
            assertEquals(expected = listOf(LinkEvent.Reconnecting, LinkEvent.Reconnected), actual = setup.events)
            assertEquals(expected = true, actual = setup.room.publication?.muted)
            assertFalse(actual = setup.room.heard)
            setup.microphone.setMuted(muted = false)
            assertEquals(expected = false, actual = setup.room.publication?.muted)
            assertTrue(actual = setup.room.heard)
            advanceTimeBy(delayTime = 60.seconds)
            assertEquals(expected = 2, actual = setup.events.size)
        }
    }

    @Test
    fun theOrderOfTheChangesAndTheEventsIsNotImportant() = runTest {
        // The SDK removes the publication before the app gets the event, and publishes it again before its second event.
        val setup = Setup(scope = this)
        setup.removePublication()
        runCurrent()
        setup.microphone.onReconnecting()
        setup.publishAgain()
        assertFalse(actual = setup.room.heard)
        setup.microphone.onReconnected()
        assertEquals(expected = listOf(LinkEvent.Reconnecting, LinkEvent.Reconnected), actual = setup.events)
        assertEquals(expected = true, actual = setup.room.publication?.muted)
        advanceTimeBy(delayTime = 60.seconds)
        assertEquals(expected = 2, actual = setup.events.size)
        assertFalse(actual = setup.room.heard)
    }

    @Test
    fun aMuteWithoutAPublicationStillGivesSilence() = runTest {
        val setup = Setup(scope = this)
        setup.microphone.setMuted(muted = false)
        assertTrue(actual = setup.room.heard)
        // The SDK removed the publication, and the app does not know it yet. The user switches the microphone off.
        setup.room.removePublication()
        setup.microphone.setMuted(muted = true)
        setup.room.heard = false
        // The removed publication is not muted: the SDK publishes the track.
        setup.room.publishAgain()
        assertNotNull(actual = setup.room.publication)
        assertFalse(actual = setup.room.enabled)
        assertFalse(actual = setup.room.heard)
    }

    @Test
    fun aRoomWithoutTheMicrophoneTrackEndsTheConnection() = runTest {
        // The SDK could not publish the track again after the reconnect.
        val failed = Setup(scope = this)
        failed.microphone.onReconnecting()
        failed.removePublication()
        failed.microphone.onReconnected()
        advanceTimeBy(delayTime = 4900.milliseconds)
        runCurrent()
        assertEquals(expected = listOf<LinkEvent>(LinkEvent.Reconnecting), actual = failed.events)
        advanceTimeBy(delayTime = 200.milliseconds)
        runCurrent()
        assertEquals(expected = listOf(LinkEvent.Reconnecting, lost), actual = failed.events)

        // The server removed the track without a reconnect.
        val removed = Setup(scope = this)
        removed.removePublication()
        advanceTimeBy(delayTime = 5100.milliseconds)
        runCurrent()
        assertEquals(expected = listOf(lost), actual = removed.events)

        // A new reconnect, or the end of the room, ends the wait.
        val again = Setup(scope = this)
        again.removePublication()
        again.microphone.onReconnecting()
        advanceTimeBy(delayTime = 60.seconds)
        again.microphone.onReconnected()
        again.microphone.close()
        advanceTimeBy(delayTime = 60.seconds)
        assertEquals(expected = listOf<LinkEvent>(LinkEvent.Reconnecting), actual = again.events)
    }

    @Test
    fun theEventConnectedEndsAFullReconnect() = runTest {
        // The SDK can end a full reconnect with the event of a first connect.
        val setup = Setup(scope = this)
        setup.microphone.onConnected()
        assertEquals(expected = emptyList(), actual = setup.events)
        setup.microphone.onReconnecting()
        setup.removePublication()
        setup.microphone.onConnected()
        setup.publishAgain()
        assertEquals(expected = listOf(LinkEvent.Reconnecting, LinkEvent.Reconnected), actual = setup.events)
        assertEquals(expected = true, actual = setup.room.publication?.muted)
        advanceTimeBy(delayTime = 60.seconds)
        assertEquals(expected = 2, actual = setup.events.size)
        assertFalse(actual = setup.room.heard)
    }

    @Test
    fun theTrackStaysOffAfterAReconnectUntilTheSessionSwitchesItOn() = runTest {
        val setup = Setup(scope = this)
        setup.microphone.setMuted(muted = false)
        setup.room.heard = false
        setup.microphone.onReconnecting()
        // An unmute from before the reconnect comes late: the session does not know the reconnect yet.
        setup.microphone.setMuted(muted = false)
        setup.removePublication()
        setup.microphone.onReconnected()
        setup.publishAgain()
        assertEquals(expected = listOf(LinkEvent.Reconnecting, LinkEvent.Reconnected), actual = setup.events)
        assertFalse(actual = setup.room.enabled)
        assertFalse(actual = setup.room.heard)
        // The session unmutes after the answer Welcome.
        setup.microphone.setMuted(muted = false)
        assertTrue(actual = setup.room.heard)
    }
}
