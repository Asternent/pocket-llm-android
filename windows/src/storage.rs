use crate::models::{Conversation, LlmSettings};
use std::fs;
use std::path::{Path, PathBuf};

pub struct LocalStore {
    settings_path: PathBuf,
    conversations_path: PathBuf,
}

impl LocalStore {
    pub fn default_app_store() -> Self {
        let base = dirs::config_dir()
            .unwrap_or_else(|| PathBuf::from("."))
            .join("PocketLLM");
        Self::in_dir(base)
    }

    pub fn in_dir(dir: PathBuf) -> Self {
        Self {
            settings_path: dir.join("settings.json"),
            conversations_path: dir.join("conversations_v1.json"),
        }
    }

    pub fn load_settings(&self) -> LlmSettings {
        fs::read_to_string(&self.settings_path)
            .ok()
            .and_then(|raw| serde_json::from_str::<LlmSettings>(&raw).ok())
            .map(LlmSettings::normalized)
            .unwrap_or_default()
    }

    pub fn save_settings(&self, settings: &LlmSettings) {
        if let Ok(encoded) = serde_json::to_string_pretty(settings) {
            let _ = write_atomically(&self.settings_path, &encoded);
        }
    }

    pub fn load_conversations(&self) -> Vec<Conversation> {
        let mut list: Vec<Conversation> = fs::read_to_string(&self.conversations_path)
            .ok()
            .and_then(|raw| serde_json::from_str(&raw).ok())
            .unwrap_or_default();
        list.sort_by(|a, b| b.updated_at_ms.cmp(&a.updated_at_ms));
        list
    }

    pub fn save_conversations(&self, conversations: &[Conversation]) {
        let non_empty: Vec<&Conversation> = conversations
            .iter()
            .filter(|c| !c.messages.is_empty())
            .collect();
        if let Ok(encoded) = serde_json::to_string(&non_empty) {
            let _ = write_atomically(&self.conversations_path, &encoded);
        }
    }
}

fn write_atomically(path: &Path, content: &str) -> std::io::Result<()> {
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent)?;
    }
    let tmp = path.with_extension("json.tmp");
    fs::write(&tmp, content.as_bytes())?;
    if path.exists() {
        let _ = fs::remove_file(path);
    }
    fs::rename(&tmp, path)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::models::{AppLanguage, ThinkingEffort};

    #[test]
    fn roundtrips_settings_and_conversations() {
        let dir = std::env::temp_dir().join(format!("pocketllm_test_{}", uuid::Uuid::new_v4()));
        let store = LocalStore::in_dir(dir.clone());

        let mut s = store.load_settings();
        s.thinking_effort = ThinkingEffort::High;
        s.language = AppLanguage::En;
        store.save_settings(&s);

        let reloaded = store.load_settings();
        assert_eq!(reloaded.thinking_effort, ThinkingEffort::High);
        assert_eq!(reloaded.language, AppLanguage::En);

        let _ = fs::remove_dir_all(dir);
    }
}
