package app.codex.ui.chat

import android.content.Context
import app.codex.core.i18n.tr
import app.codex.core.render.CodexMemoryTrimmer
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.protocol.ApprovalsReviewer
import app.codex.protocol.AskForApproval
import app.codex.protocol.CodexFaultTolerance
import app.codex.protocol.CodexSessionState
import app.codex.protocol.CodexStateReducer
import app.codex.protocol.CommandExecutionApprovalDecision
import app.codex.protocol.FileChangeApprovalDecision
import app.codex.protocol.FuzzyFileSearchResult
import app.codex.protocol.McpElicitationAction
import app.codex.protocol.NetworkAccess
import app.codex.protocol.PermissionGrantScope
import app.codex.protocol.QueuedSubmission
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.RequestId
import app.codex.protocol.ReviewStartParams
import app.codex.protocol.SandboxPolicy
import app.codex.protocol.ServiceTier
import app.codex.protocol.SkillMetadata
import app.codex.protocol.ThreadGoalStatus
import app.codex.protocol.ThreadListParams
import app.codex.protocol.ThreadRecord
import app.codex.protocol.ThreadResumeParams
import app.codex.protocol.ThreadStartParams
import app.codex.protocol.TurnStartParams
import app.codex.protocol.TurnSteerParams
import app.codex.protocol.UserInput
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Domain-scoped controller orchestrating Codex conversations, composer controls,
 * Queue/Steer/Goal/Prediction workflows, slash commands, and interactive approvals.
 */
class CodexChatController {

    data class ChatUiState(
        val threads: List<ThreadRecord> = emptyList(),
        val showArchived: Boolean = false,
        val searchQuery: String = "",
        val loadingThreads: Boolean = false,
        val effort: ReasoningEffort = ReasoningEffort.Medium,
        val persistentMode: Boolean = false,
        val planMode: Boolean = false,
        val serviceTier: ServiceTier? = null,
        val approvalPolicy: AskForApproval = AskForApproval.OnRequest,
        val approvalsReviewer: ApprovalsReviewer = ApprovalsReviewer.User,
        val queuePausedByInterrupt: Boolean = false,
        val attachedImagePaths: List<String> = emptyList(),
        val mentionedFiles: List<Pair<String, String>> = emptyList(),
        val selectedSkills: List<SkillMetadata> = emptyList(),
        val fileSuggestions: List<FuzzyFileSearchResult> = emptyList(),
        val availableSkills: List<SkillMetadata> = emptyList(),
        val pendingDraftInjection: String? = null,
        val statusMessage: String? = null,
        val errorMessage: String? = null,
    ) {
        val effectiveEffort: ReasoningEffort
            get() = if (persistentMode) ReasoningEffort.Persistent else effort
    }

    internal val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _ui = MutableStateFlow(ChatUiState())
    val ui: StateFlow<ChatUiState> = _ui.asStateFlow()

    val session: StateFlow<CodexSessionState> get() = CodexAppServerHost.shared.session

    fun clearAlerts() {
        _ui.value = _ui.value.copy(statusMessage = null, errorMessage = null)
    }

    internal fun setError(msg: String?) {
        _ui.value = _ui.value.copy(errorMessage = msg)
    }

    internal fun setStatus(msg: String?) {
        _ui.value = _ui.value.copy(statusMessage = msg)
    }

    internal fun setQueuePaused(paused: Boolean) {
        _ui.value = _ui.value.copy(queuePausedByInterrupt = paused)
    }

    fun consumeDraftInjection(): String? {
        val cur = _ui.value.pendingDraftInjection ?: return null
        _ui.value = _ui.value.copy(pendingDraftInjection = null)
        return cur
    }

    fun injectIntoDraft(text: String) {
        if (text.isBlank()) return
        val existing = _ui.value.pendingDraftInjection
        val merged = if (existing.isNullOrBlank()) text else "$existing\n$text"
        _ui.value = _ui.value.copy(pendingDraftInjection = merged)
    }

    fun setEffort(effort: ReasoningEffort) {
        if (effort == ReasoningEffort.Persistent) {
            _ui.value = _ui.value.copy(persistentMode = true)
        } else {
            _ui.value = _ui.value.copy(effort = effort, persistentMode = false)
        }
    }

    fun togglePersistentMode() {
        _ui.value = _ui.value.copy(persistentMode = !_ui.value.persistentMode)
    }

    fun togglePlanMode() {
        _ui.value = _ui.value.copy(planMode = !_ui.value.planMode)
    }

    fun setServiceTier(tier: ServiceTier?) {
        _ui.value = _ui.value.copy(serviceTier = tier)
    }

    fun cycleServiceTier() {
        val next = when (_ui.value.serviceTier) {
            null -> ServiceTier.Fast
            ServiceTier.Fast -> ServiceTier.Flex
            ServiceTier.Flex -> null
        }
        _ui.value = _ui.value.copy(serviceTier = next)
    }

    fun cycleApprovalMode() {
        val cur = _ui.value
        val (nextPolicy, nextReviewer) = when {
            cur.approvalPolicy == AskForApproval.OnRequest && cur.approvalsReviewer == ApprovalsReviewer.User ->
                AskForApproval.OnRequest to ApprovalsReviewer.AutoReview
            cur.approvalPolicy == AskForApproval.OnRequest && cur.approvalsReviewer == ApprovalsReviewer.AutoReview ->
                AskForApproval.Never to ApprovalsReviewer.User
            else ->
                AskForApproval.OnRequest to ApprovalsReviewer.User
        }
        _ui.value = cur.copy(approvalPolicy = nextPolicy, approvalsReviewer = nextReviewer)
    }

    fun addMentionedFile(name: String, path: String) {
        if (_ui.value.mentionedFiles.any { it.second == path }) return
        _ui.value = _ui.value.copy(mentionedFiles = _ui.value.mentionedFiles + (name to path))
    }

    fun removeMentionedFile(path: String) {
        _ui.value = _ui.value.copy(mentionedFiles = _ui.value.mentionedFiles.filterNot { it.second == path })
    }

    fun toggleSkillAttachment(skill: SkillMetadata) {
        val exists = _ui.value.selectedSkills.any { it.path == skill.path }
        val next = if (exists) _ui.value.selectedSkills.filterNot { it.path == skill.path }
        else _ui.value.selectedSkills + skill
        _ui.value = _ui.value.copy(selectedSkills = next)
    }

    fun addAttachedImage(path: String) {
        if (path.isBlank() || path in _ui.value.attachedImagePaths) return
        val file = File(path)
        if (file.isFile && CodexFaultTolerance.exceedsInlineFrameBudget(file.length())) {
            _ui.value = _ui.value.copy(
                statusMessage = tr("附件超过 12 MiB，将按本地路径引用安全发送", "Attachment > 12 MiB; referencing safely by local path"),
            )
        }
        _ui.value = _ui.value.copy(attachedImagePaths = _ui.value.attachedImagePaths + path)
    }

    fun removeAttachedImage(path: String) {
        _ui.value = _ui.value.copy(attachedImagePaths = _ui.value.attachedImagePaths - path)
    }

    fun dismissPrediction() {
        CodexAppServerHost.shared.updateSession { it.copy(prediction = null) }
    }

    fun refreshThreads(
        archived: Boolean = _ui.value.showArchived,
        searchQuery: String = _ui.value.searchQuery,
    ) {
        _ui.value = _ui.value.copy(showArchived = archived, searchQuery = searchQuery, loadingThreads = true)
        val client = CodexAppServerHost.shared.client ?: run {
            _ui.value = _ui.value.copy(loadingThreads = false)
            return
        }
        controllerScope.launch {
            runCatching {
                client.threads.list(
                    ThreadListParams(
                        limit = 50,
                        archived = archived,
                        searchTerm = searchQuery.trim().takeIf { it.isNotEmpty() },
                    ),
                )
            }.onSuccess { resp ->
                _ui.value = _ui.value.copy(threads = resp.data, loadingThreads = false)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(loadingThreads = false, errorMessage = err.message)
            }
        }
    }

    fun startNewThread(context: Context, cwdOverride: String? = null) {
        val cwd = cwdOverride ?: defaultGuestWorkspace(context)
        controllerScope.launch {
            val client = CodexAppServerHost.shared.ensureConnected(activeThreadId = null).getOrElse { err ->
                _ui.value = _ui.value.copy(errorMessage = err.message)
                return@launch
            }
            val cfg = _ui.value
            runCatching {
                client.threads.start(
                    ThreadStartParams(
                        cwd = cwd,
                        approvalPolicy = cfg.approvalPolicy,
                        approvalsReviewer = cfg.approvalsReviewer,
                        serviceTier = cfg.serviceTier,
                    ),
                )
            }.onSuccess { resp ->
                CodexMemoryTrimmer.onThreadReplaced()
                _ui.value = _ui.value.copy(queuePausedByInterrupt = false)
                CodexAppServerHost.shared.updateSession { state ->
                    CodexStateReducer.onThreadHydrated(
                        state = state,
                        thread = resp.thread,
                        model = resp.model,
                        modelProvider = resp.modelProvider,
                        cwd = resp.cwd,
                    ).copy(queuedTurns = emptyList(), goal = null)
                }
                refreshThreads()
            }.onFailure { err ->
                _ui.value = _ui.value.copy(errorMessage = err.message)
            }
        }
    }

    fun openThread(threadId: String) {
        controllerScope.launch {
            val client = CodexAppServerHost.shared.ensureConnected(activeThreadId = null).getOrElse { err ->
                _ui.value = _ui.value.copy(errorMessage = err.message)
                return@launch
            }
            runCatching {
                client.threads.resume(ThreadResumeParams(threadId = threadId))
            }.onSuccess { resp ->
                CodexMemoryTrimmer.onThreadReplaced()
                val queued = runCatching { client.workflow.queueList(threadId).data }.getOrDefault(emptyList())
                val goal = runCatching { client.workflow.goalGet(threadId) }.getOrNull()
                _ui.value = _ui.value.copy(queuePausedByInterrupt = false)
                CodexAppServerHost.shared.updateSession { state ->
                    CodexStateReducer.onThreadHydrated(
                        state = state,
                        thread = resp.thread,
                        model = resp.model,
                        modelProvider = resp.modelProvider,
                        cwd = resp.cwd,
                    ).copy(queuedTurns = queued, goal = goal)
                }
                CodexSidebarController.shared.markThreadRead(threadId)
            }.onFailure { err ->
                _ui.value = _ui.value.copy(errorMessage = err.message)
            }
        }
    }

    fun sendOrQueuePrompt(context: Context, promptText: String, forceSteer: Boolean = false) {
        val clean = promptText.trim()
        val cfg = _ui.value
        if (clean.isEmpty() && cfg.attachedImagePaths.isEmpty()) return

        // Handle built-in Codex slash commands immediately.
        if (clean.startsWith("/") && cfg.attachedImagePaths.isEmpty()) {
            if (handleSlashCommand(context, clean)) return
        }

        val finalPrompt = if (cfg.planMode && !clean.startsWith("/plan")) {
            "[Plan Mode] $clean"
        } else {
            clean
        }

        val inputs = buildList<UserInput> {
            if (finalPrompt.isNotEmpty()) add(UserInput.Text(finalPrompt))
            cfg.attachedImagePaths.forEach { img -> add(UserInput.LocalImage(path = img)) }
            cfg.selectedSkills.forEach { sk -> add(UserInput.Skill(name = sk.name, path = sk.path)) }
            cfg.mentionedFiles.forEach { (n, p) -> add(UserInput.Mention(name = n, path = p)) }
        }
        _ui.value = cfg.copy(
            attachedImagePaths = emptyList(),
            mentionedFiles = emptyList(),
            selectedSkills = emptyList(),
            queuePausedByInterrupt = false,
            errorMessage = null,
        )
        dismissPrediction()

        controllerScope.launch {
            val client = CodexAppServerHost.shared.ensureConnected().getOrElse { err ->
                _ui.value = _ui.value.copy(errorMessage = err.message)
                return@launch
            }
            val currentSession = session.value
            val threadId = currentSession.activeThreadId ?: run {
                val started = runCatching {
                    client.threads.start(
                        ThreadStartParams(
                            cwd = defaultGuestWorkspace(context),
                            approvalPolicy = cfg.approvalPolicy,
                            approvalsReviewer = cfg.approvalsReviewer,
                            serviceTier = cfg.serviceTier,
                        ),
                    )
                }.getOrElse { err ->
                    _ui.value = _ui.value.copy(errorMessage = err.message)
                    return@launch
                }
                CodexAppServerHost.shared.updateSession { s ->
                    CodexStateReducer.onThreadHydrated(
                        state = s,
                        thread = started.thread,
                        model = started.model,
                        modelProvider = started.modelProvider,
                        cwd = started.cwd,
                    )
                }
                refreshThreads()
                started.thread.id
            }

            if (currentSession.turnInFlight && !currentSession.activeTurnId.isNullOrBlank()) {
                if (forceSteer) {
                    val steerAttempt = runCatching {
                        client.turns.steer(
                            TurnSteerParams(
                                threadId = threadId,
                                expectedTurnId = currentSession.activeTurnId!!,
                                input = inputs,
                            ),
                        )
                    }
                    // Fault tolerance: if Steer fails/stalls mid-turn, safely fall back to Queue!
                    if (steerAttempt.isFailure) {
                        runCatching { client.workflow.queueAdd(threadId, inputs) }
                        refreshQueue(threadId)
                    }
                } else {
                    val queueAttempt = runCatching { client.workflow.queueAdd(threadId, inputs) }
                    if (queueAttempt.isSuccess) {
                        refreshQueue(threadId)
                    } else {
                        runCatching {
                            client.turns.steer(
                                TurnSteerParams(
                                    threadId = threadId,
                                    expectedTurnId = currentSession.activeTurnId!!,
                                    input = inputs,
                                ),
                            )
                        }.onFailure { err ->
                            _ui.value = _ui.value.copy(errorMessage = err.message)
                        }
                    }
                }
            } else {
                runCatching {
                    client.turns.start(
                        TurnStartParams(
                            threadId = threadId,
                            input = inputs,
                            cwd = session.value.activeCwd ?: defaultGuestWorkspace(context),
                            approvalPolicy = cfg.approvalPolicy,
                            approvalsReviewer = cfg.approvalsReviewer,
                            sandboxPolicy = SandboxPolicy.ExternalSandbox(NetworkAccess.Enabled),
                            effort = cfg.effectiveEffort,
                            serviceTier = cfg.serviceTier,
                        ),
                    )
                }.onFailure { err ->
                    _ui.value = _ui.value.copy(errorMessage = err.message)
                }
            }
        }
    }

    private fun handleSlashCommand(context: Context, raw: String): Boolean {
        val parts = raw.split(" ", limit = 2)
        val cmd = parts[0].lowercase()
        val arg = parts.getOrNull(1)?.trim().orEmpty()
        return when (cmd) {
            "/new" -> {
                startNewThread(context)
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
                _ui.value = _ui.value.copy(
                    statusMessage = if (_ui.value.planMode) tr("已开启 Plan 模式", "Plan mode enabled")
                    else tr("已关闭 Plan 模式", "Plan mode disabled"),
                )
                true
            }
            "/persistent" -> {
                togglePersistentMode()
                _ui.value = _ui.value.copy(
                    statusMessage = if (_ui.value.persistentMode) tr("已启用 Persistent (∞) 持久模式", "Persistent (∞) mode enabled")
                    else tr("已关闭 Persistent 模式", "Persistent mode disabled"),
                )
                true
            }
            "/goal" -> {
                if (arg.isNotBlank()) setGoal(arg) else clearGoal()
                true
            }
            else -> false
        }
    }

    fun interruptActiveTurn() {
        val s = session.value
        val tid = s.activeThreadId ?: return
        val turnId = s.activeTurnId ?: return
        val client = CodexAppServerHost.shared.client ?: return
        controllerScope.launch {
            runCatching { client.turns.interrupt(tid, turnId) }
                .onSuccess {
                    if (s.queuedTurns.isNotEmpty()) {
                        _ui.value = _ui.value.copy(queuePausedByInterrupt = true)
                    }
                }
                .onFailure { _ui.value = _ui.value.copy(errorMessage = it.message) }
        }
    }

    fun startUncommittedCodeReview() {
        val tid = session.value.activeThreadId ?: return
        val client = CodexAppServerHost.shared.client ?: return
        controllerScope.launch {
            runCatching {
                client.turns.reviewStart(
                    ReviewStartParams(
                        threadId = tid,
                        target = buildJsonObject { put("type", "uncommittedChanges") },
                        delivery = "inline",
                    ),
                )
            }.onSuccess {
                _ui.value = _ui.value.copy(statusMessage = tr("已启动本地变更代码审查", "Started code review on uncommitted changes"))
            }.onFailure {
                _ui.value = _ui.value.copy(errorMessage = it.message)
            }
        }
    }

    fun compactActiveThread() {
        val tid = session.value.activeThreadId ?: return
        val client = CodexAppServerHost.shared.client ?: return
        controllerScope.launch {
            runCatching { client.threads.compactStart(tid) }
                .onSuccess { _ui.value = _ui.value.copy(statusMessage = tr("正在压缩会话上下文…", "Compacting thread context…")) }
                .onFailure { _ui.value = _ui.value.copy(errorMessage = it.message) }
        }
    }

    fun renameThread(threadId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val client = CodexAppServerHost.shared.client ?: return
        controllerScope.launch {
            runCatching { client.threads.rename(threadId, clean) }
                .onSuccess { refreshThreads() }
                .onFailure { _ui.value = _ui.value.copy(errorMessage = it.message) }
        }
    }

    fun forkThread(threadId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        controllerScope.launch {
            runCatching { client.threads.fork(threadId) }
                .onSuccess { resp ->
                    CodexMemoryTrimmer.onThreadReplaced()
                    CodexAppServerHost.shared.updateSession { s ->
                        CodexStateReducer.onThreadHydrated(s, resp.thread, resp.model, resp.modelProvider, resp.cwd)
                    }
                    refreshThreads()
                }
                .onFailure { _ui.value = _ui.value.copy(errorMessage = it.message) }
        }
    }

    fun archiveThread(threadId: String, archive: Boolean) {
        val client = CodexAppServerHost.shared.client ?: return
        controllerScope.launch {
            runCatching {
                if (archive) client.threads.archive(threadId) else client.threads.unarchive(threadId)
            }.onSuccess { refreshThreads() }
                .onFailure { _ui.value = _ui.value.copy(errorMessage = it.message) }
        }
    }

    fun deleteThread(threadId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        controllerScope.launch {
            runCatching { client.threads.delete(threadId) }
                .onSuccess {
                    if (session.value.activeThreadId == threadId) {
                        CodexMemoryTrimmer.onThreadReplaced()
                        CodexAppServerHost.shared.updateSession { it.copy(activeThreadId = null, items = emptyList()) }
                    }
                    refreshThreads()
                }
                .onFailure { _ui.value = _ui.value.copy(errorMessage = it.message) }
        }
    }

    fun searchFilesForMention(context: Context, query: String) {
        val client = CodexAppServerHost.shared.client ?: return
        val root = session.value.activeCwd ?: defaultGuestWorkspace(context)
        controllerScope.launch {
            runCatching { client.workspace.fuzzyFileSearch(query, listOf(root)) }
                .onSuccess { results -> _ui.value = _ui.value.copy(fileSuggestions = results.take(18)) }
        }
    }

    fun loadSkillsForComposer(context: Context) {
        val client = CodexAppServerHost.shared.client ?: return
        val root = session.value.activeCwd ?: defaultGuestWorkspace(context)
        controllerScope.launch {
            runCatching { client.ecosystem.skillsList(listOf(root)) }
                .onSuccess { skills -> _ui.value = _ui.value.copy(availableSkills = skills.filter { it.enabled }) }
        }
    }

    private fun defaultGuestWorkspace(context: Context): String {
        val app = context.applicationContext
        val paths = RuntimePaths(
            filesDir = app.filesDir,
            nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
            systemOverride = RuntimePreferences.get(app).selectedSystem,
        )
        return "${paths.layout().guestProjectsRoot}/default"
    }

    companion object {
        val shared: CodexChatController = CodexChatController()
    }
}
