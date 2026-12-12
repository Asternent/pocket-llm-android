package com.pocketllm.chat.ui.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.pocketllm.chat.data.model.ApiProtocol
import com.pocketllm.chat.data.model.ChatMessage
import com.pocketllm.chat.data.model.Conversation
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.MessageMetrics
import com.pocketllm.chat.data.model.MessageRole
import com.pocketllm.chat.data.model.ProviderConfig
import com.pocketllm.chat.data.model.ThemeMode
import com.pocketllm.chat.data.model.ThinkingEffort
import com.pocketllm.chat.domain.ConnectionTestStatus
import com.pocketllm.chat.ui.ChatUiState
import com.pocketllm.chat.ui.screens.ChatScreen
import com.pocketllm.chat.ui.screens.SettingsScreen
import com.pocketllm.chat.ui.theme.PocketLlmTheme

private val sampleProviders = listOf(
    ProviderConfig(
        id = "openai",
        name = "OpenAI",
        protocol = ApiProtocol.OPENAI_COMPAT,
        baseUrl = "https://api.openai.com/v1",
        apiKey = "sk-proj-9a1b2c3d4e",
        model = "gpt-4o-mini"
    ),
    ProviderConfig(
        id = "deepseek",
        name = "DeepSeek",
        protocol = ApiProtocol.OPENAI_COMPAT,
        baseUrl = "https://api.deepseek.com/v1",
        apiKey = "sk-live-8f2a9d1c4b7e",
        model = "deepseek-reasoner",
        cachedModels = listOf("deepseek-chat", "deepseek-reasoner")
    ),
    ProviderConfig(
        id = "gemini",
        name = "Gemini",
        protocol = ApiProtocol.GEMINI,
        baseUrl = "https://generativelanguage.googleapis.com/v1beta",
        apiKey = "AIzaSyExampleKey1234",
        model = "gemini-2.5-flash"
    ),
    ProviderConfig(
        id = "claude",
        name = "Claude",
        protocol = ApiProtocol.ANTHROPIC,
        baseUrl = "https://api.anthropic.com/v1",
        apiKey = "",
        model = "claude-sonnet-4-5"
    ),
    ProviderConfig(
        id = "ollama",
        name = "Ollama",
        protocol = ApiProtocol.OPENAI_COMPAT,
        baseUrl = "http://10.0.2.2:11434/v1",
        apiKey = "",
        model = "llama3.2"
    )
)

private val sampleSettings = LlmSettings(
    providers = sampleProviders,
    activeProviderId = "deepseek",
    systemPrompt = "回答精簡、直接給出可執行程式碼。",
    temperature = 0.4f,
    streamResponses = true,
    showMetrics = true,
    thinkingEffort = ThinkingEffort.HIGH,
    themeMode = ThemeMode.DARK
)

private val sampleConversation = Conversation(
    id = "preview-conv-1",
    title = "Kotlin Flow 防抖寫法",
    messages = listOf(
        ChatMessage(
            id = "m1",
            role = MessageRole.USER,
            content = "怎麼用 Kotlin Flow 做搜尋欄 debounce？",
            timestamp = 1733830200000L
        ),
        ChatMessage(
            id = "m2",
            role = MessageRole.ASSISTANT,
            reasoning = "使用者詢問 Kotlin Flow 的搜尋輸入防抖，重點應涵蓋 debounce、distinctUntilChanged 與 flatMapLatest 避免舊請求覆蓋新結果。",
            content = """
                ## 建議寫法

                搭配 `debounce`、`distinctUntilChanged` 與 `flatMapLatest`：

                ```kotlin
                val results = queryFlow
                    .debounce(300)
                    .map { it.trim() }
                    .distinctUntilChanged()
                    .flatMapLatest { q ->
                        if (q.isEmpty()) flowOf(emptyList())
                        else repo.search(q)
                    }
                ```

                - `debounce(300)` 等待停頓 300ms 再觸發
                - `flatMapLatest` 會在輸入更新時自動取消前一次請求
            """.trimIndent(),
            timestamp = 1733830215000L,
            metrics = MessageMetrics(
                ttftMs = 420L,
                durationMs = 3850L,
                promptTokens = 312,
                completionTokens = 186,
                reasoningTokens = 64,
                totalTokens = 498,
                cachedTokens = 128,
                tokensPerSecond = 54.2f,
                isEstimated = false,
                providerName = "DeepSeek",
                model = "deepseek-reasoner",
                finishReason = "stop",
                thinkingEffort = ThinkingEffort.HIGH
            )
        ),
        ChatMessage(
            id = "m3",
            role = MessageRole.USER,
            content = "如果想要在測試時控制時間呢？",
            timestamp = 1733830260000L
        ),
        ChatMessage(
            id = "m4",
            role = MessageRole.ASSISTANT,
            content = "使用 `kotlinx-coroutines-test` 的 `runTest` 與 `advanceTimeBy(300)` 即可精準推進虛擬時間，不需要真實 `delay`。",
            timestamp = 1733830268000L,
            metrics = MessageMetrics(
                ttftMs = 280L,
                durationMs = 1120L,
                promptTokens = 524,
                completionTokens = 58,
                totalTokens = 582,
                cachedTokens = 384,
                tokensPerSecond = 69.0f,
                isEstimated = false,
                providerName = "DeepSeek",
                model = "deepseek-reasoner",
                finishReason = "stop",
                thinkingEffort = ThinkingEffort.HIGH
            )
        )
    ),
    createdAt = 1733830200000L,
    updatedAt = 1733830268000L
)

@Preview(name = "Terminal Chat - Dark", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun ChatScreenDarkPreview() {
    PocketLlmTheme(themeMode = ThemeMode.DARK) {
        ChatScreen(
            uiState = ChatUiState(
                conversations = listOf(sampleConversation),
                activeConversationId = sampleConversation.id,
                settings = sampleSettings,
                modelsByProvider = mapOf("deepseek" to listOf("deepseek-chat", "deepseek-reasoner"))
            ),
            onInputChanged = {},
            onSend = {},
            onSendPrompt = {},
            onStop = {},
            onRegenerate = {},
            onNewChat = {},
            onSelectConversation = {},
            onDeleteConversation = {},
            onClearConversation = {},
            onSelectProvider = {},
            onQuickSelectModel = { _, _ -> },
            onSelectThinkingEffort = {},
            onFetchModels = {},
            onOpenSettings = {},
            onShowNotice = {},
            onConsumeSnackbar = {}
        )
    }
}

@Preview(name = "Terminal Boot - Dark", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun ChatBootScreenDarkPreview() {
    val emptyConv = Conversation(id = "empty", title = "新對話")
    PocketLlmTheme(themeMode = ThemeMode.DARK) {
        ChatScreen(
            uiState = ChatUiState(
                conversations = listOf(emptyConv),
                activeConversationId = emptyConv.id,
                settings = sampleSettings
            ),
            onInputChanged = {},
            onSend = {},
            onSendPrompt = {},
            onStop = {},
            onRegenerate = {},
            onNewChat = {},
            onSelectConversation = {},
            onDeleteConversation = {},
            onClearConversation = {},
            onSelectProvider = {},
            onQuickSelectModel = { _, _ -> },
            onSelectThinkingEffort = {},
            onFetchModels = {},
            onOpenSettings = {},
            onShowNotice = {},
            onConsumeSnackbar = {}
        )
    }
}

@Preview(name = "Terminal Chat - Light", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun ChatScreenLightPreview() {
    PocketLlmTheme(themeMode = ThemeMode.LIGHT) {
        ChatScreen(
            uiState = ChatUiState(
                conversations = listOf(sampleConversation),
                activeConversationId = sampleConversation.id,
                settings = sampleSettings.copy(themeMode = ThemeMode.LIGHT)
            ),
            onInputChanged = {},
            onSend = {},
            onSendPrompt = {},
            onStop = {},
            onRegenerate = {},
            onNewChat = {},
            onSelectConversation = {},
            onDeleteConversation = {},
            onClearConversation = {},
            onSelectProvider = {},
            onQuickSelectModel = { _, _ -> },
            onSelectThinkingEffort = {},
            onFetchModels = {},
            onOpenSettings = {},
            onShowNotice = {},
            onConsumeSnackbar = {}
        )
    }
}

@Preview(name = "Terminal Settings - Dark", showSystemUi = true, widthDp = 390, heightDp = 844)
@Composable
fun SettingsScreenDarkPreview() {
    PocketLlmTheme(themeMode = ThemeMode.DARK) {
        SettingsScreen(
            settings = sampleSettings,
            isTestingConnection = false,
            connectionStatus = ConnectionTestStatus.Success("連線成功，共偵測到 2 個可用模型"),
            modelsByProvider = mapOf("deepseek" to listOf("deepseek-chat", "deepseek-reasoner")),
            isFetchingModels = false,
            onBack = {},
            onSave = {},
            onTestConnection = {},
            onFetchModels = {},
            onClearConnectionStatus = {}
        )
    }
}
