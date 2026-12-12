package com.pocketllm.chat.data.remote

import com.pocketllm.chat.data.model.ApiProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiEndpointResolverTest {

    @Test
    fun resolvesStandardOpenAiBaseUrl() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ApiEndpointResolver.chatCompletionsUrl("https://api.openai.com/v1")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ApiEndpointResolver.chatCompletionsUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            ApiEndpointResolver.chatCompletionsUrl("api.openai.com")
        )
    }

    @Test
    fun resolvesGeminiOpenAiCompatibleAndNativeUrls() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            ApiEndpointResolver.chatCompletionsUrl("https://generativelanguage.googleapis.com/v1beta/openai")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            ApiEndpointResolver.geminiGenerateUrl(
                "https://generativelanguage.googleapis.com/v1beta",
                "models/gemini-2.5-flash",
                stream = true
            )
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models",
            ApiEndpointResolver.geminiModelsUrl("https://generativelanguage.googleapis.com")
        )
    }

    @Test
    fun resolvesAnthropicUrls() {
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ApiEndpointResolver.anthropicMessagesUrl("https://api.anthropic.com")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ApiEndpointResolver.anthropicMessagesUrl("https://api.anthropic.com/v1")
        )
        assertEquals(
            "https://api.anthropic.com/v1/models",
            ApiEndpointResolver.anthropicModelsUrl("https://api.anthropic.com/v1/messages")
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            ApiEndpointResolver.previewEndpoint(ApiProtocol.ANTHROPIC, "api.anthropic.com", "claude-sonnet-4-5")
        )
    }

    @Test
    fun keepsFullEndpointUnchanged() {
        val full = "https://proxy.example.com/custom/chat/completions"
        assertEquals(full, ApiEndpointResolver.chatCompletionsUrl(full))
        assertEquals("https://proxy.example.com/custom/models", ApiEndpointResolver.modelsUrl(full))
    }

    @Test
    fun resolvesLocalOllamaWithoutScheme() {
        assertEquals(
            "http://10.0.2.2:11434/v1/chat/completions",
            ApiEndpointResolver.chatCompletionsUrl("10.0.2.2:11434/v1")
        )
        assertTrue(ApiEndpointResolver.isLocalEndpoint("10.0.2.2:11434/v1"))
        assertTrue(ApiEndpointResolver.isLocalEndpoint("http://192.168.1.50:11434/v1"))
        assertTrue(ApiEndpointResolver.isLocalEndpoint("http://localhost:11434/v1"))
        assertFalse(ApiEndpointResolver.isLocalEndpoint("https://api.openai.com/v1"))
    }
}
