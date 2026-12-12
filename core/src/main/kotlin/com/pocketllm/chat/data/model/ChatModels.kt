package com.pocketllm.chat.data.model

import com.pocketllm.chat.data.remote.ApiEndpointResolver
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class MessageRole(val apiValue: String) {
    USER("user"),
    ASSISTANT("assistant"),
    SYSTEM("system")
}

@Serializable
enum class ApiProtocol(val label: String) {
    OPENAI_COMPAT("OpenAI 相容"),
    ANTHROPIC("Anthropic"),
    GEMINI("Gemini 原生")
}

@Serializable
enum class ThinkingEffort(
    val label: String,
    val shortLabel: String,
    val openAiValue: String?,
    val anthropicBudgetTokens: Int?,
    val geminiBudgetTokens: Int?
) {
    AUTO("自動", "自動", null, null, null),
    OFF("關閉", "關", "none", 0, 0),
    LOW("低", "低", "low", 1024, 1024),
    MEDIUM("中", "中", "medium", 4096, 8192),
    HIGH("高", "高", "high", 16000, 24576);

    fun protocolHint(protocol: ApiProtocol): String = when (this) {
        AUTO -> "依模型預設行為決定（不額外傳送思考參數）"
        OFF -> when (protocol) {
            ApiProtocol.OPENAI_COMPAT -> "reasoning_effort = none"
            ApiProtocol.ANTHROPIC -> "thinking.type = disabled"
            ApiProtocol.GEMINI -> "thinkingBudget = 0"
        }
        LOW, MEDIUM, HIGH -> when (protocol) {
            ApiProtocol.OPENAI_COMPAT -> "reasoning_effort = $openAiValue"
            ApiProtocol.ANTHROPIC -> "thinking.budget_tokens = $anthropicBudgetTokens"
            ApiProtocol.GEMINI -> "thinkingBudget = $geminiBudgetTokens + includeThoughts"
        }
    }
}

@Serializable
data class ProviderConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: ApiProtocol = ApiProtocol.OPENAI_COMPAT,
    val baseUrl: String,
    val apiKey: String = "",
    val model: String = "",
    val cachedModels: List<String> = emptyList()
) {
    val requiresApiKey: Boolean
        get() = !ApiEndpointResolver.isLocalEndpoint(baseUrl)

    val isReady: Boolean
        get() = baseUrl.isNotBlank() && model.isNotBlank() && (apiKey.isNotBlank() || !requiresApiKey)
}

@Serializable
data class MessageMetrics(
    val ttftMs: Long? = null,
    val durationMs: Long = 0L,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val reasoningTokens: Int? = null,
    val totalTokens: Int? = null,
    val cachedTokens: Int? = null,
    val tokensPerSecond: Float? = null,
    val isEstimated: Boolean = false,
    val providerName: String? = null,
    val model: String? = null,
    val finishReason: String? = null,
    val thinkingEffort: ThinkingEffort? = null
)

@Serializable
data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String,
    val reasoning: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val isError: Boolean = false,
    val metrics: MessageMetrics? = null
)

@Serializable
data class Conversation(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "新對話",
    val messages: List<ChatMessage> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("跟隨系統"),
    LIGHT("淺色"),
    DARK("深色")
}

@Serializable
enum class AppLanguage {
    SYSTEM,
    EN,
    ZH_HANT,
    ZH_HANS
}

@Serializable
data class LlmSettings(
    val providers: List<ProviderConfig> = ProviderPreset.defaultConfigs(),
    val activeProviderId: String = ProviderPreset.OPENAI.id,
    val systemPrompt: String = "",
    val temperature: Float = 0.7f,
    val streamResponses: Boolean = true,
    val showMetrics: Boolean = true,
    val thinkingEffort: ThinkingEffort = ThinkingEffort.AUTO,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val language: AppLanguage = AppLanguage.SYSTEM,
    // Legacy top-level fields kept only for seamless migration of v1 saved settings
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = ""
) {
    val activeProvider: ProviderConfig
        get() {
            val found = providers.firstOrNull { it.id == activeProviderId }
                ?: providers.firstOrNull()
            if (found != null) return found
            return ProviderConfig(
                id = ProviderPreset.OPENAI.id,
                name = ProviderPreset.OPENAI.displayName,
                protocol = ApiProtocol.OPENAI_COMPAT,
                baseUrl = baseUrl.ifBlank { ProviderPreset.OPENAI.baseUrl },
                apiKey = apiKey,
                model = model.ifBlank { ProviderPreset.OPENAI.defaultModel }
            )
        }

    val effectiveBaseUrl: String get() = activeProvider.baseUrl
    val effectiveApiKey: String get() = activeProvider.apiKey
    val effectiveModel: String get() = activeProvider.model

    fun withActiveProvider(providerId: String): LlmSettings {
        val target = providers.firstOrNull { it.id == providerId } ?: return this
        return copy(activeProviderId = target.id)
    }

    fun withUpdatedProvider(updated: ProviderConfig): LlmSettings {
        val exists = providers.any { it.id == updated.id }
        val next = if (exists) {
            providers.map { if (it.id == updated.id) updated else it }
        } else {
            providers + updated
        }
        return copy(providers = next)
    }

    fun withoutProvider(providerId: String): LlmSettings {
        if (providers.size <= 1) return this
        val remaining = providers.filterNot { it.id == providerId }
        val nextActive = if (activeProviderId == providerId) remaining.first().id else activeProviderId
        return copy(providers = remaining, activeProviderId = nextActive)
    }

    /** Migrates v1 single-provider saved JSON (where `providers` wasn't stored yet). */
    fun normalized(): LlmSettings {
        val ensuredProviders = if (providers.isEmpty()) ProviderPreset.defaultConfigs() else providers
        val hasLegacyOverride = baseUrl.isNotBlank() &&
            ensuredProviders.all { it.apiKey.isBlank() } &&
            (apiKey.isNotBlank() || baseUrl != ProviderPreset.OPENAI.baseUrl)
        if (hasLegacyOverride) {
            val matched = ProviderPreset.match(baseUrl)
            val targetId = if (matched != ProviderPreset.CUSTOM) matched.id else "legacy-custom"
            val existing = ensuredProviders.firstOrNull { it.id == targetId }
            val migratedProvider = existing?.copy(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model.ifBlank { existing.model }
            ) ?: ProviderConfig(
                id = targetId,
                name = "自訂端點",
                protocol = ApiProtocol.OPENAI_COMPAT,
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model
            )
            val list = if (existing != null) {
                ensuredProviders.map { if (it.id == targetId) migratedProvider else it }
            } else {
                ensuredProviders + migratedProvider
            }
            return copy(
                providers = list,
                activeProviderId = targetId,
                baseUrl = "",
                apiKey = "",
                model = ""
            )
        }
        val validActive = ensuredProviders.firstOrNull { it.id == activeProviderId }?.id
            ?: ensuredProviders.first().id
        return copy(
            providers = ensuredProviders,
            activeProviderId = validActive,
            baseUrl = "",
            apiKey = "",
            model = ""
        )
    }

    companion object {
        fun single(
            baseUrl: String,
            apiKey: String = "",
            model: String = "",
            protocol: ApiProtocol = ApiProtocol.OPENAI_COMPAT,
            name: String = "Test",
            systemPrompt: String = "",
            temperature: Float = 0.7f,
            streamResponses: Boolean = true,
            showMetrics: Boolean = true,
            thinkingEffort: ThinkingEffort = ThinkingEffort.AUTO,
            themeMode: ThemeMode = ThemeMode.DARK,
            language: AppLanguage = AppLanguage.SYSTEM
        ): LlmSettings {
            val provider = ProviderConfig(
                id = "single",
                name = name,
                protocol = protocol,
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model
            )
            return LlmSettings(
                providers = listOf(provider),
                activeProviderId = provider.id,
                systemPrompt = systemPrompt,
                temperature = temperature,
                streamResponses = streamResponses,
                showMetrics = showMetrics,
                thinkingEffort = thinkingEffort,
                themeMode = themeMode,
                language = language
            )
        }
    }
}

enum class ProviderPreset(
    val id: String,
    val displayName: String,
    val protocol: ApiProtocol,
    val baseUrl: String,
    val defaultModel: String,
    val requiresApiKey: Boolean
) {
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        protocol = ApiProtocol.OPENAI_COMPAT,
        baseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        requiresApiKey = true
    ),
    DEEPSEEK(
        id = "deepseek",
        displayName = "DeepSeek",
        protocol = ApiProtocol.OPENAI_COMPAT,
        baseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
        requiresApiKey = true
    ),
    GEMINI(
        id = "gemini",
        displayName = "Gemini",
        protocol = ApiProtocol.GEMINI,
        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.5-flash",
        requiresApiKey = true
    ),
    CLAUDE(
        id = "claude",
        displayName = "Claude",
        protocol = ApiProtocol.ANTHROPIC,
        baseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-sonnet-4-5",
        requiresApiKey = true
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        protocol = ApiProtocol.OPENAI_COMPAT,
        baseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "openai/gpt-4o-mini",
        requiresApiKey = true
    ),
    OLLAMA(
        id = "ollama",
        displayName = "Ollama",
        protocol = ApiProtocol.OPENAI_COMPAT,
        baseUrl = "http://10.0.2.2:11434/v1",
        defaultModel = "llama3.2",
        requiresApiKey = false
    ),
    CUSTOM(
        id = "custom",
        displayName = "自訂",
        protocol = ApiProtocol.OPENAI_COMPAT,
        baseUrl = "",
        defaultModel = "",
        requiresApiKey = false
    );

    fun toConfig(customId: String = id): ProviderConfig = ProviderConfig(
        id = customId,
        name = displayName,
        protocol = protocol,
        baseUrl = baseUrl,
        model = defaultModel
    )

    companion object {
        fun defaultConfigs(ollamaHost: String = "10.0.2.2"): List<ProviderConfig> = listOf(
            OPENAI.toConfig(),
            DEEPSEEK.toConfig(),
            GEMINI.toConfig(),
            CLAUDE.toConfig(),
            OPENROUTER.toConfig(),
            OLLAMA.toConfig().copy(baseUrl = "http://$ollamaHost:11434/v1")
        )

        fun match(baseUrl: String): ProviderPreset {
            val normalized = baseUrl.trim().trimEnd('/').lowercase()
            return entries.firstOrNull { preset ->
                preset != CUSTOM && preset.baseUrl.trimEnd('/').lowercase() == normalized
            } ?: CUSTOM
        }
    }
}
