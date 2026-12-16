package app.codex.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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

    // --- User Verification (Biometric / Hardware Key Signing) ---
    const val USER_VERIFICATION_STATUS = "userVerification/status"
    const val USER_VERIFICATION_ENROLL = "userVerification/enroll"
    const val USER_VERIFICATION_DELETE = "userVerification/delete"
    const val USER_VERIFICATION_VERIFY = "userVerification/verify"
    const val USER_VERIFICATION_CANCEL = "userVerification/cancel"

    // --- Account, Sessions, Quotas & Auth ---
    const val ACCOUNT_READ = "account/read"
    const val ACCOUNT_LOGIN_START = "account/login/start"
    const val ACCOUNT_LOGIN_CANCEL = "account/login/cancel"
    const val ACCOUNT_LOGOUT = "account/logout"
    const val ACCOUNT_SESSIONS_LIST = "accountSession/list"
    const val ACCOUNT_SESSIONS_SWITCH = "accountSession/switch"
    const val ACCOUNT_SECURITY_SETUP_READ = "account/securitySetup/read"
    const val ACCOUNT_RATE_LIMITS_READ = "account/rateLimits/read"
    const val ACCOUNT_RATE_LIMIT_RESET_CREDIT_CONSUME = "account/rateLimitResetCredit/consume"
    const val ACCOUNT_USAGE_READ = "account/usage/read"
    const val ACCOUNT_VOICE_SETTINGS_READ = "account/voiceSettings/read"
    const val ACCOUNT_VOICE_SETTINGS_WRITE = "account/voiceSettings/write"
    const val ACCOUNT_WORKSPACE_MESSAGES_READ = "account/workspaceMessages/read"
    const val ACCOUNT_SEND_ADD_CREDITS_NUDGE_EMAIL = "account/sendAddCreditsNudgeEmail"
    const val ACCOUNT_GATEWAY_OAUTH_READ = "account/gatewayOAuth/read"
    const val ACCOUNT_GATEWAY_OAUTH_LOGIN = "account/gatewayOAuth/login"
    const val ACCOUNT_GATEWAY_OAUTH_CANCEL = "account/gatewayOAuth/cancel"
    const val ACCOUNT_BEDROCK_DISCOVER = "account/bedrock/discover"
    const val ACCOUNT_BEDROCK_SETUP = "account/bedrock/setup"
    const val ACCOUNT_BEDROCK_CHECK_GOVCLOUD = "account/bedrock/checkGovCloudRequirements"
    const val ACCOUNT_GCP_SETUP = "account/gcp/setup"
    const val GET_AUTH_STATUS = "getAuthStatus"
    const val ACCOUNT_UPDATED = "account/updated"
    const val ACCOUNT_GATEWAY_OAUTH_CHANGED = "account/gatewayOAuth/changed"
    const val ACCOUNT_LOGIN_COMPLETED = "account/login/completed"
    const val ACCOUNT_RATE_LIMITS_UPDATED = "account/rateLimits/updated"

    // --- Models & Native Providers ---
    const val MODEL_LIST = "model/list"
    const val MODEL_PROVIDER_LIST = "modelProvider/list"
    const val MODEL_PROVIDER_CONFIG_WRITE = "modelProvider/config/write"
    const val MODEL_PROVIDER_DEFAULT_SET = "modelProvider/default/set"
    const val MODEL_PROVIDER_CAPABILITIES_READ = "modelProvider/capabilities/read"

    // --- Config & Permissions ---
    const val CONFIG_READ = "config/read"
    const val CONFIG_VALUE_WRITE = "config/value/write"
    const val CONFIG_BATCH_WRITE = "config/batchWrite"
    const val CONFIG_REQUIREMENTS_READ = "configRequirements/read"
    const val PERMISSION_PROFILE_LIST = "permissionProfile/list"

    // --- Projects & Thread Sections ---
    const val PROJECT_LIST = "project/list"
    const val PROJECT_READ = "project/read"
    const val PROJECT_CREATE = "project/create"
    const val PROJECT_IMPORT = "project/import"
    const val PROJECT_UPDATE = "project/update"
    const val PROJECT_MOVE = "project/move"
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
    const val THREAD_SAMPLE = "thread/sample"
    const val THREAD_SAMPLE_CANCEL = "thread/sample/cancel"
    const val THREAD_LIST = "thread/list"
    const val THREAD_LOADED_LIST = "thread/loaded/list"
    const val THREAD_READ = "thread/read"
    const val THREAD_TURNS_LIST = "thread/turns/list"
    const val THREAD_METADATA_LIST = "thread/metadata/list"
    const val THREAD_ITEMS_LIST = "thread/items/list"
    const val THREAD_ITEMS_READ = "thread/items/read"
    const val THREAD_TIMELINE_LIST = "thread/timeline/list"
    const val THREAD_SEARCH = "thread/search"
    const val THREAD_SEARCH_CANCEL = "thread/search/cancel"
    const val THREAD_SEARCH_STREAM = "thread/search/stream"
    const val THREAD_SEARCH_STREAM_CANCEL = "thread/search/stream/cancel"
    const val THREAD_SEARCH_OCCURRENCES = "thread/searchOccurrences"
    const val THREAD_ARCHIVE = "thread/archive"
    const val THREAD_UNARCHIVE = "thread/unarchive"
    const val THREAD_DELETE = "thread/delete"
    const val THREAD_UNSUBSCRIBE = "thread/unsubscribe"
    const val THREAD_INCREMENT_ELICITATION = "thread/increment_elicitation"
    const val THREAD_DECREMENT_ELICITATION = "thread/decrement_elicitation"
    const val THREAD_NAME_SET = "thread/name/set"
    const val THREAD_METADATA_UPDATE = "thread/metadata/update"
    const val THREAD_SETTINGS_UPDATE = "thread/settings/update"
    const val THREAD_READ_STATE_UPDATE = "thread/readState/update"
    const val THREAD_ATTACHMENT_ADD = "thread/attachment/add"
    const val THREAD_ATTACHMENT_LIST = "thread/attachment/list"
    const val THREAD_ATTACHMENT_OWNER_LIST = "thread/attachmentOwner/list"
    const val THREAD_ATTACHMENT_REMOVE = "thread/attachment/remove"
    const val THREAD_ENVIRONMENT_ATTACH = "thread/environment/attach"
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
    const val THREAD_GUARDIAN_REVIEW = "thread/guardianReview"
    const val THREAD_INJECT_ITEMS = "thread/inject_items"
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
    const val ROLLOUT_COMPRESS = "rollout/compress"
    const val GET_CONVERSATION_SUMMARY = "getConversationSummary"

    // --- Realtime Voice ---
    const val THREAD_REALTIME_START = "thread/realtime/start"
    const val THREAD_REALTIME_APPEND_AUDIO = "thread/realtime/appendAudio"
    const val THREAD_REALTIME_APPEND_TEXT = "thread/realtime/appendText"
    const val THREAD_REALTIME_APPEND_SPEECH = "thread/realtime/appendSpeech"
    const val THREAD_REALTIME_STOP = "thread/realtime/stop"
    const val THREAD_REALTIME_LIST = "thread/realtime/list"
    const val THREAD_REALTIME_LIST_VOICES = "thread/realtime/listVoices"

    // --- Turns & Review ---
    const val TURN_START = "turn/start"
    const val TURN_SETTINGS_UPDATE = "turn/settings/update"
    const val TURN_STEER = "turn/steer"
    const val TURN_INTERRUPT = "turn/interrupt"
    const val REVIEW_START = "review/start"

    // --- Ecosystem (Skills, Plugins, Marketplaces, MCP, Apps, Hooks, Collab, Remote Control) ---
    const val SKILLS_LIST = "skills/list"
    const val SKILLS_EXTRA_ROOTS_SET = "skills/extraRoots/set"
    const val SKILLS_CONFIG_WRITE = "skills/config/write"
    const val PLUGIN_LIST = "plugin/list"
    const val PLUGIN_INSTALLED = "plugin/installed"
    const val PLUGIN_SEARCH = "plugin/search"
    const val PLUGIN_READ = "plugin/read"
    const val PLUGIN_RECONCILE = "plugin/reconcile"
    const val PLUGIN_SKILL_READ = "plugin/skill/read"
    const val PLUGIN_INSTALL = "plugin/install"
    const val PLUGIN_UNINSTALL = "plugin/uninstall"
    const val PLUGIN_SHARE_SAVE = "plugin/share/save"
    const val PLUGIN_SHARE_UPDATE_TARGETS = "plugin/share/updateTargets"
    const val PLUGIN_SHARE_LIST = "plugin/share/list"
    const val PLUGIN_SHARE_CHECKOUT = "plugin/share/checkout"
    const val PLUGIN_SHARE_DELETE = "plugin/share/delete"
    const val MARKETPLACE_ADD = "marketplace/add"
    const val MARKETPLACE_REMOVE = "marketplace/remove"
    const val MARKETPLACE_UPGRADE = "marketplace/upgrade"
    const val MCP_SERVER_STATUS_LIST = "mcpServerStatus/list"
    const val MCP_SERVER_RELOAD = "config/mcpServer/reload"
    const val MCP_SERVER_OAUTH_LOGIN = "mcpServer/oauth/login"
    const val MCP_SERVER_RESOURCE_READ = "mcpServer/resource/read"
    const val MCP_SERVER_EVENT_STREAM_START = "mcpServer/event/stream/start"
    const val MCP_SERVER_EVENT_STREAM_STOP = "mcpServer/event/stream/stop"
    const val MCP_SERVER_TOOL_CALL = "mcpServer/tool/call"
    const val APPS_LIST = "app/list"
    const val APPS_INSTALLED = "app/installed"
    const val APPS_READ = "app/read"
    const val HOOKS_LIST = "hooks/list"
    const val COLLABORATION_MODE_LIST = "collaborationMode/list"
    const val EXPERIMENTAL_FEATURE_LIST = "experimentalFeature/list"
    const val EXPERIMENTAL_FEATURE_ENABLEMENT_SET = "experimentalFeature/enablement/set"
    const val EXTERNAL_AGENT_CONFIG_DETECT = "externalAgentConfig/detect"
    const val EXTERNAL_AGENT_CONFIG_IMPORT = "externalAgentConfig/import"
    const val EXTERNAL_AGENT_CONFIG_RECORD_HISTORY = "externalAgentConfig/import/recordHistory"
    const val EXTERNAL_AGENT_CONFIG_READ_HISTORIES = "externalAgentConfig/import/readHistories"
    const val REMOTE_CONTROL_STATUS_READ = "remoteControl/status/read"
    const val REMOTE_CONTROL_ENABLE = "remoteControl/enable"
    const val REMOTE_CONTROL_DISABLE = "remoteControl/disable"
    const val REMOTE_CONTROL_PAIRING_START = "remoteControl/pairing/start"
    const val REMOTE_CONTROL_PAIRING_STATUS = "remoteControl/pairing/status"
    const val REMOTE_CONTROL_CLIENT_LIST = "remoteControl/client/list"
    const val REMOTE_CONTROL_CLIENT_REVOKE = "remoteControl/client/revoke"

    // --- Workspace, FS, Git, Environments, Processes & Feedback ---
    const val FUZZY_FILE_SEARCH = "fuzzyFileSearch"
    const val FUZZY_FILE_SEARCH_SESSION_START = "fuzzyFileSearch/sessionStart"
    const val FUZZY_FILE_SEARCH_SESSION_UPDATE = "fuzzyFileSearch/sessionUpdate"
    const val FUZZY_FILE_SEARCH_SESSION_STOP = "fuzzyFileSearch/sessionStop"
    const val GIT_DIFF_TO_REMOTE = "gitDiffToRemote"
    const val FS_READ_FILE = "fs/readFile"
    const val FS_WRITE_FILE = "fs/writeFile"
    const val FS_READ_DIRECTORY = "fs/readDirectory"
    const val FS_CREATE_DIRECTORY = "fs/createDirectory"
    const val FS_CREATE_UNIQUE_DIRECTORY = "fs/createUniqueDirectory"
    const val FS_REMOVE = "fs/remove"
    const val FS_COPY = "fs/copy"
    const val FS_GET_METADATA = "fs/getMetadata"
    const val FS_WATCH = "fs/watch"
    const val FS_UNWATCH = "fs/unwatch"
    const val COMMAND_EXEC = "command/exec"
    const val COMMAND_EXEC_WRITE = "command/exec/write"
    const val COMMAND_EXEC_TERMINATE = "command/exec/terminate"
    const val COMMAND_EXEC_RESIZE = "command/exec/resize"
    const val PROCESS_SPAWN = "process/spawn"
    const val PROCESS_WRITE_STDIN = "process/writeStdin"
    const val PROCESS_KILL = "process/kill"
    const val PROCESS_RESIZE_PTY = "process/resizePty"
    const val ENVIRONMENT_ADD = "environment/add"
    const val ENVIRONMENT_INFO = "environment/info"
    const val ENVIRONMENT_STATUS = "environment/status"
    const val FEEDBACK_UPLOAD = "feedback/upload"
    const val FEEDBACK_SAVE = "feedback/save"

    // --- Streaming & Lifecycle Notifications (all upstream v2 notifications) ---
    const val NOTIFY_THREAD_STARTED = "thread/started"
    const val NOTIFY_THREAD_STATUS_CHANGED = "thread/status/changed"
    const val NOTIFY_THREAD_NAME_UPDATED = "thread/name/updated"
    const val NOTIFY_THREAD_ARCHIVED = "thread/archived"
    const val NOTIFY_THREAD_UNARCHIVED = "thread/unarchived"
    const val NOTIFY_THREAD_DELETED = "thread/deleted"
    const val NOTIFY_THREAD_CLOSED = "thread/closed"
    const val NOTIFY_THREAD_REVERTED = "thread/reverted"
    const val NOTIFY_THREAD_SECTION_CHANGED = "thread/section/changed"
    const val NOTIFY_THREAD_PROJECT_UPDATED = "thread/project/updated"
    const val NOTIFY_THREAD_ATTACHMENT_UPDATED = "thread/attachment/updated"
    const val NOTIFY_THREAD_SETTINGS_UPDATED = "thread/settings/updated"
    const val NOTIFY_THREAD_TOKEN_USAGE_UPDATED = "thread/tokenUsage/updated"
    const val NOTIFY_THREAD_SAMPLE_TEXT_DELTA = "thread/sample/textDelta"
    const val NOTIFY_THREAD_COMPACTED = "thread/compacted"
    const val NOTIFY_THREAD_QUEUE_CHANGED = "thread/queue/changed"
    const val NOTIFY_THREAD_GOAL_UPDATED = "thread/goal/updated"
    const val NOTIFY_THREAD_GOAL_CLEARED = "thread/goal/cleared"
    const val NOTIFY_THREAD_PREDICTION_UPDATED = "thread/prediction/updated"
    const val NOTIFY_THREAD_READ_STATE_CHANGED = "thread/readState/changed"
    const val NOTIFY_THREAD_SEARCH_PARTIAL = "thread/search/partial"
    const val NOTIFY_THREAD_ENV_CONNECTED = "thread/environment/connected"
    const val NOTIFY_THREAD_ENV_DISCONNECTED = "thread/environment/disconnected"
    const val NOTIFY_PROJECT_CHANGED = "project/changed"
    const val NOTIFY_TURN_STARTED = "turn/started"
    const val NOTIFY_TURN_COMPLETED = "turn/completed"
    const val NOTIFY_TURN_DIFF_UPDATED = "turn/diff/updated"
    const val NOTIFY_TURN_PLAN_UPDATED = "turn/plan/updated"
    const val NOTIFY_TURN_MODERATION_METADATA = "turn/moderationMetadata"
    const val NOTIFY_HOOK_STARTED = "hook/started"
    const val NOTIFY_HOOK_COMPLETED = "hook/completed"
    const val NOTIFY_ITEM_STARTED = "item/started"
    const val NOTIFY_ITEM_COMPLETED = "item/completed"
    const val NOTIFY_RAW_RESPONSE_ITEM_COMPLETED = "rawResponseItem/completed"
    const val NOTIFY_RAW_RESPONSE_COMPLETED = "rawResponse/completed"
    const val NOTIFY_AGENT_MESSAGE_DELTA = "item/agentMessage/delta"
    const val NOTIFY_PLAN_DELTA = "item/plan/delta"
    const val NOTIFY_REASONING_SUMMARY_DELTA = "item/reasoning/summaryTextDelta"
    const val NOTIFY_REASONING_SUMMARY_PART_ADDED = "item/reasoning/summaryPartAdded"
    const val NOTIFY_REASONING_TEXT_DELTA = "item/reasoning/textDelta"
    const val NOTIFY_COMMAND_OUTPUT_DELTA = "item/commandExecution/outputDelta"
    const val NOTIFY_TERMINAL_INTERACTION = "item/commandExecution/terminalInteraction"
    const val NOTIFY_FILE_CHANGE_OUTPUT_DELTA = "item/fileChange/outputDelta"
    const val NOTIFY_FILE_CHANGE_PATCH_UPDATED = "item/fileChange/patchUpdated"
    const val NOTIFY_MCP_PROGRESS = "item/mcpToolCall/progress"
    const val NOTIFY_MCP_OAUTH_LOGIN_COMPLETED = "mcpServer/oauthLogin/completed"
    const val NOTIFY_MCP_STARTUP_STATUS_UPDATED = "mcpServer/startupStatus/updated"
    const val NOTIFY_MCP_EVENT_STREAM = "mcpServer/event/stream/notification"
    const val NOTIFY_AUTO_APPROVAL_STARTED = "item/autoApprovalReview/started"
    const val NOTIFY_AUTO_APPROVAL_COMPLETED = "item/autoApprovalReview/completed"
    const val NOTIFY_STRICT_REVIEW_REQUIRED = "autoApprovalReview/strictReviewRequired"
    const val NOTIFY_SKILLS_CHANGED = "skills/changed"
    const val NOTIFY_APP_LIST_UPDATED = "app/list/updated"
    const val NOTIFY_REMOTE_CONTROL_STATUS_CHANGED = "remoteControl/status/changed"
    const val NOTIFY_EXTERNAL_AGENT_IMPORT_PROGRESS = "externalAgentConfig/import/progress"
    const val NOTIFY_EXTERNAL_AGENT_IMPORT_COMPLETED = "externalAgentConfig/import/completed"
    const val NOTIFY_FS_CHANGED = "fs/changed"
    const val NOTIFY_FUZZY_SEARCH_SESSION_UPDATED = "fuzzyFileSearch/sessionUpdated"
    const val NOTIFY_FUZZY_SEARCH_SESSION_COMPLETED = "fuzzyFileSearch/sessionCompleted"
    const val NOTIFY_COMMAND_EXEC_OUTPUT_DELTA = "command/exec/outputDelta"
    const val NOTIFY_PROCESS_OUTPUT_DELTA = "process/outputDelta"
    const val NOTIFY_PROCESS_EXITED = "process/exited"
    const val NOTIFY_MODEL_REROUTED = "model/rerouted"
    const val NOTIFY_MODEL_VERIFICATION = "model/verification"
    const val NOTIFY_MODEL_SAFETY_BUFFERING_UPDATED = "model/safetyBuffering/updated"
    const val NOTIFY_AUTH_RECOVERY_STARTED = "modelProvider/authRecoveryStarted"
    const val NOTIFY_AUTH_RECOVERY_COMPLETED = "modelProvider/authRecoveryCompleted"
    const val NOTIFY_SERVER_REQUEST_RESOLVED = "serverRequest/resolved"
    const val NOTIFY_WARNING = "warning"
    const val NOTIFY_GUARDIAN_WARNING = "guardianWarning"
    const val NOTIFY_DEPRECATION_NOTICE = "deprecationNotice"
    const val NOTIFY_CONFIG_WARNING = "configWarning"
    const val NOTIFY_ERROR = "error"
    const val NOTIFY_REALTIME_STARTED = "thread/realtime/started"
    const val NOTIFY_REALTIME_ITEM_ADDED = "thread/realtime/itemAdded"
    const val NOTIFY_REALTIME_ITEM_STARTED = "thread/realtime/item/started"
    const val NOTIFY_REALTIME_ITEM_TRANSCRIPT_DELTA = "thread/realtime/item/transcript/delta"
    const val NOTIFY_REALTIME_ITEM_COMPLETED = "thread/realtime/item/completed"
    const val NOTIFY_REALTIME_TRANSCRIPT_DELTA = "thread/realtime/transcript/delta"
    const val NOTIFY_REALTIME_TRANSCRIPT_DONE = "thread/realtime/transcript/done"
    const val NOTIFY_REALTIME_OUTPUT_AUDIO_DELTA = "thread/realtime/outputAudio/delta"
    const val NOTIFY_REALTIME_SDP = "thread/realtime/sdp"
    const val NOTIFY_REALTIME_ERROR = "thread/realtime/error"
    const val NOTIFY_REALTIME_CLOSED = "thread/realtime/closed"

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
    val explicitGatewayOauth: Boolean = true,
    val experimentalApi: Boolean = true,
    val requestAttestation: Boolean = false,
    val mcpServerOpenaiFormElicitation: Boolean = true,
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
    val turnId: String? = null,
    val text: String = "",
    val summary: String = "",
    val reasoningSummaryParts: List<String> = emptyList(),
    val status: String = "inProgress",
    val completed: Boolean = false,
    val startedAtMs: Long? = null,
    val completedAtMs: Long? = null,
    val command: String? = null,
    val cwd: String? = null,
    val processId: String? = null,
    val commandSource: String? = null,
    val commandActions: List<CommandActionInfo> = emptyList(),
    val terminalInputs: List<String> = emptyList(),
    val exitCode: Int? = null,
    val durationMs: Long? = null,
    val serverName: String? = null,
    val toolName: String? = null,
    val appName: String? = null,
    val actionName: String? = null,
    val readOnlyHint: Boolean? = null,
    val argumentsJson: JsonElement? = null,
    val errorMessage: String? = null,
    val filePaths: List<String> = emptyList(),
    val fileChanges: List<FileChangeEntry> = emptyList(),
    val progressNotes: List<String> = emptyList(),
    val webSearchAction: WebSearchActionInfo? = null,
    val webSearchResults: List<WebSearchResultLink> = emptyList(),
    val agentStates: List<CollabAgentStateEntry> = emptyList(),
    val subAgentThreadId: String? = null,
    val subAgentPath: String? = null,
    val subAgentModel: String? = null,
    val subAgentTool: String? = null,
    val subAgentActivityKind: String? = null,
    val subAgentPrompt: String? = null,
    val subAgentReasoningEffort: String? = null,
    val subAgentReceiverIds: List<String> = emptyList(),
    val attachments: List<UserMessageAttachment> = emptyList(),
    val memoryCitations: List<MemoryCitationEntry> = emptyList(),
    val followUpQuestions: List<AsyncFollowUpQuestion> = emptyList(),
    val phase: String? = null,
    val imageData: String? = null,
    val savedImagePath: String? = null,
    val imageFailure: String? = null,
    val rawPayload: JsonObject = JsonObject(emptyMap()),
) {
    val computedDurationMs: Long?
        get() = durationMs ?: if (startedAtMs != null && completedAtMs != null && completedAtMs >= startedAtMs) {
            completedAtMs - startedAtMs
        } else {
            null
        }
}

data class PendingServerRequest(
    val id: RequestId,
    val kind: ServerRequestKind,
    val method: String,
    val params: JsonElement?,
)

data class McpServerEventRecord(
    val serverName: String,
    val eventType: String,
    val summary: String,
    val timestampMs: Long,
)

data class CodexSessionState(
    val serverUserAgent: String? = null,
    val codexHome: String? = null,
    val activeThreadId: String? = null,
    val activeThreadName: String? = null,
    val activeParentThreadId: String? = null,
    val activeAgentNickname: String? = null,
    val activeAgentRole: String? = null,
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
    val threadStatusByThread: Map<String, String> = emptyMap(),
    val strictReviewRequired: Boolean = false,
    val tokenUsage: ThreadTokenUsage? = null,
    val accountChecked: Boolean = false,
    val requiresOpenaiAuth: Boolean = false,
    val account: Account? = null,
    val accountRefreshEpoch: Long = 0L,
    val gatewayOAuthEpoch: Long = 0L,
    val rateLimits: RateLimitSnapshot? = null,
    val autoReviews: Map<String, AutoApprovalReviewInfo> = emptyMap(),
    val activeHooks: Map<String, HookRunSummary> = emptyMap(),
    val safetyBuffering: SafetyBufferingInfo? = null,
    val authRecoveryMessage: String? = null,
    val realtimeSession: RealtimeSessionState? = null,
    val remoteControlStatus: RemoteControlStatus? = null,
    val items: List<TranscriptItem> = emptyList(),
    val pendingRequests: List<PendingServerRequest> = emptyList(),
    val turnsBackwardsCursor: String? = null,
    val sidebarRefreshEpoch: Long = 0L,
    val ecosystemRefreshEpoch: Long = 0L,
    val fsRefreshEpoch: Long = 0L,
    val threadAttachmentsEpoch: Long = 0L,
    val threadReloadEpoch: Long = 0L,
    val sampleStreamText: String? = null,
    val environmentConnected: Boolean? = null,
    val environmentStatusDetail: String? = null,
    val moderationNotice: String? = null,
    val rawResponseCompletedCount: Long = 0L,
    val lastRawResponseSummary: String? = null,
    val mcpEventLog: List<McpServerEventRecord> = emptyList(),
    val fuzzySearchSessionId: String? = null,
    val fuzzySearchMatches: List<FuzzyFileSearchResult> = emptyList(),
    val fuzzySearchCompleted: Boolean = false,
    val processOutputById: Map<String, String> = emptyMap(),
    val processExitCodeById: Map<String, Int> = emptyMap(),
    val externalImportProgressMessage: String? = null,
    val transientRetryMessage: String? = null,
    val lastWarningMessage: String? = null,
    val lastErrorMessage: String? = null,
    val streamRevision: Long = 0L,
) {
    val isActiveThreadSubAgent: Boolean
        get() = !activeParentThreadId.isNullOrBlank() ||
            !activeAgentRole.isNullOrBlank() ||
            !activeAgentNickname.isNullOrBlank()
}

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
        turnsBackwardsCursor: String? = null,
    ): CodexSessionState {
        val inFlight = thread.turns.lastOrNull()?.status == "inProgress"
        val rawStatus = thread.status?.let { elem ->
            (elem as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                ?: runCatching { elem.jsonPrimitive.contentOrNull }.getOrNull()
        } ?: if (inFlight) "active" else "idle"
        val hydrated = mutableListOf<TranscriptItem>()
        val lastTurnIndex = thread.turns.lastIndex
        thread.turns.forEachIndexed { idx, turn ->
            val turnCompleted = !inFlight || idx < lastTurnIndex || turn.status != "inProgress"
            for (itemObj in turn.items) {
                parseItemObject(itemObj, completed = turnCompleted, turnId = turn.id)?.let { hydrated.add(it) }
            }
        }
        return state.copy(
            activeThreadId = thread.id,
            activeThreadName = thread.displayTitle,
            activeParentThreadId = thread.parentThreadId?.takeIf { it.isNotBlank() },
            activeAgentNickname = thread.agentNickname?.takeIf { it.isNotBlank() },
            activeAgentRole = thread.agentRole?.takeIf { it.isNotBlank() },
            activeModel = model?.takeIf { it.isNotBlank() } ?: thread.model?.takeIf { it.isNotBlank() } ?: state.activeModel,
            activeModelProvider = modelProvider?.takeIf { it.isNotBlank() } ?: thread.modelProvider.ifBlank { state.activeModelProvider },
            activeCwd = cwd?.takeIf { it.isNotBlank() } ?: thread.cwd.ifBlank { state.activeCwd },
            turnInFlight = inFlight,
            threadStatus = rawStatus,
            isPersistentResting = rawStatus.equals("resting", ignoreCase = true) || rawStatus.equals("sleeping", ignoreCase = true),
            activeTurnId = thread.turns.lastOrNull()?.id,
            items = hydrated,
            turnsBackwardsCursor = turnsBackwardsCursor,
            latestDiff = null,
            diffStats = DiffLineStats(),
            plan = null,
            prediction = null,
            activeHooks = emptyMap(),
            safetyBuffering = null,
            authRecoveryMessage = null,
            strictReviewRequired = false,
            transientRetryMessage = null,
            lastErrorMessage = null,
            streamRevision = state.streamRevision + 1L,
        )
    }

    /** Prepend older paginated turns (returned by `thread/turns/list`) without duplicating items. */
    fun prependTurns(
        state: CodexSessionState,
        olderTurns: List<TurnRecord>,
        nextBackwardsCursor: String?,
    ): CodexSessionState {
        if (olderTurns.isEmpty()) return state.copy(turnsBackwardsCursor = nextBackwardsCursor)
        val existingIds = state.items.mapTo(HashSet()) { it.id }
        val prepended = mutableListOf<TranscriptItem>()
        for (turn in olderTurns) {
            val turnCompleted = turn.status != "inProgress"
            for (itemObj in turn.items) {
                val parsed = parseItemObject(itemObj, completed = turnCompleted, turnId = turn.id) ?: continue
                if (existingIds.add(parsed.id)) {
                    prepended.add(parsed)
                }
            }
        }
        return state.copy(
            items = prepended + state.items,
            turnsBackwardsCursor = nextBackwardsCursor,
            streamRevision = state.streamRevision + 1L,
        )
    }

    private val GLOBAL_NOTIFICATIONS = setOf(
        CodexMethods.NOTIFY_THREAD_STARTED,
        CodexMethods.NOTIFY_THREAD_STATUS_CHANGED,
        CodexMethods.NOTIFY_THREAD_ARCHIVED,
        CodexMethods.NOTIFY_THREAD_UNARCHIVED,
        CodexMethods.NOTIFY_THREAD_DELETED,
        CodexMethods.NOTIFY_THREAD_CLOSED,
        CodexMethods.NOTIFY_THREAD_SECTION_CHANGED,
        CodexMethods.NOTIFY_THREAD_PROJECT_UPDATED,
        CodexMethods.NOTIFY_THREAD_READ_STATE_CHANGED,
        CodexMethods.NOTIFY_PROJECT_CHANGED,
        CodexMethods.ACCOUNT_UPDATED,
        CodexMethods.ACCOUNT_GATEWAY_OAUTH_CHANGED,
        CodexMethods.ACCOUNT_LOGIN_COMPLETED,
        CodexMethods.ACCOUNT_RATE_LIMITS_UPDATED,
        CodexMethods.NOTIFY_SKILLS_CHANGED,
        CodexMethods.NOTIFY_APP_LIST_UPDATED,
        CodexMethods.NOTIFY_REMOTE_CONTROL_STATUS_CHANGED,
        CodexMethods.NOTIFY_MCP_STARTUP_STATUS_UPDATED,
        CodexMethods.NOTIFY_MCP_OAUTH_LOGIN_COMPLETED,
        CodexMethods.NOTIFY_MCP_EVENT_STREAM,
        CodexMethods.NOTIFY_SERVER_REQUEST_RESOLVED,
        CodexMethods.NOTIFY_FS_CHANGED,
        CodexMethods.NOTIFY_FUZZY_SEARCH_SESSION_UPDATED,
        CodexMethods.NOTIFY_FUZZY_SEARCH_SESSION_COMPLETED,
        CodexMethods.NOTIFY_COMMAND_EXEC_OUTPUT_DELTA,
        CodexMethods.NOTIFY_PROCESS_OUTPUT_DELTA,
        CodexMethods.NOTIFY_PROCESS_EXITED,
        CodexMethods.NOTIFY_EXTERNAL_AGENT_IMPORT_PROGRESS,
        CodexMethods.NOTIFY_EXTERNAL_AGENT_IMPORT_COMPLETED,
        CodexMethods.NOTIFY_MODEL_VERIFICATION,
        CodexMethods.NOTIFY_WARNING,
        CodexMethods.NOTIFY_GUARDIAN_WARNING,
        CodexMethods.NOTIFY_DEPRECATION_NOTICE,
        CodexMethods.NOTIFY_CONFIG_WARNING,
    )

    /**
     * Reduce a burst of already-received notifications in a single immutable pass (zero time-throttling).
     * Consecutive text deltas targeting the same item coalesce into a single StringBuilder/list copy.
     */
    fun onNotificationsBatch(
        initialState: CodexSessionState,
        notifications: List<RpcMessage.Notification>,
    ): CodexSessionState {
        if (notifications.isEmpty()) return initialState
        if (notifications.size == 1) return onNotification(initialState, notifications[0])

        var current = initialState
        var i = 0
        while (i < notifications.size) {
            val n = notifications[i]
            val coalesced = tryCoalesceDeltaRun(current, notifications, i)
            if (coalesced != null) {
                current = coalesced.first
                i = coalesced.second
            } else {
                current = onNotification(current, n)
                i++
            }
        }
        return current
    }

    private fun tryCoalesceDeltaRun(
        state: CodexSessionState,
        notifications: List<RpcMessage.Notification>,
        startIndex: Int,
    ): Pair<CodexSessionState, Int>? {
        val first = notifications[startIndex]
        val (fallbackType, toSummary) = when (first.method) {
            CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA -> ThreadItemType.AgentMessage to false
            CodexMethods.NOTIFY_PLAN_DELTA -> ThreadItemType.Plan to false
            CodexMethods.NOTIFY_REASONING_TEXT_DELTA -> ThreadItemType.Reasoning to false
            CodexMethods.NOTIFY_COMMAND_OUTPUT_DELTA -> ThreadItemType.CommandExecution to false
            CodexMethods.NOTIFY_FILE_CHANGE_OUTPUT_DELTA -> ThreadItemType.FileChange to false
            else -> return null
        }
        val firstObj = first.params as? JsonObject ?: return null
        val notifThreadId = firstObj["threadId"]?.jsonPrimitive?.contentOrNull
        if (!notifThreadId.isNullOrBlank() &&
            !state.activeThreadId.isNullOrBlank() &&
            notifThreadId != state.activeThreadId
        ) {
            return state to (startIndex + 1)
        }
        val itemId = firstObj["itemId"]?.jsonPrimitive?.contentOrNull ?: return null
        val firstDelta = firstObj["delta"]?.jsonPrimitive?.contentOrNull ?: return null

        // Check if at least one adjacent notification targets the exact same method + itemId.
        var endIndex = startIndex + 1
        var combined: StringBuilder? = null
        while (endIndex < notifications.size) {
            val next = notifications[endIndex]
            if (next.method != first.method) break
            val nextObj = next.params as? JsonObject ?: break
            val nextTid = nextObj["threadId"]?.jsonPrimitive?.contentOrNull
            if (!nextTid.isNullOrBlank() &&
                !state.activeThreadId.isNullOrBlank() &&
                nextTid != state.activeThreadId
            ) {
                break
            }
            if (nextObj["itemId"]?.jsonPrimitive?.contentOrNull != itemId) break
            val nextDelta = nextObj["delta"]?.jsonPrimitive?.contentOrNull ?: break
            if (combined == null) {
                combined = StringBuilder(firstDelta.length + nextDelta.length + 64).append(firstDelta)
            }
            combined.append(nextDelta)
            endIndex++
        }
        if (combined == null) return null

        val mergedDelta = combined.toString()
        if (mergedDelta.isEmpty()) return state to endIndex
        val updated = appendDeltaString(
            state = state,
            itemId = itemId,
            delta = mergedDelta,
            turnId = firstObj["turnId"]?.jsonPrimitive?.contentOrNull,
            fallbackType = fallbackType,
            toSummary = toSummary,
        )
        return updated to endIndex
    }

    fun onNotification(state: CodexSessionState, notification: RpcMessage.Notification): CodexSessionState {
        val obj = notification.params as? JsonObject ?: return state
        val notifThreadId = obj["threadId"]?.jsonPrimitive?.contentOrNull
            ?: (obj["thread"] as? JsonObject)?.get("id")?.jsonPrimitive?.contentOrNull

        // Cross-thread isolation: ignore thread-scoped events emitted by detached/ephemeral threads
        // (such as Side Chat) while a different main thread is active.
        if (notification.method !in GLOBAL_NOTIFICATIONS) {
            if (!notifThreadId.isNullOrBlank() &&
                !state.activeThreadId.isNullOrBlank() &&
                notifThreadId != state.activeThreadId
            ) {
                return state
            }
        }

        val next = when (notification.method) {
            CodexMethods.NOTIFY_THREAD_STARTED -> {
                val threadObj = obj["thread"]?.jsonObject
                val id = threadObj?.get("id")?.jsonPrimitive?.contentOrNull
                val nextStatuses = if (id != null) state.threadStatusByThread + (id to "idle") else state.threadStatusByThread
                state.copy(
                    activeThreadId = if (state.activeThreadId == null && id != null) id else state.activeThreadId,
                    threadStatusByThread = nextStatuses,
                    sidebarRefreshEpoch = state.sidebarRefreshEpoch + 1L,
                )
            }

            CodexMethods.NOTIFY_THREAD_STATUS_CHANGED -> {
                val statusObj = obj["status"]
                val statusStr = (statusObj as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                    ?: runCatching { statusObj?.jsonPrimitive?.contentOrNull }.getOrNull()
                    ?: return state
                val nextStatuses = if (!notifThreadId.isNullOrBlank()) {
                    state.threadStatusByThread + (notifThreadId to statusStr)
                } else {
                    state.threadStatusByThread
                }
                val isForActive = notifThreadId.isNullOrBlank() ||
                    state.activeThreadId.isNullOrBlank() ||
                    notifThreadId == state.activeThreadId
                if (!isForActive) {
                    return state.copy(threadStatusByThread = nextStatuses)
                }
                val resting = statusStr.equals("resting", ignoreCase = true) ||
                    statusStr.equals("sleeping", ignoreCase = true)
                val becameIdle = statusStr.equals("idle", ignoreCase = true) || resting
                val now = notification.emittedAtMs ?: System.currentTimeMillis()
                state.copy(
                    threadStatus = statusStr,
                    threadStatusByThread = nextStatuses,
                    isPersistentResting = resting,
                    turnInFlight = if (becameIdle) false else state.turnInFlight,
                    turnStartedAtMs = if (becameIdle) null else state.turnStartedAtMs,
                    items = if (becameIdle) finalizeInProgressItems(state.items, now) else state.items,
                )
            }

            CodexMethods.NOTIFY_THREAD_ARCHIVED,
            CodexMethods.NOTIFY_THREAD_UNARCHIVED,
            CodexMethods.NOTIFY_THREAD_DELETED,
            CodexMethods.NOTIFY_THREAD_CLOSED,
            CodexMethods.NOTIFY_THREAD_SECTION_CHANGED,
            CodexMethods.NOTIFY_THREAD_PROJECT_UPDATED,
            CodexMethods.NOTIFY_PROJECT_CHANGED -> {
                val nextStatuses = if (
                    !notifThreadId.isNullOrBlank() &&
                    (notification.method == CodexMethods.NOTIFY_THREAD_DELETED ||
                        notification.method == CodexMethods.NOTIFY_THREAD_CLOSED)
                ) {
                    state.threadStatusByThread - notifThreadId
                } else {
                    state.threadStatusByThread
                }
                val clearedActive = notification.method == CodexMethods.NOTIFY_THREAD_DELETED &&
                    !notifThreadId.isNullOrBlank() &&
                    notifThreadId == state.activeThreadId
                state.copy(
                    activeThreadId = if (clearedActive) null else state.activeThreadId,
                    items = if (clearedActive) emptyList() else state.items,
                    threadStatusByThread = nextStatuses,
                    sidebarRefreshEpoch = state.sidebarRefreshEpoch + 1L,
                )
            }

            CodexMethods.NOTIFY_THREAD_NAME_UPDATED -> {
                val name = obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: obj["threadName"]?.jsonPrimitive?.contentOrNull
                if (name != null) {
                    state.copy(
                        activeThreadName = name,
                        sidebarRefreshEpoch = state.sidebarRefreshEpoch + 1L,
                    )
                } else {
                    state
                }
            }

            CodexMethods.NOTIFY_THREAD_SETTINGS_UPDATED -> {
                val nextModel = obj["model"]?.jsonPrimitive?.contentOrNull
                val nextProvider = obj["modelProvider"]?.jsonPrimitive?.contentOrNull
                val nextCwd = obj["cwd"]?.jsonPrimitive?.contentOrNull
                state.copy(
                    activeModel = nextModel?.takeIf { it.isNotBlank() } ?: state.activeModel,
                    activeModelProvider = nextProvider?.takeIf { it.isNotBlank() } ?: state.activeModelProvider,
                    activeCwd = nextCwd?.takeIf { it.isNotBlank() } ?: state.activeCwd,
                )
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

            CodexMethods.NOTIFY_THREAD_GOAL_CLEARED -> state.copy(goal = null)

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
                    safetyBuffering = null,
                    transientRetryMessage = null,
                    lastErrorMessage = null,
                )
            }

            CodexMethods.NOTIFY_TURN_COMPLETED -> {
                val now = notification.emittedAtMs ?: System.currentTimeMillis()
                val elapsed = state.turnStartedAtMs?.let { (now - it).coerceAtLeast(0L) }
                val turnObj = obj["turn"] as? JsonObject
                val turnStatus = turnObj?.get("status")?.jsonPrimitive?.contentOrNull
                val errObj = (turnObj?.get("error") as? JsonObject) ?: (obj["error"] as? JsonObject)
                val errMsg = errObj?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: errObj?.get("additionalDetails")?.jsonPrimitive?.contentOrNull
                    ?: (turnObj?.get("error") as? JsonPrimitive)?.contentOrNull
                    ?: if (turnStatus == "failed") "Turn failed" else null
                state.copy(
                    turnInFlight = false,
                    threadStatus = "idle",
                    lastTurnDurationMs = elapsed ?: state.lastTurnDurationMs,
                    turnStartedAtMs = null,
                    items = finalizeInProgressItems(state.items, now),
                    safetyBuffering = null,
                    authRecoveryMessage = null,
                    transientRetryMessage = null,
                    lastErrorMessage = errMsg ?: state.lastErrorMessage,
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

            CodexMethods.NOTIFY_HOOK_STARTED,
            CodexMethods.NOTIFY_HOOK_COMPLETED -> {
                val runObj = obj["run"] as? JsonObject ?: return state
                val parsed = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(HookRunSummary.serializer(), runObj)
                }.getOrNull() ?: return state
                if (parsed.id.isBlank()) return state
                state.copy(activeHooks = state.activeHooks + (parsed.id to parsed))
            }

            CodexMethods.NOTIFY_ITEM_STARTED -> {
                val itemObj = obj["item"]?.jsonObject ?: return state
                val turnId = obj["turnId"]?.jsonPrimitive?.contentOrNull ?: state.activeTurnId
                val startedAt = obj["startedAtMs"]?.jsonPrimitive?.longOrNull
                upsertItem(state, itemObj, completed = false, turnId = turnId, startedAtOverride = startedAt)
            }

            CodexMethods.NOTIFY_ITEM_COMPLETED -> {
                val itemObj = obj["item"]?.jsonObject ?: return state
                val turnId = obj["turnId"]?.jsonPrimitive?.contentOrNull ?: state.activeTurnId
                val completedAt = obj["completedAtMs"]?.jsonPrimitive?.longOrNull
                upsertItem(state, itemObj, completed = true, turnId = turnId, completedAtOverride = completedAt)
            }

            CodexMethods.NOTIFY_AGENT_MESSAGE_DELTA -> {
                appendDelta(state.copy(transientRetryMessage = null), obj, fallbackType = ThreadItemType.AgentMessage)
            }

            CodexMethods.NOTIFY_PLAN_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.Plan)
            }

            CodexMethods.NOTIFY_REASONING_TEXT_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.Reasoning)
            }

            CodexMethods.NOTIFY_REASONING_SUMMARY_PART_ADDED -> {
                val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: return state
                val summaryIndex = obj["summaryIndex"]?.jsonPrimitive?.intOrNull ?: 0
                val mutable = state.items.toMutableList()
                val idx = mutable.indexOfFirst { it.id == itemId }
                if (idx >= 0) {
                    val existing = mutable[idx]
                    val parts = existing.reasoningSummaryParts.toMutableList()
                    while (parts.size <= summaryIndex) parts.add("")
                    val joined = parts.filter { it.isNotEmpty() }.joinToString("\n\n")
                    mutable[idx] = existing.copy(
                        reasoningSummaryParts = parts,
                        summary = joined.ifEmpty { existing.summary },
                    )
                    state.copy(items = mutable)
                } else {
                    val parts = MutableList(summaryIndex + 1) { "" }
                    mutable.add(
                        TranscriptItem(
                            id = itemId,
                            type = ThreadItemType.Reasoning,
                            turnId = obj["turnId"]?.jsonPrimitive?.contentOrNull ?: state.activeTurnId,
                            reasoningSummaryParts = parts,
                            completed = false,
                        ),
                    )
                    state.copy(items = mutable)
                }
            }

            CodexMethods.NOTIFY_REASONING_SUMMARY_DELTA -> {
                val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: return state
                val delta = obj["delta"]?.jsonPrimitive?.contentOrNull ?: return state
                if (delta.isEmpty()) return state
                val summaryIndex = obj["summaryIndex"]?.jsonPrimitive?.intOrNull
                if (summaryIndex != null && summaryIndex >= 0) {
                    val mutable = state.items.toMutableList()
                    val idx = mutable.indexOfFirst { it.id == itemId }
                    if (idx >= 0) {
                        val existing = mutable[idx]
                        val parts = if (existing.reasoningSummaryParts.isEmpty() && existing.summary.isNotEmpty()) {
                            mutableListOf(existing.summary)
                        } else {
                            existing.reasoningSummaryParts.toMutableList()
                        }
                        while (parts.size <= summaryIndex) parts.add("")
                        parts[summaryIndex] = parts[summaryIndex] + delta
                        mutable[idx] = existing.copy(
                            reasoningSummaryParts = parts,
                            summary = parts.filter { it.isNotEmpty() }.joinToString("\n\n"),
                        )
                    } else {
                        val parts = MutableList(summaryIndex + 1) { "" }
                        parts[summaryIndex] = delta
                        mutable.add(
                            TranscriptItem(
                                id = itemId,
                                type = ThreadItemType.Reasoning,
                                turnId = obj["turnId"]?.jsonPrimitive?.contentOrNull ?: state.activeTurnId,
                                reasoningSummaryParts = parts,
                                summary = delta,
                                completed = false,
                            ),
                        )
                    }
                    state.copy(items = mutable)
                } else {
                    appendDelta(state, obj, fallbackType = ThreadItemType.Reasoning, toSummary = true)
                }
            }

            CodexMethods.NOTIFY_COMMAND_OUTPUT_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.CommandExecution)
            }

            CodexMethods.NOTIFY_TERMINAL_INTERACTION -> {
                val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: return state
                val stdin = obj["stdin"]?.jsonPrimitive?.contentOrNull ?: return state
                val processId = obj["processId"]?.jsonPrimitive?.contentOrNull
                val idx = state.items.indexOfLast { it.id == itemId }
                if (idx >= 0) {
                    val mutable = state.items.toMutableList()
                    val existing = mutable[idx]
                    mutable[idx] = existing.copy(
                        processId = processId ?: existing.processId,
                        terminalInputs = existing.terminalInputs + stdin,
                    )
                    state.copy(items = mutable)
                } else {
                    state
                }
            }

            CodexMethods.NOTIFY_FILE_CHANGE_OUTPUT_DELTA -> {
                appendDelta(state, obj, fallbackType = ThreadItemType.FileChange)
            }

            CodexMethods.NOTIFY_FILE_CHANGE_PATCH_UPDATED -> {
                val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: return state
                val changes = obj["changes"] as? JsonArray ?: return state
                val entries = parseFileChanges(changes)
                val paths = entries.map { it.path }
                val diffText = extractChangesDiff(changes)
                val idx = state.items.indexOfLast { it.id == itemId }
                val mutable = state.items.toMutableList()
                if (idx >= 0) {
                    val existing = mutable[idx]
                    mutable[idx] = existing.copy(
                        text = diffText.ifBlank { existing.text },
                        filePaths = paths.ifEmpty { existing.filePaths },
                        fileChanges = entries.ifEmpty { existing.fileChanges },
                    )
                } else {
                    mutable.add(
                        TranscriptItem(
                            id = itemId,
                            type = ThreadItemType.FileChange,
                            turnId = obj["turnId"]?.jsonPrimitive?.contentOrNull ?: state.activeTurnId,
                            text = diffText,
                            filePaths = paths,
                            fileChanges = entries,
                            completed = false,
                        ),
                    )
                }
                state.copy(items = mutable)
            }

            CodexMethods.NOTIFY_MCP_PROGRESS -> {
                val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: return state
                val message = obj["message"]?.jsonPrimitive?.contentOrNull ?: return state
                val mutable = state.items.toMutableList()
                val idx = mutable.indexOfLast { it.id == itemId }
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
                    ?: obj["reviewId"]?.jsonPrimitive?.contentOrNull
                    ?: return state
                val reviewObj = obj["review"]?.jsonObject ?: obj
                val actionObj = obj["action"] as? JsonObject
                val actionSummary = actionObj?.let { summarizeGuardianAction(it) }
                val info = AutoApprovalReviewInfo(
                    itemId = itemId,
                    status = reviewObj["status"]?.jsonPrimitive?.contentOrNull
                        ?: if (notification.method == CodexMethods.NOTIFY_AUTO_APPROVAL_STARTED) "inProgress" else "completed",
                    riskLevel = reviewObj["riskLevel"]?.jsonPrimitive?.contentOrNull,
                    rationale = reviewObj["rationale"]?.jsonPrimitive?.contentOrNull,
                    userAuthorization = reviewObj["userAuthorization"]?.jsonPrimitive?.contentOrNull,
                    reviewId = obj["reviewId"]?.jsonPrimitive?.contentOrNull,
                    actionSummary = actionSummary,
                    rawEvent = obj,
                )
                state.copy(autoReviews = state.autoReviews + (itemId to info))
            }

            CodexMethods.NOTIFY_STRICT_REVIEW_REQUIRED -> state.copy(strictReviewRequired = true)

            CodexMethods.ACCOUNT_UPDATED -> {
                // Upstream `AccountUpdatedNotification` sends `{ authMode, planType, reason }` (NO `account` object).
                // Preserve backwards compatibility if a payload includes `account`, otherwise update/trigger refresh
                // without wiping out logged-in Account metadata!
                val acctElem = obj["account"]
                if (acctElem != null && acctElem !is JsonNull) {
                    val acct = runCatching {
                        CodexWireCodec.json.decodeFromJsonElement(Account.serializer(), acctElem)
                    }.getOrNull()
                    return state.copy(account = acct, accountChecked = true)
                }
                val authMode = obj["authMode"]?.jsonPrimitive?.contentOrNull
                val planType = obj["planType"]?.jsonPrimitive?.contentOrNull
                if (authMode == null) {
                    state.copy(account = null, accountChecked = true, accountRefreshEpoch = state.accountRefreshEpoch + 1L)
                } else {
                    val updatedAccount = when (val cur = state.account) {
                        is Account.Chatgpt -> cur.copy(planType = planType ?: cur.planType)
                        null -> when {
                            authMode.equals("chatgpt", ignoreCase = true) ||
                                authMode.equals("chatgptAuthTokens", ignoreCase = true) ->
                                Account.Chatgpt(planType = planType)
                            authMode.equals("apikey", ignoreCase = true) ||
                                authMode.equals("apiKey", ignoreCase = true) -> Account.ApiKey
                            else -> null
                        }
                        else -> cur
                    }
                    state.copy(
                        account = updatedAccount,
                        accountChecked = true,
                        accountRefreshEpoch = state.accountRefreshEpoch + 1L,
                    )
                }
            }

            CodexMethods.ACCOUNT_LOGIN_COMPLETED -> {
                val success = obj["success"]?.jsonPrimitive?.booleanOrNull == true
                val err = obj["error"]?.jsonPrimitive?.contentOrNull
                state.copy(
                    accountRefreshEpoch = state.accountRefreshEpoch + 1L,
                    lastErrorMessage = if (!success && !err.isNullOrBlank()) err else state.lastErrorMessage,
                )
            }

            CodexMethods.ACCOUNT_RATE_LIMITS_UPDATED -> {
                val snapElem = obj["rateLimits"] ?: obj
                val snap = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(RateLimitSnapshot.serializer(), snapElem)
                }.getOrNull()
                if (snap != null) state.copy(rateLimits = snap) else state
            }

            CodexMethods.NOTIFY_REMOTE_CONTROL_STATUS_CHANGED -> {
                val parsed = runCatching {
                    CodexWireCodec.json.decodeFromJsonElement(RemoteControlStatus.serializer(), obj)
                }.getOrNull()
                state.copy(
                    remoteControlStatus = parsed ?: state.remoteControlStatus,
                    ecosystemRefreshEpoch = state.ecosystemRefreshEpoch + 1L,
                )
            }

            CodexMethods.NOTIFY_SKILLS_CHANGED,
            CodexMethods.NOTIFY_APP_LIST_UPDATED,
            CodexMethods.NOTIFY_MCP_STARTUP_STATUS_UPDATED,
            CodexMethods.NOTIFY_MCP_OAUTH_LOGIN_COMPLETED -> {
                state.copy(ecosystemRefreshEpoch = state.ecosystemRefreshEpoch + 1L)
            }

            CodexMethods.NOTIFY_MODEL_REROUTED -> {
                val toModel = obj["toModel"]?.jsonPrimitive?.contentOrNull
                if (toModel != null) state.copy(activeModel = toModel) else state
            }

            CodexMethods.NOTIFY_MODEL_SAFETY_BUFFERING_UPDATED -> {
                val show = obj["showBufferingUi"]?.jsonPrimitive?.booleanOrNull == true
                val info = if (show) {
                    SafetyBufferingInfo(
                        model = obj["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        useCases = (obj["useCases"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                        reasons = (obj["reasons"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                        showBufferingUi = true,
                        fasterModel = obj["fasterModel"]?.jsonPrimitive?.contentOrNull,
                    )
                } else {
                    null
                }
                state.copy(safetyBuffering = info)
            }

            CodexMethods.NOTIFY_AUTH_RECOVERY_STARTED -> {
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: "Refreshing authentication..."
                state.copy(authRecoveryMessage = msg)
            }

            CodexMethods.NOTIFY_AUTH_RECOVERY_COMPLETED -> {
                state.copy(authRecoveryMessage = null)
            }

            CodexMethods.NOTIFY_SERVER_REQUEST_RESOLVED -> {
                val rawId = obj["requestId"] ?: obj["id"] ?: return state
                val resolvedStr = rawId.jsonPrimitive.contentOrNull ?: return state
                state.copy(
                    pendingRequests = state.pendingRequests.filterNot { it.id.toString() == resolvedStr },
                )
            }

            CodexMethods.NOTIFY_REALTIME_STARTED -> {
                val tid = notifThreadId ?: state.activeThreadId.orEmpty()
                state.copy(
                    realtimeSession = RealtimeSessionState(
                        active = true,
                        threadId = tid,
                        realtimeSessionId = obj["realtimeSessionId"]?.jsonPrimitive?.contentOrNull,
                        version = obj["version"]?.jsonPrimitive?.contentOrNull,
                    ),
                )
            }

            CodexMethods.NOTIFY_REALTIME_TRANSCRIPT_DELTA -> {
                val role = obj["role"]?.jsonPrimitive?.contentOrNull ?: "assistant"
                val delta = obj["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (delta.isEmpty()) return state
                val cur = state.realtimeSession ?: RealtimeSessionState(active = true, threadId = notifThreadId.orEmpty())
                val lines = cur.lines.toMutableList()
                val last = lines.lastOrNull()
                if (last != null && last.role == role && !last.completed) {
                    lines[lines.lastIndex] = last.copy(text = last.text + delta)
                } else {
                    lines.add(RealtimeTranscriptLine(id = "rt_${lines.size}", role = role, text = delta, completed = false))
                }
                state.copy(realtimeSession = cur.copy(active = true, lines = lines))
            }

            CodexMethods.NOTIFY_REALTIME_TRANSCRIPT_DONE -> {
                val role = obj["role"]?.jsonPrimitive?.contentOrNull ?: "assistant"
                val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val cur = state.realtimeSession ?: RealtimeSessionState(active = true, threadId = notifThreadId.orEmpty())
                val lines = cur.lines.toMutableList()
                val last = lines.lastOrNull()
                if (last != null && last.role == role && !last.completed) {
                    lines[lines.lastIndex] = last.copy(text = text.ifBlank { last.text }, completed = true)
                } else if (text.isNotBlank()) {
                    lines.add(RealtimeTranscriptLine(id = "rt_${lines.size}", role = role, text = text, completed = true))
                }
                state.copy(realtimeSession = cur.copy(lines = lines))
            }

            CodexMethods.NOTIFY_REALTIME_ITEM_TRANSCRIPT_DELTA -> {
                val itemId = obj["itemId"]?.jsonPrimitive?.contentOrNull ?: return state
                val delta = obj["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (delta.isEmpty()) return state
                val cur = state.realtimeSession ?: RealtimeSessionState(active = true, threadId = notifThreadId.orEmpty())
                val lines = cur.lines.toMutableList()
                val idx = lines.indexOfFirst { it.id == itemId }
                if (idx >= 0) {
                    lines[idx] = lines[idx].copy(text = lines[idx].text + delta)
                } else {
                    lines.add(RealtimeTranscriptLine(id = itemId, role = "assistant", text = delta, completed = false))
                }
                state.copy(realtimeSession = cur.copy(lines = lines))
            }

            CodexMethods.NOTIFY_REALTIME_ITEM_ADDED,
            CodexMethods.NOTIFY_REALTIME_ITEM_STARTED -> {
                val itemObj = obj["item"] as? JsonObject ?: obj
                val itemId = itemObj["id"]?.jsonPrimitive?.contentOrNull
                    ?: obj["itemId"]?.jsonPrimitive?.contentOrNull
                    ?: "rt_item_${(state.realtimeSession?.lines?.size ?: 0)}"
                val role = itemObj["role"]?.jsonPrimitive?.contentOrNull ?: "assistant"
                val initialText = itemObj["text"]?.jsonPrimitive?.contentOrNull
                    ?: itemObj["transcript"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                val cur = state.realtimeSession ?: RealtimeSessionState(active = true, threadId = notifThreadId.orEmpty())
                val lines = cur.lines.toMutableList()
                val idx = lines.indexOfFirst { it.id == itemId }
                if (idx >= 0) {
                    if (initialText.isNotBlank() && lines[idx].text.isBlank()) {
                        lines[idx] = lines[idx].copy(text = initialText)
                    }
                } else if (initialText.isNotBlank() || role == "user" || role == "assistant") {
                    lines.add(RealtimeTranscriptLine(id = itemId, role = role, text = initialText, completed = false))
                }
                state.copy(realtimeSession = cur.copy(active = true, lines = lines))
            }

            CodexMethods.NOTIFY_REALTIME_ITEM_COMPLETED -> {
                val itemObj = obj["item"] as? JsonObject ?: obj
                val itemId = itemObj["id"]?.jsonPrimitive?.contentOrNull
                    ?: obj["itemId"]?.jsonPrimitive?.contentOrNull
                val finalText = itemObj["text"]?.jsonPrimitive?.contentOrNull
                    ?: itemObj["transcript"]?.jsonPrimitive?.contentOrNull
                val cur = state.realtimeSession ?: return state
                val lines = cur.lines.toMutableList()
                val idx = if (itemId != null) lines.indexOfFirst { it.id == itemId } else lines.lastIndex
                if (idx >= 0) {
                    lines[idx] = lines[idx].copy(
                        text = finalText?.takeIf { it.isNotBlank() } ?: lines[idx].text,
                        completed = true,
                    )
                }
                state.copy(realtimeSession = cur.copy(lines = lines))
            }

            CodexMethods.NOTIFY_REALTIME_OUTPUT_AUDIO_DELTA -> {
                val audioObj = obj["audio"] as? JsonObject ?: obj
                val data = audioObj["data"]?.jsonPrimitive?.contentOrNull
                    ?: obj["delta"]?.jsonPrimitive?.contentOrNull
                    ?: return state
                if (data.isEmpty()) return state
                val sampleRate = audioObj["sampleRate"]?.jsonPrimitive?.intOrNull ?: 24000
                val numChannels = audioObj["numChannels"]?.jsonPrimitive?.intOrNull ?: 1
                val cur = state.realtimeSession ?: RealtimeSessionState(active = true, threadId = notifThreadId.orEmpty())
                state.copy(
                    realtimeSession = cur.copy(
                        active = true,
                        lastAudioChunk = ThreadRealtimeAudioChunk(
                            data = data,
                            sampleRate = sampleRate,
                            numChannels = numChannels,
                        ),
                        audioChunkSeq = cur.audioChunkSeq + 1L,
                    ),
                )
            }

            CodexMethods.NOTIFY_REALTIME_SDP -> {
                val sdp = obj["sdp"]?.jsonPrimitive?.contentOrNull ?: return state
                val cur = state.realtimeSession ?: RealtimeSessionState(active = true, threadId = notifThreadId.orEmpty())
                state.copy(realtimeSession = cur.copy(remoteSdp = sdp))
            }

            CodexMethods.NOTIFY_THREAD_COMPACTED -> {
                state.copy(
                    threadReloadEpoch = state.threadReloadEpoch + 1L,
                    lastWarningMessage = null,
                )
            }

            CodexMethods.NOTIFY_THREAD_REVERTED -> {
                val now = notification.emittedAtMs ?: System.currentTimeMillis()
                state.copy(
                    threadReloadEpoch = state.threadReloadEpoch + 1L,
                    turnInFlight = false,
                    turnStartedAtMs = null,
                    items = finalizeInProgressItems(state.items, now),
                )
            }

            CodexMethods.NOTIFY_THREAD_ATTACHMENT_UPDATED -> {
                state.copy(threadAttachmentsEpoch = state.threadAttachmentsEpoch + 1L)
            }

            CodexMethods.NOTIFY_FS_CHANGED -> {
                state.copy(fsRefreshEpoch = state.fsRefreshEpoch + 1L)
            }

            CodexMethods.NOTIFY_EXTERNAL_AGENT_IMPORT_PROGRESS -> {
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: obj["stage"]?.jsonPrimitive?.contentOrNull
                    ?: "Importing..."
                state.copy(externalImportProgressMessage = msg)
            }

            CodexMethods.NOTIFY_EXTERNAL_AGENT_IMPORT_COMPLETED -> {
                state.copy(
                    externalImportProgressMessage = null,
                    ecosystemRefreshEpoch = state.ecosystemRefreshEpoch + 1L,
                    sidebarRefreshEpoch = state.sidebarRefreshEpoch + 1L,
                )
            }

            CodexMethods.NOTIFY_MODEL_VERIFICATION -> {
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: obj["status"]?.jsonPrimitive?.contentOrNull
                if (msg != null) state.copy(lastWarningMessage = msg) else state
            }

            CodexMethods.NOTIFY_REALTIME_ERROR -> {
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: "Realtime voice error"
                val cur = state.realtimeSession ?: RealtimeSessionState(active = false, threadId = notifThreadId.orEmpty())
                state.copy(realtimeSession = cur.copy(lastError = msg))
            }

            CodexMethods.NOTIFY_REALTIME_CLOSED -> {
                val reason = obj["reason"]?.jsonPrimitive?.contentOrNull
                val cur = state.realtimeSession ?: return state
                state.copy(realtimeSession = cur.copy(active = false, closedReason = reason))
            }

            CodexMethods.NOTIFY_WARNING,
            CodexMethods.NOTIFY_GUARDIAN_WARNING,
            CodexMethods.NOTIFY_DEPRECATION_NOTICE,
            CodexMethods.NOTIFY_CONFIG_WARNING -> {
                val msg = obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: obj["summary"]?.jsonPrimitive?.contentOrNull
                val isExpectedCustomModelMetadataNotice = msg != null && (
                    (msg.contains("Model metadata for") && msg.contains("not found. Defaulting to fallback metadata")) ||
                        (msg.contains("Code Mode is enabled") && msg.contains("does not advertise Code Mode support"))
                    )
                if (msg != null && !isExpectedCustomModelMetadataNotice) {
                    state.copy(lastWarningMessage = msg)
                } else {
                    state
                }
            }

            CodexMethods.NOTIFY_ERROR -> {
                val willRetry = obj["willRetry"]?.jsonPrimitive?.booleanOrNull == true
                val msg = obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: "Unknown server error"
                if (willRetry) {
                    state.copy(transientRetryMessage = msg)
                } else {
                    val now = notification.emittedAtMs ?: System.currentTimeMillis()
                    state.copy(
                        turnInFlight = false,
                        turnStartedAtMs = null,
                        items = finalizeInProgressItems(state.items, now),
                        lastErrorMessage = msg,
                        transientRetryMessage = null,
                    )
                }
            }

            CodexMethods.ACCOUNT_GATEWAY_OAUTH_CHANGED -> {
                state.copy(
                    gatewayOAuthEpoch = state.gatewayOAuthEpoch + 1L,
                    accountRefreshEpoch = state.accountRefreshEpoch + 1L,
                )
            }

            CodexMethods.NOTIFY_THREAD_SAMPLE_TEXT_DELTA -> {
                val delta = obj["delta"]?.jsonPrimitive?.contentOrNull
                    ?: obj["text"]?.jsonPrimitive?.contentOrNull
                    ?: return state
                if (delta.isEmpty()) return state
                val next = ((state.sampleStreamText.orEmpty()) + delta).takeLast(8_000)
                state.copy(sampleStreamText = next)
            }

            CodexMethods.NOTIFY_THREAD_ENV_CONNECTED -> {
                val detail = obj["environmentId"]?.jsonPrimitive?.contentOrNull
                    ?: obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: obj["status"]?.jsonPrimitive?.contentOrNull
                state.copy(
                    environmentConnected = true,
                    environmentStatusDetail = detail,
                )
            }

            CodexMethods.NOTIFY_THREAD_ENV_DISCONNECTED -> {
                val detail = obj["reason"]?.jsonPrimitive?.contentOrNull
                    ?: obj["environmentId"]?.jsonPrimitive?.contentOrNull
                state.copy(
                    environmentConnected = false,
                    environmentStatusDetail = detail,
                )
            }

            CodexMethods.NOTIFY_TURN_MODERATION_METADATA -> {
                val notice = obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: obj["reason"]?.jsonPrimitive?.contentOrNull
                    ?: obj["category"]?.jsonPrimitive?.contentOrNull
                    ?: obj["status"]?.jsonPrimitive?.contentOrNull
                if (!notice.isNullOrBlank()) state.copy(moderationNotice = notice) else state
            }

            CodexMethods.NOTIFY_RAW_RESPONSE_ITEM_COMPLETED,
            CodexMethods.NOTIFY_RAW_RESPONSE_COMPLETED -> {
                val summary = obj["type"]?.jsonPrimitive?.contentOrNull
                    ?: (obj["item"] as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                    ?: notification.method
                state.copy(
                    rawResponseCompletedCount = state.rawResponseCompletedCount + 1L,
                    lastRawResponseSummary = summary,
                )
            }

            CodexMethods.NOTIFY_MCP_EVENT_STREAM -> {
                val srv = obj["serverName"]?.jsonPrimitive?.contentOrNull
                    ?: obj["server"]?.jsonPrimitive?.contentOrNull
                    ?: "mcp"
                val evtType = obj["eventType"]?.jsonPrimitive?.contentOrNull
                    ?: obj["method"]?.jsonPrimitive?.contentOrNull
                    ?: "notification"
                val summary = obj["message"]?.jsonPrimitive?.contentOrNull
                    ?: obj["data"]?.toString()?.take(240)
                    ?: obj.toString().take(240)
                val record = McpServerEventRecord(
                    serverName = srv,
                    eventType = evtType,
                    summary = summary,
                    timestampMs = notification.emittedAtMs ?: System.currentTimeMillis(),
                )
                state.copy(mcpEventLog = (state.mcpEventLog + record).takeLast(80))
            }

            CodexMethods.NOTIFY_FUZZY_SEARCH_SESSION_UPDATED -> {
                val sid = obj["sessionId"]?.jsonPrimitive?.contentOrNull
                val arr = obj["files"] as? JsonArray ?: obj["matches"] as? JsonArray
                val parsed = arr?.mapNotNull { el ->
                    runCatching {
                        CodexWireCodec.json.decodeFromJsonElement(FuzzyFileSearchResult.serializer(), el)
                    }.getOrNull()
                }.orEmpty()
                state.copy(
                    fuzzySearchSessionId = sid ?: state.fuzzySearchSessionId,
                    fuzzySearchMatches = parsed,
                    fuzzySearchCompleted = false,
                )
            }

            CodexMethods.NOTIFY_FUZZY_SEARCH_SESSION_COMPLETED -> {
                val sid = obj["sessionId"]?.jsonPrimitive?.contentOrNull
                val arr = obj["files"] as? JsonArray ?: obj["matches"] as? JsonArray
                val parsed = arr?.mapNotNull { el ->
                    runCatching {
                        CodexWireCodec.json.decodeFromJsonElement(FuzzyFileSearchResult.serializer(), el)
                    }.getOrNull()
                }
                state.copy(
                    fuzzySearchSessionId = sid ?: state.fuzzySearchSessionId,
                    fuzzySearchMatches = parsed ?: state.fuzzySearchMatches,
                    fuzzySearchCompleted = true,
                )
            }

            CodexMethods.NOTIFY_COMMAND_EXEC_OUTPUT_DELTA,
            CodexMethods.NOTIFY_PROCESS_OUTPUT_DELTA -> {
                val procId = obj["processId"]?.jsonPrimitive?.contentOrNull
                    ?: obj["id"]?.jsonPrimitive?.contentOrNull
                    ?: "exec"
                val rawChunk = obj["delta"]?.jsonPrimitive?.contentOrNull
                    ?: obj["chunk"]?.jsonPrimitive?.contentOrNull
                    ?: obj["data"]?.jsonPrimitive?.contentOrNull
                    ?: return state
                if (rawChunk.isEmpty()) return state
                val prev = state.processOutputById[procId].orEmpty()
                val next = (prev + rawChunk).takeLast(16_384)
                state.copy(processOutputById = state.processOutputById + (procId to next))
            }

            CodexMethods.NOTIFY_PROCESS_EXITED -> {
                val procId = obj["processId"]?.jsonPrimitive?.contentOrNull
                    ?: obj["id"]?.jsonPrimitive?.contentOrNull
                    ?: return state
                val code = obj["exitCode"]?.jsonPrimitive?.intOrNull
                    ?: obj["code"]?.jsonPrimitive?.intOrNull
                    ?: 0
                state.copy(processExitCodeById = state.processExitCodeById + (procId to code))
            }

            else -> state
        }
        val transcriptMutated = next !== state && (
            next.items !== state.items ||
                next.activeHooks !== state.activeHooks ||
                next.plan !== state.plan ||
                next.latestDiff !== state.latestDiff ||
                next.turnInFlight != state.turnInFlight ||
                next.pendingRequests !== state.pendingRequests
            )
        return if (transcriptMutated && next.streamRevision == state.streamRevision) {
            next.copy(streamRevision = state.streamRevision + 1L)
        } else {
            next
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

    private fun finalizeInProgressItems(items: List<TranscriptItem>, nowMs: Long): List<TranscriptItem> {
        if (items.none { !it.completed }) return items
        return items.map { item ->
            if (item.completed) {
                item
            } else {
                item.copy(
                    completed = true,
                    status = if (item.status.equals("inProgress", ignoreCase = true)) "completed" else item.status,
                    completedAtMs = item.completedAtMs ?: nowMs,
                )
            }
        }
    }

    private fun upsertItem(
        state: CodexSessionState,
        itemObj: JsonObject,
        completed: Boolean,
        turnId: String? = state.activeTurnId,
        startedAtOverride: Long? = null,
        completedAtOverride: Long? = null,
    ): CodexSessionState {
        val parsed = parseItemObject(
            itemObj = itemObj,
            completed = completed,
            turnId = turnId,
            startedAtOverride = startedAtOverride,
            completedAtOverride = completedAtOverride,
        ) ?: return state
        val idx = state.items.indexOfFirst { it.id == parsed.id }
        val nextItem = if (idx >= 0) {
            val existing = state.items[idx]
            parsed.copy(
                type = if (parsed.type != ThreadItemType.Unknown) parsed.type else existing.type,
                turnId = parsed.turnId ?: existing.turnId,
                text = parsed.text.ifEmpty { existing.text },
                summary = parsed.summary.ifEmpty { existing.summary },
                reasoningSummaryParts = parsed.reasoningSummaryParts.ifEmpty { existing.reasoningSummaryParts },
                startedAtMs = parsed.startedAtMs ?: existing.startedAtMs,
                completedAtMs = parsed.completedAtMs ?: existing.completedAtMs,
                command = parsed.command ?: existing.command,
                cwd = parsed.cwd ?: existing.cwd,
                processId = parsed.processId ?: existing.processId,
                commandSource = parsed.commandSource ?: existing.commandSource,
                commandActions = parsed.commandActions.ifEmpty { existing.commandActions },
                terminalInputs = existing.terminalInputs,
                exitCode = parsed.exitCode ?: existing.exitCode,
                durationMs = parsed.durationMs ?: existing.durationMs,
                serverName = parsed.serverName ?: existing.serverName,
                toolName = parsed.toolName ?: existing.toolName,
                appName = parsed.appName ?: existing.appName,
                actionName = parsed.actionName ?: existing.actionName,
                readOnlyHint = parsed.readOnlyHint ?: existing.readOnlyHint,
                argumentsJson = parsed.argumentsJson ?: existing.argumentsJson,
                errorMessage = parsed.errorMessage ?: existing.errorMessage,
                filePaths = parsed.filePaths.ifEmpty { existing.filePaths },
                fileChanges = parsed.fileChanges.ifEmpty { existing.fileChanges },
                progressNotes = existing.progressNotes,
                webSearchAction = parsed.webSearchAction ?: existing.webSearchAction,
                webSearchResults = parsed.webSearchResults.ifEmpty { existing.webSearchResults },
                agentStates = parsed.agentStates.ifEmpty { existing.agentStates },
                subAgentThreadId = parsed.subAgentThreadId ?: existing.subAgentThreadId,
                subAgentPath = parsed.subAgentPath ?: existing.subAgentPath,
                subAgentModel = parsed.subAgentModel ?: existing.subAgentModel,
                subAgentTool = parsed.subAgentTool ?: existing.subAgentTool,
                subAgentActivityKind = parsed.subAgentActivityKind ?: existing.subAgentActivityKind,
                subAgentPrompt = parsed.subAgentPrompt ?: existing.subAgentPrompt,
                subAgentReasoningEffort = parsed.subAgentReasoningEffort ?: existing.subAgentReasoningEffort,
                subAgentReceiverIds = parsed.subAgentReceiverIds.ifEmpty { existing.subAgentReceiverIds },
                attachments = parsed.attachments.ifEmpty { existing.attachments },
                memoryCitations = parsed.memoryCitations.ifEmpty { existing.memoryCitations },
                followUpQuestions = parsed.followUpQuestions.ifEmpty { existing.followUpQuestions },
                phase = parsed.phase ?: existing.phase,
                imageData = parsed.imageData ?: existing.imageData,
                savedImagePath = parsed.savedImagePath ?: existing.savedImagePath,
                imageFailure = parsed.imageFailure ?: existing.imageFailure,
            )
        } else {
            parsed
        }
        val mutable = state.items.toMutableList()
        if (idx >= 0) mutable[idx] = nextItem else mutable.add(nextItem)
        return state.copy(items = mutable)
    }

    internal fun parseItemObject(
        itemObj: JsonObject,
        completed: Boolean,
        turnId: String? = null,
        startedAtOverride: Long? = null,
        completedAtOverride: Long? = null,
    ): TranscriptItem? {
        val id = itemObj["id"]?.jsonPrimitive?.contentOrNull ?: return null
        val type = ThreadItemType.fromWire(itemObj["type"]?.jsonPrimitive?.contentOrNull)

        val text = when (type) {
            ThreadItemType.UserMessage -> extractUserMessageText(itemObj)
            ThreadItemType.HookPrompt -> extractHookPromptText(itemObj)
            ThreadItemType.Reasoning -> joinStringArray(itemObj["content"], "\n\n")
            ThreadItemType.CommandExecution -> itemObj["aggregatedOutput"]?.jsonPrimitive?.contentOrNull.orEmpty()
            ThreadItemType.FileChange -> extractChangesDiff(itemObj["changes"] as? JsonArray)
            ThreadItemType.McpToolCall -> extractMcpToolCallText(itemObj)
            ThreadItemType.DynamicToolCall -> extractDynamicToolCallText(itemObj)
            ThreadItemType.FunctionCallOutput -> extractFunctionCallOutputText(itemObj)
            ThreadItemType.WebSearch -> itemObj["query"]?.jsonPrimitive?.contentOrNull
                ?: (itemObj["action"] as? JsonObject)?.get("query")?.jsonPrimitive?.contentOrNull
                ?: (itemObj["action"] as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull
                ?: ""
            ThreadItemType.EnteredReviewMode,
            ThreadItemType.ExitedReviewMode -> itemObj["review"]?.jsonPrimitive?.contentOrNull.orEmpty()
            ThreadItemType.ImageView -> itemObj["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
            ThreadItemType.ImageGeneration -> itemObj["revisedPrompt"]?.jsonPrimitive?.contentOrNull
                ?: itemObj["prompt"]?.jsonPrimitive?.contentOrNull
                ?: ""
            ThreadItemType.Sleep -> itemObj["reason"]?.jsonPrimitive?.contentOrNull
                ?: itemObj["summary"]?.jsonPrimitive?.contentOrNull
                ?: ""
            ThreadItemType.CollabAgentToolCall -> buildCollabAgentSummary(itemObj)
            ThreadItemType.SubAgentActivity -> buildString {
                val kind = itemObj["kind"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val path = itemObj["agentPath"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val model = itemObj["model"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (kind.isNotBlank()) append(kind)
                if (path.isNotBlank()) append(if (isNotEmpty()) " · $path" else path)
                if (model.isNotBlank()) append(if (isNotEmpty()) " ($model)" else model)
            }
            else -> itemObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }

        val imageObj = itemObj["image"] as? JsonObject
        val imageData = when (type) {
            ThreadItemType.ImageGeneration -> itemObj["result"]?.jsonPrimitive?.contentOrNull
                ?: imageObj?.get("result")?.jsonPrimitive?.contentOrNull
            ThreadItemType.ImageView -> itemObj["path"]?.jsonPrimitive?.contentOrNull
            else -> null
        }
        val savedImagePath = if (type == ThreadItemType.ImageGeneration) {
            itemObj["savedPath"]?.jsonPrimitive?.contentOrNull
                ?: imageObj?.get("savedPath")?.jsonPrimitive?.contentOrNull
        } else {
            null
        }
        val imageFailure = if (type == ThreadItemType.ImageGeneration) {
            (itemObj["failure"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                ?: itemObj["failure"]?.jsonPrimitive?.contentOrNull
        } else {
            null
        }

        val reasoningParts = if (type == ThreadItemType.Reasoning) {
            (itemObj["summary"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        } else {
            emptyList()
        }
        val summary = when (type) {
            ThreadItemType.Reasoning -> reasoningParts.filter { it.isNotEmpty() }.joinToString("\n\n")
            else -> ""
        }

        val fileChanges = parseFileChanges(itemObj["changes"] as? JsonArray)
        val filePaths = fileChanges.map { it.path }
        val commandActions = parseCommandActions(itemObj["commandActions"] as? JsonArray)
        val appCtx = itemObj["appContext"] as? JsonObject
        val mcpError = (itemObj["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
        val webSearchAction = if (type == ThreadItemType.WebSearch) parseWebSearchAction(itemObj["action"] as? JsonObject) else null
        val webSearchResults = if (type == ThreadItemType.WebSearch) parseWebSearchResults(itemObj["results"] as? JsonArray) else emptyList()
        val agentStates = if (type == ThreadItemType.CollabAgentToolCall) parseCollabAgentStates(itemObj["agentsStates"] as? JsonObject) else emptyList()
        val attachments = if (type == ThreadItemType.UserMessage) parseUserAttachments(itemObj["content"] as? JsonArray) else emptyList()
        val memoryCitations = if (type == ThreadItemType.AgentMessage) parseMemoryCitations(itemObj["memoryCitation"] as? JsonObject) else emptyList()
        val followUpQuestions = if (type == ThreadItemType.AgentMessage) parseAsyncQuestions(itemObj["questions"] as? JsonArray) else emptyList()

        val status = itemObj["status"]?.jsonPrimitive?.contentOrNull
            ?: if (completed) "completed" else "inProgress"

        return TranscriptItem(
            id = id,
            type = type,
            turnId = turnId,
            text = text,
            summary = summary,
            reasoningSummaryParts = reasoningParts,
            status = status,
            completed = completed,
            startedAtMs = itemObj["startedAtMs"]?.jsonPrimitive?.longOrNull ?: startedAtOverride,
            completedAtMs = itemObj["completedAtMs"]?.jsonPrimitive?.longOrNull ?: completedAtOverride,
            command = itemObj["command"]?.jsonPrimitive?.contentOrNull,
            cwd = itemObj["cwd"]?.jsonPrimitive?.contentOrNull,
            processId = itemObj["processId"]?.jsonPrimitive?.contentOrNull,
            commandSource = itemObj["source"]?.jsonPrimitive?.contentOrNull,
            commandActions = commandActions,
            exitCode = itemObj["exitCode"]?.jsonPrimitive?.intOrNull,
            durationMs = itemObj["durationMs"]?.jsonPrimitive?.longOrNull,
            serverName = itemObj["server"]?.jsonPrimitive?.contentOrNull
                ?: itemObj["namespace"]?.jsonPrimitive?.contentOrNull,
            toolName = itemObj["tool"]?.jsonPrimitive?.contentOrNull
                ?: itemObj["name"]?.jsonPrimitive?.contentOrNull
                ?: itemObj["agentPath"]?.jsonPrimitive?.contentOrNull,
            appName = appCtx?.get("appName")?.jsonPrimitive?.contentOrNull,
            actionName = appCtx?.get("actionName")?.jsonPrimitive?.contentOrNull,
            readOnlyHint = itemObj["readOnlyHint"]?.jsonPrimitive?.booleanOrNull,
            argumentsJson = itemObj["arguments"],
            errorMessage = mcpError,
            filePaths = filePaths,
            fileChanges = fileChanges,
            webSearchAction = webSearchAction,
            webSearchResults = webSearchResults,
            agentStates = agentStates,
            subAgentThreadId = itemObj["agentThreadId"]?.jsonPrimitive?.contentOrNull
                ?: (itemObj["receiverThreadIds"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull,
            subAgentPath = itemObj["agentPath"]?.jsonPrimitive?.contentOrNull,
            subAgentModel = itemObj["model"]?.jsonPrimitive?.contentOrNull,
            subAgentTool = if (type == ThreadItemType.CollabAgentToolCall) itemObj["tool"]?.jsonPrimitive?.contentOrNull else null,
            subAgentActivityKind = if (type == ThreadItemType.SubAgentActivity) itemObj["kind"]?.jsonPrimitive?.contentOrNull else null,
            subAgentPrompt = if (type == ThreadItemType.CollabAgentToolCall) itemObj["prompt"]?.jsonPrimitive?.contentOrNull else null,
            subAgentReasoningEffort = itemObj["reasoningEffort"]?.jsonPrimitive?.contentOrNull,
            subAgentReceiverIds = (itemObj["receiverThreadIds"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { id -> id.isNotBlank() } }
                .orEmpty(),
            attachments = attachments,
            memoryCitations = memoryCitations,
            followUpQuestions = followUpQuestions,
            phase = itemObj["phase"]?.jsonPrimitive?.contentOrNull,
            imageData = imageData,
            savedImagePath = savedImagePath,
            imageFailure = imageFailure,
            rawPayload = itemObj,
        )
    }

    private fun extractHookPromptText(itemObj: JsonObject): String {
        val frags = itemObj["fragments"] as? JsonArray ?: return itemObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return frags.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
            .joinToString("\n")
    }

    private fun extractMcpToolCallText(itemObj: JsonObject): String {
        val resObj = itemObj["result"] as? JsonObject
        if (resObj != null) {
            val parts = mutableListOf<String>()
            (resObj["content"] as? JsonArray)?.forEach { el ->
                when (el) {
                    is JsonPrimitive -> el.contentOrNull?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
                    is JsonObject -> {
                        val txt = el["text"]?.jsonPrimitive?.contentOrNull
                            ?: el["uri"]?.jsonPrimitive?.contentOrNull
                            ?: CodexWireCodec.json.encodeToString(JsonObject.serializer(), el)
                        if (txt.isNotBlank()) parts.add(txt)
                    }
                    else -> parts.add(el.toString())
                }
            }
            val structured = resObj["structuredContent"]
            if (structured != null && structured !is JsonNull && parts.isEmpty()) {
                parts.add(CodexWireCodec.json.encodeToString(JsonElement.serializer(), structured))
            }
            if (parts.isNotEmpty()) return parts.joinToString("\n")
        }
        val errMsg = (itemObj["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
        if (!errMsg.isNullOrBlank()) return errMsg
        return itemObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    private fun extractDynamicToolCallText(itemObj: JsonObject): String {
        val contentItems = itemObj["contentItems"] as? JsonArray
        if (contentItems != null && contentItems.isNotEmpty()) {
            val parts = contentItems.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                o["text"]?.jsonPrimitive?.contentOrNull
                    ?: o["imageUrl"]?.jsonPrimitive?.contentOrNull
                    ?: o["audioUrl"]?.jsonPrimitive?.contentOrNull
            }
            if (parts.isNotEmpty()) return parts.joinToString("\n")
        }
        return itemObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    private fun extractFunctionCallOutputText(itemObj: JsonObject): String {
        val out = itemObj["output"] ?: return itemObj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        return when (out) {
            is JsonPrimitive -> out.contentOrNull.orEmpty()
            is JsonArray -> out.mapNotNull { el ->
                (el as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull ?: el.toString()
            }.joinToString("\n")
            is JsonObject -> out["text"]?.jsonPrimitive?.contentOrNull
                ?: CodexWireCodec.json.encodeToString(JsonObject.serializer(), out)
        }
    }

    private fun parseCommandActions(arr: JsonArray?): List<CommandActionInfo> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val t = o["type"]?.jsonPrimitive?.contentOrNull ?: "unknown"
            CommandActionInfo(
                type = t,
                command = o["command"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                name = o["name"]?.jsonPrimitive?.contentOrNull,
                path = o["path"]?.jsonPrimitive?.contentOrNull,
                query = o["query"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    private fun parseFileChanges(arr: JsonArray?): List<FileChangeEntry> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val path = o["path"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val kindObj = o["kind"]
            val kindType = (kindObj as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
                ?: runCatching { kindObj?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?: "update"
            val movePath = (kindObj as? JsonObject)?.get("movePath")?.jsonPrimitive?.contentOrNull
                ?: (kindObj as? JsonObject)?.get("move_path")?.jsonPrimitive?.contentOrNull
            FileChangeEntry(
                path = path,
                kind = kindType,
                movePath = movePath,
                diff = o["diff"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    private fun parseWebSearchAction(obj: JsonObject?): WebSearchActionInfo? {
        if (obj == null) return null
        val t = obj["type"]?.jsonPrimitive?.contentOrNull ?: "search"
        return WebSearchActionInfo(
            type = t,
            query = obj["query"]?.jsonPrimitive?.contentOrNull,
            queries = (obj["queries"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            url = obj["url"]?.jsonPrimitive?.contentOrNull,
            pattern = obj["pattern"]?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun parseWebSearchResults(arr: JsonArray?): List<WebSearchResultLink> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val url = o["url"]?.jsonPrimitive?.contentOrNull
                ?: o["link"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val title = o["title"]?.jsonPrimitive?.contentOrNull ?: url
            val snippet = o["snippet"]?.jsonPrimitive?.contentOrNull
                ?: o["description"]?.jsonPrimitive?.contentOrNull
            WebSearchResultLink(title = title, url = url, snippet = snippet)
        }
    }

    private fun parseCollabAgentStates(obj: JsonObject?): List<CollabAgentStateEntry> {
        if (obj == null) return emptyList()
        return obj.entries.map { (agentId, stElem) ->
            val stObj = stElem as? JsonObject
            CollabAgentStateEntry(
                agentId = agentId,
                status = stObj?.get("status")?.jsonPrimitive?.contentOrNull ?: "running",
                message = stObj?.get("message")?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    private fun parseUserAttachments(arr: JsonArray?): List<UserMessageAttachment> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val part = el as? JsonObject ?: return@mapNotNull null
            when (val kind = part["type"]?.jsonPrimitive?.contentOrNull) {
                "skill" -> UserMessageAttachment(
                    kind = "skill",
                    label = "$${part["name"]?.jsonPrimitive?.contentOrNull.orEmpty()}",
                    pathOrUrl = part["path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
                "mention" -> UserMessageAttachment(
                    kind = "mention",
                    label = "@${part["name"]?.jsonPrimitive?.contentOrNull.orEmpty()}",
                    pathOrUrl = part["path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
                "image" -> UserMessageAttachment(
                    kind = "image",
                    label = "Image",
                    pathOrUrl = part["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
                "localImage" -> {
                    val p = part["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    UserMessageAttachment(
                        kind = "localImage",
                        label = p.substringAfterLast('/').ifBlank { "Image" },
                        pathOrUrl = p,
                    )
                }
                "audio", "localAudio" -> UserMessageAttachment(
                    kind = kind,
                    label = "Audio",
                    pathOrUrl = part["path"]?.jsonPrimitive?.contentOrNull
                        ?: part["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
                else -> null
            }
        }
    }

    private fun parseMemoryCitations(obj: JsonObject?): List<MemoryCitationEntry> {
        val entries = obj?.get("entries") as? JsonArray ?: return emptyList()
        return entries.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val path = o["path"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            MemoryCitationEntry(
                path = path,
                lineStart = o["lineStart"]?.jsonPrimitive?.intOrNull ?: 0,
                lineEnd = o["lineEnd"]?.jsonPrimitive?.intOrNull ?: 0,
                note = o["note"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    private fun parseAsyncQuestions(arr: JsonArray?): List<AsyncFollowUpQuestion> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val q = o["question"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val opts = (o["options"] as? JsonArray)?.mapNotNull { oe ->
                val oo = oe as? JsonObject ?: return@mapNotNull null
                val lbl = oo["label"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                ToolUserInputOption(label = lbl, description = oo["description"]?.jsonPrimitive?.contentOrNull.orEmpty())
            }.orEmpty()
            AsyncFollowUpQuestion(
                id = o["id"]?.jsonPrimitive?.contentOrNull ?: q.hashCode().toString(),
                header = o["header"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                question = q,
                options = opts,
            )
        }
    }

    private fun summarizeGuardianAction(actionObj: JsonObject): String {
        return when (actionObj["type"]?.jsonPrimitive?.contentOrNull) {
            "command" -> actionObj["command"]?.jsonPrimitive?.contentOrNull ?: "command"
            "execve" -> actionObj["program"]?.jsonPrimitive?.contentOrNull ?: "execve"
            "applyPatch" -> "patch (${(actionObj["files"] as? JsonArray)?.size ?: 0} files)"
            "networkAccess" -> actionObj["host"]?.jsonPrimitive?.contentOrNull ?: "network"
            "mcpToolCall" -> "${actionObj["server"]?.jsonPrimitive?.contentOrNull.orEmpty()}/${actionObj["toolName"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
            "writeStdin" -> "stdin → ${actionObj["processId"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
            "requestPermissions" -> actionObj["reason"]?.jsonPrimitive?.contentOrNull ?: "permissions"
            else -> actionObj["type"]?.jsonPrimitive?.contentOrNull ?: "action"
        }
    }

    private fun extractChangesDiff(changes: JsonArray?): String {
        if (changes == null || changes.isEmpty()) return ""
        return buildString {
            for (el in changes) {
                val ch = el as? JsonObject ?: continue
                val path = ch["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val diff = ch["diff"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (diff.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    if (!diff.startsWith("diff --git") && !diff.startsWith("--- ") && path.isNotBlank()) {
                        appendLine("--- a/$path")
                        appendLine("+++ b/$path")
                    }
                    append(diff.trimEnd())
                }
            }
        }
    }

    private fun buildCollabAgentSummary(itemObj: JsonObject): String = buildString {
        val prompt = itemObj["prompt"]?.jsonPrimitive?.contentOrNull?.trim()
        val model = itemObj["model"]?.jsonPrimitive?.contentOrNull?.trim()
        if (!model.isNullOrBlank()) appendLine("Model: $model")
        if (!prompt.isNullOrBlank()) appendLine(prompt)
        val states = itemObj["agentsStates"] as? JsonObject
        if (states != null && states.isNotEmpty()) {
            states.entries.forEach { (agentId, stElem) ->
                val stObj = stElem as? JsonObject
                val st = stObj?.get("status")?.jsonPrimitive?.contentOrNull ?: "running"
                val msg = stObj?.get("message")?.jsonPrimitive?.contentOrNull
                append("• ${agentId.take(10)}: $st")
                if (!msg.isNullOrBlank()) append(" — ${msg.take(120)}")
                appendLine()
            }
        }
    }.trim()

    private fun extractUserMessageText(itemObj: JsonObject): String {
        val arr = itemObj["content"] as? JsonArray ?: return ""
        return arr.mapNotNull { elem ->
            val part = elem as? JsonObject ?: return@mapNotNull null
            when (part["type"]?.jsonPrimitive?.contentOrNull) {
                "text" -> part["text"]?.jsonPrimitive?.contentOrNull
                "skill" -> "$${part["name"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
                "mention" -> "@${part["name"]?.jsonPrimitive?.contentOrNull.orEmpty()}"
                "image", "localImage" -> null // Rendered visually via attachments strip; fallback below if only images
                else -> part["text"]?.jsonPrimitive?.contentOrNull
            }
        }.joinToString("\n").ifBlank {
            if (arr.any { (it as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull in setOf("image", "localImage") }) {
                "[image]"
            } else {
                ""
            }
        }
    }

    private fun joinStringArray(elem: JsonElement?, separator: String = "\n"): String {
        val arr = elem as? JsonArray ?: return ""
        return arr.mapNotNull { it.jsonPrimitive.contentOrNull }.joinToString(separator)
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
        return appendDeltaString(
            state = state,
            itemId = itemId,
            delta = delta,
            turnId = obj["turnId"]?.jsonPrimitive?.contentOrNull,
            fallbackType = fallbackType,
            toSummary = toSummary,
        )
    }

    private fun appendDeltaString(
        state: CodexSessionState,
        itemId: String,
        delta: String,
        turnId: String?,
        fallbackType: ThreadItemType,
        toSummary: Boolean,
    ): CodexSessionState {
        // Active streaming items are almost always at the tail; indexOfLast avoids O(N) head scans.
        val idx = state.items.indexOfLast { it.id == itemId }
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
                    turnId = turnId ?: state.activeTurnId,
                    text = if (toSummary) "" else delta,
                    summary = if (toSummary) delta else "",
                    completed = false,
                ),
            )
        }
        return state.copy(items = mutable, streamRevision = state.streamRevision + 1L)
    }
}
