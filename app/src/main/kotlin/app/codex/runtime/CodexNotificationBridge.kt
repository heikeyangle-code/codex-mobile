package app.codex.runtime

import android.content.Context
import android.util.Log
import app.codex.core.i18n.tr
import app.codex.core.terminal.CodexEngineController
import app.codex.core.terminal.CodexNotificationCenter
import app.codex.core.terminal.CodexNotificationPolicy
import app.codex.core.terminal.CodexNotificationPrefsStore
import app.codex.protocol.CodexSessionState
import app.codex.protocol.CommandExecutionApprovalDecision
import app.codex.protocol.FileChangeApprovalDecision
import app.codex.protocol.PendingServerRequest
import app.codex.protocol.RequestId
import app.codex.protocol.ServerRequestKind
import app.codex.protocol.ThreadItemType
import app.codex.ui.chat.CodexChatController
import app.codex.ui.chat.respondCommandApproval
import app.codex.ui.chat.respondFileChangeApproval
import app.codex.ui.runtime.CodexRuntimeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Authoritative process-level orchestrator bridging `CodexAppServerHost`, `CodexTerminalManager`,
 * `CodexForegroundTracker`, and `:core-terminal`'s 4-channel [CodexNotificationCenter].
 *
 * Initialized once in `CodexApplication.onCreate()` so notification alerts and `requestId`-bound
 * interactive actions work reliably even when `MainActivity` is backgrounded or destroyed.
 */
object CodexNotificationBridge {

    private const val TAG = "CodexNotifBridge"
    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var appContext: Context

    private val _prefs = MutableStateFlow(CodexNotificationPolicy.NotificationPrefs())
    val prefs: StateFlow<CodexNotificationPolicy.NotificationPrefs> = _prefs.asStateFlow()

    private val notifiedRequestKeys = ConcurrentHashMap.newKeySet<String>()
    private val notifiedSubAgentCompletions = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var prevTurnInFlight: Boolean = false

    @Volatile
    private var prevTurnThreadId: String? = null

    @Volatile
    private var prevTurnThreadName: String? = null

    @Volatile
    private var prevTurnStartedAtMs: Long = 0L

    @Volatile
    private var prevHostFailed: Boolean = false

    fun install(context: Context) {
        if (!started.compareAndSet(false, true)) return
        appContext = context.applicationContext
        val initialPrefs = CodexNotificationPrefsStore.read(appContext)
        _prefs.value = initialPrefs
        CodexNotificationCenter.ensureChannels(appContext)
        CodexEngineController.updateStatus { it.copy(keepAliveEnabled = initialPrefs.keepAliveEnabled) }

        CodexEngineController.onStopRequested = {
            CodexRuntimeController.shared.stopEngineByUser()
        }
        CodexEngineController.onInterruptTurnRequested = {
            CodexChatController.shared.interruptActiveTurn()
        }
        CodexEngineController.onRequestDecision = { requestKey, approved ->
            handleVerifiedRequestDecision(requestKey, approved)
        }
        CodexEngineController.onReconnectRequested = {
            scope.launch {
                val activeThreadId = CodexAppServerHost.shared.session.value.activeThreadId
                CodexAppServerHost.shared.ensureConnected(
                    activeThreadId = activeThreadId,
                    context = appContext,
                )
            }
        }
        CodexEngineController.onServiceTimeout = {
            Log.w(TAG, "FGS timeout received; keeping runtime state intact for foreground resume")
        }
        CodexEngineController.onTerminalExited = { tabId, title, exitCode ->
            handleTerminalExited(tabId, title, exitCode)
        }

        CodexForegroundTracker.onReturnedToForeground = {
            CodexAppServerHost.shared.onAppForegrounded(appContext)
        }

        scope.launch {
            CodexAppServerHost.shared.session.collect { state ->
                onSessionUpdated(state)
            }
        }
        scope.launch {
            CodexAppServerHost.shared.status.collect { status ->
                onHostStatusUpdated(status)
            }
        }
    }

    fun updatePrefs(
        context: Context,
        transform: (CodexNotificationPolicy.NotificationPrefs) -> CodexNotificationPolicy.NotificationPrefs,
    ) {
        val app = context.applicationContext
        val next = CodexNotificationPrefsStore.update(app, transform)
        _prefs.value = next
        CodexEngineController.updateStatus { it.copy(keepAliveEnabled = next.keepAliveEnabled) }
        if (next.keepAliveEnabled) {
            CodexEngineController.ensureRunningIfNeeded(app)
        }
    }

    private fun handleVerifiedRequestDecision(requestKey: String, approved: Boolean) {
        val pending = CodexAppServerHost.shared.session.value.pendingRequests
            .firstOrNull { it.id.stableKey() == requestKey }
            ?: run {
                Log.i(TAG, "Ignoring stale notification action for resolved requestKey=$requestKey")
                return
            }

        when (pending.kind) {
            ServerRequestKind.CommandExecutionApproval,
            ServerRequestKind.LegacyExecCommandApproval -> {
                if (approved) {
                    val cmd = extractCommandPreview(pending)
                    if (CodexNotificationPolicy.isDestructiveCommand(cmd)) {
                        Log.w(TAG, "Blocked lockscreen approval for destructive command requestKey=$requestKey")
                        return
                    }
                }
                CodexChatController.shared.respondCommandApproval(
                    pending.id,
                    if (approved) CommandExecutionApprovalDecision.Accept else CommandExecutionApprovalDecision.Decline,
                )
            }

            ServerRequestKind.FileChangeApproval,
            ServerRequestKind.LegacyApplyPatchApproval -> {
                CodexChatController.shared.respondFileChangeApproval(
                    pending.id,
                    if (approved) FileChangeApprovalDecision.Accept else FileChangeApprovalDecision.Decline,
                )
            }

            else -> {
                Log.i(TAG, "Request kind=${pending.kind} requires interactive in-app response")
            }
        }
    }

    private fun onSessionUpdated(state: CodexSessionState) {
        val activeSubAgents = state.items.count { item ->
            (item.type == ThreadItemType.CollabAgentToolCall || item.type == ThreadItemType.SubAgentActivity) &&
                !item.completed
        }

        val phase = when {
            state.pendingRequests.isNotEmpty() -> CodexEngineController.Phase.WaitingApproval
            state.turnInFlight -> CodexEngineController.Phase.RunningTurn
            else -> CodexEngineController.Phase.Idle
        }
        val detail = when (phase) {
            CodexEngineController.Phase.WaitingApproval ->
                tr("等待响应（${state.pendingRequests.size} 项）", "Action needed (${state.pendingRequests.size})")
            CodexEngineController.Phase.RunningTurn ->
                state.activeThreadName?.takeIf { it.isNotBlank() }
                    ?: tr("正在执行 Codex 任务…", "Running Codex turn…")
            CodexEngineController.Phase.Idle ->
                if (state.isPersistentResting) {
                    tr("Persistent 休眠中 (0 tok)", "Persistent resting (0 tok)")
                } else {
                    state.activeThreadName.orEmpty()
                }
            else -> ""
        }

        val engineAttached = CodexAppServerHost.shared.status.value is CodexAppServerHost.HostStatus.Connected
        CodexEngineController.updateStatus { cur ->
            cur.copy(
                phase = if (cur.phase == CodexEngineController.Phase.Booting && !engineAttached) cur.phase else phase,
                engineAttached = engineAttached,
                runtimeBadge = CodexAppServerHost.shared.activeRuntimeBadge(),
                detail = detail.ifBlank { cur.detail },
                indeterminate = phase == CodexEngineController.Phase.RunningTurn,
                activeSubAgentCount = activeSubAgents,
                activeThreadId = state.activeThreadId,
                startedAtMs = if (phase == CodexEngineController.Phase.RunningTurn) {
                    state.turnStartedAtMs ?: cur.startedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                } else {
                    0L
                },
            )
        }
        if (engineAttached || phase == CodexEngineController.Phase.RunningTurn || phase == CodexEngineController.Phase.WaitingApproval) {
            CodexEngineController.ensureRunningIfNeeded(appContext)
        }

        reconcilePendingRequests(state)
        reconcileTurnTransition(state)
        reconcileSubAgentCompletions(state)
    }

    private fun onHostStatusUpdated(status: CodexAppServerHost.HostStatus) {
        when (status) {
            is CodexAppServerHost.HostStatus.Connected -> {
                prevHostFailed = false
                CodexNotificationCenter.cancelEngineDisconnectedAlert(appContext)
                CodexEngineController.updateStatus { cur ->
                    cur.copy(
                        engineAttached = true,
                        runtimeBadge = CodexAppServerHost.shared.activeRuntimeBadge(),
                    )
                }
                CodexEngineController.ensureRunningIfNeeded(appContext)
            }

            is CodexAppServerHost.HostStatus.Failed -> {
                CodexEngineController.updateStatus { cur ->
                    cur.copy(engineAttached = false, phase = CodexEngineController.Phase.Idle)
                }
                if (!prevHostFailed && !CodexAppServerHost.shared.isStoppedByUser) {
                    prevHostFailed = true
                    val shouldNotify = CodexNotificationPolicy.shouldPostAlert(
                        appInForeground = CodexForegroundTracker.isAppInForeground.value,
                        viewingChatStage = CodexForegroundTracker.viewingChatStage.value,
                        activeVisibleThreadId = null,
                        eventThreadId = null,
                        userPrefEnabled = _prefs.value.turnResultsEnabled,
                    )
                    if (shouldNotify) {
                        CodexNotificationCenter.postEngineDisconnectedAlert(appContext, status.message)
                    }
                }
            }

            is CodexAppServerHost.HostStatus.Stopped -> {
                prevHostFailed = false
                CodexNotificationCenter.cancelEngineDisconnectedAlert(appContext)
            }

            is CodexAppServerHost.HostStatus.Starting -> Unit
        }
    }

    private fun reconcilePendingRequests(state: CodexSessionState) {
        val activeKeys = state.pendingRequests.mapTo(HashSet()) { it.id.stableKey() }
        CodexNotificationCenter.cancelResolvedApprovals(appContext, activeKeys)
        notifiedRequestKeys.retainAll(activeKeys)

        val prefsSnapshot = _prefs.value
        for (req in state.pendingRequests) {
            val key = req.id.stableKey()
            if (!notifiedRequestKeys.add(key)) continue
            val reqThreadId = extractThreadId(req) ?: state.activeThreadId
            val shouldPost = CodexNotificationPolicy.shouldPostAlert(
                appInForeground = CodexForegroundTracker.isAppInForeground.value,
                viewingChatStage = CodexForegroundTracker.viewingChatStage.value,
                activeVisibleThreadId = CodexForegroundTracker.visibleThreadId.value,
                eventThreadId = reqThreadId,
                userPrefEnabled = prefsSnapshot.approvalsEnabled,
            )
            if (!shouldPost) continue
            CodexNotificationCenter.postApprovalAlert(appContext, buildApprovalAlert(req, key, reqThreadId))
        }
    }

    private fun reconcileTurnTransition(state: CodexSessionState) {
        val nowInFlight = state.turnInFlight
        if (nowInFlight) {
            if (!prevTurnInFlight) {
                prevTurnStartedAtMs = state.turnStartedAtMs ?: System.currentTimeMillis()
            }
            prevTurnInFlight = true
            prevTurnThreadId = state.activeThreadId
            prevTurnThreadName = state.activeThreadName
            return
        }

        if (!prevTurnInFlight) return
        prevTurnInFlight = false

        val threadId = prevTurnThreadId ?: state.activeThreadId ?: return
        val threadTitle = prevTurnThreadName?.takeIf { it.isNotBlank() }
            ?: state.activeThreadName?.takeIf { it.isNotBlank() }
            ?: tr("Codex 对话", "Codex Thread")
        val durationMs = state.lastTurnDurationMs
            ?: if (prevTurnStartedAtMs > 0L) (System.currentTimeMillis() - prevTurnStartedAtMs).coerceAtLeast(0L) else 0L

        val shouldPost = CodexNotificationPolicy.shouldPostAlert(
            appInForeground = CodexForegroundTracker.isAppInForeground.value,
            viewingChatStage = CodexForegroundTracker.viewingChatStage.value,
            activeVisibleThreadId = CodexForegroundTracker.visibleThreadId.value,
            eventThreadId = threadId,
            userPrefEnabled = _prefs.value.turnResultsEnabled,
        )
        if (!shouldPost) return

        val err = state.lastErrorMessage?.takeIf { it.isNotBlank() }
        val outcome = when {
            err != null -> CodexNotificationPolicy.TurnOutcome.Failed
            state.threadStatus.equals("interrupted", ignoreCase = true) -> CodexNotificationPolicy.TurnOutcome.Interrupted
            else -> CodexNotificationPolicy.TurnOutcome.Completed
        }

        val latestAgentText = state.items
            .lastOrNull { it.type == ThreadItemType.AgentMessage && it.text.isNotBlank() }
            ?.text
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            ?.take(180)

        val changedFiles = state.items
            .filter { it.type == ThreadItemType.FileChange }
            .flatMap { it.filePaths }
            .distinct()
            .size

        CodexNotificationCenter.postTurnResultAlert(
            context = appContext,
            alert = CodexNotificationPolicy.TurnResultAlert(
                threadId = threadId,
                threadTitle = threadTitle,
                outcome = outcome,
                durationMs = durationMs,
                changedFilesCount = changedFiles,
                addedLines = state.diffStats.added,
                removedLines = state.diffStats.removed,
                summaryExcerpt = latestAgentText,
                errorMessage = err,
            ),
        )
    }

    private fun reconcileSubAgentCompletions(state: CodexSessionState) {
        val prefsSnapshot = _prefs.value
        val threadId = state.activeThreadId ?: return
        for (item in state.items) {
            if (item.type != ThreadItemType.CollabAgentToolCall && item.type != ThreadItemType.SubAgentActivity) continue
            if (!item.completed) continue
            if (!notifiedSubAgentCompletions.add("${threadId}:${item.id}")) continue
            val shouldPost = CodexNotificationPolicy.shouldPostAlert(
                appInForeground = CodexForegroundTracker.isAppInForeground.value,
                viewingChatStage = CodexForegroundTracker.viewingChatStage.value,
                activeVisibleThreadId = CodexForegroundTracker.visibleThreadId.value,
                eventThreadId = threadId,
                userPrefEnabled = prefsSnapshot.backgroundTasksEnabled,
            )
            if (!shouldPost) continue
            val isErr = !item.errorMessage.isNullOrBlank() ||
                item.status.equals("failed", ignoreCase = true) ||
                item.status.equals("error", ignoreCase = true)
            val agentLabel = item.subAgentPath?.takeIf { it.isNotBlank() }
                ?: item.subAgentTool?.takeIf { it.isNotBlank() }
                ?: tr("子代理", "Sub-Agent")
            val title = if (isErr) {
                tr("子代理执行失败 · $agentLabel", "Sub-Agent Failed · $agentLabel")
            } else {
                tr("子代理已完成 · $agentLabel", "Sub-Agent Completed · $agentLabel")
            }
            val body = item.errorMessage?.takeIf { it.isNotBlank() }
                ?: item.summary.takeIf { it.isNotBlank() }
                ?: item.text.takeIf { it.isNotBlank() }?.take(140)
                ?: tr("点击返回会话查看子代理结果", "Tap to inspect sub-agent output")
            CodexNotificationCenter.postBackgroundTaskAlert(
                context = appContext,
                alert = CodexNotificationPolicy.BackgroundTaskAlert(
                    key = "subagent:${threadId}:${item.id}",
                    title = title,
                    body = body,
                    deepLink = CodexNotificationPolicy.DeepLink(
                        route = CodexNotificationPolicy.TargetRoute.Chat,
                        threadId = threadId,
                    ),
                    isError = isErr,
                ),
            )
        }
        if (notifiedSubAgentCompletions.size > 400) {
            notifiedSubAgentCompletions.clear()
        }
    }

    private fun handleTerminalExited(tabId: Int, title: String, exitCode: Int) {
        val prefsSnapshot = _prefs.value
        val shouldPost = CodexNotificationPolicy.shouldPostAlert(
            appInForeground = CodexForegroundTracker.isAppInForeground.value,
            viewingChatStage = false, // terminal exits always notify when app is backgrounded; check foreground directly
            activeVisibleThreadId = null,
            eventThreadId = null,
            userPrefEnabled = prefsSnapshot.backgroundTasksEnabled,
        )
        // Suppress if user is already actively in the app foreground looking at workbench.
        if (!shouldPost || CodexForegroundTracker.isAppInForeground.value) return
        val ok = exitCode == 0
        val label = title.ifBlank { tr("终端 #$tabId", "Terminal #$tabId") }
        CodexNotificationCenter.postBackgroundTaskAlert(
            context = appContext,
            alert = CodexNotificationPolicy.BackgroundTaskAlert(
                key = "term:$tabId",
                title = if (ok) {
                    tr("终端命令已结束 · $label", "Terminal Exited · $label")
                } else {
                    tr("终端异常退出 ($exitCode) · $label", "Terminal Exited ($exitCode) · $label")
                },
                body = if (ok) {
                    tr("退出码 0 · 点击返回工作台终端查看输出", "Exit code 0 · tap to open terminal tab")
                } else {
                    tr("退出码 $exitCode · 点击返回工作台终端排查", "Exit code $exitCode · tap to inspect terminal output")
                },
                deepLink = CodexNotificationPolicy.DeepLink(
                    route = CodexNotificationPolicy.TargetRoute.Terminal,
                    terminalTabId = tabId,
                ),
                isError = !ok,
            ),
        )
    }

    private fun buildApprovalAlert(
        req: PendingServerRequest,
        requestKey: String,
        threadId: String?,
    ): CodexNotificationPolicy.ApprovalAlert {
        val obj = req.params as? JsonObject
        return when (req.kind) {
            ServerRequestKind.CommandExecutionApproval,
            ServerRequestKind.LegacyExecCommandApproval -> {
                val cmd = extractCommandPreview(req)
                val destructive = CodexNotificationPolicy.isDestructiveCommand(cmd)
                val title = if (destructive) {
                    tr("高危命令需进入应用审核", "High-Risk Command Needs Review")
                } else {
                    tr("命令执行审批请求", "Command Approval Required")
                }
                val body = cmd?.take(200)
                    ?: obj?.strField("reason")
                    ?: tr("Codex 请求执行一条终端命令", "Codex requested to run a shell command")
                CodexNotificationPolicy.ApprovalAlert(
                    requestKey = requestKey,
                    threadId = threadId,
                    category = CodexNotificationPolicy.ApprovalCategory.CommandExecution,
                    title = title,
                    body = body,
                    commandPreview = cmd,
                )
            }

            ServerRequestKind.FileChangeApproval,
            ServerRequestKind.LegacyApplyPatchApproval -> {
                val paths = extractChangedPaths(obj)
                val body = if (paths.isNotEmpty()) {
                    tr("修改文件：${paths.take(3).joinToString(", ")}", "Edit files: ${paths.take(3).joinToString(", ")}")
                } else {
                    obj?.strField("reason") ?: tr("Codex 请求修改工作区文件", "Codex requested file edits")
                }
                CodexNotificationPolicy.ApprovalAlert(
                    requestKey = requestKey,
                    threadId = threadId,
                    category = CodexNotificationPolicy.ApprovalCategory.FileChange,
                    title = tr("文件修改审批请求", "File Change Approval Required"),
                    body = body,
                )
            }

            ServerRequestKind.PermissionsApproval -> CodexNotificationPolicy.ApprovalAlert(
                requestKey = requestKey,
                threadId = threadId,
                category = CodexNotificationPolicy.ApprovalCategory.Permissions,
                title = tr("权限升级请求", "Permissions Request"),
                body = obj?.strField("reason") ?: tr("Codex 请求额外的沙箱/文件系统权限", "Codex requested additional permissions"),
            )

            ServerRequestKind.ToolUserInput -> {
                val firstQuestion = (obj?.get("questions") as? JsonArray)
                    ?.firstOrNull()
                    ?.let { (it as? JsonObject)?.strField("question") }
                CodexNotificationPolicy.ApprovalAlert(
                    requestKey = requestKey,
                    threadId = threadId,
                    category = CodexNotificationPolicy.ApprovalCategory.UserInput,
                    title = tr("Codex 需要你的回答", "Codex Needs Your Input"),
                    body = firstQuestion ?: tr("点击进入对话回答问题以继续执行", "Tap to answer question and continue"),
                )
            }

            ServerRequestKind.McpServerElicitation -> {
                val server = obj?.strField("serverName") ?: obj?.strField("server_name") ?: "MCP"
                val msg = obj?.strField("message") ?: tr("MCP 服务器请求确认或输入", "MCP server requires input")
                CodexNotificationPolicy.ApprovalAlert(
                    requestKey = requestKey,
                    threadId = threadId,
                    category = CodexNotificationPolicy.ApprovalCategory.McpElicitation,
                    title = tr("MCP 交互请求 · $server", "MCP Request · $server"),
                    body = msg.take(200),
                )
            }

            ServerRequestKind.DynamicToolCall -> {
                val tool = obj?.strField("tool") ?: obj?.strField("name") ?: "tool"
                CodexNotificationPolicy.ApprovalAlert(
                    requestKey = requestKey,
                    threadId = threadId,
                    category = CodexNotificationPolicy.ApprovalCategory.DynamicToolCall,
                    title = tr("动态工具调用 · $tool", "Dynamic Tool Call · $tool"),
                    body = tr("点击打开对话响应工具调用", "Tap to handle dynamic tool call"),
                )
            }

            else -> CodexNotificationPolicy.ApprovalAlert(
                requestKey = requestKey,
                threadId = threadId,
                category = CodexNotificationPolicy.ApprovalCategory.UserInput,
                title = tr("Codex 等待你的操作", "Codex Action Required"),
                body = req.method,
            )
        }
    }

    private fun extractThreadId(req: PendingServerRequest): String? {
        val obj = req.params as? JsonObject ?: return null
        return obj.strField("threadId") ?: obj.strField("thread_id") ?: obj.strField("conversationId")
    }

    private fun extractCommandPreview(req: PendingServerRequest): String? {
        val obj = req.params as? JsonObject ?: return null
        obj.strField("command")?.takeIf { it.isNotBlank() }?.let { return it }
        val arr = obj["command"] as? JsonArray ?: obj["argv"] as? JsonArray ?: return null
        return arr.mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(" ").takeIf { it.isNotBlank() }
    }

    private fun extractChangedPaths(obj: JsonObject?): List<String> {
        if (obj == null) return emptyList()
        val changes = obj["changes"] as? JsonArray ?: obj["fileChanges"] as? JsonArray ?: return emptyList()
        return changes.mapNotNull { elem ->
            (elem as? JsonObject)?.strField("path")
        }
    }

    private fun JsonObject.strField(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
}

internal fun RequestId.stableKey(): String = when (this) {
    is RequestId.Number -> "n:$value"
    is RequestId.Str -> "s:$value"
}
