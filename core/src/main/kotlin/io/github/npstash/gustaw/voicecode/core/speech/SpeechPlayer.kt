package io.github.npstash.gustaw.voicecode.core.speech

import io.github.npstash.gustaw.voicecode.core.ITEM_ORDER_WAIT
import io.github.npstash.gustaw.voicecode.core.QUEUE_MAX
import io.github.npstash.gustaw.voicecode.core.SPEECH_FAILURES_MAX
import io.github.npstash.gustaw.voicecode.core.SPEECH_LANGUAGES
import io.github.npstash.gustaw.voicecode.core.model.BrokenSpeech
import io.github.npstash.gustaw.voicecode.core.model.PlaybackEvent
import io.github.npstash.gustaw.voicecode.core.model.PlaybackReport
import io.github.npstash.gustaw.voicecode.core.model.SoundsItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechKind
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import io.github.npstash.gustaw.voicecode.core.ports.Clock
import io.github.npstash.gustaw.voicecode.core.ports.EngineCheck
import io.github.npstash.gustaw.voicecode.core.ports.PlayResult
import io.github.npstash.gustaw.voicecode.core.ports.SoundData
import io.github.npstash.gustaw.voicecode.core.ports.SoundPlayer
import io.github.npstash.gustaw.voicecode.core.ports.SpeechEngine
import java.util.Base64
import java.util.TreeMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

/**
 * Plays the speech items in their order: one item at a time, each part in its language, and the sounds.
 * It gives a report for the start and the end of each item.
 *
 * The carrier does not keep the order of the items. The player puts them in order: the outputs in the
 * order of their first item, the items of an output by their index. It waits a limited time for a missing item.
 */
class SpeechPlayer(
    private val engine: SpeechEngine,
    private val sounds: SoundPlayer,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val log: AppLog,
) {
    /** One item in the order of the playback: an item to play, or an item that the app can only report. */
    private sealed interface Step {
        val index: Int
        val last: Boolean

        class Play(val item: SpeechItem) : Step {
            override val index: Int = item.index
            override val last: Boolean = item.last
        }

        class Broken(val item: BrokenSpeech) : Step {
            override val index: Int = item.index
            override val last: Boolean = item.last
        }
    }

    /** The items of one output that wait for their turn. */
    private class Output(val id: String) {
        var next: Int = 0
        val held: TreeMap<Int, Step> = TreeMap()
    }

    private var queue: Channel<Step> = Channel(capacity = QUEUE_MAX)
    private var worker: Job? = null
    private var orderWait: Job? = null
    private val outputs: ArrayDeque<Output> = ArrayDeque()

    /** The numbers of the sounds that the app has. */
    private val loadedSounds: MutableStateFlow<Set<Int>> = MutableStateFlow(emptySet())

    /** The last outputs that ended. A late item of one of them is dropped. */
    private val ended: ArrayDeque<String> = ArrayDeque()

    /** The service speaks nothing: the player plays nothing and drops each item. */
    private var held: Boolean = false

    /** The number of holds until now. An item that plays when a hold starts is cut, and gets no more report. */
    private var holds: Int = 0

    /** The item that plays now, or null. */
    private var playing: SpeechItem? = null

    /** The outputs that still have items in the player, and that speak a conversation entry again: the ID of the entry. */
    private val replays: MutableMap<String, Long> = mutableMapOf()

    /** The last outputs that the app cut: each item of one of them is dropped with no report. */
    private val cut: ArrayDeque<String> = ArrayDeque()

    /** The number of speech items in sequence that the engine did not speak. */
    private var engineFailures: Int = 0

    private val engineDown: Boolean
        get() = engineFailures >= SPEECH_FAILURES_MAX

    /** Called one time in a playback when the engine did not speak SPEECH_FAILURES_MAX items in sequence. */
    var onEngineFailed: () -> Unit = {}

    /** Checks if the phone has a speech engine that the app can use, and starts it. */
    suspend fun prepare(): EngineCheck = engine.prepare(languages = SPEECH_LANGUAGES)

    /** Starts a new playback. Each report goes to the function. */
    fun start(onReport: (PlaybackReport) -> Unit) {
        stop()
        engineFailures = 0
        val steps: Channel<Step> = Channel(capacity = QUEUE_MAX)
        queue = steps
        worker = scope.launch {
            for (step in steps) {
                when (step) {
                    // After the engine failed, the items get no report: the service makes their output again.
                    is Step.Play -> if (!held && !engineDown && step.item.output !in cut) play(item = step.item, onReport = onReport)
                    is Step.Broken -> if (!held && !engineDown) {
                        log.warning(message = "Item ${step.item.index} of output ${step.item.output} is not valid: failed")
                        onReport(report(output = step.item.output, index = step.item.index, event = PlaybackEvent.Failed))
                    }
                }
            }
        }
    }

    /** Ends the playback and drops each item that waits. */
    fun stop() {
        orderWait?.cancel()
        orderWait = null
        outputs.clear()
        ended.clear()
        replays.clear()
        cut.clear()
        playing = null
        val job: Job = worker ?: return
        worker = null
        queue.close()
        job.cancel()
        engine.stop()
        sounds.stop()
    }

    /**
     * A hold starts: the playback stops. The player drops the item that plays, each item that waits and each
     * item that comes during the hold, with no report: the service dropped them too.
     */
    fun hold() {
        if (held) {
            return
        }
        held = true
        holds += 1
        orderWait?.cancel()
        orderWait = null
        outputs.clear()
        ended.clear()
        replays.clear()
        if (worker != null) {
            engine.stop()
            sounds.stop()
        }
    }

    /** The hold ended: the player plays the items that come from now. */
    fun resume() {
        held = false
    }

    /** The replay of the entry stopped: the player cuts its output, with no report. Each other output continues. */
    fun cutReplay(entry: Long) {
        val stopped: Set<String> = replays.filterValues { it == entry }.keys.toSet()
        for (id in stopped) {
            replays.remove(id)
            cut.addLast(id)
            outputs.removeAll { it.id == id }
        }
        while (cut.size > ENDED_OUTPUTS_MAX) {
            cut.removeFirst()
        }
        if (playing?.output in stopped) {
            engine.stop()
        }
        if (stopped.isNotEmpty()) {
            release()
        }
    }

    /** Ends the playback and the speech engine. */
    fun shutdown() {
        stop()
        engine.shutdown()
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
        loadedSounds.value = loadedSounds.value + data.map { it.number }
    }

    fun enqueue(item: SpeechItem) {
        if (item.replay != null && worker != null && !held && item.output !in cut) {
            replays[item.output] = item.replay
        }
        accept(output = item.output, step = Step.Play(item = item))
    }

    /** Takes an item that is not valid: the app reports it as failed at its place in the order. */
    fun enqueueBroken(item: BrokenSpeech) {
        accept(output = item.output, step = Step.Broken(item = item))
    }

    private fun accept(output: String, step: Step) {
        if (worker == null) {
            return
        }
        if (held || output in cut) {
            return
        }
        val known: Output? = outputs.firstOrNull { it.id == output }
        if (known == null && output in ended) {
            log.warning(message = "Item ${step.index} of output $output came after the end of the output and is dropped")
            return
        }
        val target: Output = known ?: Output(id = output).also { outputs.addLast(it) }
        if (step.index < target.next || step.index in target.held) {
            log.warning(message = "Item ${step.index} of output $output came again or too late and is dropped")
            return
        }
        target.held[step.index] = step
        release()
    }

    /** Gives each item whose turn came to the playback. Starts the wait for a missing item. */
    private fun release() {
        var progress = false
        while (outputs.isNotEmpty()) {
            val head: Output = outputs.first()
            val step: Step = head.held.remove(head.next) ?: break
            progress = true
            head.next += 1
            if (queue.trySend(step).isFailure) {
                log.warning(message = "The queue of the speech is full: item ${step.index} of output ${head.id} is dropped")
            }
            if (step.last) {
                end(output = head)
            }
        }
        // An item waits behind a missing one: an item of the first output, or an item of a later output.
        val blocked: Boolean = outputs.any { it.held.isNotEmpty() }
        if (progress || !blocked) {
            orderWait?.cancel()
            orderWait = null
        }
        if (blocked && orderWait == null) {
            orderWait = scope.launch {
                clock.wait(duration = ITEM_ORDER_WAIT)
                orderWait = null
                skipMissing()
            }
        }
    }

    private fun end(output: Output) {
        outputs.remove(output)
        ended.addLast(output.id)
        while (ended.size > ENDED_OUTPUTS_MAX) {
            ended.removeFirst()
        }
    }

    private fun skipMissing() {
        val head: Output = outputs.firstOrNull() ?: return
        val first: Int? = head.held.keys.firstOrNull()
        if (first == null) {
            log.warning(message = "Output ${head.id}: no item ${head.next} came in ${ITEM_ORDER_WAIT.inWholeSeconds} s; the output ends")
            end(output = head)
        } else {
            log.warning(message = "Output ${head.id}: item ${head.next} did not come in ${ITEM_ORDER_WAIT.inWholeSeconds} s; item $first follows")
            head.next = first
        }
        release()
    }

    private fun report(output: String, index: Int, event: PlaybackEvent): PlaybackReport =
        PlaybackReport(output = output, index = index, event = event)

    private suspend fun play(item: SpeechItem, onReport: (PlaybackReport) -> Unit) {
        val before: Int = holds
        onReport(report(output = item.output, index = item.index, event = PlaybackEvent.Started))
        playing = item
        val result: PlayResult = if (item.kind == SpeechKind.Sound) playSound(item = item) else speak(item = item)
        playing = null
        if (item.last) {
            replays.remove(item.output)
        }
        if (holds != before || item.output in cut) {
            // A hold or the stop of a replay cut the item: the service does not wait for its report.
            return
        }
        val event: PlaybackEvent = if (result == PlayResult.Done) PlaybackEvent.Ended else PlaybackEvent.Failed
        if (item.kind != SpeechKind.Sound) {
            engineFailures = if (result == PlayResult.Failed) engineFailures + 1 else 0
        }
        if (result == PlayResult.Failed) {
            log.warning(message = "The playback of item ${item.index} of output ${item.output} failed")
        }
        onReport(report(output = item.output, index = item.index, event = event))
        if (engineFailures == SPEECH_FAILURES_MAX) {
            log.warning(message = "The speech engine did not speak $SPEECH_FAILURES_MAX items in sequence")
            onEngineFailed()
        }
    }

    private suspend fun playSound(item: SpeechItem): PlayResult {
        val number: Int = item.sound ?: return PlayResult.Failed
        // The item `sounds` can come after the first sound item: the sound waits for it, for a limited time.
        if (number !in loadedSounds.value) {
            orderWaitFor(number = number)
        }
        return if (held) PlayResult.Failed else sounds.play(number = number)
    }

    private suspend fun orderWaitFor(number: Int) {
        coroutineScope {
            val timeout: Job = launch {
                clock.wait(duration = ITEM_ORDER_WAIT)
                log.warning(message = "Sound $number did not come in ${ITEM_ORDER_WAIT.inWholeSeconds} s")
            }
            val arrival: Job = launch { loadedSounds.first { number in it } }
            select<Unit> {
                timeout.onJoin { }
                arrival.onJoin { }
            }
            timeout.cancel()
            arrival.cancel()
        }
    }

    private suspend fun speak(item: SpeechItem): PlayResult {
        for (part in item.parts) {
            if (part.text.isBlank()) {
                continue
            }
            if (held || item.output in cut) {
                return PlayResult.Failed
            }
            // A part in a language without a voice gets the voice of the language of the sentence.
            val language: String = if (engine.canSpeak(language = part.language)) part.language else item.language
            if (engine.speak(text = part.text, language = language) == PlayResult.Failed) {
                return PlayResult.Failed
            }
        }
        return PlayResult.Done
    }

    private companion object {
        const val ENDED_OUTPUTS_MAX: Int = 100
    }
}
