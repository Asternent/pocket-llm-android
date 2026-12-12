use crate::models::ApiProtocol;

pub fn normalize_base_url(raw: &str) -> String {
    let trimmed = raw.trim().trim_end_matches('/');
    if trimmed.is_empty() {
        return String::new();
    }
    let lower = trimmed.to_lowercase();
    if lower.starts_with("http://") || lower.starts_with("https://") {
        trimmed.to_string()
    } else {
        let scheme = if is_local_host_candidate(trimmed) {
            "http://"
        } else {
            "https://"
        };
        format!("{scheme}{trimmed}")
    }
}

pub fn openai_chat_url(raw_base: &str) -> Result<String, String> {
    let base = normalize_base_url(raw_base);
    if base.is_empty() {
        return Err("API Base URL is required.".to_string());
    }
    if base.to_lowercase().ends_with("/chat/completions") {
        return Ok(base);
    }
    if extract_path(&base).is_empty() {
        Ok(format!("{base}/v1/chat/completions"))
    } else {
        Ok(format!("{base}/chat/completions"))
    }
}

pub fn openai_models_url(raw_base: &str) -> Result<String, String> {
    let base = normalize_base_url(raw_base);
    if base.is_empty() {
        return Err("API Base URL is required.".to_string());
    }
    let lower = base.to_lowercase();
    if lower.ends_with("/models") {
        Ok(base)
    } else if lower.ends_with("/chat/completions") {
        Ok(format!(
            "{}/models",
            &base[..base.len() - "/chat/completions".len()]
        ))
    } else if extract_path(&base).is_empty() {
        Ok(format!("{base}/v1/models"))
    } else {
        Ok(format!("{base}/models"))
    }
}

pub fn anthropic_messages_url(raw_base: &str) -> Result<String, String> {
    let base = normalize_base_url(raw_base);
    if base.is_empty() {
        return Err("Anthropic Base URL is required.".to_string());
    }
    if base.to_lowercase().ends_with("/messages") {
        return Ok(base);
    }
    if extract_path(&base).is_empty() {
        Ok(format!("{base}/v1/messages"))
    } else {
        Ok(format!("{base}/messages"))
    }
}

pub fn anthropic_models_url(raw_base: &str) -> Result<String, String> {
    let base = normalize_base_url(raw_base);
    if base.is_empty() {
        return Err("Anthropic Base URL is required.".to_string());
    }
    let lower = base.to_lowercase();
    if lower.ends_with("/models") {
        Ok(base)
    } else if lower.ends_with("/messages") {
        Ok(format!("{}/models", &base[..base.len() - "/messages".len()]))
    } else if extract_path(&base).is_empty() {
        Ok(format!("{base}/v1/models"))
    } else {
        Ok(format!("{base}/models"))
    }
}

pub fn gemini_generate_url(raw_base: &str, model: &str, stream: bool) -> Result<String, String> {
    let base = gemini_api_base(raw_base)?;
    let clean_model = model.trim().trim_start_matches("models/");
    if clean_model.is_empty() {
        return Err("Gemini model name is required.".to_string());
    }
    if stream {
        Ok(format!("{base}/models/{clean_model}:streamGenerateContent?alt=sse"))
    } else {
        Ok(format!("{base}/models/{clean_model}:generateContent"))
    }
}

pub fn gemini_models_url(raw_base: &str) -> Result<String, String> {
    let base = gemini_api_base(raw_base)?;
    Ok(format!("{base}/models"))
}

pub fn preview_endpoint(protocol: ApiProtocol, raw_base: &str, model: &str) -> String {
    let base = normalize_base_url(raw_base);
    if base.is_empty() {
        return String::new();
    }
    match protocol {
        ApiProtocol::OpenAiCompat => openai_chat_url(&base).unwrap_or_default(),
        ApiProtocol::Anthropic => anthropic_messages_url(&base).unwrap_or_default(),
        ApiProtocol::Gemini => {
            let m = if model.trim().is_empty() {
                "{model}"
            } else {
                model.trim()
            };
            gemini_generate_url(&base, m, true).unwrap_or_default()
        }
    }
}

fn gemini_api_base(raw_base: &str) -> Result<String, String> {
    let base = normalize_base_url(raw_base);
    if base.is_empty() {
        return Err("Gemini Base URL is required.".to_string());
    }
    let trimmed = base.strip_suffix("/openai").unwrap_or(&base);
    if extract_path(trimmed).is_empty() {
        Ok(format!("{trimmed}/v1beta"))
    } else {
        Ok(trimmed.to_string())
    }
}

pub fn is_local_endpoint(raw_base: &str) -> bool {
    let norm = normalize_base_url(raw_base);
    if norm.is_empty() {
        return false;
    }
    let after_scheme = norm
        .split_once("://")
        .map(|(_, rest)| rest)
        .unwrap_or(&norm);
    let host_port = after_scheme.split('/').next().unwrap_or("");
    let host = if host_port.starts_with('[') {
        host_port.trim_start_matches('[').split(']').next().unwrap_or("")
    } else {
        host_port.split(':').next().unwrap_or("")
    };
    is_local_host(&host.to_lowercase())
}

fn extract_path(url: &str) -> &str {
    let after_scheme = url.split_once("://").map(|(_, rest)| rest).unwrap_or(url);
    match after_scheme.find('/') {
        Some(idx) => {
            let p = &after_scheme[idx..];
            if p == "/" { "" } else { p }
        }
        None => "",
    }
}

fn is_local_host_candidate(raw: &str) -> bool {
    let host = raw
        .split('/')
        .next()
        .unwrap_or("")
        .split(':')
        .next()
        .unwrap_or("")
        .to_lowercase();
    is_local_host(&host)
}

fn is_local_host(host: &str) -> bool {
    if host.is_empty() {
        return false;
    }
    if matches!(host, "localhost" | "127.0.0.1" | "10.0.2.2" | "::1") {
        return true;
    }
    if host.starts_with("192.168.") || host.starts_with("10.") || host.ends_with(".local") {
        return true;
    }
    if host.starts_with("172.") {
        if let Some(second) = host.split('.').nth(1).and_then(|s| s.parse::<u8>().ok()) {
            if (16..=31).contains(&second) {
                return true;
            }
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn resolves_openai_anthropic_and_gemini_urls() {
        assert_eq!(
            openai_chat_url("api.openai.com").unwrap(),
            "https://api.openai.com/v1/chat/completions"
        );
        assert_eq!(
            anthropic_messages_url("https://api.anthropic.com/v1").unwrap(),
            "https://api.anthropic.com/v1/messages"
        );
        assert_eq!(
            gemini_generate_url(
                "https://generativelanguage.googleapis.com/v1beta",
                "models/gemini-2.5-flash",
                true
            )
            .unwrap(),
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse"
        );
        assert!(is_local_endpoint("localhost:11434/v1"));
        assert!(is_local_endpoint("http://192.168.1.20:11434/v1"));
        assert!(!is_local_endpoint("https://api.openai.com/v1"));
    }
}
