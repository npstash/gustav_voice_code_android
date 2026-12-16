package io.github.npstash.gustaw.voicecode.transport

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.EngineCheck
import io.github.npstash.gustaw.voicecode.core.ports.PlayResult
import io.github.npstash.gustaw.voicecode.core.ports.SoundData
import io.github.npstash.gustaw.voicecode.core.ports.SoundPlayer
import io.github.npstash.gustaw.voicecode.core.ports.SpeechEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** The maximum wait for the start of one speech engine. */
private val ENGINE_START_WAIT: Duration = 2.seconds

/** The audio of the speech and of the sounds goes to the device of the call. */
private fun callAttributes(contentType: Int): AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
    .setContentType(contentType)
    .build()

/**
 * The speech engines of Android. The check starts the default engine of the system. If it does not start for
 * the app, or has no voice for a language, the check starts each other engine of the phone, in their order.
 */
internal class AndroidSpeechEngine(private val context: Context, private val log: AppLog) : SpeechEngine {
    private class Started(val tts: TextToSpeech, val name: String)

    private class Engine(val packageName: String, val label: String)

    private var started: Started? = null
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

    override suspend fun prepare(languages: List<String>): EngineCheck {
        started?.let { return EngineCheck.Usable(name = it.name) }
        val reasons: MutableList<String> = mutableListOf()
        for (engine in engines()) {
            val tts: TextToSpeech? = create(engine = engine, reasons = reasons, languages = languages)
            if (tts != null) {
                tts.setAudioAttributes(callAttributes(contentType = AudioAttributes.CONTENT_TYPE_SPEECH))
                tts.setOnUtteranceProgressListener(listener)
                started = Started(tts = tts, name = engine.label)
                log.info(message = "The speech engine of the app is ${engine.label} (${engine.packageName})")
                return EngineCheck.Usable(name = engine.label)
            }
        }
        return EngineCheck.NotUsable(reason = reasons.joinToString(separator = "; ").ifEmpty { "the phone has no engine" })
    }

    /** The speech engines of the phone: the default engine of the system first. */
    private fun engines(): List<Engine> {
        val default: String? = Settings.Secure.getString(context.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH)
        val packages: PackageManager = context.packageManager
        return packages.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
            .map { Engine(packageName = it.serviceInfo.packageName, label = it.loadLabel(packages).toString()) }
            .distinctBy { it.packageName }
            .sortedByDescending { it.packageName == default }
    }

    /** Starts the engine. Gives it only if it started for the app and has a voice for each language. */
    private suspend fun create(engine: Engine, reasons: MutableList<String>, languages: List<String>): TextToSpeech? {
        val status: CompletableDeferred<Int> = CompletableDeferred()
        val tts = TextToSpeech(context, { status.complete(it) }, engine.packageName)
        val result: Int? = try {
            withTimeoutOrNull(timeout = ENGINE_START_WAIT) { status.await() }
        } catch (error: CancellationException) {
            // The connect ended during the check: the engine object does not stay.
            tts.shutdown()
            throw error
        }
        if (result != TextToSpeech.SUCCESS) {
            reasons += "${engine.packageName} did not start for the app (status $result)"
            tts.shutdown()
            return null
        }
        val missing: List<String> =
            languages.filter { tts.isLanguageAvailable(Locale.forLanguageTag(it)) < TextToSpeech.LANG_AVAILABLE }
        if (missing.isNotEmpty()) {
            reasons += "${engine.packageName} has no voice for ${missing.joinToString()}"
            tts.shutdown()
            return null
        }
        return tts
    }

    override suspend fun canSpeak(language: String): Boolean {
        val tts: TextToSpeech = started?.tts ?: return false
        return tts.isLanguageAvailable(Locale.forLanguageTag(language)) >= TextToSpeech.LANG_AVAILABLE
    }

    override suspend fun speak(text: String, language: String): PlayResult {
        val tts: TextToSpeech = started?.tts ?: return PlayResult.Failed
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
        started?.tts?.stop()
    }

    override fun shutdown() {
        val tts: TextToSpeech? = started?.tts
        started = null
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
