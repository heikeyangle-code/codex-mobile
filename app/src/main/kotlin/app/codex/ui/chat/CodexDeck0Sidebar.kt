package app.codex.ui.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.Account
import app.codex.protocol.CodexSessionState
import app.codex.protocol.ProjectRecord
import app.codex.protocol.ThreadRecord
import app.codex.protocol.ThreadSectionRecord
import app.codex.ui.effects.CodexLogoMark
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexGlassSurface
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexModelsController
import app.codex.ui.models.LabeledField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FolderGit2
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.GitFork
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Tag
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.User
import dev.chrisbanes.haze.HazeState

/**
 * Deck 0 Codex Desktop–aligned Liquid Glass Navigation Sidebar.
 * Clean focus on Threads, Projects (multi-folder CRUD + new thread in project), Sections,
 * Pinned, Activity Inbox, Workbench, and Settings — Dual-OS and Dual-Channel live inside Settings.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CodexDeck0Sidebar(
    session: CodexSessionState,
    chatUi: CodexChatController.ChatUiState,
    sidebarUi: CodexSidebarController.SidebarUiState,
    hazeState: HazeState?,
    capabilities: CodexVisualCapabilities,
    onNewThread: (cwd: String?, projectId: String?) -> Unit,
    onSelectThread: (String) -> Unit,
    onRenameThread: (String, String) -> Unit,
    onForkThread: (String) -> Unit,
    onArchiveThread: (String, Boolean) -> Unit,
    onDeleteThread: (String) -> Unit,
    onToggleArchivedFilter: (Boolean) -> Unit,
    onOpenCommandPalette: () -> Unit,
    onOpenWorkbench: () -> Unit,
    onOpenEcosystem: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val modelsUi by CodexModelsController.shared.state.collectAsState()
    val activityFeed = remember(
        chatUi.threads,
        session.pendingRequests,
        session.readStateByThread,
        session.threadStatusByThread,
        session.turnInFlight,
    ) {
        CodexSidebarController.shared.buildActivityFeed(chatUi.threads)
    }
    val unreadCount = remember(session.readStateByThread) {
        session.readStateByThread.values.count { it.hasUnread }
    }

    var renameTarget by remember { mutableStateOf<ThreadRecord?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var editingProject by remember { mutableStateOf<ProjectRecord?>(null) }
    var showProjectDialog by remember { mutableStateOf(false) }
    var projectNameDraft by remember { mutableStateOf("") }
    var projectRootsDraft by remember { mutableStateOf(session.activeCwd ?: "/root/projects/default") }
    var editingSection by remember { mutableStateOf<ThreadSectionRecord?>(null) }
    var showSectionDialog by remember { mutableStateOf(false) }
    var sectionNameDraft by remember { mutableStateOf("") }

    val glassModifier = if (hazeState != null) {
        modifier
            .fillMaxHeight()
            .codexGlassSurface(
                hazeState = hazeState,
                capabilities = capabilities,
                radius = 0.dp,
                tintColor = p.bgUnder.copy(alpha = if (p.isDark) 0.86f else 0.92f),
                opaqueFallbackColor = p.bgUnder,
                isDark = p.isDark,
                showSpecularRim = false,
            )
    } else {
        modifier
            .fillMaxHeight()
            .background(p.bgUnder)
    }

    Column(
        modifier = glassModifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // Header: Codex LogoMark + Search + New Thread CTA
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CodexLogoMark(size = 21.dp, tint = p.ink)
                Text(
                    text = "Codex",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(codexSquircle(12.dp))
                        .background(p.surfaceWell)
                        .border(0.5.dp, p.border, codexSquircle(12.dp))
                        .clickable(onClick = onOpenCommandPalette),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.Search, tr("搜索", "Search"), tint = p.inkSecondary, modifier = Modifier.size(16.dp))
                }
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(codexSquircle(12.dp))
                        .background(p.ctaBg)
                        .clickable { onNewThread(null, null) }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Lucide.MessageSquarePlus, null, tint = p.ctaInk, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = tr("新对话", "New"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.ctaInk,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Top Segmented Filter: Threads vs Activity Inbox
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(codexSquircle(CodexRadii.Panel))
                .background(p.surfaceWell)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SidebarSegmentTab(
                label = tr("对话", "Threads"),
                selected = !sidebarUi.showActivityInbox,
                badgeCount = unreadCount,
                badgeColor = p.accent,
                onClick = { CodexSidebarController.shared.setShowActivityInbox(false) },
                modifier = Modifier.weight(1f),
            )
            SidebarSegmentTab(
                label = tr("收件箱", "Inbox"),
                selected = sidebarUi.showActivityInbox,
                badgeCount = activityFeed.size,
                badgeColor = if (session.pendingRequests.isNotEmpty()) p.warning else p.accent,
                onClick = { CodexSidebarController.shared.setShowActivityInbox(true) },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))

        val sectionThreadIds = remember(sidebarUi.sections, chatUi.threads) {
            val fromSec = sidebarUi.sections.flatMap { it.threadIds }.toSet()
            val fromThread = chatUi.threads.filter { !it.section?.id.isNullOrBlank() }.map { it.id }.toSet()
            fromSec + fromThread
        }
        val threadById = remember(chatUi.threads) { chatUi.threads.associateBy { it.id } }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (sidebarUi.showActivityInbox) {
                if (activityFeed.isEmpty()) {
                    item(key = "empty_activity") {
                        Text(
                            text = tr("暂无待审批、运行中或未读线程", "All caught up — no pending approvals, active runs, or unread items"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            modifier = Modifier.padding(vertical = 20.dp, horizontal = 8.dp),
                        )
                    }
                } else {
                    items(activityFeed, key = { "act_${it.thread.id}" }) { act ->
                        val (tag, color) = when (act.priority) {
                            CodexSidebarController.ActivityPriority.NeedsInput -> tr("需审批", "Needs Input") to p.warning
                            CodexSidebarController.ActivityPriority.Blocked -> tr("异常", "Blocked") to p.danger
                            CodexSidebarController.ActivityPriority.Ready -> tr("未读", "Ready") to p.accent
                            CodexSidebarController.ActivityPriority.Running -> tr("运行中", "Running") to p.success
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(CodexRadii.Button))
                                .background(p.surface)
                                .clickable { onSelectThread(act.thread.id) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = resolveHumanThreadTitle(act.thread.displayTitle, act.thread.id),
                                style = MaterialTheme.typography.bodyMedium,
                                color = p.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(tag, style = CodexTabularMonoStyle.copy(fontSize = 10.sp), color = color)
                        }
                    }
                }
            } else {
                // Compact Quick-Add Strip when Projects or Sections are empty (keeps real threads at the top!)
                if (sidebarUi.projects.isEmpty() || sidebarUi.sections.isEmpty()) {
                    item(key = "quick_org_strip") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (sidebarUi.projects.isEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .clip(codexSquircle(CodexRadii.Button))
                                        .background(p.surface)
                                        .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Button))
                                        .clickable {
                                            editingProject = null
                                            projectNameDraft = ""
                                            projectRootsDraft = session.activeCwd ?: "/root/projects/default"
                                            showProjectDialog = true
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(Lucide.FolderPlus, null, tint = p.inkSecondary, modifier = Modifier.size(12.dp))
                                    Text(
                                        text = tr("添加项目", "Add Project"),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = p.inkSecondary,
                                    )
                                }
                            }
                            if (sidebarUi.sections.isEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .clip(codexSquircle(CodexRadii.Button))
                                        .background(p.surface)
                                        .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Button))
                                        .clickable {
                                            editingSection = null
                                            sectionNameDraft = ""
                                            showSectionDialog = true
                                        }
                                        .padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(Lucide.Tag, null, tint = p.inkSecondary, modifier = Modifier.size(12.dp))
                                    Text(
                                        text = tr("新建分组", "New Section"),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = p.inkSecondary,
                                    )
                                }
                            }
                        }
                    }
                }

                // Projects section (only shown when user has configured projects)
                if (sidebarUi.projects.isNotEmpty()) {
                    item(key = "hdr_projects") {
                        SidebarSectionHeader(
                            title = tr("项目", "Projects"),
                            actionLabel = tr("折叠", "Collapse"),
                            onAction = { CodexSidebarController.shared.collapseAllProjects() },
                            trailingIcon = Lucide.FolderPlus,
                            onTrailingIcon = {
                                editingProject = null
                                projectNameDraft = ""
                                projectRootsDraft = session.activeCwd ?: "/root/projects/default"
                                showProjectDialog = true
                            },
                        )
                    }
                    sidebarUi.projects.forEach { proj ->
                        val collapsed = proj.id in sidebarUi.collapsedProjectIds
                        val projRoots = proj.roots.map { it.path.trimEnd('/') }.filter { it.isNotEmpty() }
                        val projThreads = chatUi.threads.filter { t ->
                            t.projectId == proj.id || (
                                t.cwd.trimEnd('/').let { c ->
                                    c.isNotEmpty() && projRoots.any { r -> c == r || c.startsWith("$r/") }
                                }
                                )
                        }
                        item(key = "proj_${proj.id}") {
                            var projMenu by remember { mutableStateOf(false) }
                            Box {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(codexSquircle(CodexRadii.Button))
                                        .combinedClickable(
                                            onClick = { CodexSidebarController.shared.toggleProjectCollapsed(proj.id) },
                                            onLongClick = { projMenu = true },
                                        )
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = if (collapsed) Lucide.ChevronRight else Lucide.ChevronDown,
                                        contentDescription = null,
                                        tint = p.inkMuted,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Icon(Lucide.FolderGit2, null, tint = p.inkSecondary, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = proj.name.ifBlank { proj.primaryPath?.substringAfterLast('/').orEmpty() },
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (proj.roots.size > 1) {
                                        Text(
                                            text = "${proj.roots.size}d",
                                            style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
                                            color = p.inkMuted,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .clickable { onNewThread(proj.primaryPath, proj.id) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Lucide.Plus, tr("在此项目新建对话", "New thread in project"), tint = p.inkMuted, modifier = Modifier.size(13.dp))
                                    }
                                }
                                if (projMenu) {
                                    CodexDesktopActionSheet(
                                        title = proj.name.ifBlank { tr("项目操作", "Project Actions") },
                                        subtitle = proj.primaryPath,
                                        icon = Lucide.FolderGit2,
                                        actions = listOf(
                                            CodexDesktopActionItem(
                                                icon = Lucide.MessageSquarePlus,
                                                label = tr("在此项目新建对话", "New Thread Here"),
                                                accent = true,
                                                onClick = { onNewThread(proj.primaryPath, proj.id) },
                                            ),
                                            CodexDesktopActionItem(
                                                icon = Lucide.Pencil,
                                                label = tr("编辑名称与目录", "Edit Project & Folders"),
                                                onClick = {
                                                    editingProject = proj
                                                    projectNameDraft = proj.name
                                                    projectRootsDraft = proj.roots.joinToString("\n") { it.path }
                                                    showProjectDialog = true
                                                },
                                            ),
                                            CodexDesktopActionItem(
                                                icon = Lucide.Pin,
                                                label = tr("移至项目列表顶部", "Move to Top"),
                                                onClick = {
                                                    val firstId = sidebarUi.projects.firstOrNull()?.id
                                                    if (firstId != null && firstId != proj.id) {
                                                        CodexSidebarController.shared.moveProject(proj.id, beforeProjectId = firstId)
                                                    }
                                                },
                                            ),
                                            CodexDesktopActionItem(
                                                icon = Lucide.Trash2,
                                                label = tr("移除项目", "Delete Project"),
                                                destructive = true,
                                                onClick = { CodexSidebarController.shared.deleteProject(proj.id) },
                                            ),
                                        ),
                                        onDismiss = { projMenu = false },
                                    )
                                }
                            }
                        }
                        if (!collapsed && projThreads.isNotEmpty()) {
                            items(projThreads, key = { "pt_${proj.id}_${it.id}" }) { t ->
                                Box(Modifier.padding(start = 16.dp)) {
                                    SidebarThreadRow(
                                        thread = t,
                                        selected = t.id == session.activeThreadId,
                                        hasUnread = session.readStateByThread[t.id]?.hasUnread == true,
                                        isRunning = isThreadRunning(t, session),
                                        isPinned = t.id in sidebarUi.pinnedThreadIds,
                                        sections = sidebarUi.sections,
                                        projects = sidebarUi.projects,
                                        subAgents = chatUi.subAgentsByRoot[t.id].orEmpty(),
                                        activeThreadId = session.activeThreadId,
                                        onSelectSubAgent = onSelectThread,
                                        onClick = { onSelectThread(t.id) },
                                        onTogglePin = { CodexSidebarController.shared.togglePinThread(t.id) },
                                        onMoveToSection = { secId -> CodexSidebarController.shared.moveThreadToSection(t.id, secId) },
                                        onAssignToProject = { pid -> CodexSidebarController.shared.assignThreadToProject(t.id, pid) },
                                        onRename = {
                                            renameTarget = t
                                            renameDraft = t.displayTitle
                                        },
                                        onFork = { onForkThread(t.id) },
                                        onArchive = { onArchiveThread(t.id, !t.archived) },
                                        onDelete = { onDeleteThread(t.id) },
                                    )
                                }
                            }
                        }
                    }
                    item(key = "sp_proj") { Spacer(Modifier.height(6.dp)) }
                }

                // Custom Thread Sections (only shown when user has created sections)
                if (sidebarUi.sections.isNotEmpty()) {
                    item(key = "hdr_sections") {
                        SidebarSectionHeader(
                            title = tr("分组", "Sections"),
                            trailingIcon = Lucide.Plus,
                            onTrailingIcon = {
                                editingSection = null
                                sectionNameDraft = ""
                                showSectionDialog = true
                            },
                        )
                    }
                }
                sidebarUi.sections.forEach { sec ->
                    val collapsed = sec.id in sidebarUi.collapsedSectionIds
                    val secThreads = (
                        sec.threadIds.mapNotNull { threadById[it] } +
                            chatUi.threads.filter { it.section?.id == sec.id || it.section?.name == sec.name }
                        ).distinctBy { it.id }
                    item(key = "sec_${sec.id}") {
                        var secMenu by remember { mutableStateOf(false) }
                        Box {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(codexSquircle(CodexRadii.Button))
                                    .combinedClickable(
                                        onClick = { CodexSidebarController.shared.toggleSectionCollapsed(sec.id) },
                                        onLongClick = { secMenu = true },
                                    )
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (collapsed) Lucide.ChevronRight else Lucide.ChevronDown,
                                    contentDescription = null,
                                    tint = p.inkMuted,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Icon(Lucide.Tag, null, tint = p.inkSecondary, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = sec.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = secThreads.size.toString(),
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                    color = p.inkMuted,
                                )
                            }
                            if (secMenu) {
                                CodexDesktopActionSheet(
                                    title = sec.name,
                                    subtitle = tr("分组操作", "Section Actions"),
                                    icon = Lucide.Tag,
                                    actions = listOf(
                                        CodexDesktopActionItem(
                                            icon = Lucide.Pencil,
                                            label = tr("重命名分组", "Rename Section"),
                                            onClick = {
                                                editingSection = sec
                                                sectionNameDraft = sec.name
                                                showSectionDialog = true
                                            },
                                        ),
                                        CodexDesktopActionItem(
                                            icon = Lucide.Trash2,
                                            label = tr("删除分组", "Delete Section"),
                                            destructive = true,
                                            onClick = { CodexSidebarController.shared.deleteSection(sec.id) },
                                        ),
                                    ),
                                    onDismiss = { secMenu = false },
                                )
                            }
                        }
                    }
                    if (!collapsed && secThreads.isNotEmpty()) {
                        items(secThreads, key = { "st_${sec.id}_${it.id}" }) { t ->
                            Box(Modifier.padding(start = 14.dp)) {
                                SidebarThreadRow(
                                    thread = t,
                                    selected = t.id == session.activeThreadId,
                                    hasUnread = session.readStateByThread[t.id]?.hasUnread == true,
                                    isRunning = isThreadRunning(t, session),
                                    isPinned = t.id in sidebarUi.pinnedThreadIds,
                                    sections = sidebarUi.sections,
                                    projects = sidebarUi.projects,
                                    subAgents = chatUi.subAgentsByRoot[t.id].orEmpty(),
                                    activeThreadId = session.activeThreadId,
                                    onSelectSubAgent = onSelectThread,
                                    onClick = { onSelectThread(t.id) },
                                    onTogglePin = { CodexSidebarController.shared.togglePinThread(t.id) },
                                    onMoveToSection = { secId -> CodexSidebarController.shared.moveThreadToSection(t.id, secId) },
                                    onAssignToProject = { pid -> CodexSidebarController.shared.assignThreadToProject(t.id, pid) },
                                    onRename = {
                                        renameTarget = t
                                        renameDraft = t.displayTitle
                                    },
                                    onFork = { onForkThread(t.id) },
                                    onArchive = { onArchiveThread(t.id, !t.archived) },
                                    onDelete = { onDeleteThread(t.id) },
                                )
                            }
                        }
                    }
                }
                if (sidebarUi.sections.isNotEmpty()) {
                    item(key = "sp_sec") { Spacer(Modifier.height(6.dp)) }
                }

                // Pinned Threads
                val pinned = chatUi.threads.filter { it.id in sidebarUi.pinnedThreadIds }
                if (pinned.isNotEmpty()) {
                    item(key = "hdr_pinned") { SidebarSectionHeader(title = tr("置顶", "Pinned")) }
                    items(pinned, key = { "pin_${it.id}" }) { t ->
                        SidebarThreadRow(
                            thread = t,
                            selected = t.id == session.activeThreadId,
                            hasUnread = session.readStateByThread[t.id]?.hasUnread == true,
                            isRunning = isThreadRunning(t, session),
                            isPinned = true,
                            sections = sidebarUi.sections,
                            projects = sidebarUi.projects,
                            subAgents = chatUi.subAgentsByRoot[t.id].orEmpty(),
                            activeThreadId = session.activeThreadId,
                            onSelectSubAgent = onSelectThread,
                            onClick = { onSelectThread(t.id) },
                            onTogglePin = { CodexSidebarController.shared.togglePinThread(t.id) },
                            onMoveToSection = { secId -> CodexSidebarController.shared.moveThreadToSection(t.id, secId) },
                            onAssignToProject = { pid -> CodexSidebarController.shared.assignThreadToProject(t.id, pid) },
                            onRename = {
                                renameTarget = t
                                renameDraft = t.displayTitle
                            },
                            onFork = { onForkThread(t.id) },
                            onArchive = { onArchiveThread(t.id, !t.archived) },
                            onDelete = { onDeleteThread(t.id) },
                        )
                    }
                    item(key = "sp_pin") { Spacer(Modifier.height(6.dp)) }
                }

                // Recents Header with Active/Archived + Clear Unread
                item(key = "hdr_recents") {
                    SidebarSectionHeader(
                        title = if (chatUi.showArchived) tr("已归档", "Archived") else tr("最近对话", "Recents"),
                        actionLabel = if (unreadCount > 0) tr("已读全部", "Clear unread")
                        else if (chatUi.showArchived) tr("活跃", "Active") else tr("归档", "Archived"),
                        onAction = {
                            if (unreadCount > 0) CodexSidebarController.shared.clearAllUnread()
                            else onToggleArchivedFilter(!chatUi.showArchived)
                        },
                    )
                }

                val recents = chatUi.threads.filterNot { it.id in sidebarUi.pinnedThreadIds || it.id in sectionThreadIds }
                if (recents.isEmpty()) {
                    item(key = "empty_recents") {
                        Text(
                            text = tr("暂无对话，点击右上角开始新任务", "No chats yet — tap New to begin"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp),
                        )
                    }
                } else {
                    items(recents, key = { "thr_${it.id}" }) { t ->
                        SidebarThreadRow(
                            thread = t,
                            selected = t.id == session.activeThreadId,
                            hasUnread = session.readStateByThread[t.id]?.hasUnread == true,
                            isRunning = isThreadRunning(t, session),
                            isPinned = false,
                            sections = sidebarUi.sections,
                            projects = sidebarUi.projects,
                            subAgents = chatUi.subAgentsByRoot[t.id].orEmpty(),
                            activeThreadId = session.activeThreadId,
                            onSelectSubAgent = onSelectThread,
                            onClick = { onSelectThread(t.id) },
                            onTogglePin = { CodexSidebarController.shared.togglePinThread(t.id) },
                            onMoveToSection = { secId -> CodexSidebarController.shared.moveThreadToSection(t.id, secId) },
                            onAssignToProject = { pid -> CodexSidebarController.shared.assignThreadToProject(t.id, pid) },
                            onRename = {
                                renameTarget = t
                                renameDraft = t.displayTitle
                            },
                            onFork = { onForkThread(t.id) },
                            onArchive = { onArchiveThread(t.id, !t.archived) },
                            onDelete = { onDeleteThread(t.id) },
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = p.borderLight, modifier = Modifier.padding(vertical = 8.dp))

        // Clean Codex Desktop Footer: Agents Command Center + Workbench + Ecosystem + Account/Settings
        SidebarFooterItem(
            icon = Lucide.Bot,
            label = tr("代理指挥中心 · /agents", "Agent Command Center"),
            onClick = { CodexChatController.shared.requestAgentsCenter(initialTab = 1) },
        )
        SidebarFooterItem(
            icon = Lucide.Layers,
            label = tr("工作台", "Workbench"),
            onClick = onOpenWorkbench,
        )
        SidebarFooterItem(
            icon = Lucide.Plug,
            label = tr("生态中心 · MCP / 技能 / 插件", "Ecosystem · MCP / Skills / Plugins"),
            onClick = onOpenEcosystem,
        )
        Spacer(Modifier.height(4.dp))

        val activeAcct = session.account ?: modelsUi.account
        val acctLabel = when (activeAcct) {
            is Account.Chatgpt -> activeAcct.email.orEmpty().ifBlank { "ChatGPT ${activeAcct.planType.orEmpty()}" }
            is Account.ApiKey -> "OpenAI API Key"
            is Account.AmazonBedrock -> "Amazon Bedrock"
            Account.Gcp -> "Google Cloud"
            null -> session.activeModel?.takeIf { it.isNotBlank() }?.let { formatShortModelName(it) }
                ?: tr("未登录", "Sign in")
        }
        val quotaPct = modelsUi.rateLimits?.primary?.usedPercent?.toInt()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(codexSquircle(CodexRadii.Panel))
                .background(p.surface)
                .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Panel))
                .clickable(onClick = onOpenSettings)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (activeAcct != null) p.accentSoft else p.surfaceWell),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Lucide.User,
                    contentDescription = null,
                    tint = if (activeAcct != null) p.accent else p.inkMuted,
                    modifier = Modifier.size(13.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = acctLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (quotaPct != null) {
                        tr("5h 额度已用 $quotaPct% · 设置", "5h quota $quotaPct% · Settings")
                    } else {
                        tr("设置与账户", "Settings & Account")
                    },
                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Lucide.Settings, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
        }
    }

    // --- Bespoke Custom-Drawn Codex Desktop Dialogs (zero stock Material AlertDialog!) ---
    renameTarget?.let { target ->
        CodexDesktopDialog(
            title = tr("重命名对话", "Rename Thread"),
            icon = Lucide.Pencil,
            onDismiss = { renameTarget = null },
            confirmLabel = tr("保存", "Save"),
            confirmEnabled = renameDraft.isNotBlank(),
            onConfirm = {
                onRenameThread(target.id, renameDraft)
                renameTarget = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = renameDraft,
                onValueChange = { renameDraft = it },
                placeholder = tr("输入新标题", "New thread title"),
                monospace = false,
                clearable = true,
            )
        }
    }

    if (showProjectDialog) {
        val editing = editingProject
        var importMode by remember(showProjectDialog, editing) { mutableStateOf(false) }
        val parsedRoots = projectRootsDraft.lines().map { it.trim() }.filter { it.isNotEmpty() }
        CodexDesktopDialog(
            title = when {
                editing != null -> tr("编辑工作区项目", "Edit Project")
                importMode -> tr("导入已有目录为项目", "Import Existing Project")
                else -> tr("新建工作区项目", "Create Project")
            },
            icon = Lucide.FolderGit2,
            onDismiss = { showProjectDialog = false },
            confirmLabel = when {
                editing != null -> tr("保存", "Save")
                importMode -> tr("导入", "Import")
                else -> tr("创建", "Create")
            },
            confirmEnabled = projectNameDraft.isNotBlank() && parsedRoots.isNotEmpty(),
            onConfirm = {
                when {
                    editing != null -> CodexSidebarController.shared.updateProject(editing.id, projectNameDraft, parsedRoots)
                    importMode -> CodexSidebarController.shared.importProject(projectNameDraft, parsedRoots)
                    else -> CodexSidebarController.shared.createProject(projectNameDraft, parsedRoots)
                }
                showProjectDialog = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            if (editing == null) {
                CodexDesktopSegmentedControl(
                    labels = listOf(tr("新建项目", "New Project"), tr("导入已有目录", "Import Folder")),
                    selectedIndex = if (importMode) 1 else 0,
                    onSelect = { importMode = it == 1 },
                )
            }
            LabeledField(
                label = tr("项目名称", "Project Name"),
                value = projectNameDraft,
                placeholder = tr("例如 codex-mobile", "e.g. codex-mobile"),
                monospace = false,
            ) { projectNameDraft = it }
            LabeledField(
                label = tr("目录路径（每行一个，首行为主目录）", "Folder Paths (one per line, first is primary)"),
                value = projectRootsDraft,
                placeholder = "/root/projects/default",
                singleLine = false,
            ) { projectRootsDraft = it }
        }
    }

    if (showSectionDialog) {
        val editing = editingSection
        CodexDesktopDialog(
            title = if (editing != null) tr("重命名分组", "Rename Section") else tr("新建对话分组", "Create Section"),
            icon = Lucide.Tag,
            onDismiss = { showSectionDialog = false },
            confirmLabel = if (editing != null) tr("保存", "Save") else tr("创建", "Create"),
            confirmEnabled = sectionNameDraft.isNotBlank(),
            onConfirm = {
                if (editing != null) {
                    CodexSidebarController.shared.renameSection(editing.id, sectionNameDraft)
                } else {
                    CodexSidebarController.shared.createSection(sectionNameDraft)
                }
                showSectionDialog = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = sectionNameDraft,
                onValueChange = { sectionNameDraft = it },
                placeholder = tr("分组名称（如 架构重构 / Bug 排查）", "Section name"),
                monospace = false,
                clearable = true,
            )
        }
    }
}

private fun isThreadRunning(thread: ThreadRecord, session: CodexSessionState): Boolean {
    if (thread.id == session.activeThreadId && session.turnInFlight) return true
    val live = session.threadStatusByThread[thread.id] ?: thread.statusType
    return live.equals("active", ignoreCase = true)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarThreadRow(
    thread: ThreadRecord,
    selected: Boolean,
    hasUnread: Boolean,
    isRunning: Boolean,
    isPinned: Boolean,
    sections: List<ThreadSectionRecord>,
    projects: List<ProjectRecord> = emptyList(),
    subAgents: List<ThreadRecord> = emptyList(),
    activeThreadId: String? = null,
    onSelectSubAgent: ((String) -> Unit)? = null,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onMoveToSection: (String?) -> Unit,
    onAssignToProject: (String) -> Unit = {},
    onRename: () -> Unit,
    onFork: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var menuExpanded by remember { mutableStateOf(false) }
    val shape = codexSquircle(CodexRadii.Button)
    val branch = thread.gitInfo?.branch?.takeIf { it.isNotBlank() }
    val relTime = remember(thread.updatedAt, thread.recencyAt) {
        formatRelativeTime(thread.recencyAt ?: thread.updatedAt)
    }

    val hasActiveChild = remember(subAgents, activeThreadId) {
        subAgents.any { it.id == activeThreadId }
    }
    var subAgentsExpanded by remember(thread.id, hasActiveChild) {
        mutableStateOf(selected || hasActiveChild)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (selected) p.surfaceRaised else Color.Transparent, shape)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuExpanded = true },
                )
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                isRunning -> {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(p.success))
                    Spacer(Modifier.width(7.dp))
                }
                hasUnread -> {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(p.accent))
                    Spacer(Modifier.width(7.dp))
                }
                isPinned -> {
                    Icon(Lucide.Pin, null, tint = p.inkMuted, modifier = Modifier.size(11.dp))
                    Spacer(Modifier.width(6.dp))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = resolveHumanThreadTitle(thread.displayTitle, thread.id),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = if (selected || hasUnread) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = if (selected) p.ink else p.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (branch != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Lucide.GitBranch, null, tint = p.inkMuted, modifier = Modifier.size(9.5.dp))
                        Text(
                            text = branch,
                            style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (subAgents.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(p.surfaceWell)
                        .clickable { subAgentsExpanded = !subAgentsExpanded }
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(Lucide.Bot, null, tint = p.info, modifier = Modifier.size(9.5.dp))
                    Text(
                        text = subAgents.size.toString(),
                        style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
                        color = p.inkSecondary,
                    )
                    Icon(
                        imageVector = if (subAgentsExpanded) Lucide.ChevronDown else Lucide.ChevronRight,
                        contentDescription = null,
                        tint = p.inkMuted,
                        modifier = Modifier.size(9.5.dp),
                    )
                }
            } else if (relTime.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = relTime,
                    style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
                    color = p.inkMuted.copy(alpha = 0.8f),
                )
            }
        }

        if (menuExpanded) {
            val actions = buildList {
                add(
                    CodexDesktopActionItem(
                        icon = Lucide.Pin,
                        label = if (isPinned) tr("取消置顶", "Unpin") else tr("置顶对话", "Pin Thread"),
                        onClick = onTogglePin,
                    ),
                )
                add(
                    CodexDesktopActionItem(
                        icon = Lucide.Pencil,
                        label = tr("重命名", "Rename"),
                        onClick = onRename,
                    ),
                )
                add(
                    CodexDesktopActionItem(
                        icon = Lucide.GitFork,
                        label = tr("分叉新线程", "Fork Thread"),
                        onClick = onFork,
                    ),
                )
                sections.forEach { sec ->
                    add(
                        CodexDesktopActionItem(
                            icon = Lucide.Tag,
                            label = tr("移至分组「${sec.name}」", "Move to ${sec.name}"),
                            accent = true,
                            onClick = { onMoveToSection(sec.id) },
                        ),
                    )
                }
                projects.filter { it.id != thread.projectId }.take(5).forEach { proj ->
                    add(
                        CodexDesktopActionItem(
                            icon = Lucide.FolderGit2,
                            label = tr("归属项目「${proj.name.ifBlank { proj.id.take(8) }}」", "Assign to ${proj.name.ifBlank { proj.id.take(8) }}"),
                            onClick = { onAssignToProject(proj.id) },
                        ),
                    )
                }
                add(
                    CodexDesktopActionItem(
                        icon = Lucide.Archive,
                        label = if (thread.archived) tr("取消归档", "Unarchive") else tr("归档", "Archive"),
                        onClick = onArchive,
                    ),
                )
                add(
                    CodexDesktopActionItem(
                        icon = Lucide.Trash2,
                        label = tr("删除对话", "Delete Thread"),
                        destructive = true,
                        onClick = onDelete,
                    ),
                )
            }
            CodexDesktopActionSheet(
                title = resolveHumanThreadTitle(thread.displayTitle, thread.id),
                subtitle = branch ?: thread.cwd.substringAfterLast('/').takeIf { it.isNotBlank() },
                icon = Lucide.FolderGit2,
                actions = actions,
                onDismiss = { menuExpanded = false },
            )
        }
    }
    if (subAgents.isNotEmpty() && subAgentsExpanded) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, top = 1.dp, bottom = 3.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            subAgents.forEach { child ->
                val childSelected = child.id == activeThreadId
                val childDotColor = when {
                    child.isWaitingForUser -> p.warning
                    child.isActive -> p.success
                    child.archived -> p.inkMuted
                    else -> p.info
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(codexSquircle(6.dp))
                        .background(if (childSelected) p.surfaceRaised else Color.Transparent)
                        .clickable { onSelectSubAgent?.invoke(child.id) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Lucide.CornerDownRight, null, tint = p.inkMuted, modifier = Modifier.size(11.dp))
                    Box(Modifier.size(6.dp).clip(CircleShape).background(childDotColor))
                    Text(
                        text = child.formattedAgentLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.5.sp,
                            fontWeight = if (childSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (childSelected) p.ink else p.inkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
    }
}

private fun formatRelativeTime(epochSecOrMs: Long): String {
    if (epochSecOrMs <= 0L) return ""
    val tsMs = if (epochSecOrMs < 10_000_000_000L) epochSecOrMs * 1000L else epochSecOrMs
    val diffSec = ((System.currentTimeMillis() - tsMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "now"
        diffSec < 3600L -> "${diffSec / 60L}m"
        diffSec < 86400L -> "${diffSec / 3600L}h"
        else -> "${diffSec / 86400L}d"
    }
}

@Composable
private fun SidebarSegmentTab(
    label: String,
    selected: Boolean,
    badgeCount: Int,
    badgeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Button)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (selected) p.surfaceRaised else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            color = if (selected) p.ink else p.inkSecondary,
            maxLines = 1,
        )
        if (badgeCount > 0) {
            Spacer(Modifier.width(5.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(badgeColor.copy(alpha = 0.2f))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text(badgeCount.toString(), style = CodexTabularMonoStyle.copy(fontSize = 10.sp), color = badgeColor)
            }
        }
    }
}

@Composable
private fun SidebarSectionHeader(
    title: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    trailingIcon: ImageVector? = null,
    onTrailingIcon: (() -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
            color = p.inkMuted,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (actionLabel != null && onAction != null) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                    color = p.accent,
                    modifier = Modifier.clickable(onClick = onAction),
                )
            }
            if (trailingIcon != null && onTrailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = p.inkSecondary,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable(onClick = onTrailingIcon),
                )
            }
        }
    }
}

@Composable
private fun SidebarFooterItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(codexSquircle(CodexRadii.Button))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
