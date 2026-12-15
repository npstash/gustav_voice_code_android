package io.github.npstash.gustaw.voicecode.transport

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.PlayResult
import io.github.npstash.gustaw.voicecode.core.ports.SoundData
import io.github.npstash.gustaw.voicecode.core.ports.SoundPlayer
import io.github.npstash.gustaw.voicecode.core.ports.SpeechEngine
import io.github.npstash.gustaw.voicecode.core.ports.VoiceGate
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine

/** The audio of the speech and of the sounds goes to the device of the call. */
private fun callAttributes(contentType: Int): AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
    .setContentType(contentType)
    .build()

/** The speech engine of Android. It starts at the first use. */
internal class AndroidSpeechEngine(private val context: Context, private val log: AppLog) : SpeechEngine {
    private var engine: CompletableDeferred<TextToSpeech?>? = null
    private var started: TextToSpeech? = null
    private val waiting: ConcurrentHashMap<String, (PlayResult) -> Unit> = ConcurrentHashMap()
    private val counter: AtomicLong = AtomicLong()

    private val listener: UtteranceProgressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) = Unit

        override fun onDone(utteranceId: String) {
            waiting.remove(utteranceId)?.invoke(PlayResult.Done)
        }

        @Suppress("OVERRIDE_DEPRECATION")
        override fun onError(utteranceId: String) {
            waiting.remove(utteranceId)?.invoke(PlayResult.Failed)
        }

        override fun onError(utteranceId: String, errorCode: Int) {
            waiting.remove(utteranceId)?.invoke(PlayResult.Failed)
        }

        override fun onStop(utteranceId: String, interrupted: Boolean) {
            waiting.remove(utteranceId)?.invoke(PlayResult.Failed)
        }
    }

    private suspend fun ready(): TextToSpeech? {
        engine?.let { return it.await() }
        val result: CompletableDeferred<TextToSpeech?> = CompletableDeferred()
        engine = result
        var created: TextToSpeech? = null
        created = TextToSpeech(context) { status ->
            val tts: TextToSpeech? = created
            if (status == TextToSpeech.SUCCESS && tts != null) {
                tts.setAudioAttributes(callAttributes(contentType = AudioAttributes.CONTENT_TYPE_SPEECH))
                tts.setOnUtteranceProgressListener(listener)
                started = tts
                result.complete(tts)
            } else {
                log.warning(message = "The speech engine of Android did not start: status $status")
                result.complete(null)
            }
        }
        return result.await()
    }

    override suspend fun canSpeak(language: String): Boolean {
        val tts: TextToSpeech = ready() ?: return false
        return tts.isLanguageAvailable(Locale.forLanguageTag(language)) >= TextToSpeech.LANG_AVAILABLE
    }

    override suspend fun speak(text: String, language: String): PlayResult {
        val tts: TextToSpeech = ready() ?: return PlayResult.Failed
        if (tts.setLanguage(Locale.forLanguageTag(language)) < TextToSpeech.LANG_AVAILABLE) {
            log.warning(message = "The speech engine has no voice for the language $language")
        }
        val id = "speech-${counter.incrementAndGet()}"
        return suspendCancellableCoroutine { continuation ->
            waiting[id] = { result -> if (continuation.isActive) continuation.resume(result) }
            continuation.invokeOnCancellation { waiting.remove(id) }
            if (tts.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), id) != TextToSpeech.SUCCESS) {
                waiting.remove(id)?.invoke(PlayResult.Failed)
            }
        }
    }

    override fun stop() {
        started?.stop()
    }

    override fun shutdown() {
        val tts: TextToSpeech? = started
        started = null
        engine = null
        waiting.clear()
        tts?.shutdown()
    }
}

/** The PCM audio of one WAV file. */
internal class Pcm(val sampleRate: Int, val channels: Int, val samples: ByteArray) {
    val durationMs: Long
        get() = samples.size * 1000L / (sampleRate * channels * BYTES_PER_SAMPLE)

    companion object {
        const val BYTES_PER_SAMPLE: Int = 2
    }
}

/** Reads a WAV file with 16-bit PCM. Gives null for another file. */
internal fun parseWav(wav: ByteArray): Pcm? {
    if (wav.size < 12 || String(wav, 0, 4, Charsets.US_ASCII) != "RIFF" || String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") {
        return null
    }
    val buffer: ByteBuffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    var position = 12
    var sampleRate = 0
    var channels = 0
    while (position + 8 <= wav.size) {
        val name = String(wav, position, 4, Charsets.US_ASCII)
        val size: Int = buffer.getInt(position + 4)
        val start: Int = position + 8
        if (size < 0 || start + size > wav.size) {
            return null
        }
        if (name == "fmt " && size >= 16) {
            val format: Int = buffer.getShort(start).toInt()
            channels = buffer.getShort(start + 2).toInt()
            sampleRate = buffer.getInt(start + 4)
            val bits: Int = buffer.getShort(start + 14).toInt()
            if (format != 1 || bits != 16 || channels !in 1..2 || sampleRate <= 0) {
                return null
            }
        } else if (name == "data") {
            if (sampleRate == 0 || size == 0) {
                return null
            }
            return Pcm(sampleRate = sampleRate, channels = channels, samples = wav.copyOfRange(start, start + size))
        }
        position = start + size + (size and 1)
    }
    return null
}

/** Plays the sounds of the connect with `AudioTrack`. */
internal class AndroidSoundPlayer(private val log: AppLog) : SoundPlayer {
    private val sounds: MutableMap<Int, Pcm> = mutableMapOf()
    private var playing: AudioTrack? = null

    override fun load(sounds: List<SoundData>) {
        for (sound in sounds) {
            val pcm: Pcm? = parseWav(wav = sound.wav)
            if (pcm == null) {
                log.warning(message = "Sound ${sound.number} is not a WAV file with 16-bit PCM and is dropped")
            } else {
                this.sounds[sound.number] = pcm
            }
        }
    }

    override suspend fun play(number: Int): PlayResult {
        val pcm: Pcm = sounds[number] ?: return PlayResult.Failed
        val track: AudioTrack = try {
            AudioTrack.Builder()
                .setAudioAttributes(callAttributes(contentType = AudioAttributes.CONTENT_TYPE_SONIFICATION))
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(pcm.sampleRate)
                        .setChannelMask(if (pcm.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.samples.size)
                .build()
        } catch (error: UnsupportedOperationException) {
            log.warning(message = "Sound $number has no audio output: $error")
            return PlayResult.Failed
        } catch (error: IllegalArgumentException) {
            log.warning(message = "Sound $number has no audio output: $error")
            return PlayResult.Failed
        }
        playing = track
        try {
            track.write(pcm.samples, 0, pcm.samples.size)
            track.play()
            delay(timeMillis = pcm.durationMs)
            return PlayResult.Done
        } finally {
            if (playing === track) {
                playing = null
            }
            track.release()
        }
    }

    override fun stop() {
        playing?.pause()
    }
}

/** The gate is always open. It installs no processing of the microphone audio. */
internal class AlwaysOpenGate : VoiceGate {
    override val open: StateFlow<Boolean> = MutableStateFlow(true)
}
