package com.pocketllm.chat.domain

import com.pocketllm.chat.data.local.FileSettingsStore
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.ProviderPreset
import com.pocketllm.chat.data.model.ThinkingEffort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MarkdownParserAndStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsesHeadingsListsQuotesAndClosedCodeBlock() {
        val input = """
            # 標題一
            這是一段**粗體**文字。

            - 項目一
            1. 項目二

            > 引用內容
            ---
            ```kotlin
            val x = 42
            ```
        """.trimIndent()

        val blocks = MarkdownParser.parse(input)

        assertEquals(7, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "標題一"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("這是一段**粗體**文字。"), blocks[1])
        assertEquals(MarkdownBlock.BulletItem("•", "項目一"), blocks[2])
        assertEquals(MarkdownBlock.BulletItem("1.", "項目二"), blocks[3])
        assertEquals(MarkdownBlock.Quote("引用內容"), blocks[4])
        assertEquals(MarkdownBlock.HorizontalRule, blocks[5])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val x = 42", isClosed = true), blocks[6])
    }

    @Test
    fun handlesUnclosedCodeFenceDuringStreaming() {
        val partial = """
            說明如下：
            ```python
            def hello():
                print("hi")
        """.trimIndent()

        val blocks = MarkdownParser.parse(partial)

        assertEquals(2, blocks.size)
        val codeBlock = blocks[1] as MarkdownBlock.CodeBlock
        assertEquals("python", codeBlock.language)
        assertFalse(codeBlock.isClosed)
        assertTrue(codeBlock.code.contains("def hello():"))
    }

    @Test
    fun fileSettingsStorePersistsAndReloadsDesktopOllamaDefault() {
        val file = File(tempFolder.root, "settings.json")
        val defaults = LlmSettings(providers = ProviderPreset.defaultConfigs(ollamaHost = "localhost"))
        val store = FileSettingsStore(file, defaultSettings = defaults)

        val ollama = store.settings.value.providers.first { it.id == ProviderPreset.OLLAMA.id }
        assertEquals("http://localhost:11434/v1", ollama.baseUrl)

        store.save(store.settings.value.copy(thinkingEffort = ThinkingEffort.HIGH))

        val reloaded = FileSettingsStore(file, defaultSettings = defaults)
        assertEquals(ThinkingEffort.HIGH, reloaded.settings.value.thinkingEffort)
    }
}
