package app.codex.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Authoritative RPC method names verified against upstream `openai/codex` `rust-v0.177.4`
 * (`codex-rs/app-server-protocol/src/protocol/common.rs`).
 */
object CodexMethods {
    // --- Lifecycle & Handshake ---
    const val INITIALIZE = "initialize"
    const val INITIALIZED = "initialized"

    // --- Account & Auth ---
    const val ACCOUNT_READ = "account/read"
    const val ACCOUNT_LOGIN_START = "account/login/start"
    const val ACCOUNT_LOGIN_CANCEL = "account/login/cancel"
    const val ACCOUNT_LOGOUT = "account/logout"
    const val ACCOUNT_RATE_LIMITS_READ = "account/rateLimits/read"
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

    // --- Threads ---
    const val THREAD_START = "thread/start"
    const val THREAD_RESUME = "thread/resume"
    const val THREAD_FORK = "thread/fork"
    const val THREAD_LIST = "thread/list"
    const val THREAD_READ = "thread/read"
    const val THREAD_TURNS_LIST = "thread/turns/list"
    const val THREAD_ITEMS_READ = "thread/items/read"
    const val THREAD_ARCHIVE = "thread/archive"
    const val THREAD_UNARCHIVE = "thread/unarchive"
    const val THREAD_UNSUBSCRIBE = "thread/unsubscribe"
    const val THREAD_NAME_SET = "thread/name/set"
    const val THREAD_COMPACT_START = "thread/compact/start"
    const val THREAD_REVERT = "thread/revert"
    const val THREAD_CLEAN_BACKGROUND_TERMINALS = "thread/backgroundTerminals/clean"

    // --- Turns & Review ---
    const val TURN_START = "turn/start"
    const val TURN_STEER = "turn/steer"
    const val TURN_INTERRUPT = "turn/interrupt"
    const val REVIEW_START = "review/start"

    // --- Ecosystem (Skills, Plugins, MCP, Apps, Collaboration, FS, Exec) ---
    const val SKILLS_LIST = "skills/list"
    const val SKILLS_CONFIG_WRITE = "skills/config/write"
    const val PLUGIN_LIST = "plugin/list"
    const val PLUGIN_INSTALL = "plugin/install"
    const val PLUGIN_UNINSTALL = "plugin/uninstall"
    const val MCP_SERVER_STATUS_LIST = "mcpServerStatus/list"
    const val MCP_SERVER_RELOAD = "config/mcpServer/reload"
    const val MCP_SERVER_OAUTH_LOGIN = "mcpServer/oauth/login"
    const val APPS_LIST = "app/list"
    const val COLLABORATION_MODE_LIST = "collaborationMode/list"
    const val EXPERIMENTAL_FEATURE_LIST = "experimentalFeature/list"
    const val FUZZY_FILE_SEARCH = "fuzzyFileSearch"
    const val COMMAND_EXEC = "command/exec"
    const val FEEDBACK_UPLOAD = "feedback/upload"

    // --- Streaming Notifications ---
    const val NOTIFY_THREAD_STARTED = "thread/started"
    const val NOTIFY_THREAD_STATUS_CHANGED = "thread/status/changed"
    const val NOTIFY_THREAD_NAME_UPDATED = "thread/name/updated"
    const val NOTIFY_THREAD_TOKEN_USAGE_UPDATED = "thread/tokenUsage/updated"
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
    const val NOTIFY_MCP_PROGRESS = "item/mcpToolCall/progress"
    const val NOTIFY_SERVER_REQUEST_RESOLVED = "serverRequest/resolved"
    const val NOTIFY_ERROR = "error"

    // --- Server -> Client Interactive Requests (8 v2 + 2 legacy) ---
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
    val version: String = "2.0.0",
)

@Serializable
data class InitializeCapabilities(
    val requiredHumanApproval: Boolean = false,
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
 * Upstream `v2::SandboxPolicy` (`#[serde(tag = "type", rename_all = "camelCase")]`).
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
 * Upstream `v2::LoginAccountParams` (`#[serde(tag = "type")]`).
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
 * Exhaustive classification of all 19 upstream `v2::ThreadItemPayload` wire types
 * (`codex-rs/app-server-protocol/src/protocol/v2/item.rs`).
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
 * Exhaustive classification of all 8 v2 (+ 2 legacy) upstream `ServerRequest` methods.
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
    val activeTurnId: String? = null,
    val turnInFlight: Boolean = false,
    val latestDiff: String? = null,
    val items: List<TranscriptItem> = emptyList(),
    val pendingRequests: List<PendingServerRequest> = emptyList(),
    val lastErrorMessage: String? = null,
)

/**
 * Pure, unidirectional state reducer from Codex App Server notifications & server requests
 * into immutable [CodexSessionState]. Zero Android dependencies; unit-testable on plain JVM.
 */
object CodexStateReducer {

    fun onInitialized(state: CodexSessionState, response: InitializeResponse): CodexSessionState =
        state.copy(
            serverUserAgent = response.userAgent,
            codexHome = response.codexHome,
        )

    fun onNotification(state: CodexSessionState, notification: RpcMessage.Notification): CodexSessionState {
        val obj = notification.params as? JsonObject ?: return state
        return when (notification.method) {
            CodexMethods.NOTIFY_TURN_STARTED -> {
                val turnId = obj["turn"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
                    ?: obj["turnId"]?.jsonPrimitive?.contentOrNull
                state.copy(activeTurnId = turnId, turnInFlight = true, lastErrorMessage = null)
            }

            CodexMethods.NOTIFY_TURN_COMPLETED -> {
                state.copy(turnInFlight = false)
            }

            CodexMethods.NOTIFY_TURN_DIFF_UPDATED -> {
                val diff = obj["diff"]?.jsonPrimitive?.contentOrNull
                state.copy(latestDiff = diff)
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

            CodexMethods.NOTIFY_SERVER_REQUEST_RESOLVED -> {
                val rawId = obj["requestId"] ?: obj["id"] ?: return state
                val resolvedStr = rawId.jsonPrimitive.contentOrNull ?: return state
                state.copy(
                    pendingRequests = state.pendingRequests.filterNot { it.id.toString() == resolvedStr },
                )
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
        val id = itemObj["id"]?.jsonPrimitive?.contentOrNull ?: return state
        val type = ThreadItemType.fromWire(itemObj["type"]?.jsonPrimitive?.contentOrNull)
        val text = itemObj["text"]?.jsonPrimitive?.contentOrNull
            ?: itemObj["aggregatedOutput"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val status = itemObj["status"]?.jsonPrimitive?.contentOrNull
            ?: if (completed) "completed" else "inProgress"

        val idx = state.items.indexOfFirst { it.id == id }
        val nextItem = if (idx >= 0) {
            val existing = state.items[idx]
            existing.copy(
                type = if (type != ThreadItemType.Unknown) type else existing.type,
                text = if (text.isNotEmpty() || completed) text.ifEmpty { existing.text } else existing.text,
                status = status,
                completed = completed,
                rawPayload = itemObj,
            )
        } else {
            TranscriptItem(
                id = id,
                type = type,
                text = text,
                status = status,
                completed = completed,
                rawPayload = itemObj,
            )
        }
        val mutable = state.items.toMutableList()
        if (idx >= 0) mutable[idx] = nextItem else mutable.add(nextItem)
        return state.copy(items = mutable)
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
