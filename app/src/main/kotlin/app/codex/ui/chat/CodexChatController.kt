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
import app.codex.protocol.CollaborationMode
import app.codex.protocol.CollaborationModeKind
import app.codex.protocol.CollaborationModeMask
import app.codex.protocol.CollaborationModeSettings
import app.codex.protocol.FuzzyFileSearchResult
import app.codex.protocol.ModelProviderCapabilities
import app.codex.protocol.NetworkAccess
import app.codex.protocol.PermissionProfileSummary
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.ReviewStartParams
import app.codex.protocol.SandboxPolicy
import app.codex.protocol.ServiceTier
import app.codex.protocol.SkillMetadata
import app.codex.protocol.ThreadListParams
import app.codex.protocol.ThreadAttachment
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * Domain-scoped controller orchestrating Codex conversations, composer controls,
 * Queue/Steer/Goal/Prediction workflows, slash/shell commands, and interactive approvals.
 */
class CodexChatController {

    data class ChatUiState(
        val threads: List<ThreadRecord> = emptyList(),
        val showArchived: Boolean = false,
        val searchQuery: String = "",
        val loadingThreads: Boolean = false,
        val loadingEarlierTurns: Boolean = false,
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
        val collaborationModes: List<CollaborationModeMask> = emptyList(),
        val selectedCollaborationMode: String? = null,
        val permissionProfiles: List<PermissionProfileSummary> = emptyList(),
        val selectedPermissionProfile: String? = null,
        val providerCapabilities: ModelProviderCapabilities? = null,
        val threadMemorySummary: String? = null,
        val threadMemoryEnabled: Boolean = true,
        val pendingDraftInjection: String? = null,
        val goalEditorRequestNonce: Int = 0,
        val sideChatRequestNonce: Int = 0,
        val pendingSideChatPrompt: String? = null,
        val subAgentsByRoot: Map<String, List<ThreadRecord>> = emptyMap(),
        val subAgentMetaById: Map<String, ThreadRecord> = emptyMap(),
        val loadingSubAgents: Boolean = false,
        val agentsSheetRequestNonce: Int = 0,
        val agentsSheetInitialTab: Int = 0,
        val composerSheetRequest: Pair<String, Int>? = null,
        val threadAttachments: List<ThreadAttachment> = emptyList(),
        val showAttachmentsSheet: Boolean = false,
        val guardianReviewSummary: String? = null,
        val inspectedImageSummary: String? = null,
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

    internal fun updateUi(transform: (ChatUiState) -> ChatUiState) {
        _ui.update(transform)
    }

    fun openAttachmentsSheet() {
        _ui.update { it.copy(showAttachmentsSheet = true) }
        loadThreadAttachments()
    }

    fun dismissAttachmentsSheet() {
        _ui.update { it.copy(showAttachmentsSheet = false) }
    }

    fun clearAlerts() {
        _ui.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    internal fun setError(msg: String?) {
        _ui.update { it.copy(errorMessage = msg) }
    }

    internal fun setStatus(msg: String?) {
        _ui.update { it.copy(statusMessage = msg) }
    }

    internal fun setQueuePaused(paused: Boolean) {
        _ui.update { it.copy(queuePausedByInterrupt = paused) }
    }

    fun consumeDraftInjection(): String? {
        val cur = _ui.value.pendingDraftInjection ?: return null
        _ui.update { it.copy(pendingDraftInjection = null) }
        return cur
    }

    fun requestComposerSheet(kind: String) {
        _ui.update { cur ->
            val nextNonce = (cur.composerSheetRequest?.second ?: 0) + 1
            cur.copy(composerSheetRequest = kind to nextNonce)
        }
    }

    fun requestGoalEditor() {
        _ui.update { it.copy(goalEditorRequestNonce = it.goalEditorRequestNonce + 1) }
    }

    fun requestSideChat(initialPrompt: String? = null) {
        _ui.update {
            it.copy(
                sideChatRequestNonce = it.sideChatRequestNonce + 1,
                pendingSideChatPrompt = initialPrompt?.takeIf { s -> s.isNotBlank() },
            )
        }
    }

    fun consumePendingSideChatPrompt(): String? {
        val cur = _ui.value.pendingSideChatPrompt ?: return null
        _ui.update { it.copy(pendingSideChatPrompt = null) }
        return cur
    }

    fun requestAgentsCenter(initialTab: Int = 0) {
        val activeRoot = session.value.activeParentThreadId ?: session.value.activeThreadId
        if (!activeRoot.isNullOrBlank()) {
            refreshSubAgentsForThread(activeRoot)
        }
        _ui.update {
            it.copy(
                agentsSheetInitialTab = initialTab,
                agentsSheetRequestNonce = it.agentsSheetRequestNonce + 1,
            )
        }
    }

    fun injectIntoDraft(text: String) {
        if (text.isBlank()) return
        _ui.update { cur ->
            val existing = cur.pendingDraftInjection
            val merged = if (existing.isNullOrBlank()) text else "$existing\n$text"
            cur.copy(pendingDraftInjection = merged)
        }
    }

    fun setEffort(effort: ReasoningEffort) {
        if (effort == ReasoningEffort.Persistent) {
            _ui.update { it.copy(persistentMode = true) }
        } else {
            _ui.update { it.copy(effort = effort, persistentMode = false) }
        }
        syncActiveTurnSettings()
    }

    fun togglePersistentMode() {
        _ui.update { it.copy(persistentMode = !it.persistentMode) }
        syncActiveTurnSettings()
    }

    fun togglePlanMode() {
        _ui.update { it.copy(planMode = !it.planMode) }
    }

    fun setPlanMode(enabled: Boolean) {
        _ui.update { it.copy(planMode = enabled) }
    }

    fun selectCollaborationMode(name: String?) {
        _ui.update {
            it.copy(
                selectedCollaborationMode = name,
                planMode = name.equals("plan", ignoreCase = true),
            )
        }
    }

    fun setServiceTier(tier: ServiceTier?) {
        _ui.update { it.copy(serviceTier = tier) }
        syncActiveTurnSettings()
    }

    fun cycleServiceTier() {
        _ui.update { cur ->
            val next = when (cur.serviceTier) {
                null -> ServiceTier.Fast
                ServiceTier.Fast -> ServiceTier.Flex
                ServiceTier.Flex -> null
            }
            cur.copy(serviceTier = next)
        }
        syncActiveTurnSettings()
    }

    fun setApprovalMode(policy: AskForApproval, reviewer: ApprovalsReviewer) {
        _ui.update { it.copy(approvalPolicy = policy, approvalsReviewer = reviewer) }
        syncActiveTurnSettings()
    }

    fun cycleApprovalMode() {
        _ui.update { cur ->
            val (nextPolicy, nextReviewer) = when {
                cur.approvalPolicy == AskForApproval.OnRequest && cur.approvalsReviewer == ApprovalsReviewer.User ->
                    AskForApproval.OnRequest to ApprovalsReviewer.AutoReview
                cur.approvalPolicy == AskForApproval.OnRequest && cur.approvalsReviewer == ApprovalsReviewer.AutoReview ->
                    AskForApproval.Never to ApprovalsReviewer.User
                else ->
                    AskForApproval.OnRequest to ApprovalsReviewer.User
            }
            cur.copy(approvalPolicy = nextPolicy, approvalsReviewer = nextReviewer)
        }
        syncActiveTurnSettings()
    }

    fun addMentionedFile(name: String, path: String) {
        _ui.update { cur ->
            if (cur.mentionedFiles.any { it.second == path }) cur
            else cur.copy(mentionedFiles = cur.mentionedFiles + (name to path))
        }
    }

    fun removeMentionedFile(path: String) {
        _ui.update { cur -> cur.copy(mentionedFiles = cur.mentionedFiles.filterNot { it.second == path }) }
    }

    fun toggleSkillAttachment(skill: SkillMetadata) {
        _ui.update { cur ->
            val exists = cur.selectedSkills.any { it.path == skill.path }
            val next = if (exists) cur.selectedSkills.filterNot { it.path == skill.path } else cur.selectedSkills + skill
            cur.copy(selectedSkills = next)
        }
    }

    fun addAttachedImage(path: String) {
        if (path.isBlank()) return
        val file = File(path)
        val note = if (file.isFile && CodexFaultTolerance.exceedsInlineFrameBudget(file.length())) {
            tr("附件超过 12 MiB，将按本地路径引用安全发送", "Attachment > 12 MiB; referencing safely by local path")
        } else null
        _ui.update { cur ->
            if (path in cur.attachedImagePaths) cur
            else cur.copy(
                attachedImagePaths = cur.attachedImagePaths + path,
                statusMessage = note ?: cur.statusMessage,
            )
        }
    }

    fun removeAttachedImage(path: String) {
        _ui.update { cur -> cur.copy(attachedImagePaths = cur.attachedImagePaths - path) }
    }

    fun dismissPrediction() {
        CodexAppServerHost.shared.updateSession { it.copy(prediction = null) }
    }

    fun refreshThreads(
        archived: Boolean = _ui.value.showArchived,
        searchQuery: String = _ui.value.searchQuery,
    ) {
        _ui.update { it.copy(showArchived = archived, searchQuery = searchQuery, loadingThreads = true) }
        val client = CodexAppServerHost.shared.client ?: run {
            _ui.update { it.copy(loadingThreads = false) }
            return
        }
        controllerScope.launch {
            runCatching {
                client.threads.list(
                    ThreadListParams(
                        limit = 60,
                        archived = archived,
                        searchTerm = searchQuery.trim().takeIf { it.isNotEmpty() },
                        modelProviders = emptyList(),
                    ),
                )
            }.onSuccess { resp ->
                _ui.update { it.copy(threads = resp.data, loadingThreads = false) }
            }.onFailure { err ->
                _ui.update { it.copy(loadingThreads = false, errorMessage = err.message) }
            }
        }
    }

    private fun isRemoteHost(): Boolean =
        (CodexAppServerHost.shared.status.value as? CodexAppServerHost.HostStatus.Connected)?.isRemote == true

    private fun effectiveEffortForProvider(cfg: ChatUiState, @Suppress("UNUSED_PARAMETER") providerId: String?): ReasoningEffort =
        cfg.effectiveEffort

    private suspend fun ensureChannelBGatewayForProvider(
        context: Context?,
        client: app.codex.protocol.CodexClient,
        providerId: String?,
    ) {
        if (isRemoteHost()) return
        val cleanProvider = providerId?.trim().orEmpty()
        if (!cleanProvider.startsWith(app.codex.models.ChannelBRepository.MANAGED_PREFIX, ignoreCase = true)) return
        val appCtx = (context ?: CodexAppServerHost.shared.appContext)?.applicationContext ?: return
        val edits = app.codex.models.ChannelBRepository.ensureProviderGatewayReady(appCtx, cleanProvider).getOrNull()
        if (!edits.isNullOrEmpty()) {
            runCatching {
                client.config.batchWrite(edits = edits, reloadUserConfig = true)
            }
        }
    }

    fun startNewThread(
        context: Context,
        cwdOverride: String? = null,
        projectIdOverride: String? = null,
    ) {
        val cwd = cwdOverride ?: defaultGuestWorkspace(context)
        controllerScope.launch {
            val client = CodexAppServerHost.shared.ensureConnected(activeThreadId = null, context = context).getOrElse { err ->
                _ui.update { it.copy(errorMessage = err.message) }
                return@launch
            }
            val cfg = _ui.value
            val cur = session.value
            val remote = isRemoteHost()
            ensureChannelBGatewayForProvider(context, client, cur.activeModelProvider)
            runCatching {
                client.threads.start(
                    ThreadStartParams(
                        model = cur.activeModel,
                        modelProvider = cur.activeModelProvider,
                        cwd = cwd,
                        projectId = projectIdOverride,
                        approvalPolicy = cfg.approvalPolicy,
                        approvalsReviewer = cfg.approvalsReviewer,
                        sandbox = if (remote) null else "danger-full-access",
                        serviceTier = cfg.serviceTier,
                    ),
                )
            }.onSuccess { resp ->
                CodexMemoryTrimmer.onThreadReplaced()
                _ui.update { it.copy(queuePausedByInterrupt = false, threadMemorySummary = null) }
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
                _ui.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    fun openThread(threadId: String) {
        controllerScope.launch {
            val client = CodexAppServerHost.shared.ensureConnected(activeThreadId = null).getOrElse { err ->
                _ui.update { it.copy(errorMessage = err.message) }
                return@launch
            }
            val knownProvider = _ui.value.threads.firstOrNull { it.id == threadId }?.modelProvider
            ensureChannelBGatewayForProvider(null, client, knownProvider)
            runCatching {
                client.threads.resume(ThreadResumeParams(threadId = threadId))
            }.onSuccess { resp ->
                if (!resp.modelProvider.equals(knownProvider, ignoreCase = true)) {
                    ensureChannelBGatewayForProvider(null, client, resp.modelProvider)
                }
                CodexMemoryTrimmer.onThreadReplaced()
                val queued = runCatching { client.workflow.queueList(threadId).data }.getOrDefault(emptyList())
                val goal = runCatching { client.workflow.goalGet(threadId) }.getOrNull()
                _ui.update { it.copy(queuePausedByInterrupt = false, threadMemorySummary = null) }
                CodexAppServerHost.shared.updateSession { state ->
                    CodexStateReducer.onThreadHydrated(
                        state = state,
                        thread = resp.thread,
                        model = resp.model,
                        modelProvider = resp.modelProvider,
                        cwd = resp.cwd,
                        turnsBackwardsCursor = resp.turnsBackwardsCursor,
                    ).copy(queuedTurns = queued, goal = goal)
                }
                CodexSidebarController.shared.markThreadRead(threadId)
                val rootForSubAgents = resp.thread.parentThreadId?.takeIf { it.isNotBlank() } ?: resp.thread.id
                refreshSubAgentsForThread(rootForSubAgents)
            }.onFailure { err ->
                _ui.update { it.copy(errorMessage = err.message) }
            }
        }
    }

    /**
     * Sends, steers, queues, or runs a slash / `!shell` command.
     * Invokes [onAccepted] and clears attachments ONLY once the request is accepted so
     * connection or RPC failures never lose the user's draft!
     */
    fun sendOrQueuePrompt(
        context: Context,
        promptText: String,
        forceSteer: Boolean = false,
        onAccepted: () -> Unit = {},
    ) {
        val clean = promptText.trim()
        val cfg = _ui.value
        if (clean.isEmpty() && cfg.attachedImagePaths.isEmpty() && cfg.mentionedFiles.isEmpty() && cfg.selectedSkills.isEmpty()) return

        if (clean.startsWith("!") && clean.length > 1 && cfg.attachedImagePaths.isEmpty()) {
            runShellShortcut(context, clean.removePrefix("!").trim(), onAccepted)
            return
        }

        if (clean.startsWith("/") && cfg.attachedImagePaths.isEmpty()) {
            if (handleSlashCommand(context, clean)) {
                onAccepted()
                return
            }
        }

        val inputs = buildList<UserInput> {
            if (clean.isNotEmpty()) add(UserInput.Text(clean))
            cfg.attachedImagePaths.forEach { img -> add(UserInput.LocalImage(path = img)) }
            cfg.selectedSkills.forEach { sk -> add(UserInput.Skill(name = sk.name, path = sk.path)) }
            cfg.mentionedFiles.forEach { (n, p) -> add(UserInput.Mention(name = n, path = p)) }
        }
        _ui.update { it.copy(errorMessage = null) }

        controllerScope.launch {
            val client = CodexAppServerHost.shared.ensureConnected(context = context).getOrElse { err ->
                _ui.update { it.copy(errorMessage = err.message) }
                return@launch
            }
            val remote = isRemoteHost()
            val currentSession = session.value
            ensureChannelBGatewayForProvider(context, client, currentSession.activeModelProvider)
            val threadId = currentSession.activeThreadId ?: run {
                val started = runCatching {
                    client.threads.start(
                        ThreadStartParams(
                            model = currentSession.activeModel,
                            modelProvider = currentSession.activeModelProvider,
                            cwd = defaultGuestWorkspace(context),
                            approvalPolicy = cfg.approvalPolicy,
                            approvalsReviewer = cfg.approvalsReviewer,
                            sandbox = if (remote) null else "danger-full-access",
                            serviceTier = cfg.serviceTier,
                        ),
                    )
                }.getOrElse { err ->
                    _ui.update { it.copy(errorMessage = err.message) }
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

            val clearComposerAttachments = {
                _ui.update {
                    it.copy(
                        attachedImagePaths = emptyList(),
                        mentionedFiles = emptyList(),
                        selectedSkills = emptyList(),
                        queuePausedByInterrupt = false,
                    )
                }
                dismissPrediction()
                onAccepted()
            }

            if (currentSession.turnInFlight && !currentSession.activeTurnId.isNullOrBlank()) {
                val accepted = if (forceSteer) {
                    val steerAttempt = runCatching {
                        client.turns.steer(
                            TurnSteerParams(
                                threadId = threadId,
                                expectedTurnId = currentSession.activeTurnId!!,
                                input = inputs,
                            ),
                        )
                    }
                    if (steerAttempt.isSuccess) true
                    else runCatching {
                        client.workflow.queueAdd(threadId, inputs)
                        refreshQueue(threadId)
                    }.isSuccess
                } else {
                    val queueAttempt = runCatching { client.workflow.queueAdd(threadId, inputs) }
                    if (queueAttempt.isSuccess) {
                        refreshQueue(threadId)
                        true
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
                            _ui.update { it.copy(errorMessage = err.message) }
                        }.isSuccess
                    }
                }
                if (accepted) clearComposerAttachments()
            } else {
                val activeModel = session.value.activeModel
                val activeProvider = session.value.activeModelProvider
                val turnEffort = effectiveEffortForProvider(cfg, activeProvider)
                val selectedMask = cfg.selectedCollaborationMode?.let { sel ->
                    cfg.collaborationModes.firstOrNull { it.name.equals(sel, ignoreCase = true) || it.mode.equals(sel, ignoreCase = true) }
                }
                val collabMode = when {
                    cfg.planMode && !activeModel.isNullOrBlank() -> CollaborationMode(
                        mode = CollaborationModeKind.Plan,
                        settings = CollaborationModeSettings(
                            model = selectedMask?.model?.takeIf { it.isNotBlank() } ?: activeModel,
                            reasoningEffort = selectedMask?.reasoningEffort ?: turnEffort,
                        ),
                    )
                    selectedMask != null && !activeModel.isNullOrBlank() -> CollaborationMode(
                        mode = if (selectedMask.mode.equals("plan", ignoreCase = true)) CollaborationModeKind.Plan else CollaborationModeKind.Default,
                        settings = CollaborationModeSettings(
                            model = selectedMask.model?.takeIf { it.isNotBlank() } ?: activeModel,
                            reasoningEffort = selectedMask.reasoningEffort ?: turnEffort,
                        ),
                    )
                    else -> null
                }
                val (resolvedSandbox, resolvedPermissions) = resolveTurnSandboxAndPermissions(
                    isRemote = remote,
                    selectedPermissionProfile = cfg.selectedPermissionProfile,
                )
                runCatching {
                    client.turns.start(
                        TurnStartParams(
                            threadId = threadId,
                            input = inputs,
                            cwd = session.value.activeCwd ?: defaultGuestWorkspace(context),
                            approvalPolicy = cfg.approvalPolicy,
                            approvalsReviewer = cfg.approvalsReviewer,
                            sandboxPolicy = resolvedSandbox,
                            permissions = resolvedPermissions,
                            model = activeModel,
                            effort = turnEffort,
                            serviceTier = cfg.serviceTier,
                            collaborationMode = collabMode,
                        ),
                    )
                }.onSuccess {
                    clearComposerAttachments()
                }.onFailure { err ->
                    _ui.update { it.copy(errorMessage = err.message) }
                }
            }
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
                        _ui.update { it.copy(queuePausedByInterrupt = true) }
                    }
                }
                .onFailure { err -> _ui.update { it.copy(errorMessage = err.message) } }
        }
    }

    internal fun defaultGuestWorkspace(context: Context): String {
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
