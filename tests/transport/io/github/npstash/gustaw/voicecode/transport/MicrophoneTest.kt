package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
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
 */
private class FakeRoom : MicrophoneTrack {
    private inner class Publication : MicrophonePublication {
        override var muted: Boolean = false
            set(value) {
                // The SDK does nothing for the same value, and it switches the track for a new one.
                if (value != field) {
                    enabled = !value
                    field = value
                }
            }
    }

    /** The audio of the microphone went to the room. */
    var heard: Boolean = false
    private var removed: MicrophonePublication? = null

    override var enabled: Boolean = false
        set(value) {
            field = value
            listen()
        }

    override var publication: MicrophonePublication? = Publication()
        private set

    private fun listen() {
        heard = heard || (enabled && publication != null)
    }

    fun removePublication() {
        removed = publication
        publication = null
    }

    fun publishAgain() {
        if (removed?.muted == false) {
            publication = Publication()
            listen()
        }
        removed = null
    }
}

class MicrophoneTest {
    private class Setup(scope: TestScope) {
        val room: FakeRoom = FakeRoom()
        val events: MutableList<LinkEvent> = mutableListOf()
        val microphone: Microphone =
            Microphone(track = room, scope = scope.backgroundScope, log = NoLog, onEvent = { events += it })

        init {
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
