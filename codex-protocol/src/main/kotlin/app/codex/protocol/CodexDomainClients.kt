package app.codex.protocol

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Root typed Codex App Server client organized into clean domain facades.
 * Zero Android dependencies — runs identically on desktop JVM tests and Android.
 */
class CodexClient(
    val rpc: CodexRpcClient,
) {
    val account = AccountClient(rpc)
    val models = ModelsClient(rpc)
    val config = ConfigClient(rpc)
    val threads = ThreadsClient(rpc)
    val turns = TurnsClient(rpc)
    val workflow = ThreadWorkflowClient(rpc)
    val projects = ProjectsClient(rpc)
    val ecosystem = EcosystemClient(rpc)
    val workspace = WorkspaceClient(rpc)
    val remote = RemoteAndSystemClient(rpc)

    suspend fun initialize(
        clientInfo: ClientInfo = ClientInfo(),
        capabilities: InitializeCapabilities = InitializeCapabilities(),
    ): InitializeResponse = rpc.initialize(InitializeParams(clientInfo, capabilities))

    suspend fun respondCommandApproval(
        id: RequestId,
        decision: CommandExecutionApprovalDecision,
    ) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            CommandExecutionApprovalResponse.serializer(),
            CommandExecutionApprovalResponse(decision),
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondFileChangeApproval(
        id: RequestId,
        decision: FileChangeApprovalDecision,
    ) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            FileChangeApprovalResponse.serializer(),
            FileChangeApprovalResponse(decision),
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondToolUserInput(
        id: RequestId,
        answers: Map<String, List<String>>,
    ) {
        val wrapped = ToolUserInputResponse(
            answers = answers.mapValues { (_, vals) -> ToolUserInputAnswer(vals) },
        )
        val payload = CodexWireCodec.json.encodeToJsonElement(
            ToolUserInputResponse.serializer(),
            wrapped,
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondMcpElicitation(
        id: RequestId,
        action: McpElicitationAction,
        content: JsonElement? = null,
    ) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            McpElicitationResponse.serializer(),
            McpElicitationResponse(action = action, content = content),
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondPermissionsApproval(
        id: RequestId,
        permissions: JsonObject,
        scope: PermissionGrantScope = PermissionGrantScope.Turn,
    ) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            PermissionsApprovalResponse.serializer(),
            PermissionsApprovalResponse(permissions = permissions, scope = scope),
        )
        rpc.respondToServer(id, payload)
    }
}

class AccountClient(private val rpc: CodexRpcClient) {
    suspend fun read(refreshToken: Boolean = false): GetAccountResponse =
        rpc.request(
            method = CodexMethods.ACCOUNT_READ,
            params = GetAccountParams(refreshToken = refreshToken),
            paramsSerializer = GetAccountParams.serializer(),
            resultDeserializer = GetAccountResponse.serializer(),
        )

    suspend fun loginStart(params: LoginAccountParams): LoginAccountResponse =
        rpc.request(
            method = CodexMethods.ACCOUNT_LOGIN_START,
            params = params,
            paramsSerializer = LoginAccountParams.serializer(),
            resultDeserializer = LoginAccountResponse.serializer(),
        )

    suspend fun loginCancel(loginId: String) {
        rpc.requestRaw(
            method = CodexMethods.ACCOUNT_LOGIN_CANCEL,
            params = CodexWireCodec.json.encodeToJsonElement(
                CancelLoginAccountParams.serializer(),
                CancelLoginAccountParams(loginId),
            ),
        )
    }

    suspend fun logout() {
        rpc.requestRaw(CodexMethods.ACCOUNT_LOGOUT, JsonObject(emptyMap()))
    }

    suspend fun rateLimitsRead(): GetAccountRateLimitsResponse {
        val raw = rpc.requestRaw(CodexMethods.ACCOUNT_RATE_LIMITS_READ, JsonObject(emptyMap()))
        return CodexWireCodec.json.decodeFromJsonElement(GetAccountRateLimitsResponse.serializer(), raw)
    }

    suspend fun usageRead(): JsonElement =
        rpc.requestRaw(CodexMethods.ACCOUNT_USAGE_READ, JsonObject(emptyMap()))
}

class ModelsClient(private val rpc: CodexRpcClient) {
    suspend fun list(includeHidden: Boolean = false, cursor: String? = null, limit: Int? = null): ModelListResponse =
        rpc.request(
            method = CodexMethods.MODEL_LIST,
            params = ModelListParams(cursor = cursor, limit = limit, includeHidden = includeHidden),
            paramsSerializer = ModelListParams.serializer(),
            resultDeserializer = ModelListResponse.serializer(),
        )

    suspend fun providersList(): ModelProviderListResponse {
        val raw = rpc.requestRaw(CodexMethods.MODEL_PROVIDER_LIST, JsonObject(emptyMap()))
        return CodexWireCodec.json.decodeFromJsonElement(ModelProviderListResponse.serializer(), raw)
    }

    suspend fun setDefaultProvider(providerId: String): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.MODEL_PROVIDER_DEFAULT_SET,
            params = buildJsonObject { put("providerId", providerId) },
        )

    suspend fun writeProviderConfig(params: JsonObject): JsonElement =
        rpc.requestRaw(CodexMethods.MODEL_PROVIDER_CONFIG_WRITE, params)

    suspend fun collaborationModesList(): JsonElement =
        rpc.requestRaw(CodexMethods.COLLABORATION_MODE_LIST, JsonObject(emptyMap()))

    suspend fun experimentalFeaturesList(): ExperimentalFeatureListResponse {
        val raw = rpc.requestRaw(CodexMethods.EXPERIMENTAL_FEATURE_LIST, JsonObject(emptyMap()))
        return CodexWireCodec.json.decodeFromJsonElement(ExperimentalFeatureListResponse.serializer(), raw)
    }

    suspend fun setExperimentalFeature(name: String, enabled: Boolean): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.EXPERIMENTAL_FEATURE_ENABLEMENT_SET,
            params = buildJsonObject {
                put("feature", name)
                put("enabled", enabled)
            },
        )
}

class ConfigClient(private val rpc: CodexRpcClient) {
    suspend fun read(includeLayers: Boolean = false, cwd: String? = null): ConfigReadResponse =
        rpc.request(
            method = CodexMethods.CONFIG_READ,
            params = ConfigReadParams(includeLayers = includeLayers, cwd = cwd),
            paramsSerializer = ConfigReadParams.serializer(),
            resultDeserializer = ConfigReadResponse.serializer(),
        )

    suspend fun writeValue(
        keyPath: String,
        value: JsonElement,
        mergeStrategy: MergeStrategy = MergeStrategy.Replace,
        filePath: String? = null,
    ): ConfigWriteResponse =
        rpc.request(
            method = CodexMethods.CONFIG_VALUE_WRITE,
            params = ConfigValueWriteParams(
                keyPath = keyPath,
                value = value,
                mergeStrategy = mergeStrategy,
                filePath = filePath,
            ),
            paramsSerializer = ConfigValueWriteParams.serializer(),
            resultDeserializer = ConfigWriteResponse.serializer(),
        )

    suspend fun batchWrite(
        edits: List<ConfigEdit>,
        reloadUserConfig: Boolean = true,
        filePath: String? = null,
    ): ConfigWriteResponse =
        rpc.request(
            method = CodexMethods.CONFIG_BATCH_WRITE,
            params = ConfigBatchWriteParams(
                edits = edits,
                filePath = filePath,
                reloadUserConfig = reloadUserConfig,
            ),
            paramsSerializer = ConfigBatchWriteParams.serializer(),
            resultDeserializer = ConfigWriteResponse.serializer(),
        )

    suspend fun requirementsRead(): JsonElement =
        rpc.requestRaw(CodexMethods.CONFIG_REQUIREMENTS_READ, JsonObject(emptyMap()))
}

class ThreadsClient(private val rpc: CodexRpcClient) {
    suspend fun start(params: ThreadStartParams = ThreadStartParams()): ThreadStartResponse =
        rpc.request(
            method = CodexMethods.THREAD_START,
            params = params,
            paramsSerializer = ThreadStartParams.serializer(),
            resultDeserializer = ThreadStartResponse.serializer(),
        )

    suspend fun resume(params: ThreadResumeParams): ThreadResumeResponse =
        rpc.request(
            method = CodexMethods.THREAD_RESUME,
            params = params,
            paramsSerializer = ThreadResumeParams.serializer(),
            resultDeserializer = ThreadResumeResponse.serializer(),
        )

    suspend fun fork(threadId: String): ThreadStartResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_FORK,
            params = buildJsonObject { put("threadId", threadId) },
        )
        return CodexWireCodec.json.decodeFromJsonElement(ThreadStartResponse.serializer(), raw)
    }

    suspend fun list(params: ThreadListParams = ThreadListParams()): ThreadListResponse =
        rpc.request(
            method = CodexMethods.THREAD_LIST,
            params = params,
            paramsSerializer = ThreadListParams.serializer(),
            resultDeserializer = ThreadListResponse.serializer(),
        )

    suspend fun read(threadId: String, includeTurns: Boolean = true): ThreadReadResponse =
        rpc.request(
            method = CodexMethods.THREAD_READ,
            params = ThreadReadParams(threadId = threadId, includeTurns = includeTurns),
            paramsSerializer = ThreadReadParams.serializer(),
            resultDeserializer = ThreadReadResponse.serializer(),
        )

    suspend fun rename(threadId: String, name: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_NAME_SET,
            params = buildJsonObject {
                put("threadId", threadId)
                put("name", name)
            },
        )
    }

    suspend fun archive(threadId: String) {
        rpc.requestRaw(CodexMethods.THREAD_ARCHIVE, buildJsonObject { put("threadId", threadId) })
    }

    suspend fun unarchive(threadId: String) {
        rpc.requestRaw(CodexMethods.THREAD_UNARCHIVE, buildJsonObject { put("threadId", threadId) })
    }

    suspend fun delete(threadId: String) {
        rpc.requestRaw(CodexMethods.THREAD_DELETE, buildJsonObject { put("threadId", threadId) })
    }

    suspend fun compactStart(threadId: String) {
        rpc.requestRaw(CodexMethods.THREAD_COMPACT_START, buildJsonObject { put("threadId", threadId) })
    }

    suspend fun revert(threadId: String, beforeTurnId: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_REVERT,
            params = CodexWireCodec.json.encodeToJsonElement(
                ThreadRevertParams.serializer(),
                ThreadRevertParams(threadId = threadId, beforeTurnId = beforeTurnId),
            ),
        )
    }

    suspend fun cleanBackgroundTerminals(threadId: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_CLEAN_BACKGROUND_TERMINALS,
            params = buildJsonObject { put("threadId", threadId) },
        )
    }

    suspend fun shellCommand(threadId: String, command: String): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.THREAD_SHELL_COMMAND,
            params = buildJsonObject {
                put("threadId", threadId)
                put("command", command)
            },
        )

    suspend fun memoryStatus(): JsonElement =
        rpc.requestRaw(CodexMethods.MEMORY_STATUS, JsonObject(emptyMap()))

    suspend fun memoryReset(): JsonElement =
        rpc.requestRaw(CodexMethods.MEMORY_RESET, JsonObject(emptyMap()))
}

class TurnsClient(private val rpc: CodexRpcClient) {
    suspend fun start(params: TurnStartParams): TurnStartResponse =
        rpc.request(
            method = CodexMethods.TURN_START,
            params = params,
            paramsSerializer = TurnStartParams.serializer(),
            resultDeserializer = TurnStartResponse.serializer(),
        )

    suspend fun steer(params: TurnSteerParams): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.TURN_STEER,
            params = CodexWireCodec.json.encodeToJsonElement(TurnSteerParams.serializer(), params),
        )

    suspend fun interrupt(threadId: String, turnId: String) {
        rpc.requestRaw(
            method = CodexMethods.TURN_INTERRUPT,
            params = CodexWireCodec.json.encodeToJsonElement(
                TurnInterruptParams.serializer(),
                TurnInterruptParams(threadId = threadId, turnId = turnId),
            ),
        )
    }

    suspend fun reviewStart(params: ReviewStartParams): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.REVIEW_START,
            params = CodexWireCodec.json.encodeToJsonElement(ReviewStartParams.serializer(), params),
        )
}

class EcosystemClient(private val rpc: CodexRpcClient) {
    suspend fun skillsList(cwds: List<String> = emptyList(), forceReload: Boolean = false): List<SkillMetadata> {
        val raw = rpc.requestRaw(
            method = CodexMethods.SKILLS_LIST,
            params = buildJsonObject {
                if (cwds.isNotEmpty()) {
                    put("cwds", buildJsonArray { cwds.forEach { add(JsonPrimitive(it)) } })
                }
                if (forceReload) put("forceReload", true)
            },
        )
        val result = mutableListOf<SkillMetadata>()
        val entries = raw.jsonObject["data"] as? JsonArray ?: return result
        for (entry in entries) {
            val skills = entry.jsonObject["skills"] as? JsonArray ?: continue
            for (s in skills) {
                runCatching { CodexWireCodec.json.decodeFromJsonElement(SkillMetadata.serializer(), s) }
                    .onSuccess { result.add(it) }
            }
        }
        return result
    }

    suspend fun setSkillEnabled(path: String, enabled: Boolean) {
        rpc.requestRaw(
            method = CodexMethods.SKILLS_CONFIG_WRITE,
            params = buildJsonObject {
                put("path", path)
                put("enabled", enabled)
            },
        )
    }

    suspend fun pluginsList(): List<PluginSummary> {
        val raw = rpc.requestRaw(CodexMethods.PLUGIN_LIST, JsonObject(emptyMap()))
        val arr = raw.jsonObject["data"] as? JsonArray
            ?: raw.jsonObject["marketplaces"] as? JsonArray
            ?: return emptyList()
        return arr.mapNotNull { elem ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(PluginSummary.serializer(), elem) }.getOrNull()
        }
    }

    suspend fun mcpStatusList(): List<McpServerStatus> {
        val raw = rpc.requestRaw(CodexMethods.MCP_SERVER_STATUS_LIST, JsonObject(emptyMap()))
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return CodexWireCodec.json.decodeFromJsonElement(ListSerializer(McpServerStatus.serializer()), arr)
    }

    suspend fun mcpReload() {
        rpc.requestRaw(CodexMethods.MCP_SERVER_RELOAD, JsonObject(emptyMap()))
    }

    suspend fun mcpOAuthLogin(serverName: String): String? {
        val raw = rpc.requestRaw(
            method = CodexMethods.MCP_SERVER_OAUTH_LOGIN,
            params = buildJsonObject { put("name", serverName) },
        )
        return raw.jsonObject["authorizationUrl"]?.jsonPrimitive?.contentOrNull
    }

    suspend fun appsList(): List<AppInfo> {
        val raw = rpc.requestRaw(CodexMethods.APPS_LIST, JsonObject(emptyMap()))
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return CodexWireCodec.json.decodeFromJsonElement(ListSerializer(AppInfo.serializer()), arr)
    }

    suspend fun remoteControlStatus(): RemoteControlStatus {
        val raw = rpc.requestRaw(CodexMethods.REMOTE_CONTROL_STATUS_READ, JsonObject(emptyMap()))
        return CodexWireCodec.json.decodeFromJsonElement(RemoteControlStatus.serializer(), raw)
    }

    suspend fun diagnostics(): JsonElement =
        rpc.requestRaw(CodexMethods.SERVER_DIAGNOSTICS, JsonObject(emptyMap()))
}

class WorkspaceClient(private val rpc: CodexRpcClient) {
    suspend fun fuzzyFileSearch(query: String, roots: List<String>): List<FuzzyFileSearchResult> {
        val raw = rpc.requestRaw(
            method = CodexMethods.FUZZY_FILE_SEARCH,
            params = buildJsonObject {
                put("query", query)
                put("roots", buildJsonArray { roots.forEach { add(JsonPrimitive(it)) } })
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(FuzzyFileSearchResponse.serializer(), raw).files
    }

    suspend fun readFile(path: String): String {
        val raw = rpc.requestRaw(CodexMethods.FS_READ_FILE, buildJsonObject { put("path", path) })
        return raw.jsonObject["dataBase64"]?.jsonPrimitive?.contentOrNull
            ?: raw.jsonObject["content"]?.jsonPrimitive?.contentOrNull
            ?: ""
    }

    suspend fun writeFile(path: String, dataBase64: String) {
        rpc.requestRaw(
            method = CodexMethods.FS_WRITE_FILE,
            params = buildJsonObject {
                put("path", path)
                put("dataBase64", dataBase64)
            },
        )
    }

    suspend fun commandExec(command: List<String>, cwd: String? = null, timeoutMs: Long? = null): CommandExecResult {
        val raw = rpc.requestRaw(
            method = CodexMethods.COMMAND_EXEC,
            params = buildJsonObject {
                put("command", buildJsonArray { command.forEach { add(JsonPrimitive(it)) } })
                if (cwd != null) put("cwd", cwd)
                if (timeoutMs != null) put("timeoutMs", timeoutMs)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(CommandExecResult.serializer(), raw)
    }
}
