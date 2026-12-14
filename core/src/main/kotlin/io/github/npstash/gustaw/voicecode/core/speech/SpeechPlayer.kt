package io.github.npstash.gustaw.voicecode.core.speech

import io.github.npstash.gustaw.voicecode.core.model.PlaybackEvent
import io.github.npstash.gustaw.voicecode.core.model.PlaybackReport
import io.github.npstash.gustaw.voicecode.core.model.SoundsItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechKind
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.PlayResult
import io.github.npstash.gustaw.voicecode.core.ports.SoundData
import io.github.npstash.gustaw.voicecode.core.ports.SoundPlayer
import io.github.npstash.gustaw.voicecode.core.ports.SpeechEngine
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Plays the speech items in their order: one item at a time, each part in its language, and the sounds.
 * It gives a report for the start and the end of each item.
 */
class SpeechPlayer(
    private val engine: SpeechEngine,
    private val sounds: SoundPlayer,
    private val scope: CoroutineScope,
    private val log: AppLog,
) {
    private var queue: Channel<SpeechItem> = Channel(capacity = Channel.UNLIMITED)
    private var worker: Job? = null

    /** Starts a new playback. Each report goes to the function. */
    fun start(onReport: (PlaybackReport) -> Unit) {
        stop()
        val items: Channel<SpeechItem> = Channel(capacity = Channel.UNLIMITED)
        queue = items
        worker = scope.launch {
            for (item in items) {
                play(item = item, onReport = onReport)
            }
        }
    }

    /** Ends the playback and drops each item that waits. */
    fun stop() {
        val job: Job = worker ?: return
        worker = null
        queue.close()
        job.cancel()
        engine.stop()
        sounds.stop()
    }

    /** Keeps the sounds of the connect. */
    fun loadSounds(item: SoundsItem) {
        val data: List<SoundData> = item.sounds.mapNotNull { sound ->
            try {
                SoundData(number = sound.number, wav = Base64.getDecoder().decode(sound.wav))
            } catch (_: IllegalArgumentException) {
                log.warning(message = "Sound ${sound.number} is not valid base64 and is dropped")
                null
            }
        }
        sounds.load(sounds = data)
    }

    fun enqueue(item: SpeechItem) {
        queue.trySend(item)
    }

    private suspend fun play(item: SpeechItem, onReport: (PlaybackReport) -> Unit) {
        onReport(PlaybackReport(output = item.output, index = item.index, event = PlaybackEvent.Started))
        val result: PlayResult = if (item.kind == SpeechKind.Sound) playSound(item = item) else speak(item = item)
        val event: PlaybackEvent = if (result == PlayResult.Done) PlaybackEvent.Ended else PlaybackEvent.Failed
        if (result == PlayResult.Failed) {
            log.warning(message = "The playback of item ${item.index} of output ${item.output} failed")
        }
        onReport(PlaybackReport(output = item.output, index = item.index, event = event))
    }

    private suspend fun playSound(item: SpeechItem): PlayResult {
        val number: Int = item.sound ?: return PlayResult.Failed
        return sounds.play(number = number)
    }

    private suspend fun speak(item: SpeechItem): PlayResult {
        for (part in item.parts) {
            if (part.text.isBlank()) {
                continue
            }
            // A part in a language without a voice gets the voice of the language of the sentence.
            val language: String = if (engine.canSpeak(language = part.language)) part.language else item.language
            if (engine.speak(text = part.text, language = language) == PlayResult.Failed) {
                return PlayResult.Failed
            }
        }
        return PlayResult.Done
    }
}
