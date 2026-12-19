package io.github.npstash.gustav.voicecode.transport

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps the audio of the recorder silent while the microphone track must be off. It switches the track with
 * the given function, and it gets each buffer of the recorder before the SDK can send it.
 *
 * The silence starts before the track goes off, and it ends only after the track is on. The recorder gives its
 * buffers on its own thread.
 */
internal class SilenceGate(private val setTrack: (on: Boolean) -> Unit) {
    private val silent: AtomicBoolean = AtomicBoolean(true)

    /** Switches the track on or off. */
    fun switch(on: Boolean) {
        if (!on) {
            silent.set(true)
        }
        setTrack(on)
        if (on) {
            silent.set(false)
        }
    }

    /**
     * Makes a change of the track from on to off, with silence in each buffer during and after it. The SDK
     * stops its recorder only at such a change.
     */
    fun stopRecorder() {
        silent.set(true)
        setTrack(true)
        setTrack(false)
    }

    /** Writes silence into the buffer of the recorder while the track must be off. */
    fun filter(buffer: ByteBuffer, bytesRead: Int) {
        if (silent.get()) {
            for (index in 0 until minOf(bytesRead, buffer.capacity())) {
                buffer.put(index, 0)
            }
        }
    }
}
