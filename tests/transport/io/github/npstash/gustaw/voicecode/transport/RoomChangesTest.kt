package io.github.npstash.gustaw.voicecode.transport

import io.github.npstash.gustaw.voicecode.core.ports.DisconnectReason
import io.github.npstash.gustaw.voicecode.core.ports.LinkEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoomChangesTest {
    @Test
    fun onlyTheServiceGivesAnEventWhenItLeavesAndJoinsTheRoom() {
        assertEquals(
            expected = LinkEvent.ServiceLeft,
            actual = linkEvent(change = RoomChange.ParticipantLeft(identity = "voice_code.bot")),
        )
        assertEquals(
            expected = LinkEvent.ServiceJoined,
            actual = linkEvent(change = RoomChange.ParticipantJoined(identity = "voice_code.bot")),
        )
        assertNull(actual = linkEvent(change = RoomChange.ParticipantJoined(identity = "display")))
        // Another participant, e.g. a later display, is not important for the connection.
        assertNull(actual = linkEvent(change = RoomChange.ParticipantLeft(identity = "display")))
        assertNull(actual = linkEvent(change = RoomChange.ParticipantLeft(identity = null)))
    }

    @Test
    fun eachOtherChangeOfTheRoomGivesItsEvent() {
        assertEquals(expected = LinkEvent.Reconnecting, actual = linkEvent(change = RoomChange.Reconnecting))
        assertEquals(expected = LinkEvent.Reconnected, actual = linkEvent(change = RoomChange.Reconnected))
        assertEquals(
            expected = LinkEvent.Disconnected(reason = DisconnectReason.DuplicateIdentity),
            actual = linkEvent(change = RoomChange.Disconnected(reason = "DUPLICATE_IDENTITY")),
        )
        assertEquals(
            expected = LinkEvent.Disconnected(reason = DisconnectReason.Other(text = "SIGNAL_CLOSE")),
            actual = linkEvent(change = RoomChange.Disconnected(reason = "SIGNAL_CLOSE")),
        )
        assertEquals(
            expected = LinkEvent.ServiceTrack(playing = true),
            actual = linkEvent(change = RoomChange.Track(identity = "voice_code.bot", name = "speech", subscribed = true)),
        )
        assertEquals(
            expected = LinkEvent.ServiceTrack(playing = false),
            actual = linkEvent(change = RoomChange.Track(identity = "voice_code.bot", name = "speech", subscribed = false)),
        )
        assertNull(actual = linkEvent(change = RoomChange.Track(identity = "display", name = "speech", subscribed = true)))
        assertNull(actual = linkEvent(change = RoomChange.Track(identity = "voice_code.bot", name = "x", subscribed = true)))
    }
}
