package com.pocketllm.chat.ui

import com.pocketllm.chat.data.local.ConversationStore
import com.pocketllm.chat.data.local.SettingsStore
import com.pocketllm.chat.data.local.FileConversationStore
import com.pocketllm.chat.data.model.ChatMessage
import com.pocketllm.chat.data.model.Conversation
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.MessageRole
import com.pocketllm.chat.data.model.ProviderPreset
import com.pocketllm.chat.data.model.ThinkingEffort
import com.pocketllm.chat.data.remote.ConnectionCheckResult
import com.pocketllm.chat.data.remote.LlmApiException
import com.pocketllm.chat.data.remote.LlmClient
import com.pocketllm.chat.data.remote.StreamDelta
import com.pocketllm.chat.data.remote.TokenUsage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun sendMessageStreamsResponseRecordsExactMetricsAndPersists() = runTest(testDispatcher) {
        val storageFile = File(tempFolder.root, "conv.json")
        val conversationStore = FileConversationStore(storageFile, ioDispatcher = testDispatcher)
        val settingsStore = FakeSettingsStore(
            LlmSettings.single(
                baseUrl = "http://localhost:11434/v1",
                model = "llama3.2",
                name = "Ollama"
            )
        )
        val fakeClient = FakeLlmClient {
            flow {
                emit(StreamDelta.Reasoning("思考中"))
                emit(StreamDelta.Content("哈囉"))
                emit(StreamDelta.Content("！"))
                emit(StreamDelta.Meta(model = "llama3.2", finishReason = "stop"))
                emit(StreamDelta.Usage(TokenUsage(promptTokens = 40, completionTokens = 20, totalTokens = 60, cachedTokens = 10)))
                emit(StreamDelta.Done)
            }
        }

        val viewModel = ChatViewModel(fakeClient, settingsStore, conversationStore)
        advanceUntilIdle()

        viewModel.onInputChanged("你好嗎？")
        viewModel.sendMessage()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.isStreaming)
        assertEquals("", state.inputText)

        val active = state.activeConversation!!
        assertEquals("你好嗎？", active.title)
        assertEquals(2, active.messages.size)
        assertEquals(MessageRole.USER, active.messages[0].role)
        assertEquals("思考中", active.messages[1].reasoning)
        assertEquals("哈囉！", active.messages[1].content)
        assertFalse(active.messages[1].isError)

        val metrics = active.messages[1].metrics
        assertNotNull(metrics)
        assertFalse(metrics!!.isEstimated)
        assertEquals(40, metrics.promptTokens)
        assertEquals(20, metrics.completionTokens)
        assertEquals(60, metrics.totalTokens)
        assertEquals(10, metrics.cachedTokens)
        assertEquals("Ollama", metrics.providerName)
        assertEquals("stop", metrics.finishReason)
        assertTrue((metrics.tokensPerSecond ?: 0f) > 0f)

        val summary = state.conversationStats
        assertNotNull(summary)
        assertEquals(60, summary!!.totalTokens)
        assertEquals(10, summary.totalCachedTokens)

        val reloaded = conversationStore.loadAll()
        assertEquals(1, reloaded.size)
        assertEquals(60, reloaded.first().messages[1].metrics?.totalTokens)
    }

    @Test
    fun fallsBackToEstimatedMetricsWhenApiOmitsUsage() = runTest(testDispatcher) {
        val fakeClient = FakeLlmClient {
            flow {
                emit(StreamDelta.Content("這是一段測試回覆文字"))
                emit(StreamDelta.Done)
            }
        }
        val viewModel = ChatViewModel(
            llmClient = fakeClient,
            settingsStore = FakeSettingsStore(LlmSettings.single("http://localhost:11434/v1", model = "m1")),
            conversationStore = InMemoryConversationStore()
        )
        advanceUntilIdle()

        viewModel.sendMessage("請問你好嗎")
        advanceUntilIdle()

        val metrics = viewModel.uiState.value.activeConversation!!.messages.last().metrics
        assertNotNull(metrics)
        assertTrue(metrics!!.isEstimated)
        assertTrue((metrics.promptTokens ?: 0) > 0)
        assertTrue((metrics.completionTokens ?: 0) > 0)
    }

    @Test
    fun switchesProvidersAndPreservesEachProvidersApiKey() = runTest(testDispatcher) {
        val initial = LlmSettings(
            providers = listOf(
                ProviderPreset.OPENAI.toConfig().copy(apiKey = "sk-openai-1"),
                ProviderPreset.DEEPSEEK.toConfig().copy(apiKey = "sk-deepseek-2")
            ),
            activeProviderId = ProviderPreset.OPENAI.id
        )
        val settingsStore = FakeSettingsStore(initial)
        val viewModel = ChatViewModel(
            llmClient = FakeLlmClient { flow { emit(StreamDelta.Done) } },
            settingsStore = settingsStore,
            conversationStore = InMemoryConversationStore()
        )
        advanceUntilIdle()

        viewModel.quickSelectProviderAndModel(ProviderPreset.DEEPSEEK.id, "deepseek-reasoner")
        advanceUntilIdle()

        val updated = viewModel.uiState.value.settings
        assertEquals(ProviderPreset.DEEPSEEK.id, updated.activeProviderId)
        assertEquals("deepseek-reasoner", updated.activeProvider.model)
        assertEquals("sk-deepseek-2", updated.activeProvider.apiKey)
        assertEquals("sk-openai-1", updated.providers.first { it.id == ProviderPreset.OPENAI.id }.apiKey)
    }

    @Test
    fun updatesThinkingEffortAndRecordsItInMetrics() = runTest(testDispatcher) {
        val settingsStore = FakeSettingsStore(
            LlmSettings.single(baseUrl = "http://localhost:11434/v1", model = "deepseek-r1")
        )
        val viewModel = ChatViewModel(
            llmClient = FakeLlmClient {
                flow {
                    emit(StreamDelta.Content("推論結果"))
                    emit(StreamDelta.Done)
                }
            },
            settingsStore = settingsStore,
            conversationStore = InMemoryConversationStore()
        )
        advanceUntilIdle()

        viewModel.updateThinkingEffort(ThinkingEffort.HIGH)
        assertEquals(ThinkingEffort.HIGH, viewModel.uiState.value.settings.thinkingEffort)

        viewModel.sendMessage("測試思考深度")
        advanceUntilIdle()

        val metrics = viewModel.uiState.value.activeConversation!!.messages.last().metrics
        assertEquals(ThinkingEffort.HIGH, metrics?.thinkingEffort)
    }

    @Test
    fun migratesLegacySingleProviderSettings() {
        val legacy = LlmSettings(
            baseUrl = "https://api.deepseek.com/v1",
            apiKey = "sk-legacy",
            model = "deepseek-reasoner"
        ).normalized()

        assertEquals(ProviderPreset.DEEPSEEK.id, legacy.activeProviderId)
        assertEquals("sk-legacy", legacy.activeProvider.apiKey)
        assertEquals("deepseek-reasoner", legacy.activeProvider.model)
    }

    @Test
    fun errorDuringStreamMarksAssistantMessageAndRegenerateRecovers() = runTest(testDispatcher) {
        var attempt = 0
        val fakeClient = FakeLlmClient {
            attempt++
            flow {
                if (attempt == 1) {
                    throw LlmApiException("API Key 無效")
                } else {
                    emit(StreamDelta.Content("重新生成成功"))
                    emit(StreamDelta.Done)
                }
            }
        }

        val viewModel = ChatViewModel(
            llmClient = fakeClient,
            settingsStore = FakeSettingsStore(LlmSettings.single("http://localhost:11434/v1", model = "m1")),
            conversationStore = InMemoryConversationStore()
        )
        advanceUntilIdle()

        viewModel.sendMessage("測試重試")
        advanceUntilIdle()

        val afterFailure = viewModel.uiState.value.activeConversation!!.messages.last()
        assertTrue(afterFailure.isError)
        assertEquals("API Key 無效", afterFailure.content)

        viewModel.regenerateLastResponse()
        advanceUntilIdle()

        val afterRetry = viewModel.uiState.value.activeConversation!!.messages.last()
        assertFalse(afterRetry.isError)
        assertEquals("重新生成成功", afterRetry.content)
    }

    @Test
    fun titleTruncationCollapsesNewlines() {
        val longPrompt = "第一行內容\n第二行內容很長很長很長很長很長很長很長"
        val title = ChatViewModel.buildConversationTitle(longPrompt)
        assertFalse(title.contains('\n'))
        assertTrue(title.endsWith("…"))
        assertTrue(title.length <= 25)
    }

    private class FakeSettingsStore(initial: LlmSettings) : SettingsStore {
        private val _settings = MutableStateFlow(initial)
        override val settings: StateFlow<LlmSettings> = _settings
        override fun save(settings: LlmSettings) {
            _settings.value = settings
        }
    }

    private class InMemoryConversationStore : ConversationStore {
        private var stored: List<Conversation> = emptyList()
        override suspend fun loadAll(): List<Conversation> = stored
        override suspend fun saveAll(conversations: List<Conversation>) {
            stored = conversations
        }
    }

    private class FakeLlmClient(
        private val streamFactory: () -> Flow<StreamDelta>
    ) : LlmClient {
        override fun streamChat(settings: LlmSettings, history: List<ChatMessage>): Flow<StreamDelta> =
            streamFactory()

        override suspend fun fetchModels(settings: LlmSettings): Result<List<String>> =
            Result.success(listOf("llama3.2"))

        override suspend fun testConnection(settings: LlmSettings): Result<ConnectionCheckResult> =
            Result.success(ConnectionCheckResult("OK", listOf("llama3.2")))
    }
}
