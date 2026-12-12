package com.pocketllm.chat.data.model

import java.util.Locale
import kotlin.math.ceil

/**
 * Lightweight CJK + Latin/code token estimator used while streaming live
 * and as a transparent fallback (`~`) when a server omits `usage`.
 */
object TokenEstimator {

    fun estimate(text: String): Int {
        if (text.isBlank()) return 0
        var cjk = 0
        var other = 0
        for (ch in text) {
            if (isCjkChar(ch)) cjk++ else other++
        }
        val raw = cjk * 0.85 + other / 4.0
        return ceil(raw).toInt().coerceAtLeast(1)
    }

    fun estimateMessages(systemPrompt: String, messages: List<ChatMessage>): Int {
        var total = 0
        if (systemPrompt.isNotBlank()) {
            total += estimate(systemPrompt) + 4
        }
        for (msg in messages) {
            if (!msg.isError && msg.content.isNotBlank()) {
                total += estimate(msg.content) + 4
            }
        }
        return total
    }

    private fun isCjkChar(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF ||
            code in 0x3400..0x4DBF ||
            code in 0x3000..0x30FF ||
            code in 0xAC00..0xD7AF ||
            code in 0xFF00..0xFFEF
    }
}

object MetricsFormatter {

    fun formatDuration(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        return when {
            safe < 1000L -> "${safe}ms"
            safe < 60_000L -> String.format(Locale.US, "%.2fs", safe / 1000.0)
            else -> {
                val mins = safe / 60_000L
                val secs = (safe % 60_000L) / 1000.0
                String.format(Locale.US, "%dm%.1fs", mins, secs)
            }
        }
    }

    fun formatSpeed(tokPerSec: Float, estimated: Boolean = false): String {
        val prefix = if (estimated) "~" else ""
        return if (tokPerSec >= 100f) {
            String.format(Locale.US, "%s%.0f tok/s", prefix, tokPerSec)
        } else {
            String.format(Locale.US, "%s%.1f tok/s", prefix, tokPerSec)
        }
    }

    fun formatCompactCount(count: Int): String = when {
        count >= 1_000_000 -> String.format(Locale.US, "%.2fM", count / 1_000_000.0)
        count >= 10_000 -> String.format(Locale.US, "%.1fk", count / 1_000.0)
        count >= 1_000 -> String.format(Locale.US, "%.2fk", count / 1_000.0)
        else -> count.toString()
    }

    fun formatFinishReason(reason: String?): String = when (reason?.lowercase()) {
        null, "" -> "—"
        "stop" -> "stop"
        "length" -> "length (達上限)"
        "cancelled", "canceled" -> "已中斷"
        "content_filter" -> "content_filter"
        "tool_calls" -> "tool_calls"
        else -> reason
    }
}
