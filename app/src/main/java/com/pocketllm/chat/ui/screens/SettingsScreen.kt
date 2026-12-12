package com.pocketllm.chat.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pocketllm.chat.data.model.ApiProtocol
import com.pocketllm.chat.data.model.AppLanguage
import com.pocketllm.chat.data.model.LlmSettings
import com.pocketllm.chat.data.model.ProviderConfig
import com.pocketllm.chat.data.model.ProviderPreset
import com.pocketllm.chat.data.model.ThemeMode
import com.pocketllm.chat.data.model.ThinkingEffort
import com.pocketllm.chat.data.remote.ApiEndpointResolver
import com.pocketllm.chat.domain.ConnectionTestStatus
import com.pocketllm.chat.i18n.Strings
import com.pocketllm.chat.ui.components.AppIcons
import com.pocketllm.chat.ui.components.TermButton
import com.pocketllm.chat.ui.components.TermSpinner
import com.pocketllm.chat.ui.components.TermTextAction
import com.pocketllm.chat.ui.components.TermToken
import com.pocketllm.chat.ui.theme.Term
import com.pocketllm.chat.ui.theme.TermType
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: LlmSettings,
    isTestingConnection: Boolean,
    connectionStatus: ConnectionTestStatus?,
    modelsByProvider: Map<String, List<String>>,
    isFetchingModels: Boolean,
    onBack: () -> Unit,
    onSave: (LlmSettings) -> Unit,
    onTestConnection: (LlmSettings) -> Unit,
    onFetchModels: (LlmSettings) -> Unit,
    onClearConnectionStatus: () -> Unit
) {
    val c = Term.colors
    var providers by remember(settings) { mutableStateOf(settings.providers) }
    var selectedProviderId by remember(settings) { mutableStateOf(settings.activeProvider.id) }
    var systemPrompt by remember(settings) { mutableStateOf(settings.systemPrompt) }
    var temperature by remember(settings) { mutableFloatStateOf(settings.temperature) }
    var streamResponses by remember(settings) { mutableStateOf(settings.streamResponses) }
    var showMetrics by remember(settings) { mutableStateOf(settings.showMetrics) }
    var thinkingEffort by remember(settings) { mutableStateOf(settings.thinkingEffort) }
    var themeMode by remember(settings) { mutableStateOf(settings.themeMode) }
    var language by remember(settings) { mutableStateOf(settings.language) }
    var showApiKey by remember { mutableStateOf(false) }

    val s = remember(language) { Strings.resolve(language) }

    DisposableEffect(Unit) {
        onDispose { onClearConnectionStatus() }
    }

    val editing = providers.firstOrNull { it.id == selectedProviderId } ?: providers.first()

    fun updateEditing(transform: (ProviderConfig) -> ProviderConfig) {
        providers = providers.map { if (it.id == editing.id) transform(it) else it }
    }

    fun snapTemp(raw: Float): Float = ((raw.coerceIn(0f, 2f) * 10f).roundToInt() / 10f)

    fun currentDraft(): LlmSettings = LlmSettings(
        providers = providers,
        activeProviderId = editing.id,
        systemPrompt = systemPrompt,
        temperature = snapTemp(temperature),
        streamResponses = streamResponses,
        showMetrics = showMetrics,
        thinkingEffort = thinkingEffort,
        themeMode = themeMode,
        language = language
    )

    val resolvedPreview = remember(editing.protocol, editing.baseUrl, editing.model) {
        ApiEndpointResolver.previewEndpoint(editing.protocol, editing.baseUrl, editing.model)
    }
    val isLocalEndpoint = remember(editing.baseUrl) {
        ApiEndpointResolver.isLocalEndpoint(editing.baseUrl)
    }
    val discoveredModels = modelsByProvider[editing.id]?.takeIf { it.isNotEmpty() }
        ?: editing.cachedModels

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bg)
            .imePadding()
    ) {
        // Header: ←  ~/config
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
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = AppIcons.Back,
                        contentDescription = s.backToChat,
                        tint = c.dim,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = c.faint)) { append("~/") }
                        append("config")
                    },
                    style = TermType.title,
                    color = c.text,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
            HorizontalDivider(color = c.line, thickness = 1.dp)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Saved providers list
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.sectionProvidersEdit,
                        style = TermType.small,
                        color = c.dim,
                        modifier = Modifier.weight(1f)
                    )
                    TermTextAction(
                        label = s.addProvider,
                        color = c.accent,
                        onClick = {
                            val newProvider = ProviderConfig(
                                id = UUID.randomUUID().toString(),
                                name = s.customProviderIndexed(providers.size + 1),
                                protocol = ApiProtocol.OPENAI_COMPAT,
                                baseUrl = "",
                                apiKey = "",
                                model = ""
                            )
                            providers = providers + newProvider
                            selectedProviderId = newProvider.id
                            showApiKey = false
                            onClearConnectionStatus()
                        }
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    providers.forEach { p ->
                        val readySuffix = if (p.isReady) " •" else ""
                        TermToken(
                            label = p.name + readySuffix,
                            selected = p.id == editing.id,
                            onClick = {
                                selectedProviderId = p.id
                                showApiKey = false
                                onClearConnectionStatus()
                            }
                        )
                    }
                }
            }

            // Provider details editor
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = s.connectionSection(editing.name),
                        style = TermType.small,
                        color = c.dim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (providers.size > 1) {
                        TermTextAction(
                            label = s.delete,
                            color = c.danger,
                            onClick = {
                                val remaining = providers.filterNot { it.id == editing.id }
                                providers = remaining
                                selectedProviderId = remaining.first().id
                                onClearConnectionStatus()
                            }
                        )
                    }
                }

                TermField(
                    label = "name",
                    value = editing.name,
                    onValueChange = { v -> updateEditing { it.copy(name = v) } },
                    placeholder = s.providerNamePlaceholder
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(text = "protocol", style = TermType.tiny, color = c.dim)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ApiProtocol.entries.forEach { proto ->
                            TermToken(
                                label = s.protocolLabel(proto),
                                selected = editing.protocol == proto,
                                onClick = {
                                    updateEditing { current ->
                                        val suggestedUrl = when {
                                            current.baseUrl.isNotBlank() -> current.baseUrl
                                            proto == ApiProtocol.ANTHROPIC -> ProviderPreset.CLAUDE.baseUrl
                                            proto == ApiProtocol.GEMINI -> ProviderPreset.GEMINI.baseUrl
                                            else -> ProviderPreset.OPENAI.baseUrl
                                        }
                                        val suggestedModel = when {
                                            current.model.isNotBlank() -> current.model
                                            proto == ApiProtocol.ANTHROPIC -> ProviderPreset.CLAUDE.defaultModel
                                            proto == ApiProtocol.GEMINI -> ProviderPreset.GEMINI.defaultModel
                                            else -> ProviderPreset.OPENAI.defaultModel
                                        }
                                        current.copy(
                                            protocol = proto,
                                            baseUrl = suggestedUrl,
                                            model = suggestedModel
                                        )
                                    }
                                    onClearConnectionStatus()
                                }
                            )
                        }
                    }
                }

                TermField(
                    label = "endpoint",
                    value = editing.baseUrl,
                    onValueChange = { v ->
                        updateEditing { it.copy(baseUrl = v) }
                        onClearConnectionStatus()
                    },
                    placeholder = when (editing.protocol) {
                        ApiProtocol.OPENAI_COMPAT -> "https://api.openai.com/v1"
                        ApiProtocol.ANTHROPIC -> "https://api.anthropic.com/v1"
                        ApiProtocol.GEMINI -> "https://generativelanguage.googleapis.com/v1beta"
                    },
                    helper = if (resolvedPreview.isNotEmpty()) "→ $resolvedPreview" else null
                )

                TermField(
                    label = if (isLocalEndpoint) s.apiKeyLocalLabel else "api key",
                    value = editing.apiKey,
                    onValueChange = { v ->
                        updateEditing { it.copy(apiKey = v) }
                        onClearConnectionStatus()
                    },
                    placeholder = when (editing.protocol) {
                        ApiProtocol.ANTHROPIC -> "sk-ant-..."
                        ApiProtocol.GEMINI -> "AIza..."
                        ApiProtocol.OPENAI_COMPAT -> "sk-..."
                    },
                    visualTransformation = if (showApiKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailing = {
                        TermTextAction(
                            label = if (showApiKey) s.hide else s.show,
                            onClick = { showApiKey = !showApiKey }
                        )
                    }
                )

                TermField(
                    label = "model",
                    value = editing.model,
                    onValueChange = { v -> updateEditing { it.copy(model = v) } },
                    placeholder = when (editing.protocol) {
                        ApiProtocol.ANTHROPIC -> "claude-sonnet-4-5"
                        ApiProtocol.GEMINI -> "gemini-2.5-flash"
                        ApiProtocol.OPENAI_COMPAT -> "gpt-4o-mini"
                    },
                    trailing = {
                        if (isFetchingModels) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                TermSpinner()
                            }
                        } else {
                            TermTextAction(
                                label = s.load,
                                enabled = editing.baseUrl.isNotBlank(),
                                color = if (editing.baseUrl.isNotBlank()) c.accent else c.faint,
                                onClick = { onFetchModels(currentDraft()) }
                            )
                        }
                    }
                )

                if (discoveredModels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = s.availableModelsCount(discoveredModels.size),
                            style = TermType.tiny,
                            color = c.dim
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            discoveredModels.take(16).forEach { candidate ->
                                TermToken(
                                    label = candidate,
                                    selected = editing.model == candidate,
                                    onClick = { updateEditing { it.copy(model = candidate) } }
                                )
                            }
                        }
                    }
                }

                if (connectionStatus != null) {
                    val isSuccess = connectionStatus is ConnectionTestStatus.Success
                    val statusColor = if (isSuccess) c.ok else c.danger
                    val glyph = if (isSuccess) "✓ " else "✗ "
                    val message = when (connectionStatus) {
                        is ConnectionTestStatus.Success -> connectionStatus.message
                        is ConnectionTestStatus.Error -> connectionStatus.message
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(c.bar)
                            .drawBehind {
                                drawRect(color = statusColor, size = Size(2.dp.toPx(), size.height))
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = glyph,
                            style = TermType.smallStrong.copy(fontWeight = FontWeight.Bold),
                            color = statusColor
                        )
                        Text(
                            text = message,
                            style = TermType.small,
                            color = statusColor
                        )
                    }
                }
            }

            HorizontalDivider(color = c.line, thickness = 1.dp)

            // Generation parameters
            ConfigSection(heading = s.sectionGeneration) {
                TermField(
                    label = s.systemPromptLabel,
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    placeholder = s.systemPromptPlaceholder,
                    singleLine = false,
                    minLines = 2,
                    maxLines = 5
                )

                val roundedTemp = snapTemp(temperature)
                val tempHint = when {
                    roundedTemp <= 0.3f -> s.tempPrecise
                    roundedTemp <= 0.9f -> s.tempBalanced
                    else -> s.tempCreative
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "temp",
                            style = TermType.tiny,
                            color = c.dim,
                            modifier = Modifier.weight(1f)
                        )
                        TermTextAction(
                            label = "-",
                            enabled = roundedTemp > 0f,
                            onClick = { temperature = snapTemp(roundedTemp - 0.1f) }
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f %s", roundedTemp, tempHint),
                            style = TermType.smallStrong,
                            color = c.accent,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        TermTextAction(
                            label = "+",
                            enabled = roundedTemp < 2f,
                            onClick = { temperature = snapTemp(roundedTemp + 0.1f) }
                        )
                    }

                    TermRangeBar(
                        value = roundedTemp,
                        range = 0f..2f,
                        onValueChange = { temperature = snapTemp(it) }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        listOf("0.0", "0.5", "1.0", "1.5", "2.0").forEach { mark ->
                            Text(text = mark, style = TermType.tiny, color = c.faint)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = s.thinkingDepthLabel, style = TermType.tiny, color = c.dim)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThinkingEffort.entries.forEach { effort ->
                            TermToken(
                                label = s.thinkingLabel(effort),
                                selected = thinkingEffort == effort,
                                onClick = { thinkingEffort = effort }
                            )
                        }
                    }
                    Text(
                        text = "→ ${s.protocolHint(thinkingEffort, editing.protocol)}",
                        style = TermType.tiny,
                        color = c.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                ToggleRow(
                    key = "stream",
                    description = s.streamDesc,
                    onLabel = s.on,
                    offLabel = s.off,
                    enabled = streamResponses,
                    onChange = { streamResponses = it }
                )

                ToggleRow(
                    key = "metrics",
                    description = s.metricsDesc,
                    onLabel = s.on,
                    offLabel = s.off,
                    enabled = showMetrics,
                    onChange = { showMetrics = it }
                )
            }

            HorizontalDivider(color = c.line, thickness = 1.dp)

            // Appearance & Language
            ConfigSection(heading = s.sectionAppearance) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        TermToken(
                            label = s.themeLabel(mode),
                            selected = themeMode == mode,
                            onClick = { themeMode = mode }
                        )
                    }
                }
            }

            ConfigSection(heading = s.sectionLanguage) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        TermToken(
                            label = s.languageLabel(lang),
                            selected = language == lang,
                            onClick = { language = lang }
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
        }

        // Bottom command bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.bar)
        ) {
            HorizontalDivider(color = c.line, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TermButton(
                    text = if (isTestingConnection) s.testing else s.testConnection,
                    onClick = { onTestConnection(currentDraft()) },
                    filled = false,
                    enabled = editing.baseUrl.isNotBlank(),
                    loading = isTestingConnection,
                    modifier = Modifier.weight(1f)
                )
                TermButton(
                    text = s.saveAndEnable,
                    onClick = {
                        onSave(currentDraft())
                        onBack()
                    },
                    filled = true,
                    enabled = editing.baseUrl.isNotBlank() && editing.model.isNotBlank(),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    key: String,
    description: String,
    onLabel: String,
    offLabel: String,
    enabled: Boolean,
    onChange: (Boolean) -> Unit
) {
    val c = Term.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = key, style = TermType.tiny, color = c.dim)
            Text(text = description, style = TermType.small, color = c.text)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TermToken(label = onLabel, selected = enabled, onClick = { onChange(true) })
            TermToken(label = offLabel, selected = !enabled, onClick = { onChange(false) })
        }
    }
}

@Composable
private fun ConfigSection(
    heading: String,
    content: @Composable () -> Unit
) {
    val c = Term.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = heading,
            style = TermType.small,
            color = c.dim
        )
        content()
    }
}

/** Flat terminal fader: 1dp rail, 2dp amber fill, tick notches, sharp rectangular block thumb. */
@Composable
private fun TermRangeBar(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Term.colors
    val span = (range.endInclusive - range.start).coerceAtLeast(0.001f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)

    fun mapX(x: Float, width: Float): Float {
        if (width <= 0f) return range.start
        val f = (x / width).coerceIn(0f, 1f)
        return range.start + f * span
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(range) {
                detectTapGestures { offset ->
                    onValueChange(mapX(offset.x, size.width.toFloat()))
                }
            }
            .pointerInput(range) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onValueChange(mapX(change.position.x, size.width.toFloat()))
                }
            }
    ) {
        val midY = size.height / 2f
        val thumbW = 6.dp.toPx()
        val thumbH = 16.dp.toPx()
        val tickH = 7.dp.toPx()
        val pad = thumbW / 2f
        val usableW = (size.width - thumbW).coerceAtLeast(1f)
        val thumbX = pad + fraction * usableW

        drawLine(
            color = c.line,
            start = Offset(pad, midY),
            end = Offset(size.width - pad, midY),
            strokeWidth = 1.dp.toPx()
        )

        for (i in 0..4) {
            val tx = pad + (i / 4f) * usableW
            drawLine(
                color = if (tx <= thumbX) c.accent.copy(alpha = 0.7f) else c.line,
                start = Offset(tx, midY - tickH / 2f),
                end = Offset(tx, midY + tickH / 2f),
                strokeWidth = 1.dp.toPx()
            )
        }

        drawLine(
            color = c.accent,
            start = Offset(pad, midY),
            end = Offset(thumbX, midY),
            strokeWidth = 2.dp.toPx()
        )

        drawRect(
            color = c.accent,
            topLeft = Offset(thumbX - thumbW / 2f, midY - thumbH / 2f),
            size = Size(thumbW, thumbH)
        )
    }
}

@Composable
private fun TermField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    helper: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null
) {
    val c = Term.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(3.dp)

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(text = label, style = TermType.tiny, color = c.dim)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(c.codeBg)
                .border(1.dp, if (focused) c.accent else c.line, shape)
                .padding(
                    start = 12.dp,
                    end = if (trailing != null) 4.dp else 12.dp,
                    top = if (singleLine) 6.dp else 10.dp,
                    bottom = if (singleLine) 6.dp else 10.dp
                ),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = if (singleLine) 5.dp else 0.dp)
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = TermType.body,
                        color = c.faint,
                        maxLines = if (singleLine) 1 else maxLines,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = maxLines,
                    textStyle = TermType.body.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    visualTransformation = visualTransformation,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(4.dp))
                trailing()
            }
        }
        if (!helper.isNullOrBlank()) {
            Text(
                text = helper,
                style = TermType.tiny,
                color = c.faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
