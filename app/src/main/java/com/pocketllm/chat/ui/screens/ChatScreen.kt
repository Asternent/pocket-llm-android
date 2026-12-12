package com.pocketllm.chat.ui.screens

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pocketllm.chat.BuildConfig
import com.pocketllm.chat.data.model.Conversation
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.MetricsFormatter
import com.pocketllm.chat.data.model.ProviderConfig
import com.pocketllm.chat.data.model.ThinkingEffort
import com.pocketllm.chat.data.remote.ApiEndpointResolver
import com.pocketllm.chat.ui.ChatUiState
import com.pocketllm.chat.ui.ChatViewModel
import com.pocketllm.chat.ui.ConversationStats
import com.pocketllm.chat.ui.LiveStreamStats
import com.pocketllm.chat.ui.components.AppIcons
import com.pocketllm.chat.ui.components.MessageItem
import com.pocketllm.chat.ui.components.PromptGutter
import com.pocketllm.chat.ui.components.TermButton
import com.pocketllm.chat.ui.components.TermSpinner
import com.pocketllm.chat.ui.components.TermTextAction
import com.pocketllm.chat.ui.components.TermToken
import com.pocketllm.chat.ui.theme.Term
import com.pocketllm.chat.ui.theme.TermType
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SessionMode { IDLE, STREAMING, ERROR }

@Composable
fun ChatScreen(
    uiState: ChatUiState,
    onInputChanged: (String) -> Unit,
    onSend: () -> Unit,
    onSendPrompt: (String) -> Unit,
    onStop: () -> Unit,
    onRegenerate: () -> Unit,
    onNewChat: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onClearConversation: () -> Unit,
    onSelectProvider: (String) -> Unit,
    onQuickSelectModel: (providerId: String, model: String) -> Unit,
    onSelectThinkingEffort: (ThinkingEffort) -> Unit,
    onFetchModels: (providerId: String) -> Unit,
    onOpenSettings: () -> Unit,
    onShowNotice: (String) -> Unit,
    onConsumeSnackbar: () -> Unit
) {
    val c = Term.colors
    val s = Term.strings
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var showClearDialog by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showThinkingPicker by remember { mutableStateOf(false) }
    var showStatsSheet by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Conversation?>(null) }

    val activeConversation = uiState.activeConversation
    val messages = activeConversation?.messages.orEmpty()
    val conversationStats = uiState.conversationStats
    val mode = when {
        uiState.isStreaming -> SessionMode.STREAMING
        messages.lastOrNull()?.isError == true -> SessionMode.ERROR
        else -> SessionMode.IDLE
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            onConsumeSnackbar()
        }
    }

    val isNearBottom by remember {
        derivedStateOf {
            val totalItems = listState.layoutInfo.totalItemsCount
            if (totalItems == 0) return@derivedStateOf true
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= totalItems - 2
        }
    }

    // Follow streaming output only while the user is already at the bottom.
    val lastMessageLength = messages.lastOrNull()?.let { it.content.length + it.reasoning.length } ?: 0
    LaunchedEffect(messages.size, lastMessageLength) {
        if (messages.isNotEmpty() && isNearBottom) {
            listState.scrollToItem(messages.lastIndex)
        }
    }

    val copyText: (String) -> Unit = { text ->
        clipboard.setText(AnnotatedString(text))
        onShowNotice(s.copiedToClipboard)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            SessionDrawer(
                conversations = uiState.conversations,
                activeId = uiState.activeConversationId,
                onNewChat = {
                    onNewChat()
                    scope.launch { drawerState.close() }
                },
                onSelect = { id ->
                    onSelectConversation(id)
                    scope.launch { drawerState.close() }
                },
                onDelete = { conv -> pendingDelete = conv },
                onOpenSettings = {
                    scope.launch { drawerState.close() }
                    onOpenSettings()
                }
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(c.bg)
                .imePadding()
        ) {
            ChatTopBar(
                title = activeConversation?.let { s.displayTitle(it.title, it.messages.isEmpty()) } ?: s.newChat,
                hasMessages = messages.isNotEmpty(),
                hasStats = conversationStats != null,
                onMenu = { scope.launch { drawerState.open() } },
                onNewChat = onNewChat,
                onSettings = onOpenSettings,
                onOpenStats = { showStatsSheet = true },
                onClear = { showClearDialog = true }
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (messages.isEmpty()) {
                    BootScreen(
                        settings = uiState.settings,
                        needsSetup = uiState.needsApiSetup,
                        onSelectProvider = onSelectProvider,
                        onOpenSettings = onOpenSettings,
                        onStarter = onSendPrompt,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 16.dp,
                            bottom = 20.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        itemsIndexed(
                            items = messages,
                            key = { _, msg -> msg.id }
                        ) { index, message ->
                            MessageItem(
                                message = message,
                                isStreamingThisMessage = uiState.isStreaming &&
                                    uiState.streamingMessageId == message.id,
                                canRegenerate = index == messages.lastIndex && !uiState.isStreaming,
                                showMetrics = uiState.settings.showMetrics,
                                liveStats = uiState.liveStats,
                                onCopyText = copyText,
                                onRegenerate = onRegenerate
                            )
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = !isNearBottom,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 12.dp)
                    ) {
                        val shape = RoundedCornerShape(3.dp)
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(shape)
                                .background(c.bar)
                                .border(1.dp, c.line, shape)
                                .clickable(onClickLabel = s.scrollToLatest, role = Role.Button) {
                                    scope.launch {
                                        if (messages.isNotEmpty()) {
                                            listState.animateScrollToItem(messages.lastIndex)
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = AppIcons.ArrowDown,
                                contentDescription = s.scrollToLatest,
                                tint = c.text,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) { data ->
                    val shape = RoundedCornerShape(3.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(c.raised)
                            .border(1.dp, c.line, shape)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(text = "› ", style = TermType.smallStrong, color = c.accent)
                        Text(text = data.visuals.message, style = TermType.small, color = c.text)
                    }
                }
            }

            StatusLine(
                mode = mode,
                provider = uiState.settings.activeProvider,
                thinkingEffort = uiState.settings.thinkingEffort,
                temperature = uiState.settings.temperature,
                stream = uiState.settings.streamResponses,
                showMetrics = uiState.settings.showMetrics,
                liveStats = uiState.liveStats,
                sessionStats = conversationStats,
                onModelClick = { showModelPicker = true },
                onThinkingClick = { showThinkingPicker = true },
                onStatsClick = { if (conversationStats != null) showStatsSheet = true }
            )

            Composer(
                value = uiState.inputText,
                onValueChange = onInputChanged,
                isStreaming = uiState.isStreaming,
                onSend = onSend,
                onStop = onStop,
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            )
        }
    }

    if (showClearDialog) {
        ConfirmDialog(
            title = s.clearDialogTitle,
            body = s.clearDialogBody,
            confirmLabel = s.clear,
            onConfirm = {
                showClearDialog = false
                onClearConversation()
            },
            onDismiss = { showClearDialog = false }
        )
    }

    pendingDelete?.let { conv ->
        ConfirmDialog(
            title = s.deleteDialogTitle,
            body = s.deleteDialogBody(s.displayTitle(conv.title, conv.messages.isEmpty())),
            confirmLabel = s.delete,
            onConfirm = {
                pendingDelete = null
                onDeleteConversation(conv.id)
            },
            onDismiss = { pendingDelete = null }
        )
    }

    if (showModelPicker) {
        ModelPickerSheet(
            providers = uiState.settings.providers,
            activeProviderId = uiState.settings.activeProvider.id,
            modelsForProvider = uiState::modelsForProvider,
            isFetching = uiState.isFetchingModels,
            onFetch = onFetchModels,
            onPick = { providerId, model ->
                showModelPicker = false
                onQuickSelectModel(providerId, model)
            },
            onOpenSettings = {
                showModelPicker = false
                onOpenSettings()
            },
            onDismiss = { showModelPicker = false }
        )
    }

    if (showStatsSheet && conversationStats != null) {
        SessionStatsSheet(
            title = activeConversation?.let { s.displayTitle(it.title, it.messages.isEmpty()) } ?: s.newChat,
            stats = conversationStats,
            onDismiss = { showStatsSheet = false }
        )
    }

    if (showThinkingPicker) {
        ThinkingEffortSheet(
            provider = uiState.settings.activeProvider,
            current = uiState.settings.thinkingEffort,
            onSelect = { effort ->
                showThinkingPicker = false
                onSelectThinkingEffort(effort)
            },
            onDismiss = { showThinkingPicker = false }
        )
    }
}

@Composable
private fun ChatTopBar(
    title: String,
    hasMessages: Boolean,
    hasStats: Boolean,
    onMenu: () -> Unit,
    onNewChat: () -> Unit,
    onSettings: () -> Unit,
    onOpenStats: () -> Unit,
    onClear: () -> Unit
) {
    val c = Term.colors
    val s = Term.strings
    var showMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.bg)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarIcon(AppIcons.Menu, s.openDrawer, onMenu)
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = c.faint)) { append("~/") }
                    append(title)
                },
                style = TermType.title,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            )
            BarIcon(AppIcons.Plus, s.newChat, onNewChat)
            BarIcon(AppIcons.Tune, s.settings, onSettings)
            if (hasMessages) {
                Box {
                    BarIcon(AppIcons.More, s.moreOptions) { showMenu = true }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        if (hasStats) {
                            DropdownMenuItem(
                                text = {
                                    Text(text = s.sessionStats, style = TermType.small, color = c.text)
                                },
                                onClick = {
                                    showMenu = false
                                    onOpenStats()
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(text = s.clearConversation, style = TermType.small, color = c.danger)
                            },
                            onClick = {
                                showMenu = false
                                onClear()
                            }
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = c.line, thickness = 1.dp)
    }
}

@Composable
private fun BarIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Term.colors.dim,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** vim/tmux-style status line: mode block, provider/model switcher, thinking depth, live speed or session tokens. */
@Composable
private fun StatusLine(
    mode: SessionMode,
    provider: ProviderConfig,
    thinkingEffort: ThinkingEffort,
    temperature: Float,
    stream: Boolean,
    showMetrics: Boolean,
    liveStats: LiveStreamStats?,
    sessionStats: ConversationStats?,
    onModelClick: () -> Unit,
    onThinkingClick: () -> Unit,
    onStatsClick: () -> Unit
) {
    val c = Term.colors
    val s = Term.strings
    val (label, blockBg, blockFg) = when (mode) {
        SessionMode.STREAMING -> Triple(s.modeStreaming, c.accent, c.onAccent)
        SessionMode.ERROR -> Triple(s.modeError, c.danger, c.bg)
        SessionMode.IDLE -> Triple(s.modeIdle, c.raised, c.text)
    }

    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = c.line, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .background(c.bar),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .background(blockBg)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = TermType.tiny.copy(fontWeight = FontWeight.Bold),
                    color = blockFg
                )
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(onClickLabel = s.switchProviderAndModel, role = Role.Button, onClick = onModelClick)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = c.dim)) { append(provider.name) }
                        withStyle(SpanStyle(color = c.faint)) { append("/") }
                        withStyle(
                            SpanStyle(color = if (provider.model.isBlank()) c.danger else c.text)
                        ) {
                            append(provider.model.ifBlank { s.unsetModel })
                        }
                        withStyle(SpanStyle(color = c.dim)) { append(" ▾") }
                    },
                    style = TermType.tiny,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (mode != SessionMode.STREAMING) {
                val activeThinking = thinkingEffort == ThinkingEffort.LOW ||
                    thinkingEffort == ThinkingEffort.MEDIUM ||
                    thinkingEffort == ThinkingEffort.HIGH
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clickable(onClickLabel = s.thinkingDepthLabel, role = Role.Button, onClick = onThinkingClick)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${s.thinkingPrefix}:${s.thinkingShortLabel(thinkingEffort)}",
                        style = if (activeThinking) {
                            TermType.tiny.copy(fontWeight = FontWeight.Medium)
                        } else {
                            TermType.tiny
                        },
                        color = if (activeThinking) c.accent else c.dim
                    )
                }
            }

            when {
                mode == SessionMode.STREAMING && showMetrics && liveStats != null -> {
                    Row(
                        modifier = Modifier.padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val spd = liveStats.tokensPerSecond
                        if (spd != null) {
                            Text(
                                text = MetricsFormatter.formatSpeed(spd, estimated = true),
                                style = TermType.tiny.copy(fontWeight = FontWeight.Medium),
                                color = c.accent
                            )
                        } else {
                            Text(
                                text = s.waitingFirstToken,
                                style = TermType.tiny,
                                color = c.dim
                            )
                        }
                        Text(
                            text = MetricsFormatter.formatDuration(liveStats.elapsedMs),
                            style = TermType.tiny,
                            color = c.dim
                        )
                    }
                }

                showMetrics && sessionStats != null -> {
                    val est = if (sessionStats.hasEstimated) "~" else ""
                    Row(
                        modifier = Modifier
                            .fillMaxHeight()
                            .clickable(onClickLabel = s.sessionStats, role = Role.Button, onClick = onStatsClick)
                            .padding(start = 6.dp, end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Σ $est${MetricsFormatter.formatCompactCount(sessionStats.totalTokens)}",
                            style = TermType.tiny.copy(fontWeight = FontWeight.Medium),
                            color = c.accent
                        )
                    }
                }

                else -> {
                    Text(
                        text = String.format(Locale.US, "t=%.1f", temperature),
                        style = TermType.tiny,
                        color = c.dim,
                        modifier = Modifier.padding(start = 4.dp, end = 10.dp)
                    )
                }
            }
        }
    }
}

/** Command line: `>` prompt, input, return key. Input text aligns with message text above. */
@Composable
private fun Composer(
    value: String,
    onValueChange: (String) -> Unit,
    isStreaming: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Term.colors
    val s = Term.strings
    val canSend = value.isNotBlank() && !isStreaming
    val shape = RoundedCornerShape(3.dp)

    Row(
        modifier = modifier
            .background(c.bg)
            .padding(start = 16.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 44.dp)
                .padding(vertical = 11.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = ">",
                style = TermType.bodyStrong.copy(fontWeight = FontWeight.Bold),
                color = if (isStreaming) c.faint else c.accent,
                modifier = Modifier.width(PromptGutter)
            )
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        text = if (isStreaming) s.inputStreamingPlaceholder else s.inputPlaceholder,
                        style = TermType.body,
                        color = c.dim
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = TermType.body.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        if (isStreaming) {
            Box(
                modifier = Modifier
                    .padding(bottom = 2.dp)
                    .size(40.dp)
                    .clip(shape)
                    .border(1.dp, c.danger, shape)
                    .clickable(onClickLabel = s.stopGenerating, role = Role.Button, onClick = onStop),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.Stop,
                    contentDescription = s.stopGenerating,
                    tint = c.danger,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .padding(bottom = 2.dp)
                    .size(40.dp)
                    .clip(shape)
                    .background(if (canSend) c.accent else c.raised)
                    .clickable(
                        enabled = canSend,
                        onClickLabel = s.sendMessage,
                        role = Role.Button,
                        onClick = onSend
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AppIcons.Return,
                    contentDescription = s.sendMessage,
                    tint = if (canSend) c.onAccent else c.faint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** Empty state reads like a boot log: active provider config, quick switcher, then example prompts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BootScreen(
    settings: LlmSettings,
    needsSetup: Boolean,
    onSelectProvider: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onStarter: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Term.colors
    val s = Term.strings
    val provider = settings.activeProvider
    val isLocal = ApiEndpointResolver.isLocalEndpoint(provider.baseUrl)
    val endpoint = provider.baseUrl
        .removePrefix("https://")
        .removePrefix("http://")
        .ifBlank { s.unset }
    val keyValue = when {
        provider.apiKey.isNotBlank() -> maskKey(provider.apiKey)
        isLocal -> s.notRequiredLocal
        else -> s.unset
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 24.dp)
    ) {
        Text(
            text = "pocketllm ${BuildConfig.VERSION_NAME}",
            style = TermType.title,
            color = c.text
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = s.appSubtitle,
            style = TermType.small,
            color = c.dim
        )

        Spacer(Modifier.height(20.dp))
        ConfigLine("provider", "${provider.name} (${s.protocolLabel(provider.protocol)})")
        ConfigLine("endpoint", endpoint, isProblem = provider.baseUrl.isBlank())
        ConfigLine("model", provider.model.ifBlank { s.unset }, isProblem = provider.model.isBlank())
        ConfigLine("api key", keyValue, isProblem = provider.apiKey.isBlank() && !isLocal)
        ConfigLine("stream", if (settings.streamResponses) s.on else s.off)
        ConfigLine("temp", String.format(Locale.US, "%.1f", settings.temperature))
        ConfigLine("thinking", s.thinkingLabel(settings.thinkingEffort))

        if (settings.providers.size > 1) {
            Spacer(Modifier.height(18.dp))
            Text(text = s.sectionProviders, style = TermType.small, color = c.dim)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                settings.providers.forEach { p ->
                    val marker = if (p.isReady) " •" else ""
                    TermToken(
                        label = p.name + marker,
                        selected = p.id == provider.id,
                        onClick = { onSelectProvider(p.id) }
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        if (needsSetup) {
            Row {
                Text(text = "! ", style = TermType.smallStrong, color = c.danger)
                Text(
                    text = s.providerSetupWarning(provider.name),
                    style = TermType.small,
                    color = c.text
                )
            }
            Spacer(Modifier.height(16.dp))
            TermButton(
                text = s.configureConnection,
                onClick = onOpenSettings,
                filled = true,
                modifier = Modifier.widthIn(min = 160.dp)
            )
        } else {
            Text(text = s.sectionTryAsking, style = TermType.small, color = c.dim)
            Spacer(Modifier.height(6.dp))
            s.starters.forEach { prompt ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(2.dp))
                        .clickable(onClickLabel = s.sendMessage) { onStarter(prompt) }
                        .heightIn(min = 44.dp)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = "$",
                        style = TermType.bodyStrong,
                        color = c.accent,
                        modifier = Modifier.width(PromptGutter)
                    )
                    Text(text = prompt, style = TermType.body, color = c.text)
                }
            }
        }
    }
}

@Composable
private fun ConfigLine(key: String, value: String, isProblem: Boolean = false) {
    val c = Term.colors
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(
            text = key,
            style = TermType.small,
            color = c.dim,
            modifier = Modifier.width(88.dp)
        )
        Text(
            text = value,
            style = TermType.small,
            color = if (isProblem) c.danger else c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun maskKey(key: String): String {
    val trimmed = key.trim()
    if (trimmed.length <= 8) return "•".repeat(trimmed.length)
    return trimmed.take(3) + "…" + trimmed.takeLast(4)
}

@Composable
private fun SessionDrawer(
    conversations: List<Conversation>,
    activeId: String?,
    onNewChat: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (Conversation) -> Unit,
    onOpenSettings: () -> Unit
) {
    val c = Term.colors
    val s = Term.strings
    val dateFormat = remember { SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()) }

    ModalDrawerSheet(
        drawerShape = RectangleShape,
        drawerContainerColor = c.bar,
        drawerTonalElevation = 0.dp,
        modifier = Modifier.width(304.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = c.faint)) { append("~/") }
                        append("sessions")
                    },
                    style = TermType.title,
                    color = c.text,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${conversations.count { it.messages.isNotEmpty() }}",
                    style = TermType.tiny,
                    color = c.dim
                )
            }
            HorizontalDivider(color = c.line, thickness = 1.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onNewChat)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "+",
                    style = TermType.bodyStrong.copy(fontWeight = FontWeight.Bold),
                    color = c.accent,
                    modifier = Modifier.width(PromptGutter)
                )
                Text(text = s.newChat, style = TermType.bodyStrong, color = c.accent)
            }
            HorizontalDivider(color = c.line, thickness = 1.dp)

            LazyColumn(modifier = Modifier.weight(1f)) {
                items(conversations, key = { it.id }) { conv ->
                    val selected = conv.id == activeId
                    val stats = remember(conv.messages) { ChatViewModel.summarizeConversation(conv) }
                    val tokenTag = stats?.let {
                        val est = if (it.hasEstimated) "~" else ""
                        "   Σ $est${MetricsFormatter.formatCompactCount(it.totalTokens)}"
                    }.orEmpty()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (selected) c.raised else c.bar)
                            .drawBehind {
                                if (selected) {
                                    drawRect(color = c.accent, size = Size(3.dp.toPx(), size.height))
                                }
                            }
                            .clickable { onSelect(conv.id) }
                            .padding(start = 16.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val convTitle = s.displayTitle(conv.title, conv.messages.isEmpty())
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = convTitle,
                                style = if (selected) TermType.bodyStrong else TermType.body,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${dateFormat.format(Date(conv.updatedAt))}   ${s.messagesCount(conv.messages.size)}$tokenTag",
                                style = TermType.tiny,
                                color = c.dim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (conversations.size > 1 || conv.messages.isNotEmpty()) {
                            IconButton(
                                onClick = { onDelete(conv) },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = AppIcons.Close,
                                    contentDescription = "${s.delete} $convTitle",
                                    tint = c.faint,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = c.line, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button, onClick = onOpenSettings)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = AppIcons.Tune,
                    contentDescription = null,
                    tint = c.dim,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(text = s.providerAndSettings, style = TermType.body, color = c.text)
            }
        }
    }
}

/** fzf-style provider + model finder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPickerSheet(
    providers: List<ProviderConfig>,
    activeProviderId: String,
    modelsForProvider: (String) -> List<String>,
    isFetching: Boolean,
    onFetch: (String) -> Unit,
    onPick: (providerId: String, model: String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = Term.colors
    val s = Term.strings
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var browsingProviderId by remember(activeProviderId) { mutableStateOf(activeProviderId) }
    val browsingProvider = providers.firstOrNull { it.id == browsingProviderId } ?: providers.first()
    val models = modelsForProvider(browsingProvider.id)

    var query by remember(browsingProvider.id) { mutableStateOf("") }
    val trimmedQuery = query.trim()
    val filtered = remember(trimmedQuery, models) {
        if (trimmedQuery.isEmpty()) models else models.filter { it.contains(trimmedQuery, ignoreCase = true) }
    }
    val showCustom = trimmedQuery.isNotEmpty() && models.none { it.equals(trimmedQuery, ignoreCase = true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
        containerColor = c.bar,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 32.dp, height = 3.dp)
                    .background(c.line)
            )
        }
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 10.dp, top = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.switchProviderAndModel,
                    style = TermType.title,
                    color = c.text,
                    modifier = Modifier.weight(1f)
                )
                if (isFetching) {
                    TermSpinner()
                    Spacer(Modifier.width(6.dp))
                    Text(text = s.loading, style = TermType.small, color = c.dim)
                } else {
                    TermTextAction(label = s.loadModels, onClick = { onFetch(browsingProvider.id) })
                }
            }

            // Provider tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                providers.forEach { p ->
                    val readySuffix = if (p.isReady) " •" else ""
                    TermToken(
                        label = p.name + readySuffix,
                        selected = p.id == browsingProvider.id,
                        onClick = { browsingProviderId = p.id }
                    )
                }
            }

            if (!browsingProvider.isReady) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.pickerMissingConfig(browsingProvider.name),
                        style = TermType.tiny,
                        color = c.danger,
                        modifier = Modifier.weight(1f)
                    )
                    TermTextAction(label = s.openSettings, color = c.accent, onClick = onOpenSettings)
                }
            }

            Spacer(Modifier.height(4.dp))

            val shape = RoundedCornerShape(3.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(shape)
                    .background(c.bg)
                    .border(1.dp, c.line, shape)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = ">",
                    style = TermType.bodyStrong.copy(fontWeight = FontWeight.Bold),
                    color = c.accent,
                    modifier = Modifier.width(PromptGutter)
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(text = s.pickerSearchHint, style = TermType.body, color = c.dim)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TermType.body.copy(color = c.text),
                        cursorBrush = SolidColor(c.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            when {
                                filtered.size == 1 -> onPick(browsingProvider.id, filtered.first())
                                trimmedQuery.isNotEmpty() -> onPick(browsingProvider.id, trimmedQuery)
                                browsingProvider.model.isNotBlank() -> onPick(browsingProvider.id, browsingProvider.model)
                            }
                        }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (models.isNotEmpty()) {
                    Text(
                        text = "${filtered.size}/${models.size}",
                        style = TermType.tiny,
                        color = c.dim
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
            ) {
                if (showCustom) {
                    item(key = "__custom") {
                        PickerRow(
                            label = s.useCustomModel(browsingProvider.name, trimmedQuery),
                            selected = false,
                            accentLabel = true,
                            onClick = { onPick(browsingProvider.id, trimmedQuery) }
                        )
                    }
                }
                if (browsingProvider.model.isNotBlank() &&
                    models.none { it == browsingProvider.model } &&
                    (trimmedQuery.isEmpty() || browsingProvider.model.contains(trimmedQuery, ignoreCase = true))
                ) {
                    item(key = "__current_default") {
                        PickerRow(
                            label = browsingProvider.model,
                            selected = browsingProvider.id == activeProviderId,
                            onClick = { onPick(browsingProvider.id, browsingProvider.model) }
                        )
                    }
                }
                items(filtered, key = { it }) { model ->
                    PickerRow(
                        label = model,
                        selected = browsingProvider.id == activeProviderId && model == browsingProvider.model,
                        onClick = { onPick(browsingProvider.id, model) }
                    )
                }
                if (models.isEmpty() && trimmedQuery.isEmpty()) {
                    item(key = "__empty") {
                        Text(
                            text = s.pickerEmptyHint(
                                browsingProvider.name,
                                s.protocolLabel(browsingProvider.protocol),
                                browsingProvider.model.ifBlank { s.unset }
                            ),
                            style = TermType.small,
                            color = c.dim,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accentLabel: Boolean = false
) {
    val c = Term.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) c.raised else c.bar)
            .clickable(onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (selected) "▌" else "",
            style = TermType.body,
            color = c.accent,
            modifier = Modifier.width(PromptGutter)
        )
        Text(
            text = label,
            style = if (selected) TermType.bodyStrong else TermType.body,
            color = if (selected || accentLabel) c.accent else c.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Session-wide token & speed profiler modal sheet (`~/stats`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionStatsSheet(
    title: String,
    stats: ConversationStats,
    onDismiss: () -> Unit
) {
    val c = Term.colors
    val s = Term.strings
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val est = if (stats.hasEstimated) "~" else ""

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
        containerColor = c.bar,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 32.dp, height = 3.dp)
                    .background(c.line)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = c.faint)) { append("~/stats  ") }
                    append(title)
                },
                style = TermType.title,
                color = c.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            HorizontalDivider(color = c.line, thickness = 1.dp)

            ConfigLine("turns", s.turnsCount(stats.responseCount))
            ConfigLine("prompt", "$est${stats.totalPromptTokens} tok")
            ConfigLine("output", "$est${stats.totalCompletionTokens} tok")
            ConfigLine("total", "$est${stats.totalTokens} tok")
            if (stats.totalCachedTokens > 0) {
                ConfigLine("cache", "${stats.totalCachedTokens} hit")
            }
            if (stats.totalReasoningTokens > 0) {
                ConfigLine("think", "$est${stats.totalReasoningTokens} tok")
            }
            stats.averageTokPerSec?.let { avg ->
                ConfigLine("avg speed", MetricsFormatter.formatSpeed(avg, stats.hasEstimated))
            }
            stats.averageTtftMs?.let { ttft ->
                ConfigLine("avg ttft", MetricsFormatter.formatDuration(ttft))
            }
            ConfigLine("duration", MetricsFormatter.formatDuration(stats.totalDurationMs))
            if (stats.modelsUsed.isNotEmpty()) {
                ConfigLine("models", stats.modelsUsed.joinToString(", "))
            }
            if (stats.hasEstimated) {
                Text(
                    text = s.statsEstimatedFootnote,
                    style = TermType.tiny,
                    color = c.faint,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** Quick thinking effort selector sheet (`~/thinking`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThinkingEffortSheet(
    provider: ProviderConfig,
    current: ThinkingEffort,
    onSelect: (ThinkingEffort) -> Unit,
    onDismiss: () -> Unit
) {
    val c = Term.colors
    val s = Term.strings
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
        containerColor = c.bar,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 32.dp, height = 3.dp)
                    .background(c.line)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = c.faint)) { append("~/") }
                        append("thinking")
                    },
                    style = TermType.title,
                    color = c.text
                )
                Text(
                    text = "${provider.name} (${s.protocolLabel(provider.protocol)})",
                    style = TermType.tiny,
                    color = c.dim
                )
            }
            HorizontalDivider(color = c.line, thickness = 1.dp)

            ThinkingEffort.entries.forEach { effort ->
                val selected = effort == current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (selected) c.raised else c.bar)
                        .clickable { onSelect(effort) }
                        .heightIn(min = 50.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selected) "▌" else "",
                        style = TermType.body,
                        color = c.accent,
                        modifier = Modifier.width(PromptGutter)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = s.thinkingLabel(effort),
                            style = if (selected) TermType.bodyStrong else TermType.body,
                            color = if (selected) c.accent else c.text
                        )
                        Text(
                            text = s.protocolHint(effort, provider.protocol),
                            style = TermType.tiny,
                            color = c.dim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Text(
                text = s.thinkingFallbackNote,
                style = TermType.tiny,
                color = c.faint,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = Term.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.bar,
        title = { Text(text = title, style = TermType.title, color = c.text) },
        text = { Text(text = body, style = TermType.small, color = c.dim) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = "[$confirmLabel]", style = TermType.smallStrong, color = c.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "[${Term.strings.cancel}]", style = TermType.small, color = c.dim)
            }
        }
    )
}
