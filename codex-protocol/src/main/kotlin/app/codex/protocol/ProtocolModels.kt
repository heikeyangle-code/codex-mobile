package app.codex.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// ============================================================================
// Account, Auth, Quotas & Rate Limits (account.rs)
// ============================================================================

@Serializable
sealed interface Account {
    @Serializable
    @SerialName("apiKey")
    data object ApiKey : Account

    @Serializable
    @SerialName("chatgpt")
    data class Chatgpt(
        val email: String? = null,
        val planType: String? = null,
        val workspaceName: String? = null,
    ) : Account

    @Serializable
    @SerialName("amazonBedrock")
    data class AmazonBedrock(
        val usesCodexManagedCredentials: Boolean = false,
    ) : Account

    @Serializable
    @SerialName("gcp")
    data object Gcp : Account
}

@Serializable
data class GetAccountParams(
    val refreshToken: Boolean = false,
)

@Serializable
data class GetAccountResponse(
    val account: Account? = null,
    val userId: String? = null,
    val requiresOpenaiAuth: Boolean = false,
)

@Serializable
sealed interface LoginAccountResponse {
    @Serializable
    @SerialName("apiKey")
    data object ApiKey : LoginAccountResponse

    @Serializable
    @SerialName("chatgpt")
    data class Chatgpt(
        val loginId: String,
        val authUrl: String,
    ) : LoginAccountResponse

    @Serializable
    @SerialName("chatgptDeviceCode")
    data class ChatgptDeviceCode(
        val loginId: String,
        val verificationUrl: String,
        val userCode: String,
    ) : LoginAccountResponse

    @Serializable
    @SerialName("chatgptAuthTokens")
    data object ChatgptAuthTokens : LoginAccountResponse

    @Serializable
    @SerialName("amazonBedrock")
    data object AmazonBedrock : LoginAccountResponse
}

@Serializable
data class CancelLoginAccountParams(
    val loginId: String,
)

@Serializable
data class RateLimitWindow(
    val usedPercent: Int = 0,
    val windowDurationMins: Long? = null,
    val resetsAt: Long? = null,
)

@Serializable
data class CreditsSnapshot(
    val hasCredits: Boolean = false,
    val unlimited: Boolean = false,
    val balance: String? = null,
)

@Serializable
data class RateLimitSnapshot(
    val limitId: String? = null,
    val limitName: String? = null,
    val normalModelSlug: String? = null,
    val primary: RateLimitWindow? = null,
    val secondary: RateLimitWindow? = null,
    val credits: CreditsSnapshot? = null,
    val spendControlReached: Boolean? = null,
    val planType: String? = null,
)

@Serializable
data class GetAccountRateLimitsResponse(
    val ordinaryUsageAllowed: Boolean? = null,
    val rateLimits: RateLimitSnapshot = RateLimitSnapshot(),
    val rateLimitsByLimitId: Map<String, RateLimitSnapshot>? = null,
    val accountId: String? = null,
)

// ============================================================================
// Models, Native Model Providers & Config (model.rs, model_provider.rs, config.rs)
// ============================================================================

@Serializable
data class ReasoningEffortOption(
    val reasoningEffort: ReasoningEffort,
    val description: String = "",
)

@Serializable
data class ModelInfo(
    val id: String,
    val model: String,
    val displayName: String = "",
    val description: String = "",
    val upgrade: String? = null,
    val modelSpecialty: String? = null,
    val hidden: Boolean = false,
    val supportedReasoningEfforts: List<ReasoningEffortOption> = emptyList(),
    val defaultReasoningEffort: ReasoningEffort = ReasoningEffort.Medium,
    val inputModalities: List<String> = listOf("text"),
    val supportsPersonality: Boolean = false,
    val defaultServiceTier: String? = null,
    val isDefault: Boolean = false,
) {
    val label: String get() = displayName.ifBlank { model }
    val supportsVision: Boolean get() = inputModalities.any { it.equals("image", ignoreCase = true) }
}

@Serializable
data class ModelListParams(
    val cursor: String? = null,
    val limit: Int? = null,
    val includeHidden: Boolean = false,
)

@Serializable
data class ModelListResponse(
    val data: List<ModelInfo> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class ModelProviderSummary(
    val id: String,
    val name: String,
    val canEdit: Boolean = false,
    val baseUrl: String? = null,
    val settings: JsonObject = JsonObject(emptyMap()),
)

@Serializable
data class ModelProviderListResponse(
    val data: List<ModelProviderSummary> = emptyList(),
    val defaultProviderId: String = "openai",
    val canChangeDefault: Boolean = true,
)

@Serializable
enum class MergeStrategy {
    @SerialName("replace")
    Replace,

    @SerialName("upsert")
    Upsert,
}

@Serializable
data class ConfigEdit(
    val keyPath: String,
    val value: JsonElement,
    val mergeStrategy: MergeStrategy = MergeStrategy.Replace,
)

@Serializable
data class ConfigReadParams(
    val includeLayers: Boolean = false,
    val cwd: String? = null,
)

@Serializable
data class ConfigReadResponse(
    val config: JsonObject = JsonObject(emptyMap()),
    val origins: JsonObject = JsonObject(emptyMap()),
    val layers: JsonElement? = null,
)

@Serializable
data class ConfigValueWriteParams(
    val keyPath: String,
    val value: JsonElement,
    val mergeStrategy: MergeStrategy = MergeStrategy.Replace,
    val filePath: String? = null,
    val expectedVersion: String? = null,
)

@Serializable
data class ConfigBatchWriteParams(
    val edits: List<ConfigEdit>,
    val filePath: String? = null,
    val expectedVersion: String? = null,
    val reloadUserConfig: Boolean = true,
)

@Serializable
data class ConfigWriteResponse(
    val status: String = "ok",
    val version: String = "",
    val filePath: String = "",
)

@Serializable
data class ExperimentalFeature(
    val name: String,
    val stage: String = "",
    val displayName: String? = null,
    val description: String? = null,
    val enabled: Boolean = false,
    val defaultEnabled: Boolean = false,
)

@Serializable
data class ExperimentalFeatureListResponse(
    val data: List<ExperimentalFeature> = emptyList(),
    val nextCursor: String? = null,
)

// ============================================================================
// Threads, Turns, UserInput, Token Usage & Plans (thread.rs, turn.rs)
// ============================================================================

@Serializable
sealed interface UserInput {
    @Serializable
    @SerialName("text")
    data class Text(
        val text: String,
    ) : UserInput

    @Serializable
    @SerialName("image")
    data class Image(
        val url: String,
        val detail: String? = null,
    ) : UserInput

    @Serializable
    @SerialName("localImage")
    data class LocalImage(
        val path: String,
        val detail: String? = null,
    ) : UserInput

    @Serializable
    @SerialName("skill")
    data class Skill(
        val name: String,
        val path: String,
    ) : UserInput

    @Serializable
    @SerialName("mention")
    data class Mention(
        val name: String,
        val path: String,
    ) : UserInput
}

@Serializable
data class TokenUsageBreakdown(
    val totalTokens: Long = 0L,
    val inputTokens: Long = 0L,
    val cachedInputTokens: Long = 0L,
    val cacheWriteInputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val reasoningOutputTokens: Long = 0L,
)

@Serializable
data class ThreadTokenUsage(
    val total: TokenUsageBreakdown = TokenUsageBreakdown(),
    val last: TokenUsageBreakdown = TokenUsageBreakdown(),
    val modelContextWindow: Long? = null,
) {
    val contextUsedPercent: Float?
        get() {
            val window = modelContextWindow ?: return null
            if (window <= 0L) return null
            return (last.inputTokens.toFloat() / window.toFloat()).coerceIn(0f, 1f)
        }
}

@Serializable
data class TurnError(
    val message: String = "",
    val additionalDetails: String? = null,
)

@Serializable
data class TurnRecord(
    val id: String,
    val items: List<JsonObject> = emptyList(),
    val status: String = "completed",
    val error: TurnError? = null,
    val startedAt: Long? = null,
    val completedAt: Long? = null,
    val durationMs: Long? = null,
)

@Serializable
data class ThreadRecord(
    val id: String,
    val preview: String = "",
    val name: String? = null,
    val modelProvider: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val cwd: String = "",
    val cliVersion: String = "",
    val archived: Boolean = false,
    val status: JsonElement? = null,
    val turns: List<TurnRecord> = emptyList(),
) {
    val displayTitle: String
        get() = name?.takeIf { it.isNotBlank() }
            ?: preview.lineSequence().firstOrNull { it.isNotBlank() }?.take(64)
            ?: id.take(12)
}

@Serializable
data class ThreadStartParams(
    val model: String? = null,
    val modelProvider: String? = null,
    val serviceTier: ServiceTier? = null,
    val cwd: String? = null,
    val approvalPolicy: AskForApproval? = AskForApproval.OnRequest,
    val approvalsReviewer: ApprovalsReviewer? = null,
    val sandbox: String? = null,
    val config: JsonObject? = null,
    val baseInstructions: String? = null,
    val developerInstructions: String? = null,
    val ephemeral: Boolean? = null,
)

@Serializable
data class ThreadStartResponse(
    val thread: ThreadRecord,
    val model: String = "",
    val modelProvider: String = "",
    val serviceTier: String? = null,
    val cwd: String = "",
    val approvalPolicy: AskForApproval = AskForApproval.OnRequest,
    val approvalsReviewer: ApprovalsReviewer = ApprovalsReviewer.User,
    val sandbox: SandboxPolicy = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled),
    val reasoningEffort: ReasoningEffort? = null,
)

@Serializable
data class ThreadResumeParams(
    val threadId: String,
    val model: String? = null,
    val modelProvider: String? = null,
    val serviceTier: ServiceTier? = null,
    val cwd: String? = null,
    val approvalPolicy: AskForApproval? = null,
    val approvalsReviewer: ApprovalsReviewer? = null,
    val sandbox: String? = null,
    val config: JsonObject? = null,
)

@Serializable
data class ThreadResumeResponse(
    val thread: ThreadRecord,
    val model: String = "",
    val modelProvider: String = "",
    val serviceTier: String? = null,
    val cwd: String = "",
    val approvalPolicy: AskForApproval = AskForApproval.OnRequest,
    val approvalsReviewer: ApprovalsReviewer = ApprovalsReviewer.User,
    val sandbox: SandboxPolicy = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled),
    val reasoningEffort: ReasoningEffort? = null,
    val turnsBackwardsCursor: String? = null,
)

@Serializable
data class ThreadListParams(
    val cursor: String? = null,
    val limit: Int? = 40,
    val archived: Boolean? = false,
    val cwd: String? = null,
    val searchTerm: String? = null,
)

@Serializable
data class ThreadListResponse(
    val data: List<ThreadRecord> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
data class ThreadReadParams(
    val threadId: String,
    val includeTurns: Boolean = true,
)

@Serializable
data class ThreadReadResponse(
    val thread: ThreadRecord,
)

@Serializable
data class ThreadRevertParams(
    val threadId: String,
    val beforeTurnId: String,
)

@Serializable
data class TurnStartParams(
    val threadId: String,
    val input: List<UserInput>,
    val cwd: String? = null,
    val approvalPolicy: AskForApproval? = null,
    val approvalsReviewer: ApprovalsReviewer? = null,
    val sandboxPolicy: SandboxPolicy? = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled),
    val model: String? = null,
    val serviceTier: ServiceTier? = null,
    val effort: ReasoningEffort? = null,
    val collaborationMode: JsonObject? = null,
)

@Serializable
data class TurnStartResponse(
    val turn: TurnRecord,
)

@Serializable
data class TurnSteerParams(
    val threadId: String,
    val expectedTurnId: String,
    val input: List<UserInput>,
)

@Serializable
data class TurnInterruptParams(
    val threadId: String,
    val turnId: String,
)

@Serializable
data class ReviewStartParams(
    val threadId: String,
    val target: JsonObject,
    val delivery: String? = "inline",
)

@Serializable
data class TurnPlanStep(
    val step: String,
    val status: String = "pending",
)

@Serializable
data class TurnPlanUpdate(
    val explanation: String? = null,
    val plan: List<TurnPlanStep> = emptyList(),
)

@Serializable
data class AutoApprovalReviewInfo(
    val itemId: String,
    val status: String,
    val riskLevel: String? = null,
    val rationale: String? = null,
)

// ============================================================================
// Ecosystem & Workspace Models (Skills, Plugins, MCP, Apps, Remote Control, FS)
// ============================================================================

@Serializable
data class SkillMetadata(
    val name: String,
    val description: String = "",
    val path: String = "",
    val scope: String = "",
    val enabled: Boolean = true,
)

@Serializable
data class PluginSummary(
    val id: String,
    val name: String = "",
    val description: String = "",
    val installed: Boolean = false,
    val enabled: Boolean = false,
)

@Serializable
data class McpServerStatus(
    val name: String,
    val authStatus: String = "unsupported",
    val tools: JsonObject = JsonObject(emptyMap()),
    val toolsError: String? = null,
    val httpUrl: String? = null,
) {
    val toolCount: Int get() = tools.size
}

@Serializable
data class AppInfo(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val isEnabled: Boolean = false,
    val isAccessible: Boolean = false,
)

@Serializable
data class RemoteControlStatus(
    val enabled: Boolean = false,
    val connected: Boolean = false,
    val activeClients: Int = 0,
)

@Serializable
data class FuzzyFileSearchResult(
    val root: String = "",
    val path: String = "",
    @SerialName("match_type")
    val matchType: String = "file",
    @SerialName("file_name")
    val fileName: String = "",
    val score: Int = 0,
)

@Serializable
data class FuzzyFileSearchResponse(
    val files: List<FuzzyFileSearchResult> = emptyList(),
)

@Serializable
data class CommandExecResult(
    val exitCode: Int = 0,
    val stdout: String = "",
    val stderr: String = "",
)

// ============================================================================
// Server -> Client Interactive Approval & Elicitation Responses (item.rs, mcp.rs, permissions.rs)
// ============================================================================

@Serializable
enum class CommandExecutionApprovalDecision {
    @SerialName("accept")
    Accept,

    @SerialName("acceptForSession")
    AcceptForSession,

    @SerialName("decline")
    Decline,

    @SerialName("cancel")
    Cancel,
}

@Serializable
data class CommandExecutionApprovalResponse(
    val decision: CommandExecutionApprovalDecision,
)

@Serializable
enum class FileChangeApprovalDecision {
    @SerialName("accept")
    Accept,

    @SerialName("acceptForSession")
    AcceptForSession,

    @SerialName("decline")
    Decline,

    @SerialName("cancel")
    Cancel,
}

@Serializable
data class FileChangeApprovalResponse(
    val decision: FileChangeApprovalDecision,
)

@Serializable
data class ToolUserInputOption(
    val label: String,
    val description: String = "",
)

@Serializable
data class ToolUserInputQuestion(
    val id: String,
    val header: String = "",
    val question: String = "",
    val isOther: Boolean = false,
    val isSecret: Boolean = false,
    val options: List<ToolUserInputOption>? = null,
)

@Serializable
data class ToolUserInputParams(
    val threadId: String = "",
    val turnId: String = "",
    val itemId: String = "",
    val questions: List<ToolUserInputQuestion> = emptyList(),
    val isBlocking: Boolean = true,
)

@Serializable
data class ToolUserInputAnswer(
    val answers: List<String>,
)

@Serializable
data class ToolUserInputResponse(
    val answers: Map<String, ToolUserInputAnswer>,
)

@Serializable
enum class McpElicitationAction {
    @SerialName("accept")
    Accept,

    @SerialName("decline")
    Decline,

    @SerialName("cancel")
    Cancel,
}

@Serializable
data class McpElicitationResponse(
    val action: McpElicitationAction,
    val content: JsonElement? = null,
)

@Serializable
enum class PermissionGrantScope {
    @SerialName("turn")
    Turn,

    @SerialName("session")
    Session,
}

@Serializable
data class PermissionsApprovalResponse(
    val permissions: JsonObject = JsonObject(emptyMap()),
    val scope: PermissionGrantScope = PermissionGrantScope.Turn,
)
