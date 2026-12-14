package app.codex.ui.chat

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.protocol.AutoApprovalReviewInfo
import app.codex.protocol.CodexStateReducer
import app.codex.protocol.CommandExecutionApprovalDecision
import app.codex.protocol.DynamicToolCallOutputItem
import app.codex.protocol.FileChangeApprovalDecision
import app.codex.protocol.McpElicitationAction
import app.codex.protocol.NetworkAccess
import app.codex.protocol.PermissionGrantScope
import app.codex.protocol.QueuedSubmission
import app.codex.protocol.RequestId
import app.codex.protocol.SandboxPolicy
import app.codex.protocol.ServiceTier
import app.codex.protocol.ThreadGoalStatus
import app.codex.protocol.ThreadStartParams
import app.codex.protocol.TurnSettingsUpdateParams
import app.codex.protocol.TurnStartParams
import app.codex.protocol.TurnSteerParams
import app.codex.protocol.UserInput
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Modular workflow extensions for [CodexChatController]:
 * - Live mid-turn setting sync (`turn/settings/update`) & paginated history (`thread/turns/list`)
 * - Plan approval (`thread/prepareApprovedPlan`), Guardian override (`thread/approveGuardianDeniedAction`)
 * - `!shell` shortcut (`thread/shellCommand`) & Thread Memory (`thread/memory/read`, `thread/memoryMode/set`)
 * - Queue / Steer / Edit / Reorder (`thread/queue/...`, `turn/steer`)
 * - Long-Running Goals (`thread/goal/...`)
 * - Interactive ServerRequest Approval / UserInput / DynamicToolCall / Elicitation / UserVerification responders
 */

fun CodexChatController.syncActiveTurnSettings() {
    val s = session.value
    if (!s.turnInFlight) return
    val tid = s.activeThreadId ?: return
    val turnId = s.activeTurnId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    val cfg = ui.value
    controllerScope.launch {
        runCatching {
            client.turns.updateSettings(
                TurnSettingsUpdateParams(
                    threadId = tid,
                    turnId = turnId,
                    approvalsReviewer = cfg.approvalsReviewer,
                    model = s.activeModel,
                    effort = cfg.effectiveEffort,
                    serviceTier = when (cfg.serviceTier) {
                        ServiceTier.Fast -> "fast"
                        ServiceTier.Flex -> "flex"
                        null -> null
                    },
                ),
            )
        }
    }
}

fun CodexChatController.loadEarlierTurns() {
    val s = session.value
    val tid = s.activeThreadId ?: return
    val cursor = s.turnsBackwardsCursor ?: return
    if (ui.value.loadingEarlierTurns) return
    val client = CodexAppServerHost.shared.client ?: return
    updateUi { it.copy(loadingEarlierTurns = true) }
    controllerScope.launch {
        runCatching {
            client.workflow.turnsList(threadId = tid, cursor = cursor, limit = 20, sortDirection = "desc")
        }.onSuccess { page ->
            CodexAppServerHost.shared.updateSession { cur ->
                CodexStateReducer.prependTurns(cur, page.turns, page.backwardsCursor)
            }
            updateUi { it.copy(loadingEarlierTurns = false) }
        }.onFailure { err ->
            updateUi { it.copy(loadingEarlierTurns = false, errorMessage = err.message) }
        }
    }
}

fun CodexChatController.approvePlanAndImplement(context: Context, planMarkdown: String) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val prompt = client.threads.prepareApprovedPlan(tid, planMarkdown)
                .ifBlank { tr("已批准上述计划，请直接开始实施。", "Plan approved. Please implement it now.") }
            setPlanMode(false)
            val cfg = ui.value
            val cur = session.value
            client.turns.start(
                TurnStartParams(
                    threadId = tid,
                    input = listOf(UserInput.Text(prompt)),
                    cwd = cur.activeCwd ?: defaultGuestWorkspace(context),
                    approvalPolicy = cfg.approvalPolicy,
                    approvalsReviewer = cfg.approvalsReviewer,
                    sandboxPolicy = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled),
                    model = cur.activeModel,
                    effort = cfg.effectiveEffort,
                    serviceTier = cfg.serviceTier,
                ),
            )
        }.onSuccess {
            setStatus(tr("已批准计划并开始执行", "Plan approved — implementation started"))
        }.onFailure { err ->
            setError(err.message)
        }
    }
}

fun CodexChatController.approveGuardianDeniedAction(info: AutoApprovalReviewInfo) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    val eventPayload = info.rawEvent ?: buildJsonObject {
        if (!info.reviewId.isNullOrBlank()) put("reviewId", info.reviewId!!)
        put("itemId", info.itemId)
        put("status", info.status)
    }
    controllerScope.launch {
        runCatching {
            client.workflow.approveGuardianDeniedAction(tid, eventPayload)
        }.onSuccess {
            setStatus(tr("已覆盖 Guardian 拦截并放行该操作", "Overrode Guardian decision and approved action"))
        }.onFailure { err ->
            setError(err.message)
        }
    }
}

fun CodexChatController.runShellShortcut(
    context: Context,
    command: String,
    onAccepted: () -> Unit = {},
) {
    if (command.isBlank()) return
    controllerScope.launch {
        val client = CodexAppServerHost.shared.ensureConnected(context = context).getOrElse { err ->
            setError(err.message)
            return@launch
        }
        val cur = session.value
        val cfg = ui.value
        val threadId = cur.activeThreadId ?: run {
            val started = runCatching {
                client.threads.start(
                    ThreadStartParams(
                        model = cur.activeModel,
                        modelProvider = cur.activeModelProvider,
                        cwd = defaultGuestWorkspace(context),
                        approvalPolicy = cfg.approvalPolicy,
                        approvalsReviewer = cfg.approvalsReviewer,
                        serviceTier = cfg.serviceTier,
                    ),
                )
            }.getOrElse { err ->
                setError(err.message)
                return@launch
            }
            CodexAppServerHost.shared.updateSession { s ->
                CodexStateReducer.onThreadHydrated(s, started.thread, started.model, started.modelProvider, started.cwd)
            }
            started.thread.id
        }
        runCatching {
            client.threads.shellCommand(threadId = threadId, command = command)
        }.onSuccess {
            onAccepted()
            setStatus("$ $command")
        }.onFailure { err ->
            setError(err.message)
        }
    }
}

fun CodexChatController.loadThreadMemory() {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.memoryRead(tid) }
            .onSuccess { summary -> updateUi { it.copy(threadMemorySummary = summary.orEmpty()) } }
            .onFailure { err -> setError(err.message) }
    }
}

fun CodexChatController.setThreadMemoryEnabled(enabled: Boolean) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.memoryModeSet(tid, enabled) }
            .onSuccess {
                updateUi { it.copy(threadMemoryEnabled = enabled) }
                setStatus(
                    if (enabled) tr("已开启本线程记忆", "Thread memory enabled")
                    else tr("已关闭本线程记忆", "Thread memory disabled"),
                )
            }
            .onFailure { err -> setError(err.message) }
    }
}

fun CodexChatController.loadModelConsoleMetadata() {
    val client = CodexAppServerHost.shared.client ?: return
    val cwd = session.value.activeCwd
    controllerScope.launch {
        val modes = runCatching { client.models.collaborationModesListTyped() }.getOrDefault(emptyList())
        val perms = runCatching { client.models.permissionProfilesList(cwd) }.getOrDefault(emptyList())
        val caps = runCatching { client.models.capabilitiesRead() }.getOrNull()
        updateUi {
            it.copy(
                collaborationModes = modes,
                permissionProfiles = perms,
                providerCapabilities = caps,
            )
        }
    }
}

fun CodexChatController.refreshQueue(threadId: String? = session.value.activeThreadId) {
    val tid = threadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.workflow.queueList(tid).data }.onSuccess { items ->
            CodexAppServerHost.shared.updateSession { it.copy(queuedTurns = items) }
        }
    }
}

fun CodexChatController.steerQueuedItem(item: QueuedSubmission) {
    val s = session.value
    val tid = s.activeThreadId ?: return
    val turnId = s.activeTurnId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.turns.steer(TurnSteerParams(threadId = tid, expectedTurnId = turnId, input = item.input))
            client.workflow.queueDelete(tid, item.id)
            refreshQueue(tid)
        }.onFailure { err ->
            refreshQueue(tid)
            setError(err.message ?: tr("插队发送失败，消息已保留在队列中", "Steer failed; message kept in queue"))
        }
    }
}

fun CodexChatController.editQueuedItem(queuedId: String, newText: String) {
    val clean = newText.trim()
    if (clean.isEmpty()) return
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.workflow.queueUpdate(tid, queuedId, listOf(UserInput.Text(clean)))
            refreshQueue(tid)
        }.onFailure { setError(it.message) }
    }
}

fun CodexChatController.reorderQueuedItems(orderedIds: List<String>) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.workflow.queueReorder(tid, orderedIds)
            refreshQueue(tid)
        }.onFailure { setError(it.message) }
    }
}

fun CodexChatController.removeQueuedItem(queuedId: String) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.workflow.queueDelete(tid, queuedId)
            refreshQueue(tid)
        }.onFailure { setError(it.message) }
    }
}

fun CodexChatController.resumeQueuedTurns() {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.workflow.queueStart(tid) }
            .onSuccess { setQueuePaused(false) }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.setGoal(objective: String) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.workflow.goalSet(tid, objective = objective, status = ThreadGoalStatus.Active) }
            .onSuccess { goal ->
                if (goal != null) CodexAppServerHost.shared.updateSession { it.copy(goal = goal) }
                setStatus(tr("已设定长时目标", "Goal set"))
            }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.toggleGoalPause() {
    val goal = session.value.goal ?: return
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    val next = if (goal.status == ThreadGoalStatus.Paused) ThreadGoalStatus.Active else ThreadGoalStatus.Paused
    controllerScope.launch {
        runCatching { client.workflow.goalSet(tid, status = next) }
            .onSuccess { updated ->
                if (updated != null) CodexAppServerHost.shared.updateSession { it.copy(goal = updated) }
            }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.clearGoal() {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.workflow.goalClear(tid) }
            .onSuccess { CodexAppServerHost.shared.updateSession { it.copy(goal = null) } }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.respondCommandApproval(id: RequestId, decision: CommandExecutionApprovalDecision) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.respondCommandApproval(id, decision) }
            .onSuccess { CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) } }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.respondFileChangeApproval(id: RequestId, decision: FileChangeApprovalDecision) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.respondFileChangeApproval(id, decision) }
            .onSuccess { CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) } }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.declineAndSteer(
    context: Context,
    id: RequestId,
    isFileChange: Boolean,
    alternativeInstruction: String,
) {
    val clean = alternativeInstruction.trim()
    if (isFileChange) {
        respondFileChangeApproval(id, FileChangeApprovalDecision.Decline)
    } else {
        respondCommandApproval(id, CommandExecutionApprovalDecision.Decline)
    }
    if (clean.isNotEmpty()) {
        sendOrQueuePrompt(context, clean, forceSteer = true)
    }
}

fun CodexChatController.respondToolUserInput(id: RequestId, answers: Map<String, List<String>>) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.respondToolUserInput(id, answers) }
            .onSuccess { CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) } }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.respondDynamicToolCall(id: RequestId, success: Boolean, outputText: String) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            if (success) {
                client.respondDynamicToolCall(
                    id = id,
                    contentItems = listOf(DynamicToolCallOutputItem(type = "inputText", text = outputText)),
                    success = true,
                )
            } else {
                client.respondDynamicToolCallError(id = id, errorMessage = outputText)
            }
        }.onSuccess {
            CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) }
        }.onFailure { setError(it.message) }
    }
}

fun CodexChatController.respondMcpElicitation(
    id: RequestId,
    action: McpElicitationAction,
    content: JsonElement? = null,
    meta: JsonElement? = null,
) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.respondMcpElicitation(id, action, content, meta) }
            .onSuccess { CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) } }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.triggerUserVerification(
    requestId: RequestId,
    serverName: String,
    challenge: JsonObject?,
) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val challengeStr = challenge?.toString().orEmpty()
            val result = client.remote.userVerificationVerify(
                challenge = challengeStr,
                title = tr("身份验证请求", "Verification Required"),
                description = tr("MCP 服务 $serverName 请求身份校验", "MCP server $serverName requested verification"),
            )
            val meta = buildJsonObject {
                put("openai/userVerification", result)
                if (challenge != null) put("challenge", challenge)
            }
            client.respondMcpElicitation(requestId, McpElicitationAction.Accept, content = null, meta = meta)
        }.onSuccess {
            CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, requestId) }
        }.onFailure { err ->
            setError(err.message)
        }
    }
}

fun CodexChatController.respondPermissionsApproval(
    id: RequestId,
    permissions: JsonObject,
    scopeGrant: PermissionGrantScope,
) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.respondPermissionsApproval(id, permissions, scopeGrant) }
            .onSuccess { CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) } }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.revertAndEditTurn(turnId: String, promptText: String) {
    val threadId = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.threads.revert(threadId = threadId, beforeTurnId = turnId)
            client.threads.read(threadId, includeTurns = true).thread
        }.onSuccess { updatedThread ->
            CodexAppServerHost.shared.updateSession { s ->
                CodexStateReducer.onThreadHydrated(s, updatedThread)
            }
            if (promptText.isNotBlank()) injectIntoDraft(promptText)
        }.onFailure { setError(it.message) }
    }
}

internal fun CodexChatController.handleSlashCommand(context: Context, raw: String): Boolean {
    val parts = raw.split(" ", limit = 2)
    val cmd = parts[0].lowercase()
    val arg = parts.getOrNull(1)?.trim().orEmpty()
    return when (cmd) {
        "/new", "/clear" -> {
            startNewThread(context)
            true
        }
        "/fork" -> {
            val tid = session.value.activeThreadId
            if (!tid.isNullOrBlank()) forkThread(tid)
            else setStatus(tr("当前没有可分叉的线程", "No active thread to fork"))
            true
        }
        "/undo", "/rollback" -> {
            val lastTurnId = session.value.items.lastOrNull { !it.turnId.isNullOrBlank() }?.turnId
            if (!lastTurnId.isNullOrBlank()) {
                revertAndEditTurn(lastTurnId, "")
                setStatus(tr("已撤回上一轮变更", "Reverted last turn"))
            } else {
                setStatus(tr("当前没有可撤回的轮次", "No turn to revert"))
            }
            true
        }
        "/stop", "/interrupt" -> {
            interruptActiveTurn()
            setStatus(tr("已请求中断当前执行", "Interrupt requested"))
            true
        }
        "/rename" -> {
            val tid = session.value.activeThreadId
            if (!tid.isNullOrBlank() && arg.isNotBlank()) {
                renameThread(tid, arg)
                setStatus(tr("已重命名线程：$arg", "Renamed thread to: $arg"))
            } else {
                setStatus(tr("用法：/rename <新名称>", "Usage: /rename <new title>"))
            }
            true
        }
        "/effort" -> {
            val mapped = when (arg.lowercase()) {
                "off", "none" -> app.codex.protocol.ReasoningEffort.None
                "minimal", "min" -> app.codex.protocol.ReasoningEffort.Minimal
                "low" -> app.codex.protocol.ReasoningEffort.Low
                "medium", "med" -> app.codex.protocol.ReasoningEffort.Medium
                "high" -> app.codex.protocol.ReasoningEffort.High
                "xhigh" -> app.codex.protocol.ReasoningEffort.XHigh
                "max" -> app.codex.protocol.ReasoningEffort.Max
                else -> null
            }
            if (mapped != null) {
                setEffort(mapped)
                setStatus(tr("思考深度已设为 ${mapped.name}", "Reasoning effort set to ${mapped.name}"))
            } else {
                setStatus(tr("用法：/effort <none|minimal|low|medium|high|xhigh|max>", "Usage: /effort <none|minimal|low|medium|high|xhigh|max>"))
            }
            true
        }
        "/fast" -> {
            setServiceTier(app.codex.protocol.ServiceTier.Fast)
            setStatus(tr("已切换至 Fast 服务档位", "Switched service tier to Fast"))
            true
        }
        "/flex" -> {
            setServiceTier(app.codex.protocol.ServiceTier.Flex)
            setStatus(tr("已切换至 Flex 服务档位", "Switched service tier to Flex"))
            true
        }
        "/approval" -> {
            cycleApprovalMode()
            setStatus(tr("已切换审批策略：${ui.value.approvalPolicy.name}", "Approval policy: ${ui.value.approvalPolicy.name}"))
            true
        }
        "/review" -> {
            startUncommittedCodeReview()
            true
        }
        "/compact" -> {
            compactActiveThread()
            true
        }
        "/plan" -> {
            togglePlanMode()
            setStatus(
                if (ui.value.planMode) tr("已开启 Plan 模式", "Plan mode enabled")
                else tr("已关闭 Plan 模式", "Plan mode disabled"),
            )
            true
        }
        "/persistent" -> {
            togglePersistentMode()
            setStatus(
                if (ui.value.persistentMode) tr("已启用 Persistent (∞) 持久模式", "Persistent (∞) mode enabled")
                else tr("已关闭 Persistent 模式", "Persistent mode disabled"),
            )
            true
        }
        "/goal" -> {
            if (arg.isNotBlank()) setGoal(arg) else clearGoal()
            true
        }
        "/memory" -> {
            loadThreadMemory()
            setStatus(tr("已刷新当前线程记忆摘要", "Refreshed thread memory summary"))
            true
        }
        "/status" -> {
            val s = session.value
            val tokens = s.tokenUsage?.total?.totalTokens ?: 0L
            val model = s.activeModel?.substringAfterLast('/') ?: "default"
            val prov = s.activeModelProvider ?: "openai"
            setStatus("$model ($prov) · ${s.threadStatus} · ${tokens} tok")
            true
        }
        "/help" -> {
            setStatus("/new /clear /fork /undo /stop /rename /effort /approval /fast /flex /plan /review /compact /goal /persistent /memory /status !cmd")
            true
        }
        else -> false
    }
}

fun CodexChatController.startUncommittedCodeReview() {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.turns.reviewStart(
                app.codex.protocol.ReviewStartParams(
                    threadId = tid,
                    target = buildJsonObject { put("type", "uncommittedChanges") },
                    delivery = "inline",
                ),
            )
        }.onSuccess {
            setStatus(tr("已启动本地变更代码审查", "Started code review on uncommitted changes"))
        }.onFailure { err ->
            setError(err.message)
        }
    }
}

fun CodexChatController.compactActiveThread() {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.compactStart(tid) }
            .onSuccess { setStatus(tr("正在压缩会话上下文…", "Compacting thread context…")) }
            .onFailure { err -> setError(err.message) }
    }
}

fun CodexChatController.renameThread(threadId: String, newName: String) {
    val clean = newName.trim()
    if (clean.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.rename(threadId, clean) }
            .onSuccess { refreshThreads() }
            .onFailure { err -> setError(err.message) }
    }
}

fun CodexChatController.forkThread(threadId: String) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.fork(threadId) }
            .onSuccess { resp ->
                app.codex.core.render.CodexMemoryTrimmer.onThreadReplaced()
                CodexAppServerHost.shared.updateSession { s ->
                    CodexStateReducer.onThreadHydrated(s, resp.thread, resp.model, resp.modelProvider, resp.cwd)
                }
                refreshThreads()
            }
            .onFailure { err -> setError(err.message) }
    }
}

fun CodexChatController.archiveThread(threadId: String, archive: Boolean) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            if (archive) client.threads.archive(threadId) else client.threads.unarchive(threadId)
        }.onSuccess { refreshThreads() }
            .onFailure { err -> setError(err.message) }
    }
}

fun CodexChatController.deleteThread(threadId: String) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.delete(threadId) }
            .onSuccess {
                if (session.value.activeThreadId == threadId) {
                    app.codex.core.render.CodexMemoryTrimmer.onThreadReplaced()
                    CodexAppServerHost.shared.updateSession { it.copy(activeThreadId = null, items = emptyList()) }
                }
                refreshThreads()
            }
            .onFailure { err -> setError(err.message) }
    }
}

fun CodexChatController.searchFilesForMention(context: Context, query: String) {
    val client = CodexAppServerHost.shared.client ?: return
    val root = session.value.activeCwd ?: defaultGuestWorkspace(context)
    controllerScope.launch {
        runCatching { client.workspace.fuzzyFileSearch(query, listOf(root)) }
            .onSuccess { results -> updateUi { it.copy(fileSuggestions = results.take(18)) } }
    }
}

fun CodexChatController.loadSkillsForComposer(context: Context) {
    val client = CodexAppServerHost.shared.client ?: return
    val root = session.value.activeCwd ?: defaultGuestWorkspace(context)
    controllerScope.launch {
        runCatching { client.ecosystem.skillsList(listOf(root)) }
            .onSuccess { skills -> updateUi { it.copy(availableSkills = skills.filter { s -> s.enabled }) } }
    }
}
