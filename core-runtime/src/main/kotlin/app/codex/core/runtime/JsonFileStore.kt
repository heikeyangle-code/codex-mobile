package app.codex.core.runtime

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * Lightweight atomic JSON object store for app-only runtime metadata (such as
 * [WorkspaceStore]), stored under `<files>/ubuntu/persist/` so Codex's own
 * `$CODEX_HOME/config.toml` stays 100% clean and upstream-compatible.
 */
internal class JsonFileStore(private val file: File) {

    fun readObject(): JsonObject {
        if (!file.isFile) return JsonObject(emptyMap())
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return JsonObject(emptyMap())
        return runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: JsonObject(emptyMap())
    }

    fun read(key: String): JsonElement? = readObject()[key]

    fun write(key: String, value: JsonElement): Boolean = writeKey(key, value)

    fun writeKey(key: String, value: JsonElement): Boolean = updateObject { current ->
        LinkedHashMap(current).apply { put(key, value) }
    }

    fun removeKey(key: String): Boolean = updateObject { current ->
        LinkedHashMap(current).apply { remove(key) }
    }

    fun updateObject(transform: (Map<String, JsonElement>) -> Map<String, JsonElement>): Boolean =
        synchronized(file.absolutePath.intern()) {
            val updated = JsonObject(transform(readObject()))
            val parent = file.parentFile ?: return false
            parent.mkdirs()
            val tmp = File(parent, "${file.name}.tmp.${System.nanoTime()}")
            return runCatching {
                tmp.writeText(json.encodeToString(JsonObject.serializer(), updated) + "\n", Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
                true
            }.onFailure {
                tmp.delete()
            }.getOrDefault(false)
        }

    companion object {
        private val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }
    }
}
