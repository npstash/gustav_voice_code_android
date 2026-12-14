package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.model.Parsed
import io.github.npstash.gustaw.voicecode.core.model.PlaybackEvent
import io.github.npstash.gustaw.voicecode.core.model.PlaybackReport
import io.github.npstash.gustaw.voicecode.core.model.SoundsItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechTopicItem
import io.github.npstash.gustaw.voicecode.core.model.Wire
import io.github.npstash.gustaw.voicecode.core.speech.SpeechPlayer
import kotlin.test.Test
import kotlin.test.assertEquals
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
        val player = SpeechPlayer(engine = engine, sounds = sounds, scope = scope.backgroundScope, log = log)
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
        advanceTimeBy(delayTime = 1.seconds)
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
}
