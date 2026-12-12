package com.pocketllm.chat.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pocketllm.chat.data.local.ConversationStore
import com.pocketllm.chat.data.local.SettingsStore
import com.pocketllm.chat.data.model.Conversation
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.ThinkingEffort
import com.pocketllm.chat.data.remote.LlmClient
import com.pocketllm.chat.domain.ChatController
import kotlinx.coroutines.flow.StateFlow

typealias ConnectionTestStatus = com.pocketllm.chat.domain.ConnectionTestStatus
typealias LiveStreamStats = com.pocketllm.chat.domain.LiveStreamStats
typealias ConversationStats = com.pocketllm.chat.domain.ConversationStats
typealias ChatUiState = com.pocketllm.chat.domain.ChatUiState

/** Android ViewModel delegating all logic to shared `:core` [ChatController]. */
class ChatViewModel(
    llmClient: LlmClient,
    settingsStore: SettingsStore,
    conversationStore: ConversationStore
) : ViewModel() {

    private val controller = ChatController(
        scope = viewModelScope,
        llmClient = llmClient,
        settingsStore = settingsStore,
        conversationStore = conversationStore
    )

    val uiState: StateFlow<ChatUiState> = controller.uiState

    fun onInputChanged(text: String) = controller.onInputChanged(text)
    fun sendMessage(overridePrompt: String? = null) = controller.sendMessage(overridePrompt)
    fun stopStreaming() = controller.stopStreaming()
    fun regenerateLastResponse() = controller.regenerateLastResponse()
    fun startNewConversation() = controller.startNewConversation()
    fun selectConversation(conversationId: String) = controller.selectConversation(conversationId)
    fun deleteConversation(conversationId: String) = controller.deleteConversation(conversationId)
    fun clearActiveConversation() = controller.clearActiveConversation()
    fun saveSettings(updated: LlmSettings) = controller.saveSettings(updated)
    fun selectProvider(providerId: String) = controller.selectProvider(providerId)
    fun quickSelectProviderAndModel(providerId: String, modelName: String) =
        controller.quickSelectProviderAndModel(providerId, modelName)
    fun updateThinkingEffort(effort: ThinkingEffort) = controller.updateThinkingEffort(effort)
    fun testConnection(draftSettings: LlmSettings) = controller.testConnection(draftSettings)
    fun fetchModels(draftSettings: LlmSettings) = controller.fetchModels(draftSettings)
    fun clearConnectionStatus() = controller.clearConnectionStatus()
    fun consumeSnackbar() = controller.consumeSnackbar()
    fun showNotice(message: String) = controller.showNotice(message)

    companion object {
        fun buildConversationTitle(prompt: String): String =
            ChatController.buildConversationTitle(prompt)

        fun summarizeConversation(conversation: Conversation?): ConversationStats? =
            ChatController.summarizeConversation(conversation)

        fun factory(
            llmClient: LlmClient,
            settingsStore: SettingsStore,
            conversationStore: ConversationStore
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ChatViewModel(llmClient, settingsStore, conversationStore) as T
            }
        }
    }
}
