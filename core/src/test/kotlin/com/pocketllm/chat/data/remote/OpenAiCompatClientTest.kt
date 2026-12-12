package com.pocketllm.chat.data.remote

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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenAiCompatClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: OpenAiCompatClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = OpenAiCompatClient()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun streamsSseReasoningContentAndUsageDeltas() = runTest {
        val sseBody = """
            data: {"model":"deepseek-reasoner","choices":[{"delta":{"reasoning_content":"先分析問題"}}]}

            data: {"model":"deepseek-reasoner","choices":[{"delta":{"content":"你好，"}}]}

            data: {"model":"deepseek-reasoner","choices":[{"delta":{"content":"世界！"},"finish_reason":"stop"}]}

            data: {"model":"deepseek-reasoner","choices":[],"usage":{"prompt_tokens":120,"completion_tokens":45,"total_tokens":165,"prompt_cache_hit_tokens":64,"completion_tokens_details":{"reasoning_tokens":18}}}

            data: [DONE]
        """.trimIndent()

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(sseBody)
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1").toString(),
            apiKey = "sk-test-123",
            model = "deepseek-reasoner",
            systemPrompt = "請簡短回答",
            temperature = 0.5f,
            streamResponses = true
        )
        val history = listOf(ChatMessage(role = MessageRole.USER, content = "嗨"))

        val deltas = client.streamChat(settings, history).toList()

        assertTrue(deltas.contains(StreamDelta.Reasoning("先分析問題")))
        assertTrue(deltas.contains(StreamDelta.Content("你好，")))
        assertTrue(deltas.contains(StreamDelta.Content("世界！")))
        assertTrue(
            deltas.contains(
                StreamDelta.Usage(
                    TokenUsage(
                        promptTokens = 120,
                        completionTokens = 45,
                        totalTokens = 165,
                        reasoningTokens = 18,
                        cachedTokens = 64
                    )
                )
            )
        )
        assertEquals(StreamDelta.Done, deltas.last())

        val recorded = server.takeRequest()
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer sk-test-123", recorded.getHeader("Authorization"))
        val requestBody = recorded.body.readUtf8()
        assertTrue(requestBody.contains("\"role\":\"system\""))
        assertTrue(requestBody.contains("\"include_usage\":true"))
    }

    @Test
    fun retriesWithoutStreamOptionsWhenProxyRejectsIt() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"error":{"message":"Unrecognized request argument supplied: stream_options"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"相容成功\"}}]}\n\ndata: [DONE]\n")
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1").toString(),
            apiKey = "sk-proxy",
            model = "legacy-model",
            streamResponses = true
        )

        val deltas = client.streamChat(
            settings,
            listOf(ChatMessage(role = MessageRole.USER, content = "hi"))
        ).toList()

        assertTrue(deltas.contains(StreamDelta.Content("相容成功")))
        assertEquals(2, server.requestCount)
        val firstBody = server.takeRequest().body.readUtf8()
        val secondBody = server.takeRequest().body.readUtf8()
        assertTrue(firstBody.contains("stream_options"))
        assertFalse(secondBody.contains("stream_options"))
    }

    @Test
    fun handlesNonStreamingJsonAndOmitsBlankAuthForLocalhost() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"model":"llama3.2","choices":[{"message":{"content":"本地回覆成功"},"finish_reason":"stop"}],"usage":{"prompt_tokens":12,"completion_tokens":8,"total_tokens":20}}""")
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1").toString(),
            apiKey = "",
            model = "llama3.2",
            streamResponses = false
        )

        val deltas = client.streamChat(
            settings,
            listOf(ChatMessage(role = MessageRole.USER, content = "測試"))
        ).toList()

        assertTrue(deltas.contains(StreamDelta.Content("本地回覆成功")))
        assertTrue(deltas.contains(StreamDelta.Usage(TokenUsage(12, 8, 20))))

        val recorded = server.takeRequest()
        assertNull(recorded.getHeader("Authorization"))
        assertFalse(recorded.body.readUtf8().contains("stream_options"))
    }

    @Test
    fun mapsHttp401ErrorDetail() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"error":{"message":"Incorrect API key provided"}}""")
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1").toString(),
            apiKey = "bad-key",
            model = "gpt-4o-mini"
        )

        val result = runCatching {
            client.streamChat(
                settings,
                listOf(ChatMessage(role = MessageRole.USER, content = "Hi"))
            ).toList()
        }

        assertTrue(result.isFailure)
        val err = result.exceptionOrNull() as LlmApiException
        assertEquals(401, err.httpCode)
        assertTrue(err.message!!.contains("HTTP 401"))
        assertTrue(err.message!!.contains("Incorrect API key provided"))
    }

    @Test
    fun sendsReasoningEffortAndFallsBackOnHttp400() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"error":{"message":"Unsupported parameter: reasoning_effort"}}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"降級成功\"}}]}\n\ndata: [DONE]\n")
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1").toString(),
            apiKey = "sk-test",
            model = "gpt-4o-mini",
            streamResponses = true,
            thinkingEffort = ThinkingEffort.HIGH
        )

        val deltas = client.streamChat(
            settings,
            listOf(ChatMessage(role = MessageRole.USER, content = "hi"))
        ).toList()

        assertTrue(deltas.contains(StreamDelta.Content("降級成功")))
        assertEquals(2, server.requestCount)
        val firstBody = server.takeRequest().body.readUtf8()
        val secondBody = server.takeRequest().body.readUtf8()
        assertTrue(firstBody.contains("\"reasoning_effort\":\"high\""))
        assertFalse(secondBody.contains("reasoning_effort"))
    }

    @Test
    fun testConnectionReturnsSortedModels() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"data":[{"id":"gpt-4o"},{"id":"gpt-4o-mini"},{"id":"gpt-4o"}]}""")
        )

        val settings = LlmSettings.single(
            baseUrl = server.url("/v1").toString(),
            apiKey = "sk-ok",
            model = "gpt-4o-mini"
        )

        val result = client.testConnection(settings)
        assertTrue(result.isSuccess)
        val check = result.getOrThrow()
        assertEquals(listOf("gpt-4o", "gpt-4o-mini"), check.models)
        assertTrue(check.summary.contains("2"))
    }
}
