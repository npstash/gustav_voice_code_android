package io.github.npstash.gustav.voicecode.ui

import kotlin.test.Test
import kotlin.test.assertEquals

/** The text of Markdown without its marks, as the icon Copy puts it into the clipboard. */
class MarkdownPlainTextTest {
    @Test
    fun theInlineMarksGoAway() {
        assertEquals(
            expected = "Use bold, italic, strike and code.",
            actual = plainText(markdown = "Use **bold**, *italic*, ~~strike~~ and `code`."),
        )
    }

    @Test
    fun aHeaderKeepsOnlyItsText() {
        assertEquals(expected = "Title\n\nText", actual = plainText(markdown = "# Title\n\nText"))
    }

    @Test
    fun aLinkKeepsItsTextAndAnAutolinkItsAddress() {
        assertEquals(
            expected = "See the docs and https://example.org",
            actual = plainText(markdown = "See [the docs](https://example.org/docs \"Docs\") and <https://example.org>"),
        )
    }

    @Test
    fun aListItemStartsWithABulletOrItsNumber() {
        assertEquals(expected = "• one\n• two", actual = plainText(markdown = "- one\n- two"))
        assertEquals(expected = "1. one\n2. two", actual = plainText(markdown = "1. one\n2. two"))
    }

    @Test
    fun aCodeBlockKeepsItsLinesWithoutTheFence() {
        assertEquals(expected = "Run:\n\n./run.sh test\n./run.sh build", actual = plainText(markdown = "Run:\n\n```bash\n./run.sh test\n./run.sh build\n```"))
    }

    @Test
    fun aQuoteLosesItsMark() {
        assertEquals(expected = "Quoted text", actual = plainText(markdown = "> Quoted text"))
    }

    @Test
    fun aTableHasOneLineForEachRowWithTabsBetweenTheCells() {
        assertEquals(expected = "Name\tValue\na\t1", actual = plainText(markdown = "| Name | Value |\n| --- | --- |\n| a | 1 |"))
    }

    @Test
    fun anEscapedMarkStaysAsACharacter() {
        assertEquals(expected = "2 * 3 = 6", actual = plainText(markdown = "2 \\* 3 = 6"))
    }

    @Test
    fun aTextWithoutMarksStaysTheSame() {
        assertEquals(expected = "It is Monday, the fourteenth of December.", actual = plainText(markdown = "It is Monday, the fourteenth of December."))
    }
}
