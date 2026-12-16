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
 * Extended domain RPC facades verified 1:1 against upstream `openai/codex` `rust-v0.177.4`:
 * - Queue & Steer (`thread/queue/...`)
 * - Composer Ghost Predictions (`thread/prediction/request`)
 * - Long-Running Goals (`thread/goal/...`)
 * - Optimistic-Lock ReadState (`thread/readState/update`)
 * - Paginated Turns (`thread/turns/list`)
 * - Live Streaming Search (`thread/search`, `thread/search/stream`, `thread/search/cancel`, `thread/search/stream/cancel`)
 * - Background Terminals (`thread/backgroundTerminals/...`)
 * - Projects & Thread Sections (`project/...`, `threadSection/...`, `thread/section/move`)
 * - Remote Control Pairing/Status/Clients, Hooks, Plugin Search/Install, External Agent Config, Voice Settings, Feedback, Diagnostics, User Verification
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

    suspend fun queueUpdate(
        threadId: String,
        queuedSubmissionId: String,
        input: List<UserInput>,
    ): QueuedSubmission? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_QUEUE_UPDATE,
            params = buildJsonObject {
                put("threadId", threadId)
                put("queuedSubmissionId", queuedSubmissionId)
                put("input", CodexWireCodec.json.encodeToJsonElement(ListSerializer(UserInput.serializer()), input))
            },
        )
        val elem = raw.jsonObject["queuedSubmission"] ?: return null
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(QueuedSubmission.serializer(), elem) }.getOrNull()
    }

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

    suspend fun queueStart(threadId: String, queuedSubmissionId: String? = null): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.THREAD_QUEUE_START,
            params = buildJsonObject {
                put("threadId", threadId)
                if (queuedSubmissionId != null) put("queuedSubmissionId", queuedSubmissionId)
            },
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
        tokenBudget: Long? = null,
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
                if (tokenBudget != null) put("tokenBudget", tokenBudget)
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

    // --- Paginated Turns (`thread/turns/list`) ---
    suspend fun turnsList(
        threadId: String,
        cursor: String? = null,
        limit: Int? = 20,
        sortDirection: String = "desc",
        itemsView: String = "full",
    ): ThreadTurnsPage {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_TURNS_LIST,
            params = buildJsonObject {
                put("threadId", threadId)
                if (cursor != null) put("cursor", cursor)
                if (limit != null) put("limit", limit)
                put("sortDirection", sortDirection)
                put("itemsView", itemsView)
            },
        ).jsonObject
        val arr = raw["data"] as? JsonArray ?: JsonArray(emptyList())
        val turns = arr.mapNotNull { el ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(TurnRecord.serializer(), el) }.getOrNull()
        }
        return ThreadTurnsPage(
            turns = turns,
            nextCursor = raw["nextCursor"]?.jsonPrimitive?.contentOrNull,
            backwardsCursor = raw["backwardsCursor"]?.jsonPrimitive?.contentOrNull,
        )
    }

    // --- Thread Search (Direct & Streaming; exact upstream `searchTerm` & `requestId`) ---
    suspend fun searchThreads(
        searchTerm: String,
        limit: Int = 30,
        cursor: String? = null,
        archived: Boolean? = null,
    ): List<ThreadRecord> = searchThreadsWithSnippets(
        searchTerm = searchTerm,
        limit = limit,
        cursor = cursor,
        archived = archived,
    ).map { it.thread }

    suspend fun searchThreadsWithSnippets(
        searchTerm: String,
        limit: Int = 30,
        cursor: String? = null,
        archived: Boolean? = null,
        requestId: RequestId? = null,
    ): List<ThreadSearchHit> {
        val raw = rpc.requestRawWithId(
            id = requestId,
            method = CodexMethods.THREAD_SEARCH,
            params = buildJsonObject {
                put("searchTerm", searchTerm)
                put("limit", limit)
                if (cursor != null) put("cursor", cursor)
                if (archived != null) put("archived", archived)
            },
        )
        return decodeThreadSearchHits(raw.jsonObject)
    }

    suspend fun searchThreadsStream(
        searchTerm: String,
        requestId: RequestId,
        limit: Int = 30,
        cursor: String? = null,
        archived: Boolean? = null,
    ): List<ThreadSearchHit> {
        val raw = rpc.requestRawWithId(
            id = requestId,
            method = CodexMethods.THREAD_SEARCH_STREAM,
            params = buildJsonObject {
                put("searchTerm", searchTerm)
                put("limit", limit)
                if (cursor != null) put("cursor", cursor)
                if (archived != null) put("archived", archived)
            },
        )
        return decodeThreadSearchHits(raw.jsonObject)
    }

    suspend fun cancelSearch(requestId: RequestId) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_SEARCH_CANCEL,
            params = buildJsonObject {
                put("requestId", CodexWireCodec.json.encodeToJsonElement(RequestId.serializer(), requestId))
            },
        )
    }

    suspend fun cancelStreamSearch(requestId: RequestId) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_SEARCH_STREAM_CANCEL,
            params = buildJsonObject {
                put("requestId", CodexWireCodec.json.encodeToJsonElement(RequestId.serializer(), requestId))
            },
        )
    }

    private fun decodeThreadSearchHits(obj: JsonObject): List<ThreadSearchHit> {
        val arr = obj["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val threadElem = o["thread"] ?: o
            val thread = runCatching {
                CodexWireCodec.json.decodeFromJsonElement(ThreadRecord.serializer(), threadElem)
            }.getOrNull() ?: return@mapNotNull null
            ThreadSearchHit(
                thread = thread,
                snippet = o["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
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
    suspend fun list(limit: Int = 100, sortKey: String? = null): List<ProjectRecord> {
        val raw = rpc.requestRaw(
            method = CodexMethods.PROJECT_LIST,
            params = buildJsonObject {
                put("limit", limit)
                if (sortKey != null) put("sortKey", sortKey)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(ProjectRecord.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun read(projectId: String): ProjectRecord? {
        val raw = rpc.requestRaw(CodexMethods.PROJECT_READ, buildJsonObject { put("projectId", projectId) })
        val elem = raw.jsonObject["project"] ?: raw
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ProjectRecord.serializer(), elem) }.getOrNull()
    }

    suspend fun create(
        name: String,
        roots: List<ProjectRoot>,
        metadata: Map<String, String>? = null,
        idempotencyKey: String = UUID.randomUUID().toString(),
    ): ProjectRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.PROJECT_CREATE,
            params = buildJsonObject {
                put("name", name)
                put("roots", CodexWireCodec.json.encodeToJsonElement(ListSerializer(ProjectRoot.serializer()), roots))
                if (metadata != null) {
                    put("metadata", buildJsonObject { metadata.forEach { (k, v) -> put(k, v) } })
                }
                put("idempotencyKey", idempotencyKey)
            },
        )
        val projElem = raw.jsonObject["project"] ?: raw
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ProjectRecord.serializer(), projElem) }.getOrNull()
    }

    suspend fun importProject(
        name: String,
        roots: List<ProjectRoot>,
        threads: List<String>? = null,
        idempotencyKey: String = UUID.randomUUID().toString(),
    ): ProjectRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.PROJECT_IMPORT,
            params = buildJsonObject {
                put("name", name)
                put("roots", CodexWireCodec.json.encodeToJsonElement(ListSerializer(ProjectRoot.serializer()), roots))
                if (threads != null) put("threads", buildJsonArray { threads.forEach { add(JsonPrimitive(it)) } })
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
        metadata: Map<String, String>? = null,
    ): ProjectRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.PROJECT_UPDATE,
            params = buildJsonObject {
                put("projectId", projectId)
                if (name != null) put("name", name)
                if (roots != null) {
                    put("roots", CodexWireCodec.json.encodeToJsonElement(ListSerializer(ProjectRoot.serializer()), roots))
                }
                if (metadata != null) {
                    put("metadata", buildJsonObject { metadata.forEach { (k, v) -> put(k, v) } })
                }
            },
        )
        val projElem = raw.jsonObject["project"] ?: raw
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ProjectRecord.serializer(), projElem) }.getOrNull()
    }

    suspend fun move(projectId: String, beforeProjectId: String? = null) {
        rpc.requestRaw(
            method = CodexMethods.PROJECT_MOVE,
            params = buildJsonObject {
                put("projectId", projectId)
                if (beforeProjectId != null) put("beforeProjectId", beforeProjectId) else put("beforeProjectId", JsonNull)
            },
        )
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

    suspend fun createSection(name: String, appearance: ThreadSectionAppearance? = null): ThreadSectionRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_SECTION_CREATE,
            params = buildJsonObject {
                put("name", name)
                if (appearance != null) {
                    put("appearance", CodexWireCodec.json.encodeToJsonElement(ThreadSectionAppearance.serializer(), appearance))
                }
            },
        )
        val sec = raw.jsonObject["section"] ?: raw
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadSectionRecord.serializer(), sec) }.getOrNull()
    }

    suspend fun updateSection(
        sectionId: String,
        name: String,
        appearance: ThreadSectionAppearance? = null,
    ): ThreadSectionRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_SECTION_UPDATE,
            params = buildJsonObject {
                put("sectionId", sectionId)
                put("name", name)
                if (appearance != null) {
                    put("appearance", CodexWireCodec.json.encodeToJsonElement(ThreadSectionAppearance.serializer(), appearance))
                }
            },
        )
        val sec = raw.jsonObject["section"] ?: raw
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadSectionRecord.serializer(), sec) }.getOrNull()
    }

    suspend fun deleteSection(sectionId: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_SECTION_DELETE,
            params = buildJsonObject { put("sectionId", sectionId) },
        )
    }

    suspend fun moveThreadToSection(
        threadId: String,
        sectionId: String?,
        beforeThreadId: String? = null,
    ) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_SECTION_MOVE,
            params = buildJsonObject {
                put("threadId", threadId)
                if (sectionId != null) put("sectionId", sectionId) else put("sectionId", JsonNull)
                if (beforeThreadId != null) put("beforeThreadId", beforeThreadId)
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

    /**
     * Parses upstream `HooksListResponse`:
     * `{ data: [{ cwd, hooks: [{ key, eventName, handlerType, command?, server?, tool?, matcher, sourcePath, source, enabled, isManaged, trustStatus }] }] }`.
     */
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
        val dataArr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        val result = mutableListOf<HookSummary>()
        for (entryElem in dataArr) {
            val entryObj = entryElem as? JsonObject ?: continue
            val entryCwd = entryObj["cwd"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val nestedHooks = entryObj["hooks"] as? JsonArray
            if (nestedHooks != null) {
                for (hElem in nestedHooks) {
                    val hObj = hElem as? JsonObject ?: continue
                    val handlerType = hObj["handlerType"]?.jsonPrimitive?.contentOrNull ?: "command"
                    val cmd = hObj["command"]?.jsonPrimitive?.contentOrNull
                        ?: listOfNotNull(
                            hObj["server"]?.jsonPrimitive?.contentOrNull,
                            hObj["tool"]?.jsonPrimitive?.contentOrNull,
                        ).joinToString("/")
                    val key = hObj["key"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    result.add(
                        HookSummary(
                            key = key,
                            name = key.ifBlank { hObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty() },
                            event = hObj["eventName"]?.jsonPrimitive?.contentOrNull
                                ?: hObj["event"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            handlerType = handlerType,
                            command = cmd,
                            matcher = hObj["matcher"]?.jsonPrimitive?.contentOrNull,
                            source = hObj["source"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            sourcePath = hObj["sourcePath"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            cwd = entryCwd,
                            enabled = hObj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                            isManaged = hObj["isManaged"]?.jsonPrimitive?.booleanOrNull ?: false,
                            trustStatus = hObj["trustStatus"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        ),
                    )
                }
            } else {
                // Legacy flat fallback
                runCatching { CodexWireCodec.json.decodeFromJsonElement(HookSummary.serializer(), entryObj) }
                    .onSuccess { result.add(it) }
            }
        }
        return result
    }

    /**
     * Parses upstream `PluginSearchResponse`:
     * `{ data: [{ plugin: PluginSummary, marketplaceName, marketplacePath }] }`.
     */
    suspend fun pluginSearch(searchTerm: String, limit: Int = 30, scope: String? = null): List<PluginSummary> {
        val raw = rpc.requestRaw(
            method = CodexMethods.PLUGIN_SEARCH,
            params = buildJsonObject {
                put("searchTerm", searchTerm)
                put("limit", limit)
                if (scope != null) put("scope", scope)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val nested = o["plugin"] as? JsonObject
            if (nested != null) {
                parsePluginSummary(
                    obj = nested,
                    marketplaceName = o["marketplaceName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    marketplacePath = o["marketplacePath"]?.jsonPrimitive?.contentOrNull,
                )
            } else {
                parsePluginSummary(o, "", null)
            }
        }
    }

    suspend fun pluginInstall(
        pluginName: String,
        marketplacePath: String? = null,
        remoteMarketplaceName: String? = null,
    ): JsonElement = rpc.requestRaw(
        method = CodexMethods.PLUGIN_INSTALL,
        params = buildJsonObject {
            put("pluginName", pluginName)
            if (marketplacePath != null) put("marketplacePath", marketplacePath)
            if (remoteMarketplaceName != null) put("remoteMarketplaceName", remoteMarketplaceName)
        },
    )

    suspend fun pluginUninstall(pluginId: String): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.PLUGIN_UNINSTALL,
            params = buildJsonObject { put("pluginId", pluginId) },
        )

    suspend fun remoteControlEnable(ephemeral: Boolean = false): RemoteControlStatus {
        val raw = rpc.requestRaw(
            method = CodexMethods.REMOTE_CONTROL_ENABLE,
            params = if (ephemeral) buildJsonObject { put("ephemeral", true) } else JsonObject(emptyMap()),
        )
        return CodexWireCodec.json.decodeFromJsonElement(RemoteControlStatus.serializer(), raw)
    }

    suspend fun remoteControlDisable(ephemeral: Boolean = false): RemoteControlStatus {
        val raw = rpc.requestRaw(
            method = CodexMethods.REMOTE_CONTROL_DISABLE,
            params = if (ephemeral) buildJsonObject { put("ephemeral", true) } else JsonObject(emptyMap()),
        )
        return CodexWireCodec.json.decodeFromJsonElement(RemoteControlStatus.serializer(), raw)
    }

    suspend fun remoteControlPairingStart(manualCode: Boolean = true): RemotePairingInfo {
        val raw = rpc.requestRaw(
            method = CodexMethods.REMOTE_CONTROL_PAIRING_START,
            params = buildJsonObject { put("manualCode", manualCode) },
        )
        val obj = raw.jsonObject
        return RemotePairingInfo(
            pairingCode = obj["pairingCode"]?.jsonPrimitive?.contentOrNull,
            manualPairingCode = obj["manualPairingCode"]?.jsonPrimitive?.contentOrNull,
            environmentId = obj["environmentId"]?.jsonPrimitive?.contentOrNull,
            pairingUrl = obj["pairingUrl"]?.jsonPrimitive?.contentOrNull,
            expiresAt = obj["expiresAt"]?.jsonPrimitive?.longOrNull,
            status = obj["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    suspend fun remoteControlPairingStatus(
        pairingCode: String? = null,
        manualPairingCode: String? = null,
    ): Boolean {
        val raw = rpc.requestRaw(
            method = CodexMethods.REMOTE_CONTROL_PAIRING_STATUS,
            params = buildJsonObject {
                if (pairingCode != null) put("pairingCode", pairingCode)
                if (manualPairingCode != null) put("manualPairingCode", manualPairingCode)
            },
        )
        return raw.jsonObject["claimed"]?.jsonPrimitive?.booleanOrNull ?: false
    }

    /**
     * Upstream `RemoteControlClientsListParams` requires `environmentId`.
     * When omitted, automatically resolves it from `remoteControl/status/read`.
     */
    suspend fun remoteControlClientsList(environmentId: String? = null, limit: Int? = 50): List<RemoteClientInfo> {
        val envId = environmentId?.takeIf { it.isNotBlank() } ?: run {
            val statusRaw = runCatching {
                rpc.requestRaw(CodexMethods.REMOTE_CONTROL_STATUS_READ, params = null)
            }.getOrNull()
            statusRaw?.jsonObject?.get("environmentId")?.jsonPrimitive?.contentOrNull
        } ?: return emptyList()
        val raw = rpc.requestRaw(
            method = CodexMethods.REMOTE_CONTROL_CLIENT_LIST,
            params = buildJsonObject {
                put("environmentId", envId)
                if (limit != null) put("limit", limit)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching {
                CodexWireCodec.json.decodeFromJsonElement(RemoteClientInfo.serializer(), elem)
                    .copy(environmentId = envId)
            }.getOrNull()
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

    suspend fun detectExternalAgentConfigs(
        includeHome: Boolean = true,
        cwds: List<String>? = null,
        migrationSource: String? = null,
    ): List<ExternalAgentConfigItem> {
        val raw = rpc.requestRaw(
            method = CodexMethods.EXTERNAL_AGENT_CONFIG_DETECT,
            params = buildJsonObject {
                put("includeHome", includeHome)
                if (!cwds.isNullOrEmpty()) {
                    put("cwds", buildJsonArray { cwds.forEach { add(JsonPrimitive(it)) } })
                }
                if (migrationSource != null) put("migrationSource", migrationSource)
            },
        )
        val arr = raw.jsonObject["items"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            runCatching {
                CodexWireCodec.json.decodeFromJsonElement(ExternalAgentConfigItem.serializer(), o)
                    .copy(rawJson = o)
            }.getOrNull()
        }
    }

    suspend fun importExternalAgentConfigs(
        items: List<ExternalAgentConfigItem>,
        source: String = "codex-android",
        migrationSource: String? = null,
    ): String {
        val raw = rpc.requestRaw(
            method = CodexMethods.EXTERNAL_AGENT_CONFIG_IMPORT,
            params = buildJsonObject {
                put(
                    "migrationItems",
                    buildJsonArray {
                        items.forEach { item ->
                            if (item.rawJson.isNotEmpty()) {
                                add(item.rawJson)
                            } else {
                                add(
                                    buildJsonObject {
                                        put("itemType", item.itemType)
                                        put("description", item.description)
                                        if (item.cwd != null) put("cwd", item.cwd)
                                        if (item.details != null) put("details", item.details)
                                    },
                                )
                            }
                        }
                    },
                )
                put("source", source)
                if (migrationSource != null) put("migrationSource", migrationSource)
            },
        )
        return raw.jsonObject["importId"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    suspend fun readExternalAgentImportHistories(): List<ExternalAgentImportHistory> {
        val raw = rpc.requestRaw(CodexMethods.EXTERNAL_AGENT_CONFIG_READ_HISTORIES, params = null)
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            ExternalAgentImportHistory(
                importId = o["importId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                providerId = o["providerId"]?.jsonPrimitive?.contentOrNull,
                completedAtMs = o["completedAtMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                successCount = (o["successes"] as? JsonArray)?.size ?: 0,
                failureCount = (o["failures"] as? JsonArray)?.size ?: 0,
            )
        }
    }

    suspend fun recordExternalAgentImportHistory(importId: String, providerId: String? = null) {
        rpc.requestRaw(
            method = CodexMethods.EXTERNAL_AGENT_CONFIG_RECORD_HISTORY,
            params = buildJsonObject {
                put("importId", importId)
                if (!providerId.isNullOrBlank()) put("providerId", providerId)
            },
        )
    }

    /**
     * Exact upstream `AccountVoiceSettingsReadResponse`: `{ selected, voices: [{ voice, name, description, accent, previewUrl }] }`.
     */
    suspend fun readVoiceSettings(spokenLanguage: String? = null): VoiceSettings {
        val raw = rpc.requestRaw(
            method = CodexMethods.ACCOUNT_VOICE_SETTINGS_READ,
            params = if (spokenLanguage != null) buildJsonObject { put("spokenLanguage", spokenLanguage) } else JsonObject(emptyMap()),
        )
        val obj = raw.jsonObject
        val selected = obj["selected"]?.jsonPrimitive?.contentOrNull
            ?: obj["voice"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val voices = (obj["voices"] as? JsonArray)?.mapNotNull { el ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(AccountVoiceOption.serializer(), el) }.getOrNull()
        }.orEmpty()
        return VoiceSettings(
            selected = selected,
            voices = voices,
            enabled = selected.isNotBlank() || (obj["enabled"]?.jsonPrimitive?.booleanOrNull == true),
            voice = selected.ifBlank { null },
            raw = obj,
        )
    }

    /**
     * Exact upstream `AccountVoiceSettingsWriteParams`: `{ "voice": "<voiceId>" }`.
     */
    suspend fun writeVoiceSettings(voice: String) {
        rpc.requestRaw(
            method = CodexMethods.ACCOUNT_VOICE_SETTINGS_WRITE,
            params = buildJsonObject { put("voice", voice) },
        )
    }

    suspend fun diagnosticsTyped(): ServerDiagnosticsInfo {
        val raw = rpc.requestRaw(CodexMethods.SERVER_DIAGNOSTICS, JsonObject(emptyMap())).jsonObject
        val proc = raw["process"] as? JsonObject
        val gauges = (raw["gauges"] as? JsonArray)?.mapNotNull { el ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(ServerDiagnosticsGauge.serializer(), el) }.getOrNull()
        }.orEmpty()
        return ServerDiagnosticsInfo(
            pid = proc?.get("id")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
            residentMemoryBytes = proc?.get("residentMemoryBytes")?.jsonPrimitive?.longOrNull,
            physicalFootprintBytes = proc?.get("physicalFootprintBytes")?.jsonPrimitive?.longOrNull,
            gauges = gauges,
        )
    }

    suspend fun feedbackUpload(
        classification: String,
        reason: String? = null,
        threadId: String? = null,
        includeLogs: Boolean = false,
        tags: Map<String, String>? = null,
    ): FeedbackUploadResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.FEEDBACK_UPLOAD,
            params = buildJsonObject {
                put("classification", classification)
                if (reason != null) put("reason", reason)
                if (threadId != null) put("threadId", threadId)
                put("includeLogs", includeLogs)
                if (!tags.isNullOrEmpty()) {
                    put("tags", buildJsonObject { tags.forEach { (k, v) -> put(k, v) } })
                }
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(FeedbackUploadResponse.serializer(), raw)
    }

    suspend fun feedbackSave(
        classification: String,
        savePath: String,
        reason: String? = null,
        threadId: String? = null,
        includeLogs: Boolean = false,
    ): FeedbackSaveResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.FEEDBACK_SAVE,
            params = buildJsonObject {
                put("classification", classification)
                put("savePath", savePath)
                if (reason != null) put("reason", reason)
                if (threadId != null) put("threadId", threadId)
                put("includeLogs", includeLogs)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(FeedbackSaveResponse.serializer(), raw)
    }

    suspend fun userVerificationStatus(): JsonObject =
        rpc.requestRaw(CodexMethods.USER_VERIFICATION_STATUS, JsonObject(emptyMap())).jsonObject

    suspend fun userVerificationEnroll(): JsonObject =
        rpc.requestRaw(CodexMethods.USER_VERIFICATION_ENROLL, JsonObject(emptyMap())).jsonObject

    suspend fun userVerificationDelete() {
        rpc.requestRaw(CodexMethods.USER_VERIFICATION_DELETE, JsonObject(emptyMap()))
    }

    suspend fun userVerificationVerify(
        challenge: String,
        title: String,
        description: String,
        requestId: RequestId? = null,
    ): JsonObject = rpc.requestRawWithId(
        id = requestId,
        method = CodexMethods.USER_VERIFICATION_VERIFY,
        params = buildJsonObject {
            put("challenge", challenge)
            put("title", title)
            put("description", description)
        },
    ).jsonObject

    suspend fun userVerificationCancel(requestId: RequestId) {
        rpc.requestRaw(
            method = CodexMethods.USER_VERIFICATION_CANCEL,
            params = buildJsonObject {
                put("requestId", CodexWireCodec.json.encodeToJsonElement(RequestId.serializer(), requestId))
            },
        )
    }
}
