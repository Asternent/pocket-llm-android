package com.pocketllm.chat.data.local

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

/** Pure JVM JSON file settings store used on Windows/Desktop (and unit tests). */
class FileSettingsStore(
    private val file: File,
    private val defaultSettings: LlmSettings = LlmSettings(),
    private val json: Json = storageJson
) : SettingsStore {

    private val lock = Any()
    private val _settings = MutableStateFlow(readStored())
    override val settings: StateFlow<LlmSettings> = _settings.asStateFlow()

    override fun save(settings: LlmSettings) {
        _settings.value = settings
        synchronized(lock) {
            runCatching {
                writeAtomically(file, json.encodeToString(settings))
            }
        }
    }

    private fun readStored(): LlmSettings {
        if (!file.exists()) return defaultSettings
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        if (raw.isBlank()) return defaultSettings
        return runCatching {
            json.decodeFromString<LlmSettings>(raw).normalized()
        }.getOrDefault(defaultSettings)
    }
}

class FileConversationStore(
    private val file: File,
    private val json: Json = storageJson,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ConversationStore {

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
                writeAtomically(file, json.encodeToString(conversations))
            }
        }
    }
}

private fun writeAtomically(file: File, content: String) {
    val parent = file.parentFile
    if (parent != null && !parent.exists()) {
        parent.mkdirs()
    }
    val tmpFile = File(file.parentFile, "${file.name}.tmp")
    tmpFile.writeText(content, Charsets.UTF_8)
    if (file.exists() && !tmpFile.renameTo(file)) {
        tmpFile.copyTo(file, overwrite = true)
        tmpFile.delete()
    } else if (!file.exists()) {
        if (!tmpFile.renameTo(file)) {
            tmpFile.copyTo(file, overwrite = true)
            tmpFile.delete()
        }
    }
}

val storageJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = false
}
