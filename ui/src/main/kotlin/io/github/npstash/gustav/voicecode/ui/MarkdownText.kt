package io.github.npstash.gustav.voicecode.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownDimens
import com.mikepenz.markdown.compose.LocalMarkdownPadding
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.MarkdownComponents
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBackground
import com.mikepenz.markdown.compose.elements.material.MarkdownBasicText
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.elements.MarkdownCheckBox
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.MarkdownAnnotator
import com.mikepenz.markdown.model.MarkdownColors
import com.mikepenz.markdown.model.MarkdownState
import com.mikepenz.markdown.model.MarkdownTypography
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.rememberMarkdownState
import com.mikepenz.markdown.utils.mapAutoLinkToType
import io.github.npstash.gustav.voicecode.core.view.HighlightLayout
import io.github.npstash.gustav.voicecode.core.view.highlightLevel
import io.github.npstash.gustav.voicecode.theme.Design
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

/** The highlight of the spoken words of a text: the place of each shown character, and the peak now or null. */
internal class TextHighlight(val layout: HighlightLayout, val peak: State<Double?>, val reach: Int)

/** A highlight with the colours of one text. */
private class HighlightPaint(val highlight: TextHighlight, val base: Color, val blur: Float)

/** A highlight weaker than this draws the text as without a highlight. */
private const val LEVEL_MIN: Float = 0.01f

/** The gap above and below a code block, as the renderer has it. */
private val CODE_GAP: Dp = 8.dp

/**
 * The text of an entry as Markdown, in the text style of its bubble. A link opens in the browser. With `highlight`,
 * the spoken characters near the peak get the colour and the glow of the highlight.
 */
@Composable
internal fun MarkdownText(text: String, style: TextStyle, modifier: Modifier, highlight: TextHighlight? = null) {
    // The parse runs at once: the entry has its final height in its first frame, thus the list stays at the newest entry.
    val state: MarkdownState = rememberMarkdownState(content = text, immediate = true)
    val blur: Float = with(LocalDensity.current) { Design.Highlight.glowReach.toPx() }
    val paint: HighlightPaint? = remember(highlight, style.color, blur) {
        highlight?.let { HighlightPaint(highlight = it, base = style.color, blur = blur) }
    }
    // Each block of the text reads the peak while it builds its text: only the blocks redraw at each frame.
    val annotator: MarkdownAnnotator = remember(paint) {
        if (paint == null) {
            markdownAnnotator()
        } else {
            markdownAnnotator { content: String, child: ASTNode -> appendHighlighted(paint = paint, content = content, node = child) }
        }
    }
    val components: MarkdownComponents = remember(paint) {
        markdownComponents(
            codeFence = { model: MarkdownComponentModel -> CodeText(model = model, paint = paint) },
            codeBlock = { model: MarkdownComponentModel -> CodeText(model = model, paint = paint) },
            checkbox = { model: MarkdownComponentModel -> MarkdownCheckBox(model.content, model.node, model.typography.text) },
        )
    }
    Markdown(
        markdownState = state,
        colors = markdownColors(style = style),
        typography = markdownStyles(style = style),
        modifier = modifier,
        annotator = annotator,
        components = components,
    )
}

/** A code block as the renderer draws it, with the highlight. */
@Composable
private fun CodeText(model: MarkdownComponentModel, paint: HighlightPaint?) {
    val shown: ShownText = remember(model.content, model.node) { codeText(content = model.content, node = model.node) } ?: return
    val peak: Double? = paint?.highlight?.peak?.value
    val text: AnnotatedString = if (paint == null || peak == null) {
        AnnotatedString(text = shown.text)
    } else {
        buildAnnotatedString {
            for (index in shown.text.indices) {
                appendShown(char = shown.text[index], position = shown.positions[index], paint = paint, peak = peak)
            }
        }
    }
    MarkdownCodeBackground(
        color = LocalMarkdownColors.current.codeBackground,
        shape = RoundedCornerShape(size = LocalMarkdownDimens.current.codeBackgroundCornerSize),
        modifier = Modifier.fillMaxWidth().padding(vertical = CODE_GAP),
    ) {
        MarkdownBasicText(
            text = text,
            style = model.typography.code,
            modifier = Modifier.horizontalScroll(state = rememberScrollState()).padding(paddingValues = LocalMarkdownPadding.current.codeBlock),
        )
    }
}

/** Appends a node that the view shows with the highlight. Gives false for a node that the renderer appends itself. */
private fun AnnotatedString.Builder.appendHighlighted(paint: HighlightPaint, content: String, node: ASTNode): Boolean {
    val peak: Double = paint.highlight.peak.value ?: return false
    return shownLeaf(content = content, node = node, atStart = length == 0) { char: Char, position: Int ->
        appendShown(char = char, position = position, paint = paint, peak = peak)
    }
}

/** Appends one shown character in the colour and with the glow of its place in the highlight. */
private fun AnnotatedString.Builder.appendShown(char: Char, position: Int, paint: HighlightPaint, peak: Double) {
    val place: Int = paint.highlight.layout.placeAt(position = position)
    val level: Float = if (place < 0) 0f else highlightLevel(place = place, peak = peak, reach = paint.highlight.reach)
    if (level < LEVEL_MIN) {
        append(char)
        return
    }
    val glow: Color = Design.Highlight.glow
    val style = SpanStyle(
        color = lerp(start = paint.base, stop = Design.Highlight.color, fraction = level),
        shadow = Shadow(color = glow.copy(alpha = glow.alpha * level), offset = Offset.Zero, blurRadius = paint.blur),
    )
    withStyle(style = style) { append(char) }
}

/** The characters that Markdown escapes with a backslash: the renderer shows only the character. */
private const val ESCAPABLE: String = "!\"#\$%&'()*+,-./:;<=>?@[\\]^_`{|}~"

/** The tokens of one character that the renderer shows as this character. */
private val marks: Map<IElementType, Char> = mapOf(
    MarkdownTokenTypes.SINGLE_QUOTE to '\'',
    MarkdownTokenTypes.DOUBLE_QUOTE to '"',
    MarkdownTokenTypes.LPAREN to '(',
    MarkdownTokenTypes.RPAREN to ')',
    MarkdownTokenTypes.LBRACKET to '[',
    MarkdownTokenTypes.RBRACKET to ']',
    MarkdownTokenTypes.LT to '<',
    MarkdownTokenTypes.GT to '>',
    MarkdownTokenTypes.COLON to ':',
    MarkdownTokenTypes.EXCLAMATION_MARK to '!',
    MarkdownTokenTypes.BACKTICK to '`',
    GFMTokenTypes.DOLLAR to '$',
)

/**
 * Gives each character that the renderer shows for a leaf of the text, with its position in the Markdown, in the
 * way of the renderer. `atStart`: the block has no character yet. Gives false for each other node.
 */
private inline fun shownLeaf(content: String, node: ASTNode, atStart: Boolean, emit: (Char, Int) -> Unit): Boolean {
    val type: IElementType = node.type
    val mark: Char? = marks[type]
    when {
        type == MarkdownTokenTypes.TEXT -> {
            var position: Int = node.startOffset
            while (position < node.endOffset) {
                val char: Char = content[position]
                if (char == '\\' && position + 1 < node.endOffset && content[position + 1] in ESCAPABLE) {
                    emit(content[position + 1], position + 1)
                    position += 2
                } else {
                    emit(char, position)
                    position += 1
                }
            }
        }
        // The renderer shows a space for each run of white space and for each end of a line, but not at the start.
        type == MarkdownTokenTypes.WHITE_SPACE -> if (!atStart) emit(' ', node.startOffset)
        type == MarkdownTokenTypes.EOL -> emit(' ', node.startOffset)
        type == MarkdownTokenTypes.EMPH -> {
            val parent: IElementType? = node.parent?.type
            if (parent != MarkdownElementTypes.EMPH && parent != MarkdownElementTypes.STRONG) {
                emit('*', node.startOffset)
            }
        }
        mark != null -> emit(mark, node.startOffset)
        else -> return false
    }
    return true
}

/** A text that the view shows, with the position in the Markdown of each of its characters. */
internal class ShownText(val text: String, val positions: IntArray)

private class Line(val from: Int, val to: Int)

/** The text of a code block as the renderer shows it: without the fences, the first and the last empty line, and the common indent. */
internal fun codeText(content: String, node: ASTNode): ShownText? {
    val children: List<ASTNode> = node.children
    val start: Int
    val end: Int
    if (node.type == MarkdownElementTypes.CODE_FENCE) {
        if (children.size < 3) {
            return null
        }
        val language: ASTNode? = node.findChildOfType(type = MarkdownTokenTypes.FENCE_LANG)
        val fences: Int = if (language != null && children.size > 3) 3 else 2
        start = children[2].startOffset
        end = children[(children.size - 2).coerceAtLeast(minimumValue = fences)].endOffset
    } else {
        if (children.isEmpty()) {
            return null
        }
        start = children.first().startOffset
        end = children.last().endOffset
    }
    if (end < start) {
        return null
    }
    val lines: MutableList<Line> = mutableListOf()
    var from: Int = start
    for (position in start until end) {
        if (content[position] == '\n') {
            lines += Line(from = from, to = if (position > from && content[position - 1] == '\r') position - 1 else position)
            from = position + 1
        }
    }
    lines += Line(from = from, to = end)
    fun blank(line: Line): Boolean = (line.from until line.to).all { content[it].isWhitespace() }
    fun indent(line: Line): Int = ((line.from until line.to).firstOrNull { !content[it].isWhitespace() } ?: line.to) - line.from
    val common: Int = lines.filter { !blank(line = it) }.minOfOrNull { indent(line = it) } ?: 0
    val text = StringBuilder()
    val positions: MutableList<Int> = mutableListOf()
    var first = true
    lines.forEachIndexed { index: Int, line: Line ->
        if ((index == 0 || index == lines.lastIndex) && blank(line = line)) {
            return@forEachIndexed
        }
        if (!first) {
            // The line break is the character before the line.
            text.append('\n')
            positions += line.from - 1
        }
        first = false
        for (position in minOf(line.from + common, line.to) until line.to) {
            text.append(content[position])
            positions += position
        }
    }
    return ShownText(text = text.toString(), positions = positions.toIntArray())
}

private val atxHeaders: Set<IElementType> = setOf(
    MarkdownElementTypes.ATX_1, MarkdownElementTypes.ATX_2, MarkdownElementTypes.ATX_3,
    MarkdownElementTypes.ATX_4, MarkdownElementTypes.ATX_5, MarkdownElementTypes.ATX_6,
)

/**
 * The position in the Markdown of each character that the view shows and can highlight, in the order of the text.
 * It follows the blocks and the text of the renderer. A character that the renderer draws itself, e.g. a bullet, a
 * link of its own or an image, is not in it.
 */
internal fun shownPositions(markdown: String): IntArray {
    val root: ASTNode = parser.buildMarkdownTreeFromString(text = markdown)
    val positions: MutableList<Int> = mutableListOf()
    for (node in root.children) {
        shownBlock(content = markdown, node = node, out = positions)
    }
    return positions.toIntArray()
}

private fun shownBlock(content: String, node: ASTNode, out: MutableList<Int>) {
    val type: IElementType = node.type
    when {
        type == MarkdownElementTypes.PARAGRAPH -> shownInline(content = content, children = node.children, out = out, length = InlineLength())
        type in atxHeaders -> shownInline(
            content = content,
            children = (node.findChildOfType(type = MarkdownTokenTypes.ATX_CONTENT) ?: node).children,
            out = out,
            length = InlineLength(),
        )
        type == MarkdownElementTypes.SETEXT_1 || type == MarkdownElementTypes.SETEXT_2 -> shownInline(
            content = content,
            children = (node.findChildOfType(type = MarkdownTokenTypes.SETEXT_CONTENT) ?: node).children,
            out = out,
            length = InlineLength(),
        )
        type == MarkdownElementTypes.ORDERED_LIST || type == MarkdownElementTypes.UNORDERED_LIST ->
            for (item in node.children.filter { it.type == MarkdownElementTypes.LIST_ITEM }) {
                for (child in item.children) {
                    shownBlock(content = content, node = child, out = out)
                }
            }
        type == MarkdownElementTypes.CODE_FENCE || type == MarkdownElementTypes.CODE_BLOCK ->
            codeText(content = content, node = node)?.let { code: ShownText -> out.addAll(code.positions.toList()) }
        type == GFMElementTypes.TABLE ->
            for (row in node.children.filter { it.type == GFMElementTypes.HEADER || it.type == GFMElementTypes.ROW }) {
                for (cell in row.children.filter { it.type == GFMTokenTypes.CELL }) {
                    if (cell.children.none { it.type == MarkdownElementTypes.IMAGE }) {
                        shownInline(content = content, children = cell.children, out = out, length = InlineLength())
                    }
                }
            }
        // The renderer draws these without the highlight, or draws nothing.
        type == MarkdownTokenTypes.TEXT || type == MarkdownElementTypes.IMAGE || type == MarkdownTokenTypes.HORIZONTAL_RULE ||
            type == MarkdownTokenTypes.EOL -> Unit
        else -> for (child in node.children) {
            shownBlock(content = content, node = child, out = out)
        }
    }
}

/** The number of characters of the text of one block until now. */
private class InlineLength(var count: Int = 0)

private fun inner(nodes: List<ASTNode>): List<ASTNode> = if (nodes.size < 2) emptyList() else nodes.subList(1, nodes.size - 1)

private fun shownInline(content: String, children: List<ASTNode>, out: MutableList<Int>, length: InlineLength) {
    var skipIfNext: IElementType? = null
    for (child in children) {
        val skip: IElementType? = skipIfNext
        if (skip != null && skip == child.type) {
            skipIfNext = null
            continue
        }
        val shown: Boolean = shownLeaf(content = content, node = child, atStart = length.count == 0) { _: Char, position: Int ->
            out += position
            length.count += 1
        }
        if (shown) {
            continue
        }
        when (child.type) {
            MarkdownElementTypes.PARAGRAPH, MarkdownElementTypes.EMPH, MarkdownElementTypes.STRONG, GFMElementTypes.STRIKETHROUGH ->
                shownInline(content = content, children = child.children, out = out, length = length)
            MarkdownElementTypes.CODE_SPAN -> {
                // The renderer puts a space before and after the code.
                length.count += 1
                shownInline(content = content, children = inner(nodes = child.children), out = out, length = length)
                length.count += 1
            }
            MarkdownElementTypes.INLINE_LINK -> {
                val text: List<ASTNode>? = child.findChildOfType(type = MarkdownElementTypes.LINK_TEXT)?.children?.let { inner(nodes = it) }
                if (text == null) {
                    length.count += 1
                } else {
                    shownInline(content = content, children = text.mapAutoLinkToType(), out = out, length = length)
                }
            }
            // The renderer draws these itself: they have no highlight.
            MarkdownElementTypes.IMAGE, MarkdownElementTypes.AUTOLINK, GFMTokenTypes.GFM_AUTOLINK,
            MarkdownElementTypes.SHORT_REFERENCE_LINK, MarkdownElementTypes.FULL_REFERENCE_LINK -> length.count += 1
            MarkdownTokenTypes.HARD_LINE_BREAK -> {
                length.count += 1
                skipIfNext = MarkdownTokenTypes.EOL
            }
            MarkdownTokenTypes.BLOCK_QUOTE -> skipIfNext = MarkdownTokenTypes.WHITE_SPACE
            else -> Unit
        }
    }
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
