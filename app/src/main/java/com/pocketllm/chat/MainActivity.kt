package com.pocketllm.chat

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pocketllm.chat.data.local.SharedPreferencesSettingsStore
import com.pocketllm.chat.data.local.androidConversationStore
import com.pocketllm.chat.data.model.ThemeMode
import com.pocketllm.chat.data.remote.MultiProviderLlmClient
import com.pocketllm.chat.ui.ChatViewModel
import com.pocketllm.chat.ui.screens.ChatScreen
import com.pocketllm.chat.ui.screens.SettingsScreen
import com.pocketllm.chat.ui.theme.PocketLlmTheme

private enum class AppRoute {
    CHAT,
    SETTINGS
}

class MainActivity : ComponentActivity() {

    private val llmClient by lazy { MultiProviderLlmClient() }
    private val settingsStore by lazy { SharedPreferencesSettingsStore(applicationContext) }
    private val conversationStore by lazy { androidConversationStore(applicationContext) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val chatViewModel: ChatViewModel = viewModel(
                factory = ChatViewModel.factory(
                    llmClient = llmClient,
                    settingsStore = settingsStore,
                    conversationStore = conversationStore
                )
            )
            val uiState by chatViewModel.uiState.collectAsStateWithLifecycle()
            var route by rememberSaveable { mutableStateOf(AppRoute.CHAT) }
            val useDarkTheme = when (uiState.settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            LaunchedEffect(useDarkTheme) {
                val style = if (useDarkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }

            PocketLlmTheme(
                themeMode = uiState.settings.themeMode,
                language = uiState.settings.language
            ) {
                BackHandler(enabled = route == AppRoute.SETTINGS) {
                    route = AppRoute.CHAT
                }

                Crossfade(targetState = route, label = "routeTransition") { currentRoute ->
                    when (currentRoute) {
                        AppRoute.CHAT -> ChatScreen(
                            uiState = uiState,
                            onInputChanged = chatViewModel::onInputChanged,
                            onSend = { chatViewModel.sendMessage() },
                            onSendPrompt = { prompt -> chatViewModel.sendMessage(prompt) },
                            onStop = chatViewModel::stopStreaming,
                            onRegenerate = chatViewModel::regenerateLastResponse,
                            onNewChat = chatViewModel::startNewConversation,
                            onSelectConversation = chatViewModel::selectConversation,
                            onDeleteConversation = chatViewModel::deleteConversation,
                            onClearConversation = chatViewModel::clearActiveConversation,
                            onSelectProvider = chatViewModel::selectProvider,
                            onQuickSelectModel = chatViewModel::quickSelectProviderAndModel,
                            onSelectThinkingEffort = chatViewModel::updateThinkingEffort,
                            onFetchModels = { providerId ->
                                chatViewModel.fetchModels(uiState.settings.withActiveProvider(providerId))
                            },
                            onOpenSettings = { route = AppRoute.SETTINGS },
                            onShowNotice = chatViewModel::showNotice,
                            onConsumeSnackbar = chatViewModel::consumeSnackbar
                        )

                        AppRoute.SETTINGS -> SettingsScreen(
                            settings = uiState.settings,
                            isTestingConnection = uiState.isTestingConnection,
                            connectionStatus = uiState.connectionStatus,
                            modelsByProvider = uiState.modelsByProvider,
                            isFetchingModels = uiState.isFetchingModels,
                            onBack = { route = AppRoute.CHAT },
                            onSave = chatViewModel::saveSettings,
                            onTestConnection = chatViewModel::testConnection,
                            onFetchModels = chatViewModel::fetchModels,
                            onClearConnectionStatus = chatViewModel::clearConnectionStatus
                        )
                    }
                }
            }
        }
    }
}
