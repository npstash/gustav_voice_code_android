package io.github.npstash.gustaw.voicecode.transport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
        assertEquals(expected = 0, actual = recorders.stopping)
        recorders.roomEnded(room = second)
        assertEquals(expected = 0, actual = recorders.running)
        // Its recorder can still record until its stop comes.
        assertEquals(expected = 1, actual = recorders.stopping)
        // A late report of a room that ended is not counted, and it does not hide a recorder that runs.
        recorders.roomStarted(room = third)
        recorders.report(room = third, running = true)
        recorders.report(room = second, running = true)
        recorders.report(room = first, running = false)
        assertEquals(expected = 1, actual = recorders.running)
        assertEquals(expected = 1, actual = recorders.stopping)
        recorders.report(room = second, running = false)
        assertEquals(expected = 1, actual = recorders.running)
        assertEquals(expected = 0, actual = recorders.stopping)
        // A room whose recorder did not run when it ended has no recorder that stops.
        recorders.roomEnded(room = first)
        assertEquals(expected = 0, actual = recorders.stopping)
        recorders.report(room = third, running = false)
        assertEquals(expected = 0, actual = recorders.running)
    }

    @Test
    fun aRecorderWhoseStopNeverComesCountsOnlyWhileAndroidCanHaveItsRecording() {
        val recorders = OwnRecorders()
        val old = RoomKey()
        val next = RoomKey()
        recorders.roomStarted(room = old)
        recorders.report(room = old, running = true)
        recorders.roomEnded(room = old)
        recorders.roomStarted(room = next)
        recorders.report(room = next, running = true)
        assertEquals(expected = 1, actual = recorders.stopping)
        // Android has two recordings: the old recorder can be one of them.
        assertFalse(actual = recorders.recordingsSeen(voice = 2))
        assertEquals(expected = 1, actual = recorders.stopping)
        // Android has no more recordings than the recorders that run: the old recorder does not record.
        assertTrue(actual = recorders.recordingsSeen(voice = 1))
        assertEquals(expected = 0, actual = recorders.stopping)
        assertEquals(expected = 1, actual = recorders.running)
        assertFalse(actual = recorders.recordingsSeen(voice = 0))
    }

    @Test
    fun theReportsGiveTheOwnRecordersBeforeTheFirstNumberOfTheRecordings() {
        val events: MutableList<AudioEvent> = mutableListOf()
        val reports = RecordingReports(send = { events += it })
        val room = RoomKey()
        reports.roomStarted(room = room)
        // Without the audio no report goes out.
        reports.ownRecording(room = room, running = true)
        reports.recordings(voice = 1)
        reports.roomEnded(room = room)
        assertEquals(expected = emptyList<AudioEvent>(), actual = events)

        reports.audioStarted(audio = 3, voice = 1)
        assertEquals(
            expected = listOf<AudioEvent>(
                AudioEvent.OwnRecordings(audio = 3, running = 0, stopping = 1),
                AudioEvent.Recordings(audio = 3, voice = 1),
            ),
            actual = events,
        )
        // A number that the running recorders explain removes the stopping recorder, and the machine gets it.
        events.clear()
        reports.recordings(voice = 0)
        assertEquals(
            expected = listOf<AudioEvent>(
                AudioEvent.Recordings(audio = 3, voice = 0),
                AudioEvent.OwnRecordings(audio = 3, running = 0, stopping = 0),
            ),
            actual = events,
        )
        events.clear()
        reports.audioEnded()
        reports.recordings(voice = 2)
        assertEquals(expected = emptyList<AudioEvent>(), actual = events)
    }
}
