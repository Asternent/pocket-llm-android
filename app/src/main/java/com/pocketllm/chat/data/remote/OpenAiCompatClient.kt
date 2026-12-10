package com.pocketllm.chat.data.remote

import com.pocketllm.chat.data.model.ChatMessage
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.MessageRole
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
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

data class TokenUsage(
    val promptTokens: Int?,
    val completionTokens: Int?,
    val totalTokens: Int?,
    val reasoningTokens: Int? = null,
    val cachedTokens: Int? = null
)

sealed interface StreamDelta {
    data class Content(val text: String) : StreamDelta
    data class Reasoning(val text: String) : StreamDelta
    data class Usage(val usage: TokenUsage) : StreamDelta
    data class Meta(val model: String? = null, val finishReason: String? = null) : StreamDelta
    data object Done : StreamDelta
}

class LlmApiException(
    message: String,
    val httpCode: Int? = null,
    cause: Throwable? = null
) : Exception(message, cause)

data class ConnectionCheckResult(
    val summary: String,
    val models: List<String>
)

interface LlmClient {
    fun streamChat(settings: LlmSettings, history: List<ChatMessage>): Flow<StreamDelta>
    suspend fun fetchModels(settings: LlmSettings): Result<List<String>>
    suspend fun testConnection(settings: LlmSettings): Result<ConnectionCheckResult>
}

class OpenAiCompatClient(
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val json: Json = defaultJson
) : LlmClient {

    override fun streamChat(settings: LlmSettings, history: List<ChatMessage>): Flow<StreamDelta> = flow {
        validateSettings(settings)

        val provider = settings.activeProvider
        val endpoint = ApiEndpointResolver.chatCompletionsUrl(provider.baseUrl)
        val apiMessages = buildApiMessages(settings.systemPrompt, history)

        var includeStreamUsage = settings.streamResponses
        var includeReasoningEffort = settings.thinkingEffort.openAiValue != null

        var activeCall = newChatCall(
            endpoint = endpoint,
            settings = settings,
            apiMessages = apiMessages,
            includeStreamUsage = includeStreamUsage,
            includeReasoningEffort = includeReasoningEffort
        )
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) {
                activeCall.cancel()
            }
        }

        try {
            var response = executeCall(activeCall)

            // Graceful fallback for models/proxies that reject `stream_options` or `reasoning_effort`
            var retriesLeft = 2
            while (!response.isSuccessful && response.code == 400 && retriesLeft > 0) {
                val errBody = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                val dropStreamOpts = includeStreamUsage && looksLikeStreamOptionsRejection(errBody)
                val dropReasoning = includeReasoningEffort && looksLikeReasoningRejection(errBody)
                if (!dropStreamOpts && !dropReasoning) {
                    response.close()
                    throw mapHttpError(400, errBody)
                }
                response.close()
                if (dropStreamOpts) includeStreamUsage = false
                if (dropReasoning) includeReasoningEffort = false
                retriesLeft--
                activeCall = newChatCall(
                    endpoint = endpoint,
                    settings = settings,
                    apiMessages = apiMessages,
                    includeStreamUsage = includeStreamUsage,
                    includeReasoningEffort = includeReasoningEffort
                )
                response = executeCall(activeCall)
            }

            response.use { resp ->
                if (!resp.isSuccessful) {
                    val errorBody = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                    throw mapHttpError(resp.code, errorBody)
                }

                val body = resp.body ?: throw LlmApiException("伺服器回傳空內容，請確認端點設定。")
                val contentType = resp.header("Content-Type").orEmpty().lowercase()

                if (!settings.streamResponses || contentType.contains("application/json")) {
                    val raw = body.string()
                    emitNonStreamingResponse(raw) { delta -> emit(delta) }
                    emit(StreamDelta.Done)
                } else {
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
                        if (trimmed.isEmpty() || trimmed.startsWith(":")) continue

                        if (trimmed.startsWith("data:")) {
                            val data = trimmed.removePrefix("data:").trim()
                            if (data == "[DONE]") {
                                break
                            }
                            if (data.isNotEmpty()) {
                                parseSseChunk(data).forEach { emit(it) }
                            }
                        } else if (trimmed.startsWith("{")) {
                            // Some OpenAI-compatible servers return plain JSON without SSE headers
                            emitNonStreamingResponse(trimmed) { delta -> emit(delta) }
                            break
                        }
                    }
                    emit(StreamDelta.Done)
                }
            }
        } finally {
            cancelHandle.dispose()
            if (!activeCall.isCanceled()) {
                activeCall.cancel()
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun newChatCall(
        endpoint: String,
        settings: LlmSettings,
        apiMessages: List<ApiMessage>,
        includeStreamUsage: Boolean,
        includeReasoningEffort: Boolean
    ): okhttp3.Call {
        val provider = settings.activeProvider
        val payload = ChatCompletionRequest(
            model = provider.model.trim(),
            messages = apiMessages,
            temperature = settings.temperature.toDouble(),
            stream = settings.streamResponses,
            streamOptions = if (includeStreamUsage) StreamOptions(includeUsage = true) else null,
            reasoningEffort = if (includeReasoningEffort) settings.thinkingEffort.openAiValue else null
        )

        val bodyJson = json.encodeToString(payload)
        val requestBuilder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .header("Accept", if (settings.streamResponses) "text/event-stream" else "application/json")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))

        if (provider.apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer ${provider.apiKey.trim()}")
        }
        return httpClient.newCall(requestBuilder.build())
    }

    private fun executeCall(call: okhttp3.Call): Response {
        return try {
            call.execute()
        } catch (e: IOException) {
            if (call.isCanceled()) throw CancellationException("Request canceled", e)
            throw mapNetworkException(e)
        }
    }

    private fun looksLikeStreamOptionsRejection(errorBody: String): Boolean {
        val lower = errorBody.lowercase()
        return lower.contains("stream_options") ||
            lower.contains("include_usage") ||
            lower.contains("extra_forbidden")
    }

    private fun looksLikeReasoningRejection(errorBody: String): Boolean {
        val lower = errorBody.lowercase()
        return lower.contains("reasoning_effort") ||
            lower.contains("reasoning") ||
            lower.contains("thinking") ||
            lower.contains("extra_forbidden") ||
            lower.contains("unrecognized")
    }

    override suspend fun fetchModels(settings: LlmSettings): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val provider = settings.activeProvider
            val endpoint = ApiEndpointResolver.modelsUrl(provider.baseUrl)
            val requestBuilder = Request.Builder()
                .url(endpoint)
                .header("Accept", "application/json")
                .get()

            if (provider.apiKey.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer ${provider.apiKey.trim()}")
            }

            val response = try {
                httpClient.newCall(requestBuilder.build()).execute()
            } catch (e: IOException) {
                throw mapNetworkException(e)
            }

            response.use { resp ->
                val raw = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                if (!resp.isSuccessful) {
                    throw mapHttpError(resp.code, raw)
                }
                val parsed = runCatching {
                    json.decodeFromString<ModelsListResponse>(raw)
                }.getOrElse {
                    throw LlmApiException("無法解析模型清單格式，請確認伺服器支援 /models 端點。")
                }
                parsed.data
                    .map { it.id.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .sorted()
            }
        }
    }

    override suspend fun testConnection(settings: LlmSettings): Result<ConnectionCheckResult> {
        val provider = settings.activeProvider
        val base = ApiEndpointResolver.normalizeBaseUrl(provider.baseUrl)
        if (base.isEmpty()) {
            return Result.failure(LlmApiException("請先填寫 API Base URL。"))
        }
        if (provider.apiKey.isBlank() && !ApiEndpointResolver.isLocalEndpoint(base)) {
            return Result.failure(LlmApiException("此遠端端點需要填寫 API Key。"))
        }

        val modelsResult = fetchModels(settings)
        return modelsResult.fold(
            onSuccess = { models ->
                val summary = if (models.isEmpty()) {
                    "連線成功（伺服器未回傳模型列表，請手動輸入模型名稱）"
                } else {
                    "連線成功，共偵測到 ${models.size} 個可用模型"
                }
                Result.success(ConnectionCheckResult(summary = summary, models = models))
            },
            onFailure = { err ->
                Result.failure(err)
            }
        )
    }

    private fun validateSettings(settings: LlmSettings) {
        val provider = settings.activeProvider
        val base = ApiEndpointResolver.normalizeBaseUrl(provider.baseUrl)
        if (base.isEmpty()) {
            throw LlmApiException("請先在設定中填寫 API Base URL。")
        }
        if (provider.model.isBlank()) {
            throw LlmApiException("請先在設定中指定模型名稱（例如 gpt-4o-mini）。")
        }
        if (provider.apiKey.isBlank() && !ApiEndpointResolver.isLocalEndpoint(base)) {
            throw LlmApiException("尚未設定 API Key，請點選右上角設定填入後再試。")
        }
    }

    internal fun buildApiMessages(
        systemPrompt: String,
        history: List<ChatMessage>
    ): List<ApiMessage> {
        val result = mutableListOf<ApiMessage>()
        if (systemPrompt.isNotBlank()) {
            result.add(ApiMessage(role = MessageRole.SYSTEM.apiValue, content = systemPrompt.trim()))
        }
        history
            .filter { !it.isError && it.content.isNotBlank() }
            .forEach { msg ->
                result.add(ApiMessage(role = msg.role.apiValue, content = msg.content))
            }
        return result
    }

    internal fun parseSseChunk(dataJson: String): List<StreamDelta> {
        val chunk = runCatching {
            json.decodeFromString<ChatCompletionChunk>(dataJson)
        }.getOrNull() ?: return emptyList()

        val deltas = mutableListOf<StreamDelta>()
        var finishReason: String? = null

        chunk.choices.forEach { choice ->
            if (!choice.finishReason.isNullOrBlank()) {
                finishReason = choice.finishReason
            }
            val reasoning = choice.delta?.reasoningContent ?: choice.delta?.reasoning
            if (!reasoning.isNullOrEmpty()) {
                deltas.add(StreamDelta.Reasoning(reasoning))
            }
            val content = choice.delta?.content
            if (!content.isNullOrEmpty()) {
                deltas.add(StreamDelta.Content(content))
            }
        }

        if (!chunk.model.isNullOrBlank() || finishReason != null) {
            deltas.add(StreamDelta.Meta(model = chunk.model, finishReason = finishReason))
        }

        chunk.usage?.toDomain()?.let { usage ->
            deltas.add(StreamDelta.Usage(usage))
        }

        return deltas
    }

    private suspend fun emitNonStreamingResponse(
        rawJson: String,
        emit: suspend (StreamDelta) -> Unit
    ) {
        val parsed = runCatching {
            json.decodeFromString<ChatCompletionResponse>(rawJson)
        }.getOrElse { e ->
            throw LlmApiException("回應格式解析失敗：${e.message ?: "非預期的 JSON 格式"}", cause = e)
        }

        val firstChoice = parsed.choices.firstOrNull()
        val firstMessage = firstChoice?.message
            ?: throw LlmApiException("伺服器未回傳任何回覆內容。")

        if (!parsed.model.isNullOrBlank() || !firstChoice.finishReason.isNullOrBlank()) {
            emit(StreamDelta.Meta(model = parsed.model, finishReason = firstChoice.finishReason))
        }

        val reasoning = firstMessage.reasoningContent ?: firstMessage.reasoning
        if (!reasoning.isNullOrEmpty()) {
            emit(StreamDelta.Reasoning(reasoning))
        }
        if (!firstMessage.content.isNullOrEmpty()) {
            emit(StreamDelta.Content(firstMessage.content))
        }

        parsed.usage?.toDomain()?.let { usage ->
            emit(StreamDelta.Usage(usage))
        }
    }

    private fun mapHttpError(code: Int, rawBody: String): LlmApiException {
        val apiDetail = runCatching {
            json.decodeFromString<ApiErrorEnvelope>(rawBody).error?.message
        }.getOrNull()?.takeIf { it.isNotBlank() }

        val friendly = when (code) {
            400 -> "請求參數無效（HTTP 400）"
            401 -> "API Key 無效或已過期（HTTP 401），請檢查設定"
            403 -> "沒有存取此模型的權限（HTTP 403）"
            404 -> "找不到 API 路徑或模型名稱（HTTP 404），請檢查 Base URL 與模型 ID"
            429 -> "請求過於頻繁或額度不足（HTTP 429），請稍後再試"
            in 500..599 -> "模型伺服器暫時異常（HTTP $code），請稍後再試"
            else -> "API 請求失敗（HTTP $code）"
        }

        val fullMessage = if (apiDetail != null) "$friendly\n$apiDetail" else friendly
        return LlmApiException(fullMessage, httpCode = code)
    }

    private fun mapNetworkException(e: IOException): LlmApiException {
        val message = when (e) {
            is UnknownHostException -> "無法解析伺服器位址，請確認網路連線與 Base URL 是否正確。"
            is ConnectException -> "無法連線至伺服器，請確認服務已啟動且位址可連線。"
            is SocketTimeoutException -> "連線逾時，模型回應時間過長或網路不穩定。"
            else -> "網路連線錯誤：${e.localizedMessage ?: e.javaClass.simpleName}"
        }
        return LlmApiException(message, cause = e)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val defaultJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}

@Serializable
internal data class StreamOptions(
    @SerialName("include_usage")
    val includeUsage: Boolean
)

@Serializable
internal data class ChatCompletionRequest(
    val model: String,
    val messages: List<ApiMessage>,
    val temperature: Double,
    val stream: Boolean,
    @SerialName("stream_options")
    val streamOptions: StreamOptions? = null,
    @SerialName("reasoning_effort")
    val reasoningEffort: String? = null
)

@Serializable
internal data class ApiMessage(
    val role: String,
    val content: String
)

@Serializable
internal data class ChatCompletionChunk(
    val model: String? = null,
    val choices: List<ChunkChoice> = emptyList(),
    val usage: UsageDto? = null
)

@Serializable
internal data class ChunkChoice(
    val delta: ChunkDelta? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null
)

@Serializable
internal data class ChunkDelta(
    val content: String? = null,
    @SerialName("reasoning_content")
    val reasoningContent: String? = null,
    val reasoning: String? = null
)

@Serializable
internal data class ChatCompletionResponse(
    val model: String? = null,
    val choices: List<ResponseChoice> = emptyList(),
    val usage: UsageDto? = null
)

@Serializable
internal data class ResponseChoice(
    val message: ResponseMessage? = null,
    @SerialName("finish_reason")
    val finishReason: String? = null
)

@Serializable
internal data class ResponseMessage(
    val content: String? = null,
    @SerialName("reasoning_content")
    val reasoningContent: String? = null,
    val reasoning: String? = null
)

@Serializable
internal data class UsageDto(
    @SerialName("prompt_tokens")
    val promptTokens: Int? = null,
    @SerialName("completion_tokens")
    val completionTokens: Int? = null,
    @SerialName("total_tokens")
    val totalTokens: Int? = null,
    @SerialName("prompt_cache_hit_tokens")
    val promptCacheHitTokens: Int? = null,
    @SerialName("prompt_tokens_details")
    val promptTokensDetails: PromptTokensDetailsDto? = null,
    @SerialName("completion_tokens_details")
    val completionTokensDetails: CompletionTokensDetailsDto? = null
) {
    fun toDomain(): TokenUsage? {
        if (promptTokens == null && completionTokens == null && totalTokens == null) return null
        val cached = promptTokensDetails?.cachedTokens ?: promptCacheHitTokens
        val reasoning = completionTokensDetails?.reasoningTokens
        return TokenUsage(
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            totalTokens = totalTokens,
            reasoningTokens = reasoning?.takeIf { it > 0 },
            cachedTokens = cached?.takeIf { it > 0 }
        )
    }
}

@Serializable
internal data class PromptTokensDetailsDto(
    @SerialName("cached_tokens")
    val cachedTokens: Int? = null
)

@Serializable
internal data class CompletionTokensDetailsDto(
    @SerialName("reasoning_tokens")
    val reasoningTokens: Int? = null
)

@Serializable
internal data class ModelsListResponse(
    val data: List<ModelItem> = emptyList()
)

@Serializable
internal data class ModelItem(
    val id: String
)

@Serializable
internal data class ApiErrorEnvelope(
    val error: ApiErrorBody? = null
)

@Serializable
internal data class ApiErrorBody(
    val message: String? = null
)
