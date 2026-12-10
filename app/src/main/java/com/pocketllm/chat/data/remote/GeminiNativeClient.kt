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
 * Native Google Gemini API client (`streamGenerateContent?alt=sse` / `generateContent`),
 * supporting native thought parts and `usageMetadata` (prompt, candidates, thoughts, cache).
 */
class GeminiNativeClient(
    private val httpClient: OkHttpClient = OpenAiCompatClient.defaultHttpClient(),
    private val json: Json = OpenAiCompatClient.defaultJson
) : LlmClient {

    override fun streamChat(settings: LlmSettings, history: List<ChatMessage>): Flow<StreamDelta> = flow {
        val provider = settings.activeProvider
        val base = ApiEndpointResolver.normalizeBaseUrl(provider.baseUrl)
        if (base.isEmpty()) throw LlmApiException("請先在設定中填寫 Gemini Base URL。")
        if (provider.model.isBlank()) throw LlmApiException("請先在設定中指定 Gemini 模型名稱。")
        if (provider.apiKey.isBlank() && !ApiEndpointResolver.isLocalEndpoint(base)) {
            throw LlmApiException("尚未設定 Gemini API Key。")
        }

        val endpoint = ApiEndpointResolver.geminiGenerateUrl(
            rawBaseUrl = base,
            model = provider.model,
            stream = settings.streamResponses
        )
        val contents = buildContents(history)
        if (contents.isEmpty()) throw LlmApiException("沒有可送出的對話訊息。")

        var includeThinking = settings.thinkingEffort != ThinkingEffort.AUTO
        var activeCall = newGenerateCall(
            endpoint = endpoint,
            settings = settings,
            contents = contents,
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
                    activeCall = newGenerateCall(
                        endpoint = endpoint,
                        settings = settings,
                        contents = contents,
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
                    emitChunk(body.string()) { emit(it) }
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
                        if (!trimmed.startsWith("data:")) continue
                        val data = trimmed.removePrefix("data:").trim()
                        if (data.isEmpty() || data == "[DONE]") continue
                        emitChunk(data) { emit(it) }
                    }
                    emit(StreamDelta.Done)
                }
            }
        } finally {
            cancelHandle.dispose()
            if (!activeCall.isCanceled()) activeCall.cancel()
        }
    }.flowOn(Dispatchers.IO)

    private fun newGenerateCall(
        endpoint: String,
        settings: LlmSettings,
        contents: List<GeminiContent>,
        includeThinking: Boolean
    ): okhttp3.Call {
        val provider = settings.activeProvider
        val effort = settings.thinkingEffort
        val thinkingConfig = if (includeThinking) {
            when (effort) {
                ThinkingEffort.AUTO -> null
                ThinkingEffort.OFF -> GeminiThinkingConfig(thinkingBudget = 0)
                ThinkingEffort.LOW, ThinkingEffort.MEDIUM, ThinkingEffort.HIGH ->
                    GeminiThinkingConfig(
                        thinkingBudget = effort.geminiBudgetTokens ?: 0,
                        includeThoughts = true
                    )
            }
        } else {
            null
        }

        val payload = GeminiRequest(
            contents = contents,
            systemInstruction = settings.systemPrompt.trim().takeIf { it.isNotEmpty() }?.let {
                GeminiContent(parts = listOf(GeminiPart(text = it)))
            },
            generationConfig = GeminiGenerationConfig(
                temperature = settings.temperature.toDouble(),
                thinkingConfig = thinkingConfig
            )
        )

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .header("Accept", if (settings.streamResponses) "text/event-stream" else "application/json")
            .post(json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))

        if (provider.apiKey.isNotBlank()) {
            requestBuilder.header("x-goog-api-key", provider.apiKey.trim())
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
            lower.contains("thinkingconfig") ||
            lower.contains("thinkingbudget") ||
            lower.contains("includethoughts")
    }

    override suspend fun fetchModels(settings: LlmSettings): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val provider = settings.activeProvider
            val endpoint = ApiEndpointResolver.geminiModelsUrl(provider.baseUrl)
            val requestBuilder = Request.Builder()
                .url(endpoint)
                .header("Accept", "application/json")
                .get()

            if (provider.apiKey.isNotBlank()) {
                requestBuilder.header("x-goog-api-key", provider.apiKey.trim())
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
                    json.decodeFromString<GeminiModelsResponse>(raw)
                }.getOrElse {
                    throw LlmApiException("無法解析 Gemini 模型列表。")
                }
                parsed.models
                    .filter { m ->
                        m.supportedGenerationMethods.isEmpty() ||
                            m.supportedGenerationMethods.any { it.equals("generateContent", ignoreCase = true) }
                    }
                    .map { it.name.removePrefix("models/").trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .sorted()
            }
        }
    }

    override suspend fun testConnection(settings: LlmSettings): Result<ConnectionCheckResult> {
        val provider = settings.activeProvider
        val base = ApiEndpointResolver.normalizeBaseUrl(provider.baseUrl)
        if (base.isEmpty()) return Result.failure(LlmApiException("請先填寫 API Base URL。"))
        if (provider.apiKey.isBlank() && !ApiEndpointResolver.isLocalEndpoint(base)) {
            return Result.failure(LlmApiException("此遠端端點需要填寫 Gemini API Key。"))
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

    private suspend fun emitChunk(rawJson: String, emit: suspend (StreamDelta) -> Unit) {
        val parsed = runCatching {
            json.decodeFromString<GeminiResponse>(rawJson)
        }.getOrNull() ?: return

        val candidate = parsed.candidates.firstOrNull()
        candidate?.content?.parts?.forEach { part ->
            val text = part.text ?: return@forEach
            if (text.isEmpty()) return@forEach
            if (part.thought == true) {
                emit(StreamDelta.Reasoning(text))
            } else {
                emit(StreamDelta.Content(text))
            }
        }

        val finish = normalizeFinishReason(candidate?.finishReason)
        if (!parsed.modelVersion.isNullOrBlank() || finish != null) {
            emit(StreamDelta.Meta(model = parsed.modelVersion, finishReason = finish))
        }

        parsed.usageMetadata?.let { u ->
            if (u.promptTokenCount != null || u.candidatesTokenCount != null || u.totalTokenCount != null) {
                val outTokens = (u.candidatesTokenCount ?: 0) + (u.thoughtsTokenCount ?: 0)
                emit(
                    StreamDelta.Usage(
                        TokenUsage(
                            promptTokens = u.promptTokenCount,
                            completionTokens = outTokens.takeIf { it > 0 } ?: u.candidatesTokenCount,
                            totalTokens = u.totalTokenCount,
                            reasoningTokens = u.thoughtsTokenCount?.takeIf { it > 0 },
                            cachedTokens = u.cachedContentTokenCount?.takeIf { it > 0 }
                        )
                    )
                )
            }
        }
    }

    private fun buildContents(history: List<ChatMessage>): List<GeminiContent> {
        val result = mutableListOf<GeminiContent>()
        history.filter { !it.isError && it.content.isNotBlank() && it.role != MessageRole.SYSTEM }.forEach { msg ->
            val role = if (msg.role == MessageRole.USER) "user" else "model"
            result.add(GeminiContent(role = role, parts = listOf(GeminiPart(text = msg.content))))
        }
        return result
    }

    private fun normalizeFinishReason(reason: String?): String? = when (reason?.uppercase()) {
        null, "" -> null
        "STOP" -> "stop"
        "MAX_TOKENS" -> "length"
        "SAFETY", "RECITATION" -> "content_filter"
        else -> reason.lowercase()
    }

    private fun mapHttpError(code: Int, rawBody: String): LlmApiException {
        val detail = runCatching {
            json.decodeFromString<ApiErrorEnvelope>(rawBody).error?.message
        }.getOrNull()?.takeIf { it.isNotBlank() }

        val base = when (code) {
            400 -> "Gemini 請求無效（HTTP 400）"
            401, 403 -> "Gemini API Key 無效或權限不足（HTTP $code）"
            404 -> "找不到指定的 Gemini 模型（HTTP 404）"
            429 -> "Gemini 配額不足或頻率受限（HTTP 429）"
            in 500..599 -> "Gemini 伺服器暫時異常（HTTP $code）"
            else -> "Gemini 請求失敗（HTTP $code）"
        }
        return LlmApiException(if (detail != null) "$base\n$detail" else base, httpCode = code)
    }

    private fun mapNetworkException(e: IOException): LlmApiException = when (e) {
        is UnknownHostException -> LlmApiException("無法解析伺服器位址，請檢查網路連線。", cause = e)
        is ConnectException -> LlmApiException("無法連線至 Gemini 伺服器。", cause = e)
        is SocketTimeoutException -> LlmApiException("連線逾時，請稍後再試。", cause = e)
        else -> LlmApiException("網路錯誤：${e.localizedMessage ?: e.javaClass.simpleName}", cause = e)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

@Serializable
private data class GeminiRequest(
    val contents: List<GeminiContent>,
    val systemInstruction: GeminiContent? = null,
    val generationConfig: GeminiGenerationConfig? = null
)

@Serializable
private data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart> = emptyList()
)

@Serializable
private data class GeminiPart(
    val text: String? = null,
    val thought: Boolean? = null
)

@Serializable
private data class GeminiThinkingConfig(
    val thinkingBudget: Int,
    val includeThoughts: Boolean? = null
)

@Serializable
private data class GeminiGenerationConfig(
    val temperature: Double,
    val thinkingConfig: GeminiThinkingConfig? = null
)

@Serializable
private data class GeminiResponse(
    val candidates: List<GeminiCandidate> = emptyList(),
    val usageMetadata: GeminiUsageMetadata? = null,
    val modelVersion: String? = null
)

@Serializable
private data class GeminiCandidate(
    val content: GeminiContent? = null,
    val finishReason: String? = null
)

@Serializable
private data class GeminiUsageMetadata(
    val promptTokenCount: Int? = null,
    val candidatesTokenCount: Int? = null,
    val totalTokenCount: Int? = null,
    val thoughtsTokenCount: Int? = null,
    val cachedContentTokenCount: Int? = null
)

@Serializable
private data class GeminiModelsResponse(
    val models: List<GeminiModelItem> = emptyList()
)

@Serializable
private data class GeminiModelItem(
    val name: String,
    val supportedGenerationMethods: List<String> = emptyList()
)
