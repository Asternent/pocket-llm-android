use crate::endpoints::is_local_endpoint;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum MessageRole {
    User,
    Assistant,
    System,
}

impl MessageRole {
    pub fn api_value(self) -> &'static str {
        match self {
            MessageRole::User => "user",
            MessageRole::Assistant => "assistant",
            MessageRole::System => "system",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ApiProtocol {
    #[serde(rename = "OPENAI_COMPAT")]
    OpenAiCompat,
    #[serde(rename = "ANTHROPIC")]
    Anthropic,
    #[serde(rename = "GEMINI")]
    Gemini,
}

impl ApiProtocol {
    pub const ALL: [ApiProtocol; 3] = [
        ApiProtocol::OpenAiCompat,
        ApiProtocol::Anthropic,
        ApiProtocol::Gemini,
    ];

    pub fn label(self) -> &'static str {
        match self {
            ApiProtocol::OpenAiCompat => "OpenAI 相容",
            ApiProtocol::Anthropic => "Anthropic",
            ApiProtocol::Gemini => "Gemini 原生",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum ThinkingEffort {
    Auto,
    Off,
    Low,
    Medium,
    High,
}

impl Default for ThinkingEffort {
    fn default() -> Self {
        ThinkingEffort::Auto
    }
}

impl ThinkingEffort {
    pub const ALL: [ThinkingEffort; 5] = [
        ThinkingEffort::Auto,
        ThinkingEffort::Off,
        ThinkingEffort::Low,
        ThinkingEffort::Medium,
        ThinkingEffort::High,
    ];

    pub fn label(self) -> &'static str {
        match self {
            ThinkingEffort::Auto => "自動",
            ThinkingEffort::Off => "關閉",
            ThinkingEffort::Low => "低",
            ThinkingEffort::Medium => "中",
            ThinkingEffort::High => "高",
        }
    }

    pub fn short_label(self) -> &'static str {
        match self {
            ThinkingEffort::Auto => "自動",
            ThinkingEffort::Off => "關",
            ThinkingEffort::Low => "低",
            ThinkingEffort::Medium => "中",
            ThinkingEffort::High => "高",
        }
    }

    pub fn is_active(self) -> bool {
        matches!(self, ThinkingEffort::Low | ThinkingEffort::Medium | ThinkingEffort::High)
    }

    pub fn openai_value(self) -> Option<&'static str> {
        match self {
            ThinkingEffort::Auto => None,
            ThinkingEffort::Off => Some("none"),
            ThinkingEffort::Low => Some("low"),
            ThinkingEffort::Medium => Some("medium"),
            ThinkingEffort::High => Some("high"),
        }
    }

    pub fn anthropic_budget(self) -> Option<u32> {
        match self {
            ThinkingEffort::Auto => None,
            ThinkingEffort::Off => Some(0),
            ThinkingEffort::Low => Some(1024),
            ThinkingEffort::Medium => Some(4096),
            ThinkingEffort::High => Some(16000),
        }
    }

    pub fn gemini_budget(self) -> Option<u32> {
        match self {
            ThinkingEffort::Auto => None,
            ThinkingEffort::Off => Some(0),
            ThinkingEffort::Low => Some(1024),
            ThinkingEffort::Medium => Some(8192),
            ThinkingEffort::High => Some(24576),
        }
    }

    pub fn protocol_hint(self, protocol: ApiProtocol) -> String {
        match self {
            ThinkingEffort::Auto => "依模型預設行為決定（不額外傳送思考參數）".to_string(),
            ThinkingEffort::Off => match protocol {
                ApiProtocol::OpenAiCompat => "reasoning_effort = none".to_string(),
                ApiProtocol::Anthropic => "thinking.type = disabled".to_string(),
                ApiProtocol::Gemini => "thinkingBudget = 0".to_string(),
            },
            ThinkingEffort::Low | ThinkingEffort::Medium | ThinkingEffort::High => match protocol {
                ApiProtocol::OpenAiCompat => {
                    format!("reasoning_effort = {}", self.openai_value().unwrap_or_default())
                }
                ApiProtocol::Anthropic => {
                    format!("thinking.budget_tokens = {}", self.anthropic_budget().unwrap_or_default())
                }
                ApiProtocol::Gemini => {
                    format!(
                        "thinkingBudget = {} + includeThoughts",
                        self.gemini_budget().unwrap_or_default()
                    )
                }
            },
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ProviderConfig {
    pub id: String,
    pub name: String,
    pub protocol: ApiProtocol,
    pub base_url: String,
    #[serde(default)]
    pub api_key: String,
    #[serde(default)]
    pub model: String,
    #[serde(default)]
    pub cached_models: Vec<String>,
}

impl ProviderConfig {
    pub fn requires_api_key(&self) -> bool {
        !is_local_endpoint(&self.base_url)
    }

    pub fn is_ready(&self) -> bool {
        !self.base_url.trim().is_empty()
            && !self.model.trim().is_empty()
            && (!self.api_key.trim().is_empty() || !self.requires_api_key())
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct MessageMetrics {
    pub ttft_ms: Option<u64>,
    pub duration_ms: u64,
    pub prompt_tokens: Option<u32>,
    pub completion_tokens: Option<u32>,
    pub reasoning_tokens: Option<u32>,
    pub total_tokens: Option<u32>,
    pub cached_tokens: Option<u32>,
    pub tokens_per_second: Option<f32>,
    pub is_estimated: bool,
    pub provider_name: Option<String>,
    pub model: Option<String>,
    pub finish_reason: Option<String>,
    #[serde(default)]
    pub thinking_effort: Option<ThinkingEffort>,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ChatMessage {
    pub id: String,
    pub role: MessageRole,
    pub content: String,
    #[serde(default)]
    pub reasoning: String,
    pub timestamp_ms: i64,
    #[serde(default)]
    pub is_error: bool,
    #[serde(default)]
    pub metrics: Option<MessageMetrics>,
}

impl ChatMessage {
    pub fn new(role: MessageRole, content: impl Into<String>) -> Self {
        Self {
            id: Uuid::new_v4().to_string(),
            role,
            content: content.into(),
            reasoning: String::new(),
            timestamp_ms: chrono::Utc::now().timestamp_millis(),
            is_error: false,
            metrics: None,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Conversation {
    pub id: String,
    pub title: String,
    pub messages: Vec<ChatMessage>,
    pub created_at_ms: i64,
    pub updated_at_ms: i64,
}

impl Conversation {
    pub fn new() -> Self {
        let now = chrono::Utc::now().timestamp_millis();
        Self {
            id: Uuid::new_v4().to_string(),
            title: "新對話".to_string(),
            messages: Vec::new(),
            created_at_ms: now,
            updated_at_ms: now,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum ThemeMode {
    Dark,
    Light,
}

impl Default for ThemeMode {
    fn default() -> Self {
        ThemeMode::Dark
    }
}

impl ThemeMode {
    pub const ALL: [ThemeMode; 2] = [ThemeMode::Dark, ThemeMode::Light];

    pub fn label(self) -> &'static str {
        match self {
            ThemeMode::Dark => "深色",
            ThemeMode::Light => "淺色",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LlmSettings {
    pub providers: Vec<ProviderConfig>,
    pub active_provider_id: String,
    #[serde(default)]
    pub system_prompt: String,
    #[serde(default = "default_temp")]
    pub temperature: f32,
    #[serde(default = "default_true")]
    pub stream_responses: bool,
    #[serde(default = "default_true")]
    pub show_metrics: bool,
    #[serde(default)]
    pub thinking_effort: ThinkingEffort,
    #[serde(default)]
    pub theme_mode: ThemeMode,
}

fn default_temp() -> f32 {
    0.7
}

fn default_true() -> bool {
    true
}

impl Default for LlmSettings {
    fn default() -> Self {
        Self {
            providers: default_providers(),
            active_provider_id: "openai".to_string(),
            system_prompt: String::new(),
            temperature: 0.7,
            stream_responses: true,
            show_metrics: true,
            thinking_effort: ThinkingEffort::Auto,
            theme_mode: ThemeMode::Dark,
        }
    }
}

impl LlmSettings {
    pub fn normalized(mut self) -> Self {
        if self.providers.is_empty() {
            self.providers = default_providers();
        }
        if !self.providers.iter().any(|p| p.id == self.active_provider_id) {
            self.active_provider_id = self.providers[0].id.clone();
        }
        self.temperature = self.temperature.clamp(0.0, 2.0);
        self
    }

    pub fn active_provider(&self) -> &ProviderConfig {
        self.providers
            .iter()
            .find(|p| p.id == self.active_provider_id)
            .unwrap_or(&self.providers[0])
    }
}

pub fn default_providers() -> Vec<ProviderConfig> {
    vec![
        ProviderConfig {
            id: "openai".to_string(),
            name: "OpenAI".to_string(),
            protocol: ApiProtocol::OpenAiCompat,
            base_url: "https://api.openai.com/v1".to_string(),
            api_key: String::new(),
            model: "gpt-4o-mini".to_string(),
            cached_models: Vec::new(),
        },
        ProviderConfig {
            id: "deepseek".to_string(),
            name: "DeepSeek".to_string(),
            protocol: ApiProtocol::OpenAiCompat,
            base_url: "https://api.deepseek.com/v1".to_string(),
            api_key: String::new(),
            model: "deepseek-chat".to_string(),
            cached_models: Vec::new(),
        },
        ProviderConfig {
            id: "gemini".to_string(),
            name: "Gemini".to_string(),
            protocol: ApiProtocol::Gemini,
            base_url: "https://generativelanguage.googleapis.com/v1beta".to_string(),
            api_key: String::new(),
            model: "gemini-2.5-flash".to_string(),
            cached_models: Vec::new(),
        },
        ProviderConfig {
            id: "claude".to_string(),
            name: "Claude".to_string(),
            protocol: ApiProtocol::Anthropic,
            base_url: "https://api.anthropic.com/v1".to_string(),
            api_key: String::new(),
            model: "claude-sonnet-4-5".to_string(),
            cached_models: Vec::new(),
        },
        ProviderConfig {
            id: "openrouter".to_string(),
            name: "OpenRouter".to_string(),
            protocol: ApiProtocol::OpenAiCompat,
            base_url: "https://openrouter.ai/api/v1".to_string(),
            api_key: String::new(),
            model: "openai/gpt-4o-mini".to_string(),
            cached_models: Vec::new(),
        },
        ProviderConfig {
            id: "ollama".to_string(),
            name: "Ollama".to_string(),
            protocol: ApiProtocol::OpenAiCompat,
            base_url: "http://localhost:11434/v1".to_string(),
            api_key: String::new(),
            model: "llama3.2".to_string(),
            cached_models: Vec::new(),
        },
    ]
}

#[derive(Debug, Clone)]
pub struct ConversationStats {
    pub response_count: usize,
    pub total_prompt_tokens: u32,
    pub total_completion_tokens: u32,
    pub total_reasoning_tokens: u32,
    pub total_cached_tokens: u32,
    pub total_tokens: u32,
    pub average_tok_per_sec: Option<f32>,
    pub average_ttft_ms: Option<u64>,
    pub total_duration_ms: u64,
    pub has_estimated: bool,
    pub models_used: Vec<String>,
}

pub fn summarize_conversation(conv: &Conversation) -> Option<ConversationStats> {
    let list: Vec<&MessageMetrics> = conv
        .messages
        .iter()
        .filter(|m| m.role == MessageRole::Assistant && !m.is_error)
        .filter_map(|m| m.metrics.as_ref())
        .collect();
    if list.is_empty() {
        return None;
    }

    let total_prompt_tokens = list.iter().filter_map(|m| m.prompt_tokens).sum();
    let total_completion_tokens = list.iter().filter_map(|m| m.completion_tokens).sum();
    let total_reasoning_tokens = list.iter().filter_map(|m| m.reasoning_tokens).sum();
    let total_cached_tokens = list.iter().filter_map(|m| m.cached_tokens).sum();
    let total_tokens = list
        .iter()
        .map(|m| {
            m.total_tokens
                .unwrap_or_else(|| m.prompt_tokens.unwrap_or(0) + m.completion_tokens.unwrap_or(0))
        })
        .sum();
    let speeds: Vec<f32> = list.iter().filter_map(|m| m.tokens_per_second).collect();
    let average_tok_per_sec = if speeds.is_empty() {
        None
    } else {
        Some(speeds.iter().sum::<f32>() / speeds.len() as f32)
    };
    let ttfts: Vec<u64> = list.iter().filter_map(|m| m.ttft_ms).collect();
    let average_ttft_ms = if ttfts.is_empty() {
        None
    } else {
        Some(ttfts.iter().sum::<u64>() / ttfts.len() as u64)
    };
    let total_duration_ms = list.iter().map(|m| m.duration_ms).sum();
    let has_estimated = list.iter().any(|m| m.is_estimated);

    let mut models_used = Vec::new();
    for m in &list {
        let mut parts = Vec::new();
        if let Some(p) = &m.provider_name {
            if !p.is_empty() {
                parts.push(p.as_str());
            }
        }
        if let Some(model) = &m.model {
            if !model.is_empty() {
                parts.push(model.as_str());
            }
        }
        if !parts.is_empty() {
            let label = parts.join("/");
            if !models_used.contains(&label) {
                models_used.push(label);
            }
        }
    }

    Some(ConversationStats {
        response_count: list.len(),
        total_prompt_tokens,
        total_completion_tokens,
        total_reasoning_tokens,
        total_cached_tokens,
        total_tokens,
        average_tok_per_sec,
        average_ttft_ms,
        total_duration_ms,
        has_estimated,
        models_used,
    })
}

pub fn build_conversation_title(prompt: &str) -> String {
    let single = prompt.split_whitespace().collect::<Vec<_>>().join(" ");
    let chars: Vec<char> = single.chars().collect();
    if chars.len() <= 24 {
        single
    } else {
        let truncated: String = chars.into_iter().take(24).collect();
        format!("{}…", truncated.trim_end())
    }
}

pub fn estimate_tokens(text: &str) -> u32 {
    if text.trim().is_empty() {
        return 0;
    }
    let mut cjk = 0usize;
    let mut other = 0usize;
    for ch in text.chars() {
        if is_cjk(ch) {
            cjk += 1;
        } else {
            other += 1;
        }
    }
    let raw = cjk as f64 * 0.85 + other as f64 / 4.0;
    (raw.ceil() as u32).max(1)
}

pub fn estimate_messages_tokens(system_prompt: &str, messages: &[ChatMessage]) -> u32 {
    let mut total = 0u32;
    if !system_prompt.trim().is_empty() {
        total += estimate_tokens(system_prompt) + 4;
    }
    for m in messages {
        if !m.is_error && !m.content.trim().is_empty() {
            total += estimate_tokens(&m.content) + 4;
        }
    }
    total
}

fn is_cjk(ch: char) -> bool {
    let c = ch as u32;
    (0x4E00..=0x9FFF).contains(&c)
        || (0x3400..=0x4DBF).contains(&c)
        || (0x3000..=0x30FF).contains(&c)
        || (0xAC00..=0xD7AF).contains(&c)
        || (0xFF00..=0xFFEF).contains(&c)
}

pub fn format_duration(ms: u64) -> String {
    if ms < 1000 {
        format!("{ms}ms")
    } else if ms < 60_000 {
        format!("{:.2}s", ms as f64 / 1000.0)
    } else {
        let mins = ms / 60_000;
        let secs = (ms % 60_000) as f64 / 1000.0;
        format!("{mins}m{secs:.1}s")
    }
}

pub fn format_speed(tok_per_sec: f32, estimated: bool) -> String {
    let prefix = if estimated { "~" } else { "" };
    if tok_per_sec >= 100.0 {
        format!("{prefix}{tok_per_sec:.0} tok/s")
    } else {
        format!("{prefix}{tok_per_sec:.1} tok/s")
    }
}

pub fn format_compact_count(count: u32) -> String {
    if count >= 1_000_000 {
        format!("{:.2}M", count as f64 / 1_000_000.0)
    } else if count >= 10_000 {
        format!("{:.1}k", count as f64 / 1_000.0)
    } else if count >= 1_000 {
        format!("{:.2}k", count as f64 / 1_000.0)
    } else {
        count.to_string()
    }
}

pub fn format_finish_reason(reason: Option<&str>) -> String {
    match reason.map(|s| s.to_lowercase()).as_deref() {
        None | Some("") => "—".to_string(),
        Some("stop") => "stop".to_string(),
        Some("length") => "length (達上限)".to_string(),
        Some("cancelled") | Some("canceled") => "已中斷".to_string(),
        Some("content_filter") => "content_filter".to_string(),
        Some("tool_calls") => "tool_calls".to_string(),
        Some(other) => other.to_string(),
    }
}

pub fn mask_key(key: &str) -> String {
    let trimmed = key.trim();
    let chars: Vec<char> = trimmed.chars().collect();
    if chars.len() <= 8 {
        "•".repeat(chars.len())
    } else {
        let head: String = chars[..3].iter().collect();
        let tail: String = chars[chars.len() - 4..].iter().collect();
        format!("{head}…{tail}")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn title_collapses_newlines_and_truncates() {
        let title = build_conversation_title("第一行內容\n第二行內容很長很長很長很長很長很長很長");
        assert!(!title.contains('\n'));
        assert!(title.ends_with('…'));
        assert!(title.chars().count() <= 25);
    }

    #[test]
    fn estimates_mixed_cjk_and_english_tokens() {
        assert_eq!(estimate_tokens(""), 0);
        assert!(estimate_tokens("你好世界 hello world") >= 6);
    }

    #[test]
    fn formats_metrics_cleanly() {
        assert_eq!(format_duration(420), "420ms");
        assert_eq!(format_duration(3850), "3.85s");
        assert_eq!(format_compact_count(1450), "1.45k");
        assert_eq!(format_speed(54.23, false), "54.2 tok/s");
        assert_eq!(format_speed(124.7, true), "~125 tok/s");
    }
}
