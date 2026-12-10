package com.pocketllm.chat.data.local

import android.content.Context
import com.pocketllm.chat.data.model.Conversation
import com.pocketllm.chat.data.model.LlmSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

interface SettingsStore {
    val settings: StateFlow<LlmSettings>
    fun save(settings: LlmSettings)
}

interface ConversationStore {
    suspend fun loadAll(): List<Conversation>
    suspend fun saveAll(conversations: List<Conversation>)
}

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

class FileConversationStore(
    private val file: File,
    private val json: Json = storageJson,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ConversationStore {

    constructor(context: Context) : this(File(context.filesDir, "conversations_v1.json"))

    private val writeMutex = Mutex()

    override suspend fun loadAll(): List<Conversation> = withContext(ioDispatcher) {
        writeMutex.withLock {
            if (!file.exists()) return@withLock emptyList()
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            if (raw.isBlank()) return@withLock emptyList()
            runCatching {
                json.decodeFromString<List<Conversation>>(raw)
            }.getOrDefault(emptyList())
        }
    }

    override suspend fun saveAll(conversations: List<Conversation>) {
        withContext(ioDispatcher) {
            writeMutex.withLock {
                val parent = file.parentFile
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }
                val encoded = json.encodeToString(conversations)
                val tmpFile = File(file.parentFile, "${file.name}.tmp")
                tmpFile.writeText(encoded, Charsets.UTF_8)
                if (file.exists() && !tmpFile.renameTo(file)) {
                    tmpFile.copyTo(file, overwrite = true)
                    tmpFile.delete()
                } else if (!file.exists()) {
                    tmpFile.renameTo(file)
                }
            }
        }
    }
}

internal val storageJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}
