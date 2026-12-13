package app.codex.ui.chat

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.protocol.CodexStateReducer
import app.codex.protocol.CommandExecutionApprovalDecision
import app.codex.protocol.FileChangeApprovalDecision
import app.codex.protocol.McpElicitationAction
import app.codex.protocol.PermissionGrantScope
import app.codex.protocol.QueuedSubmission
import app.codex.protocol.RequestId
import app.codex.protocol.ThreadGoalStatus
import app.codex.protocol.TurnSteerParams
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Modular workflow extensions for [CodexChatController]:
 * - Queue / Steer (`thread/queue/...`, `turn/steer`)
 * - Long-Running Goals (`thread/goal/...`)
 * - Interactive ServerRequest Approval / UserInput / Elicitation / Decline & Steer responders
 */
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

fun CodexChatController.respondMcpElicitation(id: RequestId, action: McpElicitationAction, content: JsonElement? = null) {
    val client = CodexAppServerHost.shared.client ?: return
    controllerScope.launch {
        runCatching { client.respondMcpElicitation(id, action, content) }
            .onSuccess { CodexAppServerHost.shared.updateSession { CodexStateReducer.onServerRequestAnswered(it, id) } }
            .onFailure { setError(it.message) }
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
