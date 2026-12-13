package app.codex.ui.chat

import app.codex.protocol.ProjectRecord
import app.codex.protocol.ThreadReadStateOperation
import app.codex.protocol.ThreadRecord
import app.codex.protocol.ThreadSectionRecord
import app.codex.runtime.CodexAppServerHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Domain-scoped controller for Deck 0 Glass Navigation Drawer & Command Palette:
 * - Activity Inbox (priority: Needs Input > Blocked > Ready/Unread > Running)
 * - Multi-folder Projects (`project/list`) + Collapse All
 * - Thread Sections (`threadSection/list`) & Pinning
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
        val pinnedThreadIds: Set<String> = emptySet(),
        val showActivityInbox: Boolean = false,
        val searchResults: List<ThreadRecord> = emptyList(),
        val searching: Boolean = false,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(SidebarUiState())
    val state: StateFlow<SidebarUiState> = _state.asStateFlow()

    fun setShowActivityInbox(show: Boolean) {
        _state.value = _state.value.copy(showActivityInbox = show)
    }

    fun refreshProjectsAndSections() {
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            val projects = runCatching { client.projects.list() }.getOrDefault(emptyList())
            val sections = runCatching { client.projects.listSections() }.getOrDefault(emptyList())
            _state.value = _state.value.copy(projects = projects, sections = sections)
        }
    }

    fun toggleProjectCollapsed(projectId: String) {
        val cur = _state.value.collapsedProjectIds
        val next = if (projectId in cur) cur - projectId else cur + projectId
        _state.value = _state.value.copy(collapsedProjectIds = next)
    }

    fun collapseAllProjects() {
        val all = _state.value.projects.map { it.id }.toSet()
        _state.value = _state.value.copy(collapsedProjectIds = all)
    }

    fun togglePinThread(threadId: String) {
        val cur = _state.value.pinnedThreadIds
        val next = if (threadId in cur) cur - threadId else cur + threadId
        _state.value = _state.value.copy(pinnedThreadIds = next)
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

    fun searchGlobal(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            _state.value = _state.value.copy(searchResults = emptyList(), searching = false)
            return
        }
        val client = CodexAppServerHost.shared.client ?: return
        _state.value = _state.value.copy(searching = true)
        scope.launch {
            val hits = runCatching { client.workflow.searchThreads(clean, limit = 25) }
                .getOrDefault(emptyList())
            _state.value = _state.value.copy(searchResults = hits, searching = false)
        }
    }

    fun buildActivityFeed(threads: List<ThreadRecord>): List<ActivityItem> {
        val session = CodexAppServerHost.shared.session.value
        val activeId = session.activeThreadId
        return threads.mapNotNull { t ->
            val priority = when {
                t.id == activeId && session.pendingRequests.isNotEmpty() -> ActivityPriority.NeedsInput
                t.id == activeId && session.lastErrorMessage != null -> ActivityPriority.Blocked
                session.readStateByThread[t.id]?.hasUnread == true -> ActivityPriority.Ready
                t.id == activeId && session.turnInFlight -> ActivityPriority.Running
                else -> null
            }
            priority?.let { ActivityItem(t, it) }
        }.sortedBy { it.priority.ordinal }
    }

    companion object {
        val shared: CodexSidebarController = CodexSidebarController()
    }
}
