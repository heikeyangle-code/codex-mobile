package app.codex.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.CodexSessionState
import app.codex.protocol.ThreadItemType
import app.codex.ui.effects.CodexMorphStatusOrb
import app.codex.ui.effects.CodexOrbStatus
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveSheet
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.CodexTouchIconButton
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowUpRight
import com.composables.icons.lucide.BellOff
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Square

private enum class OverviewFilter { All, NeedsYou, Working, Ready, Inactive }

/**
 * 1:1 Codex CLI & Desktop Subagents Switcher (`/subagents`) + Agent Command Center (`/agents`),
 * styled with Late-2026 Android Expressive touch surfaces (`>=44dp` hitboxes) and `thread/unsubscribe`.
 */
@Composable
fun CodexAgentsCenterSheet(
    session: CodexSessionState,
    ui: CodexChatController.ChatUiState,
    initialTab: Int,
    capabilities: CodexVisualCapabilities,
    onSelectThread: (String) -> Unit,
    onInterruptSubAgent: (String) -> Unit,
    onRefreshSubAgents: (String) -> Unit,
    onUnsubscribeSubAgent: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    var overviewFilter by remember { mutableStateOf(OverviewFilter.All) }

    val rootThreadId = session.activeParentThreadId?.takeIf { it.isNotBlank() } ?: session.activeThreadId
    val indexedSubAgents = remember(ui.subAgentsByRoot, rootThreadId) {
        if (rootThreadId.isNullOrBlank()) emptyList() else ui.subAgentsByRoot[rootThreadId].orEmpty()
    }

    val observedOnlyIds = remember(session.items, indexedSubAgents) {
        val indexedIds = indexedSubAgents.mapTo(HashSet()) { it.id }
        val discovered = linkedSetOf<String>()
        session.items.forEach { item ->
            if (item.type == ThreadItemType.CollabAgentToolCall || item.type == ThreadItemType.SubAgentActivity) {
                item.subAgentThreadId?.takeIf { it.isNotBlank() && it !in indexedIds }?.let { discovered.add(it) }
                item.subAgentReceiverIds.forEach { id -> if (id.isNotBlank() && id !in indexedIds) discovered.add(id) }
                item.agentStates.forEach { st -> if (st.agentId.isNotBlank() && st.agentId !in indexedIds) discovered.add(st.agentId) }
            }
        }
        discovered.toList()
    }

    val totalSubAgents = indexedSubAgents.size + observedOnlyIds.size
    val runningSubAgents = indexedSubAgents.count { it.isActive }

    CodexExpressiveSheet(
        title = if (selectedTab == 0) tr("子代理切换器", "Subagents") else tr("代理指挥中心", "Agent Command Center"),
        subtitle = if (selectedTab == 0) {
            tr("共 $totalSubAgents 个子代理 · $runningSubAgents 运行中", "$totalSubAgents subagents · $runningSubAgents running")
        } else {
            tr("全局任务与多代理状态总览", "Cross-thread agent overview")
        },
        onDismiss = onDismiss,
        headerTrailing = {
            if (selectedTab == 0 && !rootThreadId.isNullOrBlank()) {
                CodexTouchIconButton(
                    icon = Lucide.RefreshCw,
                    contentDescription = tr("刷新", "Refresh"),
                    tint = p.inkSecondary,
                    enabled = !ui.loadingSubAgents,
                    onClick = { onRefreshSubAgents(rootThreadId) },
                )
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        CodexExpressiveSegmentBar(
            labels = listOf(
                tr("当前子代理 ($totalSubAgents)", "Subagents ($totalSubAgents)"),
                tr("指挥中心 (${ui.threads.size})", "Command Center (${ui.threads.size})"),
            ),
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
        )

        Spacer(Modifier.height(10.dp))

        if (selectedTab == 0) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!rootThreadId.isNullOrBlank()) {
                    val isOnRoot = session.activeThreadId == rootThreadId
                    val rootRecord = ui.threads.firstOrNull { it.id == rootThreadId }
                    item(key = "hdr_root") {
                        CodexDesktopSectionHeader(title = tr("主线程", "ROOT THREAD"))
                    }
                    item(key = "root_thread") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(if (isOnRoot) p.accentSoft else p.surface)
                                .border(
                                    width = 0.6.dp,
                                    color = if (isOnRoot) p.accent.copy(alpha = 0.5f) else p.borderLight,
                                    shape = codexSquircle(12.dp),
                                )
                                .clickable {
                                    onSelectThread(rootThreadId)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (isOnRoot && session.turnInFlight) p.success else p.accent),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Main [default]",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = p.ink,
                                )
                                val rootTitle = rootRecord?.displayTitle
                                    ?: if (isOnRoot) session.activeThreadName else null
                                if (!rootTitle.isNullOrBlank()) {
                                    Text(
                                        text = rootTitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (isOnRoot) {
                                Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            } else {
                                Text(
                                    text = tr("返回主线程", "Return"),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = p.accent,
                                )
                            }
                        }
                    }
                }

                item(key = "hdr_children") {
                    Spacer(Modifier.height(4.dp))
                    CodexSectionTitle(
                        title = tr("派生子代理 ($totalSubAgents)", "Spawned Subagents ($totalSubAgents)"),
                    )
                }

                if (indexedSubAgents.isEmpty() && observedOnlyIds.isEmpty()) {
                    item(key = "no_subagents") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(p.surfaceWell.copy(alpha = 0.6f))
                                .border(0.5.dp, p.borderLight, codexSquircle(12.dp))
                                .padding(vertical = 26.dp, horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (ui.loadingSubAgents) {
                                    tr("正在同步子代理列表…", "Syncing subagent tree…")
                                } else {
                                    tr("当前线程暂未派生子代理", "No subagents spawned in this thread yet")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                } else {
                    items(indexedSubAgents, key = { "sub_${it.id}" }) { sub ->
                        val isSelected = sub.id == session.activeThreadId
                        val running = sub.isActive || session.threadStatusByThread[sub.id].equals("active", ignoreCase = true)
                        val waiting = sub.isWaitingForUser
                        val statusLabel = when {
                            waiting -> tr("待审批", "Needs input")
                            running -> tr("运行中", "Running")
                            sub.archived -> tr("已关闭", "Closed")
                            else -> tr("已完成", "Completed")
                        }
                        val statusColor = when {
                            waiting -> p.warning
                            running -> p.success
                            sub.archived -> p.inkMuted
                            else -> p.info
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(if (isSelected) p.accentSoft else p.surface)
                                .border(
                                    width = 0.6.dp,
                                    color = if (isSelected) p.accent.copy(alpha = 0.5f) else p.borderLight,
                                    shape = codexSquircle(12.dp),
                                )
                                .clickable {
                                    onSelectThread(sub.id)
                                    onDismiss()
                                }
                                .padding(horizontal = 11.dp, vertical = 9.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Lucide.CornerDownRight, null, tint = p.inkMuted, modifier = Modifier.size(13.dp))
                            if (running) {
                                CodexMorphStatusOrb(
                                    status = CodexOrbStatus.Thinking,
                                    capabilities = capabilities,
                                    size = 8.dp,
                                )
                            } else {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.formattedAgentLabel,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOfNotNull(
                                    sub.model?.takeIf { it.isNotBlank() }?.let { formatShortModelName(it) },
                                    sub.reasoningEffort?.name?.lowercase(),
                                    sub.preview.lineSequence().firstOrNull { it.isNotBlank() }?.take(48),
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                        color = p.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(codexSquircle(6.dp))
                                    .background(statusColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.5.dp),
                            ) {
                                Text(
                                    text = statusLabel,
                                    style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                                    color = statusColor,
                                )
                            }
                            if (running) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(codexSquircle(9.dp))
                                        .background(p.danger.copy(alpha = 0.14f))
                                        .border(0.5.dp, p.danger.copy(alpha = 0.35f), codexSquircle(9.dp))
                                        .clickable { onInterruptSubAgent(sub.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Lucide.Square, tr("中断", "Interrupt"), tint = p.danger, modifier = Modifier.size(12.dp))
                                }
                            } else if (onUnsubscribeSubAgent != null && !isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(codexSquircle(9.dp))
                                        .background(p.surfaceWell)
                                        .border(0.5.dp, p.borderLight, codexSquircle(9.dp))
                                        .clickable { onUnsubscribeSubAgent(sub.id) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Lucide.BellOff, tr("取消订阅", "Unsubscribe"), tint = p.inkSecondary, modifier = Modifier.size(13.dp))
                                }
                            } else {
                                Icon(Lucide.ArrowUpRight, null, tint = p.inkMuted, modifier = Modifier.size(14.dp))
                            }
                        }
                    }

                    items(observedOnlyIds, key = { "obs_$it" }) { id ->
                        val cached = ui.subAgentMetaById[id]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(p.surface)
                                .border(0.5.dp, p.borderLight, codexSquircle(12.dp))
                                .clickable {
                                    onSelectThread(id)
                                    onDismiss()
                                }
                                .padding(horizontal = 11.dp, vertical = 9.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Lucide.CornerDownRight, null, tint = p.inkMuted, modifier = Modifier.size(13.dp))
                            Box(Modifier.size(7.dp).clip(CircleShape).background(p.info))
                            Text(
                                text = cached?.formattedAgentLabel ?: id.take(16),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Lucide.ArrowUpRight, null, tint = p.accent, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }
        } else {
            val classified = remember(ui.threads, session.pendingRequests, session.readStateByThread, session.threadStatusByThread, session.activeThreadId, session.turnInFlight) {
                ui.threads.map { t ->
                    val waiting = t.isWaitingForUser || session.pendingRequests.any { req ->
                        req.params?.toString()?.contains(t.id) == true
                    }
                    val working = t.isActive ||
                        session.threadStatusByThread[t.id].equals("active", ignoreCase = true) ||
                        (t.id == session.activeThreadId && session.turnInFlight)
                    val unread = session.readStateByThread[t.id]?.hasUnread == true
                    val bucket = when {
                        waiting -> OverviewFilter.NeedsYou
                        working -> OverviewFilter.Working
                        unread -> OverviewFilter.Ready
                        else -> OverviewFilter.Inactive
                    }
                    t to bucket
                }.sortedWith(
                    compareBy<Pair<app.codex.protocol.ThreadRecord, OverviewFilter>> { (_, bucket) ->
                        when (bucket) {
                            OverviewFilter.NeedsYou -> 0
                            OverviewFilter.Working -> 1
                            OverviewFilter.Ready -> 2
                            else -> 3
                        }
                    }.thenByDescending { (t, _) -> t.recencyAt ?: t.updatedAt },
                )
            }

            val counts = remember(classified) {
                mapOf(
                    OverviewFilter.All to classified.size,
                    OverviewFilter.NeedsYou to classified.count { it.second == OverviewFilter.NeedsYou },
                    OverviewFilter.Working to classified.count { it.second == OverviewFilter.Working },
                    OverviewFilter.Ready to classified.count { it.second == OverviewFilter.Ready },
                    OverviewFilter.Inactive to classified.count { it.second == OverviewFilter.Inactive },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val chips = listOf(
                    OverviewFilter.All to tr("全部", "All"),
                    OverviewFilter.NeedsYou to tr("待处理", "Needs you"),
                    OverviewFilter.Working to tr("工作中", "Working"),
                    OverviewFilter.Ready to tr("就绪", "Ready"),
                    OverviewFilter.Inactive to tr("空闲", "Inactive"),
                )
                chips.forEach { (flt, title) ->
                    val active = overviewFilter == flt
                    val c = counts[flt] ?: 0
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Pill))
                            .background(if (active) p.ctaBg else p.surfaceWell)
                            .border(0.5.dp, if (active) p.ctaBg else p.borderLight, codexSquircle(CodexRadii.Pill))
                            .clickable { overviewFilter = flt }
                            .padding(horizontal = 10.dp, vertical = 5.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal),
                            color = if (active) p.ctaInk else p.inkSecondary,
                        )
                        Text(
                            text = c.toString(),
                            style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                            color = if (active) p.ctaInk.copy(alpha = 0.85f) else p.inkMuted,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val filtered = remember(classified, overviewFilter) {
                if (overviewFilter == OverviewFilter.All) classified
                else classified.filter { it.second == overviewFilter }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (filtered.isEmpty()) {
                    item(key = "empty_overview") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(p.surfaceWell.copy(alpha = 0.6f))
                                .padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("当前筛选下暂无任务", "No tasks in this filter"),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                } else {
                    items(filtered, key = { "ov_${it.first.id}" }) { (t, bucket) ->
                        val (label, dotColor) = when (bucket) {
                            OverviewFilter.NeedsYou -> tr("待审批", "Needs input") to p.warning
                            OverviewFilter.Working -> tr("工作中", "Working") to p.success
                            OverviewFilter.Ready -> tr("未读", "Ready") to p.accent
                            else -> tr("空闲", "Inactive") to p.inkMuted
                        }
                        val childCount = ui.subAgentsByRoot[t.id]?.size ?: 0
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(if (t.id == session.activeThreadId) p.accentSoft else p.surface)
                                .border(
                                    0.5.dp,
                                    if (t.id == session.activeThreadId) p.accent.copy(alpha = 0.45f) else p.borderLight,
                                    codexSquircle(12.dp),
                                )
                                .clickable {
                                    onSelectThread(t.id)
                                    onDismiss()
                                }
                                .padding(horizontal = 11.dp, vertical = 9.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (t.isSubAgent) t.formattedAgentLabel else t.displayTitle,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = listOfNotNull(
                                    t.cwd.substringAfterLast('/').takeIf { it.isNotBlank() },
                                    t.model?.takeIf { it.isNotBlank() }?.let { formatShortModelName(it) },
                                    if (childCount > 0) tr("$childCount 子代理", "$childCount subagents") else null,
                                    formatCompactAgentAge(t.recencyAt ?: t.updatedAt),
                                ).joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                        color = p.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(codexSquircle(6.dp))
                                    .background(dotColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.5.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                                    color = dotColor,
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

private fun formatCompactAgentAge(epochSec: Long): String? {
    if (epochSec <= 0L) return null
    val nowSec = System.currentTimeMillis() / 1000L
    val diff = (nowSec - epochSec).coerceAtLeast(0L)
    return when {
        diff < 60L -> tr("刚刚", "now")
        diff < 3600L -> "${diff / 60L}m"
        diff < 86400L -> "${diff / 3600L}h"
        else -> "${diff / 86400L}d"
    }
}
