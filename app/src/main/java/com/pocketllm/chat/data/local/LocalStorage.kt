package com.pocketllm.chat.data.local

import android.content.Context
import com.pocketllm.chat.data.model.LlmSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class SharedPreferencesSettingsStore(
    context: Context,
    private val json: Json = storageJson
) : SettingsStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(readStored())
    override val settings: StateFlow<LlmSettings> = _settings.asStateFlow()

    override fun save(settings: LlmSettings) {
        _settings.value = settings
        val encoded = json.encodeToString(settings)
        prefs.edit().putString(KEY_SETTINGS_JSON, encoded).apply()
    }

    private fun readStored(): LlmSettings {
        val raw = prefs.getString(KEY_SETTINGS_JSON, null) ?: return LlmSettings()
        return runCatching { json.decodeFromString<LlmSettings>(raw).normalized() }
            .getOrDefault(LlmSettings())
    }

    companion object {
        private const val PREFS_NAME = "pocket_llm_settings"
        private const val KEY_SETTINGS_JSON = "settings_json"
    }
}

fun androidConversationStore(context: Context): FileConversationStore =
    FileConversationStore(File(context.filesDir, "conversations_v1.json"))
