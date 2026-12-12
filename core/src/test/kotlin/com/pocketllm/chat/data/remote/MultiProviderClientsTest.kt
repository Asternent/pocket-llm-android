package com.pocketllm.chat.data.remote

import com.pocketllm.chat.data.model.ApiProtocol
import com.pocketllm.chat.data.model.ChatMessage
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.MessageRole
import com.pocketllm.chat.data.model.ThinkingEffort
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MultiProviderClientsTest {

    private lateinit var server: MockWebServer
    private lateinit var router: MultiProviderLlmClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        router = MultiProviderLlmClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun routesToAnthropicAndParsesThinkingAndUsage() = runTest {
        val sse = """
            event: message_start
            data: {"type":"message_start","message":{"model":"claude-sonnet-4-5","usage":{"input_tokens":80,"cache_read_input_tokens":32}}}

            event: content_block_delta
            data: {"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"先想一下"}}

            event: content_block_delta
            data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"Claude 回覆"}}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":24}}
        """.trimIndent()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1").toString(),
            apiKey = "sk-ant-test",
            model = "claude-sonnet-4-5",
            protocol = ApiProtocol.ANTHROPIC,
            name = "Claude"
        )

        val deltas = router.streamChat(
            settings,
            listOf(ChatMessage(role = MessageRole.USER, content = "你好"))
        ).toList()

        assertTrue(deltas.contains(StreamDelta.Reasoning("先想一下")))
        assertTrue(deltas.contains(StreamDelta.Content("Claude 回覆")))
        assertTrue(
            deltas.contains(
                StreamDelta.Usage(
                    TokenUsage(
                        promptTokens = 80,
                        completionTokens = 24,
                        totalTokens = 104,
                        cachedTokens = 32
                    )
                )
            )
        )

        val req = server.takeRequest()
        assertEquals("/v1/messages", req.path)
        assertEquals("sk-ant-test", req.getHeader("x-api-key"))
        assertEquals("2023-06-01", req.getHeader("anthropic-version"))
    }

    @Test
    fun routesToGeminiNativeAndParsesThoughtsAndUsageMetadata() = runTest {
        val sse = """
            data: {"modelVersion":"gemini-2.5-flash","candidates":[{"content":{"parts":[{"text":"推理步驟","thought":true}]}}]}

            data: {"modelVersion":"gemini-2.5-flash","candidates":[{"content":{"parts":[{"text":"Gemini 原生回覆"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":50,"candidatesTokenCount":30,"thoughtsTokenCount":15,"totalTokenCount":95,"cachedContentTokenCount":20}}
        """.trimIndent()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1beta").toString(),
            apiKey = "AIzaTestKey",
            model = "gemini-2.5-flash",
            protocol = ApiProtocol.GEMINI,
            name = "Gemini"
        )

        val deltas = router.streamChat(
            settings,
            listOf(ChatMessage(role = MessageRole.USER, content = "哈囉"))
        ).toList()

        assertTrue(deltas.contains(StreamDelta.Reasoning("推理步驟")))
        assertTrue(deltas.contains(StreamDelta.Content("Gemini 原生回覆")))
        assertTrue(
            deltas.contains(
                StreamDelta.Usage(
                    TokenUsage(
                        promptTokens = 50,
                        completionTokens = 45,
                        totalTokens = 95,
                        reasoningTokens = 15,
                        cachedTokens = 20
                    )
                )
            )
        )

        val req = server.takeRequest()
        assertEquals("/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse", req.path)
        assertEquals("AIzaTestKey", req.getHeader("x-goog-api-key"))
    }

    @Test
    fun anthropicThinkingConfigSetsBudgetOmitsTempAndFallsBackOn400() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"error":{"message":"thinking is not supported on this model"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"model":"claude-3-haiku","content":[{"type":"text","text":"降級回覆"}],"stop_reason":"end_turn"}""")
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1").toString(),
            apiKey = "sk-ant-test",
            model = "claude-3-haiku",
            protocol = ApiProtocol.ANTHROPIC,
            temperature = 0.7f,
            streamResponses = false,
            thinkingEffort = ThinkingEffort.HIGH
        )

        val deltas = router.streamChat(
            settings,
            listOf(ChatMessage(role = MessageRole.USER, content = "test"))
        ).toList()

        assertTrue(deltas.contains(StreamDelta.Content("降級回覆")))
        assertEquals(2, server.requestCount)
        val firstBody = server.takeRequest().body.readUtf8()
        val secondBody = server.takeRequest().body.readUtf8()
        assertTrue(firstBody.contains("\"budget_tokens\":16000"))
        assertTrue(firstBody.contains("\"max_tokens\":20096"))
        assertFalse(firstBody.contains("\"temperature\""))
        assertFalse(secondBody.contains("\"thinking\""))
        assertTrue(secondBody.contains("\"temperature\""))
    }

    @Test
    fun geminiThinkingConfigSendsBudgetAndIncludeThoughts() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"candidates":[{"content":{"parts":[{"text":"OK"}]},"finishReason":"STOP"}]}""")
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1beta").toString(),
            apiKey = "AIzaTestKey",
            model = "gemini-2.5-flash",
            protocol = ApiProtocol.GEMINI,
            streamResponses = false,
            thinkingEffort = ThinkingEffort.MEDIUM
        )

        router.streamChat(
            settings,
            listOf(ChatMessage(role = MessageRole.USER, content = "hi"))
        ).toList()

        val reqBody = server.takeRequest().body.readUtf8()
        assertTrue(reqBody.contains("\"thinkingBudget\":8192"))
        assertTrue(reqBody.contains("\"includeThoughts\":true"))
    }

    @Test
    fun fetchesGeminiModelsAndStripsPrefix() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(
                    """{"models":[
                        {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
                        {"name":"models/embedding-001","supportedGenerationMethods":["embedContent"]},
                        {"name":"models/gemini-2.5-pro","supportedGenerationMethods":["generateContent"]}
                    ]}"""
                )
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1beta").toString(),
            apiKey = "AIzaTestKey",
            model = "gemini-2.5-flash",
            protocol = ApiProtocol.GEMINI
        )

        val result = router.fetchModels(settings)
        assertTrue(result.isSuccess)
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro"), result.getOrThrow())
    }
}
