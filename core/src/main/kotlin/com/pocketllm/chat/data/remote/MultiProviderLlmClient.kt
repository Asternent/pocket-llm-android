package com.pocketllm.chat.data.remote

import com.pocketllm.chat.data.model.ApiProtocol
import com.pocketllm.chat.data.model.ChatMessage
import com.pocketllm.chat.data.model.LlmSettings
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient

/** Routes requests to the appropriate protocol client based on the active provider config. */
class MultiProviderLlmClient(
    httpClient: OkHttpClient = OpenAiCompatClient.defaultHttpClient(),
    private val openAiClient: LlmClient = OpenAiCompatClient(httpClient),
    private val anthropicClient: LlmClient = AnthropicClient(httpClient),
    private val geminiClient: LlmClient = GeminiNativeClient(httpClient)
) : LlmClient {

    private fun delegateFor(settings: LlmSettings): LlmClient = when (settings.activeProvider.protocol) {
        ApiProtocol.OPENAI_COMPAT -> openAiClient
        ApiProtocol.ANTHROPIC -> anthropicClient
        ApiProtocol.GEMINI -> geminiClient
    }

    override fun streamChat(settings: LlmSettings, history: List<ChatMessage>): Flow<StreamDelta> =
        delegateFor(settings).streamChat(settings, history)

    override suspend fun fetchModels(settings: LlmSettings): Result<List<String>> =
        delegateFor(settings).fetchModels(settings)

    override suspend fun testConnection(settings: LlmSettings): Result<ConnectionCheckResult> =
        delegateFor(settings).testConnection(settings)
}
