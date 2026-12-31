package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.model.SpokenWord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.time.Duration

/** The speech of one entry, for the highlight of its words in the view. */
data class SpeechHighlight(
    val entryId: Long,
    /** The words of the speech that came until now, in the order of their times. */
    val words: List<SpokenWord>,
    /** The time of the first sound of the speech, in the time of the clock of the app. Null until the sound starts. */
    val startedAt: Duration?,
)

/**
 * The places of the highlight in the shown characters of an entry.
 *
 * `shown` has the position in `text` of each character that the view shows, in the order of the text. The view
 * counts each spoken character, and each space or punctuation mark between two spoken words. It does not count a
 * part between two words, or before the first or after the last word, that has a letter or a digit and no word:
 * the service did not speak it. The peak of the highlight moves through the counted characters.
 */
class HighlightLayout(private val text: String, shown: IntArray, words: List<SpokenWord>) {
    /** The parts of the text that the speech says, in the order of their times. */
    private class Part(val from: Int, val to: Int, val startMs: Int, val endMs: Int) {
        var first: Int = 0
        var end: Int = 0
    }

    /** The UTF-16 index of each code point of the text, and the length of the text at the end. */
    private val offsets: IntArray = codePointOffsets(text = text)

    private val parts: List<Part> = merge(words = words.sortedBy { it.startMs }.map { word -> part(word = word) })

    /** The gap of each position of the text, and of the end of the text: IN_PART, or the number of the gap. */
    private val gaps: IntArray = gapsOf()

    /** The place of each shown character: its index in the counted characters, or -1 if the view does not count it. */
    val places: IntArray = IntArray(size = shown.size) { -1 }

    /** The number of counted characters. */
    val count: Int

    private val placeAtPosition: IntArray = IntArray(size = text.length) { -1 }

    init {
        val unspoken: BooleanArray = unspokenGaps(shown = shown)
        // The number of counted characters before each position of the text.
        val countedBefore = IntArray(size = text.length + 2)
        var next = 0
        for (index in shown.indices) {
            val gap: Int = gapOf(position = shown[index])
            if (gap == IN_PART || (gap >= 0 && !unspoken[gap])) {
                places[index] = next
                if (shown[index] in placeAtPosition.indices) {
                    placeAtPosition[shown[index]] = next
                }
                countedBefore[shown[index].coerceIn(0, text.length) + 1] += 1
                next += 1
            }
        }
        count = next
        for (position in 1 until countedBefore.size) {
            countedBefore[position] += countedBefore[position - 1]
        }
        for (part in parts) {
            part.first = countedBefore[part.from]
            part.end = maxOf(part.first, countedBefore[part.to])
        }
    }

    /** The place of the shown character at this position of the text, or -1. */
    fun placeAt(position: Int): Int = if (position in placeAtPosition.indices) placeAtPosition[position] else -1

    /**
     * The place of the peak at this time after the first sound, in characters from the start of the first counted
     * character. Null when the highlight ended: the gradient with `reach` characters on each side left the text.
     */
    fun peak(elapsedMs: Double, reach: Int): Double? {
        val first: Part = parts.firstOrNull() ?: return null
        if (elapsedMs < first.startMs) {
            return first.first.toDouble()
        }
        var before: Part? = null
        for (part in parts) {
            if (elapsedMs < part.endMs) {
                val peak: Double = if (elapsedMs >= part.startMs) {
                    part.first + (part.end - part.first) * fraction(time = elapsedMs, start = part.startMs, end = part.endMs)
                } else {
                    // The pause before the word: the peak crosses the characters between the two words.
                    val last: Part = before ?: part
                    last.end + (part.first - last.end) * fraction(time = elapsedMs, start = last.endMs, end = part.startMs)
                }
                return peak.takeIf { it - reach < count }
            }
            before = part
        }
        val last: Part = parts.last()
        val pace: Double = pace(last = last) ?: return null
        // After the last word, the peak keeps the pace of the last word through characters that are not there.
        val peak: Double = last.end + (elapsedMs - last.endMs) * pace
        return peak.takeIf { it - reach < count }
    }

    /** The characters for each millisecond of the last word; else of all words. */
    private fun pace(last: Part): Double? {
        val own: Int = last.endMs - last.startMs
        if (own > 0 && last.end > last.first) {
            return (last.end - last.first).toDouble() / own
        }
        val letters: Int = parts.sumOf { it.end - it.first }
        val time: Int = parts.sumOf { maxOf(0, it.endMs - it.startMs) }
        return if (letters > 0 && time > 0) letters.toDouble() / time else null
    }

    private fun part(word: SpokenWord): Part {
        val last: Int = offsets.size - 1
        val from: Int = offsets[word.textStart.coerceIn(0, last)]
        val to: Int = offsets[word.textEnd.coerceIn(0, last)]
        return Part(from = from, to = maxOf(from, to), startMs = word.startMs, endMs = maxOf(word.startMs, word.endMs))
    }

    /** The words of one replacement have the same text: they are one part, which the peak crosses one time. */
    private fun merge(words: List<Part>): List<Part> {
        val merged: MutableList<Part> = mutableListOf()
        for (word in words) {
            val last: Part? = merged.lastOrNull()
            val same: Boolean = last != null && (
                (word.from == last.from && word.to == last.to) || (word.from < last.to && word.to > last.from)
            )
            if (last != null && same) {
                merged[merged.size - 1] = Part(
                    from = minOf(last.from, word.from),
                    to = maxOf(last.to, word.to),
                    startMs = last.startMs,
                    endMs = maxOf(last.endMs, word.endMs),
                )
            } else {
                merged += word
            }
        }
        return merged
    }

    /**
     * The gap of each position in one sweep: IN_PART for a position of a part; else the number of parts that end at or
     * before it. That is 0 before the first part, k between the parts k-1 and k, and the number of parts after the last.
     */
    private fun gapsOf(): IntArray {
        val covers = IntArray(size = text.length + 2)
        val ends = IntArray(size = text.length + 2)
        for (part in parts) {
            covers[part.from] += 1
            covers[part.to] -= 1
            ends[part.to] += 1
        }
        val result = IntArray(size = text.length + 1)
        var cover = 0
        var ended = 0
        for (position in 0..text.length) {
            cover += covers[position]
            ended += ends[position]
            result[position] = if (cover > 0) IN_PART else ended
        }
        return result
    }

    /** The gap of a position: IN_PART, the number of the gap, or NO_GAP without parts or outside the text. */
    private fun gapOf(position: Int): Int = if (parts.isEmpty() || position !in gaps.indices) NO_GAP else gaps[position]

    /** A gap with a shown letter or digit is text that the service did not speak. */
    private fun unspokenGaps(shown: IntArray): BooleanArray {
        val unspoken = BooleanArray(size = parts.size + 1)
        for (position in shown) {
            val gap: Int = gapOf(position = position)
            if (gap >= 0 && position in text.indices && Character.isLetterOrDigit(text.codePointAt(position))) {
                unspoken[gap] = true
            }
        }
        return unspoken
    }

    private fun fraction(time: Double, start: Int, end: Int): Double =
        if (end <= start) 1.0 else ((time - start) / (end - start)).coerceIn(0.0, 1.0)

    private companion object {
        const val IN_PART: Int = -1
        const val NO_GAP: Int = -2

        fun codePointOffsets(text: String): IntArray {
            val result = IntArray(size = text.codePointCount(0, text.length) + 1)
            var index = 0
            var point = 0
            while (index < text.length) {
                result[point] = index
                index += Character.charCount(text.codePointAt(index))
                point += 1
            }
            result[point] = text.length
            return result
        }
    }
}

/**
 * The strength of the highlight of the counted character at `place`, from 0 to 1: a smooth bell with its top at the
 * peak and `reach` characters on each side.
 */
fun highlightLevel(place: Int, peak: Double, reach: Int): Float {
    val distance: Double = abs(place + 0.5 - peak)
    if (reach <= 0 || distance >= reach) {
        return 0f
    }
    return (0.5 * (1 + cos(PI * distance / reach))).toFloat()
}
