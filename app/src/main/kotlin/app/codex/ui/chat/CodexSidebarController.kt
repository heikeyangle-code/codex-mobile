package app.codex.ui.chat

import app.codex.protocol.CodexMethods
import app.codex.protocol.CodexWireCodec
import app.codex.protocol.ProjectRecord
import app.codex.protocol.ProjectRoot
import app.codex.protocol.RequestId
import app.codex.protocol.ThreadReadStateOperation
import app.codex.protocol.ThreadRecord
import app.codex.protocol.ThreadSearchHit
import app.codex.protocol.ThreadSectionRecord
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Domain-scoped controller for Deck 0 Glass Navigation Drawer & Command Palette:
 * - True cross-thread Activity Inbox (Needs Input > Blocked > Ready/Unread > Running)
 * - Multi-folder Projects (`project/list|create|update|delete`) + Collapse All
 * - Thread Sections (`threadSection/list|create|update|delete`, `thread/section/move`) & Pinning
 * - Live streaming global search (`thread/search/stream` + `thread/search/partial` + cancel)
 * - Optimistic-lock unread dots (`thread/readState/update` with `expectedRevision`)
 */
class CodexSidebarController {

    enum class ActivityPriority { NeedsInput, Blocked, Ready, Running }

    data class ActivityItem(
        val thread: ThreadRecord,
        val priority: ActivityPriority,
    )

    data class SidebarUiState(
        val projects: List<ProjectRecord> = emptyList(),
        val sections: List<ThreadSectionRecord> = emptyList(),
        val collapsedProjectIds: Set<String> = emptySet(),
        val collapsedSectionIds: Set<String> = emptySet(),
        val pinnedThreadIds: Set<String> = emptySet(),
        val showActivityInbox: Boolean = false,
        val searchResults: List<ThreadSearchHit> = emptyList(),
        val searching: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(SidebarUiState())
    val state: StateFlow<SidebarUiState> = _state.asStateFlow()

    private var activeSearchJob: Job? = null
    private var activeSearchRequestId: RequestId? = null

    fun setShowActivityInbox(show: Boolean) {
        _state.update { it.copy(showActivityInbox = show) }
    }

    fun refreshProjectsAndSections() {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            val projects = runCatching { client.projects.list() }.getOrDefault(emptyList())
            val sections = runCatching { client.projects.listSections() }.getOrDefault(emptyList())
            _state.update { it.copy(projects = projects, sections = sections) }
        }
    }

    fun createProject(name: String, rootPaths: List<String>) {
        val cleanName = name.trim()
        val roots = rootPaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .mapIndexed { idx, p -> ProjectRoot(path = p, isPrimary = idx == 0) }
        if (cleanName.isEmpty() || roots.isEmpty()) return
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.create(name = cleanName, roots = roots) }
                .onSuccess { refreshProjectsAndSections() }
        }
    }

    fun updateProject(projectId: String, name: String, rootPaths: List<String>) {
        val cleanName = name.trim()
        val roots = rootPaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .mapIndexed { idx, p -> ProjectRoot(path = p, isPrimary = idx == 0) }
        if (cleanName.isEmpty() || roots.isEmpty()) return
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.update(projectId = projectId, name = cleanName, roots = roots) }
                .onSuccess { refreshProjectsAndSections() }
        }
    }

    fun importProject(name: String, rootPaths: List<String>) {
        val cleanName = name.trim()
        val roots = rootPaths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .mapIndexed { idx, p -> ProjectRoot(path = p, isPrimary = idx == 0) }
        if (cleanName.isEmpty() || roots.isEmpty()) return
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.importProject(name = cleanName, roots = roots) }
                .onSuccess { refreshProjectsAndSections() }
        }
    }

    fun moveProject(projectId: String, beforeProjectId: String? = null) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.move(projectId = projectId, beforeProjectId = beforeProjectId) }
                .onSuccess { refreshProjectsAndSections() }
        }
    }

    fun deleteProject(projectId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.delete(projectId) }
                .onSuccess { refreshProjectsAndSections() }
        }
    }

    fun createSection(name: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.createSection(cleanName) }
                .onSuccess { refreshProjectsAndSections() }
        }
    }

    fun renameSection(sectionId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.updateSection(sectionId, cleanName) }
                .onSuccess { refreshProjectsAndSections() }
        }
    }

    fun deleteSection(sectionId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.deleteSection(sectionId) }
                .onSuccess { refreshProjectsAndSections() }
        }
    }

    fun moveThreadToSection(threadId: String, sectionId: String?) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.projects.moveThreadToSection(threadId, sectionId) }
                .onSuccess {
                    refreshProjectsAndSections()
                    CodexChatController.shared.refreshThreads()
                }
        }
    }

    fun toggleProjectCollapsed(projectId: String) {
        _state.update { cur ->
            val next = if (projectId in cur.collapsedProjectIds) cur.collapsedProjectIds - projectId
            else cur.collapsedProjectIds + projectId
            cur.copy(collapsedProjectIds = next)
        }
    }

    fun toggleSectionCollapsed(sectionId: String) {
        _state.update { cur ->
            val next = if (sectionId in cur.collapsedSectionIds) cur.collapsedSectionIds - sectionId
            else cur.collapsedSectionIds + sectionId
            cur.copy(collapsedSectionIds = next)
        }
    }

    fun collapseAllProjects() {
        _state.update { cur -> cur.copy(collapsedProjectIds = cur.projects.map { it.id }.toSet()) }
    }

    fun togglePinThread(threadId: String) {
        _state.update { cur ->
            val next = if (threadId in cur.pinnedThreadIds) cur.pinnedThreadIds - threadId
            else cur.pinnedThreadIds + threadId
            cur.copy(pinnedThreadIds = next)
        }
    }

    fun markThreadRead(threadId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        val readState = CodexAppServerHost.shared.session.value.readStateByThread[threadId] ?: return
        if (!readState.hasUnread || readState.revision.isBlank()) return
        scope.launch {
            runCatching {
                client.workflow.updateReadState(
                    threadId = threadId,
                    operation = ThreadReadStateOperation.Read,
                    expectedRevision = readState.revision,
                )
            }.onSuccess { updated ->
                if (updated != null) {
                    CodexAppServerHost.shared.updateSession { s ->
                        s.copy(readStateByThread = s.readStateByThread + (threadId to updated))
                    }
                }
            }
        }
    }

    fun clearAllUnread() {
        val unreadIds = CodexAppServerHost.shared.session.value.readStateByThread
            .filterValues { it.hasUnread }
            .keys
            .toList()
        unreadIds.forEach { markThreadRead(it) }
    }

    fun assignThreadToProject(threadId: String, projectId: String) {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.threads.updateMetadata(threadId, projectId = projectId) }
                .onSuccess {
                    refreshProjectsAndSections()
                    CodexChatController.shared.refreshThreads()
                }
        }
    }

    fun cancelActiveSearch() {
        val prevReqId = activeSearchRequestId
        activeSearchJob?.cancel()
        activeSearchJob = null
        activeSearchRequestId = null
        val client = CodexAppServerHost.shared.client
        if (prevReqId != null && client != null) {
            scope.launch {
                runCatching { client.workflow.cancelStreamSearch(prevReqId) }
                runCatching {
                    client.rpc.requestRaw(
                        method = CodexMethods.THREAD_SEARCH_CANCEL,
                        params = kotlinx.serialization.json.buildJsonObject {
                            put("requestId", kotlinx.serialization.json.JsonPrimitive(prevReqId.toString()))
                        },
                    )
                }
            }
        }
        _state.update { it.copy(searching = false) }
    }

    /**
     * Live streaming thread search using `thread/search/stream`, collecting incremental
     * `thread/search/partial` results and cancelling superseded queries via `thread/search/stream/cancel`
     * and `thread/search/cancel`.
     */
    fun searchGlobal(query: String) {
        val clean = query.trim()
        val prevReqId = activeSearchRequestId
        activeSearchJob?.cancel()
        activeSearchRequestId = null

        val client = CodexAppServerHost.shared.client
        if (prevReqId != null && client != null) {
            scope.launch {
                runCatching { client.workflow.cancelStreamSearch(prevReqId) }
                runCatching {
                    client.rpc.requestRaw(
                        method = CodexMethods.THREAD_SEARCH_CANCEL,
                        params = kotlinx.serialization.json.buildJsonObject {
                            put("requestId", kotlinx.serialization.json.JsonPrimitive(prevReqId.toString()))
                        },
                    )
                }
            }
        }

        if (clean.isEmpty()) {
            _state.update { it.copy(searchResults = emptyList(), searching = false) }
            return
        }
        if (client == null) return

        val reqId = client.rpc.nextRequestId()
        activeSearchRequestId = reqId
        _state.update { it.copy(searching = true) }

        activeSearchJob = scope.launch {
            val partialJob = launch {
                client.rpc.notifications.collect { notif ->
                    if (notif.method != CodexMethods.NOTIFY_THREAD_SEARCH_PARTIAL) return@collect
                    val obj = notif.params as? JsonObject ?: return@collect
                    val hits = parsePartialSearchHits(obj)
                    if (hits.isNotEmpty()) {
                        _state.update { cur ->
                            val merged = (cur.searchResults + hits).distinctBy { it.thread.id }
                            cur.copy(searchResults = merged)
                        }
                    }
                }
            }

            val finalHits = runCatching {
                client.workflow.searchThreadsStream(searchTerm = clean, requestId = reqId, limit = 25)
            }.getOrElse {
                runCatching { client.workflow.searchThreadsWithSnippets(clean, limit = 25) }.getOrDefault(emptyList())
            }
            partialJob.cancel()
            if (activeSearchRequestId == reqId) {
                activeSearchRequestId = null
                _state.update { it.copy(searchResults = finalHits, searching = false) }
            }
        }
    }

    private fun parsePartialSearchHits(obj: JsonObject): List<ThreadSearchHit> {
        val arr = (obj["data"] as? JsonArray) ?: (obj["results"] as? JsonArray) ?: return emptyList()
        return arr.mapNotNull { elem ->
            val o = elem as? JsonObject ?: return@mapNotNull null
            val threadElem = o["thread"] ?: o
            val thread = runCatching {
                CodexWireCodec.json.decodeFromJsonElement(ThreadRecord.serializer(), threadElem)
            }.getOrNull() ?: return@mapNotNull null
            ThreadSearchHit(
                thread = thread,
                snippet = o["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
    }

    /**
     * Cross-thread Activity Inbox driven by live `threadStatusByThread`, `pendingRequests`,
     * and `readStateByThread` across ALL loaded threads (not just the currently active one).
     */
    fun buildActivityFeed(threads: List<ThreadRecord>): List<ActivityItem> {
        val session = CodexAppServerHost.shared.session.value
        val activeId = session.activeThreadId
        val pendingThreadIds = session.pendingRequests.mapNotNull { req ->
            (req.params as? JsonObject)?.get("threadId")?.jsonPrimitive?.contentOrNull ?: activeId
        }.toSet()

        return threads.mapNotNull { t ->
            val liveStatus = session.threadStatusByThread[t.id]?.lowercase() ?: t.statusType.lowercase()
            val priority = when {
                t.id in pendingThreadIds || "waitingonapproval" in t.activeFlags.map { it.lowercase() } ||
                    "waitingonuserinput" in t.activeFlags.map { it.lowercase() } -> ActivityPriority.NeedsInput
                liveStatus == "systemerror" || (t.id == activeId && session.lastErrorMessage != null) -> ActivityPriority.Blocked
                session.readStateByThread[t.id]?.hasUnread == true -> ActivityPriority.Ready
                liveStatus == "active" || (t.id == activeId && session.turnInFlight) -> ActivityPriority.Running
                else -> null
            }
            priority?.let { ActivityItem(t, it) }
        }.sortedBy { it.priority.ordinal }
    }

    companion object {
        val shared: CodexSidebarController = CodexSidebarController()
    }
}
