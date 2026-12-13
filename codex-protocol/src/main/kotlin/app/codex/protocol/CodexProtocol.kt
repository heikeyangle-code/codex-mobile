package app.codex.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Authoritative RPC method names verified against upstream `openai/codex` `rust-v0.177.4`
 * (`codex-rs/app-server-protocol/src/protocol/common.rs`).
 */
object CodexMethods {
    // --- Lifecycle & Handshake ---
    const val INITIALIZE = "initialize"
    const val INITIALIZED = "initialized"
    const val SERVER_DIAGNOSTICS = "server/diagnostics"

    // --- Account & Auth ---
    const val ACCOUNT_READ = "account/read"
    const val ACCOUNT_LOGIN_START = "account/login/start"
    const val ACCOUNT_LOGIN_CANCEL = "account/login/cancel"
    const val ACCOUNT_LOGOUT = "account/logout"
    const val ACCOUNT_RATE_LIMITS_READ = "account/rateLimits/read"
    const val ACCOUNT_USAGE_READ = "account/usage/read"
    const val ACCOUNT_VOICE_SETTINGS_READ = "account/voiceSettings/read"
    const val ACCOUNT_VOICE_SETTINGS_WRITE = "account/voiceSettings/write"
    const val ACCOUNT_UPDATED = "account/updated"
    const val ACCOUNT_LOGIN_COMPLETED = "account/login/completed"
    const val ACCOUNT_RATE_LIMITS_UPDATED = "account/rateLimits/updated"

    // --- Models & Native Providers ---
    const val MODEL_LIST = "model/list"
    const val MODEL_PROVIDER_LIST = "modelProvider/list"
    const val MODEL_PROVIDER_CONFIG_WRITE = "modelProvider/config/write"
    const val MODEL_PROVIDER_DEFAULT_SET = "modelProvider/default/set"
    const val MODEL_PROVIDER_CAPABILITIES_READ = "modelProvider/capabilities/read"

    // --- Config ---
    const val CONFIG_READ = "config/read"
    const val CONFIG_VALUE_WRITE = "config/value/write"
    const val CONFIG_BATCH_WRITE = "config/batchWrite"
    const val CONFIG_REQUIREMENTS_READ = "configRequirements/read"

    // --- Projects & Thread Sections ---
    const val PROJECT_LIST = "project/list"
    const val PROJECT_READ = "project/read"
    const val PROJECT_CREATE = "project/create"
    const val PROJECT_UPDATE = "project/update"
    const val PROJECT_DELETE = "project/delete"
    const val THREAD_SECTION_LIST = "threadSection/list"
    const val THREAD_SECTION_CREATE = "threadSection/create"
    const val THREAD_SECTION_UPDATE = "threadSection/update"
    const val THREAD_SECTION_DELETE = "threadSection/delete"
    const val THREAD_SECTION_MOVE = "thread/section/move"

    // --- Threads ---
    const val THREAD_START = "thread/start"
    const val THREAD_RESUME = "thread/resume"
    const val THREAD_FORK = "thread/fork"
    const val THREAD_LIST = "thread/list"
    const val THREAD_READ = "thread/read"
    const val THREAD_TURNS_LIST = "thread/turns/list"
    const val THREAD_IMAGES_READ = "thread/images/read"
    const val THREAD_ITEMS_READ = "thread/items/read"
    const val THREAD_SEARCH = "thread/search"
    const val THREAD_SEARCH_STREAM = "thread/search/stream"
    const val THREAD_SEARCH_STREAM_CANCEL = "thread/search/stream/cancel"
    const val THREAD_ARCHIVE = "thread/archive"
    const val THREAD_UNARCHIVE = "thread/unarchive"
    const val THREAD_DELETE = "thread/delete"
    const val THREAD_UNSUBSCRIBE = "thread/unsubscribe"
    const val THREAD_NAME_SET = "thread/name/set"
    const val THREAD_METADATA_UPDATE = "thread/metadata/update"
    const val THREAD_SETTINGS_UPDATE = "thread/settings/update"
    const val THREAD_READ_STATE_UPDATE = "thread/readState/update"
    const val THREAD_QUEUE_ADD = "thread/queue/add"
    const val THREAD_QUEUE_LIST = "thread/queue/list"
    const val THREAD_QUEUE_UPDATE = "thread/queue/update"
    const val THREAD_QUEUE_DELETE = "thread/queue/delete"
    const val THREAD_QUEUE_REORDER = "thread/queue/reorder"
    const val THREAD_QUEUE_START = "thread/queue/start"
    const val THREAD_PREDICTION_REQUEST = "thread/prediction/request"
    const val THREAD_GOAL_GET = "thread/goal/get"
    const val THREAD_GOAL_SET = "thread/goal/set"
    const val THREAD_GOAL_CLEAR = "thread/goal/clear"
    const val THREAD_COMPACT_START = "thread/compact/start"
    const val THREAD_REVERT = "thread/revert"
    const val THREAD_APPROVE_GUARDIAN_DENIED = "thread/approveGuardianDeniedAction"
    const val THREAD_PREPARE_APPROVED_PLAN = "thread/prepareApprovedPlan"
    const val THREAD_SHELL_COMMAND = "thread/shellCommand"
    const val THREAD_BACKGROUND_TERMINALS_LIST = "thread/backgroundTerminals/list"
    const val THREAD_BACKGROUND_TERMINALS_TERMINATE = "thread/backgroundTerminals/terminate"
    const val THREAD_CLEAN_BACKGROUND_TERMINALS = "thread/backgroundTerminals/clean"
    const val THREAD_MEMORY_READ = "thread/memory/read"
    const val THREAD_MEMORY_MODE_SET = "thread/memoryMode/set"
    const val MEMORY_STATUS = "memory/status"
    const val MEMORY_RESET = "memory/reset"

    // --- Turns & Review ---
    const val TURN_START = "turn/start"
    const val TURN_STEER = "turn/steer"
    const val TURN_INTERRUPT = "turn/interrupt"
    const val REVIEW_START = "review/start"

    // --- Ecosystem (Skills, Plugins, MCP, Apps, Collaboration, Remote Control, FS, Exec) ---
    const val SKILLS_LIST = "skills/list"
    const val SKILLS_CONFIG_WRITE = "skills/config/write"
    const val PLUGIN_LIST = "plugin/list"
    const val PLUGIN_SEARCH = "plugin/search"
    const val PLUGIN_INSTALL = "plugin/install"
    const val PLUGIN_UNINSTALL = "plugin/uninstall"
    const val MARKETPLACE_ADD = "marketplace/add"
    const val MARKETPLACE_UPGRADE = "marketplace/upgrade"
    const val MCP_SERVER_STATUS_LIST = "mcpServerStatus/list"
    const val MCP_SERVER_RELOAD = "config/mcpServer/reload"
    const val MCP_SERVER_OAUTH_LOGIN = "mcpServer/oauth/login"
    const val APPS_LIST = "app/list"
    const val HOOKS_LIST = "hooks/list"
    const val COLLABORATION_MODE_LIST = "collaborationMode/list"
    const val EXPERIMENTAL_FEATURE_LIST = "experimentalFeature/list"
    const val EXPERIMENTAL_FEATURE_ENABLEMENT_SET = "experimentalFeature/enablement/set"
    const val EXTERNAL_AGENT_CONFIG_DETECT = "externalAgentConfig/detect"
    const val EXTERNAL_AGENT_CONFIG_IMPORT = "externalAgentConfig/import"
    const val REMOTE_CONTROL_STATUS_READ = "remoteControl/status/read"
    const val REMOTE_CONTROL_ENABLE = "remoteControl/enable"
    const val REMOTE_CONTROL_DISABLE = "remoteControl/disable"
    const val REMOTE_CONTROL_PAIRING_START = "remoteControl/pairing/start"
    const val REMOTE_CONTROL_PAIRING_STATUS = "remoteControl/pairing/status"
    const val REMOTE_CONTROL_CLIENT_LIST = "remoteControl/client/list"
    const val REMOTE_CONTROL_CLIENT_REVOKE = "remoteControl/client/revoke"
    const val FUZZY_FILE_SEARCH = "fuzzyFileSearch"
    const val FUZZY_FILE_SEARCH_SESSION_START = "fuzzyFileSearch/sessionStart"
    const val FUZZY_FILE_SEARCH_SESSION_UPDATE = "fuzzyFileSearch/sessionUpdate"
    const val FUZZY_FILE_SEARCH_SESSION_STOP = "fuzzyFileSearch/sessionStop"
    const val FS_READ_FILE = "fs/readFile"
    const val FS_WRITE_FILE = "fs/writeFile"
    const val FS_READ_DIRECTORY = "fs/readDirectory"
    const val FS_CREATE_DIRECTORY = "fs/createDirectory"
    const val FS_REMOVE = "fs/remove"
    const val FS_GET_METADATA = "fs/getMetadata"
    const val COMMAND_EXEC = "command/exec"
    const val FEEDBACK_UPLOAD = "feedback/upload"
    const val FEEDBACK_SAVE = "feedback/save"

    // --- Streaming Notifications ---
    const val NOTIFY_THREAD_STARTED = "thread/started"
    const val NOTIFY_THREAD_STATUS_CHANGED = "thread/status/changed"
    const val NOTIFY_THREAD_NAME_UPDATED = "thread/name/updated"
    const val NOTIFY_THREAD_TOKEN_USAGE_UPDATED = "thread/tokenUsage/updated"
    const val NOTIFY_THREAD_COMPACTED = "thread/compacted"
    const val NOTIFY_THREAD_QUEUE_CHANGED = "thread/queue/changed"
    const val NOTIFY_THREAD_GOAL_UPDATED = "thread/goal/updated"
    const val NOTIFY_THREAD_GOAL_CLEARED = "thread/goal/cleared"
    const val NOTIFY_THREAD_PREDICTION_UPDATED = "thread/prediction/updated"
    const val NOTIFY_THREAD_READ_STATE_CHANGED = "thread/readState/changed"
    const val NOTIFY_THREAD_REVERTED = "thread/reverted"
    const val NOTIFY_TURN_STARTED = "turn/started"
    const val NOTIFY_TURN_COMPLETED = "turn/completed"
    const val NOTIFY_TURN_DIFF_UPDATED = "turn/diff/updated"
    const val NOTIFY_TURN_PLAN_UPDATED = "turn/plan/updated"
    const val NOTIFY_ITEM_STARTED = "item/started"
    const val NOTIFY_ITEM_COMPLETED = "item/completed"
    const val NOTIFY_AGENT_MESSAGE_DELTA = "item/agentMessage/delta"
    const val NOTIFY_PLAN_DELTA = "item/plan/delta"
    const val NOTIFY_REASONING_SUMMARY_DELTA = "item/reasoning/summaryTextDelta"
    const val NOTIFY_REASONING_TEXT_DELTA = "item/reasoning/textDelta"
    const val NOTIFY_COMMAND_OUTPUT_DELTA = "item/commandExecution/outputDelta"
    const val NOTIFY_FILE_CHANGE_OUTPUT_DELTA = "item/fileChange/outputDelta"
    const val NOTIFY_FILE_CHANGE_PATCH_UPDATED = "item/fileChange/patchUpdated"
    const val NOTIFY_MCP_PROGRESS = "item/mcpToolCall/progress"
    const val NOTIFY_AUTO_APPROVAL_STARTED = "item/autoApprovalReview/started"
    const val NOTIFY_AUTO_APPROVAL_COMPLETED = "item/autoApprovalReview/completed"
    const val NOTIFY_STRICT_REVIEW_REQUIRED = "autoApprovalReview/strictReviewRequired"
    const val NOTIFY_MODEL_REROUTED = "model/rerouted"
    const val NOTIFY_SERVER_REQUEST_RESOLVED = "serverRequest/resolved"
    const val NOTIFY_WARNING = "warning"
    const val NOTIFY_GUARDIAN_WARNING = "guardianWarning"
    const val NOTIFY_CONFIG_WARNING = "configWarning"
    const val NOTIFY_ERROR = "error"

    // --- Server -> Client Interactive Requests (8 interactive + 2 legacy) ---
    const val REQ_COMMAND_EXECUTION_APPROVAL = "item/commandExecution/requestApproval"
    const val REQ_FILE_CHANGE_APPROVAL = "item/fileChange/requestApproval"
    const val REQ_TOOL_USER_INPUT = "item/tool/requestUserInput"
    const val REQ_MCP_ELICITATION = "mcpServer/elicitation/request"
    const val REQ_PERMISSIONS_APPROVAL = "item/permissions/requestApproval"
    const val REQ_DYNAMIC_TOOL_CALL = "item/tool/call"
    const val REQ_CHATGPT_AUTH_TOKENS_REFRESH = "account/chatgptAuthTokens/refresh"
    const val REQ_ATTESTATION_GENERATE = "attestation/generate"
    const val REQ_LEGACY_APPLY_PATCH_APPROVAL = "applyPatchApproval"
    const val REQ_LEGACY_EXEC_COMMAND_APPROVAL = "execCommandApproval"
}

@Serializable
data class ClientInfo(
    val name: String = "codex-android",
    val title: String? = "Codex for Android",
    val version: String = "1.0.0",
)

@Serializable
data class InitializeCapabilities(
    val requiredHumanApproval: Boolean = true,
    val explicitGatewayOauth: Boolean = false,
    val experimentalApi: Boolean = true,
    val requestAttestation: Boolean = false,
    val mcpServerOpenaiFormElicitation: Boolean = false,
    val optOutNotificationMethods: List<String>? = null,
    val extensions: Map<String, JsonElement>? = null,
)

@Serializable
data class InitializeParams(
    val clientInfo: ClientInfo = ClientInfo(),
    val capabilities: InitializeCapabilities? = InitializeCapabilities(),
)

@Serializable
data class InitializeResponse(
    val userAgent: String,
    val codexHome: String,
    val platformFamily: String,
    val platformOs: String,
)

@Serializable
enum class NetworkAccess {
    @SerialName("restricted")
    Restricted,

    @SerialName("enabled")
    Enabled,
}

/**
 * Upstream `SandboxPolicy` (`#[serde(tag = "type", rename_all = "camelCase")]`).
 * On Android without root/bwrap, [ExternalSandbox] is the official upstream non-bwrap mode.
 */
@Serializable
sealed interface SandboxPolicy {
    @Serializable
    @SerialName("dangerFullAccess")
    data object DangerFullAccess : SandboxPolicy

    @Serializable
    @SerialName("readOnly")
    data class ReadOnly(
        val networkAccess: Boolean = false,
    ) : SandboxPolicy

    @Serializable
    @SerialName("externalSandbox")
    data class ExternalSandbox(
        val networkAccess: NetworkAccess = NetworkAccess.Enabled,
    ) : SandboxPolicy

    @Serializable
    @SerialName("workspaceWrite")
    data class WorkspaceWrite(
        val writableRoots: List<String> = emptyList(),
        val networkAccess: Boolean = false,
        val excludeTmpdirEnvVar: Boolean = false,
        val excludeSlashTmp: Boolean = false,
    ) : SandboxPolicy
}

@Serializable
enum class AskForApproval {
    @SerialName("untrusted")
    UnlessTrusted,

    @SerialName("on-request")
    OnRequest,

    @SerialName("never")
    Never,
}

@Serializable
enum class ApprovalsReviewer {
    @SerialName("user")
    User,

    @SerialName("auto_review")
    AutoReview,
}

@Serializable
enum class ReasoningEffort {
    @SerialName("none")
    None,

    @SerialName("minimal")
    Minimal,

    @SerialName("low")
    Low,

    @SerialName("medium")
    Medium,

    @SerialName("high")
    High,

    @SerialName("xhigh")
    XHigh,

    @SerialName("max")
    Max,

    @SerialName("ultra")
    Ultra,

    @SerialName("persistent")
    Persistent,
}

@Serializable
enum class ServiceTier {
    @SerialName("fast")
    Fast,

    @SerialName("flex")
    Flex,
}

/**
 * Upstream `LoginAccountParams` (`#[serde(tag = "type")]`).
 */
@Serializable
sealed interface LoginAccountParams {
    @Serializable
    @SerialName("apiKey")
    data class ApiKey(
        val apiKey: String,
    ) : LoginAccountParams

    @Serializable
    @SerialName("chatgpt")
    data class Chatgpt(
        val codexStreamlinedLogin: Boolean = false,
        val useHostedLoginSuccessPage: Boolean = false,
    ) : LoginAccountParams

    @Serializable
    @SerialName("chatgptDeviceCode")
    data object ChatgptDeviceCode : LoginAccountParams

    @Serializable
    @SerialName("chatgptAuthTokens")
    data class ChatgptAuthTokens(
        val accessToken: String,
        val chatgptAccountId: String,
        val chatgptPlanType: String? = null,
    ) : LoginAccountParams
}

/**
 * Exhaustive classification of all 19 upstream `ThreadItemPayload` wire types
 * (`codex-rs/app-server-protocol/src/protocol/`).
 */
enum class ThreadItemType(val wireType: String) {
    UserMessage("userMessage"),
    HookPrompt("hookPrompt"),
    AgentMessage("agentMessage"),
    FunctionCallOutput("functionCallOutput"),
    Plan("plan"),
    Reasoning("reasoning"),
    CommandExecution("commandExecution"),
    FileChange("fileChange"),
    McpToolCall("mcpToolCall"),
    DynamicToolCall("dynamicToolCall"),
    CollabAgentToolCall("collabAgentToolCall"),
    SubAgentActivity("subAgentActivity"),
    WebSearch("webSearch"),
    ImageView("imageView"),
    Sleep("sleep"),
    ImageGeneration("imageGeneration"),
    EnteredReviewMode("enteredReviewMode"),
    ExitedReviewMode("exitedReviewMode"),
    ContextCompaction("contextCompaction"),
    Unknown("unknown");

    companion object {
        private val byWire = entries.associateBy { it.wireType }
        fun fromWire(raw: String?): ThreadItemType = byWire[raw] ?: Unknown
    }
}

/**
 * Exhaustive classification of all 8 interactive (+ 2 legacy) upstream `ServerRequest` methods.
 */
enum class ServerRequestKind(val method: String) {
    CommandExecutionApproval(CodexMethods.REQ_COMMAND_EXECUTION_APPROVAL),
    FileChangeApproval(CodexMethods.REQ_FILE_CHANGE_APPROVAL),
    ToolUserInput(CodexMethods.REQ_TOOL_USER_INPUT),
    McpServerElicitation(CodexMethods.REQ_MCP_ELICITATION),
    PermissionsApproval(CodexMethods.REQ_PERMISSIONS_APPROVAL),
    DynamicToolCall(CodexMethods.REQ_DYNAMIC_TOOL_CALL),
    ChatgptAuthTokensRefresh(CodexMethods.REQ_CHATGPT_AUTH_TOKENS_REFRESH),
    AttestationGenerate(CodexMethods.REQ_ATTESTATION_GENERATE),
    LegacyApplyPatchApproval(CodexMethods.REQ_LEGACY_APPLY_PATCH_APPROVAL),
    LegacyExecCommandApproval(CodexMethods.REQ_LEGACY_EXEC_COMMAND_APPROVAL),
    Unknown("");

    companion object {
        private val byMethod = entries.filter { it.method.isNotEmpty() }.associateBy { it.method }
        fun fromMethod(method: String): ServerRequestKind = byMethod[method] ?: Unknown
    }
}

/**
 * Normalized transcript item held inside [CodexSessionState] and incrementally
 * mutated by [CodexStateReducer] with zero throttle on streaming text deltas.
 */
data class TranscriptItem(
    val id: String,
    val type: ThreadItemType,
    val text: String = "",
    val summary: String = "",
    val status: String = "inProgress",
    val completed: Boolean = false,
    val command: String? = null,
    val cwd: String? = null,
    val exitCode: Int? = null,
    val durationMs: Long? = null,
    val serverName: String? = null,
    val toolName: String? = null,
    val filePaths: List<String> = emptyList(),
    val progressNotes: List<String> = emptyList(),
    val rawPayload: JsonObject = JsonObject(emptyMap()),
)

data class PendingServerRequest(
    val id: RequestId,
    val kind: ServerRequestKind,
    val method: String,
    val params: JsonElement?,
)

data class CodexSessionState(
    val serverUserAgent: String? = null,
    val codexHome: String? = null,
    val activeThreadId: String? = null,
    val activeThreadName: String? = null,
    val activeModel: String? = null,
    val activeModelProvider: String? = null,
    val activeCwd: String? = null,
    val activeTurnId: String? = null,
    val turnInFlight: Boolean = false,
    val threadStatus: String = "idle",
    val isPersistentResting: Boolean = false,
    val turnStartedAtMs: Long? = null,
    val lastTurnDurationMs: Long? = null,
    val latestDiff: String? = null,
    val diffStats: DiffLineStats = DiffLineStats(),
    val plan: TurnPlanUpdate? = null,
    val goal: ThreadGoal? = null,
    val queuedTurns: List<QueuedSubmission> = emptyList(),
    val prediction: ThreadPredictionState? = null,
    val readStateByThread: Map<String, ThreadReadState> = emptyMap(),
    val strictReviewRequired: Boolean = false,
    val tokenUsage: ThreadTokenUsage? = null,
    val account: Account? = null,
    val rateLimits: RateLimitSnapshot? = null,
    val autoReviews: Map<String, AutoApprovalReviewInfo> = emptyMap(),
    val items: List<TranscriptItem> = emptyList(),
    val pendingRequests: List<PendingServerRequest> = emptyList(),
    val lastWarningMessage: String? = null,
    val lastErrorMessage: String? = null,
)

/**
 * Pure, unidirectional state reducer from Codex App Server notifications, thread history,
 * and server requests into immutable [CodexSessionState]. Zero Android dependencies.
 */
object CodexStateReducer {

    fun onInitialized(state: CodexSessionState, response: InitializeResponse): CodexSessionState =
        state.copy(
            serverUserAgent = response.userAgent,
            codexHome = response.codexHome,
        )

    fun onThreadHydrated(
        state: CodexSessionState,
        thread: ThreadRecord,
        model: String? = null,
        modelProvider: String? = null,
        cwd: String? = null,
    ): CodexSessionState {
        val hydrated = mutableListOf<TranscriptItem>()
        for (turn in thread.turns) {
            val turnCompleted = turn.status != "inProgress"
            for (itemObj in turn.items) {
                parseItemObject(itemObj, completed = turnCompleted)?.let { hydrated.add(it) }
            }
        }
        val inFlight = thread.turns.lastOrNull()?.status == "inProgress"
        val rawStatus = thread.status?.let { elem ->
            (elem as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                ?: runCatching { elem.jsonPrimitive.contentOrNull }.getOrNull()
        } ?: if (inFlight) "active" else "idle"
        return state.copy(
            activeThreadId = thread.id,
            activeThreadName = thread.displayTitle,
            activeModel = model?.takeIf { it.isNotBlank() } ?: state.activeModel,
            activeModelProvider = modelProvider?.takeIf { it.isNotBlank() } ?: thread.modelProvider.ifBlank { state.activeModelProvider },
            activeCwd = cwd?.takeIf { it.isNotBlank() } ?: thread.cwd.ifBlank { state.activeCwd },
            turnInFlight = inFlight,
            threadStatus = rawStatus,
            isPersistentResting = rawStatus.equals("resting", ignoreCase = true) || rawStatus.equals("sleeping", ignoreCase = true),
            activeTurnId = thread.turns.lastOrNull()?.id,
            items = hydrated,
            latestDiff = null,
            diffStats = DiffLineStats(),
            plan = null,
            prediction = null,
            strictReviewRequired = false,
            lastErrorMessage = null,
        )
    }

    fun onNotification(state: CodexSessionState, notification: RpcMessage.Notification): CodexSessionState {
        val obj = notification.params as? JsonObject ?: return state
        return when (notification.method) {
            CodexMethods.NOTIFY_THREAD_STARTED -> {
                val threadObj = obj["thread"]?.jsonObject
                val id = threadObj?.get("id")?.jsonPrimitive?.contentOrNull ?: state.activeThreadId
                state.copy(activeThreadId = id)
            }

            CodexMethods.NOTIFY_THREAD_STATUS_CHANGED -> {
                val statusObj = obj["status"]
                val statusStr = (statusObj as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                    ?: runCatching { statusObj?.jsonPrimitive?.contentOrNull }.getOrNull()
                    ?: return state
                val resting = statusStr.equals("resting", ignoreCase = true) ||
                    statusStr.equals("sleeping", ignoreCase = true)
                state.copy(
                    threadStatus = statusStr,
                    isPersistentResting = resting,
                    turnInFlight = if (statusStr.equals("idle", ignoreCase = true) || resting) false else state.turnInFlight,
                )
            }

            CodexMethods.NOTIFY_THREAD_NAME_UPDATED -> {
                val name = obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: obj["threadName"]?.jsonPrimitive?.contentOrNull
                if (name != null) state.copy(activeThreadName = name) else state
            }

            CodexMethods.NOTIFY_THREAD_TOKEN_USAGE_UPDATED -> {
                val usageObj = obj["tokenUsage"] ?: obj["usage"] ?: obj
                val parsed = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(ThreadTokenUsage.serializer(), usageObj)
                }.getOrNull()
                if (parsed != null) state.copy(tokenUsage = parsed) else state
            }

            CodexMethods.NOTIFY_THREAD_GOAL_UPDATED -> {
                val goalObj = obj["goal"] ?: obj
                val parsed = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(ThreadGoal.serializer(), goalObj)
                }.getOrNull()
                if (parsed != null) state.copy(goal = parsed) else state
            }

            CodexMethods.NOTIFY_THREAD_GOAL_CLEARED -> {
                state.copy(goal = null)
            }

            CodexMethods.NOTIFY_THREAD_PREDICTION_UPDATED -> {
                val sourceTurnId = obj["sourceTurnId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val resultObj = obj["result"] as? JsonObject
                val text = resultObj?.get("text")?.jsonPrimitive?.contentOrNull?.trim()
                val nextPrediction = if (!text.isNullOrBlank()) {
                    ThreadPredictionState(sourceTurnId = sourceTurnId, text = text)
                } else {
                    null
                }
                state.copy(prediction = nextPrediction)
            }

            CodexMethods.NOTIFY_THREAD_READ_STATE_CHANGED -> {
                val threadId = obj["threadId"]?.jsonPrimitive?.contentOrNull ?: return state
                val rsElem = obj["readState"] ?: return state
                val parsed = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(ThreadReadState.serializer(), rsElem)
                }.getOrNull() ?: return state
                state.copy(readStateByThread = state.readStateByThread + (threadId to parsed))
            }

            CodexMethods.NOTIFY_TURN_STARTED -> {
                val turnId = obj["turn"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
                    ?: obj["turnId"]?.jsonPrimitive?.contentOrNull
                val now = notification.emittedAtMs ?: System.currentTimeMillis()
                state.copy(
                    activeTurnId = turnId,
                    turnInFlight = true,
                    threadStatus = "active",
                    isPersistentResting = false,
                    turnStartedAtMs = now,
                    prediction = null,
                    lastErrorMessage = null,
                )
            }

            CodexMethods.NOTIFY_TURN_COMPLETED -> {
                val now = notification.emittedAtMs ?: System.currentTimeMillis()
                val elapsed = state.turnStartedAtMs?.let { (now - it).coerceAtLeast(0L) }
                state.copy(
                    turnInFlight = false,
                    threadStatus = "idle",
                    lastTurnDurationMs = elapsed ?: state.lastTurnDurationMs,
                    turnStartedAtMs = null,
                )
            }

            CodexMethods.NOTIFY_TURN_DIFF_UPDATED -> {
                val diff = obj["diff"]?.jsonPrimitive?.contentOrNull
                state.copy(
                    latestDiff = diff,
                    diffStats = DiffLineStats.fromUnifiedDiff(diff),
                )
            }

            CodexMethods.NOTIFY_TURN_PLAN_UPDATED -> {
                val parsed = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(TurnPlanUpdate.serializer(), obj)
                }.getOrNull()
                if (parsed != null) state.copy(plan = parsed) else state
            }

            CodexMethods.NOTIFY_ITEM_STARTED -> {
                val itemObj = obj["item"]?.jsonObject ?: return state
                upsertItem(state, itemObj, completed = false)
            }

            CodexMethods.NOTIFY_ITEM_COMPLETED -> {
                val itemObj = obj["item"]?.jsonObject ?: return state
                upsertItem(state, itemObj, completed = true)
            }

            CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.AgentMessage)
            }

            CodexMethods.NOTIFY_PLAN_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.Plan)
            }

            CodexMethods.NOTIFY_REASONING_TEXT_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.Reasoning)
            }

            CodexMethods.NOTIFY_REASONING_SUMMARY_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.Reasoning, toSummary = true)
            }

            CodexMethods.NOTIFY_COMMAND_OUTPUT_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.CommandExecution)
            }

            CodexMethods.NOTIFY_FILE_CHANGE_OUTPUT_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.FileChange)
            }

            CodexMethods.NOTIFY_MCP_PROGRESS -> {
                val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: return state
                val message = obj["message"]?.jsonPrimitive?.contentOrNull ?: return state
                val mutable = state.items.toMutableList()
                val idx = mutable.indexOfFirst { it.id == itemId }
                if (idx >= 0) {
                    mutable[idx] = mutable[idx].copy(progressNotes = mutable[idx].progressNotes + message)
                    state.copy(items = mutable)
                } else {
                    state
                }
            }

            CodexMethods.NOTIFY_AUTO_APPROVAL_STARTED,
            CodexMethods.NOTIFY_AUTO_APPROVAL_COMPLETED -> {
                val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull
                    ?: obj["targetItemId"]?.jsonPrimitive?.contentOrNull
                    ?: return state
                val reviewObj = obj["review"]?.jsonObject ?: obj
                val info = AutoApprovalReviewInfo(
                    itemId = itemId,
                    status = reviewObj["status"]?.jsonPrimitive?.contentOrNull
                        ?: if (notification.method == CodexMethods.NOTIFY_AUTO_APPROVAL_STARTED) "inProgress" else "completed",
                    riskLevel = reviewObj["riskLevel"]?.jsonPrimitive?.contentOrNull,
                    rationale = reviewObj["rationale"]?.jsonPrimitive?.contentOrNull,
                )
                state.copy(autoReviews = state.autoReviews + (itemId to info))
            }

            CodexMethods.NOTIFY_STRICT_REVIEW_REQUIRED -> {
                state.copy(strictReviewRequired = true)
            }

            CodexMethods.ACCOUNT_UPDATED -> {
                val acctElem = obj["account"] ?: return state.copy(account = null)
                val acct = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(Account.serializer(), acctElem)
                }.getOrNull()
                state.copy(account = acct)
            }

            CodexMethods.ACCOUNT_RATE_LIMITS_UPDATED -> {
                val snapElem = obj["rateLimits"] ?: obj
                val snap = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(RateLimitSnapshot.serializer(), snapElem)
                }.getOrNull()
                if (snap != null) state.copy(rateLimits = snap) else state
            }

            CodexMethods.NOTIFY_MODEL_REROUTED -> {
                val toModel = obj["toModel"]?.jsonPrimitive?.contentOrNull
                if (toModel != null) state.copy(activeModel = toModel) else state
            }

            CodexMethods.NOTIFY_SERVER_REQUEST_RESOLVED -> {
                val rawId = obj["requestId"] ?: obj["id"] ?: return state
                val resolvedStr = rawId.jsonPrimitive.contentOrNull ?: return state
                state.copy(
                    pendingRequests = state.pendingRequests.filterNot { it.id.toString() == resolvedStr },
                )
            }

            CodexMethods.NOTIFY_WARNING,
            CodexMethods.NOTIFY_GUARDIAN_WARNING,
            CodexMethods.NOTIFY_CONFIG_WARNING -> {
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: obj["summary"]?.jsonPrimitive?.contentOrNull
                if (msg != null) state.copy(lastWarningMessage = msg) else state
            }

            CodexMethods.NOTIFY_ERROR -> {
                val msg = obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: "Unknown server error"
                state.copy(lastErrorMessage = msg)
            }

            else -> state
        }
    }

    fun onServerRequest(state: CodexSessionState, request: RpcMessage.Request): CodexSessionState {
        val pending = PendingServerRequest(
            id = request.id,
            kind = ServerRequestKind.fromMethod(request.method),
            method = request.method,
            params = request.params,
        )
        return state.copy(pendingRequests = state.pendingRequests + pending)
    }

    fun onServerRequestAnswered(state: CodexSessionState, id: RequestId): CodexSessionState =
        state.copy(pendingRequests = state.pendingRequests.filterNot { it.id == id })

    private fun upsertItem(
        state: CodexSessionState,
        itemObj: JsonObject,
        completed: Boolean,
    ): CodexSessionState {
        val parsed = parseItemObject(itemObj, completed) ?: return state
        val idx = state.items.indexOfFirst { it.id == parsed.id }
        val nextItem = if (idx >= 0) {
            val existing = state.items[idx]
            parsed.copy(
                type = if (parsed.type != ThreadItemType.Unknown) parsed.type else existing.type,
                text = parsed.text.ifEmpty { existing.text },
                summary = parsed.summary.ifEmpty { existing.summary },
                command = parsed.command ?: existing.command,
                cwd = parsed.cwd ?: existing.cwd,
                exitCode = parsed.exitCode ?: existing.exitCode,
                durationMs = parsed.durationMs ?: existing.durationMs,
                serverName = parsed.serverName ?: existing.serverName,
                toolName = parsed.toolName ?: existing.toolName,
                filePaths = parsed.filePaths.ifEmpty { existing.filePaths },
                progressNotes = existing.progressNotes,
            )
        } else {
            parsed
        }
        val mutable = state.items.toMutableList()
        if (idx >= 0) mutable[idx] = nextItem else mutable.add(nextItem)
        return state.copy(items = mutable)
    }

    private fun parseItemObject(itemObj: JsonObject, completed: Boolean): TranscriptItem? {
        val id = itemObj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val type = ThreadItemType.fromWire(itemObj["type"]?.jsonPrimitive?.contentOrNull)

        val text = when (type) {
            ThreadItemType.UserMessage -> extractUserMessageText(itemObj)
            ThreadItemType.Reasoning -> joinStringArray(itemObj["content"])
            ThreadItemType.CommandExecution -> itemObj["aggregatedOutput"]?.jsonPrimitive?.contentOrNull.orEmpty()
            ThreadItemType.WebSearch -> itemObj["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
            ThreadItemType.EnteredReviewMode,
            ThreadItemType.ExitedReviewMode -> itemObj["review"]?.jsonPrimitive?.contentOrNull.orEmpty()
            ThreadItemType.ImageView -> itemObj["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
            else -> itemObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }
        val summary = when (type) {
            ThreadItemType.Reasoning -> joinStringArray(itemObj["summary"])
            else -> ""
        }
        val filePaths = (itemObj["changes"] as? JsonArray)?.mapNotNull { ch ->
            (ch as? JsonObject)?.get("path")?.jsonPrimitive?.contentOrNull
        }.orEmpty()
        val status = itemObj["status"]?.jsonPrimitive?.contentOrNull
            ?: if (completed) "completed" else "inProgress"

        return TranscriptItem(
            id = id,
            type = type,
            text = text,
            summary = summary,
            status = status,
            completed = completed,
            command = itemObj["command"]?.jsonPrimitive?.contentOrNull,
            cwd = itemObj["cwd"]?.jsonPrimitive?.contentOrNull,
            exitCode = itemObj["exitCode"]?.jsonPrimitive?.intOrNull,
            durationMs = itemObj["durationMs"]?.jsonPrimitive?.longOrNull,
            serverName = itemObj["server"]?.jsonPrimitive?.contentOrNull,
            toolName = itemObj["tool"]?.jsonPrimitive?.contentOrNull
                ?: itemObj["name"]?.jsonPrimitive?.contentOrNull,
            filePaths = filePaths,
            rawPayload = itemObj,
        )
    }

    private fun extractUserMessageText(itemObj: JsonObject): String {
        val arr = itemObj["content"] as? JsonArray ?: return ""
        return arr.mapNotNull { elem ->
            val part = elem as? JsonObject ?: return@mapNotNull null
            when (part["type"]?.jsonPrimitive?.contentOrNull) {
                "text" -> part["text"]?.jsonPrimitive?.contentOrNull
                "skill" -> "$${part["name"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
                "mention" -> "@${part["name"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
                "image", "localImage" -> "[image]"
                else -> part["text"]?.jsonPrimitive?.contentOrNull
            }
        }.joinToString("\n")
    }

    private fun joinStringArray(elem: JsonElement?): String {
        val arr = elem as? JsonArray ?: return ""
        return arr.mapNotNull { it.jsonPrimitive.contentOrNull }.joinToString("\n")
    }

    private fun appendDelta(
        state: CodexSessionState,
        obj: JsonObject,
        fallbackType: ThreadItemType,
        toSummary: Boolean = false,
    ): CodexSessionState {
        val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: return state
        val delta = obj["delta"]?.jsonPrimitive?.contentOrNull ?: return state
        if (delta.isEmpty()) return state

        val idx = state.items.indexOfFirst { it.id == itemId }
        val mutable = state.items.toMutableList()
        if (idx >= 0) {
            val existing = mutable[idx]
            mutable[idx] = if (toSummary) {
                existing.copy(summary = existing.summary + delta)
            } else {
                existing.copy(text = existing.text + delta)
            }
        } else {
            mutable.add(
                TranscriptItem(
                    id = itemId,
                    type = fallbackType,
                    text = if (toSummary) "" else delta,
                    summary = if (toSummary) delta else "",
                    completed = false,
                ),
            )
        }
        return state.copy(items = mutable)
    }
}
