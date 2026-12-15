package io.github.npstash.gustaw.voicecode.transport

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WavTest {
    /** A WAV file with an extra chunk before the data, as some tools write it. */
    private fun wav(sampleRate: Int, channels: Int, bits: Int, format: Int, samples: Int): ByteArray {
        val data: Int = samples * channels * (bits / 8)
        val buffer: ByteBuffer = ByteBuffer.allocate(12 + 24 + 12 + 8 + data).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(buffer.capacity() - 8).put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray()).putInt(16).putShort(format.toShort()).putShort(channels.toShort())
        buffer.putInt(sampleRate).putInt(sampleRate * channels * bits / 8)
        buffer.putShort((channels * bits / 8).toShort()).putShort(bits.toShort())
        buffer.put("LIST".toByteArray()).putInt(4).put("abcd".toByteArray())
        buffer.put("data".toByteArray()).putInt(data)
        return buffer.array()
    }

    @Test
    fun aWavFileWith16BitPcmGivesItsSamples() {
        val pcm: Pcm? = parseWav(wav = wav(sampleRate = 22050, channels = 1, bits = 16, format = 1, samples = 11025))
        assertNotNull(actual = pcm)
        assertEquals(expected = 22050, actual = pcm.sampleRate)
        assertEquals(expected = 1, actual = pcm.channels)
        assertEquals(expected = 22050, actual = pcm.samples.size)
        assertEquals(expected = 500L, actual = pcm.durationMs)
    }

    @Test
    fun anotherFileGivesNothing() {
        assertNull(actual = parseWav(wav = wav(sampleRate = 22050, channels = 1, bits = 8, format = 1, samples = 10)))
        assertNull(actual = parseWav(wav = wav(sampleRate = 22050, channels = 1, bits = 16, format = 3, samples = 10)))
        assertNull(actual = parseWav(wav = wav(sampleRate = 22050, channels = 1, bits = 16, format = 1, samples = 0)))
        assertNull(actual = parseWav(wav = "RIFF".toByteArray()))
        assertNull(actual = parseWav(wav = ByteArray(size = 64)))
        val cut: ByteArray = wav(sampleRate = 22050, channels = 1, bits = 16, format = 1, samples = 100)
        assertNull(actual = parseWav(wav = cut.copyOf(newSize = cut.size - 50)))
    }
}
