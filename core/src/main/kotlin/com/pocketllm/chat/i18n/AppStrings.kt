package com.pocketllm.chat.i18n

import com.pocketllm.chat.data.model.ApiProtocol
import com.pocketllm.chat.data.model.AppLanguage
import com.pocketllm.chat.data.model.ThemeMode
import com.pocketllm.chat.data.model.ThinkingEffort
import java.util.Locale

data class AppStrings(
    val languageCode: AppLanguage,
    // General & navigation
    val newChat: String,
    val settings: String,
    val backToChat: String,
    val openDrawer: String,
    val moreOptions: String,
    val sessionStats: String,
    val clearConversation: String,
    val providerAndSettings: String,
    val copy: String,
    val copyMessage: String,
    val copiedToClipboard: String,
    val retry: String,
    val regenerate: String,
    val cancel: String,
    val delete: String,
    val clear: String,
    val apply: String,
    val on: String,
    val off: String,
    val show: String,
    val hide: String,
    val load: String,
    val loadModels: String,
    val loading: String,
    val addProvider: String,
    val customProviderDefault: String,
    val openSettings: String,
    val configureConnection: String,
    val scrollToLatest: String,
    // Modes & status bar
    val modeIdle: String,
    val modeStreaming: String,
    val modeError: String,
    val modeStream: String,
    val modeOnce: String,
    val unset: String,
    val unsetModel: String,
    val notRequiredLocal: String,
    val waitingFirstToken: String,
    val waitingResponse: String,
    val thinkingInProgress: String,
    val thinkingProcess: String,
    val thinkingPrefix: String,
    val inputPlaceholder: String,
    val inputStreamingPlaceholder: String,
    val sendMessage: String,
    val stopGenerating: String,
    // Boot screen
    val appSubtitle: String,
    val sectionProviders: String,
    val sectionTryAsking: String,
    val starters: List<String>,
    // Metrics & details
    val ttftLabel: String,
    val totalLabel: String,
    val estimatedNote: String,
    val statsEstimatedFootnote: String,
    val finishCancelled: String,
    val finishLength: String,
    // Dialogs & sheets
    val clearDialogTitle: String,
    val clearDialogBody: String,
    val deleteDialogTitle: String,
    val switchProviderAndModel: String,
    val pickerSearchHint: String,
    val thinkingFallbackNote: String,
    // Settings screen
    val sectionProvidersEdit: String,
    val sectionGeneration: String,
    val sectionAppearance: String,
    val sectionLanguage: String,
    val providerNamePlaceholder: String,
    val apiKeyLocalLabel: String,
    val systemPromptLabel: String,
    val systemPromptPlaceholder: String,
    val tempPrecise: String,
    val tempBalanced: String,
    val tempCreative: String,
    val thinkingDepthLabel: String,
    val streamDesc: String,
    val metricsDesc: String,
    val testing: String,
    val testConnection: String,
    val saveAndEnable: String,
    // Notices & errors
    val noticeClearedChat: String,
    val errEmptyResponse: String,
    val errNoMessages: String,
    val errRequestFailed: String,
    val errEmptyBody: String,
    val errMissingBaseUrl: String,
    val errMissingModel: String,
    val errMissingApiKey: String,
    val errLocalOrRemoteKeyNeeded: String,
    val errUnknownHost: String,
    val errConnectFailed: String,
    val errTimeout: String,
    val errNoModelsReturned: String,
    val errParseModelsFailed: String,
    val errFetchModelsFailed: String,
    val errTestFailed: String,
    val errInterruptedPrefix: String,
    val connSuccessNoModels: String,
    // Enum labels
    val langFollowSystem: String,
    val themeSystem: String,
    val themeLight: String,
    val themeDark: String,
    val protoOpenAi: String,
    val protoAnthropic: String,
    val protoGemini: String,
    val thinkAuto: String,
    val thinkOff: String,
    val thinkLow: String,
    val thinkMedium: String,
    val thinkHigh: String,
    val thinkShortAuto: String,
    val thinkShortOff: String,
    val thinkShortLow: String,
    val thinkShortMedium: String,
    val thinkShortHigh: String,
    val thinkAutoHint: String
) {
    fun themeLabel(mode: ThemeMode): String = when (mode) {
        ThemeMode.SYSTEM -> themeSystem
        ThemeMode.LIGHT -> themeLight
        ThemeMode.DARK -> themeDark
    }

    fun languageLabel(lang: AppLanguage): String = when (lang) {
        AppLanguage.SYSTEM -> langFollowSystem
        AppLanguage.EN -> "English"
        AppLanguage.ZH_HANT -> "繁體中文"
        AppLanguage.ZH_HANS -> "简体中文"
    }

    fun protocolLabel(protocol: ApiProtocol): String = when (protocol) {
        ApiProtocol.OPENAI_COMPAT -> protoOpenAi
        ApiProtocol.ANTHROPIC -> protoAnthropic
        ApiProtocol.GEMINI -> protoGemini
    }

    fun thinkingLabel(effort: ThinkingEffort): String = when (effort) {
        ThinkingEffort.AUTO -> thinkAuto
        ThinkingEffort.OFF -> thinkOff
        ThinkingEffort.LOW -> thinkLow
        ThinkingEffort.MEDIUM -> thinkMedium
        ThinkingEffort.HIGH -> thinkHigh
    }

    fun thinkingShortLabel(effort: ThinkingEffort): String = when (effort) {
        ThinkingEffort.AUTO -> thinkShortAuto
        ThinkingEffort.OFF -> thinkShortOff
        ThinkingEffort.LOW -> thinkShortLow
        ThinkingEffort.MEDIUM -> thinkShortMedium
        ThinkingEffort.HIGH -> thinkShortHigh
    }

    fun protocolHint(effort: ThinkingEffort, protocol: ApiProtocol): String = when (effort) {
        ThinkingEffort.AUTO -> thinkAutoHint
        ThinkingEffort.OFF -> when (protocol) {
            ApiProtocol.OPENAI_COMPAT -> "reasoning_effort = none"
            ApiProtocol.ANTHROPIC -> "thinking.type = disabled"
            ApiProtocol.GEMINI -> "thinkingBudget = 0"
        }
        ThinkingEffort.LOW, ThinkingEffort.MEDIUM, ThinkingEffort.HIGH -> when (protocol) {
            ApiProtocol.OPENAI_COMPAT -> "reasoning_effort = ${effort.openAiValue}"
            ApiProtocol.ANTHROPIC -> "thinking.budget_tokens = ${effort.anthropicBudgetTokens}"
            ApiProtocol.GEMINI -> "thinkingBudget = ${effort.geminiBudgetTokens} + includeThoughts"
        }
    }

    fun displayTitle(title: String, isEmpty: Boolean): String {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return newChat
        if (isEmpty && trimmed in setOf("新對話", "新对话", "New chat")) return newChat
        return title
    }

    fun finishReason(reason: String?): String = when (reason?.lowercase()) {
        null, "" -> "—"
        "stop" -> "stop"
        "length" -> finishLength
        "cancelled", "canceled" -> finishCancelled
        "content_filter" -> "content_filter"
        "tool_calls" -> "tool_calls"
        else -> reason
    }

    fun charsCount(count: Int): String = when (languageCode) {
        AppLanguage.EN -> "$count chars"
        AppLanguage.ZH_HANT -> "$count 字"
        AppLanguage.ZH_HANS -> "$count 字"
        AppLanguage.SYSTEM -> "$count chars"
    }

    fun messagesCount(count: Int): String = when (languageCode) {
        AppLanguage.EN -> "$count msgs"
        AppLanguage.ZH_HANT -> "$count 則"
        AppLanguage.ZH_HANS -> "$count 条"
        AppLanguage.SYSTEM -> "$count msgs"
    }

    fun turnsCount(count: Int): String = when (languageCode) {
        AppLanguage.EN -> "$count responses"
        AppLanguage.ZH_HANT -> "$count 次回覆"
        AppLanguage.ZH_HANS -> "$count 次回复"
        AppLanguage.SYSTEM -> "$count responses"
    }

    fun detectedModels(count: Int): String = when (languageCode) {
        AppLanguage.EN -> "Connected — $count models available"
        AppLanguage.ZH_HANT -> "連線成功，共偵測到 $count 個可用模型"
        AppLanguage.ZH_HANS -> "连接成功，共检测到 $count 个可用模型"
        AppLanguage.SYSTEM -> "Connected — $count models available"
    }

    fun loadedModels(count: Int): String = when (languageCode) {
        AppLanguage.EN -> "Loaded $count available models"
        AppLanguage.ZH_HANT -> "已載入 $count 個可用模型"
        AppLanguage.ZH_HANS -> "已加载 $count 个可用模型"
        AppLanguage.SYSTEM -> "Loaded $count available models"
    }

    fun availableModelsCount(count: Int): String = when (languageCode) {
        AppLanguage.EN -> "Available models ($count)"
        AppLanguage.ZH_HANT -> "可用模型（$count）"
        AppLanguage.ZH_HANS -> "可用模型（$count）"
        AppLanguage.SYSTEM -> "Available models ($count)"
    }

    fun connectionSection(providerName: String): String = when (languageCode) {
        AppLanguage.EN -> "# Connection ($providerName)"
        AppLanguage.ZH_HANT -> "# 連線（$providerName）"
        AppLanguage.ZH_HANS -> "# 连接（$providerName）"
        AppLanguage.SYSTEM -> "# Connection ($providerName)"
    }

    fun providerSetupWarning(providerName: String): String = when (languageCode) {
        AppLanguage.EN -> "$providerName is not configured yet. Add an API key, switch to another configured provider, or use local Ollama."
        AppLanguage.ZH_HANT -> "$providerName 還沒完成連線設定。填入 API Key，或切換成已設定好的供應商／本機 Ollama 即可開始。"
        AppLanguage.ZH_HANS -> "$providerName 尚未完成连接配置。填入 API Key，或切换到已配置的供应商／本地 Ollama 即可开始。"
        AppLanguage.SYSTEM -> "$providerName is not configured yet."
    }

    fun pickerMissingConfig(providerName: String): String = when (languageCode) {
        AppLanguage.EN -> "! $providerName is missing an API key or endpoint"
        AppLanguage.ZH_HANT -> "! $providerName 尚未填寫 API Key 或端點"
        AppLanguage.ZH_HANS -> "! $providerName 尚未填写 API Key 或端点"
        AppLanguage.SYSTEM -> "! $providerName is missing an API key or endpoint"
    }

    fun pickerEmptyHint(providerName: String, protocolLabel: String, defaultModel: String): String =
        when (languageCode) {
            AppLanguage.EN -> "$providerName ($protocolLabel) default: $defaultModel. Tap Load to fetch models, or type a model ID."
            AppLanguage.ZH_HANT -> "$providerName（$protocolLabel）目前預設 $defaultModel。點右上「載入模型」可拉取清單，或直接輸入模型 ID。"
            AppLanguage.ZH_HANS -> "$providerName（$protocolLabel）当前默认 $defaultModel。点右上「加载模型」可拉取列表，或直接输入模型 ID。"
            AppLanguage.SYSTEM -> "$providerName ($protocolLabel) default: $defaultModel."
        }

    fun useCustomModel(providerName: String, model: String): String = when (languageCode) {
        AppLanguage.EN -> "Use $providerName / $model"
        AppLanguage.ZH_HANT -> "使用 $providerName / $model"
        AppLanguage.ZH_HANS -> "使用 $providerName / $model"
        AppLanguage.SYSTEM -> "Use $providerName / $model"
    }

    fun deleteDialogBody(title: String): String = when (languageCode) {
        AppLanguage.EN -> "\"$title\" will be permanently removed from history."
        AppLanguage.ZH_HANT -> "「$title」會從紀錄中移除，無法復原。"
        AppLanguage.ZH_HANS -> "「$title」将从记录中移除，无法恢复。"
        AppLanguage.SYSTEM -> "\"$title\" will be permanently removed."
    }

    fun savedSettingsNotice(providerName: String): String = when (languageCode) {
        AppLanguage.EN -> "Settings saved ($providerName)"
        AppLanguage.ZH_HANT -> "設定已儲存（$providerName）"
        AppLanguage.ZH_HANS -> "设置已保存（$providerName）"
        AppLanguage.SYSTEM -> "Settings saved ($providerName)"
    }

    fun switchedNotice(providerName: String, model: String): String = when (languageCode) {
        AppLanguage.EN -> "Switched: $providerName / $model"
        AppLanguage.ZH_HANT -> "已切換：$providerName / $model"
        AppLanguage.ZH_HANS -> "已切换：$providerName / $model"
        AppLanguage.SYSTEM -> "Switched: $providerName / $model"
    }

    fun thinkingNotice(effort: ThinkingEffort): String = when (languageCode) {
        AppLanguage.EN -> "Thinking depth: ${thinkingLabel(effort)}"
        AppLanguage.ZH_HANT -> "思考深度：${thinkingLabel(effort)}"
        AppLanguage.ZH_HANS -> "思考深度：${thinkingLabel(effort)}"
        AppLanguage.SYSTEM -> "Thinking depth: ${thinkingLabel(effort)}"
    }

    fun customProviderIndexed(index: Int): String = when (languageCode) {
        AppLanguage.EN -> "Custom $index"
        AppLanguage.ZH_HANT -> "自訂 $index"
        AppLanguage.ZH_HANS -> "自定义 $index"
        AppLanguage.SYSTEM -> "Custom $index"
    }

    fun httpError(code: Int, detail: String?): String {
        val base = when (languageCode) {
            AppLanguage.EN -> when (code) {
                400 -> "Invalid request parameters (HTTP 400)"
                401 -> "Invalid or expired API key (HTTP 401)"
                403 -> "Access denied for this model (HTTP 403)"
                404 -> "Endpoint or model not found (HTTP 404)"
                429 -> "Rate limit or quota exceeded (HTTP 429)"
                in 500..599 -> "Server temporarily unavailable (HTTP $code)"
                else -> "API request failed (HTTP $code)"
            }
            AppLanguage.ZH_HANS -> when (code) {
                400 -> "请求参数无效（HTTP 400）"
                401 -> "API Key 无效或已过期（HTTP 401），请检查设置"
                403 -> "没有访问此模型的权限（HTTP 403）"
                404 -> "找不到 API 路径或模型名称（HTTP 404）"
                429 -> "请求过于频繁或额度不足（HTTP 429），请稍后再试"
                in 500..599 -> "模型服务器暂时异常（HTTP $code），请稍后再试"
                else -> "API 请求失败（HTTP $code）"
            }
            else -> when (code) {
                400 -> "請求參數無效（HTTP 400）"
                401 -> "API Key 無效或已過期（HTTP 401），請檢查設定"
                403 -> "沒有存取此模型的權限（HTTP 403）"
                404 -> "找不到 API 路徑或模型名稱（HTTP 404），請檢查 Base URL 與模型 ID"
                429 -> "請求過於頻繁或額度不足（HTTP 429），請稍後再試"
                in 500..599 -> "模型伺服器暫時異常（HTTP $code），請稍後再試"
                else -> "API 請求失敗（HTTP $code）"
            }
        }
        return if (!detail.isNullOrBlank()) "$base\n$detail" else base
    }
}

object Strings {

    val En = AppStrings(
        languageCode = AppLanguage.EN,
        newChat = "New chat",
        settings = "Settings",
        backToChat = "Back to chat",
        openDrawer = "Open sessions",
        moreOptions = "More options",
        sessionStats = "Session stats",
        clearConversation = "Clear conversation",
        providerAndSettings = "Providers & settings",
        copy = "Copy",
        copyMessage = "Copy message",
        copiedToClipboard = "Copied to clipboard",
        retry = "Retry",
        regenerate = "Regenerate",
        cancel = "Cancel",
        delete = "Delete",
        clear = "Clear",
        apply = "Apply",
        on = "On",
        off = "Off",
        show = "Show",
        hide = "Hide",
        load = "Load",
        loadModels = "Load models",
        loading = "Loading",
        addProvider = "+ Add",
        customProviderDefault = "Custom",
        openSettings = "Open settings",
        configureConnection = "Configure API",
        scrollToLatest = "Scroll to bottom",
        modeIdle = "IDLE",
        modeStreaming = "LIVE",
        modeError = "ERR",
        modeStream = "stream",
        modeOnce = "once",
        unset = "unset",
        unsetModel = "no model",
        notRequiredLocal = "not required (local)",
        waitingFirstToken = "waiting",
        waitingResponse = "Waiting for response",
        thinkingInProgress = "Thinking",
        thinkingProcess = "Reasoning",
        thinkingPrefix = "think",
        inputPlaceholder = "Type a message",
        inputStreamingPlaceholder = "Waiting for response…",
        sendMessage = "Send message",
        stopGenerating = "Stop generation",
        appSubtitle = "Multi-provider terminal LLM chat client",
        sectionProviders = "# Providers",
        sectionTryAsking = "# Try asking",
        starters = listOf(
            "Explain how Kotlin Coroutines work with a short example",
            "Tighten a weekly engineering status update",
            "Compare REST and GraphQL trade-offs for mobile clients"
        ),
        ttftLabel = "ttft",
        totalLabel = "total",
        estimatedNote = " (est.)",
        statsEstimatedFootnote = "# Values marked with ~ are local estimates when server omits usage",
        finishCancelled = "cancelled",
        finishLength = "length (limit)",
        clearDialogTitle = "Clear conversation?",
        clearDialogBody = "All messages in this conversation will be permanently removed.",
        deleteDialogTitle = "Delete conversation?",
        switchProviderAndModel = "Switch provider & model",
        pickerSearchHint = "Filter or enter model ID",
        thinkingFallbackNote = "# Models without thinking support fall back automatically",
        sectionProvidersEdit = "# Providers (tap to switch & edit)",
        sectionGeneration = "# Generation",
        sectionAppearance = "# Appearance",
        sectionLanguage = "# Language",
        providerNamePlaceholder = "e.g. OpenAI / Local vLLM",
        apiKeyLocalLabel = "api key (optional for local)",
        systemPromptLabel = "system prompt (optional)",
        systemPromptPlaceholder = "e.g. Be concise and provide runnable code.",
        tempPrecise = "precise",
        tempBalanced = "balanced",
        tempCreative = "creative",
        thinkingDepthLabel = "thinking depth",
        streamDesc = "Stream tokens as they generate",
        metricsDesc = "Show speed, TTFT, and token usage",
        testing = "Testing",
        testConnection = "Test connection",
        saveAndEnable = "Save & activate",
        noticeClearedChat = "Conversation cleared",
        errEmptyResponse = "Model returned empty output.",
        errNoMessages = "No messages to send.",
        errRequestFailed = "Request failed. Please try again.",
        errEmptyBody = "Server returned an empty response body.",
        errMissingBaseUrl = "Please enter an API Base URL in settings.",
        errMissingModel = "Please specify a model name in settings.",
        errMissingApiKey = "API key is missing. Add one in settings.",
        errLocalOrRemoteKeyNeeded = "Remote endpoints require an API key.",
        errUnknownHost = "Cannot resolve host. Check network and Base URL.",
        errConnectFailed = "Cannot connect to server. Verify service & network.",
        errTimeout = "Connection timed out while waiting for the model.",
        errNoModelsReturned = "Server returned no models.",
        errParseModelsFailed = "Could not parse /models response format.",
        errFetchModelsFailed = "Failed to fetch models.",
        errTestFailed = "Connection test failed.",
        errInterruptedPrefix = "Interrupted",
        connSuccessNoModels = "Connected (server returned no model list — enter model ID manually)",
        langFollowSystem = "System",
        themeSystem = "System",
        themeLight = "Light",
        themeDark = "Dark",
        protoOpenAi = "OpenAI-compat",
        protoAnthropic = "Anthropic",
        protoGemini = "Gemini native",
        thinkAuto = "Auto",
        thinkOff = "Off",
        thinkLow = "Low",
        thinkMedium = "Medium",
        thinkHigh = "High",
        thinkShortAuto = "auto",
        thinkShortOff = "off",
        thinkShortLow = "low",
        thinkShortMedium = "med",
        thinkShortHigh = "high",
        thinkAutoHint = "Use model default (omit thinking parameters)"
    )

    val ZhHant = AppStrings(
        languageCode = AppLanguage.ZH_HANT,
        newChat = "新對話",
        settings = "設定",
        backToChat = "返回對話",
        openDrawer = "開啟對話列表",
        moreOptions = "更多選項",
        sessionStats = "工作階段統計",
        clearConversation = "清空目前對話",
        providerAndSettings = "供應商與連線設定",
        copy = "複製",
        copyMessage = "複製訊息",
        copiedToClipboard = "已複製到剪貼簿",
        retry = "重試",
        regenerate = "重新生成",
        cancel = "取消",
        delete = "刪除",
        clear = "清空",
        apply = "套用",
        on = "開啟",
        off = "關閉",
        show = "顯示",
        hide = "隱藏",
        load = "載入",
        loadModels = "載入模型",
        loading = "載入中",
        addProvider = "+ 新增",
        customProviderDefault = "自訂供應商",
        openSettings = "前往設定",
        configureConnection = "設定連線",
        scrollToLatest = "捲動至最新訊息",
        modeIdle = "就緒",
        modeStreaming = "生成中",
        modeError = "錯誤",
        modeStream = "串流",
        modeOnce = "單次",
        unset = "未設定",
        unsetModel = "未設定模型",
        notRequiredLocal = "不需要（本機）",
        waitingFirstToken = "等待首字",
        waitingResponse = "等待回應",
        thinkingInProgress = "思考中",
        thinkingProcess = "思考過程",
        thinkingPrefix = "思考",
        inputPlaceholder = "輸入訊息",
        inputStreamingPlaceholder = "等待回應完成…",
        sendMessage = "傳送訊息",
        stopGenerating = "停止生成",
        appSubtitle = "多供應商終端 LLM 聊天客戶端",
        sectionProviders = "# 供應商",
        sectionTryAsking = "# 試試看",
        starters = listOf(
            "用簡單例子解釋 Kotlin Coroutines 的運作方式",
            "把一段工作進度更新改寫得更精簡",
            "比較 REST 與 GraphQL 各自適合的場景"
        ),
        ttftLabel = "首字",
        totalLabel = "總計",
        estimatedNote = "（估算）",
        statsEstimatedFootnote = "# 標有 ~ 的數值為伺服器未回傳 usage 時的本機估算值",
        finishCancelled = "已中斷",
        finishLength = "length (達上限)",
        clearDialogTitle = "清空目前對話？",
        clearDialogBody = "這個對話裡的所有訊息都會被移除，無法復原。",
        deleteDialogTitle = "刪除對話？",
        switchProviderAndModel = "切換供應商與模型",
        pickerSearchHint = "篩選，或輸入模型 ID",
        thinkingFallbackNote = "# 若目前模型不支援思考參數，將自動降級並正常送出對話",
        sectionProvidersEdit = "# 供應商（點選切換與編輯）",
        sectionGeneration = "# 生成",
        sectionAppearance = "# 外觀",
        sectionLanguage = "# 語言",
        providerNamePlaceholder = "例如：OpenAI / 公司內網 vLLM",
        apiKeyLocalLabel = "api key（本機可留空）",
        systemPromptLabel = "system prompt（選填）",
        systemPromptPlaceholder = "例如：請用繁體中文簡潔回答。",
        tempPrecise = "精準",
        tempBalanced = "均衡",
        tempCreative = "發散",
        thinkingDepthLabel = "thinking（思考深度）",
        streamDesc = "邊生成邊顯示輸出",
        metricsDesc = "顯示速度、首字延遲與 Token 消耗",
        testing = "測試中",
        testConnection = "測試連線",
        saveAndEnable = "儲存並啟用",
        noticeClearedChat = "已清空目前對話",
        errEmptyResponse = "模型未回傳任何文字內容。",
        errNoMessages = "沒有可送出的對話訊息。",
        errRequestFailed = "請求失敗，請稍後再試。",
        errEmptyBody = "伺服器回傳空內容，請確認端點設定。",
        errMissingBaseUrl = "請先在設定中填寫 API Base URL。",
        errMissingModel = "請先在設定中指定模型名稱。",
        errMissingApiKey = "尚未設定 API Key，請點選右上角設定填入後再試。",
        errLocalOrRemoteKeyNeeded = "此遠端端點需要填寫 API Key。",
        errUnknownHost = "無法解析伺服器位址，請確認網路連線與 Base URL 是否正確。",
        errConnectFailed = "無法連線至伺服器，請確認服務已啟動且位址可連線。",
        errTimeout = "連線逾時，模型回應時間過長或網路不穩定。",
        errNoModelsReturned = "伺服器未回傳可用模型",
        errParseModelsFailed = "無法解析模型清單格式，請確認伺服器支援 /models 端點。",
        errFetchModelsFailed = "載入模型失敗",
        errTestFailed = "連線測試失敗",
        errInterruptedPrefix = "中斷",
        connSuccessNoModels = "連線成功（伺服器未回傳模型列表，請手動輸入模型名稱）",
        langFollowSystem = "跟隨系統",
        themeSystem = "跟隨系統",
        themeLight = "淺色",
        themeDark = "深色",
        protoOpenAi = "OpenAI 相容",
        protoAnthropic = "Anthropic",
        protoGemini = "Gemini 原生",
        thinkAuto = "自動",
        thinkOff = "關閉",
        thinkLow = "低",
        thinkMedium = "中",
        thinkHigh = "高",
        thinkShortAuto = "自動",
        thinkShortOff = "關",
        thinkShortLow = "低",
        thinkShortMedium = "中",
        thinkShortHigh = "高",
        thinkAutoHint = "依模型預設行為決定（不額外傳送思考參數）"
    )

    val ZhHans = AppStrings(
        languageCode = AppLanguage.ZH_HANS,
        newChat = "新对话",
        settings = "设置",
        backToChat = "返回对话",
        openDrawer = "打开对话列表",
        moreOptions = "更多选项",
        sessionStats = "会话统计",
        clearConversation = "清空当前对话",
        providerAndSettings = "供应商与连接设置",
        copy = "复制",
        copyMessage = "复制消息",
        copiedToClipboard = "已复制到剪贴板",
        retry = "重试",
        regenerate = "重新生成",
        cancel = "取消",
        delete = "删除",
        clear = "清空",
        apply = "应用",
        on = "开启",
        off = "关闭",
        show = "显示",
        hide = "隐藏",
        load = "加载",
        loadModels = "加载模型",
        loading = "加载中",
        addProvider = "+ 新增",
        customProviderDefault = "自定义供应商",
        openSettings = "前往设置",
        configureConnection = "配置连接",
        scrollToLatest = "滚动到最新消息",
        modeIdle = "就绪",
        modeStreaming = "生成中",
        modeError = "错误",
        modeStream = "流式",
        modeOnce = "单次",
        unset = "未设置",
        unsetModel = "未设置模型",
        notRequiredLocal = "不需要（本地）",
        waitingFirstToken = "等待首字",
        waitingResponse = "等待回复",
        thinkingInProgress = "思考中",
        thinkingProcess = "思考过程",
        thinkingPrefix = "思考",
        inputPlaceholder = "输入消息",
        inputStreamingPlaceholder = "等待回复完成…",
        sendMessage = "发送消息",
        stopGenerating = "停止生成",
        appSubtitle = "多供应商终端 LLM 聊天客户端",
        sectionProviders = "# 供应商",
        sectionTryAsking = "# 试试看",
        starters = listOf(
            "用简单例子解释 Kotlin Coroutines 的工作原理",
            "把一段工作进度更新改写得更精简",
            "比较 REST 与 GraphQL 各自适合的场景"
        ),
        ttftLabel = "首字",
        totalLabel = "总计",
        estimatedNote = "（估算）",
        statsEstimatedFootnote = "# 标有 ~ 的数值为服务器未返回 usage 时的本地估算值",
        finishCancelled = "已中断",
        finishLength = "length (达上限)",
        clearDialogTitle = "清空当前对话？",
        clearDialogBody = "该对话中的所有消息都会被移除，无法恢复。",
        deleteDialogTitle = "删除对话？",
        switchProviderAndModel = "切换供应商与模型",
        pickerSearchHint = "筛选，或输入模型 ID",
        thinkingFallbackNote = "# 若当前模型不支持思考参数，将自动降级并正常发送对话",
        sectionProvidersEdit = "# 供应商（点选切换与编辑）",
        sectionGeneration = "# 生成",
        sectionAppearance = "# 外观",
        sectionLanguage = "# 语言",
        providerNamePlaceholder = "例如：OpenAI / 公司内网 vLLM",
        apiKeyLocalLabel = "api key（本地可留空）",
        systemPromptLabel = "system prompt（选填）",
        systemPromptPlaceholder = "例如：请用简体中文简洁回答。",
        tempPrecise = "精准",
        tempBalanced = "均衡",
        tempCreative = "发散",
        thinkingDepthLabel = "thinking（思考深度）",
        streamDesc = "边生成边显示输出",
        metricsDesc = "显示速度、首字延迟与 Token 消耗",
        testing = "测试中",
        testConnection = "测试连接",
        saveAndEnable = "保存并启用",
        noticeClearedChat = "已清空当前对话",
        errEmptyResponse = "模型未返回任何文本内容。",
        errNoMessages = "没有可发送的对话消息。",
        errRequestFailed = "请求失败，请稍后再试。",
        errEmptyBody = "服务器返回空内容，请检查端点设置。",
        errMissingBaseUrl = "请先在设置中填写 API Base URL。",
        errMissingModel = "请先在设置中指定模型名称。",
        errMissingApiKey = "尚未设置 API Key，请在右上角设置填入后再试。",
        errLocalOrRemoteKeyNeeded = "此远程端点需要填写 API Key。",
        errUnknownHost = "无法解析服务器地址，请检查网络连接与 Base URL。",
        errConnectFailed = "无法连接到服务器，请确认服务已启动且地址可达。",
        errTimeout = "连接超时，模型响应过久或网络不稳定。",
        errNoModelsReturned = "服务器未返回可用模型",
        errParseModelsFailed = "无法解析模型列表格式，请确认服务器支持 /models 端点。",
        errFetchModelsFailed = "加载模型失败",
        errTestFailed = "连接测试失败",
        errInterruptedPrefix = "中断",
        connSuccessNoModels = "连接成功（服务器未返回模型列表，请手动输入模型名称）",
        langFollowSystem = "跟随系统",
        themeSystem = "跟随系统",
        themeLight = "浅色",
        themeDark = "深色",
        protoOpenAi = "OpenAI 兼容",
        protoAnthropic = "Anthropic",
        protoGemini = "Gemini 原生",
        thinkAuto = "自动",
        thinkOff = "关闭",
        thinkLow = "低",
        thinkMedium = "中",
        thinkHigh = "高",
        thinkShortAuto = "自动",
        thinkShortOff = "关",
        thinkShortLow = "低",
        thinkShortMedium = "中",
        thinkShortHigh = "高",
        thinkAutoHint = "按模型默认行为决定（不额外发送思考参数）"
    )

    fun resolveLanguage(selected: AppLanguage, locale: Locale = Locale.getDefault()): AppLanguage {
        if (selected != AppLanguage.SYSTEM) return selected
        val lang = locale.language.lowercase(Locale.ROOT)
        if (lang != "zh") return AppLanguage.EN
        val script = locale.script.lowercase(Locale.ROOT)
        val country = locale.country.uppercase(Locale.ROOT)
        return when {
            script == "hant" -> AppLanguage.ZH_HANT
            script == "hans" -> AppLanguage.ZH_HANS
            country in setOf("TW", "HK", "MO") -> AppLanguage.ZH_HANT
            else -> AppLanguage.ZH_HANS
        }
    }

    fun resolve(selected: AppLanguage, locale: Locale = Locale.getDefault()): AppStrings =
        when (resolveLanguage(selected, locale)) {
            AppLanguage.ZH_HANT -> ZhHant
            AppLanguage.ZH_HANS -> ZhHans
            else -> En
        }
}
