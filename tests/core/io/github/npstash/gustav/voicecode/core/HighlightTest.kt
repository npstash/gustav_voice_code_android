package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.model.SpokenWord
import io.github.npstash.gustav.voicecode.core.view.HighlightLayout
import io.github.npstash.gustav.voicecode.core.view.highlightLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HighlightTest {
    private fun word(textStart: Int, textEnd: Int, startMs: Int, endMs: Int): SpokenWord =
        SpokenWord(start = textStart, end = textEnd, textStart = textStart, textEnd = textEnd, startMs = startMs, endMs = endMs)

    private fun all(text: String): IntArray = IntArray(size = text.length) { it }

    private fun peak(layout: HighlightLayout, elapsedMs: Int, reach: Int = 3): Double {
        val peak: Double? = layout.peak(elapsedMs = elapsedMs.toDouble(), reach = reach)
        assertNotNull(peak, "no peak at $elapsedMs ms")
        return peak
    }

    @Test
    fun thePeakMovesThroughTheLettersOfAWordAndCrossesTheSpaceInThePause() {
        val text = "Hello world"
        val layout = HighlightLayout(
            text = text,
            shown = all(text = text),
            words = listOf(word(textStart = 0, textEnd = 5, startMs = 0, endMs = 500), word(textStart = 6, textEnd = 11, startMs = 600, endMs = 1100)),
        )
        assertEquals(expected = 11, actual = layout.count)
        assertEquals(expected = 0.0, actual = peak(layout = layout, elapsedMs = 0))
        assertEquals(expected = 2.5, actual = peak(layout = layout, elapsedMs = 250))
        assertEquals(expected = 5.0, actual = peak(layout = layout, elapsedMs = 500))
        // The pause: the peak crosses the space between the words.
        assertEquals(expected = 5.5, actual = peak(layout = layout, elapsedMs = 550))
        assertEquals(expected = 6.0, actual = peak(layout = layout, elapsedMs = 600))
        assertEquals(expected = 8.5, actual = peak(layout = layout, elapsedMs = 850))
        assertEquals(expected = 11.0, actual = peak(layout = layout, elapsedMs = 1100))
    }

    @Test
    fun afterTheLastWordThePeakKeepsThePaceOfTheLastWordUntilTheGradientLeftTheText() {
        val text = "Hello world"
        val layout = HighlightLayout(
            text = text,
            shown = all(text = text),
            words = listOf(word(textStart = 0, textEnd = 5, startMs = 0, endMs = 500), word(textStart = 6, textEnd = 11, startMs = 600, endMs = 1100)),
        )
        // The last word has 5 letters in 500 ms: 1 character in 100 ms.
        assertEquals(expected = 12.0, actual = peak(layout = layout, elapsedMs = 1200))
        assertEquals(expected = 13.99, actual = peak(layout = layout, elapsedMs = 1399), absoluteTolerance = 1e-9)
        // The gradient with 3 characters on each side left the 11 characters.
        assertNull(layout.peak(elapsedMs = 1400.0, reach = 3))
        // A wider gradient needs more time.
        assertNotNull(layout.peak(elapsedMs = 1400.0, reach = 8))
        assertNull(layout.peak(elapsedMs = 1900.0, reach = 8))
    }

    @Test
    fun beforeTheFirstWordThePeakWaitsAtItsStart() {
        val text = "Yes"
        val layout = HighlightLayout(text = text, shown = all(text = text), words = listOf(word(textStart = 0, textEnd = 3, startMs = 200, endMs = 500)))
        assertEquals(expected = 0.0, actual = peak(layout = layout, elapsedMs = 0))
        assertEquals(expected = 0.0, actual = peak(layout = layout, elapsedMs = 199))
        assertEquals(expected = 1.5, actual = peak(layout = layout, elapsedMs = 350))
    }

    @Test
    fun theGradientIsASmoothBellWithTheSameReachOnEachSide() {
        val reach = 8
        // The character with its middle on the peak is the brightest.
        assertEquals(expected = 1f, actual = highlightLevel(place = 4, peak = 4.5, reach = reach))
        assertEquals(
            expected = highlightLevel(place = 2, peak = 4.5, reach = reach),
            actual = highlightLevel(place = 6, peak = 4.5, reach = reach),
        )
        assertEquals(expected = 0.5f, actual = highlightLevel(place = 8, peak = 4.5, reach = reach), absoluteTolerance = 1e-6f)
        // The level falls with the distance, and is 0 at the reach and beyond.
        val levels: List<Float> = (4..13).map { highlightLevel(place = it, peak = 4.5, reach = reach) }
        assertTrue(actual = levels.zipWithNext().all { (near, far) -> far <= near })
        assertTrue(actual = highlightLevel(place = 11, peak = 4.5, reach = reach) in 0.01f..0.05f)
        assertEquals(expected = 0f, actual = highlightLevel(place = 12, peak = 4.5, reach = reach))
        assertEquals(expected = 0f, actual = highlightLevel(place = -4, peak = 4.5, reach = reach))
        // At the start of the text the gradient is cut: the first character has the level of its place.
        assertEquals(
            expected = highlightLevel(place = 5, peak = 7.0, reach = reach),
            actual = highlightLevel(place = 0, peak = 2.0, reach = reach),
        )
    }

    @Test
    fun aGapWithLettersBetweenTwoWordsIsNotSpokenAndHasNoPlace() {
        val text = "Hello (see note) world"
        val layout = HighlightLayout(
            text = text,
            shown = all(text = text),
            words = listOf(word(textStart = 0, textEnd = 5, startMs = 0, endMs = 500), word(textStart = 17, textEnd = 22, startMs = 600, endMs = 1100)),
        )
        assertEquals(expected = 10, actual = layout.count)
        assertEquals(expected = -1, actual = layout.placeAt(position = text.indexOf('(')))
        assertEquals(expected = -1, actual = layout.placeAt(position = 5))
        assertEquals(expected = 5, actual = layout.placeAt(position = 17))
        // The highlight goes on after the gap: the peak is at the end of the first word during the pause.
        assertEquals(expected = 5.0, actual = peak(layout = layout, elapsedMs = 550))
        assertEquals(expected = 7.5, actual = peak(layout = layout, elapsedMs = 850))
    }

    @Test
    fun spacesAndPunctuationBetweenTwoWordsCountAndAPartWithLettersBeforeTheFirstWordDoesNot() {
        val text = "Title: Hello, world."
        val layout = HighlightLayout(
            text = text,
            shown = all(text = text),
            words = listOf(word(textStart = 7, textEnd = 12, startMs = 0, endMs = 500), word(textStart = 14, textEnd = 19, startMs = 600, endMs = 1100)),
        )
        // "Title: " has letters and no word. ", " and the last "." count.
        assertEquals(expected = -1, actual = layout.placeAt(position = 0))
        assertEquals(expected = 0, actual = layout.placeAt(position = 7))
        assertEquals(expected = 5, actual = layout.placeAt(position = 12))
        assertEquals(expected = 12, actual = layout.placeAt(position = 19))
        assertEquals(expected = 13, actual = layout.count)
    }

    @Test
    fun theMarksOfMarkdownThatTheViewDoesNotShowHaveNoPlace() {
        val text = "**Bold** text"
        // The view shows "Bold text": the marks ** are not shown.
        val shown: IntArray = intArrayOf(2, 3, 4, 5, 8, 9, 10, 11, 12)
        val layout = HighlightLayout(
            text = text,
            shown = shown,
            words = listOf(word(textStart = 2, textEnd = 6, startMs = 0, endMs = 400), word(textStart = 9, textEnd = 13, startMs = 400, endMs = 800)),
        )
        assertEquals(expected = 9, actual = layout.count)
        assertEquals(expected = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8), actual = layout.places.toList())
        assertEquals(expected = -1, actual = layout.placeAt(position = 0))
        assertEquals(expected = 4, actual = layout.placeAt(position = 8))
    }

    @Test
    fun theWordsOfAReplacementCrossTheWholeReplacedTextOneTime() {
        val text = "See:\n\ncode block here"
        val code: Int = text.indexOf("code")
        // "code omitted": both words have the place of the whole code.
        val layout = HighlightLayout(
            text = text,
            shown = all(text = text),
            words = listOf(
                word(textStart = 0, textEnd = 3, startMs = 0, endMs = 200),
                word(textStart = code, textEnd = text.length, startMs = 300, endMs = 500),
                word(textStart = code, textEnd = text.length, startMs = 500, endMs = 900),
            ),
        )
        val first: Int = layout.placeAt(position = code)
        val end: Int = layout.count
        // The peak moves through the code from the start of the first word to the end of the second one, with no jump.
        assertEquals(expected = first.toDouble(), actual = peak(layout = layout, elapsedMs = 300))
        assertEquals(expected = first + (end - first) * 0.5, actual = peak(layout = layout, elapsedMs = 600))
        assertTrue(actual = peak(layout = layout, elapsedMs = 499) < peak(layout = layout, elapsedMs = 501))
        assertEquals(expected = end.toDouble(), actual = peak(layout = layout, elapsedMs = 900))
    }

    @Test
    fun thePlacesOfTheWordsCountCodePoints() {
        // The emoji has one code point and two UTF-16 units.
        val text = "😀 hi"
        val shown: IntArray = intArrayOf(0, 2, 3, 4)
        val layout = HighlightLayout(text = text, shown = shown, words = listOf(word(textStart = 2, textEnd = 4, startMs = 0, endMs = 200)))
        assertEquals(expected = 2, actual = layout.placeAt(position = 3))
        assertEquals(expected = 2.0, actual = peak(layout = layout, elapsedMs = 0))
        assertEquals(expected = 4.0, actual = peak(layout = layout, elapsedMs = 200))
    }

    @Test
    fun withoutWordsThereIsNoPeak() {
        val layout = HighlightLayout(text = "Text", shown = all(text = "Text"), words = emptyList())
        assertNull(layout.peak(elapsedMs = 0.0, reach = 8))
    }

    @Test
    fun aLastWordWithoutTimeTakesThePaceOfAllWords() {
        val text = "ab cd"
        val layout = HighlightLayout(
            text = text,
            shown = all(text = text),
            words = listOf(word(textStart = 0, textEnd = 2, startMs = 0, endMs = 200), word(textStart = 3, textEnd = 5, startMs = 300, endMs = 300)),
        )
        // 4 letters in 200 ms of the words: 1 character in 50 ms.
        assertEquals(expected = 6.0, actual = peak(layout = layout, elapsedMs = 350))
    }
}
