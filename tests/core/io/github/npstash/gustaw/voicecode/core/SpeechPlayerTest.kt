package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.model.BrokenSpeech
import io.github.npstash.gustaw.voicecode.core.model.Parsed
import io.github.npstash.gustaw.voicecode.core.model.PlaybackEvent
import io.github.npstash.gustaw.voicecode.core.model.PlaybackReport
import io.github.npstash.gustaw.voicecode.core.model.SoundsItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechTopicItem
import io.github.npstash.gustaw.voicecode.core.model.Wire
import io.github.npstash.gustaw.voicecode.core.speech.SpeechPlayer
import kotlin.test.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class SpeechPlayerTest {
    private val engine: FakeSpeechEngine = FakeSpeechEngine()
    private val sounds: FakeSoundPlayer = FakeSoundPlayer()
    private val log: ListLog = ListLog()

    /** Each report and each spoken part, in their order. */
    private val trace: MutableList<String> = mutableListOf()

    private fun player(scope: TestScope): SpeechPlayer {
        val player = SpeechPlayer(
            engine = engine,
            sounds = sounds,
            clock = TestClock(scheduler = scope.testScheduler),
            scope = scope.backgroundScope,
            log = log,
        )
        player.start(onReport = { report: PlaybackReport -> record(report = report) })
        return player
    }

    private fun record(report: PlaybackReport) {
        trace += engine.spoken.drop(trace.count { !it.startsWith("report ") }).filter { it != "stop" }
        val event: String = when (report.event) {
            PlaybackEvent.Started -> "started"
            PlaybackEvent.Ended -> "ended"
            PlaybackEvent.Failed -> "failed"
        }
        trace += "report ${report.output}/${report.index} $event"
    }

    private fun speech(json: String): SpeechItem {
        val parsed: Parsed<SpeechTopicItem> = Wire.parseSpeech(text = json)
        assertIs<Parsed.Item<SpeechTopicItem>>(parsed)
        val item: SpeechTopicItem = parsed.item
        assertIs<SpeechItem>(item)
        return item
    }

    @Test
    fun theItemsPlayInOrderEachPartInItsLanguage() = runTest {
        val player: SpeechPlayer = player(scope = this)
        val mixed = """[{"text": "Open the file ", "language": "en"}, {"text": "zażółć", "language": "pl"},
            {"text": " ", "language": "en"}, {"text": "bonjour", "language": "fr"}]"""
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 0, last = false, text = "One.")))
        player.enqueue(
            item = speech(json = Examples.speech(output = "o1", index = 1, last = true, text = "Mixed", parts = mixed)),
        )
        player.enqueue(
            item = speech(
                json = Examples.speech(output = "o2", index = 0, last = true, text = "Dwa.", language = "pl"),
            ),
        )
        runCurrent()
        // Only the first item started: an item starts after the end of the item before.
        assertEquals(expected = listOf("report o1/0 started"), actual = trace)

        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(
            expected = listOf(
                "report o1/0 started",
                "en:One.",
                "report o1/0 ended",
                "report o1/1 started",
                "en:Open the file ",
                "pl:zażółć",
                // No voice for this language: the language of the sentence.
                "en:bonjour",
                "report o1/1 ended",
                "report o2/0 started",
                "pl:Dwa.",
                "report o2/0 ended",
            ),
            actual = trace,
        )
    }

    @Test
    fun aFailedItemGivesFailedAndTheNextItemPlays() = runTest {
        val player: SpeechPlayer = player(scope = this)
        engine.failing += "Broken."
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 0, last = false, text = "Broken.")))
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 1, last = true, text = "Fine.")))
        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(
            expected = listOf(
                "report o1/0 started",
                "en:Broken.",
                "report o1/0 failed",
                "report o1/1 started",
                "en:Fine.",
                "report o1/1 ended",
            ),
            actual = trace,
        )
        assertEquals(expected = 1, actual = log.warnings.size)
    }

    @Test
    fun aSpeechItemWithASoundPlaysTheSoundOfTheConnect() = runTest {
        val player: SpeechPlayer = player(scope = this)
        val parsed: Parsed<SpeechTopicItem> = Wire.parseSpeech(text = Examples.SOUNDS)
        assertIs<Parsed.Item<SpeechTopicItem>>(parsed)
        val soundsItem: SpeechTopicItem = parsed.item
        assertIs<SoundsItem>(soundsItem)
        player.loadSounds(item = soundsItem)
        assertEquals(expected = mapOf(1 to 4, 2 to 5, 3 to 6), actual = sounds.loaded)

        player.enqueue(item = speech(json = Examples.sound(output = "s1", number = 2)))
        player.enqueue(item = speech(json = Examples.sound(output = "s2", number = 7)))
        advanceTimeBy(delayTime = 3.seconds)
        runCurrent()
        assertEquals(expected = listOf(2), actual = sounds.played)
        assertEquals(
            expected = listOf("report s1/0 started", "report s1/0 ended", "report s2/0 started", "report s2/0 failed"),
            actual = trace,
        )
    }

    @Test
    fun aStopDropsTheItemsThatWait() = runTest {
        val player: SpeechPlayer = player(scope = this)
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 0, last = false, text = "One.")))
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 1, last = true, text = "Two.")))
        advanceTimeBy(delayTime = 50.milliseconds)
        runCurrent()
        player.stop()
        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(expected = listOf("en:One.", "stop"), actual = engine.spoken)
        assertEquals(expected = listOf("report o1/0 started"), actual = trace)
    }

    @Test
    fun itemsThatComeOutOfOrderPlayByOutputAndIndex() = runTest {
        val player: SpeechPlayer = player(scope = this)
        engine.speakTime = 10.milliseconds
        val random = Random(seed = 11)
        val expected: MutableList<String> = mutableListOf()
        // 40 outputs of 5 sentences. The first item of each output comes first; the others in a random order,
        // mixed with the items of the next output.
        val arrival: MutableList<SpeechItem> = mutableListOf()
        var before: List<SpeechItem> = emptyList()
        for (output in 0 until 40) {
            val items: List<SpeechItem> = (0 until 5).map { index ->
                expected += "en:Output $output sentence $index."
                speech(
                    json = Examples.speech(
                        output = "o$output",
                        index = index,
                        last = index == 4,
                        text = "Output $output sentence $index.",
                    ),
                )
            }
            arrival += (before + items.first()).shuffled(random = random).sortedBy { it === items.first() }
            before = items.drop(1)
        }
        arrival += before.shuffled(random = random)
        // The first item of an output comes after the other items of the output before it, as a worst case.
        arrival.forEach { player.enqueue(item = it) }
        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(expected = 200, actual = engine.spoken.size)
        assertEquals(expected = emptyList(), actual = expected.indices.filter { expected[it] != engine.spoken[it] })
        assertEquals(expected = emptyList(), actual = log.warnings)
        assertEquals(expected = 400, actual = trace.count { it.startsWith("report ") })
    }

    @Test
    fun aMissingItemIsSkippedAfterTheOrderWait() = runTest {
        val player: SpeechPlayer = player(scope = this)
        engine.speakTime = 10.milliseconds
        // Item 1 of the first output never comes. A second output waits behind it.
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 0, last = false, text = "Zero.")))
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 2, last = true, text = "Two.")))
        player.enqueue(item = speech(json = Examples.speech(output = "o2", index = 0, last = true, text = "Next.")))
        advanceTimeBy(delayTime = 1900.milliseconds)
        runCurrent()
        assertEquals(expected = listOf("en:Zero."), actual = engine.spoken)
        advanceTimeBy(delayTime = 300.milliseconds)
        runCurrent()
        assertEquals(expected = listOf("en:Zero.", "en:Two.", "en:Next."), actual = engine.spoken)
        assertEquals(expected = 1, actual = log.warnings.size)

        // An item of an ended output, and an item that came before, are dropped.
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 1, last = false, text = "Late.")))
        // An output whose last item never comes ends after the wait, when another output waits.
        player.enqueue(item = speech(json = Examples.speech(output = "o3", index = 0, last = false, text = "Open.")))
        player.enqueue(item = speech(json = Examples.speech(output = "o3", index = 0, last = false, text = "Again.")))
        player.enqueue(item = speech(json = Examples.speech(output = "o4", index = 0, last = true, text = "After.")))
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(expected = "en:Open.", actual = engine.spoken.last())
        advanceTimeBy(delayTime = 1500.milliseconds)
        runCurrent()
        assertEquals(expected = "en:After.", actual = engine.spoken.last())
        assertFalse(actual = "en:Late." in engine.spoken)
        assertFalse(actual = "en:Again." in engine.spoken)
    }

    @Test
    fun anItemThatTheAppCannotPlayGetsTheReportFailedAtItsPlace() = runTest {
        val player: SpeechPlayer = player(scope = this)
        player.enqueueBroken(item = BrokenSpeech(load = 1, output = "o1", index = 1, last = true))
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 0, last = false, text = "Zero.")))
        // An item of a kind that the app does not know is spoken as text.
        player.enqueue(
            item = speech(
                json = Examples.speech(output = "o2", index = 0, last = true, text = "New kind.")
                    .replace("\"reply\"", "\"status\""),
            ),
        )
        advanceTimeBy(delayTime = 1.seconds)
        runCurrent()
        assertEquals(
            expected = listOf(
                "report o1/0 started",
                "en:Zero.",
                "report o1/0 ended",
                "report o1/1 failed",
                "report o2/0 started",
                "en:New kind.",
                "report o2/0 ended",
            ),
            actual = trace,
        )
    }

    @Test
    fun theShutdownEndsTheSpeechEngine() = runTest {
        val player: SpeechPlayer = player(scope = this)
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 0, last = true, text = "One.")))
        runCurrent()
        player.shutdown()
        assertEquals(expected = listOf("en:One.", "stop", "shutdown"), actual = engine.spoken)
    }

    @Test
    fun aSoundItemWaitsForTheSoundsOfTheConnect() = runTest {
        val player: SpeechPlayer = player(scope = this)
        val parsed: Parsed<SpeechTopicItem> = Wire.parseSpeech(text = Examples.SOUNDS)
        assertIs<Parsed.Item<SpeechTopicItem>>(parsed)
        val soundsItem: SpeechTopicItem = parsed.item
        assertIs<SoundsItem>(soundsItem)
        // The first sound item comes before the item `sounds`.
        player.enqueue(item = speech(json = Examples.sound(output = "s1", number = 1)))
        advanceTimeBy(delayTime = 500.milliseconds)
        runCurrent()
        assertEquals(expected = listOf("report s1/0 started"), actual = trace)
        player.loadSounds(item = soundsItem)
        advanceTimeBy(delayTime = 500.milliseconds)
        runCurrent()
        assertEquals(expected = listOf(1), actual = sounds.played)
        assertEquals(expected = listOf("report s1/0 started", "report s1/0 ended"), actual = trace)
        assertEquals(expected = emptyList(), actual = log.warnings)

        // A sound that never comes gives `failed` after the wait.
        player.enqueue(item = speech(json = Examples.sound(output = "s2", number = 9)))
        advanceTimeBy(delayTime = 1900.milliseconds)
        runCurrent()
        assertEquals(expected = "report s2/0 started", actual = trace.last())
        advanceTimeBy(delayTime = 300.milliseconds)
        runCurrent()
        assertEquals(expected = "report s2/0 failed", actual = trace.last())
    }

    @Test
    fun aHoldStopsThePlaybackAndDropsEachItemUntilItsEnd() = runTest {
        val player: SpeechPlayer = player(scope = this)
        engine.speakTime = 1.seconds
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 0, last = false, text = "One.")))
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 1, last = false, text = "Two.")))
        // The item 3 waits for the item 2, which did not come.
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 3, last = true, text = "Four.")))
        advanceTimeBy(delayTime = 500.milliseconds)
        player.hold()
        player.hold()
        advanceTimeBy(delayTime = 5.seconds)
        // The item that played is cut. No item gets a report after the start of the hold.
        assertEquals(expected = listOf("report o1/0 started"), actual = trace)
        assertEquals(expected = listOf("en:One.", "stop"), actual = engine.spoken)

        // An item that comes during the hold is dropped, also a late item of the cut output.
        player.enqueue(item = speech(json = Examples.speech(output = "o1", index = 2, last = false, text = "Three.")))
        player.enqueue(item = speech(json = Examples.speech(output = "o2", index = 0, last = true, text = "Five.")))
        advanceTimeBy(delayTime = 5.seconds)
        assertEquals(expected = listOf("report o1/0 started"), actual = trace)
        assertEquals(expected = listOf("en:One.", "stop"), actual = engine.spoken)

        // After the hold, a new output plays from its start.
        player.resume()
        player.enqueue(item = speech(json = Examples.speech(output = "o3", index = 0, last = true, text = "One.")))
        advanceTimeBy(delayTime = 2.seconds)
        assertEquals(expected = listOf("en:One.", "report o3/0 started", "en:One.", "report o3/0 ended"), actual = trace.drop(n = 1))
    }
}
