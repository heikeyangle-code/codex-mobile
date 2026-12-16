package app.codex.core.terminal

import android.content.Context
import kotlin.math.abs

/**
 * Pure JVM policy & contracts for Codex for Android's ground-up notification system.
 *
 * Strictly aligned with upstream `openai/codex` (`rust-v0.177.4`) lifecycle primitives:
 *  - Channel 1 (`codex_live_engine`): Persistent FGS Live Progress & Keep-Alive (Android 16 `ProgressStyle`)
 *  - Channel 2 (`codex_action_required`): High-priority human-in-the-loop `ServerRequest` alerts
 *  - Channel 3 (`codex_turn_results`): Turn completed / failed / interrupted / engine disconnected alerts
 *  - Channel 4 (`codex_background_tasks`): Sub-agent status transitions & background PTY terminal exits
 */
object CodexNotificationPolicy {

    const val CHANNEL_LIVE_ENGINE = "codex_live_engine"
    const val CHANNEL_ACTION_REQUIRED = "codex_action_required"
    const val CHANNEL_TURN_RESULTS = "codex_turn_results"
    const val CHANNEL_BACKGROUND_TASKS = "codex_background_tasks"

    const val ID_LIVE_ENGINE = 4101
    const val ID_ENGINE_DISCONNECTED = 4801

    private const val ID_APPROVAL_BASE = 4200
    private const val ID_APPROVAL_SPAN = 300
    private const val ID_TURN_RESULT_BASE = 4500
    private const val ID_TURN_RESULT_SPAN = 300
    private const val ID_BG_TASK_BASE = 4810
    private const val ID_BG_TASK_SPAN = 190

    const val EXTRA_DEEP_LINK_ROUTE = "app.cdx.extra.DL_ROUTE"
    const val EXTRA_DEEP_LINK_THREAD_ID = "app.cdx.extra.DL_THREAD_ID"
    const val EXTRA_DEEP_LINK_REQUEST_ID = "app.cdx.extra.DL_REQUEST_ID"
    const val EXTRA_DEEP_LINK_TERMINAL_TAB_ID = "app.cdx.extra.DL_TERMINAL_TAB_ID"

    enum class TargetRoute(val wireValue: String) {
        Chat("chat"),
        Terminal("terminal"),
        Runtime("runtime");

        companion object {
            fun fromWire(value: String?): TargetRoute? =
                entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) }
        }
    }

    data class DeepLink(
        val route: TargetRoute,
        val threadId: String? = null,
        val requestId: String? = null,
        val terminalTabId: Int? = null,
    )

    enum class ApprovalCategory {
        CommandExecution,
        FileChange,
        Permissions,
        UserInput,
        McpElicitation,
        DynamicToolCall,
    }

    enum class ApprovalActionMode {
        /** Safe Allow Once + Decline buttons directly in notification, bound to exact `requestId`. */
        ApproveAndDecline,
        /** Destructive command: NEVER blind-approve from notification shade; Review in app or Decline. */
        ReviewAndDecline,
        /** Interactive structured input / permissions / elicitation / dynamic tool: open in app. */
        ReviewOnly,
    }

    enum class TurnOutcome {
        Completed,
        Failed,
        Interrupted,
    }

    data class ApprovalAlert(
        val requestKey: String,
        val threadId: String?,
        val category: ApprovalCategory,
        val title: String,
        val body: String,
        val commandPreview: String? = null,
    )

    data class TurnResultAlert(
        val threadId: String,
        val threadTitle: String,
        val outcome: TurnOutcome,
        val durationMs: Long = 0L,
        val changedFilesCount: Int = 0,
        val addedLines: Int = 0,
        val removedLines: Int = 0,
        val summaryExcerpt: String? = null,
        val errorMessage: String? = null,
    )

    data class BackgroundTaskAlert(
        val key: String,
        val title: String,
        val body: String,
        val deepLink: DeepLink,
        val isError: Boolean = false,
    )

    data class NotificationPrefs(
        val keepAliveEnabled: Boolean = true,
        val approvalsEnabled: Boolean = true,
        val turnResultsEnabled: Boolean = true,
        val backgroundTasksEnabled: Boolean = true,
    )

    private val DESTRUCTIVE_PATTERNS = listOf(
        Regex("""\brm\s+-[a-zA-Z]*[rf][a-zA-Z]*\b"""),
        Regex("""\bmkfs(\.[a-z0-9]+)?\b"""),
        Regex("""\bdd\s+.*\bif="""),
        Regex("""\bgit\s+push\b.*(--force|-f\b)"""),
        Regex("""\bgit\s+reset\s+--hard\b"""),
        Regex("""\bgit\s+clean\s+-[a-zA-Z]*f"""),
        Regex("""\bchmod\s+-R\s+777\b"""),
        Regex(""">\s*/dev/(sd|nvme|mmcblk|block)"""),
        Regex("""\b(shutdown|reboot|poweroff|halt)\b"""),
        Regex("""\bdrop\s+(table|database|schema)\b""", RegexOption.IGNORE_CASE),
        Regex("""\btruncate\s+table\b""", RegexOption.IGNORE_CASE),
    )

    /**
     * Suppresses noisy heads-up popups ONLY when the app is in the foreground AND the user
     * is already looking directly at the exact same thread on the Chat screen.
     */
    fun shouldPostAlert(
        appInForeground: Boolean,
        viewingChatStage: Boolean,
        activeVisibleThreadId: String?,
        eventThreadId: String?,
        userPrefEnabled: Boolean,
    ): Boolean {
        if (!userPrefEnabled) return false
        if (!appInForeground) return true
        if (!viewingChatStage) return true
        if (eventThreadId != null && activeVisibleThreadId != null && eventThreadId != activeVisibleThreadId) {
            return true
        }
        return false
    }

    /**
     * Guard against accidental lockscreen approval of destructive shell commands.
     */
    fun isDestructiveCommand(command: String?): Boolean {
        val text = command?.trim().orEmpty()
        if (text.isEmpty()) return false
        return DESTRUCTIVE_PATTERNS.any { it.containsMatchIn(text) }
    }

    fun actionModeForApproval(
        category: ApprovalCategory,
        commandPreview: String?,
    ): ApprovalActionMode = when (category) {
        ApprovalCategory.CommandExecution ->
            if (isDestructiveCommand(commandPreview)) ApprovalActionMode.ReviewAndDecline
            else ApprovalActionMode.ApproveAndDecline

        ApprovalCategory.FileChange -> ApprovalActionMode.ApproveAndDecline

        ApprovalCategory.Permissions,
        ApprovalCategory.UserInput,
        ApprovalCategory.McpElicitation,
        ApprovalCategory.DynamicToolCall -> ApprovalActionMode.ReviewOnly
    }

    fun approvalNotificationId(requestKey: String): Int =
        ID_APPROVAL_BASE + (abs(requestKey.hashCode()) % ID_APPROVAL_SPAN)

    fun turnResultNotificationId(threadId: String): Int =
        ID_TURN_RESULT_BASE + (abs(threadId.hashCode()) % ID_TURN_RESULT_SPAN)

    fun backgroundTaskNotificationId(key: String): Int =
        ID_BG_TASK_BASE + (abs(key.hashCode()) % ID_BG_TASK_SPAN)

    fun formatDurationShort(durationMs: Long): String {
        val secs = (durationMs / 1_000L).coerceAtLeast(0L)
        return when {
            secs < 60L -> "${secs}s"
            secs < 3_600L -> "${secs / 60L}m ${secs % 60L}s"
            else -> "${secs / 3_600L}h ${(secs % 3_600L) / 60L}m"
        }
    }
}

/**
 * Lightweight SharedPreferences store for user keep-alive & notification preferences.
 */
object CodexNotificationPrefsStore {
    private const val PREFS_NAME = "codex_notification_prefs"
    private const val KEY_KEEP_ALIVE = "keep_alive_enabled"
    private const val KEY_APPROVALS = "approvals_enabled"
    private const val KEY_TURN_RESULTS = "turn_results_enabled"
    private const val KEY_BG_TASKS = "background_tasks_enabled"

    @Volatile
    private var cached: CodexNotificationPolicy.NotificationPrefs? = null

    fun read(context: Context): CodexNotificationPolicy.NotificationPrefs {
        cached?.let { return it }
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return CodexNotificationPolicy.NotificationPrefs(
            keepAliveEnabled = sp.getBoolean(KEY_KEEP_ALIVE, true),
            approvalsEnabled = sp.getBoolean(KEY_APPROVALS, true),
            turnResultsEnabled = sp.getBoolean(KEY_TURN_RESULTS, true),
            backgroundTasksEnabled = sp.getBoolean(KEY_BG_TASKS, true),
        ).also { cached = it }
    }

    fun update(
        context: Context,
        transform: (CodexNotificationPolicy.NotificationPrefs) -> CodexNotificationPolicy.NotificationPrefs,
    ): CodexNotificationPolicy.NotificationPrefs {
        val next = transform(read(context))
        cached = next
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_KEEP_ALIVE, next.keepAliveEnabled)
            .putBoolean(KEY_APPROVALS, next.approvalsEnabled)
            .putBoolean(KEY_TURN_RESULTS, next.turnResultsEnabled)
            .putBoolean(KEY_BG_TASKS, next.backgroundTasksEnabled)
            .apply()
        return next
    }
}
