package io.github.npstash.gustav.voicecode.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownState
import com.mikepenz.markdown.model.MarkdownTypography
import com.mikepenz.markdown.model.rememberMarkdownState
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

/** The text of an entry as Markdown, in the text style of its bubble. A link opens in the browser. */
@Composable
internal fun MarkdownText(text: String, style: TextStyle, modifier: Modifier) {
    // The parse runs at once: the entry has its final height in its first frame, thus the list stays at the newest entry.
    val state: MarkdownState = rememberMarkdownState(content = text, immediate = true)
    Markdown(
        markdownState = state,
        colors = markdownColors(style = style),
        typography = markdownStyles(style = style),
        modifier = modifier,
    )
}

@Composable
private fun markdownColors(style: TextStyle): MarkdownColors {
    val code: Color = style.color.copy(alpha = 0.1f)
    return markdownColor(
        text = style.color,
        codeBackground = code,
        inlineCodeBackground = code,
        dividerColor = style.color.copy(alpha = 0.3f),
        tableBackground = style.color.copy(alpha = 0.03f),
    )
}

/** The text styles of Markdown: each one comes from the text style of the bubble. */
@Composable
private fun markdownStyles(style: TextStyle): MarkdownTypography {
    fun scaled(factor: Float): TextUnit = style.fontSize * factor
    fun heading(factor: Float): TextStyle = style.copy(
        fontSize = scaled(factor = factor),
        lineHeight = TextUnit.Unspecified,
        fontWeight = FontWeight.Bold,
    )
    val code: TextStyle = style.copy(fontFamily = FontFamily.Monospace, fontSize = scaled(factor = 0.9f))
    return markdownTypography(
        h1 = heading(factor = 1.4f),
        h2 = heading(factor = 1.25f),
        h3 = heading(factor = 1.1f),
        h4 = heading(factor = 1f),
        h5 = heading(factor = 1f),
        h6 = heading(factor = 1f),
        text = style,
        code = code,
        inlineCode = style.copy(fontFamily = FontFamily.Monospace),
        quote = style.copy(fontStyle = FontStyle.Italic),
        paragraph = style,
        ordered = style,
        bullet = style,
        list = style,
        textLink = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Bold)),
        table = style,
    )
}

private val parser: MarkdownParser = MarkdownParser(flavour = GFMFlavourDescriptor())

/** The marks of the inline styles: the first and the last child of the element. */
private val inlineMarks: Map<IElementType, Set<IElementType>> = mapOf(
    MarkdownElementTypes.EMPH to setOf(MarkdownTokenTypes.EMPH),
    MarkdownElementTypes.STRONG to setOf(MarkdownTokenTypes.EMPH),
    GFMElementTypes.STRIKETHROUGH to setOf(GFMTokenTypes.TILDE),
    MarkdownElementTypes.CODE_SPAN to setOf(MarkdownTokenTypes.BACKTICK, MarkdownTokenTypes.ESCAPED_BACKTICKS),
    MarkdownElementTypes.CODE_FENCE to setOf(MarkdownTokenTypes.CODE_FENCE_START, MarkdownTokenTypes.CODE_FENCE_END, MarkdownTokenTypes.FENCE_LANG),
    MarkdownElementTypes.AUTOLINK to setOf(MarkdownTokenTypes.LT, MarkdownTokenTypes.GT),
    MarkdownElementTypes.IMAGE to setOf(MarkdownTokenTypes.EXCLAMATION_MARK),
    MarkdownElementTypes.LINK_TEXT to setOf(MarkdownTokenTypes.LBRACKET, MarkdownTokenTypes.RBRACKET),
)

/** The headers: their mark is the child ATX_HEADER, or the line below the text. */
private val headers: Set<IElementType> = setOf(
    MarkdownElementTypes.ATX_1, MarkdownElementTypes.ATX_2, MarkdownElementTypes.ATX_3,
    MarkdownElementTypes.ATX_4, MarkdownElementTypes.ATX_5, MarkdownElementTypes.ATX_6,
    MarkdownElementTypes.SETEXT_1, MarkdownElementTypes.SETEXT_2,
)

private val links: Set<IElementType> = setOf(
    MarkdownElementTypes.INLINE_LINK,
    MarkdownElementTypes.FULL_REFERENCE_LINK,
    MarkdownElementTypes.SHORT_REFERENCE_LINK,
)

/** The parts that the plain text does not show. */
private val hidden: Set<IElementType> = setOf(
    MarkdownElementTypes.LINK_DEFINITION,
    MarkdownTokenTypes.BLOCK_QUOTE,
    MarkdownTokenTypes.HORIZONTAL_RULE,
    MarkdownTokenTypes.HTML_TAG,
)

/** A backslash before an ASCII punctuation character: Markdown shows only the character. */
private val escape: Regex = Regex(pattern = """\\([!-/:-@\[-`{-~])""")

private fun unescape(text: CharSequence): String = escape.replace(input = text) { match: MatchResult -> match.groupValues[1] }

/** The text of Markdown without its marks, e.g. for the clipboard. A list item starts with a bullet or its number. */
internal fun plainText(markdown: String): String {
    val root: ASTNode = parser.buildMarkdownTreeFromString(text = markdown)
    return plainOf(nodes = listOf(root), source = markdown).replace(regex = Regex(pattern = "\n{3,}"), replacement = "\n\n").trim()
}

private fun plainOf(nodes: List<ASTNode>, source: String): String {
    val out = StringBuilder()
    nodes.forEach { appendPlain(node = it, source = source, out = out) }
    return out.toString()
}

private fun appendPlain(node: ASTNode, source: String, out: StringBuilder) {
    val type: IElementType = node.type
    when {
        type in hidden -> Unit
        type in headers -> {
            val content: List<ASTNode> = node.children.filter {
                it.type == MarkdownTokenTypes.ATX_CONTENT || it.type == MarkdownTokenTypes.SETEXT_CONTENT
            }
            out.append(plainOf(nodes = content, source = source).trim())
        }
        type in links -> {
            // Only the text of the link; a reference link without a text shows its label.
            val label: ASTNode? = node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
                ?: node.children.firstOrNull { it.type == MarkdownElementTypes.LINK_LABEL }
            label?.let { appendPlain(node = it, source = source, out = out) }
        }
        type == MarkdownElementTypes.LINK_LABEL -> out.append(node.getTextInNode(allFileText = source).toString().trim('[', ']'))
        type == MarkdownTokenTypes.LIST_BULLET -> out.append("• ")
        type == GFMElementTypes.TABLE -> {
            // One line for each row, with a tab between the cells.
            val rows: List<String> = node.children.filter { it.type == GFMElementTypes.HEADER || it.type == GFMElementTypes.ROW }
                .map { row: ASTNode ->
                    row.children.filter { it.type == GFMTokenTypes.CELL }
                        .joinToString(separator = "\t") { cell: ASTNode -> plainOf(nodes = listOf(cell), source = source).trim() }
                }
            out.append(rows.joinToString(separator = "\n"))
        }
        type == MarkdownTokenTypes.TEXT -> out.append(unescape(text = node.getTextInNode(allFileText = source)))
        node.children.isEmpty() -> out.append(node.getTextInNode(allFileText = source))
        else -> {
            val marks: Set<IElementType> = inlineMarks[type].orEmpty()
            node.children.filter { it.type !in marks }.forEach { appendPlain(node = it, source = source, out = out) }
        }
    }
}
