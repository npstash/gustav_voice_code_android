package io.github.npstash.gustav.voicecode.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.Test
import kotlin.test.assertEquals

/** The changes of the text and of the cursor that the keys of a hardware keyboard make in the command field. */
class CommandInputTest {
    private fun value(text: String, start: Int, end: Int = start): TextFieldValue = TextFieldValue(text = text, selection = TextRange(start = start, end = end))

    @Test
    fun insertReplacesTheSelectionAndPutsTheCursorAfterTheText() {
        assertEquals(expected = value(text = "aXd", start = 2), actual = insert(value = value(text = "abcd", start = 1, end = 3), text = "X"))
        assertEquals(expected = value(text = "ab\n", start = 3), actual = insert(value = value(text = "ab", start = 2), text = "\n"))
    }

    @Test
    fun backspaceRemovesTheSelectionOrTheCharacterBeforeTheCursor() {
        assertEquals(expected = value(text = "ac", start = 1), actual = backspace(value = value(text = "abc", start = 2)))
        assertEquals(expected = value(text = "ad", start = 1), actual = backspace(value = value(text = "abcd", start = 3, end = 1)))
        assertEquals(expected = value(text = "abc", start = 0), actual = backspace(value = value(text = "abc", start = 0)))
        // An emoji is two UTF-16 units: one key removes both.
        assertEquals(expected = value(text = "a", start = 1), actual = backspace(value = value(text = "a😀", start = 3)))
    }

    @Test
    fun leftAndRightMoveTheCursorOrCollapseTheSelection() {
        assertEquals(expected = TextRange(index = 1), actual = moveSideways(value = value(text = "abc", start = 2), forward = false, extend = false, word = false).selection)
        assertEquals(expected = TextRange(index = 3), actual = moveSideways(value = value(text = "abc", start = 3), forward = true, extend = false, word = false).selection)
        assertEquals(expected = TextRange(index = 1), actual = moveSideways(value = value(text = "abc", start = 3, end = 1), forward = false, extend = false, word = false).selection)
        assertEquals(expected = TextRange(index = 3), actual = moveSideways(value = value(text = "abc", start = 1, end = 3), forward = true, extend = false, word = false).selection)
    }

    @Test
    fun shiftExtendsTheSelectionAndCtrlMovesByWords() {
        assertEquals(expected = TextRange(start = 2, end = 1), actual = moveSideways(value = value(text = "abc", start = 2), forward = false, extend = true, word = false).selection)
        assertEquals(expected = TextRange(index = 7), actual = moveSideways(value = value(text = "run the tests", start = 3), forward = true, extend = false, word = true).selection)
        assertEquals(expected = TextRange(index = 4), actual = moveSideways(value = value(text = "run the tests", start = 7), forward = false, extend = false, word = true).selection)
    }

    @Test
    fun withoutLinesUpGoesToTheStartAndDownToTheEnd() {
        assertEquals(expected = TextRange(index = 0), actual = moveUpDown(value = value(text = "abc", start = 2), layout = null, down = false, extend = false).selection)
        assertEquals(expected = TextRange(start = 2, end = 3), actual = moveUpDown(value = value(text = "abc", start = 2), layout = null, down = true, extend = true).selection)
    }
}
