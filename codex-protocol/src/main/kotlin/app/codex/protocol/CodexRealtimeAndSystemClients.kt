package app.codex.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Typed client for upstream `thread/realtime/...` voice conversation RPCs (`v2/realtime.rs`).
 */
class RealtimeClient(private val rpc: CodexRpcClient) {

    suspend fun start(
        threadId: String,
        outputModality: String = "audio",
        model: String? = null,
        prompt: String? = null,
        transport: String = "websocket",
    ) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_REALTIME_START,
            params = buildJsonObject {
                put("threadId", threadId)
                put("outputModality", outputModality)
                if (model != null) put("model", model)
                if (prompt != null) put("prompt", prompt)
                put("transport", buildJsonObject { put("type", transport) })
            },
        )
    }

    suspend fun appendAudio(threadId: String, audio: ThreadRealtimeAudioChunk) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_REALTIME_APPEND_AUDIO,
            params = buildJsonObject {
                put("threadId", threadId)
                put("audio", CodexWireCodec.json.encodeToJsonElement(ThreadRealtimeAudioChunk.serializer(), audio))
            },
        )
    }

    suspend fun appendText(threadId: String, text: String, role: String = "user") {
        rpc.requestRaw(
            method = CodexMethods.THREAD_REALTIME_APPEND_TEXT,
            params = buildJsonObject {
                put("threadId", threadId)
                put("text", text)
                put("role", role)
            },
        )
    }

    suspend fun appendSpeech(threadId: String, text: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_REALTIME_APPEND_SPEECH,
            params = buildJsonObject {
                put("threadId", threadId)
                put("text", text)
            },
        )
    }

    suspend fun stop(threadId: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_REALTIME_STOP,
            params = buildJsonObject { put("threadId", threadId) },
        )
    }

    suspend fun list(threadId: String, cursor: String? = null, limit: Int? = null): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.THREAD_REALTIME_LIST,
            params = buildJsonObject {
                put("threadId", threadId)
                if (cursor != null) put("cursor", cursor)
                if (limit != null) put("limit", limit)
            },
        ).jsonObject

    suspend fun listVoices(): List<String> {
        val raw = rpc.requestRaw(CodexMethods.THREAD_REALTIME_LIST_VOICES, JsonObject(emptyMap())).jsonObject
        val voicesElem = raw["voices"]
        if (voicesElem is JsonArray) {
            return voicesElem.mapNotNull { it.jsonPrimitive.contentOrNull }
        }
        if (voicesElem is JsonObject) {
            val v2 = voicesElem["v2"] as? JsonArray ?: voicesElem["v1"] as? JsonArray
            if (v2 != null) return v2.mapNotNull { it.jsonPrimitive.contentOrNull }
        }
        return emptyList()
    }
}
