package com.pocketllm.chat.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pocketllm.chat.data.model.ChatMessage
import com.pocketllm.chat.data.model.MessageMetrics
import com.pocketllm.chat.data.model.MessageRole
import com.pocketllm.chat.data.model.MetricsFormatter
import com.pocketllm.chat.ui.LiveStreamStats
import com.pocketllm.chat.ui.theme.Term
import com.pocketllm.chat.ui.theme.TermType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MessageItem(
    message: ChatMessage,
    isStreamingThisMessage: Boolean,
    canRegenerate: Boolean,
    showMetrics: Boolean,
    liveStats: LiveStreamStats? = null,
    onCopyText: (String) -> Unit,
    onRegenerate: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (message.role) {
        MessageRole.USER -> UserLine(
            message = message,
            onCopy = { onCopyText(message.content) },
            modifier = modifier
        )
        MessageRole.ASSISTANT -> AssistantBlock(
            message = message,
            isStreaming = isStreamingThisMessage,
            canRegenerate = canRegenerate,
            showMetrics = showMetrics,
            liveStats = if (isStreamingThisMessage) liveStats else null,
            onCopyText = onCopyText,
            onRegenerate = onRegenerate,
            modifier = modifier
        )
        MessageRole.SYSTEM -> Unit
    }
}

/** `> prompt` — the user's line, like a shell command. Long-press copies it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserLine(
    message: ChatMessage,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Term.colors
    val s = Term.strings
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onLongClickLabel = s.copyMessage,
                onLongClick = onCopy,
                onClick = {}
            )
    ) {
        Text(
            text = ">",
            style = TermType.bodyStrong.copy(fontWeight = FontWeight.Bold),
            color = c.accent,
            modifier = Modifier.width(PromptGutter)
        )
        Text(
            text = message.content,
            style = TermType.bodyStrong,
            color = c.text
        )
    }
}

/** Model output, indented under the prompt with a gutter rule that turns amber while streaming. */
@Composable
private fun AssistantBlock(
    message: ChatMessage,
    isStreaming: Boolean,
    canRegenerate: Boolean,
    showMetrics: Boolean,
    liveStats: LiveStreamStats?,
    onCopyText: (String) -> Unit,
    onRegenerate: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Term.colors
    val s = Term.strings
    val gutterColor = when {
        message.isError -> c.danger
        isStreaming -> c.accent
        else -> c.line
    }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(
                    color = gutterColor,
                    topLeft = Offset(4.dp.toPx(), 3.dp.toPx()),
                    size = Size(2.dp.toPx(), (size.height - 6.dp.toPx()).coerceAtLeast(0f))
                )
            }
            .padding(start = PromptGutter)
    ) {
        if (message.reasoning.isNotBlank()) {
            ReasoningSection(
                messageId = message.id,
                reasoning = message.reasoning,
                isThinking = isStreaming && message.content.isEmpty()
            )
            Spacer(Modifier.height(6.dp))
        }

        when {
            message.isError -> {
                Row {
                    Text(
                        text = "✗ ",
                        style = TermType.bodyStrong.copy(fontWeight = FontWeight.Bold),
                        color = c.danger
                    )
                    SelectionContainer {
                        Text(
                            text = message.content,
                            style = TermType.body,
                            color = c.danger
                        )
                    }
                }
            }

            message.content.isEmpty() && isStreaming -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.heightIn(min = 22.dp)
                ) {
                    BlinkingCursor()
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (message.reasoning.isNotBlank()) s.thinkingInProgress else s.waitingResponse,
                        style = TermType.small,
                        color = c.dim
                    )
                    if (showMetrics && liveStats != null && liveStats.elapsedMs > 0L) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = MetricsFormatter.formatDuration(liveStats.elapsedMs),
                            style = TermType.tiny,
                            color = c.faint
                        )
                    }
                }
            }

            else -> {
                SelectionContainer {
                    MarkdownText(
                        content = message.content,
                        onCopyCode = onCopyText,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (isStreaming) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BlinkingCursor()
                        if (showMetrics && liveStats != null) {
                            Spacer(Modifier.width(10.dp))
                            LiveStatsInline(stats = liveStats)
                        }
                    }
                }
            }
        }

        val metrics = message.metrics
        if (!isStreaming && showMetrics && metrics != null && !message.isError) {
            Spacer(Modifier.height(8.dp))
            MessageMetricsLine(
                messageId = message.id,
                metrics = metrics
            )
        }

        if (!isStreaming) {
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(x = (-6).dp)
            ) {
                if (message.content.isNotBlank() && !message.isError) {
                    TermTextAction(label = s.copy, onClick = { onCopyText(message.content) })
                }
                if (canRegenerate) {
                    TermTextAction(
                        label = if (message.isError) s.retry else s.regenerate,
                        onClick = onRegenerate,
                        color = if (message.isError) c.accent else c.dim
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = timeFormat.format(Date(message.timestamp)),
                    style = TermType.tiny,
                    color = c.faint
                )
            }
        }
    }
}

@Composable
private fun LiveStatsInline(stats: LiveStreamStats) {
    val c = Term.colors
    val parts = buildList {
        stats.tokensPerSecond?.let { add(MetricsFormatter.formatSpeed(it, estimated = true)) }
        if (stats.estimatedOutputTokens > 0) add("~${stats.estimatedOutputTokens}t")
        add(MetricsFormatter.formatDuration(stats.elapsedMs))
    }
    Text(
        text = parts.joinToString("  "),
        style = TermType.tiny,
        color = c.dim,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * Quiet one-line telemetry readout under each response; tapping expands the full tabular profiler block.
 */
@Composable
private fun MessageMetricsLine(
    messageId: String,
    metrics: MessageMetrics
) {
    val c = Term.colors
    val s = Term.strings
    var expanded by rememberSaveable("metrics_$messageId") { mutableStateOf(false) }
    val estPrefix = if (metrics.isEstimated) "~" else ""

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .offset(x = (-2).dp)
                .clip(RoundedCornerShape(2.dp))
                .clickable(onClickLabel = s.sessionStats) {
                    expanded = !expanded
                }
                .heightIn(min = 26.dp)
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = buildAnnotatedString {
                    metrics.tokensPerSecond?.let { spd ->
                        withStyle(SpanStyle(color = c.accent.copy(alpha = 0.85f), fontWeight = FontWeight.Medium)) {
                            append(MetricsFormatter.formatSpeed(spd, estimated = metrics.isEstimated))
                        }
                        append("  ")
                    }
                    val p = metrics.promptTokens
                    val o = metrics.completionTokens
                    if (p != null || o != null) {
                        withStyle(SpanStyle(color = c.dim)) {
                            if (p != null) append("${estPrefix}↑${MetricsFormatter.formatCompactCount(p)}")
                            if (p != null && o != null) append(" ")
                            if (o != null) append("${estPrefix}↓${MetricsFormatter.formatCompactCount(o)}")
                        }
                        append("  ")
                    }
                    withStyle(SpanStyle(color = c.faint)) {
                        val timing = metrics.ttftMs?.let {
                            "${s.ttftLabel} ${MetricsFormatter.formatDuration(it)}"
                        } ?: MetricsFormatter.formatDuration(metrics.durationMs)
                        append(timing)
                    }
                    withStyle(SpanStyle(color = c.faint)) {
                        append(if (expanded) "  ▾" else "  ▸")
                    }
                },
                style = TermType.tiny,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 4.dp)
                    .drawBehind {
                        drawRect(
                            color = c.line,
                            size = Size(1.dp.toPx(), size.height)
                        )
                    }
                    .padding(start = 10.dp, top = 2.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val modelLabel = listOfNotNull(metrics.providerName, metrics.model)
                    .filter { it.isNotBlank() }
                    .joinToString(" / ")
                if (modelLabel.isNotBlank()) {
                    MetricDetailRow("model", modelLabel)
                }

                metrics.tokensPerSecond?.let { spd ->
                    val note = if (metrics.isEstimated) s.estimatedNote else ""
                    MetricDetailRow("speed", MetricsFormatter.formatSpeed(spd, metrics.isEstimated) + note)
                }

                val latencyParts = buildList {
                    metrics.ttftMs?.let { add("${s.ttftLabel} ${MetricsFormatter.formatDuration(it)}") }
                    add("${s.totalLabel} ${MetricsFormatter.formatDuration(metrics.durationMs)}")
                }
                MetricDetailRow("latency", latencyParts.joinToString("   "))

                val tokenParts = buildList {
                    metrics.promptTokens?.let { add("↑ $estPrefix$it") }
                    metrics.completionTokens?.let { add("↓ $estPrefix$it") }
                    metrics.totalTokens?.let { add("Σ $estPrefix$it") }
                }
                if (tokenParts.isNotEmpty()) {
                    MetricDetailRow("tokens", tokenParts.joinToString("  "))
                }

                val extraParts = buildList {
                    metrics.thinkingEffort?.let { add("${s.thinkingPrefix} ${s.thinkingLabel(it)}") }
                    metrics.cachedTokens?.takeIf { it > 0 }?.let { add("cache $it hit") }
                    metrics.reasoningTokens?.takeIf { it > 0 }?.let { add("think $estPrefix$it tok") }
                }
                if (extraParts.isNotEmpty()) {
                    MetricDetailRow("details", extraParts.joinToString("   "))
                }

                metrics.finishReason?.takeIf { it.isNotBlank() }?.let { reason ->
                    MetricDetailRow("finish", s.finishReason(reason))
                }
            }
        }
    }
}

@Composable
private fun MetricDetailRow(key: String, value: String) {
    val c = Term.colors
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = key,
            style = TermType.tiny,
            color = c.faint,
            modifier = Modifier.width(64.dp)
        )
        Text(
            text = value,
            style = TermType.tiny,
            color = c.dim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ReasoningSection(
    messageId: String,
    reasoning: String,
    isThinking: Boolean
) {
    val c = Term.colors
    val s = Term.strings
    var expanded by rememberSaveable(messageId) { mutableStateOf(false) }

    Column {
        Row(
            modifier = Modifier
                .offset(x = (-2).dp)
                .clip(RoundedCornerShape(2.dp))
                .clickable(onClickLabel = s.thinkingProcess) {
                    expanded = !expanded
                }
                .heightIn(min = 32.dp)
                .padding(start = 2.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (expanded) "▾" else "▸",
                style = TermType.small,
                color = c.dim,
                modifier = Modifier.width(16.dp)
            )
            Text(
                text = if (isThinking) s.thinkingInProgress else s.thinkingProcess,
                style = TermType.small,
                color = c.dim
            )
            Text(
                text = "  ${s.charsCount(reasoning.length)}",
                style = TermType.tiny,
                color = c.faint
            )
        }

        AnimatedVisibility(visible = expanded) {
            SelectionContainer {
                Text(
                    text = reasoning,
                    style = TermType.small,
                    color = c.dim,
                    modifier = Modifier
                        .padding(start = 16.dp, top = 2.dp, bottom = 6.dp)
                )
            }
        }
    }
}
