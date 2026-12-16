package io.github.npstash.gustaw.voicecode.transport

import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SilenceGateTest {
    /** The track of the SDK, and what the gate lets through at each change of it. */
    private class Track {
        var on: Boolean = false
        lateinit var gate: SilenceGate

        /** For each change of the track: its new value, and if the audio of the recorder passed at that time. */
        val changes: MutableList<Pair<Boolean, Boolean>> = mutableListOf()

        fun set(value: Boolean) {
            changes += value to passes()
            on = value
        }

        /** Gives a buffer with sound to the gate, and tells if the sound is still in it. */
        fun passes(): Boolean {
            val buffer: ByteBuffer = ByteBuffer.allocateDirect(SIZE)
            for (index in 0 until SIZE) {
                buffer.put(index, SOUND)
            }
            gate.filter(buffer = buffer, bytesRead = SIZE)
            val bytes: List<Byte> = (0 until SIZE).map { buffer.get(it) }
            assertTrue(actual = bytes.all { it == SOUND } || bytes.all { it == ZERO }, message = "a part of the buffer is changed")
            assertEquals(expected = 0, actual = buffer.position())
            return bytes.all { it == SOUND }
        }
    }

    private fun track(): Track {
        val track = Track()
        track.gate = SilenceGate(setTrack = { on -> track.set(value = on) })
        return track
    }

    @Test
    fun theBufferIsSilentWhileTheTrackMustBeOff() {
        val track: Track = track()
        // A new track is off.
        assertFalse(actual = track.passes())

        // The sound passes only after the track is on.
        track.gate.switch(on = true)
        assertEquals(expected = listOf(true to false), actual = track.changes)
        assertTrue(actual = track.on)
        assertTrue(actual = track.passes())

        // The silence starts before the track goes off.
        track.changes.clear()
        track.gate.switch(on = false)
        assertEquals(expected = listOf(false to false), actual = track.changes)
        assertFalse(actual = track.on)
        assertFalse(actual = track.passes())
    }

    @Test
    fun theChangeThatStopsTheRecorderGivesOnlySilence() {
        val track: Track = track()
        track.gate.stopRecorder()
        // The track goes on and off, and no sound passes during and after the change.
        assertEquals(expected = listOf(true to false, false to false), actual = track.changes)
        assertFalse(actual = track.on)
        assertFalse(actual = track.passes())

        // Also when the gate let the sound through before, e.g. the SDK itself switched the track off.
        track.gate.switch(on = true)
        track.on = false
        track.changes.clear()
        track.gate.stopRecorder()
        assertEquals(expected = listOf(true to false, false to false), actual = track.changes)
        assertFalse(actual = track.passes())
        // The switch of the user gives the sound again.
        track.gate.switch(on = true)
        assertTrue(actual = track.passes())
    }

    @Test
    fun onlyTheBytesOfTheRecorderAreChanged() {
        val track: Track = track()
        val buffer: ByteBuffer = ByteBuffer.allocateDirect(SIZE)
        for (index in 0 until SIZE) {
            buffer.put(index, SOUND)
        }
        track.gate.filter(buffer = buffer, bytesRead = SIZE / 2)
        assertEquals(expected = List(size = SIZE / 2) { ZERO } + List(size = SIZE / 2) { SOUND }, actual = (0 until SIZE).map { buffer.get(it) })
        // A number of bytes over the size of the buffer changes only the buffer.
        track.gate.filter(buffer = buffer, bytesRead = SIZE * 2)
        assertTrue(actual = (0 until SIZE).all { buffer.get(it) == ZERO })
    }

    private companion object {
        const val SIZE: Int = 16
        const val SOUND: Byte = 7
        const val ZERO: Byte = 0
    }
}
