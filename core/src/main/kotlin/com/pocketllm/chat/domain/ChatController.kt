package com.pocketllm.chat.domain

import com.pocketllm.chat.data.local.ConversationStore
import com.pocketllm.chat.data.local.SettingsStore
import com.pocketllm.chat.data.model.ChatMessage
import com.pocketllm.chat.data.model.Conversation
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.MessageMetrics
import com.pocketllm.chat.data.model.MessageRole
import com.pocketllm.chat.data.model.ThinkingEffort
import com.pocketllm.chat.data.model.TokenEstimator
import com.pocketllm.chat.data.remote.LlmClient
import com.pocketllm.chat.data.remote.StreamDelta
import com.pocketllm.chat.data.remote.TokenUsage
import com.pocketllm.chat.i18n.AppStrings
import com.pocketllm.chat.i18n.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface ConnectionTestStatus {
    data class Success(val message: String) : ConnectionTestStatus
    data class Error(val message: String) : ConnectionTestStatus
}

data class LiveStreamStats(
    val elapsedMs: Long = 0L,
    val ttftMs: Long? = null,
    val estimatedOutputTokens: Int = 0,
    val tokensPerSecond: Float? = null
)

data class ConversationStats(
    val responseCount: Int,
    val totalPromptTokens: Int,
    val totalCompletionTokens: Int,
    val totalReasoningTokens: Int,
    val totalCachedTokens: Int,
    val totalTokens: Int,
    val averageTokPerSec: Float?,
    val averageTtftMs: Long?,
    val totalDurationMs: Long,
    val hasEstimated: Boolean,
    val modelsUsed: List<String>
)

data class ChatUiState(
    val conversations: List<Conversation> = emptyList(),
    val activeConversationId: String? = null,
    val inputText: String = "",
    val isStreaming: Boolean = false,
    val streamingMessageId: String? = null,
    val liveStats: LiveStreamStats? = null,
    val settings: LlmSettings = LlmSettings(),
    val isTestingConnection: Boolean = false,
    val connectionStatus: ConnectionTestStatus? = null,
    val modelsByProvider: Map<String, List<String>> = emptyMap(),
    val isFetchingModels: Boolean = false,
    val snackbarMessage: String? = null
) {
    val activeConversation: Conversation?
        get() = conversations.firstOrNull { it.id == activeConversationId }

    val needsApiSetup: Boolean
        get() = !settings.activeProvider.isReady

    val conversationStats: ConversationStats?
        get() = ChatController.summarizeConversation(activeConversation)

    fun modelsForProvider(providerId: String): List<String> {
        val runtime = modelsByProvider[providerId]
        if (!runtime.isNullOrEmpty()) return runtime
        return settings.providers.firstOrNull { it.id == providerId }?.cachedModels.orEmpty()
    }
}

/** Platform-neutral chat state machine shared by Android and Windows Desktop. */
class ChatController(
    private val scope: CoroutineScope,
    private val llmClient: LlmClient,
    private val settingsStore: SettingsStore,
    private val conversationStore: ConversationStore
) {
    private val _uiState = MutableStateFlow(ChatUiState(settings = settingsStore.settings.value))
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var streamJob: Job? = null

    private fun strings(): AppStrings = Strings.resolve(_uiState.value.settings.language)

    init {
        scope.launch {
            settingsStore.settings.collect { latestSettings ->
                _uiState.update { it.copy(settings = latestSettings) }
            }
        }
        scope.launch {
            val loaded = conversationStore.loadAll().sortedByDescending { it.updatedAt }
            _uiState.update { state ->
                val nonEmptyCurrent = state.conversations.filter { it.messages.isNotEmpty() }
                if (nonEmptyCurrent.isNotEmpty()) {
                    val existingIds = nonEmptyCurrent.map { it.id }.toSet()
                    val merged = (nonEmptyCurrent + loaded.filterNot { it.id in existingIds })
                        .sortedByDescending { it.updatedAt }
                    state.copy(conversations = merged)
                } else if (loaded.isNotEmpty()) {
                    state.copy(
                        conversations = loaded,
                        activeConversationId = loaded.first().id
                    )
                } else if (state.conversations.isEmpty()) {
                    val initial = Conversation(title = strings().newChat)
                    state.copy(
                        conversations = listOf(initial),
                        activeConversationId = initial.id
                    )
                } else {
                    state
                }
            }
        }
    }

    fun onInputChanged(text: String) {
        _uiState.update { it.copy(inputText = text) }
    }

    fun sendMessage(overridePrompt: String? = null) {
        val state = _uiState.value
        if (state.isStreaming) return

        val prompt = (overridePrompt ?: state.inputText).trim()
        if (prompt.isEmpty()) return

        val now = System.currentTimeMillis()
        val currentConv = state.activeConversation ?: Conversation(createdAt = now, updatedAt = now)
        val userMsg = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = MessageRole.USER,
            content = prompt,
            timestamp = now
        )
        val assistantMsgId = UUID.randomUUID().toString()
        val assistantPlaceholder = ChatMessage(
            id = assistantMsgId,
            role = MessageRole.ASSISTANT,
            content = "",
            timestamp = now + 1
        )

        val updatedTitle = if (currentConv.messages.none { it.role == MessageRole.USER }) {
            buildConversationTitle(prompt)
        } else {
            currentConv.title
        }

        val historyForApi = currentConv.messages + userMsg
        val updatedConv = currentConv.copy(
            title = updatedTitle,
            messages = historyForApi + assistantPlaceholder,
            updatedAt = now
        )

        val updatedList = upsertConversation(state.conversations, updatedConv)
        _uiState.update {
            it.copy(
                conversations = updatedList,
                activeConversationId = updatedConv.id,
                inputText = if (overridePrompt == null) "" else it.inputText,
                isStreaming = true,
                streamingMessageId = assistantMsgId,
                liveStats = LiveStreamStats()
            )
        }

        persistConversations(updatedList)
        launchStreaming(
            conversationId = updatedConv.id,
            assistantMessageId = assistantMsgId,
            historyForApi = historyForApi,
            settings = state.settings
        )
    }

    fun stopStreaming() {
        streamJob?.cancel()
    }

    fun regenerateLastResponse() {
        val state = _uiState.value
        if (state.isStreaming) return
        val conv = state.activeConversation ?: return
        val lastUserIndex = conv.messages.indexOfLast { it.role == MessageRole.USER }
        if (lastUserIndex < 0) return

        val now = System.currentTimeMillis()
        val historyForApi = conv.messages.subList(0, lastUserIndex + 1)
        val assistantMsgId = UUID.randomUUID().toString()
        val assistantPlaceholder = ChatMessage(
            id = assistantMsgId,
            role = MessageRole.ASSISTANT,
            content = "",
            timestamp = now
        )

        val updatedConv = conv.copy(
            messages = historyForApi + assistantPlaceholder,
            updatedAt = now
        )
        val updatedList = upsertConversation(state.conversations, updatedConv)
        _uiState.update {
            it.copy(
                conversations = updatedList,
                isStreaming = true,
                streamingMessageId = assistantMsgId,
                liveStats = LiveStreamStats()
            )
        }
        persistConversations(updatedList)
        launchStreaming(
            conversationId = updatedConv.id,
            assistantMessageId = assistantMsgId,
            historyForApi = historyForApi,
            settings = state.settings
        )
    }

    fun startNewConversation() {
        streamJob?.cancel()
        val state = _uiState.value
        val existingEmpty = state.conversations.firstOrNull { it.messages.isEmpty() }
        if (existingEmpty != null) {
            _uiState.update {
                it.copy(
                    activeConversationId = existingEmpty.id,
                    isStreaming = false,
                    streamingMessageId = null,
                    liveStats = null
                )
            }
            return
        }

        val fresh = Conversation(title = strings().newChat)
        val updatedList = listOf(fresh) + state.conversations
        _uiState.update {
            it.copy(
                conversations = updatedList,
                activeConversationId = fresh.id,
                isStreaming = false,
                streamingMessageId = null,
                liveStats = null
            )
        }
        persistConversations(updatedList)
    }

    fun selectConversation(conversationId: String) {
        if (_uiState.value.activeConversationId == conversationId) return
        streamJob?.cancel()
        _uiState.update {
            it.copy(
                activeConversationId = conversationId,
                isStreaming = false,
                streamingMessageId = null,
                liveStats = null
            )
        }
    }

    fun deleteConversation(conversationId: String) {
        val state = _uiState.value
        if (state.activeConversationId == conversationId) {
            streamJob?.cancel()
        }
        val remaining = state.conversations.filterNot { it.id == conversationId }
        val finalConversations = if (remaining.isEmpty()) listOf(Conversation(title = strings().newChat)) else remaining
        val nextActive = if (state.activeConversationId == conversationId) {
            finalConversations.first().id
        } else {
            state.activeConversationId
        }
        _uiState.update {
            it.copy(
                conversations = finalConversations,
                activeConversationId = nextActive,
                isStreaming = if (state.activeConversationId == conversationId) false else it.isStreaming,
                streamingMessageId = if (state.activeConversationId == conversationId) null else it.streamingMessageId,
                liveStats = if (state.activeConversationId == conversationId) null else it.liveStats
            )
        }
        persistConversations(finalConversations)
    }

    fun clearActiveConversation() {
        val state = _uiState.value
        val active = state.activeConversation ?: return
        streamJob?.cancel()
        val s = strings()
        val cleared = active.copy(
            title = s.newChat,
            messages = emptyList(),
            updatedAt = System.currentTimeMillis()
        )
        val updatedList = upsertConversation(state.conversations, cleared)
        _uiState.update {
            it.copy(
                conversations = updatedList,
                isStreaming = false,
                streamingMessageId = null,
                liveStats = null,
                snackbarMessage = s.noticeClearedChat
            )
        }
        persistConversations(updatedList)
    }

    fun saveSettings(updated: LlmSettings) {
        val s = Strings.resolve(updated.language)
        val runtimeModels = _uiState.value.modelsByProvider
        val cleanedProviders = updated.providers.map { p ->
            val mergedModels = runtimeModels[p.id]?.takeIf { it.isNotEmpty() } ?: p.cachedModels
            p.copy(
                name = p.name.trim().ifBlank { s.customProviderDefault },
                baseUrl = p.baseUrl.trim(),
                apiKey = p.apiKey.trim(),
                model = p.model.trim(),
                cachedModels = mergedModels
            )
        }
        val cleaned = updated.copy(
            providers = cleanedProviders,
            systemPrompt = updated.systemPrompt.trim(),
            temperature = updated.temperature.coerceIn(0f, 2f)
        ).normalized()
        settingsStore.save(cleaned)
        _uiState.update {
            it.copy(
                settings = cleaned,
                connectionStatus = null,
                snackbarMessage = s.savedSettingsNotice(cleaned.activeProvider.name)
            )
        }
    }

    fun selectProvider(providerId: String) {
        val current = _uiState.value.settings
        val target = current.providers.firstOrNull { it.id == providerId } ?: return
        if (current.activeProviderId == target.id) return
        val s = Strings.resolve(current.language)
        val updated = current.withActiveProvider(target.id)
        settingsStore.save(updated)
        _uiState.update {
            it.copy(
                settings = updated,
                snackbarMessage = s.switchedNotice(target.name, target.model.ifBlank { s.unsetModel })
            )
        }
    }

    fun quickSelectProviderAndModel(providerId: String, modelName: String) {
        val trimmed = modelName.trim()
        val current = _uiState.value.settings
        val target = current.providers.firstOrNull { it.id == providerId } ?: return
        val s = Strings.resolve(current.language)
        val updatedProvider = if (trimmed.isNotEmpty()) target.copy(model = trimmed) else target
        val updated = current
            .withUpdatedProvider(updatedProvider)
            .withActiveProvider(updatedProvider.id)
        settingsStore.save(updated)
        _uiState.update {
            it.copy(
                settings = updated,
                snackbarMessage = s.switchedNotice(updatedProvider.name, updatedProvider.model)
            )
        }
    }

    fun updateThinkingEffort(effort: ThinkingEffort) {
        val current = _uiState.value.settings
        if (current.thinkingEffort == effort) return
        val s = Strings.resolve(current.language)
        val updated = current.copy(thinkingEffort = effort)
        settingsStore.save(updated)
        _uiState.update {
            it.copy(
                settings = updated,
                snackbarMessage = s.thinkingNotice(effort)
            )
        }
    }

    fun testConnection(draftSettings: LlmSettings) {
        if (_uiState.value.isTestingConnection) return
        val targetProviderId = draftSettings.activeProvider.id
        val s = Strings.resolve(draftSettings.language)
        scope.launch {
            _uiState.update {
                it.copy(isTestingConnection = true, connectionStatus = null)
            }
            val result = llmClient.testConnection(draftSettings)
            _uiState.update { state ->
                result.fold(
                    onSuccess = { check ->
                        val nextMap = if (check.models.isNotEmpty()) {
                            state.modelsByProvider + (targetProviderId to check.models)
                        } else {
                            state.modelsByProvider
                        }
                        state.copy(
                            isTestingConnection = false,
                            modelsByProvider = nextMap,
                            connectionStatus = ConnectionTestStatus.Success(check.summary)
                        )
                    },
                    onFailure = { err ->
                        state.copy(
                            isTestingConnection = false,
                            connectionStatus = ConnectionTestStatus.Error(err.message ?: s.errTestFailed)
                        )
                    }
                )
            }
            result.getOrNull()?.models?.takeIf { it.isNotEmpty() }?.let { models ->
                cacheModelsIfSaved(targetProviderId, models)
            }
        }
    }

    fun fetchModels(draftSettings: LlmSettings) {
        if (_uiState.value.isFetchingModels) return
        val targetProviderId = draftSettings.activeProvider.id
        val s = Strings.resolve(draftSettings.language)
        scope.launch {
            _uiState.update { it.copy(isFetchingModels = true) }
            val result = llmClient.fetchModels(draftSettings)
            _uiState.update { state ->
                result.fold(
                    onSuccess = { list ->
                        val nextMap = if (list.isNotEmpty()) {
                            state.modelsByProvider + (targetProviderId to list)
                        } else {
                            state.modelsByProvider
                        }
                        state.copy(
                            isFetchingModels = false,
                            modelsByProvider = nextMap,
                            connectionStatus = if (list.isEmpty()) {
                                ConnectionTestStatus.Error(s.errNoModelsReturned)
                            } else {
                                ConnectionTestStatus.Success(s.loadedModels(list.size))
                            }
                        )
                    },
                    onFailure = { err ->
                        state.copy(
                            isFetchingModels = false,
                            connectionStatus = ConnectionTestStatus.Error(err.message ?: s.errFetchModelsFailed)
                        )
                    }
                )
            }
            result.getOrNull()?.takeIf { it.isNotEmpty() }?.let { models ->
                cacheModelsIfSaved(targetProviderId, models)
            }
        }
    }

    private fun cacheModelsIfSaved(providerId: String, models: List<String>) {
        val current = _uiState.value.settings
        val savedProvider = current.providers.firstOrNull { it.id == providerId } ?: return
        val updated = current.withUpdatedProvider(savedProvider.copy(cachedModels = models))
        settingsStore.save(updated)
    }

    fun clearConnectionStatus() {
        _uiState.update { it.copy(connectionStatus = null) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    fun showNotice(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    private fun launchStreaming(
        conversationId: String,
        assistantMessageId: String,
        historyForApi: List<ChatMessage>,
        settings: LlmSettings
    ) {
        streamJob?.cancel()
        streamJob = scope.launch {
            val provider = settings.activeProvider
            val contentBuffer = StringBuilder()
            val reasoningBuffer = StringBuilder()
            val startedNs = System.nanoTime()
            var firstTokenNs: Long? = null
            var apiUsage: TokenUsage? = null
            var reportedModel: String? = null
            var finishReason: String? = null

            fun computeLiveStats(): LiveStreamStats {
                val nowNs = System.nanoTime()
                val elapsedMs = ((nowNs - startedNs) / 1_000_000L).coerceAtLeast(0L)
                val ttftMs = firstTokenNs?.let { ((it - startedNs) / 1_000_000L).coerceAtLeast(1L) }
                val estOut = TokenEstimator.estimate(contentBuffer.toString()) +
                    TokenEstimator.estimate(reasoningBuffer.toString())
                val speed = if (estOut > 0 && ttftMs != null) {
                    val genMs = (elapsedMs - ttftMs).coerceAtLeast(150L)
                    estOut * 1000f / genMs
                } else {
                    null
                }
                return LiveStreamStats(
                    elapsedMs = elapsedMs,
                    ttftMs = ttftMs,
                    estimatedOutputTokens = estOut,
                    tokensPerSecond = speed
                )
            }

            fun buildFinalMetrics(overrideFinishReason: String? = null): MessageMetrics {
                val durationMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
                val ttftMs = firstTokenNs?.let { ((it - startedNs) / 1_000_000L).coerceAtLeast(1L) }
                val usage = apiUsage

                val isEstimated: Boolean
                val promptTokens: Int?
                val completionTokens: Int?
                val totalTokens: Int?
                val reasoningTokens: Int?
                val cachedTokens: Int?

                if (usage != null) {
                    isEstimated = false
                    promptTokens = usage.promptTokens
                    completionTokens = usage.completionTokens
                        ?: (TokenEstimator.estimate(contentBuffer.toString()) +
                            TokenEstimator.estimate(reasoningBuffer.toString())).takeIf { it > 0 }
                    totalTokens = usage.totalTokens
                        ?: listOfNotNull(promptTokens, completionTokens).takeIf { it.isNotEmpty() }?.sum()
                    reasoningTokens = usage.reasoningTokens
                    cachedTokens = usage.cachedTokens
                } else {
                    isEstimated = true
                    promptTokens = TokenEstimator.estimateMessages(settings.systemPrompt, historyForApi)
                    val outEst = TokenEstimator.estimate(contentBuffer.toString())
                    val reasonEst = TokenEstimator.estimate(reasoningBuffer.toString())
                    completionTokens = (outEst + reasonEst).takeIf { it > 0 }
                    totalTokens = (promptTokens + (completionTokens ?: 0)).takeIf { it > 0 }
                    reasoningTokens = reasonEst.takeIf { it > 0 }
                    cachedTokens = null
                }

                val genMs = if (ttftMs != null && durationMs > ttftMs + 50L) {
                    durationMs - ttftMs
                } else {
                    durationMs
                }
                val speed = if ((completionTokens ?: 0) > 0 && genMs > 0L) {
                    (completionTokens!! * 1000f) / genMs
                } else {
                    null
                }

                return MessageMetrics(
                    ttftMs = ttftMs,
                    durationMs = durationMs,
                    promptTokens = promptTokens,
                    completionTokens = completionTokens,
                    reasoningTokens = reasoningTokens,
                    totalTokens = totalTokens,
                    cachedTokens = cachedTokens,
                    tokensPerSecond = speed,
                    isEstimated = isEstimated,
                    providerName = provider.name.ifBlank { null },
                    model = reportedModel?.takeIf { it.isNotBlank() } ?: provider.model.trim().ifBlank { null },
                    finishReason = overrideFinishReason ?: finishReason,
                    thinkingEffort = settings.thinkingEffort.takeIf { it != ThinkingEffort.AUTO }
                )
            }

            val tickerJob = launch {
                while (isActive) {
                    delay(200)
                    _uiState.update { state ->
                        if (state.isStreaming && state.streamingMessageId == assistantMessageId) {
                            state.copy(liveStats = computeLiveStats())
                        } else {
                            state
                        }
                    }
                }
            }

            try {
                llmClient.streamChat(settings, historyForApi).collect { delta ->
                    when (delta) {
                        is StreamDelta.Content -> {
                            if (firstTokenNs == null) firstTokenNs = System.nanoTime()
                            contentBuffer.append(delta.text)
                            updateAssistantMessage(
                                conversationId = conversationId,
                                messageId = assistantMessageId,
                                content = contentBuffer.toString(),
                                reasoning = reasoningBuffer.toString(),
                                isError = false,
                                liveStats = computeLiveStats()
                            )
                        }
                        is StreamDelta.Reasoning -> {
                            if (firstTokenNs == null) firstTokenNs = System.nanoTime()
                            reasoningBuffer.append(delta.text)
                            updateAssistantMessage(
                                conversationId = conversationId,
                                messageId = assistantMessageId,
                                content = contentBuffer.toString(),
                                reasoning = reasoningBuffer.toString(),
                                isError = false,
                                liveStats = computeLiveStats()
                            )
                        }
                        is StreamDelta.Usage -> {
                            apiUsage = delta.usage
                        }
                        is StreamDelta.Meta -> {
                            if (!delta.model.isNullOrBlank()) reportedModel = delta.model
                            if (!delta.finishReason.isNullOrBlank()) finishReason = delta.finishReason
                        }
                        StreamDelta.Done -> Unit
                    }
                }

                val s = Strings.resolve(settings.language)
                if (contentBuffer.isEmpty() && reasoningBuffer.isEmpty()) {
                    updateAssistantMessage(
                        conversationId = conversationId,
                        messageId = assistantMessageId,
                        content = s.errEmptyResponse,
                        reasoning = "",
                        isError = true
                    )
                } else {
                    updateAssistantMessage(
                        conversationId = conversationId,
                        messageId = assistantMessageId,
                        content = contentBuffer.toString(),
                        reasoning = reasoningBuffer.toString(),
                        isError = false,
                        metrics = buildFinalMetrics()
                    )
                }
            } catch (_: CancellationException) {
                if (contentBuffer.isEmpty() && reasoningBuffer.isEmpty()) {
                    removeMessage(conversationId, assistantMessageId)
                } else {
                    updateAssistantMessage(
                        conversationId = conversationId,
                        messageId = assistantMessageId,
                        content = contentBuffer.toString(),
                        reasoning = reasoningBuffer.toString(),
                        isError = false,
                        metrics = buildFinalMetrics(overrideFinishReason = "cancelled")
                    )
                }
            } catch (e: Exception) {
                val s = Strings.resolve(settings.language)
                val errorText = e.message?.takeIf { it.isNotBlank() } ?: s.errRequestFailed
                val combined = if (contentBuffer.isNotEmpty()) {
                    "${contentBuffer}\n\n[${s.errInterruptedPrefix}：$errorText]"
                } else {
                    errorText
                }
                updateAssistantMessage(
                    conversationId = conversationId,
                    messageId = assistantMessageId,
                    content = combined,
                    reasoning = reasoningBuffer.toString(),
                    isError = contentBuffer.isEmpty(),
                    metrics = if (contentBuffer.isNotEmpty()) buildFinalMetrics(overrideFinishReason = "error") else null
                )
            } finally {
                tickerJob.cancel()
                _uiState.update {
                    it.copy(
                        isStreaming = false,
                        streamingMessageId = null,
                        liveStats = null
                    )
                }
                persistConversations(_uiState.value.conversations)
            }
        }
    }

    private fun updateAssistantMessage(
        conversationId: String,
        messageId: String,
        content: String,
        reasoning: String,
        isError: Boolean,
        metrics: MessageMetrics? = null,
        liveStats: LiveStreamStats? = null
    ) {
        _uiState.update { state ->
            val updated = state.conversations.map { conv ->
                if (conv.id != conversationId) {
                    conv
                } else {
                    conv.copy(
                        messages = conv.messages.map { msg ->
                            if (msg.id == messageId) {
                                msg.copy(
                                    content = content,
                                    reasoning = reasoning,
                                    isError = isError,
                                    metrics = metrics ?: msg.metrics
                                )
                            } else {
                                msg
                            }
                        },
                        updatedAt = System.currentTimeMillis()
                    )
                }
            }
            state.copy(
                conversations = updated,
                liveStats = liveStats ?: state.liveStats
            )
        }
    }

    private fun removeMessage(conversationId: String, messageId: String) {
        _uiState.update { state ->
            val updated = state.conversations.map { conv ->
                if (conv.id != conversationId) {
                    conv
                } else {
                    conv.copy(messages = conv.messages.filterNot { it.id == messageId })
                }
            }
            state.copy(conversations = updated)
        }
    }

    private fun persistConversations(conversations: List<Conversation>) {
        scope.launch {
            runCatching {
                conversationStore.saveAll(conversations.filter { it.messages.isNotEmpty() })
            }
        }
    }

    private fun upsertConversation(
        existing: List<Conversation>,
        updated: Conversation
    ): List<Conversation> {
        val without = existing.filterNot { it.id == updated.id }
        return (listOf(updated) + without).sortedByDescending { it.updatedAt }
    }

    companion object {
        fun buildConversationTitle(prompt: String): String {
            val singleLine = prompt.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
            return if (singleLine.length <= 24) {
                singleLine
            } else {
                singleLine.take(24).trimEnd() + "…"
            }
        }

        fun summarizeConversation(conversation: Conversation?): ConversationStats? {
            val metricsList = conversation?.messages
                ?.filter { it.role == MessageRole.ASSISTANT && !it.isError }
                ?.mapNotNull { it.metrics }
                .orEmpty()
            if (metricsList.isEmpty()) return null

            val promptSum = metricsList.sumOf { it.promptTokens ?: 0 }
            val completionSum = metricsList.sumOf { it.completionTokens ?: 0 }
            val reasoningSum = metricsList.sumOf { it.reasoningTokens ?: 0 }
            val cachedSum = metricsList.sumOf { it.cachedTokens ?: 0 }
            val totalSum = metricsList.sumOf {
                it.totalTokens ?: ((it.promptTokens ?: 0) + (it.completionTokens ?: 0))
            }
            val speeds = metricsList.mapNotNull { it.tokensPerSecond }
            val ttfts = metricsList.mapNotNull { it.ttftMs }

            return ConversationStats(
                responseCount = metricsList.size,
                totalPromptTokens = promptSum,
                totalCompletionTokens = completionSum,
                totalReasoningTokens = reasoningSum,
                totalCachedTokens = cachedSum,
                totalTokens = totalSum,
                averageTokPerSec = speeds.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
                averageTtftMs = ttfts.takeIf { it.isNotEmpty() }?.average()?.toLong(),
                totalDurationMs = metricsList.sumOf { it.durationMs },
                hasEstimated = metricsList.any { it.isEstimated },
                modelsUsed = metricsList.mapNotNull { m ->
                    val label = listOfNotNull(m.providerName, m.model).joinToString("/")
                    label.ifBlank { null }
                }.distinct()
            )
        }
    }
}
