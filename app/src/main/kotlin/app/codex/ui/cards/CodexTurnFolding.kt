package app.codex.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.LocalRowToggleAnchor
import app.codex.core.render.RowHeightCache
import app.codex.protocol.AutoApprovalReviewInfo
import app.codex.protocol.ThreadItemType
import app.codex.protocol.ThreadRecord
import app.codex.protocol.TranscriptItem
import app.codex.ui.effects.CodexMorphStatusOrb
import app.codex.ui.effects.CodexOrbStatus
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.codexTextShimmer
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Lucide

/**
 * Aggregated file-change entry surfaced in Codex Desktop's always-visible `changed-files-card`.
 */
internal data class TurnChangedFile(
    val path: String,
    val kind: String,
    val added: Int,
    val removed: Int,
)

/**
 * Grouped chat feed entries matching Codex Desktop's turn rhythm:
 * - Intermediate reasoning/tool/command/search items fold cleanly into a single `ActivityGroup`
 *   once the turn settles (expanded live while running, auto-collapsed when done).
 * - Modified files from a turn surface in an always-visible `ChangedFilesSummary` right below
 *   the assistant's final message so collapsing activity never hides file edits.
 */
internal sealed interface ChatFeedEntry {
    val stableKey: String
    val contentType: String

    data class SingleItem(
        val item: TranscriptItem,
    ) : ChatFeedEntry {
        override val stableKey: String = item.id
        override val contentType: String = "single_${item.type.name}"
    }

    data class ActivityGroup(
        override val stableKey: String,
        val items: List<TranscriptItem>,
        val isLive: Boolean,
        val totalDurationMs: Long,
    ) : ChatFeedEntry {
        override val contentType: String = "activity_group"
    }

    data class ChangedFilesSummary(
        override val stableKey: String,
        val files: List<TurnChangedFile>,
        val totalAdded: Int,
        val totalRemoved: Int,
    ) : ChatFeedEntry {
        override val contentType: String = "changed_files_summary"
    }
}

private fun isFoldableActivityType(type: ThreadItemType): Boolean = when (type) {
    ThreadItemType.Reasoning,
    ThreadItemType.CommandExecution,
    ThreadItemType.FileChange,
    ThreadItemType.WebSearch,
    ThreadItemType.McpToolCall,
    ThreadItemType.DynamicToolCall,
    ThreadItemType.FunctionCallOutput,
    ThreadItemType.HookPrompt,
    ThreadItemType.CollabAgentToolCall,
    ThreadItemType.SubAgentActivity,
    ThreadItemType.ContextCompaction,
    -> true
    else -> false
}

/**
 * Groups consecutive intermediate tool/reasoning items into Codex Desktop Turn Activity Accordions
 * and appends a `ChangedFilesSummary` card after the assistant's reply whenever files were edited.
 */
internal fun buildCodexChatFeed(
    items: List<TranscriptItem>,
    turnInFlight: Boolean,
): List<ChatFeedEntry> {
    if (items.isEmpty()) return emptyList()
    val out = ArrayList<ChatFeedEntry>(items.size + 4)
    val buffer = ArrayList<TranscriptItem>()
    val pendingTurnFiles = LinkedHashMap<String, TurnChangedFile>()

    fun recordFileChanges(item: TranscriptItem) {
        if (item.type != ThreadItemType.FileChange) return
        if (item.fileChanges.isNotEmpty()) {
            item.fileChanges.forEach { fc ->
                val (add, rem) = countDiffLines(fc.diff)
                val existing = pendingTurnFiles[fc.path]
                pendingTurnFiles[fc.path] = if (existing == null) {
                    TurnChangedFile(path = fc.path, kind = fc.kind, added = add, removed = rem)
                } else {
                    existing.copy(added = existing.added + add, removed = existing.removed + rem)
                }
            }
        } else {
            item.filePaths.forEach { path ->
                if (!pendingTurnFiles.containsKey(path)) {
                    pendingTurnFiles[path] = TurnChangedFile(path = path, kind = "update", added = 0, removed = 0)
                }
            }
        }
    }

    fun flushBuffer(isTrailing: Boolean) {
        if (buffer.isEmpty()) return
        if (buffer.size == 1) {
            out.add(ChatFeedEntry.SingleItem(buffer[0]))
        } else {
            val anyInProgress = turnInFlight && buffer.any { !it.completed }
            val isLive = turnInFlight && (anyInProgress || isTrailing)
            val durationMs = computeGroupDurationMs(buffer)
            out.add(
                ChatFeedEntry.ActivityGroup(
                    // Anchor key strictly to the first item ID so adding steps 2..N never
                    // destroys the composable, resets expand state, or jumps LazyColumn scroll!
                    stableKey = "act_${buffer.first().id}",
                    items = buffer.toList(),
                    isLive = isLive,
                    totalDurationMs = durationMs,
                ),
            )
        }
        buffer.clear()
    }

    fun flushChangedFiles(anchorId: String) {
        if (pendingTurnFiles.isEmpty()) return
        val list = pendingTurnFiles.values.toList()
        out.add(
            ChatFeedEntry.ChangedFilesSummary(
                stableKey = "chg_$anchorId",
                files = list,
                totalAdded = list.sumOf { it.added },
                totalRemoved = list.sumOf { it.removed },
            ),
        )
        pendingTurnFiles.clear()
    }

    items.forEachIndexed { index, item ->
        if (item.type == ThreadItemType.UserMessage) {
            flushBuffer(isTrailing = false)
            flushChangedFiles(anchorId = "pre_${item.id}")
            out.add(ChatFeedEntry.SingleItem(item))
        } else if (isFoldableActivityType(item.type)) {
            recordFileChanges(item)
            buffer.add(item)
        } else {
            flushBuffer(isTrailing = false)
            out.add(ChatFeedEntry.SingleItem(item))
            if (item.type == ThreadItemType.AgentMessage && item.completed) {
                val nextIsUserOrEnd = index == items.lastIndex || items[index + 1].type == ThreadItemType.UserMessage
                if (nextIsUserOrEnd) {
                    flushChangedFiles(anchorId = item.id)
                }
            }
        }
    }

    flushBuffer(isTrailing = true)
    if (!turnInFlight) {
        flushChangedFiles(anchorId = "tail_${items.last().id}")
    }
    return out
}

private fun countDiffLines(diff: String): Pair<Int, Int> {
    if (diff.isBlank()) return 0 to 0
    var added = 0
    var removed = 0
    diff.lineSequence().forEach { line ->
        when {
            line.startsWith("+") && !line.startsWith("+++") -> added++
            line.startsWith("-") && !line.startsWith("---") -> removed++
        }
    }
    return added to removed
}

private fun computeGroupDurationMs(items: List<TranscriptItem>): Long {
    val minStart = items.mapNotNull { it.startedAtMs }.minOrNull()
    val maxEnd = items.mapNotNull { it.completedAtMs }.maxOrNull()
    if (minStart != null && maxEnd != null && maxEnd > minStart) {
        return maxEnd - minStart
    }
    return items.mapNotNull { it.computedDurationMs }.sum()
}

private fun formatActivityDuration(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return when {
        sec < 60L -> "${sec}s"
        else -> "${sec / 60L}m ${sec % 60L}s"
    }
}

/**
 * Codex Desktop–aligned Turn Activity Accordion:
 * - Expands automatically while live (`isLive = true`), auto-collapses smoothly once settled
 *   unless manually pinned open by the user.
 */
@Composable
internal fun TurnActivityAccordionCard(
    group: ChatFeedEntry.ActivityGroup,
    turnInFlight: Boolean = false,
    autoReviews: Map<String, AutoApprovalReviewInfo>,
    capabilities: CodexVisualCapabilities,
    speakingItemId: String?,
    threadId: String?,
    onOpenDiffWorkbench: () -> Unit,
    onOpenTerminalWorkbench: () -> Unit,
    onReuseInComposer: (String) -> Unit,
    onEditAndRevert: (turnId: String, originalText: String) -> Unit,
    onOpenFileAtLine: (path: String, line: Int?) -> Unit,
    onForkThread: (turnId: String?) -> Unit,
    onToggleReadAloud: (itemId: String, text: String) -> Unit,
    onApprovePlan: (planMarkdown: String) -> Unit,
    awaitingPlanItemId: String? = null,
    onStayInPlanMode: (() -> Unit)? = null,
    onSendPlanFeedback: ((String) -> Unit)? = null,
    onApproveGuardianDenied: (AutoApprovalReviewInfo) -> Unit,
    subAgentMeta: Map<String, ThreadRecord> = emptyMap(),
    onOpenSubAgentThread: (String) -> Unit,
    onQuickReply: (String) -> Unit,
) {
    val p = LocalCodexPalette.current
    val toggleAnchor = LocalRowToggleAnchor.current
    // 1:1 latest Codex Desktop (#46794): routine activity stays collapsed by default both while live and after completion.
    var expanded by rememberSaveable(group.stableKey) { mutableStateOf(false) }

    val latestStepPreview = remember(group.items) {
        val last = group.items.lastOrNull() ?: return@remember null
        when (last.type) {
            ThreadItemType.CommandExecution -> last.command?.trim()?.lineSequence()?.firstOrNull()?.take(68)
            ThreadItemType.FileChange -> last.filePaths.firstOrNull()?.substringAfterLast('/')
            ThreadItemType.WebSearch -> last.webSearchAction?.query?.take(68) ?: last.summary.take(68)
            ThreadItemType.McpToolCall, ThreadItemType.DynamicToolCall ->
                listOfNotNull(last.serverName, last.toolName).joinToString(" · ").take(68)
            ThreadItemType.Reasoning -> last.summary.trim().lineSequence().firstOrNull()?.replace("**", "")?.take(68)
            else -> last.summary.trim().lineSequence().firstOrNull()?.take(68)
        }?.takeIf { it.isNotBlank() }
    }

    val cmdCount = remember(group.items) { group.items.count { it.type == ThreadItemType.CommandExecution } }
    val editCount = remember(group.items) { group.items.count { it.type == ThreadItemType.FileChange } }
    val searchCount = remember(group.items) { group.items.count { it.type == ThreadItemType.WebSearch } }
    val toolCount = remember(group.items) {
        group.items.count {
            it.type == ThreadItemType.McpToolCall ||
                it.type == ThreadItemType.DynamicToolCall ||
                it.type == ThreadItemType.CollabAgentToolCall ||
                it.type == ThreadItemType.SubAgentActivity
        }
    }

    val summaryTitle = when {
        group.isLive -> tr("执行中 · ${group.items.size} 步", "Working · ${group.items.size} steps")
        group.totalDurationMs >= 1000L -> tr(
            "已执行 ${formatActivityDuration(group.totalDurationMs)} · ${group.items.size} 步",
            "Worked for ${formatActivityDuration(group.totalDurationMs)} · ${group.items.size} steps",
        )
        else -> tr("已完成 ${group.items.size} 个步骤", "Completed ${group.items.size} steps")
    }

    val breakdown = remember(cmdCount, editCount, searchCount, toolCount) {
        buildList {
            if (cmdCount > 0) add(tr("$cmdCount 命令", "$cmdCount cmd"))
            if (editCount > 0) add(tr("$editCount 编辑", "$editCount edit"))
            if (searchCount > 0) add(tr("$searchCount 搜索", "$searchCount search"))
            if (toolCount > 0) add(tr("$toolCount 工具", "$toolCount tool"))
        }.joinToString(" · ")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(codexSquircle(CodexRadii.Button))
                .background(if (expanded) p.surfaceWell.copy(alpha = 0.55f) else androidx.compose.ui.graphics.Color.Transparent)
                .clickable {
                    toggleAnchor?.invoke()
                    RowHeightCache.shared.evict(group.stableKey)
                    expanded = !expanded
                }
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (group.isLive) {
                CodexMorphStatusOrb(
                    status = CodexOrbStatus.Thinking,
                    capabilities = capabilities,
                    size = 7.dp,
                )
            }
            Text(
                text = summaryTitle,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (group.isLive) FontWeight.SemiBold else FontWeight.Medium,
                    fontSize = 12.5.sp,
                ),
                color = if (group.isLive) p.ink else p.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.codexTextShimmer(
                    active = group.isLive,
                    capabilities = capabilities,
                    isDark = p.isDark,
                ),
            )
            if (breakdown.isNotEmpty()) {
                Text(
                    text = breakdown,
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Icon(
                imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = p.inkMuted,
                modifier = Modifier.size(14.dp),
            )
        }

        if (!expanded && group.isLive && !latestStepPreview.isNullOrBlank()) {
            Text(
                text = latestStepPreview,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp, top = 1.dp, bottom = 2.dp),
            )
        }

        if (expanded) {
            val railColor = p.borderStrong
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 7.dp, top = 2.dp, bottom = 4.dp)
                    .drawBehind {
                        drawLine(
                            color = railColor,
                            start = Offset(1.dp.toPx(), 4.dp.toPx()),
                            end = Offset(1.dp.toPx(), size.height - 4.dp.toPx()),
                            strokeWidth = 1.5.dp.toPx(),
                        )
                    }
                    .padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                group.items.forEach { item ->
                    key(item.id) {
                        CodexTranscriptCard(
                            item = item,
                            turnInFlight = turnInFlight && group.isLive,
                            autoReview = autoReviews[item.id],
                            capabilities = capabilities,
                            speakingItemId = speakingItemId,
                            threadId = threadId,
                            onOpenDiffWorkbench = onOpenDiffWorkbench,
                            onOpenTerminalWorkbench = onOpenTerminalWorkbench,
                            onReuseInComposer = onReuseInComposer,
                            onEditAndRevert = onEditAndRevert,
                            onOpenFileAtLine = onOpenFileAtLine,
                            onForkThread = onForkThread,
                            onToggleReadAloud = onToggleReadAloud,
                            onApprovePlan = onApprovePlan,
                            awaitingPlanItemId = awaitingPlanItemId,
                            onStayInPlanMode = onStayInPlanMode,
                            onSendPlanFeedback = onSendPlanFeedback,
                            onApproveGuardianDenied = onApproveGuardianDenied,
                            subAgentMeta = subAgentMeta,
                            onOpenSubAgentThread = onOpenSubAgentThread,
                            onQuickReply = onQuickReply,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Official Codex Desktop `changed-files-card`:
 * Stays visible directly beneath the assistant's reply even when turn activity is collapsed,
 * giving instant visibility into every modified file with `+A -D` stats and 1-tap Diff jump.
 */
@Composable
internal fun ChangedFilesSummaryCard(
    summary: ChatFeedEntry.ChangedFilesSummary,
    onOpenDiffWorkbench: () -> Unit,
    onOpenFileAtLine: (path: String, line: Int?) -> Unit,
) {
    val p = LocalCodexPalette.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var expanded by rememberSaveable(summary.stableKey) { mutableStateOf(false) }
    val shape = codexSquircle(CodexRadii.Card)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(p.surface)
            .border(0.75.dp, p.border, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    toggleAnchor?.invoke()
                    RowHeightCache.shared.evict(summary.stableKey)
                    expanded = !expanded
                }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Lucide.GitCompare,
                contentDescription = null,
                tint = p.accent,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = tr(
                    "已修改 ${summary.files.size} 个文件",
                    if (summary.files.size == 1) "Edited 1 file" else "Edited ${summary.files.size} files",
                ),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (summary.totalAdded > 0 || summary.totalRemoved > 0) {
                Text(
                    text = "+${summary.totalAdded}",
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = p.diffAddedFg,
                )
                Text(
                    text = "-${summary.totalRemoved}",
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = p.diffRemovedFg,
                )
            }
            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Pill))
                    .background(p.accentSoft)
                    .clickable(onClick = onOpenDiffWorkbench)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = tr("查看差异", "View diff"),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                    color = p.accent,
                )
            }
            Icon(
                imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = p.inkMuted,
                modifier = Modifier.size(14.dp),
            )
        }

        if (expanded) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = p.borderLight)
                summary.files.forEachIndexed { idx, file ->
                    if (idx > 0) HorizontalDivider(color = p.borderLight.copy(alpha = 0.6f))
                    val badge = when (file.kind.lowercase()) {
                        "add", "added", "create" -> "A" to p.diffAddedFg
                        "delete", "deleted", "remove" -> "D" to p.diffRemovedFg
                        else -> "M" to p.accent
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenFileAtLine(file.path, null) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.FileCode2,
                            contentDescription = null,
                            tint = badge.second,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = file.path,
                            style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (file.added > 0) {
                            Text(
                                text = "+${file.added}",
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.diffAddedFg,
                            )
                        }
                        if (file.removed > 0) {
                            Text(
                                text = "-${file.removed}",
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.diffRemovedFg,
                            )
                        }
                        Text(
                            text = badge.first,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = badge.second,
                        )
                    }
                }
            }
        }
    }
}
