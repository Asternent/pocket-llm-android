package com.pocketllm.chat.data.remote

import com.pocketllm.chat.data.model.ApiProtocol
import java.net.URI

object ApiEndpointResolver {

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            val scheme = if (isLocalHostCandidate(trimmed)) "http://" else "https://"
            "$scheme$trimmed"
        }
    }

    fun chatCompletionsUrl(rawBaseUrl: String): String {
        val base = normalizeBaseUrl(rawBaseUrl)
        require(base.isNotEmpty()) { "請先在設定中填寫 API Base URL。" }

        if (base.endsWith("/chat/completions", ignoreCase = true)) {
            return base
        }

        val path = extractPath(base)
        return if (path.isEmpty() || path == "/") {
            "$base/v1/chat/completions"
        } else {
            "$base/chat/completions"
        }
    }

    fun modelsUrl(rawBaseUrl: String): String {
        val base = normalizeBaseUrl(rawBaseUrl)
        require(base.isNotEmpty()) { "請先在設定中填寫 API Base URL。" }

        return when {
            base.endsWith("/models", ignoreCase = true) -> base
            base.endsWith("/chat/completions", ignoreCase = true) -> {
                base.removeSuffix("/chat/completions") + "/models"
            }
            else -> {
                val path = extractPath(base)
                if (path.isEmpty() || path == "/") {
                    "$base/v1/models"
                } else {
                    "$base/models"
                }
            }
        }
    }

    fun anthropicMessagesUrl(rawBaseUrl: String): String {
        val base = normalizeBaseUrl(rawBaseUrl)
        require(base.isNotEmpty()) { "請先在設定中填寫 API Base URL。" }
        if (base.endsWith("/messages", ignoreCase = true)) return base
        val path = extractPath(base)
        return if (path.isEmpty() || path == "/") {
            "$base/v1/messages"
        } else {
            "$base/messages"
        }
    }

    fun anthropicModelsUrl(rawBaseUrl: String): String {
        val base = normalizeBaseUrl(rawBaseUrl)
        require(base.isNotEmpty()) { "請先在設定中填寫 API Base URL。" }
        return when {
            base.endsWith("/models", ignoreCase = true) -> base
            base.endsWith("/messages", ignoreCase = true) -> base.removeSuffix("/messages") + "/models"
            else -> {
                val path = extractPath(base)
                if (path.isEmpty() || path == "/") "$base/v1/models" else "$base/models"
            }
        }
    }

    fun geminiGenerateUrl(rawBaseUrl: String, model: String, stream: Boolean): String {
        val base = geminiApiBase(rawBaseUrl)
        val cleanModel = model.trim().removePrefix("models/")
        require(cleanModel.isNotEmpty()) { "請先指定 Gemini 模型名稱（例如 gemini-2.5-flash）。" }
        return if (stream) {
            "$base/models/$cleanModel:streamGenerateContent?alt=sse"
        } else {
            "$base/models/$cleanModel:generateContent"
        }
    }

    fun geminiModelsUrl(rawBaseUrl: String): String {
        val base = geminiApiBase(rawBaseUrl)
        return "$base/models"
    }

    fun previewEndpoint(protocol: ApiProtocol, rawBaseUrl: String, model: String): String {
        val base = normalizeBaseUrl(rawBaseUrl)
        if (base.isEmpty()) return ""
        return runCatching {
            when (protocol) {
                ApiProtocol.OPENAI_COMPAT -> chatCompletionsUrl(base)
                ApiProtocol.ANTHROPIC -> anthropicMessagesUrl(base)
                ApiProtocol.GEMINI -> {
                    val m = model.trim().ifBlank { "{model}" }
                    geminiGenerateUrl(base, m, stream = true)
                }
            }
        }.getOrDefault("")
    }

    private fun geminiApiBase(rawBaseUrl: String): String {
        val base = normalizeBaseUrl(rawBaseUrl)
        require(base.isNotEmpty()) { "請先在設定中填寫 API Base URL。" }
        val trimmed = base.removeSuffix("/openai")
        val path = extractPath(trimmed)
        return if (path.isEmpty() || path == "/") {
            "$trimmed/v1beta"
        } else {
            trimmed
        }
    }

    fun isLocalEndpoint(rawBaseUrl: String): Boolean {
        val normalized = normalizeBaseUrl(rawBaseUrl)
        if (normalized.isEmpty()) return false
        val host = runCatching { URI(normalized).host?.lowercase().orEmpty() }.getOrDefault("")
        return isLocalHost(host)
    }

    private fun extractPath(url: String): String {
        return runCatching { URI(url).path.orEmpty() }.getOrDefault("")
    }

    private fun isLocalHostCandidate(raw: String): Boolean {
        val hostPart = raw.substringBefore('/').substringBefore(':').lowercase()
        return isLocalHost(hostPart)
    }

    private fun isLocalHost(host: String): Boolean {
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "::1") {
            return true
        }
        if (host.startsWith("192.168.") || host.startsWith("10.")) {
            return true
        }
        if (host.startsWith("172.")) {
            val secondOctet = host.split('.').getOrNull(1)?.toIntOrNull()
            if (secondOctet != null && secondOctet in 16..31) return true
        }
        return host.endsWith(".local")
    }
}
