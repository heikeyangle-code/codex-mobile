package app.codex.protocol

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Extended domain RPC facades verified against upstream `openai/codex` `rust-v0.177.4`:
 * - Queue & Steer (`thread/queue/...`)
 * - Composer Ghost Predictions (`thread/prediction/request`)
 * - Long-Running Goals (`thread/goal/...`)
 * - Optimistic-Lock ReadState (`thread/readState/update`)
 * - Paginated Turns & Deferred Images (`thread/turns/list`, `thread/images/read`)
 * - Live Streaming Search (`thread/search`, `thread/search/stream`, `thread/search/stream/cancel`)
 * - Background Terminals (`thread/backgroundTerminals/...`)
 * - Projects & Thread Sections (`project/...`, `threadSection/...`, `thread/section/move`)
 * - Native FS & Ripgrep Sessions (`fs/...`, `fuzzyFileSearch/session...`)
 * - Remote Control Pairing, Hooks, Plugin Search/Install, External Agent Config, Voice Settings
 */
class ThreadWorkflowClient(private val rpc: CodexRpcClient) {

    // --- Queue & Steer ---
    suspend fun queueList(threadId: String, cursor: String? = null, limit: Int? = null): ThreadQueueListResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_QUEUE_LIST,
            params = buildJsonObject {
                put("threadId", threadId)
                if (cursor != null) put("cursor", cursor)
                if (limit != null) put("limit", limit)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(ThreadQueueListResponse.serializer(), raw)
    }

    suspend fun queueAdd(
        threadId: String,
        input: List<UserInput>,
        clientUserMessageId: String = UUID.randomUUID().toString(),
    ): JsonElement = rpc.requestRaw(
        method = CodexMethods.THREAD_QUEUE_ADD,
        params = buildJsonObject {
            put("threadId", threadId)
            put("input", CodexWireCodec.json.encodeToJsonElement(ListSerializer(UserInput.serializer()), input))
            put("clientUserMessageId", clientUserMessageId)
        },
    )

    suspend fun queueDelete(threadId: String, queuedSubmissionId: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_QUEUE_DELETE,
            params = buildJsonObject {
                put("threadId", threadId)
                put("queuedSubmissionId", queuedSubmissionId)
            },
        )
    }

    suspend fun queueReorder(threadId: String, queuedSubmissionIds: List<String>) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_QUEUE_REORDER,
            params = buildJsonObject {
                put("threadId", threadId)
                put("queuedSubmissionIds", buildJsonArray { queuedSubmissionIds.forEach { add(JsonPrimitive(it)) } })
            },
        )
    }

    suspend fun queueStart(threadId: String): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.THREAD_QUEUE_START,
            params = buildJsonObject { put("threadId", threadId) },
        )

    // --- Composer Predictions ---
    suspend fun requestPrediction(threadId: String, sourceTurnId: String): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.THREAD_PREDICTION_REQUEST,
            params = buildJsonObject {
                put("threadId", threadId)
                put("sourceTurnId", sourceTurnId)
            },
        )

    // --- Long-Running Goals ---
    suspend fun goalGet(threadId: String): ThreadGoal? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_GOAL_GET,
            params = buildJsonObject { put("threadId", threadId) },
        )
        val goalElem = raw.jsonObject["goal"] ?: return null
        if (goalElem is JsonNull) return null
        return runCatching {
            CodexWireCodec.json.decodeFromJsonElement(ThreadGoal.serializer(), goalElem)
        }.getOrNull()
    }

    suspend fun goalSet(
        threadId: String,
        objective: String? = null,
        status: ThreadGoalStatus? = null,
        origin: ThreadGoalMutationOrigin = ThreadGoalMutationOrigin.User,
    ): ThreadGoal? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_GOAL_SET,
            params = buildJsonObject {
                put("threadId", threadId)
                put("origin", CodexWireCodec.json.encodeToJsonElement(ThreadGoalMutationOrigin.serializer(), origin))
                if (objective != null) put("objective", objective)
                if (status != null) {
                    put("status", CodexWireCodec.json.encodeToJsonElement(ThreadGoalStatus.serializer(), status))
                }
            },
        )
        val goalElem = raw.jsonObject["goal"] ?: return null
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadGoal.serializer(), goalElem) }.getOrNull()
    }

    suspend fun goalClear(
        threadId: String,
        origin: ThreadGoalMutationOrigin = ThreadGoalMutationOrigin.User,
    ) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_GOAL_CLEAR,
            params = buildJsonObject {
                put("threadId", threadId)
                put("origin", CodexWireCodec.json.encodeToJsonElement(ThreadGoalMutationOrigin.serializer(), origin))
            },
        )
    }

    // --- Optimistic-Lock Read State ---
    suspend fun updateReadState(
        threadId: String,
        operation: ThreadReadStateOperation,
        expectedRevision: String,
    ): ThreadReadState? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_READ_STATE_UPDATE,
            params = buildJsonObject {
                put("threadId", threadId)
                put("operation", CodexWireCodec.json.encodeToJsonElement(ThreadReadStateOperation.serializer(), operation))
                put("expectedRevision", expectedRevision)
            },
        )
        val rs = raw.jsonObject["readState"] ?: return null
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadReadState.serializer(), rs) }.getOrNull()
    }

    // --- Paginated Turns & Deferred Images ---
    suspend fun turnsList(
        threadId: String,
        deferImages: Boolean = true,
        cursor: String? = null,
        limit: Int? = null,
    ): JsonObject = rpc.requestRaw(
        method = CodexMethods.THREAD_TURNS_LIST,
        params = buildJsonObject {
            put("threadId", threadId)
            put("deferImages", deferImages)
            if (cursor != null) put("cursor", cursor)
            if (limit != null) put("limit", limit)
        },
    ).jsonObject

    suspend fun readDeferredImage(
        threadId: String,
        turnId: String,
        itemId: String,
        index: Int = 0,
        sourceKey: String? = null,
    ): JsonObject = rpc.requestRaw(
        method = CodexMethods.THREAD_IMAGES_READ,
        params = buildJsonObject {
            put("threadId", threadId)
            put("turnId", turnId)
            put("itemId", itemId)
            put("index", index)
            if (sourceKey != null) put("sourceKey", sourceKey)
        },
    ).jsonObject

    // --- Thread Search (Direct & Streaming) ---
    suspend fun searchThreads(
        query: String,
        limit: Int = 30,
        cursor: String? = null,
    ): List<ThreadRecord> {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_SEARCH,
            params = buildJsonObject {
                put("query", query)
                put("limit", limit)
                if (cursor != null) put("cursor", cursor)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray
            ?: raw.jsonObject["results"] as? JsonArray
            ?: return emptyList()
        return arr.mapNotNull { elem ->
            val threadElem = (elem as? JsonObject)?.get("thread") ?: elem
            runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadRecord.serializer(), threadElem) }.getOrNull()
        }
    }

    suspend fun cancelStreamSearch(searchId: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_SEARCH_STREAM_CANCEL,
            params = buildJsonObject { put("searchId", searchId) },
        )
    }

    // --- Background Terminals & Guardian Override & Settings ---
    suspend fun backgroundTerminalsList(threadId: String): List<BackgroundTerminalInfo> {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_BACKGROUND_TERMINALS_LIST,
            params = buildJsonObject { put("threadId", threadId) },
        )
        val arr = raw.jsonObject["data"] as? JsonArray
            ?: raw.jsonObject["terminals"] as? JsonArray
            ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(BackgroundTerminalInfo.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun terminateBackgroundTerminal(threadId: String, processId: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_BACKGROUND_TERMINALS_TERMINATE,
            params = buildJsonObject {
                put("threadId", threadId)
                put("processId", processId)
            },
        )
    }

    suspend fun approveGuardianDeniedAction(threadId: String, event: JsonElement): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.THREAD_APPROVE_GUARDIAN_DENIED,
            params = buildJsonObject {
                put("threadId", threadId)
                put("event", event)
            },
        )

    suspend fun updateThreadSettings(threadId: String, settings: JsonObject): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.THREAD_SETTINGS_UPDATE,
            params = buildJsonObject {
                put("threadId", threadId)
                settings.forEach { (k, v) -> put(k, v) }
            },
        )
}

class ProjectsClient(private val rpc: CodexRpcClient) {
    suspend fun list(limit: Int = 100): List<ProjectRecord> {
        val raw = rpc.requestRaw(
            method = CodexMethods.PROJECT_LIST,
            params = buildJsonObject { put("limit", limit) },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(ProjectRecord.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun create(
        name: String,
        roots: List<ProjectRoot>,
        idempotencyKey: String = UUID.randomUUID().toString(),
    ): ProjectRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.PROJECT_CREATE,
            params = buildJsonObject {
                put("name", name)
                put("roots", CodexWireCodec.json.encodeToJsonElement(ListSerializer(ProjectRoot.serializer()), roots))
                put("idempotencyKey", idempotencyKey)
            },
        )
        val projElem = raw.jsonObject["project"] ?: raw
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ProjectRecord.serializer(), projElem) }.getOrNull()
    }

    suspend fun update(
        projectId: String,
        name: String? = null,
        roots: List<ProjectRoot>? = null,
    ): ProjectRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.PROJECT_UPDATE,
            params = buildJsonObject {
                put("projectId", projectId)
                if (name != null) put("name", name)
                if (roots != null) {
                    put("roots", CodexWireCodec.json.encodeToJsonElement(ListSerializer(ProjectRoot.serializer()), roots))
                }
            },
        )
        val projElem = raw.jsonObject["project"] ?: raw
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ProjectRecord.serializer(), projElem) }.getOrNull()
    }

    suspend fun delete(projectId: String) {
        rpc.requestRaw(
            method = CodexMethods.PROJECT_DELETE,
            params = buildJsonObject { put("projectId", projectId) },
        )
    }

    suspend fun listSections(limit: Int = 50): List<ThreadSectionRecord> {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_SECTION_LIST,
            params = buildJsonObject { put("limit", limit) },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadSectionRecord.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun createSection(name: String): ThreadSectionRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_SECTION_CREATE,
            params = buildJsonObject { put("name", name) },
        )
        val sec = raw.jsonObject["section"] ?: raw
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadSectionRecord.serializer(), sec) }.getOrNull()
    }

    suspend fun moveThreadToSection(threadId: String, sectionId: String?) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_SECTION_MOVE,
            params = buildJsonObject {
                put("threadId", threadId)
                if (sectionId != null) put("sectionId", sectionId) else put("sectionId", JsonNull)
            },
        )
    }
}

class RemoteAndSystemClient(private val rpc: CodexRpcClient) {
    suspend fun readDirectory(path: String): List<FsDirectoryEntry> {
        val raw = rpc.requestRaw(
            method = CodexMethods.FS_READ_DIRECTORY,
            params = buildJsonObject { put("path", path) },
        )
        val arr = raw.jsonObject["entries"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(FsDirectoryEntry.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun hooksList(cwds: List<String> = emptyList(), threadId: String? = null): List<HookSummary> {
        val raw = rpc.requestRaw(
            method = CodexMethods.HOOKS_LIST,
            params = buildJsonObject {
                if (threadId != null) {
                    put("threadId", threadId)
                } else if (cwds.isNotEmpty()) {
                    put("cwds", buildJsonArray { cwds.forEach { add(JsonPrimitive(it)) } })
                }
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray
            ?: raw.jsonObject["hooks"] as? JsonArray
            ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(HookSummary.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun pluginSearch(searchTerm: String, limit: Int = 30): List<PluginSummary> {
        val raw = rpc.requestRaw(
            method = CodexMethods.PLUGIN_SEARCH,
            params = buildJsonObject {
                put("searchTerm", searchTerm)
                put("limit", limit)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(PluginSummary.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun pluginInstall(pluginName: String, remoteMarketplaceName: String? = null): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.PLUGIN_INSTALL,
            params = buildJsonObject {
                put("pluginName", pluginName)
                if (remoteMarketplaceName != null) put("remoteMarketplaceName", remoteMarketplaceName)
            },
        )

    suspend fun pluginUninstall(pluginId: String): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.PLUGIN_UNINSTALL,
            params = buildJsonObject { put("pluginId", pluginId) },
        )

    suspend fun remoteControlEnable(): JsonElement =
        rpc.requestRaw(CodexMethods.REMOTE_CONTROL_ENABLE, JsonObject(emptyMap()))

    suspend fun remoteControlDisable(): JsonElement =
        rpc.requestRaw(CodexMethods.REMOTE_CONTROL_DISABLE, JsonObject(emptyMap()))

    suspend fun remoteControlPairingStart(manualCode: Boolean = true): RemotePairingInfo {
        val raw = rpc.requestRaw(
            method = CodexMethods.REMOTE_CONTROL_PAIRING_START,
            params = buildJsonObject { put("manualCode", manualCode) },
        )
        val obj = raw.jsonObject
        return RemotePairingInfo(
            pairingCode = obj["pairingCode"]?.jsonPrimitive?.contentOrNull
                ?: obj["code"]?.jsonPrimitive?.contentOrNull,
            pairingUrl = obj["pairingUrl"]?.jsonPrimitive?.contentOrNull
                ?: obj["url"]?.jsonPrimitive?.contentOrNull,
            expiresAt = obj["expiresAt"]?.jsonPrimitive?.longOrNull,
            status = obj["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    suspend fun remoteControlClientsList(): List<RemoteClientInfo> {
        val raw = rpc.requestRaw(CodexMethods.REMOTE_CONTROL_CLIENT_LIST, JsonObject(emptyMap()))
        val arr = raw.jsonObject["data"] as? JsonArray
            ?: raw.jsonObject["clients"] as? JsonArray
            ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(RemoteClientInfo.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun remoteControlRevokeClient(environmentId: String, clientId: String) {
        rpc.requestRaw(
            method = CodexMethods.REMOTE_CONTROL_CLIENT_REVOKE,
            params = buildJsonObject {
                put("environmentId", environmentId)
                put("clientId", clientId)
            },
        )
    }

    suspend fun detectExternalAgentConfigs(): List<ExternalAgentConfigItem> {
        val raw = rpc.requestRaw(CodexMethods.EXTERNAL_AGENT_CONFIG_DETECT, JsonObject(emptyMap()))
        val arr = raw.jsonObject["items"] as? JsonArray
            ?: raw.jsonObject["data"] as? JsonArray
            ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(ExternalAgentConfigItem.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun readVoiceSettings(): VoiceSettings {
        val raw = rpc.requestRaw(CodexMethods.ACCOUNT_VOICE_SETTINGS_READ, JsonObject(emptyMap()))
        val obj = raw.jsonObject
        return VoiceSettings(
            enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: false,
            voice = obj["voice"]?.jsonPrimitive?.contentOrNull,
            raw = obj,
        )
    }

    suspend fun writeVoiceSettings(enabled: Boolean, voice: String? = null) {
        rpc.requestRaw(
            method = CodexMethods.ACCOUNT_VOICE_SETTINGS_WRITE,
            params = buildJsonObject {
                put("enabled", enabled)
                if (voice != null) put("voice", voice)
            },
        )
    }
}
