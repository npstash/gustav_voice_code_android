package io.github.npstash.gustav.voicecode.ui

import kotlin.test.Test
import kotlin.test.assertEquals

/** The characters of Markdown that the view shows and can highlight, with their positions in the Markdown. */
class MarkdownShownTest {
    /** The shown characters; each space or end of a line shows as one space. */
    private fun shown(markdown: String): String =
        shownPositions(markdown = markdown).map { markdown[it] }.joinToString(separator = "") { if (it.isWhitespace()) " " else it.toString() }

    @Test
    fun theInlineMarksAreNotShown() {
        assertEquals(expected = "Use bold, italic and code.", actual = shown(markdown = "Use **bold**, *italic* and `code`."))
    }

    @Test
    fun eachPositionIsThePositionOfTheCharacterInTheMarkdown() {
        val markdown = "**Bold** text"
        val positions: List<Int> = shownPositions(markdown = markdown).toList()
        assertEquals(expected = listOf(2, 3, 4, 5), actual = positions.take(4))
        assertEquals(expected = markdown.indexOf("text"), actual = positions[5])
    }

    @Test
    fun aHeaderAndAParagraphShowOnlyTheirText() {
        assertEquals(expected = "TitleText", actual = shown(markdown = "# Title\n\nText"))
        assertEquals(expected = 2, actual = shownPositions(markdown = "# Title\n\nText").first())
    }

    @Test
    fun anEscapedCharacterIsShownWithoutTheBackslash() {
        val markdown = "a \\* b"
        assertEquals(expected = "a * b", actual = shown(markdown = markdown))
        assertEquals(expected = markdown.indexOf('*'), actual = shownPositions(markdown = markdown)[2])
    }

    @Test
    fun aListShowsTheTextOfItsItemsAndNotItsBullets() {
        assertEquals(expected = "onetwo", actual = shown(markdown = "- one\n- two"))
        assertEquals(expected = "onetwo", actual = shown(markdown = "1. one\n2. two"))
    }

    @Test
    fun aLinkShowsItsText() {
        assertEquals(expected = "See the docs", actual = shown(markdown = "See [the docs](https://example.org/docs)"))
    }

    @Test
    fun aCodeBlockShowsItsLinesWithoutTheFenceAndTheCommonIndent() {
        val markdown = "Run:\n\n```bash\n  ./a\n    ./b\n```"
        assertEquals(expected = "Run:./a   ./b", actual = shown(markdown = markdown))
        val positions: IntArray = shownPositions(markdown = markdown)
        assertEquals(expected = markdown.indexOf("./a"), actual = positions[4])
        assertEquals(expected = markdown.indexOf("  ./b"), actual = positions[positions.size - 5])
    }

    @Test
    fun theCellsOfATableShowTheirText() {
        assertEquals(expected = "abcd", actual = shown(markdown = "| a | b |\n|---|---|\n| c | d |").filter { it.isLetter() })
    }
}
