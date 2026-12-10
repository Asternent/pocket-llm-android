package com.pocketllm.chat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketllm.chat.ui.theme.Term
import com.pocketllm.chat.ui.theme.TermType

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String, val isClosed: Boolean = true) : MarkdownBlock
    data class BulletItem(val marker: String, val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data object HorizontalRule : MarkdownBlock
}

object MarkdownParser {

    private val headingRegex = Regex("^(#{1,4})\\s+(.*)$")
    private val orderedListRegex = Regex("^(\\d+\\.)\\s+(.*)$")
    private val unorderedListRegex = Regex("^[-*+]\\s+(.*)$")
    private val hrRegex = Regex("^([-*_]\\s*){3,}$")

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isEmpty()) return emptyList()

        val lines = markdown.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        val paragraphLines = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphLines.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(paragraphLines.joinToString("\n")))
                paragraphLines.clear()
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            // Fenced code block (supports unclosed fences during live streaming)
            if (trimmed.startsWith("```")) {
                flushParagraph()
                val language = trimmed.removePrefix("```").trim()
                val codeLines = mutableListOf<String>()
                var closed = false
                i++
                while (i < lines.size) {
                    if (lines[i].trim().startsWith("```")) {
                        closed = true
                        i++
                        break
                    }
                    codeLines.add(lines[i])
                    i++
                }
                blocks.add(
                    MarkdownBlock.CodeBlock(
                        language = language,
                        code = codeLines.joinToString("\n"),
                        isClosed = closed
                    )
                )
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            if (hrRegex.matches(trimmed)) {
                flushParagraph()
                blocks.add(MarkdownBlock.HorizontalRule)
                i++
                continue
            }

            val headingMatch = headingRegex.matchEntire(trimmed)
            if (headingMatch != null) {
                flushParagraph()
                blocks.add(
                    MarkdownBlock.Heading(
                        level = headingMatch.groupValues[1].length,
                        text = headingMatch.groupValues[2].trim()
                    )
                )
                i++
                continue
            }

            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines.add(lines[i].trim().removePrefix(">").trimStart())
                    i++
                }
                blocks.add(MarkdownBlock.Quote(quoteLines.joinToString("\n")))
                continue
            }

            val unorderedMatch = unorderedListRegex.matchEntire(trimmed)
            if (unorderedMatch != null) {
                flushParagraph()
                blocks.add(MarkdownBlock.BulletItem(marker = "•", text = unorderedMatch.groupValues[1]))
                i++
                continue
            }

            val orderedMatch = orderedListRegex.matchEntire(trimmed)
            if (orderedMatch != null) {
                flushParagraph()
                blocks.add(
                    MarkdownBlock.BulletItem(
                        marker = orderedMatch.groupValues[1],
                        text = orderedMatch.groupValues[2]
                    )
                )
                i++
                continue
            }

            paragraphLines.add(line)
            i++
        }

        flushParagraph()
        return blocks
    }
}

/**
 * Terminal-flavoured markdown: headings keep their `#` marks, lists use `-`,
 * code blocks are boxed with a language header, rules are dashed.
 */
@Composable
fun MarkdownText(
    content: String,
    onCopyCode: (String) -> Unit,
    modifier: Modifier = Modifier,
    textColor: Color = Term.colors.text
) {
    val blocks = remember(content) { MarkdownParser.parse(content) }
    val c = Term.colors

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> TermType.title.copy(fontSize = 16.sp, lineHeight = 24.sp)
                        2 -> TermType.title
                        else -> TermType.bodyStrong.copy(fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = c.accent.copy(alpha = 0.65f))) {
                                append("#".repeat(block.level))
                                append(' ')
                            }
                            append(inline(block.text, c.raised, c.accent))
                        },
                        style = style,
                        color = textColor,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = inline(block.text, c.raised, c.accent),
                        style = TermType.body,
                        color = textColor
                    )
                }

                is MarkdownBlock.BulletItem -> {
                    val marker = if (block.marker == "•") "-" else block.marker
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = marker,
                            style = TermType.body,
                            color = c.accent,
                            modifier = Modifier
                                .widthIn(min = 18.dp)
                                .padding(end = 8.dp)
                        )
                        Text(
                            text = inline(block.text, c.raised, c.accent),
                            style = TermType.body,
                            color = textColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                is MarkdownBlock.Quote -> {
                    Text(
                        text = inline(block.text, c.raised, c.accent),
                        style = TermType.body,
                        color = c.dim,
                        modifier = Modifier
                            .fillMaxWidth()
                            .drawBehind {
                                drawRect(
                                    color = c.line,
                                    size = size.copy(width = 2.dp.toPx())
                                )
                            }
                            .padding(start = 14.dp)
                    )
                }

                is MarkdownBlock.CodeBlock -> {
                    CodeBlockBox(
                        language = block.language,
                        code = block.code,
                        isClosed = block.isClosed,
                        onCopy = { onCopyCode(block.code) }
                    )
                }

                MarkdownBlock.HorizontalRule -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .height(1.dp)
                            .drawBehind {
                                drawLine(
                                    color = c.line,
                                    start = Offset(0f, size.height / 2),
                                    end = Offset(size.width, size.height / 2),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(
                                        floatArrayOf(4.dp.toPx(), 4.dp.toPx())
                                    )
                                )
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlockBox(
    language: String,
    code: String,
    isClosed: Boolean,
    onCopy: () -> Unit
) {
    val c = Term.colors
    val shape = RoundedCornerShape(3.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.codeBg)
            .border(1.dp, c.line, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = language.ifBlank { "text" },
                style = TermType.tiny,
                color = c.dim
            )
            if (!isClosed) {
                Spacer(Modifier.padding(start = 8.dp))
                BlinkingCursor(
                    modifier = Modifier.padding(top = 1.dp),
                    color = c.accent.copy(alpha = 0.7f)
                )
            }
            Spacer(Modifier.weight(1f))
            TermTextAction(label = "複製", onClick = onCopy)
        }
        HorizontalDivider(color = c.line, thickness = 1.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = code,
                style = TermType.small,
                color = c.text,
                softWrap = false
            )
        }
    }
}

private fun inline(text: String, codeBg: Color, linkColor: Color): AnnotatedString =
    buildInlineAnnotatedString(text = text, inlineCodeBg = codeBg, linkColor = linkColor)

internal fun buildInlineAnnotatedString(
    text: String,
    inlineCodeBg: Color,
    linkColor: Color
): AnnotatedString = buildAnnotatedString {
    var index = 0
    val n = text.length

    while (index < n) {
        // Inline code: `code`
        if (text[index] == '`') {
            val end = text.indexOf('`', index + 1)
            if (end > index + 1) {
                val startOffset = length
                append(text.substring(index + 1, end))
                addStyle(SpanStyle(background = inlineCodeBg), startOffset, length)
                index = end + 1
                continue
            }
        }

        // Bold: **text**
        if (index + 1 < n && text[index] == '*' && text[index + 1] == '*') {
            val end = text.indexOf("**", index + 2)
            if (end > index + 2) {
                val startOffset = length
                append(text.substring(index + 2, end))
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), startOffset, length)
                index = end + 2
                continue
            }
        }

        // Strikethrough: ~~text~~
        if (index + 1 < n && text[index] == '~' && text[index + 1] == '~') {
            val end = text.indexOf("~~", index + 2)
            if (end > index + 2) {
                val startOffset = length
                append(text.substring(index + 2, end))
                addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), startOffset, length)
                index = end + 2
                continue
            }
        }

        // Italic: *text* (single asterisk not followed by space)
        if (text[index] == '*' && index + 1 < n && text[index + 1] != ' ' && text[index + 1] != '*') {
            val end = text.indexOf('*', index + 1)
            if (end > index + 1 && text[end - 1] != ' ') {
                val startOffset = length
                append(text.substring(index + 1, end))
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), startOffset, length)
                index = end + 1
                continue
            }
        }

        // Markdown link: [label](https://...)
        if (text[index] == '[') {
            val closeBracket = text.indexOf(']', index + 1)
            if (closeBracket > index + 1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', closeBracket + 2)
                if (closeParen > closeBracket + 2) {
                    val label = text.substring(index + 1, closeBracket)
                    val url = text.substring(closeBracket + 2, closeParen).trim()
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        val startOffset = length
                        append(label)
                        addLink(
                            url = LinkAnnotation.Url(
                                url = url,
                                styles = TextLinkStyles(
                                    style = SpanStyle(
                                        color = linkColor,
                                        textDecoration = TextDecoration.Underline
                                    )
                                )
                            ),
                            start = startOffset,
                            end = length
                        )
                        index = closeParen + 1
                        continue
                    }
                }
            }
        }

        append(text[index])
        index++
    }
}
