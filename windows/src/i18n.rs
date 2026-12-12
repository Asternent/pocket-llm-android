use crate::models::{ApiProtocol, AppLanguage, ThemeMode, ThinkingEffort};
use std::sync::OnceLock;

#[cfg(windows)]
#[link(name = "kernel32")]
extern "system" {
    fn GetUserDefaultLocaleName(lp_locale_name: *mut u16, cch_locale_name: i32) -> i32;
}

static SYSTEM_LOCALE: OnceLock<String> = OnceLock::new();

pub fn detect_system_locale() -> String {
    #[cfg(windows)]
    {
        let mut buf = [0u16; 85];
        let len = unsafe { GetUserDefaultLocaleName(buf.as_mut_ptr(), buf.len() as i32) };
        if len > 1 {
            let slice = &buf[..(len as usize - 1)];
            if let Ok(tag) = String::from_utf16(slice) {
                if !tag.trim().is_empty() {
                    return tag;
                }
            }
        }
    }
    for key in ["LC_ALL", "LC_MESSAGES", "LANG"] {
        if let Ok(val) = std::env::var(key) {
            let trimmed = val.trim();
            if !trimmed.is_empty() {
                return trimmed.to_string();
            }
        }
    }
    "en-US".to_string()
}

pub fn system_locale() -> &'static str {
    SYSTEM_LOCALE.get_or_init(detect_system_locale).as_str()
}

pub fn resolve_language_from_tag(selected: AppLanguage, tag: &str) -> AppLanguage {
    if selected != AppLanguage::System {
        return selected;
    }
    let clean = tag
        .split(['.', '@'])
        .next()
        .unwrap_or("")
        .trim()
        .replace('_', "-")
        .to_lowercase();
    let mut parts = clean.split('-').filter(|p| !p.is_empty());
    let Some(lang) = parts.next() else {
        return AppLanguage::En;
    };
    if lang != "zh" {
        return AppLanguage::En;
    }
    let rest: Vec<&str> = parts.collect();
    if rest.iter().any(|&p| p == "hant") {
        return AppLanguage::ZhHant;
    }
    if rest.iter().any(|&p| p == "hans") {
        return AppLanguage::ZhHans;
    }
    if rest.iter().any(|&p| matches!(p, "tw" | "hk" | "mo")) {
        return AppLanguage::ZhHant;
    }
    AppLanguage::ZhHans
}

pub fn resolve_language(selected: AppLanguage) -> AppLanguage {
    resolve_language_from_tag(selected, system_locale())
}

pub fn strings_for(selected: AppLanguage) -> &'static Strings {
    match resolve_language(selected) {
        AppLanguage::ZhHant => &ZH_HANT,
        AppLanguage::ZhHans => &ZH_HANS,
        AppLanguage::En | AppLanguage::System => &EN,
    }
}

pub struct Strings {
    pub lang: AppLanguage,
    // General & navigation
    pub new_chat: &'static str,
    pub plus_new_chat: &'static str,
    pub settings: &'static str,
    pub back_btn: &'static str,
    pub esc_back: &'static str,
    pub collapse_sidebar: &'static str,
    pub show_sidebar: &'static str,
    pub stats: &'static str,
    pub clear: &'static str,
    pub provider_and_settings: &'static str,
    pub copy: &'static str,
    pub copied_to_clipboard: &'static str,
    pub retry: &'static str,
    pub regenerate: &'static str,
    pub cancel: &'static str,
    pub delete: &'static str,
    pub on: &'static str,
    pub off: &'static str,
    pub show: &'static str,
    pub hide: &'static str,
    pub load_models: &'static str,
    pub loading: &'static str,
    pub add_provider: &'static str,
    pub custom_provider_default: &'static str,
    pub open_settings: &'static str,
    pub configure_connection_shortcut: &'static str,
    pub send_btn: &'static str,
    pub stop_btn: &'static str,
    // Modes & status bar
    pub mode_idle: &'static str,
    pub mode_streaming: &'static str,
    pub mode_error: &'static str,
    pub mode_stream: &'static str,
    pub mode_once: &'static str,
    pub unset: &'static str,
    pub unset_model: &'static str,
    pub not_required_local: &'static str,
    pub waiting_first_token: &'static str,
    pub waiting_response: &'static str,
    pub thinking_in_progress: &'static str,
    pub thinking_process: &'static str,
    pub thinking_prefix: &'static str,
    pub input_placeholder: &'static str,
    pub input_streaming_placeholder: &'static str,
    // Boot screen
    pub app_subtitle: &'static str,
    pub section_providers: &'static str,
    pub section_try_asking: &'static str,
    pub starters: [&'static str; 3],
    pub shortcuts_legend: &'static str,
    // Metrics & details
    pub ttft_label: &'static str,
    pub total_label: &'static str,
    pub estimated_note: &'static str,
    pub stats_estimated_footnote: &'static str,
    pub finish_cancelled: &'static str,
    pub finish_length: &'static str,
    // Modals & dialogs
    pub clear_dialog_title: &'static str,
    pub clear_dialog_body: &'static str,
    pub delete_dialog_title: &'static str,
    pub switch_provider_and_model: &'static str,
    pub picker_search_hint: &'static str,
    pub thinking_fallback_note: &'static str,
    // Settings pane
    pub section_providers_edit: &'static str,
    pub section_generation: &'static str,
    pub section_appearance: &'static str,
    pub section_language: &'static str,
    pub provider_name_placeholder: &'static str,
    pub api_key_local_label: &'static str,
    pub system_prompt_label: &'static str,
    pub system_prompt_placeholder: &'static str,
    pub temp_precise: &'static str,
    pub temp_balanced: &'static str,
    pub temp_creative: &'static str,
    pub thinking_depth_label: &'static str,
    pub stream_desc: &'static str,
    pub metrics_desc: &'static str,
    pub testing: &'static str,
    pub test_connection: &'static str,
    pub save_and_enable: &'static str,
    // Notices & errors
    pub notice_cleared_chat: &'static str,
    pub err_empty_response: &'static str,
    pub err_empty_message_content: &'static str,
    pub err_no_messages: &'static str,
    pub err_request_failed: &'static str,
    pub err_missing_base_url: &'static str,
    pub err_missing_model: &'static str,
    pub err_local_or_remote_key_needed: &'static str,
    pub err_connect_failed: &'static str,
    pub err_timeout: &'static str,
    pub err_no_models_returned: &'static str,
    pub err_parse_models_failed: &'static str,
    pub err_parse_gemini_models_failed: &'static str,
    pub err_interrupted_prefix: &'static str,
    pub conn_success_no_models: &'static str,
    // Enum labels
    pub lang_follow_system: &'static str,
    pub theme_dark: &'static str,
    pub theme_light: &'static str,
    pub proto_openai: &'static str,
    pub proto_anthropic: &'static str,
    pub proto_gemini: &'static str,
    pub think_auto: &'static str,
    pub think_off: &'static str,
    pub think_low: &'static str,
    pub think_medium: &'static str,
    pub think_high: &'static str,
    pub think_short_auto: &'static str,
    pub think_short_off: &'static str,
    pub think_short_low: &'static str,
    pub think_short_medium: &'static str,
    pub think_short_high: &'static str,
    pub think_auto_hint: &'static str,
}

impl Strings {
    pub fn language_label(&self, lang: AppLanguage) -> &'static str {
        match lang {
            AppLanguage::System => self.lang_follow_system,
            AppLanguage::En => "English",
            AppLanguage::ZhHant => "繁體中文",
            AppLanguage::ZhHans => "简体中文",
        }
    }

    pub fn theme_label(&self, mode: ThemeMode) -> &'static str {
        match mode {
            ThemeMode::Dark => self.theme_dark,
            ThemeMode::Light => self.theme_light,
        }
    }

    pub fn protocol_label(&self, proto: ApiProtocol) -> &'static str {
        match proto {
            ApiProtocol::OpenAiCompat => self.proto_openai,
            ApiProtocol::Anthropic => self.proto_anthropic,
            ApiProtocol::Gemini => self.proto_gemini,
        }
    }

    pub fn thinking_label(&self, effort: ThinkingEffort) -> &'static str {
        match effort {
            ThinkingEffort::Auto => self.think_auto,
            ThinkingEffort::Off => self.think_off,
            ThinkingEffort::Low => self.think_low,
            ThinkingEffort::Medium => self.think_medium,
            ThinkingEffort::High => self.think_high,
        }
    }

    pub fn thinking_short_label(&self, effort: ThinkingEffort) -> &'static str {
        match effort {
            ThinkingEffort::Auto => self.think_short_auto,
            ThinkingEffort::Off => self.think_short_off,
            ThinkingEffort::Low => self.think_short_low,
            ThinkingEffort::Medium => self.think_short_medium,
            ThinkingEffort::High => self.think_short_high,
        }
    }

    pub fn protocol_hint(&self, effort: ThinkingEffort, proto: ApiProtocol) -> String {
        match effort {
            ThinkingEffort::Auto => self.think_auto_hint.to_string(),
            ThinkingEffort::Off => match proto {
                ApiProtocol::OpenAiCompat => "reasoning_effort = none".to_string(),
                ApiProtocol::Anthropic => "thinking.type = disabled".to_string(),
                ApiProtocol::Gemini => "thinkingBudget = 0".to_string(),
            },
            ThinkingEffort::Low | ThinkingEffort::Medium | ThinkingEffort::High => match proto {
                ApiProtocol::OpenAiCompat => {
                    format!("reasoning_effort = {}", effort.openai_value().unwrap_or_default())
                }
                ApiProtocol::Anthropic => {
                    format!(
                        "thinking.budget_tokens = {}",
                        effort.anthropic_budget().unwrap_or_default()
                    )
                }
                ApiProtocol::Gemini => {
                    format!(
                        "thinkingBudget = {} + includeThoughts",
                        effort.gemini_budget().unwrap_or_default()
                    )
                }
            },
        }
    }

    pub fn display_title<'a>(&self, title: &'a str, is_empty: bool) -> &'a str {
        let trimmed = title.trim();
        if trimmed.is_empty() {
            return self.new_chat;
        }
        if is_empty && matches!(trimmed, "新對話" | "新对话" | "New chat") {
            return self.new_chat;
        }
        title
    }

    pub fn finish_reason(&self, reason: Option<&str>) -> String {
        match reason.map(|s| s.to_lowercase()).as_deref() {
            None | Some("") => "—".to_string(),
            Some("stop") => "stop".to_string(),
            Some("length") => self.finish_length.to_string(),
            Some("cancelled") | Some("canceled") => self.finish_cancelled.to_string(),
            Some("content_filter") => "content_filter".to_string(),
            Some("tool_calls") => "tool_calls".to_string(),
            Some(other) => other.to_string(),
        }
    }

    pub fn chars_count(&self, count: usize) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("{count} chars"),
            AppLanguage::ZhHant | AppLanguage::ZhHans => format!("{count} 字"),
        }
    }

    pub fn messages_count(&self, count: usize) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("{count} msgs"),
            AppLanguage::ZhHant => format!("{count} 則"),
            AppLanguage::ZhHans => format!("{count} 条"),
        }
    }

    pub fn turns_count(&self, count: usize) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("{count} responses"),
            AppLanguage::ZhHant => format!("{count} 次回覆"),
            AppLanguage::ZhHans => format!("{count} 次回复"),
        }
    }

    pub fn detected_models(&self, count: usize) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Connected — {count} models available"),
            AppLanguage::ZhHant => format!("連線成功，共偵測到 {count} 個可用模型"),
            AppLanguage::ZhHans => format!("连接成功，共检测到 {count} 个可用模型"),
        }
    }

    pub fn loaded_models(&self, count: usize) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Loaded {count} available models"),
            AppLanguage::ZhHant => format!("已載入 {count} 個可用模型"),
            AppLanguage::ZhHans => format!("已加载 {count} 个可用模型"),
        }
    }

    pub fn available_models_count(&self, count: usize) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Available models ({count})"),
            AppLanguage::ZhHant | AppLanguage::ZhHans => format!("可用模型（{count}）"),
        }
    }

    pub fn connection_section(&self, provider_name: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("# Connection ({provider_name})"),
            AppLanguage::ZhHant => format!("# 連線（{provider_name}）"),
            AppLanguage::ZhHans => format!("# 连接（{provider_name}）"),
        }
    }

    pub fn provider_setup_warning(&self, provider_name: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!(
                "{provider_name} is not configured yet. Add an API key, switch to another configured provider, or use local Ollama (localhost:11434)."
            ),
            AppLanguage::ZhHant => format!(
                "{provider_name} 尚未完成連線設定。填入 API Key，或切換成已設定的供應商／本機 Ollama（localhost:11434）即可開始。"
            ),
            AppLanguage::ZhHans => format!(
                "{provider_name} 尚未完成连接配置。填入 API Key，或切换到已配置的供应商／本地 Ollama（localhost:11434）即可开始。"
            ),
        }
    }

    pub fn picker_missing_config(&self, provider_name: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => {
                format!("! {provider_name} is missing an API key or endpoint")
            }
            AppLanguage::ZhHant => format!("! {provider_name} 尚未填寫 API Key 或端點"),
            AppLanguage::ZhHans => format!("! {provider_name} 尚未填写 API Key 或端点"),
        }
    }

    pub fn picker_empty_hint(
        &self,
        provider_name: &str,
        protocol: ApiProtocol,
        model: &str,
    ) -> String {
        let proto = self.protocol_label(protocol);
        let default_model = if model.trim().is_empty() {
            self.unset
        } else {
            model.trim()
        };
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!(
                "{provider_name} ({proto}) default: {default_model}. Click \"Load models\" above to fetch, or enter a model ID."
            ),
            AppLanguage::ZhHant => format!(
                "{provider_name}（{proto}）目前預設 {default_model}。按右上「載入模型」可拉取清單，或直接輸入模型 ID。"
            ),
            AppLanguage::ZhHans => format!(
                "{provider_name}（{proto}）当前默认 {default_model}。点右上「加载模型」可拉取列表，或直接输入模型 ID。"
            ),
        }
    }

    pub fn use_custom_model(&self, provider_name: &str, model: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Use {provider_name} / {model}"),
            AppLanguage::ZhHant | AppLanguage::ZhHans => format!("使用 {provider_name} / {model}"),
        }
    }

    pub fn delete_dialog_body(&self, title: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => {
                format!("\"{title}\" will be permanently removed from history.")
            }
            AppLanguage::ZhHant => format!("「{title}」會從紀錄中移除，無法復原。"),
            AppLanguage::ZhHans => format!("「{title}」将从记录中移除，无法恢复。"),
        }
    }

    pub fn saved_settings_notice(&self, provider_name: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Settings saved ({provider_name})"),
            AppLanguage::ZhHant => format!("設定已儲存（{provider_name}）"),
            AppLanguage::ZhHans => format!("设置已保存（{provider_name}）"),
        }
    }

    pub fn switched_notice(&self, provider_name: &str, model: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Switched: {provider_name} / {model}"),
            AppLanguage::ZhHant => format!("已切換：{provider_name} / {model}"),
            AppLanguage::ZhHans => format!("已切换：{provider_name} / {model}"),
        }
    }

    pub fn thinking_notice(&self, effort: ThinkingEffort) -> String {
        let lbl = self.thinking_label(effort);
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Thinking depth: {lbl}"),
            AppLanguage::ZhHant | AppLanguage::ZhHans => format!("思考深度：{lbl}"),
        }
    }

    pub fn custom_provider_indexed(&self, index: usize) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Custom {index}"),
            AppLanguage::ZhHant => format!("自訂 {index}"),
            AppLanguage::ZhHans => format!("自定义 {index}"),
        }
    }

    pub fn err_missing_provider_key(&self, provider_name: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => {
                format!("API key for {provider_name} is missing. Press Ctrl+, to open settings.")
            }
            AppLanguage::ZhHant => {
                format!("尚未設定 {provider_name} 的 API Key，請按 Ctrl+, 開啟設定。")
            }
            AppLanguage::ZhHans => {
                format!("尚未设置 {provider_name} 的 API Key，请按 Ctrl+, 打开设置。")
            }
        }
    }

    pub fn err_parse_failed(&self, detail: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Failed to parse response: {detail}"),
            AppLanguage::ZhHant => format!("回應格式解析失敗：{detail}"),
            AppLanguage::ZhHans => format!("响应格式解析失败：{detail}"),
        }
    }

    pub fn err_network_generic(&self, detail: &str) -> String {
        match self.lang {
            AppLanguage::En | AppLanguage::System => format!("Network error: {detail}"),
            AppLanguage::ZhHant => format!("網路連線錯誤：{detail}"),
            AppLanguage::ZhHans => format!("网络连接错误：{detail}"),
        }
    }

    pub fn http_error(&self, code: u16, detail: Option<&str>) -> String {
        let friendly = match self.lang {
            AppLanguage::En | AppLanguage::System => match code {
                400 => "Invalid request parameters (HTTP 400)".to_string(),
                401 => "Invalid or expired API key (HTTP 401)".to_string(),
                403 => "Access denied for this model (HTTP 403)".to_string(),
                404 => "Endpoint or model not found (HTTP 404)".to_string(),
                429 => "Rate limit or quota exceeded (HTTP 429)".to_string(),
                500..=599 => format!("Server temporarily unavailable (HTTP {code})"),
                _ => format!("API request failed (HTTP {code})"),
            },
            AppLanguage::ZhHant => match code {
                400 => "請求參數無效（HTTP 400）".to_string(),
                401 => "API Key 無效或已過期（HTTP 401），請檢查設定".to_string(),
                403 => "沒有存取此模型的權限（HTTP 403）".to_string(),
                404 => "找不到 API 路徑或模型名稱（HTTP 404）".to_string(),
                429 => "請求過於頻繁或額度不足（HTTP 429）".to_string(),
                500..=599 => format!("模型伺服器暫時異常（HTTP {code}）"),
                _ => format!("API 請求失敗（HTTP {code}）"),
            },
            AppLanguage::ZhHans => match code {
                400 => "请求参数无效（HTTP 400）".to_string(),
                401 => "API Key 无效或已过期（HTTP 401），请检查设置".to_string(),
                403 => "没有访问此模型的权限（HTTP 403）".to_string(),
                404 => "找不到 API 路径或模型名称（HTTP 404）".to_string(),
                429 => "请求过于频繁或额度不足（HTTP 429）".to_string(),
                500..=599 => format!("模型服务器暂时异常（HTTP {code}）"),
                _ => format!("API 请求失败（HTTP {code}）"),
            },
        };
        match detail {
            Some(d) if !d.trim().is_empty() => format!("{friendly}\n{d}"),
            _ => friendly,
        }
    }
}

pub static EN: Strings = Strings {
    lang: AppLanguage::En,
    new_chat: "New chat",
    plus_new_chat: "+ New chat",
    settings: "Settings",
    back_btn: "← Back",
    esc_back: "Esc back",
    collapse_sidebar: "Hide",
    show_sidebar: "Sidebar",
    stats: "Stats",
    clear: "Clear",
    provider_and_settings: "Providers & settings",
    copy: "Copy",
    copied_to_clipboard: "Copied to clipboard",
    retry: "Retry",
    regenerate: "Regenerate",
    cancel: "Cancel",
    delete: "Delete",
    on: "On",
    off: "Off",
    show: "Show",
    hide: "Hide",
    load_models: "Load models",
    loading: "Loading",
    add_provider: "+ Add",
    custom_provider_default: "Custom",
    open_settings: "Open settings",
    configure_connection_shortcut: "Configure API (Ctrl+,)",
    send_btn: "↵ Send",
    stop_btn: "■ Stop",
    mode_idle: "IDLE",
    mode_streaming: "LIVE",
    mode_error: "ERR",
    mode_stream: "stream",
    mode_once: "once",
    unset: "unset",
    unset_model: "no model",
    not_required_local: "not required (local)",
    waiting_first_token: "waiting",
    waiting_response: "Waiting for response",
    thinking_in_progress: "Thinking",
    thinking_process: "Reasoning",
    thinking_prefix: "think",
    input_placeholder: "Type a message (Enter to send, Shift+Enter for newline)",
    input_streaming_placeholder: "Waiting for response… (Esc to stop)",
    app_subtitle: "Multi-provider native terminal LLM chat client",
    section_providers: "# Providers",
    section_try_asking: "# Try asking",
    starters: [
        "Explain Rust ownership and the borrow checker with a short example",
        "Tighten a weekly engineering status update",
        "Compare REST and GraphQL trade-offs for desktop and mobile apps",
    ],
    shortcuts_legend: "Enter Send   Shift+Enter Newline   Ctrl+N New   Ctrl+K Models   Ctrl+T Think   Ctrl+, Config   Esc Stop",
    ttft_label: "ttft",
    total_label: "total",
    estimated_note: " (est.)",
    stats_estimated_footnote: "# Values marked with ~ are local estimates when server omits usage",
    finish_cancelled: "cancelled",
    finish_length: "length (limit)",
    clear_dialog_title: "Clear conversation?",
    clear_dialog_body: "All messages in this conversation will be permanently removed.",
    delete_dialog_title: "Delete conversation?",
    switch_provider_and_model: "Switch provider & model",
    picker_search_hint: "Filter, or enter model ID and press Enter",
    thinking_fallback_note: "# Models without thinking support fall back automatically",
    section_providers_edit: "# Providers (click to switch & edit)",
    section_generation: "# Generation",
    section_appearance: "# Appearance",
    section_language: "# Language",
    provider_name_placeholder: "e.g. OpenAI / Local vLLM",
    api_key_local_label: "api key (optional for local)",
    system_prompt_label: "system prompt (optional)",
    system_prompt_placeholder: "e.g. Be concise and provide runnable code.",
    temp_precise: "precise",
    temp_balanced: "balanced",
    temp_creative: "creative",
    thinking_depth_label: "thinking depth",
    stream_desc: "Stream tokens as they generate",
    metrics_desc: "Show speed, TTFT, and token usage",
    testing: "Testing",
    test_connection: "Test connection",
    save_and_enable: "Save & activate",
    notice_cleared_chat: "Conversation cleared",
    err_empty_response: "Model returned empty output.",
    err_empty_message_content: "Server returned no message content.",
    err_no_messages: "No messages to send.",
    err_request_failed: "Request failed. Please try again.",
    err_missing_base_url: "Please enter an API Base URL in settings.",
    err_missing_model: "Please specify a model name in settings.",
    err_local_or_remote_key_needed: "Remote endpoints require an API key.",
    err_connect_failed: "Cannot connect to server. Verify network, proxy, or local service.",
    err_timeout: "Connection timed out while waiting for the model.",
    err_no_models_returned: "Server returned no models.",
    err_parse_models_failed: "Could not parse /models response format.",
    err_parse_gemini_models_failed: "Could not parse Gemini models response format.",
    err_interrupted_prefix: "Interrupted",
    conn_success_no_models: "Connected (server returned no model list — enter model ID manually)",
    lang_follow_system: "System",
    theme_dark: "Dark",
    theme_light: "Light",
    proto_openai: "OpenAI-compat",
    proto_anthropic: "Anthropic",
    proto_gemini: "Gemini native",
    think_auto: "Auto",
    think_off: "Off",
    think_low: "Low",
    think_medium: "Medium",
    think_high: "High",
    think_short_auto: "auto",
    think_short_off: "off",
    think_short_low: "low",
    think_short_medium: "med",
    think_short_high: "high",
    think_auto_hint: "Use model default (omit thinking parameters)",
};

pub static ZH_HANT: Strings = Strings {
    lang: AppLanguage::ZhHant,
    new_chat: "新對話",
    plus_new_chat: "+ 新對話",
    settings: "設定",
    back_btn: "← 返回",
    esc_back: "Esc 返回",
    collapse_sidebar: "收合",
    show_sidebar: "側欄",
    stats: "統計",
    clear: "清空",
    provider_and_settings: "供應商與設定",
    copy: "複製",
    copied_to_clipboard: "已複製到剪貼簿",
    retry: "重試",
    regenerate: "重新生成",
    cancel: "取消",
    delete: "刪除",
    on: "開啟",
    off: "關閉",
    show: "顯示",
    hide: "隱藏",
    load_models: "載入模型",
    loading: "載入中",
    add_provider: "+ 新增",
    custom_provider_default: "自訂供應商",
    open_settings: "前往設定",
    configure_connection_shortcut: "設定連線 (Ctrl+,)",
    send_btn: "↵ 送出",
    stop_btn: "■ 停止",
    mode_idle: "就緒",
    mode_streaming: "生成中",
    mode_error: "錯誤",
    mode_stream: "串流",
    mode_once: "單次",
    unset: "未設定",
    unset_model: "未設定模型",
    not_required_local: "不需要（本機）",
    waiting_first_token: "等待首字",
    waiting_response: "等待回應",
    thinking_in_progress: "思考中",
    thinking_process: "思考過程",
    thinking_prefix: "思考",
    input_placeholder: "輸入訊息（Enter 送出，Shift+Enter 換行）",
    input_streaming_placeholder: "等待回應完成…（Esc 停止）",
    app_subtitle: "多供應商原生終端 LLM 聊天客戶端",
    section_providers: "# 供應商",
    section_try_asking: "# 試試看",
    starters: [
        "用簡單例子解釋 Rust 的所有權與借用檢查",
        "把一段工作進度更新改寫得更精簡專業",
        "比較 REST 與 GraphQL 各自適合的場景",
    ],
    shortcuts_legend: "Enter 送出   Shift+Enter 換行   Ctrl+N 新對話   Ctrl+K 模型   Ctrl+T 思考   Ctrl+, 設定   Esc 停止",
    ttft_label: "首字",
    total_label: "總計",
    estimated_note: "（估算）",
    stats_estimated_footnote: "# 標有 ~ 的數值為伺服器未回傳 usage 時的本機估算值",
    finish_cancelled: "已中斷",
    finish_length: "length (達上限)",
    clear_dialog_title: "清空目前對話？",
    clear_dialog_body: "這個對話裡的所有訊息都會被移除，無法復原。",
    delete_dialog_title: "刪除對話？",
    switch_provider_and_model: "切換供應商與模型",
    picker_search_hint: "篩選，或輸入模型 ID 按 Enter",
    thinking_fallback_note: "# 不支援思考參數的模型將自動降級並正常送出對話",
    section_providers_edit: "# 供應商（點選切換與編輯）",
    section_generation: "# 生成",
    section_appearance: "# 外觀",
    section_language: "# 語言",
    provider_name_placeholder: "例如：OpenAI / 公司 vLLM",
    api_key_local_label: "api key（本機可留空）",
    system_prompt_label: "system prompt（選填）",
    system_prompt_placeholder: "例如：請用繁體中文簡潔回答。",
    temp_precise: "精準",
    temp_balanced: "均衡",
    temp_creative: "發散",
    thinking_depth_label: "thinking（思考深度）",
    stream_desc: "邊生成邊顯示輸出",
    metrics_desc: "顯示速度、首字延遲與 Token 消耗",
    testing: "測試中",
    test_connection: "測試連線",
    save_and_enable: "儲存並啟用",
    notice_cleared_chat: "已清空目前對話",
    err_empty_response: "模型未回傳任何文字內容。",
    err_empty_message_content: "伺服器未回傳訊息內容。",
    err_no_messages: "沒有可送出的對話訊息。",
    err_request_failed: "請求失敗，請稍後再試。",
    err_missing_base_url: "請先在設定中填寫 API Base URL。",
    err_missing_model: "請先在設定中指定模型名稱。",
    err_local_or_remote_key_needed: "此遠端端點需要填寫 API Key。",
    err_connect_failed: "無法連線至伺服器，請確認網路、代理或本機服務已啟動。",
    err_timeout: "連線逾時，模型回應時間過長或網路不穩定。",
    err_no_models_returned: "伺服器未回傳可用模型",
    err_parse_models_failed: "無法解析模型清單格式，請確認伺服器支援 /models 端點。",
    err_parse_gemini_models_failed: "無法解析 Gemini 模型清單格式。",
    err_interrupted_prefix: "中斷",
    conn_success_no_models: "連線成功（伺服器未回傳模型列表，請手動輸入模型名稱）",
    lang_follow_system: "跟隨系統",
    theme_dark: "深色",
    theme_light: "淺色",
    proto_openai: "OpenAI 相容",
    proto_anthropic: "Anthropic",
    proto_gemini: "Gemini 原生",
    think_auto: "自動",
    think_off: "關閉",
    think_low: "低",
    think_medium: "中",
    think_high: "高",
    think_short_auto: "自動",
    think_short_off: "關",
    think_short_low: "低",
    think_short_medium: "中",
    think_short_high: "高",
    think_auto_hint: "依模型預設行為決定（不額外傳送思考參數）",
};

pub static ZH_HANS: Strings = Strings {
    lang: AppLanguage::ZhHans,
    new_chat: "新对话",
    plus_new_chat: "+ 新对话",
    settings: "设置",
    back_btn: "← 返回",
    esc_back: "Esc 返回",
    collapse_sidebar: "收起",
    show_sidebar: "侧栏",
    stats: "统计",
    clear: "清空",
    provider_and_settings: "供应商与设置",
    copy: "复制",
    copied_to_clipboard: "已复制到剪贴板",
    retry: "重试",
    regenerate: "重新生成",
    cancel: "取消",
    delete: "删除",
    on: "开启",
    off: "关闭",
    show: "显示",
    hide: "隐藏",
    load_models: "加载模型",
    loading: "加载中",
    add_provider: "+ 新增",
    custom_provider_default: "自定义供应商",
    open_settings: "前往设置",
    configure_connection_shortcut: "配置连接 (Ctrl+,)",
    send_btn: "↵ 发送",
    stop_btn: "■ 停止",
    mode_idle: "就绪",
    mode_streaming: "生成中",
    mode_error: "错误",
    mode_stream: "流式",
    mode_once: "单次",
    unset: "未设置",
    unset_model: "未设置模型",
    not_required_local: "不需要（本地）",
    waiting_first_token: "等待首字",
    waiting_response: "等待回复",
    thinking_in_progress: "思考中",
    thinking_process: "思考过程",
    thinking_prefix: "思考",
    input_placeholder: "输入消息（Enter 发送，Shift+Enter 换行）",
    input_streaming_placeholder: "等待回复完成…（Esc 停止）",
    app_subtitle: "多供应商原生终端 LLM 聊天客户端",
    section_providers: "# 供应商",
    section_try_asking: "# 试试看",
    starters: [
        "用简单例子解释 Rust 的所有权与借用检查",
        "把一段工作进度更新改写得更精简专业",
        "比较 REST 与 GraphQL 各自适合的场景",
    ],
    shortcuts_legend: "Enter 发送   Shift+Enter 换行   Ctrl+N 新对话   Ctrl+K 模型   Ctrl+T 思考   Ctrl+, 设置   Esc 停止",
    ttft_label: "首字",
    total_label: "总计",
    estimated_note: "（估算）",
    stats_estimated_footnote: "# 标有 ~ 的数值为服务器未返回 usage 时的本地估算值",
    finish_cancelled: "已中断",
    finish_length: "length (达上限)",
    clear_dialog_title: "清空当前对话？",
    clear_dialog_body: "该对话中的所有消息都会被移除，无法恢复。",
    delete_dialog_title: "删除对话？",
    switch_provider_and_model: "切换供应商与模型",
    picker_search_hint: "筛选，或输入模型 ID 按 Enter",
    thinking_fallback_note: "# 不支持思考参数的模型将自动降级并正常发送对话",
    section_providers_edit: "# 供应商（点选切换与编辑）",
    section_generation: "# 生成",
    section_appearance: "# 外观",
    section_language: "# 语言",
    provider_name_placeholder: "例如：OpenAI / 公司 vLLM",
    api_key_local_label: "api key（本地可留空）",
    system_prompt_label: "system prompt（选填）",
    system_prompt_placeholder: "例如：请用简体中文简洁回答。",
    temp_precise: "精准",
    temp_balanced: "均衡",
    temp_creative: "发散",
    thinking_depth_label: "thinking（思考深度）",
    stream_desc: "边生成边显示输出",
    metrics_desc: "显示速度、首字延迟与 Token 消耗",
    testing: "测试中",
    test_connection: "测试连接",
    save_and_enable: "保存并启用",
    notice_cleared_chat: "已清空当前对话",
    err_empty_response: "模型未返回任何文本内容。",
    err_empty_message_content: "服务器未返回消息内容。",
    err_no_messages: "没有可发送的对话消息。",
    err_request_failed: "请求失败，请稍后再试。",
    err_missing_base_url: "请先在设置中填写 API Base URL。",
    err_missing_model: "请先在设置中指定模型名称。",
    err_local_or_remote_key_needed: "此远程端点需要填写 API Key。",
    err_connect_failed: "无法连接到服务器，请确认网络、代理或本地服务已启动。",
    err_timeout: "连接超时，模型响应过久或网络不稳定。",
    err_no_models_returned: "服务器未返回可用模型",
    err_parse_models_failed: "无法解析模型列表格式，请确认服务器支持 /models 端点。",
    err_parse_gemini_models_failed: "无法解析 Gemini 模型列表格式。",
    err_interrupted_prefix: "中断",
    conn_success_no_models: "连接成功（服务器未返回模型列表，请手动输入模型名称）",
    lang_follow_system: "跟随系统",
    theme_dark: "深色",
    theme_light: "浅色",
    proto_openai: "OpenAI 兼容",
    proto_anthropic: "Anthropic",
    proto_gemini: "Gemini 原生",
    think_auto: "自动",
    think_off: "关闭",
    think_low: "低",
    think_medium: "中",
    think_high: "高",
    think_short_auto: "自动",
    think_short_off: "关",
    think_short_low: "低",
    think_short_medium: "中",
    think_short_high: "高",
    think_auto_hint: "按模型默认行为决定（不额外发送思考参数）",
};

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_system_locale_tags() {
        assert_eq!(resolve_language_from_tag(AppLanguage::System, "zh-TW"), AppLanguage::ZhHant);
        assert_eq!(resolve_language_from_tag(AppLanguage::System, "zh_HK.UTF-8"), AppLanguage::ZhHant);
        assert_eq!(resolve_language_from_tag(AppLanguage::System, "zh-Hant-SG"), AppLanguage::ZhHant);
        assert_eq!(resolve_language_from_tag(AppLanguage::System, "zh-CN"), AppLanguage::ZhHans);
        assert_eq!(resolve_language_from_tag(AppLanguage::System, "zh_SG"), AppLanguage::ZhHans);
        assert_eq!(resolve_language_from_tag(AppLanguage::System, "zh-Hans-TW"), AppLanguage::ZhHans);
        assert_eq!(resolve_language_from_tag(AppLanguage::System, "en-US"), AppLanguage::En);
        assert_eq!(resolve_language_from_tag(AppLanguage::System, "ja-JP"), AppLanguage::En);
        assert_eq!(resolve_language_from_tag(AppLanguage::System, ""), AppLanguage::En);
    }

    #[test]
    fn explicit_language_overrides_locale() {
        assert_eq!(resolve_language_from_tag(AppLanguage::En, "zh-TW"), AppLanguage::En);
        assert_eq!(resolve_language_from_tag(AppLanguage::ZhHant, "en-US"), AppLanguage::ZhHant);
        assert_eq!(resolve_language_from_tag(AppLanguage::ZhHans, "zh-TW"), AppLanguage::ZhHans);
    }

    #[test]
    fn dictionaries_are_complete_and_distinct() {
        assert_eq!(EN.new_chat, "New chat");
        assert_eq!(ZH_HANT.new_chat, "新對話");
        assert_eq!(ZH_HANS.new_chat, "新对话");
        assert_eq!(EN.display_title("新對話", true), "New chat");
        assert_eq!(EN.display_title("Custom title", true), "Custom title");
        assert_eq!(ZH_HANS.display_title("New chat", true), "新对话");
        assert!(EN.http_error(401, Some("bad key")).contains("HTTP 401"));
        assert!(ZH_HANT.http_error(401, None).contains("無效"));
        assert!(ZH_HANS.http_error(401, None).contains("无效"));
    }
}
