use crate::endpoints::{
    anthropic_messages_url, anthropic_models_url, gemini_generate_url, gemini_models_url,
    is_local_endpoint, normalize_base_url, openai_chat_url, openai_models_url,
};
use crate::i18n::{strings_for, Strings};
use crate::models::{ApiProtocol, ChatMessage, LlmSettings, MessageRole, ThinkingEffort};
use futures_util::StreamExt;
use reqwest::Client;
use serde_json::{json, Value};
use std::time::Duration;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct TokenUsage {
    pub prompt_tokens: Option<u32>,
    pub completion_tokens: Option<u32>,
    pub total_tokens: Option<u32>,
    pub reasoning_tokens: Option<u32>,
    pub cached_tokens: Option<u32>,
}

#[derive(Debug, Clone)]
pub enum StreamEvent {
    Content(String),
    Reasoning(String),
    Meta {
        model: Option<String>,
        finish_reason: Option<String>,
    },
    Usage(TokenUsage),
    Done,
    Error(String),
}

pub fn build_http_client() -> Client {
    Client::builder()
        .connect_timeout(Duration::from_secs(20))
        .read_timeout(Duration::from_secs(120))
        .build()
        .expect("Failed to construct HTTP client")
}

pub async fn stream_chat<F>(
    client: &Client,
    settings: &LlmSettings,
    history: &[ChatMessage],
    mut emit: F,
) where
    F: FnMut(StreamEvent),
{
    let result = match settings.active_provider().protocol {
        ApiProtocol::OpenAiCompat => stream_openai(client, settings, history, &mut emit).await,
        ApiProtocol::Anthropic => stream_anthropic(client, settings, history, &mut emit).await,
        ApiProtocol::Gemini => stream_gemini(client, settings, history, &mut emit).await,
    };

    match result {
        Ok(()) => emit(StreamEvent::Done),
        Err(err) => emit(StreamEvent::Error(err)),
    }
}

pub async fn fetch_models(client: &Client, settings: &LlmSettings) -> Result<Vec<String>, String> {
    let s = strings_for(settings.language);
    let provider = settings.active_provider();
    let base = normalize_base_url(&provider.base_url);
    if base.is_empty() {
        return Err(s.err_missing_base_url.to_string());
    }

    match provider.protocol {
        ApiProtocol::OpenAiCompat => {
            let url = openai_models_url(&base)?;
            let mut req = client.get(url).header("Accept", "application/json");
            if !provider.api_key.trim().is_empty() {
                req = req.header("Authorization", format!("Bearer {}", provider.api_key.trim()));
            }
            let resp = req.send().await.map_err(|e| map_network_err(e, s))?;
            let status = resp.status().as_u16();
            let raw = resp.text().await.unwrap_or_default();
            if !(200..300).contains(&status) {
                return Err(map_http_err(status, &raw, s));
            }
            parse_openai_models(&raw, s)
        }
        ApiProtocol::Anthropic => {
            let url = anthropic_models_url(&base)?;
            let mut req = client
                .get(url)
                .header("Accept", "application/json")
                .header("anthropic-version", "2023-06-01");
            if !provider.api_key.trim().is_empty() {
                req = req.header("x-api-key", provider.api_key.trim());
            }
            let resp = req.send().await.map_err(|e| map_network_err(e, s))?;
            let status = resp.status().as_u16();
            let raw = resp.text().await.unwrap_or_default();
            if !(200..300).contains(&status) {
                return Err(map_http_err(status, &raw, s));
            }
            parse_openai_models(&raw, s)
        }
        ApiProtocol::Gemini => {
            let url = gemini_models_url(&base)?;
            let mut req = client.get(url).header("Accept", "application/json");
            if !provider.api_key.trim().is_empty() {
                req = req.header("x-goog-api-key", provider.api_key.trim());
            }
            let resp = req.send().await.map_err(|e| map_network_err(e, s))?;
            let status = resp.status().as_u16();
            let raw = resp.text().await.unwrap_or_default();
            if !(200..300).contains(&status) {
                return Err(map_http_err(status, &raw, s));
            }
            parse_gemini_models(&raw, s)
        }
    }
}

pub async fn test_connection(
    client: &Client,
    settings: &LlmSettings,
) -> Result<(String, Vec<String>), String> {
    let s = strings_for(settings.language);
    let provider = settings.active_provider();
    let base = normalize_base_url(&provider.base_url);
    if base.is_empty() {
        return Err(s.err_missing_base_url.to_string());
    }
    if provider.api_key.trim().is_empty() && !is_local_endpoint(&base) {
        return Err(s.err_local_or_remote_key_needed.to_string());
    }
    let models = fetch_models(client, settings).await?;
    let summary = if models.is_empty() {
        s.conn_success_no_models.to_string()
    } else {
        s.detected_models(models.len())
    };
    Ok((summary, models))
}

async fn stream_openai<F: FnMut(StreamEvent)>(
    client: &Client,
    settings: &LlmSettings,
    history: &[ChatMessage],
    emit: &mut F,
) -> Result<(), String> {
    let s = strings_for(settings.language);
    let provider = settings.active_provider();
    validate_provider(provider, s)?;
    let url = openai_chat_url(&provider.base_url)?;

    let mut api_messages = Vec::new();
    if !settings.system_prompt.trim().is_empty() {
        api_messages.push(json!({"role": "system", "content": settings.system_prompt.trim()}));
    }
    for m in history {
        if !m.is_error && !m.content.trim().is_empty() {
            api_messages.push(json!({"role": m.role.api_value(), "content": m.content}));
        }
    }

    let mut include_stream_usage = settings.stream_responses;
    let mut include_reasoning = settings.thinking_effort.openai_value().is_some();

    let mut resp = send_openai_req(
        client,
        &url,
        settings,
        &api_messages,
        include_stream_usage,
        include_reasoning,
        s,
    )
    .await?;

    let mut retries = 2;
    while resp.status().as_u16() == 400 && retries > 0 {
        let err_body = resp.text().await.unwrap_or_default();
        let lower = err_body.to_lowercase();
        let drop_usage = include_stream_usage
            && (lower.contains("stream_options")
                || lower.contains("include_usage")
                || lower.contains("extra_forbidden"));
        let drop_reasoning = include_reasoning
            && (lower.contains("reasoning_effort")
                || lower.contains("reasoning")
                || lower.contains("thinking")
                || lower.contains("extra_forbidden")
                || lower.contains("unrecognized"));
        if !drop_usage && !drop_reasoning {
            return Err(map_http_err(400, &err_body, s));
        }
        if drop_usage {
            include_stream_usage = false;
        }
        if drop_reasoning {
            include_reasoning = false;
        }
        retries -= 1;
        resp = send_openai_req(
            client,
            &url,
            settings,
            &api_messages,
            include_stream_usage,
            include_reasoning,
            s,
        )
        .await?;
    }

    let status = resp.status().as_u16();
    if !(200..300).contains(&status) {
        let body = resp.text().await.unwrap_or_default();
        return Err(map_http_err(status, &body, s));
    }

    let content_type = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("")
        .to_lowercase();

    if !settings.stream_responses || content_type.contains("application/json") {
        let raw = resp.text().await.map_err(|e| map_network_err(e, s))?;
        parse_openai_non_streaming(&raw, s, emit)?;
        return Ok(());
    }

    consume_sse_lines(resp, s, |line| {
        if let Some(data) = line.strip_prefix("data:") {
            let payload = data.trim();
            if payload == "[DONE]" {
                return Ok(false);
            }
            if !payload.is_empty() {
                parse_openai_sse_chunk(payload, emit);
            }
        } else if line.starts_with('{') {
            parse_openai_non_streaming(line, s, emit)?;
            return Ok(false);
        }
        Ok(true)
    })
    .await
}

async fn send_openai_req(
    client: &Client,
    url: &str,
    settings: &LlmSettings,
    messages: &[Value],
    include_usage: bool,
    include_reasoning: bool,
    s: &'static Strings,
) -> Result<reqwest::Response, String> {
    let provider = settings.active_provider();
    let mut body = json!({
        "model": provider.model.trim(),
        "messages": messages,
        "temperature": settings.temperature as f64,
        "stream": settings.stream_responses,
    });
    if include_usage {
        body["stream_options"] = json!({"include_usage": true});
    }
    if include_reasoning {
        if let Some(effort) = settings.thinking_effort.openai_value() {
            body["reasoning_effort"] = json!(effort);
        }
    }

    let mut req = client
        .post(url)
        .header("Content-Type", "application/json")
        .header(
            "Accept",
            if settings.stream_responses {
                "text/event-stream"
            } else {
                "application/json"
            },
        )
        .json(&body);

    if !provider.api_key.trim().is_empty() {
        req = req.header("Authorization", format!("Bearer {}", provider.api_key.trim()));
    }
    req.send().await.map_err(|e| map_network_err(e, s))
}

async fn stream_anthropic<F: FnMut(StreamEvent)>(
    client: &Client,
    settings: &LlmSettings,
    history: &[ChatMessage],
    emit: &mut F,
) -> Result<(), String> {
    let s = strings_for(settings.language);
    let provider = settings.active_provider();
    validate_provider(provider, s)?;
    let url = anthropic_messages_url(&provider.base_url)?;

    let mut merged: Vec<(String, String)> = Vec::new();
    for m in history {
        if m.is_error || m.content.trim().is_empty() || m.role == MessageRole::System {
            continue;
        }
        let role = if m.role == MessageRole::User {
            "user"
        } else {
            "assistant"
        };
        if let Some(last) = merged.last_mut() {
            if last.0 == role {
                last.1.push_str("\n\n");
                last.1.push_str(&m.content);
                continue;
            }
        }
        merged.push((role.to_string(), m.content.clone()));
    }
    if merged.is_empty() {
        return Err(s.err_no_messages.to_string());
    }
    let api_messages: Vec<Value> = merged
        .into_iter()
        .map(|(role, content)| json!({"role": role, "content": content}))
        .collect();

    let mut include_thinking = settings.thinking_effort != ThinkingEffort::Auto;
    let mut resp = send_anthropic_req(client, &url, settings, &api_messages, include_thinking, s).await?;

    if resp.status().as_u16() == 400 && include_thinking {
        let err_body = resp.text().await.unwrap_or_default();
        let lower = err_body.to_lowercase();
        if lower.contains("thinking") || lower.contains("budget_tokens") || lower.contains("extra_forbidden") {
            include_thinking = false;
            resp = send_anthropic_req(client, &url, settings, &api_messages, include_thinking, s).await?;
        } else {
            return Err(map_http_err(400, &err_body, s));
        }
    }

    let status = resp.status().as_u16();
    if !(200..300).contains(&status) {
        let body = resp.text().await.unwrap_or_default();
        return Err(map_http_err(status, &body, s));
    }

    let content_type = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("")
        .to_lowercase();

    if !settings.stream_responses || content_type.contains("application/json") {
        let raw = resp.text().await.map_err(|e| map_network_err(e, s))?;
        parse_anthropic_non_streaming(&raw, s, emit)?;
        return Ok(());
    }

    let mut input_tokens: Option<u32> = None;
    let mut output_tokens: Option<u32> = None;
    let mut cache_read: Option<u32> = None;

    consume_sse_lines(resp, s, |line| {
        if let Some(data) = line.strip_prefix("data:") {
            let payload = data.trim();
            if payload.is_empty() || payload == "[DONE]" {
                return Ok(true);
            }
            if let Ok(v) = serde_json::from_str::<Value>(payload) {
                match v.get("type").and_then(|t| t.as_str()) {
                    Some("message_start") => {
                        if let Some(msg) = v.get("message") {
                            if let Some(m) = msg.get("model").and_then(|x| x.as_str()) {
                                emit(StreamEvent::Meta {
                                    model: Some(m.to_string()),
                                    finish_reason: None,
                                });
                            }
                            if let Some(u) = msg.get("usage") {
                                input_tokens = u.get("input_tokens").and_then(as_u32).or(input_tokens);
                                output_tokens = u.get("output_tokens").and_then(as_u32).or(output_tokens);
                                cache_read = u
                                    .get("cache_read_input_tokens")
                                    .and_then(as_u32)
                                    .or(cache_read);
                            }
                        }
                    }
                    Some("content_block_delta") => {
                        if let Some(delta) = v.get("delta") {
                            match delta.get("type").and_then(|t| t.as_str()) {
                                Some("text_delta") => {
                                    if let Some(txt) = delta.get("text").and_then(|x| x.as_str()) {
                                        if !txt.is_empty() {
                                            emit(StreamEvent::Content(txt.to_string()));
                                        }
                                    }
                                }
                                Some("thinking_delta") => {
                                    if let Some(th) = delta.get("thinking").and_then(|x| x.as_str()) {
                                        if !th.is_empty() {
                                            emit(StreamEvent::Reasoning(th.to_string()));
                                        }
                                    }
                                }
                                _ => {}
                            }
                        }
                    }
                    Some("message_delta") => {
                        if let Some(stop) = v
                            .get("delta")
                            .and_then(|d| d.get("stop_reason"))
                            .and_then(|x| x.as_str())
                        {
                            emit(StreamEvent::Meta {
                                model: None,
                                finish_reason: Some(normalize_anthropic_stop(stop).to_string()),
                            });
                        }
                        if let Some(u) = v.get("usage") {
                            output_tokens = u.get("output_tokens").and_then(as_u32).or(output_tokens);
                            input_tokens = u.get("input_tokens").and_then(as_u32).or(input_tokens);
                            cache_read = u
                                .get("cache_read_input_tokens")
                                .and_then(as_u32)
                                .or(cache_read);
                        }
                    }
                    Some("error") => {
                        let msg = v
                            .get("error")
                            .and_then(|e| e.get("message"))
                            .and_then(|m| m.as_str())
                            .unwrap_or(s.err_request_failed);
                        return Err(msg.to_string());
                    }
                    _ => {}
                }
            }
        }
        Ok(true)
    })
    .await?;

    if input_tokens.is_some() || output_tokens.is_some() {
        let total = input_tokens.unwrap_or(0) + output_tokens.unwrap_or(0);
        emit(StreamEvent::Usage(TokenUsage {
            prompt_tokens: input_tokens,
            completion_tokens: output_tokens,
            total_tokens: (total > 0).then_some(total),
            reasoning_tokens: None,
            cached_tokens: cache_read.filter(|&c| c > 0),
        }));
    }
    Ok(())
}

async fn send_anthropic_req(
    client: &Client,
    url: &str,
    settings: &LlmSettings,
    messages: &[Value],
    include_thinking: bool,
    s: &'static Strings,
) -> Result<reqwest::Response, String> {
    let provider = settings.active_provider();
    let effort = settings.thinking_effort;
    let thinking_obj = if include_thinking {
        match effort {
            ThinkingEffort::Auto => None,
            ThinkingEffort::Off => Some(json!({"type": "disabled"})),
            ThinkingEffort::Low | ThinkingEffort::Medium | ThinkingEffort::High => Some(json!({
                "type": "enabled",
                "budget_tokens": effort.anthropic_budget().unwrap_or(4096)
            })),
        }
    } else {
        None
    };

    let thinking_enabled = include_thinking && effort.is_active();
    let budget = effort.anthropic_budget().unwrap_or(0);
    let max_tokens = if thinking_enabled {
        4096u32.max(budget + 4096)
    } else {
        4096
    };

    let mut body = json!({
        "model": provider.model.trim(),
        "max_tokens": max_tokens,
        "messages": messages,
        "stream": settings.stream_responses,
    });
    if !settings.system_prompt.trim().is_empty() {
        body["system"] = json!(settings.system_prompt.trim());
    }
    if !thinking_enabled {
        body["temperature"] = json!(settings.temperature.clamp(0.0, 1.0) as f64);
    }
    if let Some(thinking) = thinking_obj {
        body["thinking"] = thinking;
    }

    let mut req = client
        .post(url)
        .header("Content-Type", "application/json")
        .header("anthropic-version", "2023-06-01")
        .header(
            "Accept",
            if settings.stream_responses {
                "text/event-stream"
            } else {
                "application/json"
            },
        )
        .json(&body);

    if !provider.api_key.trim().is_empty() {
        req = req.header("x-api-key", provider.api_key.trim());
    }
    req.send().await.map_err(|e| map_network_err(e, s))
}

async fn stream_gemini<F: FnMut(StreamEvent)>(
    client: &Client,
    settings: &LlmSettings,
    history: &[ChatMessage],
    emit: &mut F,
) -> Result<(), String> {
    let s = strings_for(settings.language);
    let provider = settings.active_provider();
    validate_provider(provider, s)?;
    let url = gemini_generate_url(&provider.base_url, &provider.model, settings.stream_responses)?;

    let contents: Vec<Value> = history
        .iter()
        .filter(|m| !m.is_error && !m.content.trim().is_empty() && m.role != MessageRole::System)
        .map(|m| {
            let role = if m.role == MessageRole::User {
                "user"
            } else {
                "model"
            };
            json!({"role": role, "parts": [{"text": m.content}]})
        })
        .collect();
    if contents.is_empty() {
        return Err(s.err_no_messages.to_string());
    }

    let mut include_thinking = settings.thinking_effort != ThinkingEffort::Auto;
    let mut resp = send_gemini_req(client, &url, settings, &contents, include_thinking, s).await?;

    if resp.status().as_u16() == 400 && include_thinking {
        let err_body = resp.text().await.unwrap_or_default();
        let lower = err_body.to_lowercase();
        if lower.contains("thinking")
            || lower.contains("thinkingconfig")
            || lower.contains("thinkingbudget")
            || lower.contains("includethoughts")
        {
            include_thinking = false;
            resp = send_gemini_req(client, &url, settings, &contents, include_thinking, s).await?;
        } else {
            return Err(map_http_err(400, &err_body, s));
        }
    }

    let status = resp.status().as_u16();
    if !(200..300).contains(&status) {
        let body = resp.text().await.unwrap_or_default();
        return Err(map_http_err(status, &body, s));
    }

    let content_type = resp
        .headers()
        .get("content-type")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("")
        .to_lowercase();

    if !settings.stream_responses || content_type.contains("application/json") {
        let raw = resp.text().await.map_err(|e| map_network_err(e, s))?;
        parse_gemini_chunk(&raw, emit);
        return Ok(());
    }

    consume_sse_lines(resp, s, |line| {
        if let Some(data) = line.strip_prefix("data:") {
            let payload = data.trim();
            if !payload.is_empty() && payload != "[DONE]" {
                parse_gemini_chunk(payload, emit);
            }
        }
        Ok(true)
    })
    .await
}

async fn send_gemini_req(
    client: &Client,
    url: &str,
    settings: &LlmSettings,
    contents: &[Value],
    include_thinking: bool,
    s: &'static Strings,
) -> Result<reqwest::Response, String> {
    let provider = settings.active_provider();
    let mut gen_cfg = json!({"temperature": settings.temperature as f64});
    if include_thinking {
        match settings.thinking_effort {
            ThinkingEffort::Auto => {}
            ThinkingEffort::Off => {
                gen_cfg["thinkingConfig"] = json!({"thinkingBudget": 0});
            }
            ThinkingEffort::Low | ThinkingEffort::Medium | ThinkingEffort::High => {
                gen_cfg["thinkingConfig"] = json!({
                    "thinkingBudget": settings.thinking_effort.gemini_budget().unwrap_or(8192),
                    "includeThoughts": true
                });
            }
        }
    }

    let mut body = json!({
        "contents": contents,
        "generationConfig": gen_cfg,
    });
    if !settings.system_prompt.trim().is_empty() {
        body["systemInstruction"] = json!({"parts": [{"text": settings.system_prompt.trim()}]});
    }

    let mut req = client
        .post(url)
        .header("Content-Type", "application/json")
        .header(
            "Accept",
            if settings.stream_responses {
                "text/event-stream"
            } else {
                "application/json"
            },
        )
        .json(&body);

    if !provider.api_key.trim().is_empty() {
        req = req.header("x-goog-api-key", provider.api_key.trim());
    }
    req.send().await.map_err(|e| map_network_err(e, s))
}

async fn consume_sse_lines<F>(
    resp: reqwest::Response,
    s: &'static Strings,
    mut on_line: F,
) -> Result<(), String>
where
    F: FnMut(&str) -> Result<bool, String>,
{
    let mut stream = resp.bytes_stream();
    let mut buffer = String::new();
    while let Some(chunk_res) = stream.next().await {
        let chunk = chunk_res.map_err(|e| map_network_err(e, s))?;
        buffer.push_str(&String::from_utf8_lossy(&chunk));
        while let Some(pos) = buffer.find('\n') {
            let line = buffer[..pos].trim().to_string();
            buffer.drain(..=pos);
            if line.is_empty() || line.starts_with(':') {
                continue;
            }
            if !on_line(&line)? {
                return Ok(());
            }
        }
    }
    let rem = buffer.trim();
    if !rem.is_empty() && !rem.starts_with(':') {
        let _ = on_line(rem)?;
    }
    Ok(())
}

pub fn parse_openai_sse_chunk<F: FnMut(StreamEvent)>(data: &str, emit: &mut F) {
    let Ok(v) = serde_json::from_str::<Value>(data) else {
        return;
    };
    let mut finish_reason: Option<String> = None;
    if let Some(choices) = v.get("choices").and_then(|c| c.as_array()) {
        for choice in choices {
            if let Some(fr) = choice.get("finish_reason").and_then(|x| x.as_str()) {
                if !fr.is_empty() {
                    finish_reason = Some(fr.to_string());
                }
            }
            if let Some(delta) = choice.get("delta") {
                if let Some(r) = delta
                    .get("reasoning_content")
                    .or_else(|| delta.get("reasoning"))
                    .and_then(|x| x.as_str())
                {
                    if !r.is_empty() {
                        emit(StreamEvent::Reasoning(r.to_string()));
                    }
                }
                if let Some(c) = delta.get("content").and_then(|x| x.as_str()) {
                    if !c.is_empty() {
                        emit(StreamEvent::Content(c.to_string()));
                    }
                }
            }
        }
    }
    let model = v.get("model").and_then(|x| x.as_str()).map(String::from);
    if model.is_some() || finish_reason.is_some() {
        emit(StreamEvent::Meta {
            model,
            finish_reason,
        });
    }
    if let Some(usage) = v.get("usage").and_then(parse_openai_usage) {
        emit(StreamEvent::Usage(usage));
    }
}

fn parse_openai_non_streaming<F: FnMut(StreamEvent)>(
    raw: &str,
    s: &'static Strings,
    emit: &mut F,
) -> Result<(), String> {
    let v: Value = serde_json::from_str(raw).map_err(|e| s.err_parse_failed(&e.to_string()))?;
    let first = v
        .get("choices")
        .and_then(|c| c.as_array())
        .and_then(|arr| arr.first())
        .ok_or_else(|| s.err_empty_response.to_string())?;
    let msg = first
        .get("message")
        .ok_or_else(|| s.err_empty_message_content.to_string())?;

    let model = v.get("model").and_then(|x| x.as_str()).map(String::from);
    let finish_reason = first
        .get("finish_reason")
        .and_then(|x| x.as_str())
        .map(String::from);
    if model.is_some() || finish_reason.is_some() {
        emit(StreamEvent::Meta {
            model,
            finish_reason,
        });
    }
    if let Some(r) = msg
        .get("reasoning_content")
        .or_else(|| msg.get("reasoning"))
        .and_then(|x| x.as_str())
    {
        if !r.is_empty() {
            emit(StreamEvent::Reasoning(r.to_string()));
        }
    }
    if let Some(c) = msg.get("content").and_then(|x| x.as_str()) {
        if !c.is_empty() {
            emit(StreamEvent::Content(c.to_string()));
        }
    }
    if let Some(usage) = v.get("usage").and_then(parse_openai_usage) {
        emit(StreamEvent::Usage(usage));
    }
    Ok(())
}

fn parse_anthropic_non_streaming<F: FnMut(StreamEvent)>(
    raw: &str,
    s: &'static Strings,
    emit: &mut F,
) -> Result<(), String> {
    let v: Value = serde_json::from_str(raw).map_err(|e| s.err_parse_failed(&e.to_string()))?;
    let model = v.get("model").and_then(|x| x.as_str()).map(String::from);
    let finish_reason = v
        .get("stop_reason")
        .and_then(|x| x.as_str())
        .map(|s| normalize_anthropic_stop(s).to_string());
    if model.is_some() || finish_reason.is_some() {
        emit(StreamEvent::Meta {
            model,
            finish_reason,
        });
    }
    if let Some(blocks) = v.get("content").and_then(|c| c.as_array()) {
        for block in blocks {
            match block.get("type").and_then(|t| t.as_str()) {
                Some("thinking") => {
                    if let Some(th) = block.get("thinking").and_then(|x| x.as_str()) {
                        if !th.is_empty() {
                            emit(StreamEvent::Reasoning(th.to_string()));
                        }
                    }
                }
                Some("text") => {
                    if let Some(txt) = block.get("text").and_then(|x| x.as_str()) {
                        if !txt.is_empty() {
                            emit(StreamEvent::Content(txt.to_string()));
                        }
                    }
                }
                _ => {}
            }
        }
    }
    if let Some(u) = v.get("usage") {
        let p = u.get("input_tokens").and_then(as_u32);
        let c = u.get("output_tokens").and_then(as_u32);
        let total = match (p, c) {
            (Some(a), Some(b)) => Some(a + b),
            (Some(a), None) => Some(a),
            (None, Some(b)) => Some(b),
            _ => None,
        };
        let cached = u
            .get("cache_read_input_tokens")
            .and_then(as_u32)
            .filter(|&x| x > 0);
        if p.is_some() || c.is_some() {
            emit(StreamEvent::Usage(TokenUsage {
                prompt_tokens: p,
                completion_tokens: c,
                total_tokens: total,
                reasoning_tokens: None,
                cached_tokens: cached,
            }));
        }
    }
    Ok(())
}

pub fn parse_gemini_chunk<F: FnMut(StreamEvent)>(raw: &str, emit: &mut F) {
    let Ok(v) = serde_json::from_str::<Value>(raw) else {
        return;
    };
    let candidate = v
        .get("candidates")
        .and_then(|c| c.as_array())
        .and_then(|a| a.first());
    if let Some(parts) = candidate
        .and_then(|c| c.get("content"))
        .and_then(|ct| ct.get("parts"))
        .and_then(|p| p.as_array())
    {
        for part in parts {
            let Some(text) = part.get("text").and_then(|t| t.as_str()) else {
                continue;
            };
            if text.is_empty() {
                continue;
            }
            if part.get("thought").and_then(|b| b.as_bool()) == Some(true) {
                emit(StreamEvent::Reasoning(text.to_string()));
            } else {
                emit(StreamEvent::Content(text.to_string()));
            }
        }
    }
    let model = v.get("modelVersion").and_then(|x| x.as_str()).map(String::from);
    let finish_reason = candidate
        .and_then(|c| c.get("finishReason"))
        .and_then(|x| x.as_str())
        .map(|s| match s.to_uppercase().as_str() {
            "STOP" => "stop".to_string(),
            "MAX_TOKENS" => "length".to_string(),
            "SAFETY" | "RECITATION" => "content_filter".to_string(),
            other => other.to_lowercase(),
        });
    if model.is_some() || finish_reason.is_some() {
        emit(StreamEvent::Meta {
            model,
            finish_reason,
        });
    }
    if let Some(u) = v.get("usageMetadata") {
        let prompt = u.get("promptTokenCount").and_then(as_u32);
        let cand = u.get("candidatesTokenCount").and_then(as_u32);
        let thoughts = u.get("thoughtsTokenCount").and_then(as_u32).filter(|&x| x > 0);
        let total = u.get("totalTokenCount").and_then(as_u32);
        let cached = u
            .get("cachedContentTokenCount")
            .and_then(as_u32)
            .filter(|&x| x > 0);
        if prompt.is_some() || cand.is_some() || total.is_some() {
            let out_sum = cand.unwrap_or(0) + thoughts.unwrap_or(0);
            emit(StreamEvent::Usage(TokenUsage {
                prompt_tokens: prompt,
                completion_tokens: (out_sum > 0).then_some(out_sum).or(cand),
                total_tokens: total,
                reasoning_tokens: thoughts,
                cached_tokens: cached,
            }));
        }
    }
}

fn parse_openai_usage(u: &Value) -> Option<TokenUsage> {
    let prompt = u.get("prompt_tokens").and_then(as_u32);
    let completion = u.get("completion_tokens").and_then(as_u32);
    let total = u.get("total_tokens").and_then(as_u32);
    if prompt.is_none() && completion.is_none() && total.is_none() {
        return None;
    }
    let cached = u
        .get("prompt_tokens_details")
        .and_then(|d| d.get("cached_tokens"))
        .and_then(as_u32)
        .or_else(|| u.get("prompt_cache_hit_tokens").and_then(as_u32))
        .filter(|&x| x > 0);
    let reasoning = u
        .get("completion_tokens_details")
        .and_then(|d| d.get("reasoning_tokens"))
        .and_then(as_u32)
        .filter(|&x| x > 0);
    Some(TokenUsage {
        prompt_tokens: prompt,
        completion_tokens: completion,
        total_tokens: total,
        reasoning_tokens: reasoning,
        cached_tokens: cached,
    })
}

fn parse_openai_models(raw: &str, s: &'static Strings) -> Result<Vec<String>, String> {
    let v: Value = serde_json::from_str(raw)
        .map_err(|_| s.err_parse_models_failed.to_string())?;
    let mut ids: Vec<String> = v
        .get("data")
        .and_then(|d| d.as_array())
        .map(|arr| {
            arr.iter()
                .filter_map(|item| item.get("id").and_then(|x| x.as_str()))
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
                .collect()
        })
        .unwrap_or_default();
    ids.sort();
    ids.dedup();
    Ok(ids)
}

fn parse_gemini_models(raw: &str, s: &'static Strings) -> Result<Vec<String>, String> {
    let v: Value = serde_json::from_str(raw)
        .map_err(|_| s.err_parse_gemini_models_failed.to_string())?;
    let mut ids: Vec<String> = v
        .get("models")
        .and_then(|m| m.as_array())
        .map(|arr| {
            arr.iter()
                .filter(|m| {
                    let methods = m
                        .get("supportedGenerationMethods")
                        .and_then(|x| x.as_array());
                    match methods {
                        None => true,
                        Some(list) if list.is_empty() => true,
                        Some(list) => list.iter().any(|item| {
                            item.as_str()
                                .map(|s| s.eq_ignore_ascii_case("generateContent"))
                                .unwrap_or(false)
                        }),
                    }
                })
                .filter_map(|m| m.get("name").and_then(|x| x.as_str()))
                .map(|s| s.trim_start_matches("models/").trim().to_string())
                .filter(|s| !s.is_empty())
                .collect()
        })
        .unwrap_or_default();
    ids.sort();
    ids.dedup();
    Ok(ids)
}

fn validate_provider(
    provider: &crate::models::ProviderConfig,
    s: &'static Strings,
) -> Result<(), String> {
    let base = normalize_base_url(&provider.base_url);
    if base.is_empty() {
        return Err(s.err_missing_base_url.to_string());
    }
    if provider.model.trim().is_empty() {
        return Err(s.err_missing_model.to_string());
    }
    if provider.api_key.trim().is_empty() && !is_local_endpoint(&base) {
        return Err(s.err_missing_provider_key(&provider.name));
    }
    Ok(())
}

fn normalize_anthropic_stop(reason: &str) -> &str {
    match reason {
        "end_turn" | "stop_sequence" => "stop",
        "max_tokens" => "length",
        other => other,
    }
}

fn as_u32(v: &Value) -> Option<u32> {
    v.as_u64().and_then(|x| u32::try_from(x).ok())
}

fn map_http_err(code: u16, raw: &str, s: &'static Strings) -> String {
    let detail = serde_json::from_str::<Value>(raw)
        .ok()
        .and_then(|v| {
            v.get("error")
                .and_then(|e| e.get("message"))
                .and_then(|m| m.as_str())
                .map(String::from)
        })
        .filter(|s| !s.trim().is_empty());

    s.http_error(code, detail.as_deref())
}

fn map_network_err(err: reqwest::Error, s: &'static Strings) -> String {
    if err.is_timeout() {
        s.err_timeout.to_string()
    } else if err.is_connect() {
        s.err_connect_failed.to_string()
    } else {
        s.err_network_generic(&err.to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_openai_sse_reasoning_content_and_usage() {
        let mut events = Vec::new();
        parse_openai_sse_chunk(
            r#"{"model":"deepseek-reasoner","choices":[{"delta":{"reasoning_content":"想一下","content":"答案"}}]}"#,
            &mut |e| events.push(e),
        );
        parse_openai_sse_chunk(
            r#"{"choices":[],"usage":{"prompt_tokens":100,"completion_tokens":40,"total_tokens":140,"prompt_cache_hit_tokens":50,"completion_tokens_details":{"reasoning_tokens":12}}}"#,
            &mut |e| events.push(e),
        );

        assert!(events.iter().any(|e| matches!(e, StreamEvent::Reasoning(s) if s == "想一下")));
        assert!(events.iter().any(|e| matches!(e, StreamEvent::Content(s) if s == "答案")));
        assert!(events.iter().any(|e| matches!(
            e,
            StreamEvent::Usage(TokenUsage {
                prompt_tokens: Some(100),
                completion_tokens: Some(40),
                total_tokens: Some(140),
                reasoning_tokens: Some(12),
                cached_tokens: Some(50),
            })
        )));
    }

    #[test]
    fn parses_gemini_thoughts_and_usage() {
        let mut events = Vec::new();
        parse_gemini_chunk(
            r#"{"modelVersion":"gemini-2.5-flash","candidates":[{"content":{"parts":[{"text":"推理","thought":true},{"text":"回覆"}]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":50,"candidatesTokenCount":30,"thoughtsTokenCount":15,"totalTokenCount":95,"cachedContentTokenCount":20}}"#,
            &mut |e| events.push(e),
        );
        assert!(events.iter().any(|e| matches!(e, StreamEvent::Reasoning(s) if s == "推理")));
        assert!(events.iter().any(|e| matches!(e, StreamEvent::Content(s) if s == "回覆")));
        assert!(events.iter().any(|e| matches!(
            e,
            StreamEvent::Usage(TokenUsage {
                prompt_tokens: Some(50),
                completion_tokens: Some(45),
                total_tokens: Some(95),
                reasoning_tokens: Some(15),
                cached_tokens: Some(20),
            })
        )));
    }
}
