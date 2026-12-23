package io.github.npstash.gustav.voicecode.ui

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * The command field of the view Conversation: its text, its focus, and the keys of a hardware keyboard.
 * The keys of the keyboard on the screen keep the behaviour of the text field.
 */
@Stable
internal class CommandInput(private val state: MutableState<TextFieldValue>) {
    var value: TextFieldValue
        get() = state.value
        set(value) {
            state.value = value
        }

    /** The focus of the command field. */
    val field: FocusRequester = FocusRequester()

    /** The focus of the view: it gets the keys while the command field has no focus. */
    val screen: FocusRequester = FocusRequester()

    var fieldFocused: Boolean by mutableStateOf(false)

    /** The lines of the text in the field, for the keys up and down. */
    var layout: TextLayoutResult? = null

    /** Sends the text and empties the field. Without a connection, or with no text, the text stays. */
    fun send(canSend: Boolean, onSend: (String) -> Unit) {
        if (canSend && value.text.isNotBlank()) {
            onSend(value.text)
            value = TextFieldValue()
        }
    }

    /**
     * Handles a key of a hardware keyboard in the view. A key that types text moves the focus into the field, and
     * the field gets the key. In the field, Enter sends, Shift+Enter starts a new line, the arrows move the cursor in
     * the text, and Tab and Esc move the focus out of the field. Returns true for a key that it used.
     */
    fun onKey(event: KeyEvent, canSend: Boolean, onSend: (String) -> Unit, focusManager: FocusManager): Boolean {
        if (event.type != KeyEventType.KeyDown || fromScreenKeyboard(event = event)) {
            return false
        }
        val inField: Boolean = fieldFocused
        val key: Key = event.key
        if (key == Key.Enter || key == Key.NumPadEnter) {
            if (!inField) {
                field.requestFocus()
            }
            if (event.isShiftPressed) {
                value = insert(value = value, text = "\n")
            } else {
                send(canSend = canSend, onSend = onSend)
            }
            return true
        }
        if (!inField) {
            val typed: String? = typedText(event = event)
            return when {
                typed != null -> {
                    field.requestFocus()
                    value = insert(value = value, text = typed)
                    true
                }
                key == Key.Backspace -> {
                    field.requestFocus()
                    value = backspace(value = value)
                    true
                }
                else -> false
            }
        }
        return when (key) {
            Key.DirectionLeft, Key.DirectionRight -> {
                value = moveSideways(value = value, forward = key == Key.DirectionRight, extend = event.isShiftPressed, word = event.isCtrlPressed)
                true
            }
            Key.DirectionUp, Key.DirectionDown -> {
                value = moveUpDown(value = value, layout = layout, down = key == Key.DirectionDown, extend = event.isShiftPressed)
                true
            }
            Key.Tab -> focusManager.moveFocus(focusDirection = if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
            Key.Escape -> {
                screen.requestFocus()
                true
            }
            else -> false
        }
    }
}

@Composable
internal fun rememberCommandInput(): CommandInput {
    val state: MutableState<TextFieldValue> = rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    return remember(state) { CommandInput(state = state) }
}

private fun fromScreenKeyboard(event: KeyEvent): Boolean = (event.nativeKeyEvent.flags and AndroidKeyEvent.FLAG_SOFT_KEYBOARD) != 0

/** The text of a key that types a character; null for another key, also for a shortcut with Ctrl, Alt or Meta. */
private fun typedText(event: KeyEvent): String? {
    if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) {
        return null
    }
    val codePoint: Int = event.utf16CodePoint
    // Below the space are the control characters; a negative value is an accent that waits for its letter.
    if (codePoint < ' '.code || codePoint == 0x7F) {
        return null
    }
    return String(Character.toChars(codePoint))
}

/** The text with [text] in place of the selection, and the cursor after it. */
internal fun insert(value: TextFieldValue, text: String): TextFieldValue {
    val start: Int = value.selection.min
    val result: String = value.text.replaceRange(startIndex = start, endIndex = value.selection.max, replacement = text)
    return TextFieldValue(text = result, selection = TextRange(index = start + text.length))
}

/** The text without the selection, or without the character before the cursor. */
internal fun backspace(value: TextFieldValue): TextFieldValue {
    if (!value.selection.collapsed) {
        return insert(value = value, text = "")
    }
    val end: Int = value.selection.end
    if (end == 0) {
        return value
    }
    val start: Int = value.text.offsetByCodePoints(end, -1)
    return TextFieldValue(text = value.text.removeRange(startIndex = start, endIndex = end), selection = TextRange(index = start))
}

/** Moves the cursor one character or one word to the left or to the right. With [extend], the selection grows or shrinks. */
internal fun moveSideways(value: TextFieldValue, forward: Boolean, extend: Boolean, word: Boolean): TextFieldValue {
    val text: String = value.text
    val selection: TextRange = value.selection
    if (!extend && !word && !selection.collapsed) {
        return value.copy(selection = TextRange(index = if (forward) selection.max else selection.min))
    }
    val from: Int = selection.end
    val target: Int = when {
        word -> wordBoundary(text = text, from = from, forward = forward)
        forward -> if (from < text.length) text.offsetByCodePoints(from, 1) else from
        else -> if (from > 0) text.offsetByCodePoints(from, -1) else from
    }
    return select(value = value, target = target, extend = extend)
}

/**
 * Moves the cursor one line up or down, at the same horizontal position. In the first line the key up moves it to the
 * start of the text, and in the last line the key down moves it to the end.
 */
internal fun moveUpDown(value: TextFieldValue, layout: TextLayoutResult?, down: Boolean, extend: Boolean): TextFieldValue {
    val text: String = value.text
    val from: Int = value.selection.end
    val lines: TextLayoutResult? = layout?.takeIf { it.layoutInput.text.text == text }
    val target: Int = if (lines == null) {
        if (down) text.length else 0
    } else {
        val line: Int = lines.getLineForOffset(offset = from)
        when {
            !down && line == 0 -> 0
            down && line >= lines.lineCount - 1 -> text.length
            else -> {
                val next: Int = if (down) line + 1 else line - 1
                val x: Float = lines.getHorizontalPosition(offset = from, usePrimaryDirection = true)
                val y: Float = (lines.getLineTop(lineIndex = next) + lines.getLineBottom(lineIndex = next)) / 2
                lines.getOffsetForPosition(position = Offset(x = x, y = y))
            }
        }
    }
    return select(value = value, target = target, extend = extend)
}

private fun select(value: TextFieldValue, target: Int, extend: Boolean): TextFieldValue =
    value.copy(selection = if (extend) TextRange(start = value.selection.start, end = target) else TextRange(index = target))

/** The start of the word before [from], or the end of the word after it. */
private fun wordBoundary(text: String, from: Int, forward: Boolean): Int {
    var index: Int = from
    if (forward) {
        while (index < text.length && !text[index].isLetterOrDigit()) index++
        while (index < text.length && text[index].isLetterOrDigit()) index++
    } else {
        while (index > 0 && !text[index - 1].isLetterOrDigit()) index--
        while (index > 0 && text[index - 1].isLetterOrDigit()) index--
    }
    return index
}
