package app.codex.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// ============================================================================
// Account, Auth, Quotas, Sessions, Usage & Rate Limits (v2/account.rs)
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
data class WorkspaceRouting(
    val chatgptAccountId: String = "",
    val backendOrigin: String = "",
    val accountRoutingOverride: String = "",
)

@Serializable
data class GetAccountResponse(
    val account: Account? = null,
    val userId: String? = null,
    val requiresOpenaiAuth: Boolean = false,
    val workspaceRouting: WorkspaceRouting? = null,
)

@Serializable
data class GetAuthStatusResponse(
    val authMethod: String? = null,
    val authToken: String? = null,
    val requiresOpenaiAuth: Boolean? = null,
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
data class AccountSessionWorkspace(
    val accountId: String,
    val name: String? = null,
    val imageUrl: String? = null,
    val kind: String? = null,
)

@Serializable
data class AccountSession(
    val sessionId: String,
    val email: String? = null,
    val userId: String? = null,
    val displayName: String? = null,
    val imageUrl: String? = null,
    val lastUsedAt: Long = 0L,
    val isActive: Boolean = false,
    val selectedWorkspaceAccountId: String? = null,
    val workspaces: List<AccountSessionWorkspace> = emptyList(),
)

@Serializable
data class AccountSessionsResponse(
    val activeSessionId: String? = null,
    val sessions: List<AccountSession> = emptyList(),
)

@Serializable
data class AccountSecuritySetupAction(
    val label: String = "",
    val url: String = "",
)

@Serializable
data class AccountSecuritySetupNotice(
    val accountId: String = "",
    val userId: String = "",
    val title: String = "",
    val description: String = "",
    val action: AccountSecuritySetupAction = AccountSecuritySetupAction(),
)

@Serializable
data class WorkspaceMessage(
    val messageId: String = "",
    val messageType: String = "",
    val messageBody: String = "",
    val createdAt: Long? = null,
    val archivedAt: Long? = null,
)

@Serializable
data class GetWorkspaceMessagesResponse(
    val featureEnabled: Boolean = false,
    val messages: List<WorkspaceMessage> = emptyList(),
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
data class RateLimitResetCredit(
    val id: String = "",
    val resetType: String = "",
    val status: String = "",
    val grantedAt: Long = 0L,
    val expiresAt: Long? = null,
    val title: String? = null,
    val description: String? = null,
)

@Serializable
data class RateLimitResetCreditsSummary(
    val availableCount: Long = 0L,
    val credits: List<RateLimitResetCredit>? = null,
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
    val rateLimitReachedType: String? = null,
)

@Serializable
data class GetAccountRateLimitsResponse(
    val ordinaryUsageAllowed: Boolean? = null,
    val rateLimits: RateLimitSnapshot = RateLimitSnapshot(),
    val rateLimitsByLimitId: Map<String, RateLimitSnapshot>? = null,
    val rateLimitResetCredits: RateLimitResetCreditsSummary? = null,
    val accountId: String? = null,
)

@Serializable
data class AccountTokenUsageSummary(
    val lifetimeTokens: Long? = null,
    val peakDailyTokens: Long? = null,
    val longestRunningTurnSec: Long? = null,
    val currentStreakDays: Long? = null,
    val longestStreakDays: Long? = null,
)

@Serializable
data class AccountTokenUsageDailyBucket(
    val startDate: String = "",
    val tokens: Long = 0L,
)

@Serializable
data class AccountTokenUsageResponse(
    val summary: AccountTokenUsageSummary = AccountTokenUsageSummary(),
    val dailyUsageBuckets: List<AccountTokenUsageDailyBucket>? = null,
)

@Serializable
data class GatewayOAuthStatusResponse(
    val providerId: String = "",
    val providerName: String = "",
    val required: Boolean = false,
    val supportsDeviceAuth: Boolean = false,
    val status: String? = null,
    val error: String? = null,
)

// ============================================================================
// Models, Native Model Providers, Permissions & Config (model.rs, config.rs)
// ============================================================================

@Serializable
data class ReasoningEffortOption(
    val reasoningEffort: ReasoningEffort,
    val description: String = "",
)

@Serializable
data class ModelUpgradeInfo(
    val model: String = "",
    val upgradeCopy: String? = null,
    val modelLink: String? = null,
    val migrationMarkdown: String? = null,
    val retirementAt: Long? = null,
)

@Serializable
data class ModelAvailabilityNux(
    val message: String = "",
)

@Serializable
data class ModelServiceTier(
    val id: String = "",
    val name: String = "",
    val description: String = "",
)

@Serializable
data class ModelInfo(
    val id: String,
    val model: String,
    val displayName: String = "",
    val description: String = "",
    val upgrade: String? = null,
    val upgradeInfo: ModelUpgradeInfo? = null,
    val availabilityNux: ModelAvailabilityNux? = null,
    val modelSpecialty: String? = null,
    val hidden: Boolean = false,
    val supportedReasoningEfforts: List<ReasoningEffortOption> = emptyList(),
    val defaultReasoningEffort: ReasoningEffort = ReasoningEffort.Medium,
    val inputModalities: List<String> = listOf("text"),
    val supportsPersonality: Boolean = false,
    val multiAgentVersion: String? = null,
    val additionalSpeedTiers: List<String> = emptyList(),
    val serviceTiers: List<ModelServiceTier> = emptyList(),
    val defaultServiceTier: String? = null,
    val isDefault: Boolean = false,
) {
    val label: String get() = displayName.ifBlank { model }
    val supportsVision: Boolean get() = inputModalities.any { it.equals("image", ignoreCase = true) }
}

@Serializable
data class ModelListParams(
    val modelProvider: String? = null,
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
data class ModelProviderCapabilities(
    val imageGeneration: Boolean = false,
    val webSearch: Boolean = false,
)

@Serializable
data class CollaborationModeMask(
    val name: String = "",
    val mode: String? = null,
    val model: String? = null,
    @SerialName("reasoning_effort")
    val reasoningEffort: ReasoningEffort? = null,
)

@Serializable
data class PermissionProfileSummary(
    val id: String,
    val description: String? = null,
    val allowed: Boolean = true,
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
    val announcement: String? = null,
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
    val model: String? = null,
    val reasoningEffort: ReasoningEffort? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val recencyAt: Long? = null,
    val cwd: String = "",
    val cliVersion: String = "",
    val archived: Boolean = false,
    val ephemeral: Boolean = false,
    val projectId: String? = null,
    val section: ThreadSectionRecord? = null,
    val gitInfo: ThreadGitInfo? = null,
    val parentThreadId: String? = null,
    val forkedFromId: String? = null,
    val attachedToThreadId: String? = null,
    val historyMode: String = "legacy",
    val agentNickname: String? = null,
    val agentRole: String? = null,
    val status: JsonElement? = null,
    val turns: List<TurnRecord> = emptyList(),
) {
    val displayTitle: String
        get() = name?.takeIf { it.isNotBlank() }
            ?: preview.lineSequence().firstOrNull { it.isNotBlank() }?.take(64)
            ?: id.take(12)

    val statusType: String
        get() = (status as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull
            ?: runCatching { status?.jsonPrimitive?.contentOrNull }.getOrNull()
            ?: "idle"

    val activeFlags: List<String>
        get() = ((status as? JsonObject)?.get("activeFlags") as? JsonArray)
            ?.mapNotNull { it.jsonPrimitive.contentOrNull }
            .orEmpty()

    val isWaitingForUser: Boolean
        get() = activeFlags.any { it == "waitingOnApproval" || it == "waitingOnUserInput" }

    val isActive: Boolean
        get() = statusType.equals("active", ignoreCase = true)

    val isSubAgent: Boolean
        get() = !parentThreadId.isNullOrBlank() || !agentRole.isNullOrBlank() || !agentNickname.isNullOrBlank()

    /** Matches upstream `codex-rs/tui/src/multi_agents.rs` `format_agent_picker_item_name`. */
    val formattedAgentLabel: String
        get() {
            val nick = agentNickname?.trim()?.takeIf { it.isNotEmpty() }
            val role = agentRole?.trim()?.takeIf { it.isNotEmpty() }
            return when {
                nick != null && role != null -> "$nick [$role]"
                nick != null -> nick
                role != null -> "[$role]"
                else -> displayTitle
            }
        }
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
    val projectId: String? = null,
    val persistExtendedHistory: Boolean? = null,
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
    val itemsBackwardsCursor: String? = null,
)

@Serializable
data class ThreadListParams(
    val cursor: String? = null,
    val limit: Int? = 40,
    val archived: Boolean? = false,
    val cwd: String? = null,
    val searchTerm: String? = null,
    val sortKey: String? = null,
    val sortDirection: String? = null,
    val sectionId: String? = null,
    val projectId: String? = null,
    val parentThreadId: String? = null,
    val ancestorThreadId: String? = null,
    val attachedToThreadId: String? = null,
    val modelProviders: List<String>? = null,
    val sourceKinds: List<String>? = null,
    val currentAccountOnly: Boolean? = null,
    val useStateDbOnly: Boolean? = null,
)

@Serializable
data class ThreadListResponse(
    val data: List<ThreadRecord> = emptyList(),
    val readStates: Map<String, ThreadReadState>? = null,
    val nextCursor: String? = null,
    val backwardsCursor: String? = null,
)

@Serializable
data class ThreadReadParams(
    val threadId: String,
    val includeTurns: Boolean = true,
)

@Serializable
data class ThreadReadResponse(
    val thread: ThreadRecord,
    val readState: ThreadReadState? = null,
)

@Serializable
data class ThreadRevertParams(
    val threadId: String,
    val beforeTurnId: String,
)

@Serializable
enum class CollaborationModeKind {
    @SerialName("plan")
    Plan,

    @SerialName("default")
    Default,
}

/**
 * Exact upstream `codex_protocol::config_types::Settings` wire schema
 * (snake_case fields: `model`, `reasoning_effort`, `developer_instructions`).
 */
@Serializable
data class CollaborationModeSettings(
    val model: String,
    @SerialName("reasoning_effort")
    val reasoningEffort: ReasoningEffort? = null,
    @SerialName("developer_instructions")
    val developerInstructions: String? = null,
)

@Serializable
data class CollaborationMode(
    val mode: CollaborationModeKind,
    val settings: CollaborationModeSettings,
)

@Serializable
data class TurnStartParams(
    val threadId: String,
    val input: List<UserInput>,
    val cwd: String? = null,
    val approvalPolicy: AskForApproval? = null,
    val approvalsReviewer: ApprovalsReviewer? = null,
    val sandboxPolicy: SandboxPolicy? = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled),
    val permissions: String? = null,
    val model: String? = null,
    val serviceTier: ServiceTier? = null,
    val effort: ReasoningEffort? = null,
    val collaborationMode: CollaborationMode? = null,
    val clientUserMessageId: String? = null,
)

@Serializable
data class TurnStartResponse(
    val turn: TurnRecord,
)

@Serializable
data class TurnSettingsUpdateParams(
    val threadId: String,
    val turnId: String,
    val approvalsReviewer: ApprovalsReviewer? = null,
    val model: String? = null,
    val effort: ReasoningEffort? = null,
    val serviceTier: String? = null,
)

@Serializable
data class TurnSteerParams(
    val threadId: String,
    val expectedTurnId: String,
    val input: List<UserInput>,
    val clientUserMessageId: String? = null,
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
    val userAuthorization: String? = null,
    val reviewId: String? = null,
    val actionSummary: String? = null,
    val rawEvent: JsonObject? = null,
)

// ============================================================================
// Ecosystem & Workspace Models (Skills, Plugins, MCP, Apps, Remote Control, FS)
// ============================================================================

@Serializable
data class SkillInterfaceInfo(
    val displayName: String? = null,
    val shortDescription: String? = null,
    val brandColor: String? = null,
    val defaultPrompt: String? = null,
)

@Serializable
data class SkillMetadata(
    val name: String,
    val description: String = "",
    val shortDescription: String? = null,
    val `interface`: SkillInterfaceInfo? = null,
    val path: String = "",
    val scope: String = "",
    val enabled: Boolean = true,
    val pluginId: String? = null,
) {
    val displayName: String
        get() = `interface`?.displayName?.takeIf { it.isNotBlank() } ?: name
    val displayDescription: String
        get() = shortDescription?.takeIf { it.isNotBlank() }
            ?: `interface`?.shortDescription?.takeIf { it.isNotBlank() }
            ?: description
}

@Serializable
data class PluginInterfaceInfo(
    val displayName: String? = null,
    val shortDescription: String? = null,
    val longDescription: String? = null,
    val developerName: String? = null,
    val category: String? = null,
    val capabilities: List<String> = emptyList(),
    val websiteUrl: String? = null,
    val brandColor: String? = null,
)

@Serializable
data class PluginSummary(
    val id: String,
    val name: String = "",
    val description: String = "",
    val version: String? = null,
    val installed: Boolean = false,
    val enabled: Boolean = false,
    val installPolicy: String = "AVAILABLE",
    val authPolicy: String = "ON_USE",
    val availability: String = "AVAILABLE",
    val `interface`: PluginInterfaceInfo? = null,
    val keywords: List<String> = emptyList(),
    val marketplaceName: String = "",
    val marketplacePath: String? = null,
) {
    val displayTitle: String
        get() = `interface`?.displayName?.takeIf { it.isNotBlank() }
            ?: name.ifBlank { id }

    val displayDescription: String
        get() = `interface`?.shortDescription?.takeIf { it.isNotBlank() }
            ?: `interface`?.longDescription?.takeIf { it.isNotBlank() }
            ?: description
}

@Serializable
data class McpResourceInfo(
    val uri: String = "",
    val name: String = "",
    val description: String? = null,
    val mimeType: String? = null,
)

@Serializable
data class McpServerStatus(
    val name: String,
    val environmentId: String? = null,
    val runtimeStatus: String? = null,
    val pluginId: String? = null,
    val authStatus: String = "unsupported",
    val tools: JsonObject = JsonObject(emptyMap()),
    val toolsError: String? = null,
    val resources: List<McpResourceInfo> = emptyList(),
    val httpUrl: String? = null,
) {
    val toolCount: Int get() = tools.size
    val toolNames: List<String> get() = tools.keys.sorted()
}

@Serializable
data class McpToolCallResponse(
    val content: List<JsonElement> = emptyList(),
    val structuredContent: JsonElement? = null,
    val isError: Boolean? = null,
)

@Serializable
data class AppInfo(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val installUrl: String? = null,
    val isEnabled: Boolean = false,
    val isAccessible: Boolean = false,
    val pluginDisplayNames: List<String> = emptyList(),
)

@Serializable
data class InstalledApp(
    val id: String,
    val runtimeName: String? = null,
    val enabled: Boolean = true,
    val callable: Boolean = true,
)

@Serializable
data class AppToolSummary(
    val name: String,
    val title: String? = null,
    val description: String = "",
    val isEnabled: Boolean = true,
    val disabledReason: String? = null,
    val isReadOnly: Boolean = false,
)

@Serializable
data class ConnectorMetadata(
    val id: String,
    val name: String = "",
    val description: String? = null,
    val installUrl: String? = null,
    val toolSummaries: List<AppToolSummary>? = null,
)

/**
 * Upstream `RemoteControlStatusReadResponse` / `RemoteControlStatusChangedNotification`:
 * `{ status: "disabled"|"connecting"|"connected"|"errored", serverName, installationId, environmentId }`.
 */
@Serializable
data class RemoteControlStatus(
    val status: String = "disabled",
    val serverName: String = "",
    val installationId: String = "",
    val environmentId: String? = null,
    val activeClients: Int = 0,
) {
    val enabled: Boolean get() = !status.equals("disabled", ignoreCase = true)
    val connected: Boolean get() = status.equals("connected", ignoreCase = true)
}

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
// Server -> Client Interactive Approval, Elicitation & Tool Call Responses
// Exact wire format verified against upstream v2/item.rs, v2/mcp.rs, v2/permissions.rs
// ============================================================================

@Serializable(with = CommandExecutionApprovalDecisionSerializer::class)
sealed interface CommandExecutionApprovalDecision {
    data object Accept : CommandExecutionApprovalDecision
    data object AcceptForSession : CommandExecutionApprovalDecision
    data class AcceptWithExecpolicyAmendment(val command: List<String>) : CommandExecutionApprovalDecision
    data class ApplyNetworkPolicyAmendment(val host: String, val action: String) : CommandExecutionApprovalDecision
    data object Decline : CommandExecutionApprovalDecision
    data object Cancel : CommandExecutionApprovalDecision
}

object CommandExecutionApprovalDecisionSerializer : KSerializer<CommandExecutionApprovalDecision> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("app.codex.protocol.CommandExecutionApprovalDecision")

    override fun serialize(encoder: Encoder, value: CommandExecutionApprovalDecision) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: error("CommandExecutionApprovalDecisionSerializer requires JsonEncoder")
        val elem: JsonElement = when (value) {
            CommandExecutionApprovalDecision.Accept -> JsonPrimitive("accept")
            CommandExecutionApprovalDecision.AcceptForSession -> JsonPrimitive("acceptForSession")
            CommandExecutionApprovalDecision.Decline -> JsonPrimitive("decline")
            CommandExecutionApprovalDecision.Cancel -> JsonPrimitive("cancel")
            is CommandExecutionApprovalDecision.AcceptWithExecpolicyAmendment -> buildJsonObject {
                put(
                    "acceptWithExecpolicyAmendment",
                    buildJsonObject {
                        put(
                            "execpolicy_amendment",
                            buildJsonArray { value.command.forEach { add(JsonPrimitive(it)) } },
                        )
                    },
                )
            }
            is CommandExecutionApprovalDecision.ApplyNetworkPolicyAmendment -> buildJsonObject {
                put(
                    "applyNetworkPolicyAmendment",
                    buildJsonObject {
                        put(
                            "network_policy_amendment",
                            buildJsonObject {
                                put("host", value.host)
                                put("action", value.action)
                            },
                        )
                    },
                )
            }
        }
        jsonEncoder.encodeJsonElement(elem)
    }

    override fun deserialize(decoder: Decoder): CommandExecutionApprovalDecision {
        val jsonDecoder = decoder as? JsonDecoder
            ?: error("CommandExecutionApprovalDecisionSerializer requires JsonDecoder")
        val elem = jsonDecoder.decodeJsonElement()
        if (elem is JsonPrimitive) {
            return when (elem.contentOrNull) {
                "accept" -> CommandExecutionApprovalDecision.Accept
                "acceptForSession" -> CommandExecutionApprovalDecision.AcceptForSession
                "cancel" -> CommandExecutionApprovalDecision.Cancel
                else -> CommandExecutionApprovalDecision.Decline
            }
        }
        if (elem is JsonObject) {
            val execObj = elem["acceptWithExecpolicyAmendment"] as? JsonObject
            if (execObj != null) {
                val cmd = (execObj["execpolicy_amendment"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty()
                return CommandExecutionApprovalDecision.AcceptWithExecpolicyAmendment(cmd)
            }
            val netObj = elem["applyNetworkPolicyAmendment"] as? JsonObject
            if (netObj != null) {
                val inner = netObj["network_policy_amendment"] as? JsonObject
                val host = inner?.get("host")?.jsonPrimitive?.contentOrNull.orEmpty()
                val action = inner?.get("action")?.jsonPrimitive?.contentOrNull ?: "allow"
                return CommandExecutionApprovalDecision.ApplyNetworkPolicyAmendment(host, action)
            }
        }
        return CommandExecutionApprovalDecision.Decline
    }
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
    val autoResolutionMs: Long? = null,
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
    @SerialName("_meta")
    val meta: JsonElement? = null,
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
    val strictAutoReview: Boolean? = null,
)

@Serializable
data class DynamicToolCallOutputItem(
    val type: String = "inputText",
    val text: String? = null,
    val imageUrl: String? = null,
    val audioUrl: String? = null,
)

@Serializable
data class DynamicToolCallResponse(
    val contentItems: List<DynamicToolCallOutputItem>,
    val success: Boolean,
)

@Serializable
data class ChatgptAuthTokensRefreshResponse(
    val accessToken: String,
    val chatgptAccountId: String,
    val chatgptPlanType: String? = null,
)

@Serializable
data class AttestationGenerateResponse(
    val token: String,
)
