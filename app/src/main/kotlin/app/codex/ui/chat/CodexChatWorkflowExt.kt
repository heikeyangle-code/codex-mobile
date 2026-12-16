package app.codex.ui.chat

import kotlinx.serialization.json.JsonPrimitive

import app.codex.protocol.ThreadAttachment

import android.content.ClipData
import android.content.ClipboardManager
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
import app.codex.protocol.ThreadItemType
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
    val tid = s.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    val cfg = ui.value
    val tierWire = when (cfg.serviceTier) {
        ServiceTier.Fast -> "fast"
        ServiceTier.Flex -> "flex"
        null -> null
    }
    controllerScope.launch {
        if (s.turnInFlight && !s.activeTurnId.isNullOrBlank()) {
            runCatching {
                client.turns.updateSettings(
                    TurnSettingsUpdateParams(
                        threadId = tid,
                        turnId = s.activeTurnId!!,
                        approvalsReviewer = cfg.approvalsReviewer,
                        model = s.activeModel,
                        effort = cfg.effectiveEffort,
                        serviceTier = tierWire,
                    ),
                )
            }
        } else {
            runCatching {
                client.workflow.updateThreadSettings(
                    threadId = tid,
                    settings = buildJsonObject {
                        put(
                            "approvalPolicy",
                            when (cfg.approvalPolicy) {
                                app.codex.protocol.AskForApproval.Never -> "never"
                                app.codex.protocol.AskForApproval.OnRequest -> "on-request"
                                app.codex.protocol.AskForApproval.UnlessTrusted -> "on-request"
                            },
                        )
                        put(
                            "approvalsReviewer",
                            when (cfg.approvalsReviewer) {
                                app.codex.protocol.ApprovalsReviewer.AutoReview -> "auto_review"
                                app.codex.protocol.ApprovalsReviewer.User -> "user"
                            },
                        )
                        put("effort", cfg.effectiveEffort.name.lowercase())
                        if (tierWire != null) put("serviceTier", tierWire)
                        cfg.selectedPermissionProfile?.takeIf { it.isNotBlank() }?.let { put("permissions", it) }
                    },
                )
            }
        }
    }
}

fun CodexChatController.setPermissionProfile(profileId: String?) {
    updateUi { it.copy(selectedPermissionProfile = profileId?.takeIf { p -> p.isNotBlank() }) }
    syncActiveTurnSettings()
}

/**
 * Upstream `codex app-server` strictly rejects `turn/start` requests that specify BOTH
 * `permissions` and `sandboxPolicy` (`permissions cannot be combined with sandboxPolicy`).
 * Keep them mutually exclusive: when a server permission profile is selected, omit `sandboxPolicy`.
 */
internal fun resolveTurnSandboxAndPermissions(
    isRemote: Boolean,
    selectedPermissionProfile: String?,
): Pair<SandboxPolicy?, String?> {
    val cleanProfile = selectedPermissionProfile?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanProfile != null) return null to cleanProfile
    val sandbox = if (isRemote) null else SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled)
    return sandbox to null
}

/**
 * Formats upstream permission profile identifiers (e.g. `:danger-full-access`, `:workspace-write`,
 * `:read-only`) into clean human-readable labels without raw leading colons.
 */
internal fun formatPermissionProfileLabel(rawProfile: String?): String {
    val clean = rawProfile?.trim()?.removePrefix(":")?.trim().orEmpty()
    if (clean.isEmpty()) return ""
    return when (clean.lowercase()) {
        "danger-full-access", "full-access" -> tr("完全访问", "Full Access")
        "workspace-write" -> tr("工作区可写", "Workspace Write")
        "read-only", "readonly" -> tr("只读沙箱", "Read-Only")
        else -> clean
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
            val remote = (CodexAppServerHost.shared.status.value as? CodexAppServerHost.HostStatus.Connected)?.isRemote == true
            val (resolvedSandbox, resolvedPermissions) = resolveTurnSandboxAndPermissions(
                isRemote = remote,
                selectedPermissionProfile = cfg.selectedPermissionProfile,
            )
            client.turns.start(
                TurnStartParams(
                    threadId = tid,
                    input = listOf(UserInput.Text(prompt)),
                    cwd = cur.activeCwd ?: defaultGuestWorkspace(context),
                    approvalPolicy = cfg.approvalPolicy,
                    approvalsReviewer = cfg.approvalsReviewer,
                    sandboxPolicy = resolvedSandbox,
                    permissions = resolvedPermissions,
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

fun CodexChatController.setGoal(objective: String, context: Context? = null) {
    val clean = objective.trim()
    if (clean.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    val existing = session.value.goal
    // Align with upstream codex-cli edited_goal_status(): preserve Paused/Blocked/UsageLimited on edit,
    // and activate on new goal or BudgetLimited/Complete.
    val nextStatus = when (existing?.status) {
        ThreadGoalStatus.Paused,
        ThreadGoalStatus.Blocked,
        ThreadGoalStatus.UsageLimited -> existing.status
        else -> ThreadGoalStatus.Active
    }
    controllerScope.launch {
        val tid = session.value.activeThreadId ?: run {
            val ctx = context ?: run {
                setStatus(tr("请先开启或进入一个线程再设定 Goal", "Start or open a thread before setting a Goal"))
                return@launch
            }
            val cur = session.value
            val cfg = ui.value
            val started = runCatching {
                client.threads.start(
                    ThreadStartParams(
                        model = cur.activeModel,
                        modelProvider = cur.activeModelProvider,
                        cwd = cur.activeCwd ?: defaultGuestWorkspace(ctx),
                        approvalPolicy = cfg.approvalPolicy,
                        approvalsReviewer = cfg.approvalsReviewer,
                        serviceTier = cfg.serviceTier,
                    ),
                )
            }.getOrElse { err ->
                setError(err.message)
                return@launch
            }
            CodexAppServerHost.shared.updateSession { st ->
                CodexStateReducer.onThreadHydrated(st, started.thread, started.model, started.modelProvider, started.cwd)
            }
            started.thread.id
        }
        runCatching {
            client.workflow.goalSet(
                threadId = tid,
                objective = clean,
                status = nextStatus,
                tokenBudget = existing?.tokenBudget,
            )
        }
            .onSuccess { goal ->
                if (goal != null) CodexAppServerHost.shared.updateSession { it.copy(goal = goal) }
                setStatus(
                    if (existing != null) tr("已更新长时目标", "Goal updated")
                    else tr("已设定长时目标", "Goal set"),
                )
            }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.setGoalStatus(status: ThreadGoalStatus) {
    val goal = session.value.goal
    if (goal == null) {
        setStatus(tr("当前线程没有活跃的 Goal", "No active Goal in this thread"))
        return
    }
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.workflow.goalSet(tid, status = status) }
            .onSuccess { updated ->
                if (updated != null) CodexAppServerHost.shared.updateSession { it.copy(goal = updated) }
                setStatus(
                    when (status) {
                        ThreadGoalStatus.Paused -> tr("Goal 已暂停", "Goal paused")
                        ThreadGoalStatus.Active -> tr("Goal 已恢复运行", "Goal resumed")
                        else -> tr("Goal 状态已更新", "Goal status updated")
                    },
                )
            }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.toggleGoalPause() {
    val goal = session.value.goal ?: return
    val next = if (goal.status == ThreadGoalStatus.Active) ThreadGoalStatus.Paused else ThreadGoalStatus.Active
    setGoalStatus(next)
}

fun CodexChatController.clearGoal() {
    val tid = session.value.activeThreadId
    if (tid.isNullOrBlank()) {
        setStatus(tr("当前没有可清除的 Goal", "No Goal to clear"))
        return
    }
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.workflow.goalClear(tid) }
            .onSuccess {
                CodexAppServerHost.shared.updateSession { it.copy(goal = null) }
                setStatus(tr("已清除长时目标", "Goal cleared"))
            }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.respondCommandApproval(id: RequestId, decision: CommandExecutionApprovalDecision) {
    val client = CodexAppServerHost.shared.client ?: return
    val isLegacy = session.value.pendingRequests.firstOrNull { it.id == id }?.kind ==
        app.codex.protocol.ServerRequestKind.LegacyExecCommandApproval
    controllerScope.launch {
        runCatching {
            if (isLegacy) client.respondLegacyCommandApproval(id, decision)
            else client.respondCommandApproval(id, decision)
        }
            .onSuccess { CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) } }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.respondFileChangeApproval(id: RequestId, decision: FileChangeApprovalDecision) {
    val client = CodexAppServerHost.shared.client ?: return
    val isLegacy = session.value.pendingRequests.firstOrNull { it.id == id }?.kind ==
        app.codex.protocol.ServerRequestKind.LegacyApplyPatchApproval
    controllerScope.launch {
        runCatching {
            if (isLegacy) client.respondLegacyFileChangeApproval(id, decision)
            else client.respondFileChangeApproval(id, decision)
        }
            .onSuccess { CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) } }
            .onFailure { setError(it.message) }
    }
}

fun CodexChatController.rejectUnknownServerRequest(id: RequestId, reason: String = "Unsupported request on mobile client") {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.rpc.rejectServerRequest(id, app.codex.protocol.RpcErrorCodes.METHOD_NOT_FOUND, reason)
        }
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
        "/stop", "/interrupt", "/clean" -> {
            interruptActiveTurn()
            setStatus(tr("已请求中断当前执行", "Interrupt requested"))
            true
        }
        "/rename", "/title" -> {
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
                "off", "none", "instant" -> app.codex.protocol.ReasoningEffort.None
                "minimal", "min" -> app.codex.protocol.ReasoningEffort.Minimal
                "low", "light" -> app.codex.protocol.ReasoningEffort.Low
                "medium", "med" -> app.codex.protocol.ReasoningEffort.Medium
                "high" -> app.codex.protocol.ReasoningEffort.High
                "xhigh", "extra" -> app.codex.protocol.ReasoningEffort.XHigh
                "max", "ultra" -> app.codex.protocol.ReasoningEffort.Max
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
        "/permissions" -> {
            requestComposerSheet("permissions")
            true
        }
        "/model" -> {
            requestComposerSheet("model")
            true
        }
        "/skills" -> {
            requestComposerSheet("skills")
            true
        }
        "/mention" -> {
            requestComposerSheet("mention")
            true
        }
        "/voice" -> {
            requestComposerSheet("voice")
            true
        }
        "/attachments", "/attach" -> {
            openAttachmentsSheet()
            true
        }
        "/guardian" -> {
            runGuardianReview(arg)
            true
        }
        "/usage" -> {
            val u = session.value.tokenUsage
            if (u == null) {
                setStatus(tr("暂无上下文用量统计", "No token usage data yet"))
            } else {
                val pct = u.contextUsedPercent?.toInt()
                val win = u.modelContextWindow
                val pctStr = if (pct != null) "$pct%" else "—"
                val winStr = if (win != null && win > 0L) " / ${win / 1000}k" else ""
                setStatus("Context: $pctStr · Last ${u.last.totalTokens} tok · Total ${u.total.totalTokens} tok$winStr")
            }
            true
        }
        "/approval", "/approve" -> {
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
            if (arg.isNotBlank()) {
                setPlanMode(true)
                sendOrQueuePrompt(context, arg)
            } else {
                togglePlanMode()
                setStatus(
                    if (ui.value.planMode) tr("已开启 Plan 模式", "Plan mode enabled")
                    else tr("已关闭 Plan 模式", "Plan mode disabled"),
                )
            }
            true
        }
        "/persistent" -> {
            if (arg.isNotBlank()) {
                if (!ui.value.persistentMode) togglePersistentMode()
                sendOrQueuePrompt(context, arg)
            } else {
                togglePersistentMode()
                setStatus(
                    if (ui.value.persistentMode) tr("已启用 Persistent (∞) 持久模式", "Persistent (∞) mode enabled")
                    else tr("已关闭 Persistent 模式", "Persistent mode disabled"),
                )
            }
            true
        }
        "/goal" -> {
            val lowerArg = arg.lowercase()
            when {
                arg.isBlank() -> {
                    val cur = session.value.goal
                    if (cur != null) {
                        setStatus("Goal (${cur.status.name}): ${cur.objective.take(64)}")
                    }
                    requestGoalEditor()
                }
                lowerArg == "pause" -> setGoalStatus(ThreadGoalStatus.Paused)
                lowerArg == "resume" -> setGoalStatus(ThreadGoalStatus.Active)
                lowerArg == "clear" -> clearGoal()
                lowerArg == "edit" -> requestGoalEditor()
                lowerArg.startsWith("edit ") -> {
                    val edited = arg.substring(5).trim()
                    if (edited.isNotBlank()) setGoal(edited, context) else requestGoalEditor()
                }
                else -> setGoal(arg, context)
            }
            true
        }
        "/diff" -> {
            val stats = session.value.diffStats
            if (stats.hasChanges) {
                setStatus(tr("当前变更：+${stats.added} -${stats.removed}（${stats.fileCount} 文件），左滑进入工作台 Diff", "Changes: +${stats.added} -${stats.removed} (${stats.fileCount} files) — swipe left for Diff"))
            } else {
                setStatus(tr("当前工作区暂无未提交代码变更", "No uncommitted diff in current workspace"))
            }
            true
        }
        "/side", "/btw" -> {
            requestSideChat(arg.takeIf { it.isNotBlank() })
            true
        }
        "/subagents" -> {
            requestAgentsCenter(initialTab = 0)
            true
        }
        "/agents" -> {
            requestAgentsCenter(initialTab = 1)
            true
        }
        "/recap" -> {
            sendOrQueuePrompt(
                context,
                tr(
                    "请简明总结本线程至今的关键进展、已改动文件和待办事项。",
                    "Provide a concise recap of our progress, changed files, and remaining next steps in this conversation.",
                ),
            )
            true
        }
        "/init" -> {
            sendOrQueuePrompt(
                context,
                tr(
                    "请分析当前工作区代码库结构、构建方式与约定，并生成或更新一份精准的 AGENTS.md 指导文件。",
                    "Inspect this workspace repository structure, build/test conventions, and create or update a concise AGENTS.md guide for Codex.",
                ),
            )
            true
        }
        "/copy" -> {
            val lastReply = session.value.items
                .lastOrNull { it.type == ThreadItemType.AgentMessage && it.text.isNotBlank() }
                ?.text
            if (!lastReply.isNullOrBlank()) {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Codex Reply", lastReply))
                setStatus(tr("已复制最新一条回复到剪贴板", "Copied last reply to clipboard"))
            } else {
                setStatus(tr("当前没有可复制的助手回复", "No assistant reply to copy"))
            }
            true
        }
        "/pwd", "/cwd" -> {
            val cwd = session.value.activeCwd?.takeIf { it.isNotBlank() } ?: tr("未挂载工作区", "No workspace mounted")
            setStatus(cwd)
            true
        }
        "/ps" -> {
            val tid = session.value.activeThreadId
            val client = CodexAppServerHost.shared.client
            if (tid.isNullOrBlank() || client == null) {
                setStatus(tr("当前没有活跃线程", "No active thread"))
            } else {
                controllerScope.launch {
                    runCatching { client.workflow.backgroundTerminalsList(tid) }
                        .onSuccess { terms ->
                            if (terms.isEmpty()) {
                                setStatus(tr("当前没有后台运行中的终端进程", "No background terminals running"))
                            } else {
                                setStatus(terms.joinToString(" · ") { "${it.command.take(28)} (${it.status})" })
                            }
                        }
                        .onFailure { setError(it.message) }
                }
            }
            true
        }
        "/archive" -> {
            val tid = session.value.activeThreadId
            if (!tid.isNullOrBlank()) {
                archiveThread(tid, archive = true)
                setStatus(tr("已归档当前线程", "Archived active thread"))
            } else {
                setStatus(tr("当前没有可归档的线程", "No active thread to archive"))
            }
            true
        }
        "/memory", "/memories" -> {
            loadThreadMemory()
            setStatus(tr("已刷新当前线程记忆摘要", "Refreshed thread memory summary"))
            true
        }
        "/status" -> {
            val s = session.value
            val tokens = s.tokenUsage?.total?.totalTokens ?: 0L
            val model = s.activeModel?.substringAfterLast('/') ?: "default"
            val prov = s.activeModelProvider ?: "openai"
            val goalTag = s.goal?.let { " · Goal:${it.status.name}" }.orEmpty()
            setStatus("$model ($prov) · ${s.threadStatus} · ${tokens} tok$goalTag")
            true
        }
        "/help" -> {
            setStatus("/new /fork /undo /stop /rename /effort /approval /fast /flex /plan /side /btw /agents /subagents /review /compact /recap /init /goal [pause|resume|edit|clear] /persistent /copy /pwd /ps /archive /memory /status !cmd")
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

fun CodexChatController.forkThread(threadId: String, lastTurnId: String? = null) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.fork(threadId = threadId, lastTurnId = lastTurnId) }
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

/**
 * Official Codex CLI (`agent_picker.rs`) root-scoped sub-agent discovery:
 * queries `thread/list` with `ancestorThreadId`, `sourceKinds`, and `useStateDbOnly = true`
 * for both active (`archived = false`) and archived (`archived = true`) spawned descendants,
 * hydrating `subAgentsByRoot` and `subAgentMetaById` so cards & sidebars show `Nickname [role]`.
 */
fun CodexChatController.refreshSubAgentsForThread(rootThreadId: String) {
    val cleanRoot = rootThreadId.trim()
    if (cleanRoot.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    updateUi { it.copy(loadingSubAgents = true) }
    controllerScope.launch {
        val activeList = mutableListOf<app.codex.protocol.ThreadRecord>()
        val allMeta = mutableMapOf<String, app.codex.protocol.ThreadRecord>()
        val sourceKinds = listOf("subAgentThreadSpawn", "subAgent", "subAgentReview", "subAgentOther")

        for (archived in listOf(false, true)) {
            val resp = runCatching {
                client.threads.list(
                    app.codex.protocol.ThreadListParams(
                        limit = 100,
                        archived = archived,
                        sortDirection = "desc",
                        modelProviders = emptyList(),
                        sourceKinds = sourceKinds,
                        useStateDbOnly = true,
                        ancestorThreadId = cleanRoot,
                    ),
                )
            }.getOrNull()
            val rows = resp?.data.orEmpty()
            if (rows.isNotEmpty()) {
                rows.forEach { t -> allMeta[t.id] = t }
                if (!archived) activeList.addAll(rows)
            } else if (!archived) {
                // Fallback to direct parentThreadId when server does not index ancestorThreadId
                val direct = runCatching {
                    client.threads.list(
                        app.codex.protocol.ThreadListParams(
                            limit = 100,
                            archived = false,
                            sortDirection = "desc",
                            modelProviders = emptyList(),
                            sourceKinds = sourceKinds,
                            useStateDbOnly = true,
                            parentThreadId = cleanRoot,
                        ),
                    )
                }.getOrNull()?.data.orEmpty()
                direct.forEach { t -> allMeta[t.id] = t }
                activeList.addAll(direct)
            }
        }

        // Active-first ordering matching `sidebar_subagents.rs`: active -> waiting -> idle -> archived
        val ordered = activeList
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<app.codex.protocol.ThreadRecord> { it.isActive }
                    .thenByDescending { it.isWaitingForUser }
                    .thenByDescending { it.recencyAt ?: it.updatedAt },
            )

        updateUi { cur ->
            cur.copy(
                subAgentsByRoot = cur.subAgentsByRoot + (cleanRoot to ordered),
                subAgentMetaById = cur.subAgentMetaById + allMeta,
                loadingSubAgents = false,
            )
        }
    }
}

fun CodexChatController.returnToParentThread() {
    val parentId = session.value.activeParentThreadId?.takeIf { it.isNotBlank() } ?: return
    openThread(parentId)
}

fun CodexChatController.interruptSubAgentThread(subAgentThreadId: String) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            val readResp = client.threads.read(subAgentThreadId, includeTurns = true)
            val turnId = readResp.thread.turns.lastOrNull { it.status == "inProgress" }?.id
                ?: readResp.thread.turns.lastOrNull()?.id
            if (!turnId.isNullOrBlank()) {
                client.turns.interrupt(subAgentThreadId, turnId)
            }
        }.onSuccess {
            setStatus(tr("已发送子代理中断指令", "Sent interrupt to subagent"))
            val root = session.value.activeParentThreadId ?: session.value.activeThreadId
            if (!root.isNullOrBlank()) refreshSubAgentsForThread(root)
        }.onFailure { err ->
            setError(err.message)
        }
    }
}


// --- Persistent Thread Attachments (`thread/attachment/*`), History Images (`thread/images/read`) & Guardian Review (`thread/guardianReview`) ---

internal fun CodexChatController.loadThreadAttachments() {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.attachmentList(tid) }
            .onSuccess { list -> updateUi { it.copy(threadAttachments = list) } }
    }
}

internal fun CodexChatController.addThreadAttachment(title: String, note: String) {
    val tid = session.value.activeThreadId ?: run {
        setError(tr("请先开启或选择一个线程", "Open or start a thread first"))
        return
    }
    val client = CodexAppServerHost.shared.client ?: return
    val cleanTitle = title.trim()
    val cleanNote = note.trim()
    if (cleanTitle.isEmpty()) return
    val key = "note_${System.currentTimeMillis()}"
    val payload = buildJsonObject {
        put("title", JsonPrimitive(cleanTitle))
        if (cleanNote.isNotEmpty()) put("content", JsonPrimitive(cleanNote))
    }
    controllerScope.launch {
        runCatching {
            client.threads.attachmentAdd(
                threadId = tid,
                attachmentType = "note",
                identityKey = key,
                payload = payload,
            )
        }.onSuccess {
            setStatus(tr("已添加线程附件：$cleanTitle", "Added thread attachment: $cleanTitle"))
            loadThreadAttachments()
        }.onFailure { err -> setError(err.message) }
    }
}

internal fun CodexChatController.removeThreadAttachment(att: ThreadAttachment) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.threads.attachmentRemove(
                threadId = tid,
                attachmentType = att.attachmentType,
                identityKey = att.identityKey,
            )
        }.onSuccess {
            setStatus(tr("已移除线程附件", "Removed thread attachment"))
            loadThreadAttachments()
        }.onFailure { err -> setError(err.message) }
    }
}

internal fun CodexChatController.inspectThreadImage(turnId: String, itemId: String, index: Int = 0) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.imagesRead(threadId = tid, turnId = turnId, itemId = itemId, index = index) }
            .onSuccess { obj ->
                val path = obj["path"]?.toString()?.trim('"').orEmpty()
                val base64Len = obj["dataBase64"]?.toString()?.length ?: obj["data"]?.toString()?.length ?: 0
                val kb = (base64Len * 3 / 4) / 1024
                val summary = if (path.isNotBlank()) {
                    tr("已读取图片：${path.substringAfterLast('/')}（$kb KB）", "Loaded image: ${path.substringAfterLast('/')} ($kb KB)")
                } else {
                    tr("已读取历史图片条目（$kb KB）", "Loaded thread image item ($kb KB)")
                }
                updateUi { it.copy(inspectedImageSummary = summary) }
                setStatus(summary)
            }
            .onFailure { err -> setError(err.message) }
    }
}

internal fun CodexChatController.renameActiveThread(newName: String) {
    val clean = newName.trim()
    val tid = session.value.activeThreadId ?: return
    if (clean.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.rename(tid, clean) }
            .onSuccess {
                CodexAppServerHost.shared.updateSession { it.copy(activeThreadName = clean) }
                refreshThreads()
                setStatus(tr("已重命名对话：$clean", "Renamed thread: $clean"))
            }
            .onFailure { err -> setError(err.message) }
    }
}

internal fun CodexChatController.forkActiveThread(context: Context) {
    val tid = session.value.activeThreadId ?: return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.threads.fork(threadId = tid) }
            .onSuccess { forked ->
                val newId = forked.thread.id
                if (newId.isNotBlank()) {
                    openThread(newId)
                    refreshThreads()
                    setStatus(tr("已创建分支对话", "Forked thread"))
                }
            }
            .onFailure { err -> setError(err.message) }
    }
}

internal fun CodexChatController.updateActiveThreadCwd(newCwd: String) {
    val clean = newCwd.trim()
    val tid = session.value.activeThreadId ?: return
    if (clean.isEmpty()) return
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching {
            client.workflow.updateThreadSettings(
                threadId = tid,
                settings = buildJsonObject { put("cwd", clean) },
            )
        }.onSuccess {
            CodexAppServerHost.shared.updateSession { it.copy(activeCwd = clean) }
            setStatus(tr("已切换工作目录：$clean", "Workspace switched: $clean"))
        }.onFailure { err -> setError(err.message) }
    }
}

internal fun CodexChatController.runGuardianReview(toolDescription: String = "") {
    val tid = session.value.activeThreadId ?: run {
        setError(tr("请先开启或选择一个线程", "Open or start a thread first"))
        return
    }
    val client = CodexAppServerHost.shared.client ?: return
    val argsJson = buildJsonObject {
        put("summary", JsonPrimitive(toolDescription.ifBlank { "Manual safety review of current thread actions" }))
    }.toString()
    val toolCall = buildJsonObject {
        put("type", JsonPrimitive("function_call"))
        put("name", JsonPrimitive("guardian_review"))
        put("arguments", JsonPrimitive(argsJson))
        put("call_id", JsonPrimitive("guardian_${System.currentTimeMillis()}"))
    }
    controllerScope.launch {
        setStatus(tr("正在发起 Guardian 安全审查…", "Running Guardian safety review…"))
        runCatching { client.threads.guardianReview(threadId = tid, toolCall = toolCall) }
            .onSuccess { res ->
                val verdict = res["verdict"]?.toString()?.trim('"')
                    ?: res["decision"]?.toString()?.trim('"')
                    ?: res["status"]?.toString()?.trim('"')
                    ?: res.toString().take(180)
                updateUi { it.copy(guardianReviewSummary = verdict) }
                setStatus(tr("Guardian 审查完成：$verdict", "Guardian review: $verdict"))
            }
            .onFailure { err -> setError(err.message) }
    }
}
