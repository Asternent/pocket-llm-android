package com.pocketllm.chat.domain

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
