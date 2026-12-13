package app.codex.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// ============================================================================
// Queue, Predictions, Goals, ReadState, Projects, Sections, FS, Remote Control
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

@Serializable
data class ThreadUnreadPosition(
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

@Serializable
enum class ThreadReadStateOperation {
    @SerialName("read")
    Read,

    @SerialName("unread")
    Unread,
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

@Serializable
data class ProjectRoot(
    val path: String,
    val isPrimary: Boolean = false,
)

@Serializable
data class ProjectRecord(
    val id: String,
    val name: String = "",
    val roots: List<ProjectRoot> = emptyList(),
    val metadata: Map<String, String> = emptyMap(),
) {
    val primaryPath: String?
        get() = roots.firstOrNull { it.isPrimary }?.path ?: roots.firstOrNull()?.path
}

@Serializable
data class ThreadSectionRecord(
    val id: String,
    val name: String = "",
    val threadIds: List<String> = emptyList(),
)

@Serializable
data class BackgroundTerminalInfo(
    val processId: String = "",
    val command: String = "",
    val cwd: String? = null,
    val status: String = "running",
)

@Serializable
data class FsDirectoryEntry(
    val fileName: String,
    val isDirectory: Boolean = false,
    val isFile: Boolean = false,
)

@Serializable
data class HookSummary(
    val name: String = "",
    val event: String = "",
    val command: String = "",
    val source: String = "",
)

@Serializable
data class RemotePairingInfo(
    val pairingCode: String? = null,
    val pairingUrl: String? = null,
    val expiresAt: Long? = null,
    val status: String = "",
)

@Serializable
data class RemoteClientInfo(
    val clientId: String = "",
    val environmentId: String = "",
    val name: String = "",
    val connectedAt: Long? = null,
)

@Serializable
data class ExternalAgentConfigItem(
    val id: String = "",
    val source: String = "",
    val path: String = "",
    val description: String = "",
)

@Serializable
data class VoiceSettings(
    val enabled: Boolean = false,
    val voice: String? = null,
    val raw: JsonObject = JsonObject(emptyMap()),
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
