package com.pocketllm.chat.data.remote

import com.pocketllm.chat.data.model.ChatMessage
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.MessageRole
import com.pocketllm.chat.data.model.ThinkingEffort
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Native Anthropic Messages API client (`/v1/messages`, SSE streaming, thinking blocks,
 * prompt cache & token usage reporting).
 */
class AnthropicClient(
    private val httpClient: OkHttpClient = OpenAiCompatClient.defaultHttpClient(),
    private val json: Json = OpenAiCompatClient.defaultJson
) : LlmClient {

    override fun streamChat(settings: LlmSettings, history: List<ChatMessage>): Flow<StreamDelta> = flow {
        val provider = settings.activeProvider
        val base = ApiEndpointResolver.normalizeBaseUrl(provider.baseUrl)
        if (base.isEmpty()) throw LlmApiException("請先在設定中填寫 Anthropic Base URL。")
        if (provider.model.isBlank()) throw LlmApiException("請先在設定中指定 Claude 模型名稱。")
        if (provider.apiKey.isBlank() && !ApiEndpointResolver.isLocalEndpoint(base)) {
            throw LlmApiException("尚未設定 Anthropic API Key。")
        }

        val endpoint = ApiEndpointResolver.anthropicMessagesUrl(base)
        val messages = buildMessages(history)
        if (messages.isEmpty()) throw LlmApiException("沒有可送出的對話訊息。")

        var includeThinking = settings.thinkingEffort != ThinkingEffort.AUTO
        var activeCall = newMessageCall(
            endpoint = endpoint,
            settings = settings,
            messages = messages,
            includeThinking = includeThinking
        )
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) activeCall.cancel()
        }

        try {
            var response = executeCall(activeCall)

            if (!response.isSuccessful && response.code == 400 && includeThinking) {
                val errBody = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                response.close()
                if (looksLikeThinkingRejection(errBody)) {
                    includeThinking = false
                    activeCall = newMessageCall(
                        endpoint = endpoint,
                        settings = settings,
                        messages = messages,
                        includeThinking = false
                    )
                    response = executeCall(activeCall)
                } else {
                    throw mapHttpError(400, errBody)
                }
            }

            response.use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                    throw mapHttpError(resp.code, errBody)
                }

                val body = resp.body ?: throw LlmApiException("伺服器回傳空內容。")
                val contentType = resp.header("Content-Type").orEmpty().lowercase()

                if (!settings.streamResponses || contentType.contains("application/json")) {
                    emitNonStreaming(body.string()) { emit(it) }
                    emit(StreamDelta.Done)
                } else {
                    var inputTokens: Int? = null
                    var outputTokens: Int? = null
                    var cacheReadTokens: Int? = null

                    val source = body.source()
                    while (!source.exhausted()) {
                        currentCoroutineContext().ensureActive()
                        val line = try {
                            source.readUtf8Line()
                        } catch (e: IOException) {
                            if (activeCall.isCanceled()) throw CancellationException("Stream canceled", e)
                            throw mapNetworkException(e)
                        } ?: break

                        val trimmed = line.trim()
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") continue

                        val event = runCatching {
                            json.decodeFromString<AnthropicStreamEvent>(data)
                        }.getOrNull() ?: continue

                        when (event.type) {
                            "message_start" -> {
                                event.message?.model?.let { emit(StreamDelta.Meta(model = it)) }
                                event.message?.usage?.let { u ->
                                    inputTokens = u.inputTokens ?: inputTokens
                                    outputTokens = u.outputTokens ?: outputTokens
                                    cacheReadTokens = u.cacheReadInputTokens ?: cacheReadTokens
                                }
                            }
                            "content_block_delta" -> {
                                val delta = event.delta
                                when (delta?.type) {
                                    "text_delta" -> delta.text?.takeIf { it.isNotEmpty() }?.let {
                                        emit(StreamDelta.Content(it))
                                    }
                                    "thinking_delta" -> delta.thinking?.takeIf { it.isNotEmpty() }?.let {
                                        emit(StreamDelta.Reasoning(it))
                                    }
                                }
                            }
                            "message_delta" -> {
                                event.delta?.stopReason?.let { emit(StreamDelta.Meta(finishReason = normalizeStopReason(it))) }
                                event.usage?.let { u ->
                                    outputTokens = u.outputTokens ?: outputTokens
                                    inputTokens = u.inputTokens ?: inputTokens
                                    cacheReadTokens = u.cacheReadInputTokens ?: cacheReadTokens
                                }
                            }
                            "error" -> {
                                val msg = event.error?.message ?: "Anthropic 串流回應發生錯誤"
                                throw LlmApiException(msg)
                            }
                        }
                    }

                    if (inputTokens != null || outputTokens != null) {
                        val total = (inputTokens ?: 0) + (outputTokens ?: 0)
                        emit(
                            StreamDelta.Usage(
                                TokenUsage(
                                    promptTokens = inputTokens,
                                    completionTokens = outputTokens,
                                    totalTokens = total.takeIf { it > 0 },
                                    cachedTokens = cacheReadTokens?.takeIf { it > 0 }
                                )
                            )
                        )
                    }
                    emit(StreamDelta.Done)
                }
            }
        } finally {
            cancelHandle.dispose()
            if (!activeCall.isCanceled()) activeCall.cancel()
        }
    }.flowOn(Dispatchers.IO)

    private fun newMessageCall(
        endpoint: String,
        settings: LlmSettings,
        messages: List<AnthropicApiMessage>,
        includeThinking: Boolean
    ): okhttp3.Call {
        val provider = settings.activeProvider
        val effort = settings.thinkingEffort
        val thinkingConfig = if (includeThinking) {
            when (effort) {
                ThinkingEffort.AUTO -> null
                ThinkingEffort.OFF -> AnthropicThinkingConfig(type = "disabled")
                ThinkingEffort.LOW, ThinkingEffort.MEDIUM, ThinkingEffort.HIGH ->
                    AnthropicThinkingConfig(
                        type = "enabled",
                        budgetTokens = effort.anthropicBudgetTokens
                    )
            }
        } else {
            null
        }
        val thinkingEnabled = thinkingConfig?.type == "enabled"
        val budget = thinkingConfig?.budgetTokens ?: 0
        val maxTokens = if (thinkingEnabled) maxOf(4096, budget + 4096) else 4096
        // Anthropic rejects non-1.0 temperature when extended thinking is enabled
        val temperature = if (thinkingEnabled) null else settings.temperature.coerceIn(0f, 1f).toDouble()

        val payload = AnthropicRequest(
            model = provider.model.trim(),
            maxTokens = maxTokens,
            system = settings.systemPrompt.trim().takeIf { it.isNotEmpty() },
            messages = messages,
            temperature = temperature,
            stream = settings.streamResponses,
            thinking = thinkingConfig
        )

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .header("anthropic-version", ANTHROPIC_VERSION)
            .header("Accept", if (settings.streamResponses) "text/event-stream" else "application/json")
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))

        if (provider.apiKey.isNotBlank()) {
            requestBuilder.header("x-api-key", provider.apiKey.trim())
        }
        return httpClient.newCall(requestBuilder.build())
    }

    private fun executeCall(call: okhttp3.Call): okhttp3.Response {
        return try {
            call.execute()
        } catch (e: IOException) {
            if (call.isCanceled()) throw CancellationException("Request canceled", e)
            throw mapNetworkException(e)
        }
    }

    private fun looksLikeThinkingRejection(errorBody: String): Boolean {
        val lower = errorBody.lowercase()
        return lower.contains("thinking") ||
            lower.contains("budget_tokens") ||
            lower.contains("extra_forbidden")
    }

    override suspend fun fetchModels(settings: LlmSettings): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val provider = settings.activeProvider
            val endpoint = ApiEndpointResolver.anthropicModelsUrl(provider.baseUrl)
            val requestBuilder = Request.Builder()
                .url(endpoint)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .header("Accept", "application/json")
                .get()

            if (provider.apiKey.isNotBlank()) {
                requestBuilder.header("x-api-key", provider.apiKey.trim())
            }

            val response = try {
                httpClient.newCall(requestBuilder.build()).execute()
            } catch (e: IOException) {
                throw mapNetworkException(e)
            }

            response.use { resp ->
                val raw = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                if (!resp.isSuccessful) throw mapHttpError(resp.code, raw)
                val parsed = runCatching {
                    json.decodeFromString<ModelsListResponse>(raw)
                }.getOrElse {
                    throw LlmApiException("無法解析 Anthropic 模型列表。")
                }
                parsed.data.map { it.id.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
            }
        }
    }

    override suspend fun testConnection(settings: LlmSettings): Result<ConnectionCheckResult> {
        val provider = settings.activeProvider
        val base = ApiEndpointResolver.normalizeBaseUrl(provider.baseUrl)
        if (base.isEmpty()) return Result.failure(LlmApiException("請先填寫 API Base URL。"))
        if (provider.apiKey.isBlank() && !ApiEndpointResolver.isLocalEndpoint(base)) {
            return Result.failure(LlmApiException("此遠端端點需要填寫 Anthropic API Key。"))
        }
        return fetchModels(settings).map { models ->
            val summary = if (models.isEmpty()) {
                "連線成功（伺服器未回傳模型列表）"
            } else {
                "連線成功，共偵測到 ${models.size} 個可用模型"
            }
            ConnectionCheckResult(summary = summary, models = models)
        }
    }

    private suspend fun emitNonStreaming(raw: String, emit: suspend (StreamDelta) -> Unit) {
        val parsed = runCatching {
            json.decodeFromString<AnthropicMessageResponse>(raw)
        }.getOrElse { e ->
            throw LlmApiException("Anthropic 回應解析失敗：${e.message}", cause = e)
        }

        emit(StreamDelta.Meta(model = parsed.model, finishReason = normalizeStopReason(parsed.stopReason)))
        parsed.content.forEach { block ->
            when (block.type) {
                "thinking" -> block.thinking?.takeIf { it.isNotEmpty() }?.let { emit(StreamDelta.Reasoning(it)) }
                "text" -> block.text?.takeIf { it.isNotEmpty() }?.let { emit(StreamDelta.Content(it)) }
            }
        }
        parsed.usage?.let { u ->
            val total = listOfNotNull(u.inputTokens, u.outputTokens).takeIf { it.isNotEmpty() }?.sum()
            emit(
                StreamDelta.Usage(
                    TokenUsage(
                        promptTokens = u.inputTokens,
                        completionTokens = u.outputTokens,
                        totalTokens = total,
                        cachedTokens = u.cacheReadInputTokens?.takeIf { it > 0 }
                    )
                )
            )
        }
    }

    private fun buildMessages(history: List<ChatMessage>): List<AnthropicApiMessage> {
        val merged = mutableListOf<AnthropicApiMessage>()
        history.filter { !it.isError && it.content.isNotBlank() && it.role != MessageRole.SYSTEM }.forEach { msg ->
            val role = if (msg.role == MessageRole.USER) "user" else "assistant"
            val last = merged.lastOrNull()
            if (last != null && last.role == role) {
                merged[merged.lastIndex] = last.copy(content = "${last.content}\n\n${msg.content}")
            } else {
                merged.add(AnthropicApiMessage(role = role, content = msg.content))
            }
        }
        return merged
    }

    private fun normalizeStopReason(reason: String?): String? = when (reason) {
        "end_turn", "stop_sequence" -> "stop"
        "max_tokens" -> "length"
        else -> reason
    }

    private fun mapHttpError(code: Int, rawBody: String): LlmApiException {
        val detail = runCatching {
            json.decodeFromString<ApiErrorEnvelope>(rawBody).error?.message
        }.getOrNull()?.takeIf { it.isNotBlank() }

        val base = when (code) {
            401 -> "Anthropic API Key 無效（HTTP 401）"
            403 -> "沒有存取權限（HTTP 403）"
            404 -> "找不到端點或模型（HTTP 404）"
            429 -> "速率限制或額度不足（HTTP 429）"
            in 500..599 -> "Anthropic 伺服器暫時異常（HTTP $code）"
            else -> "Anthropic 請求失敗（HTTP $code）"
        }
        return LlmApiException(if (detail != null) "$base\n$detail" else base, httpCode = code)
    }

    private fun mapNetworkException(e: IOException): LlmApiException = when (e) {
        is UnknownHostException -> LlmApiException("無法解析伺服器位址，請檢查網路與 Base URL。", cause = e)
        is ConnectException -> LlmApiException("無法連線至伺服器。", cause = e)
        is SocketTimeoutException -> LlmApiException("連線逾時，模型回應過久或網路不穩。", cause = e)
        else -> LlmApiException("網路錯誤：${e.localizedMessage ?: e.javaClass.simpleName}", cause = e)
    }

    companion object {
        private const val ANTHROPIC_VERSION = "2023-06-01"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

@Serializable
private data class AnthropicThinkingConfig(
    val type: String,
    @SerialName("budget_tokens") val budgetTokens: Int? = null
)

@Serializable
private data class AnthropicRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    val system: String? = null,
    val messages: List<AnthropicApiMessage>,
    val temperature: Double? = null,
    val stream: Boolean,
    val thinking: AnthropicThinkingConfig? = null
)

@Serializable
private data class AnthropicApiMessage(
    val role: String,
    val content: String
)

@Serializable
private data class AnthropicStreamEvent(
    val type: String? = null,
    val message: AnthropicStartMessage? = null,
    val delta: AnthropicEventDelta? = null,
    val usage: AnthropicUsageDto? = null,
    val error: ApiErrorBody? = null
)

@Serializable
private data class AnthropicStartMessage(
    val model: String? = null,
    val usage: AnthropicUsageDto? = null
)

@Serializable
private data class AnthropicEventDelta(
    val type: String? = null,
    val text: String? = null,
    val thinking: String? = null,
    @SerialName("stop_reason") val stopReason: String? = null
)

@Serializable
private data class AnthropicMessageResponse(
    val model: String? = null,
    val content: List<AnthropicContentBlock> = emptyList(),
    @SerialName("stop_reason") val stopReason: String? = null,
    val usage: AnthropicUsageDto? = null
)

@Serializable
private data class AnthropicContentBlock(
    val type: String? = null,
    val text: String? = null,
    val thinking: String? = null
)

@Serializable
private data class AnthropicUsageDto(
    @SerialName("input_tokens") val inputTokens: Int? = null,
    @SerialName("output_tokens") val outputTokens: Int? = null,
    @SerialName("cache_read_input_tokens") val cacheReadInputTokens: Int? = null
)
