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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import app.codex.protocol.CodexSessionState
import app.codex.protocol.ThreadRecord
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.CheckCheck
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.FolderGit2
import com.composables.icons.lucide.GitFork
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Trash2

/**
 * Deck 0 Glass Navigation Sidebar (86% sliding drawer on phones, persistent 275dp rail on tablets/desktop).
 * Organizes Activity Inbox (Needs Input > Blocked > Ready > Running), Projects (with Collapse All),
 * Pinned Threads, Recents with optimistic-lock blue unread dots, and Dual-Channel Models / Settings.
 */
@Composable
fun CodexDeck0Sidebar(
    session: CodexSessionState,
    chatUi: CodexChatController.ChatUiState,
    sidebarUi: CodexSidebarController.SidebarUiState,
    onNewThread: () -> Unit,
    onSelectThread: (String) -> Unit,
    onRenameThread: (String, String) -> Unit,
    onForkThread: (String) -> Unit,
    onArchiveThread: (String, Boolean) -> Unit,
    onDeleteThread: (String) -> Unit,
    onToggleArchivedFilter: (Boolean) -> Unit,
    onOpenCommandPalette: () -> Unit,
    onOpenWorkbench: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val activityFeed = remember(chatUi.threads, session.pendingRequests, session.readStateByThread, session.turnInFlight) {
        CodexSidebarController.shared.buildActivityFeed(chatUi.threads)
    }
    val unreadCount = remember(session.readStateByThread) {
        session.readStateByThread.values.count { it.hasUnread }
    }
    var renameTarget by remember { mutableStateOf<ThreadRecord?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(p.bgUnder)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // Header: Codex mark + New Thread CTA
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Codex",
                style = MaterialTheme.typography.headlineSmall,
                color = p.ink,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(p.surfaceWell)
                        .border(0.75.dp, p.border, codexSquircle(CodexRadii.Button))
                        .clickable(onClick = onOpenCommandPalette),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.Search, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                }
                Row(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(p.ctaBg)
                        .clickable(onClick = onNewThread)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Lucide.MessageSquarePlus, null, tint = p.ctaInk, modifier = Modifier.size(14.dp))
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
                label = tr("待办收件箱", "Activity"),
                selected = sidebarUi.showActivityInbox,
                badgeCount = activityFeed.size,
                badgeColor = if (session.pendingRequests.isNotEmpty()) p.warning else p.accent,
                onClick = { CodexSidebarController.shared.setShowActivityInbox(true) },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))

        // Main scrollable thread / activity / project list
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (sidebarUi.showActivityInbox) {
                if (activityFeed.isEmpty()) {
                    item(key = "empty_activity") {
                        Text(
                            text = tr("暂无待审批或未读活动", "All caught up — no pending approvals or unread items"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = p.inkMuted,
                            modifier = Modifier.padding(vertical = 20.dp, horizontal = 6.dp),
                        )
                    }
                } else {
                    items(activityFeed, key = { "act_${it.thread.id}" }) { act ->
                        val (tag, color) = when (act.priority) {
                            CodexSidebarController.ActivityPriority.NeedsInput -> tr("需审批", "Needs Input") to p.warning
                            CodexSidebarController.ActivityPriority.Blocked -> tr("受阻", "Blocked") to p.danger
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
                                text = act.thread.displayTitle,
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
                // Projects section (if server returned projects)
                if (sidebarUi.projects.isNotEmpty()) {
                    item(key = "hdr_projects") {
                        SidebarSectionHeader(
                            title = tr("项目", "Projects"),
                            actionLabel = tr("全部折叠", "Collapse all"),
                            onAction = { CodexSidebarController.shared.collapseAllProjects() },
                        )
                    }
                    items(sidebarUi.projects, key = { "proj_${it.id}" }) { proj ->
                        val collapsed = proj.id in sidebarUi.collapsedProjectIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(CodexRadii.Button))
                                .clickable { CodexSidebarController.shared.toggleProjectCollapsed(proj.id) }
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
                            Icon(Lucide.FolderGit2, null, tint = p.accent, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = proj.name.ifBlank { proj.primaryPath?.substringAfterLast('/').orEmpty() },
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    item(key = "sp_proj") { Spacer(Modifier.height(6.dp)) }
                }

                // Pinned Threads
                val pinned = chatUi.threads.filter { it.id in sidebarUi.pinnedThreadIds }
                if (pinned.isNotEmpty()) {
                    item(key = "hdr_pinned") {
                        SidebarSectionHeader(title = tr("置顶", "Pinned"))
                    }
                    items(pinned, key = { "pin_${it.id}" }) { t ->
                        SidebarThreadRow(
                            thread = t,
                            selected = t.id == session.activeThreadId,
                            hasUnread = session.readStateByThread[t.id]?.hasUnread == true,
                            isPinned = true,
                            onClick = { onSelectThread(t.id) },
                            onTogglePin = { CodexSidebarController.shared.togglePinThread(t.id) },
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

                val recents = chatUi.threads.filterNot { it.id in sidebarUi.pinnedThreadIds }
                if (recents.isEmpty()) {
                    item(key = "empty_recents") {
                        Text(
                            text = tr("暂无对话，点击右上角开始新任务", "No chats yet — tap New to begin"),
                            style = MaterialTheme.typography.bodyMedium,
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
                            isPinned = false,
                            onClick = { onSelectThread(t.id) },
                            onTogglePin = { CodexSidebarController.shared.togglePinThread(t.id) },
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

        // Bottom Navigation Rail Footer (Workbench, Dual-Channel Models, Ecosystem & Settings)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SidebarFooterItem(
                icon = Lucide.Layers,
                label = tr("工程工作台（Diff / 文件 / 终端 / 浏览器）", "Engineering Workbench"),
                onClick = onOpenWorkbench,
            )
            SidebarFooterItem(
                icon = Lucide.Cpu,
                label = tr("双通道模型与账户", "Models & Account"),
                onClick = onOpenModels,
            )
            SidebarFooterItem(
                icon = Lucide.Settings,
                label = tr("生态、双系统与设置", "Ecosystem & Settings"),
                onClick = onOpenSettings,
            )
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = p.surfaceElevated,
            title = { Text(tr("重命名对话", "Rename Thread"), color = p.ink) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameThread(target.id, renameDraft)
                        renameTarget = null
                    },
                ) {
                    Text(tr("保存", "Save"), color = p.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(tr("取消", "Cancel"), color = p.inkSecondary)
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarThreadRow(
    thread: ThreadRecord,
    selected: Boolean,
    hasUnread: Boolean,
    isPinned: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onRename: () -> Unit,
    onFork: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var menuExpanded by remember { mutableStateOf(false) }
    val shape = codexSquircle(CodexRadii.Button)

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
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasUnread) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(p.accent),
                )
                Spacer(Modifier.width(7.dp))
            } else if (isPinned) {
                Icon(Lucide.Pin, null, tint = p.inkMuted, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = thread.displayTitle,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = if (selected || hasUnread) FontWeight.Medium else FontWeight.Normal,
                ),
                color = if (selected) p.ink else p.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            containerColor = p.surfaceElevated,
        ) {
            DropdownMenuItem(
                text = { Text(if (isPinned) tr("取消置顶", "Unpin") else tr("置顶", "Pin"), color = p.ink) },
                leadingIcon = { Icon(Lucide.Pin, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp)) },
                onClick = {
                    menuExpanded = false
                    onTogglePin()
                },
            )
            DropdownMenuItem(
                text = { Text(tr("重命名", "Rename"), color = p.ink) },
                leadingIcon = { Icon(Lucide.Pencil, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp)) },
                onClick = {
                    menuExpanded = false
                    onRename()
                },
            )
            DropdownMenuItem(
                text = { Text(tr("分叉", "Fork"), color = p.ink) },
                leadingIcon = { Icon(Lucide.GitFork, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp)) },
                onClick = {
                    menuExpanded = false
                    onFork()
                },
            )
            DropdownMenuItem(
                text = { Text(if (thread.archived) tr("取消归档", "Unarchive") else tr("归档", "Archive"), color = p.ink) },
                leadingIcon = { Icon(Lucide.Archive, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp)) },
                onClick = {
                    menuExpanded = false
                    onArchive()
                },
            )
            DropdownMenuItem(
                text = { Text(tr("删除", "Delete"), color = p.danger) },
                leadingIcon = { Icon(Lucide.Trash2, null, tint = p.danger, modifier = Modifier.size(15.dp)) },
                onClick = {
                    menuExpanded = false
                    onDelete()
                },
            )
        }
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
        if (actionLabel != null && onAction != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                color = p.accent,
                modifier = Modifier.clickable(onClick = onAction),
            )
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
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = p.inkSecondary, modifier = Modifier.size(16.dp))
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
