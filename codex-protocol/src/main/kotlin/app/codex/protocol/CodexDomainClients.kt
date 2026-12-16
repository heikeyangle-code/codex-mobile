package app.codex.protocol

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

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
    val realtime = RealtimeClient(rpc)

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
        meta: JsonElement? = null,
    ) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            McpElicitationResponse.serializer(),
            McpElicitationResponse(action = action, content = content, meta = meta),
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondPermissionsApproval(
        id: RequestId,
        permissions: JsonObject,
        scope: PermissionGrantScope = PermissionGrantScope.Turn,
        strictAutoReview: Boolean? = null,
    ) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            PermissionsApprovalResponse.serializer(),
            PermissionsApprovalResponse(
                permissions = permissions,
                scope = scope,
                strictAutoReview = strictAutoReview,
            ),
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondDynamicToolCall(
        id: RequestId,
        contentItems: List<DynamicToolCallOutputItem>,
        success: Boolean,
    ) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            DynamicToolCallResponse.serializer(),
            DynamicToolCallResponse(contentItems = contentItems, success = success),
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondDynamicToolCallError(id: RequestId, errorMessage: String) {
        rpc.respondToServer(
            id,
            buildJsonObject {
                put("errorMessage", errorMessage)
                put("success", false)
            },
        )
    }

    suspend fun respondChatgptAuthTokensRefresh(
        id: RequestId,
        accessToken: String,
        chatgptAccountId: String,
        chatgptPlanType: String? = null,
    ) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            ChatgptAuthTokensRefreshResponse.serializer(),
            ChatgptAuthTokensRefreshResponse(
                accessToken = accessToken,
                chatgptAccountId = chatgptAccountId,
                chatgptPlanType = chatgptPlanType,
            ),
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondAttestationGenerate(id: RequestId, token: String) {
        val payload = CodexWireCodec.json.encodeToJsonElement(
            AttestationGenerateResponse.serializer(),
            AttestationGenerateResponse(token = token),
        )
        rpc.respondToServer(id, payload)
    }

    suspend fun respondLegacyReviewDecision(id: RequestId, decision: String) {
        rpc.respondToServer(id, buildJsonObject { put("decision", decision) })
    }

    /**
     * Exact upstream legacy `execCommandApproval` / `applyPatchApproval` wire mapping
     * (`approved` / `approved_for_session` / `denied` / `abort`) so legacy server requests
     * never fail deserialization against v2 enum strings.
     */
    suspend fun respondLegacyCommandApproval(
        id: RequestId,
        decision: CommandExecutionApprovalDecision,
    ) {
        val wire = when (decision) {
            CommandExecutionApprovalDecision.Accept,
            is CommandExecutionApprovalDecision.AcceptWithExecpolicyAmendment,
            is CommandExecutionApprovalDecision.ApplyNetworkPolicyAmendment -> "approved"
            CommandExecutionApprovalDecision.AcceptForSession -> "approved_for_session"
            CommandExecutionApprovalDecision.Decline -> "denied"
            CommandExecutionApprovalDecision.Cancel -> "abort"
        }
        respondLegacyReviewDecision(id, wire)
    }

    suspend fun respondLegacyFileChangeApproval(
        id: RequestId,
        decision: FileChangeApprovalDecision,
    ) {
        val wire = when (decision) {
            FileChangeApprovalDecision.Accept -> "approved"
            FileChangeApprovalDecision.AcceptForSession -> "approved_for_session"
            FileChangeApprovalDecision.Decline -> "denied"
            FileChangeApprovalDecision.Cancel -> "abort"
        }
        respondLegacyReviewDecision(id, wire)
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

    suspend fun getAuthStatus(includeToken: Boolean = false, refreshToken: Boolean = false): GetAuthStatusResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.GET_AUTH_STATUS,
            params = buildJsonObject {
                put("includeToken", includeToken)
                put("refreshToken", refreshToken)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(GetAuthStatusResponse.serializer(), raw)
    }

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
        rpc.requestRaw(CodexMethods.ACCOUNT_LOGOUT, params = null)
    }

    /**
     * Upstream `rust-v0.177.4` has no `accountSession/add` RPC; adding an account uses
     * `account/login/start` (`chatgpt`), then `accountSession/list` + `accountSession/switch`.
     */
    suspend fun sessionsAdd(switchToAddedAccount: Boolean = false): LoginAccountResponse {
        return loginStart(LoginAccountParams.Chatgpt())
    }

    suspend fun sessionsList(refreshWorkspaceMetadata: Boolean = false): AccountSessionsResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.ACCOUNT_SESSIONS_LIST,
            params = buildJsonObject {
                if (refreshWorkspaceMetadata) put("refreshWorkspaceMetadata", true)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(AccountSessionsResponse.serializer(), raw)
    }

    suspend fun sessionsSwitch(
        sessionId: String,
        accountId: String,
        allowBrowserLogin: Boolean = false,
    ): JsonObject = rpc.requestRaw(
        method = CodexMethods.ACCOUNT_SESSIONS_SWITCH,
        params = buildJsonObject {
            put("sessionId", sessionId)
            put("accountId", accountId)
            if (allowBrowserLogin) put("allowBrowserLogin", true)
        },
    ).jsonObject

    suspend fun securitySetupRead(): AccountSecuritySetupNotice? {
        val raw = rpc.requestRaw(CodexMethods.ACCOUNT_SECURITY_SETUP_READ, params = null)
        val notice = raw.jsonObject["notice"] ?: return null
        if (notice !is JsonObject) return null
        return runCatching {
            CodexWireCodec.json.decodeFromJsonElement(AccountSecuritySetupNotice.serializer(), notice)
        }.getOrNull()
    }

    suspend fun rateLimitsRead(threadId: String? = null): GetAccountRateLimitsResponse {
        val params = if (threadId != null) {
            buildJsonObject { put("threadId", threadId) }
        } else {
            JsonObject(emptyMap())
        }
        val raw = rpc.requestRaw(CodexMethods.ACCOUNT_RATE_LIMITS_READ, params)
        return CodexWireCodec.json.decodeFromJsonElement(GetAccountRateLimitsResponse.serializer(), raw)
    }

    suspend fun consumeRateLimitResetCredit(
        creditId: String? = null,
        idempotencyKey: String = UUID.randomUUID().toString(),
    ): String {
        val raw = rpc.requestRaw(
            method = CodexMethods.ACCOUNT_RATE_LIMIT_RESET_CREDIT_CONSUME,
            params = buildJsonObject {
                put("idempotencyKey", idempotencyKey)
                if (creditId != null) put("creditId", creditId)
            },
        )
        return raw.jsonObject["outcome"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    suspend fun usageRead(threadId: String? = null): JsonElement =
        rpc.requestRaw(
            CodexMethods.ACCOUNT_USAGE_READ,
            if (threadId != null) buildJsonObject { put("threadId", threadId) } else JsonObject(emptyMap()),
        )

    suspend fun usageReadTyped(threadId: String? = null): AccountTokenUsageResponse {
        val raw = usageRead(threadId)
        return CodexWireCodec.json.decodeFromJsonElement(AccountTokenUsageResponse.serializer(), raw)
    }

    suspend fun workspaceMessagesRead(): GetWorkspaceMessagesResponse {
        val raw = rpc.requestRaw(CodexMethods.ACCOUNT_WORKSPACE_MESSAGES_READ, params = null)
        return CodexWireCodec.json.decodeFromJsonElement(GetWorkspaceMessagesResponse.serializer(), raw)
    }

    suspend fun sendAddCreditsNudgeEmail(creditType: String = "credits"): String {
        val raw = rpc.requestRaw(
            method = CodexMethods.ACCOUNT_SEND_ADD_CREDITS_NUDGE_EMAIL,
            params = buildJsonObject { put("creditType", creditType) },
        )
        return raw.jsonObject["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    suspend fun gatewayOAuthRead(modelProvider: String? = null): GatewayOAuthStatusResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.ACCOUNT_GATEWAY_OAUTH_READ,
            params = if (modelProvider != null) buildJsonObject { put("modelProvider", modelProvider) } else JsonObject(emptyMap()),
        )
        return CodexWireCodec.json.decodeFromJsonElement(GatewayOAuthStatusResponse.serializer(), raw)
    }

    suspend fun gatewayOAuthLogin(modelProvider: String? = null, deviceAuth: Boolean = false): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.ACCOUNT_GATEWAY_OAUTH_LOGIN,
            params = buildJsonObject {
                if (modelProvider != null) put("modelProvider", modelProvider)
                if (deviceAuth) put("deviceAuth", true)
            },
        ).jsonObject

    suspend fun gatewayOAuthCancel() {
        rpc.requestRaw(CodexMethods.ACCOUNT_GATEWAY_OAUTH_CANCEL, params = null)
    }

    suspend fun bedrockDiscover(params: JsonObject = JsonObject(emptyMap())): JsonElement =
        rpc.requestRaw(CodexMethods.ACCOUNT_BEDROCK_DISCOVER, params)

    suspend fun bedrockSetup(params: JsonObject): JsonElement =
        rpc.requestRaw(CodexMethods.ACCOUNT_BEDROCK_SETUP, params)

    suspend fun bedrockCheckGovCloudRequirements(params: JsonObject = JsonObject(emptyMap())): JsonElement =
        rpc.requestRaw(CodexMethods.ACCOUNT_BEDROCK_CHECK_GOVCLOUD, params)

    suspend fun gcpSetup(params: JsonObject): JsonElement =
        rpc.requestRaw(CodexMethods.ACCOUNT_GCP_SETUP, params)
}

class ModelsClient(private val rpc: CodexRpcClient) {
    suspend fun list(
        includeHidden: Boolean = false,
        cursor: String? = null,
        limit: Int? = null,
        modelProvider: String? = null,
    ): ModelListResponse =
        rpc.request(
            method = CodexMethods.MODEL_LIST,
            params = ModelListParams(
                modelProvider = modelProvider,
                cursor = cursor,
                limit = limit,
                includeHidden = includeHidden,
            ),
            paramsSerializer = ModelListParams.serializer(),
            resultDeserializer = ModelListResponse.serializer(),
        )

    suspend fun providersList(): ModelProviderListResponse {
        val raw = rpc.requestRaw(CodexMethods.MODEL_PROVIDER_LIST, JsonObject(emptyMap()))
        return CodexWireCodec.json.decodeFromJsonElement(ModelProviderListResponse.serializer(), raw)
    }

    suspend fun capabilitiesRead(): ModelProviderCapabilities {
        val raw = rpc.requestRaw(CodexMethods.MODEL_PROVIDER_CAPABILITIES_READ, JsonObject(emptyMap()))
        return CodexWireCodec.json.decodeFromJsonElement(ModelProviderCapabilities.serializer(), raw)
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

    suspend fun collaborationModesListTyped(): List<CollaborationModeMask> {
        val raw = collaborationModesList()
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(CollaborationModeMask.serializer(), el) }.getOrNull()
        }
    }

    suspend fun permissionProfilesList(cwd: String? = null): List<PermissionProfileSummary> {
        val raw = rpc.requestRaw(
            method = CodexMethods.PERMISSION_PROFILE_LIST,
            params = buildJsonObject {
                if (!cwd.isNullOrBlank()) put("cwd", cwd)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(PermissionProfileSummary.serializer(), el) }.getOrNull()
        }
    }

    suspend fun experimentalFeaturesList(threadId: String? = null): ExperimentalFeatureListResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.EXPERIMENTAL_FEATURE_LIST,
            params = buildJsonObject {
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(ExperimentalFeatureListResponse.serializer(), raw)
    }

    /**
     * Exact upstream `ExperimentalFeatureEnablementSetParams`:
     * `{ "enablement": { "<featureName>": true|false } }`.
     */
    suspend fun setExperimentalFeature(name: String, enabled: Boolean): JsonElement =
        setExperimentalFeatures(mapOf(name to enabled))

    suspend fun setExperimentalFeatures(enablement: Map<String, Boolean>): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.EXPERIMENTAL_FEATURE_ENABLEMENT_SET,
            params = buildJsonObject {
                put(
                    "enablement",
                    buildJsonObject {
                        enablement.forEach { (k, v) -> put(k, v) }
                    },
                )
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
        expectedVersion: String? = null,
    ): ConfigWriteResponse =
        rpc.request(
            method = CodexMethods.CONFIG_VALUE_WRITE,
            params = ConfigValueWriteParams(
                keyPath = keyPath,
                value = value,
                mergeStrategy = mergeStrategy,
                filePath = filePath,
                expectedVersion = expectedVersion,
            ),
            paramsSerializer = ConfigValueWriteParams.serializer(),
            resultDeserializer = ConfigWriteResponse.serializer(),
        )

    suspend fun batchWrite(
        edits: List<ConfigEdit>,
        reloadUserConfig: Boolean = true,
        filePath: String? = null,
        expectedVersion: String? = null,
    ): ConfigWriteResponse =
        rpc.request(
            method = CodexMethods.CONFIG_BATCH_WRITE,
            params = ConfigBatchWriteParams(
                edits = edits,
                filePath = filePath,
                expectedVersion = expectedVersion,
                reloadUserConfig = reloadUserConfig,
            ),
            paramsSerializer = ConfigBatchWriteParams.serializer(),
            resultDeserializer = ConfigWriteResponse.serializer(),
        )

    suspend fun requirementsRead(): JsonElement =
        rpc.requestRaw(CodexMethods.CONFIG_REQUIREMENTS_READ, params = null)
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

    suspend fun fork(
        threadId: String,
        ephemeral: Boolean = false,
        excludeTurns: Boolean = false,
        lastTurnId: String? = null,
        beforeTurnId: String? = null,
    ): ThreadStartResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_FORK,
            params = buildJsonObject {
                put("threadId", threadId)
                if (ephemeral) put("ephemeral", true)
                if (excludeTurns) put("excludeTurns", true)
                if (!lastTurnId.isNullOrBlank()) put("lastTurnId", lastTurnId)
                if (!beforeTurnId.isNullOrBlank()) put("beforeTurnId", beforeTurnId)
            },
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

    suspend fun loadedList(cursor: String? = null, limit: Int? = null): List<String> {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_LOADED_LIST,
            params = buildJsonObject {
                if (cursor != null) put("cursor", cursor)
                if (limit != null) put("limit", limit)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it.jsonPrimitive.contentOrNull }
    }

    suspend fun read(threadId: String, includeTurns: Boolean = true): ThreadReadResponse =
        rpc.request(
            method = CodexMethods.THREAD_READ,
            params = ThreadReadParams(threadId = threadId, includeTurns = includeTurns),
            paramsSerializer = ThreadReadParams.serializer(),
            resultDeserializer = ThreadReadResponse.serializer(),
        )

    suspend fun unsubscribe(threadId: String): String {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_UNSUBSCRIBE,
            params = buildJsonObject { put("threadId", threadId) },
        )
        return raw.jsonObject["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    suspend fun itemsList(
        threadId: String,
        turnId: String? = null,
        cursor: String? = null,
        limit: Int? = null,
        sortDirection: String? = null,
    ): ThreadItemsPage {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_ITEMS_LIST,
            params = buildJsonObject {
                put("threadId", threadId)
                if (turnId != null) put("turnId", turnId)
                if (cursor != null) put("cursor", cursor)
                if (limit != null) put("limit", limit)
                if (sortDirection != null) put("sortDirection", sortDirection)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(ThreadItemsPage.serializer(), raw)
    }

    /**
     * Upstream `rust-v0.177.4` has no `thread/images/read` RPC. Resolve the item via
     * `thread/items/read` and, if `savedPath` / `path` is present, inspect via `fs/readFile`.
     */
    suspend fun imagesRead(
        threadId: String,
        turnId: String,
        itemId: String,
        index: Int = 0,
        sourceKey: String? = null,
    ): JsonObject {
        val entries = itemsRead(threadId = threadId, turnId = turnId, itemIds = listOf(itemId))
        val itemObj = entries.firstOrNull()?.item ?: return JsonObject(emptyMap())
        val savedPath = itemObj["savedPath"]?.jsonPrimitive?.contentOrNull
            ?: itemObj["path"]?.jsonPrimitive?.contentOrNull
            ?: itemObj["savedImagePath"]?.jsonPrimitive?.contentOrNull
        if (!savedPath.isNullOrBlank()) {
            val fileResp = runCatching {
                rpc.requestRaw(
                    method = CodexMethods.FS_READ_FILE,
                    params = buildJsonObject { put("path", savedPath) },
                ).jsonObject
            }.getOrNull()
            if (fileResp != null) {
                return buildJsonObject {
                    put("path", savedPath)
                    fileResp["dataBase64"]?.let { put("dataBase64", it) }
                    put("item", itemObj)
                }
            }
        }
        return itemObj
    }

    suspend fun itemsRead(threadId: String, turnId: String, itemIds: List<String>): List<ThreadItemEntryRecord> {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_ITEMS_READ,
            params = buildJsonObject {
                put("threadId", threadId)
                put("turnId", turnId)
                put("itemIds", buildJsonArray { itemIds.forEach { add(JsonPrimitive(it)) } })
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadItemEntryRecord.serializer(), el) }.getOrNull()
        }
    }

    suspend fun timelineList(threadId: String, cursor: String? = null, limit: Int? = null): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.THREAD_TIMELINE_LIST,
            params = buildJsonObject {
                put("threadId", threadId)
                if (cursor != null) put("cursor", cursor)
                if (limit != null) put("limit", limit)
            },
        ).jsonObject

    suspend fun searchOccurrences(
        threadId: String,
        searchTerm: String,
        cursor: String? = null,
        limit: Int? = null,
    ): List<ThreadSearchOccurrence> {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_SEARCH_OCCURRENCES,
            params = buildJsonObject {
                put("threadId", threadId)
                put("searchTerm", searchTerm)
                if (cursor != null) put("cursor", cursor)
                if (limit != null) put("limit", limit)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val range = o["snippetMatchRange"] as? JsonObject
            ThreadSearchOccurrence(
                turnId = o["turnId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                itemId = o["itemId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                snippet = o["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                matchStart = range?.get("start")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                matchEnd = range?.get("end")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                turnCursor = o["turnCursor"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    suspend fun rename(threadId: String, name: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_NAME_SET,
            params = buildJsonObject {
                put("threadId", threadId)
                put("name", name)
            },
        )
    }

    suspend fun updateMetadata(threadId: String, projectId: String? = null): ThreadRecord? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_METADATA_UPDATE,
            params = buildJsonObject {
                put("threadId", threadId)
                if (projectId != null) put("projectId", projectId)
            },
        )
        val th = raw.jsonObject["thread"] ?: return null
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadRecord.serializer(), th) }.getOrNull()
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

    suspend fun revert(threadId: String, beforeTurnId: String): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.THREAD_REVERT,
            params = CodexWireCodec.json.encodeToJsonElement(
                ThreadRevertParams.serializer(),
                ThreadRevertParams(threadId = threadId, beforeTurnId = beforeTurnId),
            ),
        ).jsonObject

    suspend fun prepareApprovedPlan(
        threadId: String,
        markdown: String,
        attachmentPath: String? = null,
    ): String {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_PREPARE_APPROVED_PLAN,
            params = buildJsonObject {
                put("threadId", threadId)
                put("markdown", markdown)
                if (attachmentPath != null) put("attachmentPath", attachmentPath)
            },
        )
        return raw.jsonObject["prompt"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    suspend fun cleanBackgroundTerminals(threadId: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_CLEAN_BACKGROUND_TERMINALS,
            params = buildJsonObject { put("threadId", threadId) },
        )
    }

    suspend fun shellCommand(threadId: String, command: String, timeoutMs: Long? = null): JsonElement =
        rpc.requestRaw(
            method = CodexMethods.THREAD_SHELL_COMMAND,
            params = buildJsonObject {
                put("threadId", threadId)
                put("command", command)
                if (timeoutMs != null) put("timeoutMs", timeoutMs)
            },
        )

    suspend fun attachmentAdd(
        threadId: String,
        attachmentType: String,
        identityKey: String,
        payload: JsonElement,
    ): ThreadAttachment? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_ATTACHMENT_ADD,
            params = buildJsonObject {
                put("threadId", threadId)
                put("attachmentType", attachmentType)
                put("identityKey", identityKey)
                put("payload", payload)
            },
        )
        val att = raw.jsonObject["attachment"] ?: return null
        return runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadAttachment.serializer(), att) }.getOrNull()
    }

    suspend fun attachmentList(threadId: String, cursor: String? = null, limit: Int? = null): List<ThreadAttachment> {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_ATTACHMENT_LIST,
            params = buildJsonObject {
                put("threadId", threadId)
                if (cursor != null) put("cursor", cursor)
                if (limit != null) put("limit", limit)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(ThreadAttachment.serializer(), el) }.getOrNull()
        }
    }

    suspend fun attachmentRemove(threadId: String, attachmentType: String, identityKey: String) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_ATTACHMENT_REMOVE,
            params = buildJsonObject {
                put("threadId", threadId)
                put("attachmentType", attachmentType)
                put("identityKey", identityKey)
            },
        )
    }

    suspend fun memoryRead(threadId: String): String? {
        val raw = rpc.requestRaw(
            method = CodexMethods.THREAD_MEMORY_READ,
            params = buildJsonObject { put("threadId", threadId) },
        )
        return raw.jsonObject["summary"]?.jsonPrimitive?.contentOrNull
    }

    suspend fun memoryModeSet(threadId: String, enabled: Boolean) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_MEMORY_MODE_SET,
            params = buildJsonObject {
                put("threadId", threadId)
                put("mode", if (enabled) "enabled" else "disabled")
            },
        )
    }

    suspend fun memoryStatus(): JsonElement =
        rpc.requestRaw(CodexMethods.MEMORY_STATUS, JsonObject(emptyMap()))

    suspend fun memoryStatusTyped(minConsolidatedThreads: Int? = null): MemoryStatusInfo {
        val raw = rpc.requestRaw(
            method = CodexMethods.MEMORY_STATUS,
            params = buildJsonObject {
                if (minConsolidatedThreads != null) put("minConsolidatedThreads", minConsolidatedThreads)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(MemoryStatusInfo.serializer(), raw)
    }

    suspend fun memoryReset(): JsonElement =
        rpc.requestRaw(CodexMethods.MEMORY_RESET, params = null)

    suspend fun rolloutCompress() {
        rpc.requestRaw(CodexMethods.ROLLOUT_COMPRESS, params = null)
    }

    suspend fun sample(
        threadId: String,
        expectedTurnId: String,
        prompt: String,
        stream: Boolean = true,
        model: String? = null,
        effort: ReasoningEffort? = null,
        requestId: RequestId? = null,
    ): JsonObject = rpc.requestRawWithId(
        id = requestId,
        method = CodexMethods.THREAD_SAMPLE,
        params = buildJsonObject {
            put("threadId", threadId)
            put("expectedTurnId", expectedTurnId)
            put("prompt", prompt)
            put("stream", stream)
            if (model != null) put("model", model)
            if (effort != null) {
                put("effort", CodexWireCodec.json.encodeToJsonElement(ReasoningEffort.serializer(), effort))
            }
        },
        timeoutMs = 120_000L,
    ).jsonObject

    suspend fun sampleCancel(requestId: RequestId) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_SAMPLE_CANCEL,
            params = buildJsonObject {
                put("requestId", CodexWireCodec.json.encodeToJsonElement(RequestId.serializer(), requestId))
            },
        )
    }

    suspend fun injectItems(threadId: String, items: List<JsonElement>) {
        rpc.requestRaw(
            method = CodexMethods.THREAD_INJECT_ITEMS,
            params = buildJsonObject {
                put("threadId", threadId)
                put("items", buildJsonArray { items.forEach { add(it) } })
            },
        )
    }

    suspend fun guardianReview(threadId: String, toolCall: JsonElement): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.THREAD_GUARDIAN_REVIEW,
            params = buildJsonObject {
                put("threadId", threadId)
                put("toolCall", toolCall)
            },
        ).jsonObject

    suspend fun getConversationSummary(conversationId: String): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.GET_CONVERSATION_SUMMARY,
            params = buildJsonObject { put("conversationId", conversationId) },
        ).jsonObject
}

class TurnsClient(private val rpc: CodexRpcClient) {
    suspend fun start(params: TurnStartParams): TurnStartResponse =
        rpc.request(
            method = CodexMethods.TURN_START,
            params = params,
            paramsSerializer = TurnStartParams.serializer(),
            resultDeserializer = TurnStartResponse.serializer(),
        )

    suspend fun updateSettings(params: TurnSettingsUpdateParams): String {
        val raw = rpc.requestRaw(
            method = CodexMethods.TURN_SETTINGS_UPDATE,
            params = CodexWireCodec.json.encodeToJsonElement(TurnSettingsUpdateParams.serializer(), params),
        )
        return raw.jsonObject["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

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

    suspend fun skillsExtraRootsSet(extraRoots: List<String>) {
        rpc.requestRaw(
            method = CodexMethods.SKILLS_EXTRA_ROOTS_SET,
            params = buildJsonObject {
                put("extraRoots", buildJsonArray { extraRoots.forEach { add(JsonPrimitive(it)) } })
            },
        )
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

    /**
     * Parses upstream `PluginListResponse`:
     * `{ marketplaces: [{ name, path, interface, plugins: [PluginSummary] }], featuredPluginIds, marketplaceLoadErrors }`.
     */
    suspend fun pluginsListFull(
        cwds: List<String>? = null,
        forceRefetch: Boolean = false,
    ): PluginListResult {
        val raw = rpc.requestRaw(
            method = CodexMethods.PLUGIN_LIST,
            params = buildJsonObject {
                if (!cwds.isNullOrEmpty()) {
                    put("cwds", buildJsonArray { cwds.forEach { add(JsonPrimitive(it)) } })
                }
                if (forceRefetch) put("forceRefetch", true)
            },
        )
        return decodePluginListResult(raw.jsonObject)
    }

    suspend fun pluginsList(cwds: List<String>? = null, forceRefetch: Boolean = false): List<PluginSummary> =
        pluginsListFull(cwds = cwds, forceRefetch = forceRefetch).allPlugins

    suspend fun pluginsInstalled(cwds: List<String>? = null): PluginListResult {
        val raw = rpc.requestRaw(
            method = CodexMethods.PLUGIN_INSTALLED,
            params = buildJsonObject {
                if (!cwds.isNullOrEmpty()) {
                    put("cwds", buildJsonArray { cwds.forEach { add(JsonPrimitive(it)) } })
                }
            },
        )
        return decodePluginListResult(raw.jsonObject)
    }

    suspend fun pluginRead(
        pluginName: String,
        marketplacePath: String? = null,
        remoteMarketplaceName: String? = null,
    ): PluginDetailInfo? {
        val raw = rpc.requestRaw(
            method = CodexMethods.PLUGIN_READ,
            params = buildJsonObject {
                put("pluginName", pluginName)
                if (marketplacePath != null) put("marketplacePath", marketplacePath)
                if (remoteMarketplaceName != null) put("remoteMarketplaceName", remoteMarketplaceName)
            },
        )
        val p = raw.jsonObject["plugin"] as? JsonObject ?: return null
        val summaryObj = p["summary"] as? JsonObject ?: return null
        val marketplaceName = p["marketplaceName"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val mPath = p["marketplacePath"]?.jsonPrimitive?.contentOrNull
        val summary = parsePluginSummary(summaryObj, marketplaceName, mPath) ?: return null
        val skills = (p["skills"] as? JsonArray)?.mapNotNull { el ->
            runCatching { CodexWireCodec.json.decodeFromJsonElement(SkillMetadata.serializer(), el) }.getOrNull()
                ?: (el as? JsonObject)?.let { sObj ->
                    val sName = sObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@let null
                    SkillMetadata(
                        name = sName,
                        description = sObj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        shortDescription = sObj["shortDescription"]?.jsonPrimitive?.contentOrNull,
                        path = sObj["path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        enabled = sObj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                    )
                }
        }.orEmpty()
        val onboardingSkillName = (p["onboardingSkill"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
        val mcps = (p["mcpServers"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val hooks = (p["hooks"] as? JsonArray)?.mapNotNull { el ->
            val hObj = el as? JsonObject ?: return@mapNotNull null
            hObj["eventName"]?.jsonPrimitive?.contentOrNull ?: hObj["key"]?.jsonPrimitive?.contentOrNull
        }.orEmpty()
        val parsedApps = (p["apps"] as? JsonArray)?.mapNotNull { el ->
            val aObj = el as? JsonObject ?: return@mapNotNull null
            val aName = aObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PluginAppInfo(
                id = aObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = aName,
                description = aObj["description"]?.jsonPrimitive?.contentOrNull,
                installUrl = aObj["installUrl"]?.jsonPrimitive?.contentOrNull,
                category = aObj["category"]?.jsonPrimitive?.contentOrNull,
            )
        }.orEmpty()
        val parsedTemplates = (p["appTemplates"] as? JsonArray)?.mapNotNull { el ->
            val tObj = el as? JsonObject ?: return@mapNotNull null
            val tName = tObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PluginAppTemplateInfo(
                templateId = tObj["templateId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = tName,
                description = tObj["description"]?.jsonPrimitive?.contentOrNull,
                category = tObj["category"]?.jsonPrimitive?.contentOrNull,
                reason = tObj["reason"]?.jsonPrimitive?.contentOrNull,
            )
        }.orEmpty()
        val parsedTasks = (p["scheduledTasks"] as? JsonArray)?.mapNotNull { el ->
            val tObj = el as? JsonObject ?: return@mapNotNull null
            val tName = tObj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val sched = tObj["schedule"] as? JsonObject
            val schedType = sched?.get("type")?.jsonPrimitive?.contentOrNull.orEmpty()
            val schedTime = sched?.get("time")?.jsonPrimitive?.contentOrNull.orEmpty()
            val schedHours = sched?.get("intervalHours")?.jsonPrimitive?.contentOrNull.orEmpty()
            val schedDays = (sched?.get("days") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.joinToString(",")
            val summaryText = when (schedType) {
                "hourly" -> "Every ${schedHours.ifBlank { "1" }}h${if (!schedDays.isNullOrBlank()) " ($schedDays)" else ""}"
                "daily" -> "Daily $schedTime".trim()
                "weekdays" -> "Weekdays $schedTime".trim()
                "weekly" -> "Weekly ${schedDays.orEmpty()} $schedTime".trim()
                else -> schedType
            }
            PluginScheduledTaskInfo(
                key = tObj["key"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = tName,
                prompt = tObj["prompt"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                scheduleSummary = summaryText,
            )
        }.orEmpty()
        val iface = summaryObj["interface"] as? JsonObject
        val developerName = iface?.get("developerName")?.jsonPrimitive?.contentOrNull
        val category = iface?.get("category")?.jsonPrimitive?.contentOrNull
        val capabilities = (iface?.get("capabilities") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val websiteUrl = iface?.get("websiteUrl")?.jsonPrimitive?.contentOrNull
        val defaultPrompts = (iface?.get("defaultPrompt") as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        return PluginDetailInfo(
            marketplaceName = marketplaceName,
            marketplacePath = mPath,
            summary = summary,
            description = p["description"]?.jsonPrimitive?.contentOrNull,
            shareUrl = p["shareUrl"]?.jsonPrimitive?.contentOrNull,
            skills = skills,
            onboardingSkillName = onboardingSkillName,
            mcpServers = mcps,
            hookEvents = hooks,
            appNames = parsedApps.map { it.name },
            apps = parsedApps,
            appTemplates = parsedTemplates,
            scheduledTasks = parsedTasks,
            developerName = developerName,
            category = category,
            capabilities = capabilities,
            websiteUrl = websiteUrl,
            defaultPrompts = defaultPrompts,
        )
    }

    suspend fun pluginReconcile(reason: String? = null): PluginReconcileResult {
        val raw = rpc.requestRaw(
            method = CodexMethods.PLUGIN_RECONCILE,
            params = buildJsonObject {
                if (reason != null) put("reason", reason)
            },
        )
        val obj = raw.jsonObject
        val changed = (obj["changedPlugins"] as? JsonArray)?.mapNotNull {
            (it as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull
        }.orEmpty()
        val failed = (obj["failedRemotePluginIds"] as? JsonArray)?.mapNotNull {
            it.jsonPrimitive.contentOrNull
        }.orEmpty()
        return PluginReconcileResult(changedPluginIds = changed, failedRemotePluginIds = failed)
    }

    suspend fun marketplaceAdd(
        source: String,
        refName: String? = null,
        sparsePaths: List<String>? = null,
    ): MarketplaceAddResult {
        val raw = rpc.requestRaw(
            method = CodexMethods.MARKETPLACE_ADD,
            params = buildJsonObject {
                put("source", source)
                if (refName != null) put("refName", refName)
                if (!sparsePaths.isNullOrEmpty()) {
                    put("sparsePaths", buildJsonArray { sparsePaths.forEach { add(JsonPrimitive(it)) } })
                }
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(MarketplaceAddResult.serializer(), raw)
    }

    suspend fun marketplaceRemove(marketplaceName: String) {
        rpc.requestRaw(
            method = CodexMethods.MARKETPLACE_REMOVE,
            params = buildJsonObject { put("marketplaceName", marketplaceName) },
        )
    }

    suspend fun marketplaceUpgrade(marketplaceName: String? = null): MarketplaceUpgradeResult {
        val raw = rpc.requestRaw(
            method = CodexMethods.MARKETPLACE_UPGRADE,
            params = buildJsonObject {
                if (marketplaceName != null) put("marketplaceName", marketplaceName)
            },
        )
        val obj = raw.jsonObject
        return MarketplaceUpgradeResult(
            selectedMarketplaces = (obj["selectedMarketplaces"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            upgradedRoots = (obj["upgradedRoots"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            errors = (obj["errors"] as? JsonArray)?.mapNotNull {
                val eo = it as? JsonObject ?: return@mapNotNull null
                "${eo["marketplaceName"]?.jsonPrimitive?.contentOrNull.orEmpty()}: ${eo["message"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
            }.orEmpty(),
        )
    }

    suspend fun mcpStatusList(threadId: String? = null): List<McpServerStatus> {
        val raw = rpc.requestRaw(
            method = CodexMethods.MCP_SERVER_STATUS_LIST,
            params = buildJsonObject {
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return CodexWireCodec.json.decodeFromJsonElement(ListSerializer(McpServerStatus.serializer()), arr)
    }

    suspend fun mcpReload() {
        rpc.requestRaw(CodexMethods.MCP_SERVER_RELOAD, params = null)
    }

    suspend fun mcpOAuthLogin(serverName: String, threadId: String? = null): String? {
        val raw = rpc.requestRaw(
            method = CodexMethods.MCP_SERVER_OAUTH_LOGIN,
            params = buildJsonObject {
                put("name", serverName)
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
            },
        )
        return raw.jsonObject["authorizationUrl"]?.jsonPrimitive?.contentOrNull
    }

    suspend fun mcpResourceRead(server: String, uri: String, threadId: String? = null): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.MCP_SERVER_RESOURCE_READ,
            params = buildJsonObject {
                put("server", server)
                put("uri", uri)
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
            },
        ).jsonObject

    suspend fun mcpToolCall(
        threadId: String,
        server: String,
        tool: String,
        arguments: JsonElement? = null,
    ): McpToolCallResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.MCP_SERVER_TOOL_CALL,
            params = buildJsonObject {
                put("threadId", threadId)
                put("server", server)
                put("tool", tool)
                if (arguments != null) put("arguments", arguments)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(McpToolCallResponse.serializer(), raw)
    }

    suspend fun appsList(threadId: String? = null, forceRefetch: Boolean = false): List<AppInfo> {
        val raw = rpc.requestRaw(
            method = CodexMethods.APPS_LIST,
            params = buildJsonObject {
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
                if (forceRefetch) put("forceRefetch", true)
            },
        )
        val arr = raw.jsonObject["data"] as? JsonArray ?: return emptyList()
        return CodexWireCodec.json.decodeFromJsonElement(ListSerializer(AppInfo.serializer()), arr)
    }

    suspend fun appsInstalled(threadId: String? = null, forceRefresh: Boolean = false): List<InstalledApp> {
        val raw = rpc.requestRaw(
            method = CodexMethods.APPS_INSTALLED,
            params = buildJsonObject {
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
                if (forceRefresh) put("forceRefresh", true)
            },
        )
        val arr = raw.jsonObject["apps"] as? JsonArray ?: return emptyList()
        return CodexWireCodec.json.decodeFromJsonElement(ListSerializer(InstalledApp.serializer()), arr)
    }

    suspend fun appsRead(
        appIds: List<String>,
        threadId: String? = null,
        includeTools: Boolean = true,
    ): List<ConnectorMetadata> {
        val raw = rpc.requestRaw(
            method = CodexMethods.APPS_READ,
            params = buildJsonObject {
                put("appIds", buildJsonArray { appIds.forEach { add(JsonPrimitive(it)) } })
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
                if (includeTools) put("includeTools", true)
            },
        )
        val arr = raw.jsonObject["apps"] as? JsonArray ?: return emptyList()
        return CodexWireCodec.json.decodeFromJsonElement(ListSerializer(ConnectorMetadata.serializer()), arr)
    }

    suspend fun mcpEventStreamStart(serverName: String, threadId: String? = null): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.MCP_SERVER_EVENT_STREAM_START,
            params = buildJsonObject {
                put("server", serverName)
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
            },
        ).jsonObject

    suspend fun mcpEventStreamStop(serverName: String, threadId: String? = null) {
        rpc.requestRaw(
            method = CodexMethods.MCP_SERVER_EVENT_STREAM_STOP,
            params = buildJsonObject {
                put("server", serverName)
                if (!threadId.isNullOrBlank()) put("threadId", threadId)
            },
        )
    }

    suspend fun pluginSkillRead(pluginId: String, skillName: String): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.PLUGIN_SKILL_READ,
            params = buildJsonObject {
                put("pluginId", pluginId)
                put("skillName", skillName)
            },
        ).jsonObject

    suspend fun pluginShareSave(pluginId: String, targets: List<String> = emptyList()): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.PLUGIN_SHARE_SAVE,
            params = buildJsonObject {
                put("pluginId", pluginId)
                if (targets.isNotEmpty()) {
                    put("targets", buildJsonArray { targets.forEach { add(JsonPrimitive(it)) } })
                }
            },
        ).jsonObject

    suspend fun pluginShareUpdateTargets(shareId: String, targets: List<String>): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.PLUGIN_SHARE_UPDATE_TARGETS,
            params = buildJsonObject {
                put("shareId", shareId)
                put("targets", buildJsonArray { targets.forEach { add(JsonPrimitive(it)) } })
            },
        ).jsonObject

    suspend fun pluginShareList(): JsonObject =
        rpc.requestRaw(CodexMethods.PLUGIN_SHARE_LIST, JsonObject(emptyMap())).jsonObject

    suspend fun pluginShareCheckout(shareId: String): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.PLUGIN_SHARE_CHECKOUT,
            params = buildJsonObject { put("shareId", shareId) },
        ).jsonObject

    suspend fun pluginShareDelete(shareId: String) {
        rpc.requestRaw(
            method = CodexMethods.PLUGIN_SHARE_DELETE,
            params = buildJsonObject { put("shareId", shareId) },
        )
    }

    suspend fun remoteControlStatus(): RemoteControlStatus {
        val raw = rpc.requestRaw(CodexMethods.REMOTE_CONTROL_STATUS_READ, params = null)
        return CodexWireCodec.json.decodeFromJsonElement(RemoteControlStatus.serializer(), raw)
    }

    suspend fun diagnostics(): JsonElement =
        rpc.requestRaw(CodexMethods.SERVER_DIAGNOSTICS, JsonObject(emptyMap()))
}

internal fun decodePluginListResult(obj: JsonObject): PluginListResult {
    val marketplaces = mutableListOf<PluginMarketplaceEntry>()
    val rawMarkets = obj["marketplaces"] as? JsonArray
    if (rawMarkets != null) {
        for (mElem in rawMarkets) {
            val mObj = mElem as? JsonObject ?: continue
            val mName = mObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val mPath = mObj["path"]?.jsonPrimitive?.contentOrNull
            val displayName = (mObj["interface"] as? JsonObject)?.get("displayName")?.jsonPrimitive?.contentOrNull
            val pluginsArr = mObj["plugins"] as? JsonArray
            val parsedPlugins = pluginsArr?.mapNotNull { pElem ->
                (pElem as? JsonObject)?.let { parsePluginSummary(it, mName, mPath) }
            }.orEmpty()
            marketplaces.add(
                PluginMarketplaceEntry(
                    name = mName,
                    path = mPath,
                    displayName = displayName,
                    plugins = parsedPlugins,
                ),
            )
        }
    } else {
        // Fallback for older flat `data` payloads
        val dataArr = obj["data"] as? JsonArray
        if (dataArr != null) {
            val flat = dataArr.mapNotNull { (it as? JsonObject)?.let { p -> parsePluginSummary(p, "", null) } }
            if (flat.isNotEmpty()) {
                marketplaces.add(PluginMarketplaceEntry(name = "default", plugins = flat))
            }
        }
    }
    val featured = (obj["featuredPluginIds"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
    val errors = (obj["marketplaceLoadErrors"] as? JsonArray)?.mapNotNull {
        (it as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
    }.orEmpty()
    return PluginListResult(
        marketplaces = marketplaces,
        featuredPluginIds = featured,
        loadErrors = errors,
    )
}

internal fun parsePluginSummary(
    obj: JsonObject,
    marketplaceName: String,
    marketplacePath: String?,
): PluginSummary? {
    val base = runCatching {
        CodexWireCodec.json.decodeFromJsonElement(PluginSummary.serializer(), obj)
    }.getOrNull() ?: return null
    val desc = base.description.ifBlank {
        base.`interface`?.shortDescription?.takeIf { it.isNotBlank() }
            ?: base.`interface`?.longDescription?.takeIf { it.isNotBlank() }
            ?: ""
    }
    return base.copy(
        description = desc,
        marketplaceName = base.marketplaceName.ifBlank { marketplaceName },
        marketplacePath = base.marketplacePath ?: marketplacePath,
    )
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

    suspend fun fuzzyFileSearchSessionStart(sessionId: String, roots: List<String>) {
        rpc.requestRaw(
            method = CodexMethods.FUZZY_FILE_SEARCH_SESSION_START,
            params = buildJsonObject {
                put("sessionId", sessionId)
                put("roots", buildJsonArray { roots.forEach { add(JsonPrimitive(it)) } })
            },
        )
    }

    suspend fun fuzzyFileSearchSessionUpdate(sessionId: String, query: String) {
        rpc.requestRaw(
            method = CodexMethods.FUZZY_FILE_SEARCH_SESSION_UPDATE,
            params = buildJsonObject {
                put("sessionId", sessionId)
                put("query", query)
            },
        )
    }

    suspend fun fuzzyFileSearchSessionStop(sessionId: String) {
        rpc.requestRaw(
            method = CodexMethods.FUZZY_FILE_SEARCH_SESSION_STOP,
            params = buildJsonObject { put("sessionId", sessionId) },
        )
    }

    suspend fun gitDiffToRemote(cwd: String): GitDiffToRemoteResponse {
        val raw = rpc.requestRaw(
            method = CodexMethods.GIT_DIFF_TO_REMOTE,
            params = buildJsonObject { put("cwd", cwd) },
        )
        return CodexWireCodec.json.decodeFromJsonElement(GitDiffToRemoteResponse.serializer(), raw)
    }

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

    suspend fun getMetadata(path: String): FsMetadata {
        val raw = rpc.requestRaw(CodexMethods.FS_GET_METADATA, buildJsonObject { put("path", path) })
        return CodexWireCodec.json.decodeFromJsonElement(FsMetadata.serializer(), raw)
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

    suspend fun createDirectory(path: String, recursive: Boolean = true) {
        rpc.requestRaw(
            method = CodexMethods.FS_CREATE_DIRECTORY,
            params = buildJsonObject {
                put("path", path)
                put("recursive", recursive)
            },
        )
    }

    suspend fun createUniqueDirectory(path: String, subdirectories: List<String>? = null): String {
        val raw = rpc.requestRaw(
            method = CodexMethods.FS_CREATE_UNIQUE_DIRECTORY,
            params = buildJsonObject {
                put("path", path)
                if (!subdirectories.isNullOrEmpty()) {
                    put("subdirectories", buildJsonArray { subdirectories.forEach { add(JsonPrimitive(it)) } })
                }
            },
        )
        return raw.jsonObject["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    suspend fun copy(sourcePath: String, destinationPath: String, recursive: Boolean = false) {
        rpc.requestRaw(
            method = CodexMethods.FS_COPY,
            params = buildJsonObject {
                put("sourcePath", sourcePath)
                put("destinationPath", destinationPath)
                if (recursive) put("recursive", true)
            },
        )
    }

    suspend fun remove(path: String, recursive: Boolean = true, force: Boolean = true) {
        rpc.requestRaw(
            method = CodexMethods.FS_REMOVE,
            params = buildJsonObject {
                put("path", path)
                put("recursive", recursive)
                put("force", force)
            },
        )
    }

    suspend fun watch(watchId: String, path: String): String {
        val raw = rpc.requestRaw(
            method = CodexMethods.FS_WATCH,
            params = buildJsonObject {
                put("watchId", watchId)
                put("path", path)
            },
        )
        return raw.jsonObject["path"]?.jsonPrimitive?.contentOrNull ?: path
    }

    suspend fun unwatch(watchId: String) {
        rpc.requestRaw(CodexMethods.FS_UNWATCH, buildJsonObject { put("watchId", watchId) })
    }

    suspend fun commandExec(
        command: List<String>,
        cwd: String? = null,
        timeoutMs: Long? = null,
        processId: String? = null,
        tty: Boolean = false,
        streamStdoutStderr: Boolean = false,
    ): CommandExecResult {
        val raw = rpc.requestRaw(
            method = CodexMethods.COMMAND_EXEC,
            params = buildJsonObject {
                put("command", buildJsonArray { command.forEach { add(JsonPrimitive(it)) } })
                if (cwd != null) put("cwd", cwd)
                if (timeoutMs != null) put("timeoutMs", timeoutMs)
                if (processId != null) put("processId", processId)
                if (tty) put("tty", true)
                if (streamStdoutStderr) put("streamStdoutStderr", true)
            },
        )
        return CodexWireCodec.json.decodeFromJsonElement(CommandExecResult.serializer(), raw)
    }

    suspend fun commandExecWrite(processId: String, deltaBase64: String? = null, closeStdin: Boolean = false) {
        rpc.requestRaw(
            method = CodexMethods.COMMAND_EXEC_WRITE,
            params = buildJsonObject {
                put("processId", processId)
                if (deltaBase64 != null) put("deltaBase64", deltaBase64)
                if (closeStdin) put("closeStdin", true)
            },
        )
    }

    suspend fun commandExecTerminate(processId: String) {
        rpc.requestRaw(CodexMethods.COMMAND_EXEC_TERMINATE, buildJsonObject { put("processId", processId) })
    }

    suspend fun commandExecResize(processId: String, rows: Int, cols: Int) {
        rpc.requestRaw(
            method = CodexMethods.COMMAND_EXEC_RESIZE,
            params = buildJsonObject {
                put("processId", processId)
                put("size", buildJsonObject { put("rows", rows); put("cols", cols) })
            },
        )
    }

    suspend fun environmentAdd(environmentId: String, execServerUrl: String, authBearerToken: String? = null) {
        rpc.requestRaw(
            method = CodexMethods.ENVIRONMENT_ADD,
            params = buildJsonObject {
                put("environmentId", environmentId)
                put("execServerUrl", execServerUrl)
                if (authBearerToken != null) put("authBearerToken", authBearerToken)
            },
        )
    }

    suspend fun environmentInfo(environmentId: String): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.ENVIRONMENT_INFO,
            params = buildJsonObject { put("environmentId", environmentId) },
        ).jsonObject

    suspend fun environmentStatus(environmentId: String): JsonObject =
        rpc.requestRaw(
            method = CodexMethods.ENVIRONMENT_STATUS,
            params = buildJsonObject { put("environmentId", environmentId) },
        ).jsonObject
}
