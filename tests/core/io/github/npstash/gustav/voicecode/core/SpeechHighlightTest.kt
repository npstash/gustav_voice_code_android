package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.view.ConversationAction
import io.github.npstash.gustav.voicecode.core.view.SpeechHighlight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class SpeechHighlightTest {
    private fun TestScope.connected(): TestApp {
        val app = TestApp(scope = this)
        app.core.conversation.onAction(ConversationAction.Connect)
        runCurrent()
        assertEquals(expected = ConnectionState.Connected, actual = app.core.conversation.state.value.connection)
        return app
    }

    private fun TestApp.speech(): SpeechHighlight? = core.conversation.state.value.speech

    private fun TestScope.sound(app: TestApp, at: Duration) {
        app.soundMeter.starts.tryEmit(at)
        runCurrent()
    }

    private val sentence2: List<String> = listOf(
        Examples.word(start = 9, end = 13, startMs = 700, endMs = 900),
        Examples.word(start = 14, end = 18, startMs = 900, endMs = 1200),
    )

    @Test
    fun theFirstSoundAfterTheFirstWordsStartsTheTimeOneTime() = runTest {
        val app: TestApp = connected()
        app.link.content(json = Examples.entry(seq = 1, text = "The text. Two more", id = 5))
        app.link.content(json = Examples.state(seq = 2, state = "Speaking"))
        runCurrent()
        assertNull(app.speech())
        advanceTimeBy(5_000)
        // A sound more than SOUND_EARLY_MAX before the words is the sound of something else.
        sound(app = app, at = app.clock.elapsed() - 1_100.milliseconds)
        app.link.content(json = Examples.speechTiming(seq = 3, entry = 5))
        runCurrent()
        val came: Duration = app.clock.elapsed()
        assertEquals(expected = 5L, actual = app.speech()?.entryId)
        assertNull(app.speech()?.startedAt)

        advanceTimeBy(120)
        sound(app = app, at = came + 120.milliseconds)
        assertEquals(expected = came + 120.milliseconds, actual = app.speech()?.startedAt)
        // A later sound, e.g. of the next sentence, does not start the time again.
        advanceTimeBy(800)
        sound(app = app, at = came + 920.milliseconds)
        assertEquals(expected = came + 120.milliseconds, actual = app.speech()?.startedAt)

        // The words of the next sentence come late: they join the speech and keep its first sound.
        app.link.content(json = Examples.speechTiming(seq = 4, entry = 5, words = sentence2))
        runCurrent()
        val speech: SpeechHighlight? = app.speech()
        assertNotNull(speech)
        assertEquals(expected = listOf(0, 180, 700, 900), actual = speech.words.map { it.startMs })
        assertEquals(expected = came + 120.milliseconds, actual = speech.startedAt)
    }

    @Test
    fun aSoundUpTo1sBeforeTheFirstWordsStartsTheTime() = runTest {
        val app: TestApp = connected()
        app.link.content(json = Examples.entry(seq = 1, id = 5))
        runCurrent()
        advanceTimeBy(5_000)
        val sound: Duration = app.clock.elapsed()
        sound(app = app, at = sound)
        advanceTimeBy(900)
        app.link.content(json = Examples.speechTiming(seq = 2, entry = 5))
        runCurrent()
        assertEquals(expected = sound, actual = app.speech()?.startedAt)
    }

    @Test
    fun aSoundMoreThan1sBeforeTheFirstWordsDoesNotCountAndTheNextStartAfterThemDoes() = runTest {
        val app: TestApp = connected()
        app.link.content(json = Examples.entry(seq = 1, id = 5))
        runCurrent()
        advanceTimeBy(5_000)
        sound(app = app, at = app.clock.elapsed())
        advanceTimeBy(1_100)
        app.link.content(json = Examples.speechTiming(seq = 2, entry = 5))
        runCurrent()
        assertNull(app.speech()?.startedAt)
        advanceTimeBy(50)
        val next: Duration = app.clock.elapsed()
        sound(app = app, at = next)
        assertEquals(expected = next, actual = app.speech()?.startedAt)
    }

    @Test
    fun theNewestSoundBeforeTheWordsIsTheStartAndASoundOfAnotherSpeechDoesNotCount() = runTest {
        val app: TestApp = connected()
        app.link.content(json = Examples.entry(seq = 1, id = 5))
        app.link.content(json = Examples.speechTiming(seq = 2, entry = 5))
        app.link.content(json = Examples.state(seq = 3, state = "Speaking"))
        runCurrent()
        sound(app = app, at = app.clock.elapsed())
        assertNotNull(app.speech()?.startedAt)
        // The speech of entry 5 plays: its sound starts are no starts of the next speech.
        advanceTimeBy(5_000)
        sound(app = app, at = app.clock.elapsed())
        advanceTimeBy(500)
        app.link.content(json = Examples.entry(seq = 4, id = 6))
        app.link.content(json = Examples.speechTiming(seq = 5, entry = 6, words = sentence2))
        runCurrent()
        assertEquals(expected = 6L, actual = app.speech()?.entryId)
        assertNull(app.speech()?.startedAt)
        // Without a speech that plays, the newest start in the window before the words counts.
        app.link.content(json = Examples.state(seq = 6, state = "Working"))
        runCurrent()
        advanceTimeBy(5_000)
        sound(app = app, at = app.clock.elapsed())
        advanceTimeBy(300)
        val newest: Duration = app.clock.elapsed()
        sound(app = app, at = newest)
        advanceTimeBy(400)
        app.link.content(json = Examples.speechTiming(seq = 7, entry = 6))
        runCurrent()
        assertEquals(expected = newest, actual = app.speech()?.startedAt)
    }

    @Test
    fun aSpeechWithoutItsSoundEndsWithThePhaseSpeakingAndWithAnotherEntry() = runTest {
        val app: TestApp = connected()
        app.link.content(json = Examples.entry(seq = 1, id = 5))
        app.link.content(json = Examples.state(seq = 2, state = "Speaking"))
        app.link.content(json = Examples.speechTiming(seq = 3, entry = 5))
        runCurrent()
        assertNotNull(app.speech())
        app.link.content(json = Examples.state(seq = 4, state = "Listening"))
        runCurrent()
        assertNull(app.speech())
        // A later sound does not wake it.
        advanceTimeBy(5_000)
        sound(app = app, at = app.clock.elapsed())
        assertNull(app.speech())

        advanceTimeBy(2_000)
        app.link.content(json = Examples.speechTiming(seq = 5, entry = 5))
        runCurrent()
        assertNotNull(app.speech())
        app.link.content(json = Examples.entry(seq = 6, kind = "spoken", id = 7))
        runCurrent()
        assertNull(app.speech())
        // An entry with the same ID keeps it.
        app.link.content(json = Examples.speechTiming(seq = 7, entry = 7))
        app.link.content(json = Examples.entry(seq = 8, id = 7))
        runCurrent()
        assertEquals(expected = 7L, actual = app.speech()?.entryId)
    }

    @Test
    fun aReplayOfAnEntryWithOneWordStartsANewSpeech() = runTest {
        val app: TestApp = connected()
        val one: List<String> = listOf(Examples.word(start = 0, end = 3, startMs = 0, endMs = 180))
        app.link.content(json = Examples.entry(seq = 1, text = "Yes", id = 5))
        app.link.content(json = Examples.speechTiming(seq = 2, entry = 5, words = one))
        runCurrent()
        sound(app = app, at = app.clock.elapsed())
        assertNotNull(app.speech()?.startedAt)
        advanceTimeBy(5_000)
        app.link.content(json = Examples.speechTiming(seq = 3, entry = 5, words = one))
        runCurrent()
        assertNull(app.speech()?.startedAt)
        assertEquals(expected = 1, actual = app.speech()?.words?.size)
    }

    @Test
    fun theEndOfThePhaseSpeakingEndsTheHighlightAtOnce() = runTest {
        val app: TestApp = connected()
        app.link.content(json = Examples.entry(seq = 1, id = 5))
        app.link.content(json = Examples.speechTiming(seq = 2, entry = 5))
        runCurrent()
        // The words of a speech that did not start stay while the phase is not Speaking.
        app.link.content(json = Examples.state(seq = 3, state = "Working"))
        runCurrent()
        assertNotNull(app.speech())
        app.link.content(json = Examples.state(seq = 4, state = "Speaking"))
        runCurrent()
        sound(app = app, at = app.clock.elapsed())
        assertNotNull(app.speech()?.startedAt)
        app.link.content(json = Examples.state(seq = 5, state = "Speaking"))
        runCurrent()
        assertNotNull(app.speech())
        app.link.content(json = Examples.state(seq = 6, state = "Listening"))
        runCurrent()
        assertNull(app.speech())
    }

    @Test
    fun aReplayOfTheSameEntryStartsANewSpeech() = runTest {
        val app: TestApp = connected()
        app.link.content(json = Examples.entry(seq = 1, id = 5))
        app.link.content(json = Examples.speechTiming(seq = 2, entry = 5))
        runCurrent()
        sound(app = app, at = app.clock.elapsed())
        assertNotNull(app.speech()?.startedAt)
        advanceTimeBy(5_000)
        // The words of the replay start again at 0 ms: a new speech that waits for its first sound.
        app.link.content(json = Examples.speechTiming(seq = 3, entry = 5))
        runCurrent()
        assertEquals(expected = 5L, actual = app.speech()?.entryId)
        assertNull(app.speech()?.startedAt)
        assertEquals(expected = 2, actual = app.speech()?.words?.size)

        // The words of another entry start the speech of that entry.
        app.link.content(json = Examples.entry(seq = 4, id = 6))
        app.link.content(json = Examples.speechTiming(seq = 5, entry = 6, words = sentence2))
        runCurrent()
        assertEquals(expected = 6L, actual = app.speech()?.entryId)
    }

    @Test
    fun aNewConnectionRemovesTheSpeech() = runTest {
        val app: TestApp = connected()
        app.link.content(json = Examples.entry(seq = 1, id = 5))
        app.link.content(json = Examples.speechTiming(seq = 2, entry = 5))
        runCurrent()
        assertNotNull(app.speech())
        app.core.conversation.onAction(ConversationAction.Disconnect)
        runCurrent()
        assertNull(app.speech())
    }
}
