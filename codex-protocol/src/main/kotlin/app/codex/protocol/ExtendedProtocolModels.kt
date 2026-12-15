package app.codex.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// ============================================================================
// Queue, Predictions, Goals, ReadState, Projects, Sections, FS, Remote Control,
// Rich Transcript Payloads, Hooks, Plugins, Realtime & System Models
// Verified 1:1 against upstream openai/codex rust-v0.177.4 protocol schemas.
// ============================================================================

@Serializable
data class QueuedSubmission(
    val id: String,
    val input: List<UserInput> = emptyList(),
    val clientUserMessageId: String = "",
    val responsesapiClientMetadata: Map<String, String>? = null,
) {
    val previewText: String
        get() = input.mapNotNull { part ->
            when (part) {
                is UserInput.Text -> part.text
                is UserInput.Skill -> "$${part.name}"
                is UserInput.Mention -> "@${part.name}"
                is UserInput.Image, is UserInput.LocalImage -> "[image]"
            }
        }.joinToString(" ").trim()
}

@Serializable
data class ThreadQueueListResponse(
    val data: List<QueuedSubmission> = emptyList(),
    val nextCursor: String? = null,
)

@Serializable
enum class ThreadGoalStatus {
    @SerialName("active")
    Active,

    @SerialName("paused")
    Paused,

    @SerialName("blocked")
    Blocked,

    @SerialName("usageLimited")
    UsageLimited,

    @SerialName("budgetLimited")
    BudgetLimited,

    @SerialName("complete")
    Complete,
}

@Serializable
enum class ThreadGoalMutationOrigin {
    @SerialName("user")
    User,

    @SerialName("automatic")
    Automatic,
}

@Serializable
data class ThreadGoal(
    val threadId: String = "",
    val objective: String = "",
    val status: ThreadGoalStatus = ThreadGoalStatus.Active,
    val tokenBudget: Long? = null,
    val tokensUsed: Long = 0L,
    val timeUsedSeconds: Long = 0L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/**
 * Upstream `ThreadUnreadPosition` (`#[serde(tag = "type", rename_all = "camelCase")]`):
 * - `{"type":"threadStart"}`
 * - `{"type":"turn","turnId":"..."}`
 */
@Serializable
data class ThreadUnreadPosition(
    val type: String = "turn",
    val turnId: String? = null,
    val itemId: String? = null,
    val timestamp: Long? = null,
)

@Serializable
data class ThreadReadState(
    val firstUnread: ThreadUnreadPosition? = null,
    val revision: String = "",
) {
    val hasUnread: Boolean get() = firstUnread != null
}

/**
 * Upstream `ThreadReadStateOperation` (`#[serde(tag = "type", rename_all = "camelCase")]`):
 * Serializes as `{"type":"read"}` or `{"type":"unread"}`.
 */
@Serializable(with = ThreadReadStateOperationSerializer::class)
enum class ThreadReadStateOperation(val wireType: String) {
    Read("read"),
    Unread("unread"),
}

object ThreadReadStateOperationSerializer : KSerializer<ThreadReadStateOperation> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("app.codex.protocol.ThreadReadStateOperation")

    override fun serialize(encoder: Encoder, value: ThreadReadStateOperation) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: error("ThreadReadStateOperationSerializer requires JsonEncoder")
        jsonEncoder.encodeJsonElement(buildJsonObject { put("type", value.wireType) })
    }

    override fun deserialize(decoder: Decoder): ThreadReadStateOperation {
        val jsonDecoder = decoder as? JsonDecoder
            ?: error("ThreadReadStateOperationSerializer requires JsonDecoder")
        val elem = jsonDecoder.decodeJsonElement()
        val raw = when (elem) {
            is JsonObject -> elem["type"]?.jsonPrimitive?.contentOrNull
            is JsonPrimitive -> elem.contentOrNull
            else -> null
        }
        return if (raw.equals("unread", ignoreCase = true)) {
            ThreadReadStateOperation.Unread
        } else {
            ThreadReadStateOperation.Read
        }
    }
}

data class ThreadPredictionState(
    val sourceTurnId: String,
    val text: String,
)

data class DiffLineStats(
    val added: Int = 0,
    val removed: Int = 0,
    val fileCount: Int = 0,
) {
    val hasChanges: Boolean get() = added > 0 || removed > 0 || fileCount > 0

    companion object {
        fun fromUnifiedDiff(diff: String?): DiffLineStats {
            if (diff.isNullOrBlank()) return DiffLineStats()
            var added = 0
            var removed = 0
            var files = 0
            diff.lineSequence().forEach { line ->
                when {
                    line.startsWith("diff --git ") || line.startsWith("+++ b/") -> {
                        if (line.startsWith("diff --git ")) files++
                    }
                    line.startsWith("+") && !line.startsWith("+++") -> added++
                    line.startsWith("-") && !line.startsWith("---") -> removed++
                }
            }
            if (files == 0 && (added > 0 || removed > 0)) files = 1
            return DiffLineStats(added = added, removed = removed, fileCount = files)
        }
    }
}

/**
 * Upstream `ProjectRoot` (`v2/project.rs`): only `{ "path": "<abs>" }` is sent on the wire.
 * Primary root is index 0; [isPrimary] is transient client-only convenience metadata.
 */
@Serializable
data class ProjectRoot(
    val path: String,
    @Transient
    val isPrimary: Boolean = false,
)

@Serializable
data class ProjectRecord(
    val id: String,
    val name: String = "",
    val roots: List<ProjectRoot> = emptyList(),
    val metadata: Map<String, String> = emptyMap(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val recencyAt: Long? = null,
) {
    val primaryPath: String?
        get() = roots.firstOrNull()?.path
}

@Serializable
data class ThreadSectionAppearance(
    val icon: String? = null,
    val color: String? = null,
)

@Serializable
data class ThreadSectionRecord(
    val id: String,
    val name: String = "",
    val appearance: ThreadSectionAppearance? = null,
    val threadIds: List<String> = emptyList(),
)

@Serializable
data class ThreadGitInfo(
    val sha: String? = null,
    val branch: String? = null,
    val originUrl: String? = null,
)

@Serializable
data class BackgroundTerminalInfo(
    val itemId: String = "",
    val processId: String = "",
    val command: String = "",
    val cwd: String? = null,
    val osPid: Long? = null,
    val cpuPercent: Double? = null,
    val rssKb: Long? = null,
    val status: String = "running",
)

@Serializable
data class FsDirectoryEntry(
    val fileName: String,
    val isDirectory: Boolean = false,
    val isFile: Boolean = false,
)

@Serializable
data class FsMetadata(
    val isDirectory: Boolean = false,
    val isFile: Boolean = false,
    val isSymlink: Boolean = false,
    val createdAtMs: Long = 0L,
    val modifiedAtMs: Long = 0L,
    val sizeBytes: Long? = null,
)

@Serializable
data class GitDiffToRemoteResponse(
    val sha: String = "",
    val diff: String = "",
)

/**
 * Flattened representation of upstream `HookMetadata` from `HooksListResponse.data[].hooks[]`.
 */
@Serializable
data class HookSummary(
    val key: String = "",
    val name: String = "",
    val event: String = "",
    val handlerType: String = "command",
    val command: String = "",
    val matcher: String? = null,
    val source: String = "",
    val sourcePath: String = "",
    val cwd: String = "",
    val enabled: Boolean = true,
    val isManaged: Boolean = false,
    val trustStatus: String = "",
) {
    val displayTitle: String
        get() = name.ifBlank { key.ifBlank { command.take(48) } }
}

@Serializable
data class HookOutputEntry(
    val kind: String = "",
    val text: String = "",
)

@Serializable
data class HookRunSummary(
    val id: String = "",
    val eventName: String = "",
    val handlerType: String = "",
    val status: String = "running",
    val statusMessage: String? = null,
    val source: String = "",
    val durationMs: Long? = null,
    val entries: List<HookOutputEntry> = emptyList(),
)

/**
 * Matches upstream `RemoteControlPairingStartResponse`:
 * `{ pairingCode, manualPairingCode, environmentId, expiresAt }`.
 */
@Serializable
data class RemotePairingInfo(
    val pairingCode: String? = null,
    val manualPairingCode: String? = null,
    val environmentId: String? = null,
    val pairingUrl: String? = null,
    val expiresAt: Long? = null,
    val claimed: Boolean = false,
    val status: String = "",
) {
    val displayCode: String?
        get() = manualPairingCode?.takeIf { it.isNotBlank() } ?: pairingCode?.takeIf { it.isNotBlank() }
}

/**
 * Matches upstream `RemoteControlClient`:
 * `{ clientId, displayName, deviceType, platform, osVersion, deviceModel, appVersion, lastSeenAt }`.
 */
@Serializable
data class RemoteClientInfo(
    val clientId: String = "",
    val environmentId: String = "",
    val displayName: String? = null,
    val name: String = "",
    val deviceType: String? = null,
    val platform: String? = null,
    val osVersion: String? = null,
    val deviceModel: String? = null,
    val appVersion: String? = null,
    val lastSeenAt: Long? = null,
    val connectedAt: Long? = null,
) {
    val label: String
        get() = displayName?.takeIf { it.isNotBlank() }
            ?: name.takeIf { it.isNotBlank() }
            ?: deviceModel?.takeIf { it.isNotBlank() }
            ?: clientId.take(12)
}

/**
 * Matches upstream `ExternalAgentConfigMigrationItem` (`v2/config.rs`).
 */
@Serializable
data class ExternalAgentConfigItem(
    val itemType: String = "",
    val description: String = "",
    val cwd: String? = null,
    val details: JsonObject? = null,
    val id: String = "",
    val source: String = "",
    val path: String = "",
    @Transient
    val rawJson: JsonObject = JsonObject(emptyMap()),
) {
    val displayLabel: String
        get() = itemType.ifBlank { source.ifBlank { id } }
}

@Serializable
data class ExternalAgentImportHistory(
    val importId: String = "",
    val providerId: String? = null,
    val completedAtMs: Long = 0L,
    val successCount: Int = 0,
    val failureCount: Int = 0,
)

@Serializable
data class AccountVoiceOption(
    val voice: String,
    val name: String = "",
    val description: String? = null,
    val accent: String? = null,
    val previewUrl: String? = null,
) {
    val displayName: String get() = name.ifBlank { voice }
}

/**
 * Matches upstream `AccountVoiceSettingsReadResponse` (`{ selected, voices }`).
 */
@Serializable
data class VoiceSettings(
    val selected: String = "",
    val voices: List<AccountVoiceOption> = emptyList(),
    val enabled: Boolean = selected.isNotBlank(),
    val voice: String? = selected.ifBlank { null },
    val raw: JsonObject = JsonObject(emptyMap()),
)

// ============================================================================
// Rich Transcript Sub-Payloads (1:1 with upstream v2/item.rs)
// ============================================================================

data class CommandActionInfo(
    val type: String, // "read", "listFiles", "search", "unknown"
    val command: String = "",
    val name: String? = null,
    val path: String? = null,
    val query: String? = null,
)

data class FileChangeEntry(
    val path: String,
    val kind: String = "update", // "add", "delete", "update"
    val movePath: String? = null,
    val diff: String = "",
)

data class WebSearchActionInfo(
    val type: String = "search", // "search", "openPage", "findInPage", "other"
    val query: String? = null,
    val queries: List<String> = emptyList(),
    val url: String? = null,
    val pattern: String? = null,
)

data class WebSearchResultLink(
    val title: String,
    val url: String,
    val snippet: String? = null,
)

data class CollabAgentStateEntry(
    val agentId: String,
    val status: String = "running",
    val message: String? = null,
)

data class UserMessageAttachment(
    val kind: String, // "image", "localImage", "skill", "mention", "audio"
    val label: String,
    val pathOrUrl: String = "",
)

data class MemoryCitationEntry(
    val path: String,
    val lineStart: Int = 0,
    val lineEnd: Int = 0,
    val note: String = "",
)

data class AsyncFollowUpQuestion(
    val id: String,
    val header: String = "",
    val question: String = "",
    val options: List<ToolUserInputOption> = emptyList(),
)

// ============================================================================
// Search, Pagination, Attachments, Memory, Diagnostics, Feedback, Realtime
// ============================================================================

@Serializable
data class ThreadSearchHit(
    val thread: ThreadRecord,
    val snippet: String = "",
)

@Serializable
data class ThreadSearchOccurrence(
    val turnId: String,
    val itemId: String,
    val snippet: String = "",
    val matchStart: Int = 0,
    val matchEnd: Int = 0,
    val turnCursor: String = "",
)

@Serializable
data class ThreadTurnsPage(
    val turns: List<TurnRecord> = emptyList(),
    val nextCursor: String? = null,
    val backwardsCursor: String? = null,
)

@Serializable
data class ThreadItemEntryRecord(
    val turnId: String,
    val item: JsonObject,
    val outputDeferred: Boolean = false,
    val startedAtMs: Long? = null,
    val completedAtMs: Long? = null,
)

@Serializable
data class ThreadItemsPage(
    val data: List<ThreadItemEntryRecord> = emptyList(),
    val nextCursor: String? = null,
    val backwardsCursor: String? = null,
)

@Serializable
data class ThreadAttachment(
    val id: String = "",
    val attachmentType: String = "",
    val identityKey: String = "",
    val payload: JsonElement = JsonObject(emptyMap()),
    val createdAt: Long = 0L,
)

@Serializable
data class MemoryStatusInfo(
    val v2ConsolidatedThreads: Int = 0,
    val v2Ready: Boolean = false,
)

@Serializable
data class ServerDiagnosticsGauge(
    val name: String,
    val value: Long = 0L,
)

@Serializable
data class ServerDiagnosticsInfo(
    val pid: Int = 0,
    val residentMemoryBytes: Long? = null,
    val physicalFootprintBytes: Long? = null,
    val gauges: List<ServerDiagnosticsGauge> = emptyList(),
)

@Serializable
data class FeedbackUploadResponse(
    val threadId: String = "",
    val promptHash: String? = null,
)

@Serializable
data class FeedbackSaveResponse(
    val savedPath: String = "",
    val threadId: String = "",
    val promptHash: String? = null,
)

data class SafetyBufferingInfo(
    val model: String,
    val useCases: List<String> = emptyList(),
    val reasons: List<String> = emptyList(),
    val showBufferingUi: Boolean = false,
    val fasterModel: String? = null,
)

data class RealtimeTranscriptLine(
    val id: String,
    val role: String, // "user" or "assistant"
    val text: String,
    val completed: Boolean = false,
)

data class RealtimeSessionState(
    val active: Boolean = false,
    val threadId: String = "",
    val realtimeSessionId: String? = null,
    val version: String? = null,
    val lines: List<RealtimeTranscriptLine> = emptyList(),
    val lastAudioChunk: ThreadRealtimeAudioChunk? = null,
    val audioChunkSeq: Long = 0L,
    val remoteSdp: String? = null,
    val lastError: String? = null,
    val closedReason: String? = null,
)

@Serializable
data class ThreadRealtimeAudioChunk(
    val data: String,
    val sampleRate: Int = 24000,
    val numChannels: Int = 1,
    val samplesPerChannel: Int? = null,
    val itemId: String? = null,
)

// ============================================================================
// Plugin Marketplace & Detail Models (1:1 with v2/plugin.rs)
// ============================================================================

@Serializable
data class PluginMarketplaceEntry(
    val name: String,
    val path: String? = null,
    val displayName: String? = null,
    val plugins: List<PluginSummary> = emptyList(),
)

@Serializable
data class PluginListResult(
    val marketplaces: List<PluginMarketplaceEntry> = emptyList(),
    val featuredPluginIds: List<String> = emptyList(),
    val loadErrors: List<String> = emptyList(),
) {
    val allPlugins: List<PluginSummary>
        get() = marketplaces.flatMap { it.plugins }
}

@Serializable
data class PluginAppInfo(
    val id: String = "",
    val name: String,
    val description: String? = null,
    val installUrl: String? = null,
    val category: String? = null,
)

@Serializable
data class PluginAppTemplateInfo(
    val templateId: String = "",
    val name: String,
    val description: String? = null,
    val category: String? = null,
    val reason: String? = null,
)

@Serializable
data class PluginScheduledTaskInfo(
    val key: String = "",
    val name: String,
    val prompt: String = "",
    val scheduleSummary: String = "",
)

@Serializable
data class PluginDetailInfo(
    val marketplaceName: String = "",
    val marketplacePath: String? = null,
    val summary: PluginSummary,
    val description: String? = null,
    val shareUrl: String? = null,
    val skills: List<SkillMetadata> = emptyList(),
    val onboardingSkillName: String? = null,
    val mcpServers: List<String> = emptyList(),
    val hookEvents: List<String> = emptyList(),
    val appNames: List<String> = emptyList(),
    val apps: List<PluginAppInfo> = emptyList(),
    val appTemplates: List<PluginAppTemplateInfo> = emptyList(),
    val scheduledTasks: List<PluginScheduledTaskInfo> = emptyList(),
    val developerName: String? = null,
    val category: String? = null,
    val capabilities: List<String> = emptyList(),
    val websiteUrl: String? = null,
    val defaultPrompts: List<String> = emptyList(),
)

@Serializable
data class MarketplaceAddResult(
    val marketplaceName: String = "",
    val installedRoot: String = "",
    val alreadyAdded: Boolean = false,
)

@Serializable
data class MarketplaceUpgradeResult(
    val selectedMarketplaces: List<String> = emptyList(),
    val upgradedRoots: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
)

@Serializable
data class PluginReconcileResult(
    val changedPluginIds: List<String> = emptyList(),
    val failedRemotePluginIds: List<String> = emptyList(),
)

/**
 * Mobile weak-network & frame-safety fault-tolerance helpers aligned with
 * upstream `codex app-server` protocol edge cases.
 */
object CodexFaultTolerance {
    /**
     * Leave 4 MiB headroom below the upstream 16 MiB WebSocket payload limit
     * so Base64 + JSON envelope overhead never triggers WS close code 1006.
     */
    const val MAX_INLINE_ATTACHMENT_BYTES: Int = 12 * 1024 * 1024

    sealed interface StructuredRpcError {
        data object NoRolloutFound : StructuredRpcError
        data class ConfigSyntaxError(
            val line: Int?,
            val column: Int?,
            val message: String,
        ) : StructuredRpcError
        data object ReadStateConflict : StructuredRpcError
        data class RateLimited(val retryAfterSeconds: Int?, val message: String) : StructuredRpcError
        data class Generic(val code: Int, val message: String) : StructuredRpcError
    }

    private val configLineColRegex = Regex("""failed to load configuration(?::|\s+at\s+line\s+)(\d+)(?::(\d+))?""", RegexOption.IGNORE_CASE)
    private val retryAfterRegex = Regex("""try again in\s+(\d+)\s*s""", RegexOption.IGNORE_CASE)

    fun classifyRpcError(code: Int, message: String): StructuredRpcError {
        val lower = message.lowercase()
        if (code == -32600 && lower.contains("no rollout found")) {
            return StructuredRpcError.NoRolloutFound
        }
        if (code == -32600 && lower.contains("readstateconflict")) {
            return StructuredRpcError.ReadStateConflict
        }
        if (code == -32600 && lower.contains("failed to load configuration")) {
            val match = configLineColRegex.find(message)
            return StructuredRpcError.ConfigSyntaxError(
                line = match?.groupValues?.getOrNull(1)?.toIntOrNull(),
                column = match?.groupValues?.getOrNull(2)?.toIntOrNull(),
                message = message,
            )
        }
        if (code == 429 || code == -32001 || lower.contains("rate limit") || lower.contains("at capacity")) {
            val retrySec = retryAfterRegex.find(message)?.groupValues?.getOrNull(1)?.toIntOrNull()
            return StructuredRpcError.RateLimited(retrySec, message)
        }
        return StructuredRpcError.Generic(code, message)
    }

    fun exceedsInlineFrameBudget(rawBytes: Long): Boolean {
        val estimatedBase64Bytes = ((rawBytes + 2) / 3) * 4
        return estimatedBase64Bytes > MAX_INLINE_ATTACHMENT_BYTES
    }
}
