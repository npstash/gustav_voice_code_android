package io.github.npstash.gustaw.voicecode.transport

import kotlin.test.Test
import kotlin.test.assertEquals

class OwnRecordersTest {
    @Test
    fun eachRoomHasItsOwnRecorderAndARoomThatEndedCountsNoMore() {
        val recorders = OwnRecorders()
        val first = RoomKey()
        val second = RoomKey()
        val third = RoomKey()
        recorders.roomStarted(room = first)
        recorders.report(room = first, running = true)
        recorders.report(room = first, running = true)
        assertEquals(expected = 1, actual = recorders.running)

        // The next room starts its recorder before the stop of the old recorder comes.
        recorders.roomStarted(room = second)
        recorders.report(room = second, running = true)
        assertEquals(expected = 2, actual = recorders.running)
        recorders.report(room = first, running = false)
        assertEquals(expected = 1, actual = recorders.running)

        // The room ends with no stop of its recorder: its entry is gone.
        recorders.roomEnded(room = second)
        assertEquals(expected = 0, actual = recorders.running)
        // A late report of a room that ended is not counted, and it does not hide a recorder that runs.
        recorders.roomStarted(room = third)
        recorders.report(room = third, running = true)
        recorders.report(room = second, running = true)
        recorders.report(room = first, running = false)
        assertEquals(expected = 1, actual = recorders.running)
        recorders.report(room = second, running = false)
        assertEquals(expected = 1, actual = recorders.running)
        recorders.report(room = third, running = false)
        assertEquals(expected = 0, actual = recorders.running)
    }
}
