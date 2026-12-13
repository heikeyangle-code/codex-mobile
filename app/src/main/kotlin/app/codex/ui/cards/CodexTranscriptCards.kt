package app.codex.ui.cards

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.Ansi
import app.codex.core.render.CodexMarkdownText
import app.codex.core.render.DiffLineKind
import app.codex.core.render.DiffParser
import app.codex.protocol.AutoApprovalReviewInfo
import app.codex.protocol.ThreadItemType
import app.codex.protocol.TranscriptItem
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.codexTextShimmer
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.GitFork
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.VolumeX
import com.composables.icons.lucide.Wrench
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Renders all 19 upstream `ThreadItemPayload` variants in 1:1 Codex editorial style.
 * Strictly avoids `BoxWithConstraints` / `SubcomposeLayout` for 120Hz LazyColumn stability.
 */
@Composable
fun CodexTranscriptCard(
    item: TranscriptItem,
    autoReview: AutoApprovalReviewInfo?,
    capabilities: CodexVisualCapabilities,
    speakingItemId: String?,
    onOpenDiffWorkbench: () -> Unit,
    onOpenTerminalWorkbench: () -> Unit,
    onReuseInComposer: (String) -> Unit,
    onForkThread: () -> Unit,
    onToggleReadAloud: (String, String) -> Unit,
) {
    when (item.type) {
        ThreadItemType.UserMessage -> UserMessageRow(
            item = item,
            onReuseInComposer = onReuseInComposer,
            onForkThread = onForkThread,
        )

        ThreadItemType.AgentMessage -> AgentMessageRow(
            item = item,
            isSpeaking = speakingItemId == item.id,
            onToggleReadAloud = { onToggleReadAloud(item.id, item.text) },
            onForkThread = onForkThread,
        )

        ThreadItemType.Reasoning -> ReasoningAccordionCard(
            item = item,
            capabilities = capabilities,
        )

        ThreadItemType.CommandExecution -> CommandExecutionCard(
            item = item,
            autoReview = autoReview,
            capabilities = capabilities,
            onOpenTerminal = onOpenTerminalWorkbench,
        )

        ThreadItemType.FileChange -> FileChangeCard(
            item = item,
            autoReview = autoReview,
            onOpenDiff = onOpenDiffWorkbench,
        )

        ThreadItemType.Plan -> PlanCard(item = item)

        ThreadItemType.McpToolCall -> ToolExecutionAccordion(
            icon = Lucide.Plug,
            title = listOfNotNull(item.serverName, item.toolName).joinToString(" / ")
                .ifBlank { tr("MCP 工具调用", "MCP Tool Call") },
            subtitle = item.status,
            body = buildString {
                if (item.progressNotes.isNotEmpty()) {
                    appendLine(item.progressNotes.joinToString("\n"))
                }
                if (item.text.isNotBlank()) append(item.text)
            }.trim(),
            inProgress = !item.completed,
            capabilities = capabilities,
            accent = LocalCodexPalette.current.accent,
        )

        ThreadItemType.DynamicToolCall,
        ThreadItemType.FunctionCallOutput -> ToolExecutionAccordion(
            icon = Lucide.Wrench,
            title = item.toolName ?: tr("工具调用", "Tool Call"),
            subtitle = item.status,
            body = item.text,
            inProgress = !item.completed,
            capabilities = capabilities,
            accent = LocalCodexPalette.current.info,
        )

        ThreadItemType.CollabAgentToolCall,
        ThreadItemType.SubAgentActivity -> SubAgentCard(
            item = item,
            capabilities = capabilities,
        )

        ThreadItemType.WebSearch -> ToolExecutionAccordion(
            icon = Lucide.Globe,
            title = tr("联网检索", "Web Search"),
            subtitle = item.text.take(72),
            body = item.text,
            inProgress = !item.completed,
            capabilities = capabilities,
            accent = LocalCodexPalette.current.accent,
        )

        ThreadItemType.ImageView,
        ThreadItemType.ImageGeneration -> CompactNoticePill(
            icon = Lucide.Image,
            label = if (item.type == ThreadItemType.ImageGeneration) {
                tr("已生成图像", "Generated image")
            } else {
                tr("已查看图像", "Viewed image")
            },
            detail = item.text.take(80),
            accent = LocalCodexPalette.current.accent,
        )

        ThreadItemType.Sleep -> CompactNoticePill(
            icon = Lucide.Moon,
            label = tr("Persistent 休眠等待中 (0 tok)", "Persistent resting (0 tok)"),
            detail = item.text,
            accent = LocalCodexPalette.current.info,
        )

        ThreadItemType.EnteredReviewMode,
        ThreadItemType.ExitedReviewMode -> CompactNoticePill(
            icon = Lucide.Sparkles,
            label = if (item.type == ThreadItemType.EnteredReviewMode) {
                tr("进入代码审查模式", "Entered Code Review")
            } else {
                tr("完成代码审查", "Completed Code Review")
            },
            detail = item.text.take(96),
            accent = LocalCodexPalette.current.warning,
        )

        ThreadItemType.ContextCompaction -> CompactNoticePill(
            icon = Lucide.Sparkles,
            label = tr("会话上下文已自动压缩", "Context compacted"),
            detail = "",
            accent = LocalCodexPalette.current.inkSecondary,
        )

        ThreadItemType.HookPrompt -> ToolExecutionAccordion(
            icon = Lucide.Sparkles,
            title = tr("Hook 提示", "Hook Prompt"),
            subtitle = item.status,
            body = item.text,
            inProgress = !item.completed,
            capabilities = capabilities,
            accent = LocalCodexPalette.current.info,
        )

        ThreadItemType.Unknown -> ToolExecutionAccordion(
            icon = Lucide.Wrench,
            title = item.rawPayload["type"]?.jsonPrimitive?.contentOrNull ?: tr("事件项", "Event"),
            subtitle = item.status,
            body = item.text.ifBlank { item.rawPayload.toString().take(400) },
            inProgress = !item.completed,
            capabilities = capabilities,
            accent = LocalCodexPalette.current.inkSecondary,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UserMessageRow(
    item: TranscriptItem,
    onReuseInComposer: (String) -> Unit,
    onForkThread: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
    val shape = codexSquircle(CodexRadii.Card)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .clip(shape)
                    .background(p.surfaceDock, shape)
                    .border(0.75.dp, p.border, shape)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { showMenu = true },
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = item.text.ifBlank { tr("[附件消息]", "[Attachment]") },
                        style = MaterialTheme.typography.bodyLarge,
                        color = p.ink,
                    )
                }
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                containerColor = p.surfaceElevated,
            ) {
                DropdownMenuItem(
                    text = { Text(tr("复制内容", "Copy"), color = p.ink) },
                    leadingIcon = { Icon(Lucide.Copy, null, tint = p.inkSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        copyText(ctx, item.text)
                        showMenu = false
                    },
                )
                DropdownMenuItem(
                    text = { Text(tr("填入输入框重发", "Edit / Reuse"), color = p.ink) },
                    leadingIcon = { Icon(Lucide.Sparkles, null, tint = p.inkSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onReuseInComposer(item.text)
                        showMenu = false
                    },
                )
                DropdownMenuItem(
                    text = { Text(tr("从此处分叉对话", "Fork Thread"), color = p.ink) },
                    leadingIcon = { Icon(Lucide.GitFork, null, tint = p.inkSecondary, modifier = Modifier.size(16.dp)) },
                    onClick = {
                        onForkThread()
                        showMenu = false
                    },
                )
            }
        }
    }
}

@Composable
private fun AgentMessageRow(
    item: TranscriptItem,
    isSpeaking: Boolean,
    onToggleReadAloud: () -> Unit,
    onForkThread: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        CodexMarkdownText(
            markdown = item.text,
            streaming = !item.completed,
            modifier = Modifier.fillMaxWidth(),
        )
        if (item.completed && item.text.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallGhostAction(
                    icon = if (copied) Lucide.Check else Lucide.Copy,
                    label = if (copied) tr("已复制", "Copied") else tr("复制", "Copy"),
                    tint = if (copied) p.success else p.inkMuted,
                    onClick = {
                        copyText(ctx, item.text)
                        copied = true
                    },
                )
                SmallGhostAction(
                    icon = if (isSpeaking) Lucide.VolumeX else Lucide.Volume2,
                    label = if (isSpeaking) tr("停止朗读", "Stop") else tr("朗读", "Read aloud"),
                    tint = if (isSpeaking) p.accent else p.inkMuted,
                    onClick = onToggleReadAloud,
                )
                SmallGhostAction(
                    icon = Lucide.GitFork,
                    label = tr("分叉", "Fork"),
                    tint = p.inkMuted,
                    onClick = onForkThread,
                )
            }
        }
    }
}

@Composable
private fun ReasoningAccordionCard(
    item: TranscriptItem,
    capabilities: CodexVisualCapabilities,
) {
    val p = LocalCodexPalette.current
    var expanded by remember(item.id) { mutableStateOf(false) }
    val streaming = !item.completed
    val headerLabel = when {
        streaming -> tr("思考中…", "Thinking…")
        item.durationMs != null && item.durationMs!! > 0L ->
            tr("思考耗时 ${formatDuration(item.durationMs!!)}", "Thought for ${formatDuration(item.durationMs!!)}")
        else -> tr("思考过程", "Reasoning")
    }
    val detailText = buildString {
        if (item.summary.isNotBlank()) appendLine(item.summary.trim())
        if (item.text.isNotBlank()) append(item.text.trim())
    }.trim()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(codexSquircle(CodexRadii.Button))
                .clickable(enabled = detailText.isNotEmpty()) { expanded = !expanded }
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Lucide.Brain,
                contentDescription = null,
                tint = if (streaming) p.accent else p.inkMuted,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = headerLabel,
                style = MaterialTheme.typography.labelMedium,
                color = if (streaming) p.ink else p.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .codexTextShimmer(active = streaming, capabilities = capabilities, isDark = p.isDark),
            )
            if (detailText.isNotEmpty()) {
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = p.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        AnimatedVisibility(visible = expanded && detailText.isNotEmpty()) {
            SelectionContainer {
                Text(
                    text = detailText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.reasoning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 4.dp, bottom = 6.dp)
                        .border(0.75.dp, p.borderLight, codexSquircle(CodexRadii.Code))
                        .background(p.reasoningSoft, codexSquircle(CodexRadii.Code))
                        .padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun CommandExecutionCard(
    item: TranscriptItem,
    autoReview: AutoApprovalReviewInfo?,
    capabilities: CodexVisualCapabilities,
    onOpenTerminal: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var expanded by remember(item.id) { mutableStateOf(!item.completed) }
    val cleanOutput = remember(item.text) { Ansi.strip(item.text).trimEnd() }
    val shape = codexSquircle(CodexRadii.Panel)
    val exitCode = item.exitCode
    val isSuccess = exitCode == null || exitCode == 0

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(shape)
            .background(p.surfaceWell, shape)
            .border(0.75.dp, p.border, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Lucide.Terminal,
                contentDescription = null,
                tint = if (!item.completed) p.accent else if (isSuccess) p.success else p.danger,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = item.command?.let { "$ $it" } ?: tr("执行命令", "Ran command"),
                style = CodexTabularMonoStyle,
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .codexTextShimmer(active = !item.completed, capabilities = capabilities, isDark = p.isDark),
            )
            if (autoReview != null) {
                Spacer(Modifier.width(6.dp))
                GuardianPill(autoReview)
            }
            if (item.durationMs != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = formatDuration(item.durationMs!!),
                    style = CodexTabularMonoStyle,
                    color = p.inkMuted,
                )
            }
            if (exitCode != null) {
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(if (isSuccess) p.successSoft else p.dangerSoft)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = if (isSuccess) "0" else "$exitCode",
                        style = CodexTabularMonoStyle,
                        color = if (isSuccess) p.success else p.danger,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = p.inkMuted,
                modifier = Modifier.size(14.dp),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.codeBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (!item.cwd.isNullOrBlank()) {
                    Text(
                        text = item.cwd!!,
                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                if (cleanOutput.isNotEmpty()) {
                    SelectionContainer {
                        Text(
                            text = cleanOutput.takeLast(6000),
                            style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                            color = p.inkSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallGhostAction(
                        icon = Lucide.Copy,
                        label = tr("复制输出", "Copy"),
                        tint = p.inkMuted,
                        onClick = { copyText(ctx, cleanOutput.ifBlank { item.command.orEmpty() }) },
                    )
                    SmallGhostAction(
                        icon = Lucide.Terminal,
                        label = tr("打开终端", "Terminal"),
                        tint = p.accent,
                        onClick = onOpenTerminal,
                    )
                }
            }
        }
    }
}

@Composable
private fun FileChangeCard(
    item: TranscriptItem,
    autoReview: AutoApprovalReviewInfo?,
    onOpenDiff: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var expanded by remember(item.id) { mutableStateOf(false) }
    val rawDiff = remember(item.text, item.rawPayload) {
        item.text.ifBlank { extractPatchDiff(item.rawPayload) }
    }
    val hunks = remember(rawDiff) { DiffParser.parse(rawDiff) }
    val stats = remember(hunks) {
        var add = 0
        var rem = 0
        for (h in hunks) {
            for (l in h.lines) {
                if (l.kind == DiffLineKind.Added) add++
                if (l.kind == DiffLineKind.Removed) rem++
            }
        }
        add to rem
    }
    val files = item.filePaths.ifEmpty { listOf(tr("文件变更", "File change")) }
    val shape = codexSquircle(CodexRadii.Panel)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(shape)
            .background(p.surface, shape)
            .border(0.75.dp, p.border, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Lucide.FileCode2,
                contentDescription = null,
                tint = p.accent,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (files.size == 1) files.first().substringAfterLast('/')
                    else tr("修改了 ${files.size} 个文件", "Changed ${files.size} files"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (files.size == 1 && files.first().contains('/')) {
                    Text(
                        text = files.first(),
                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (autoReview != null) {
                GuardianPill(autoReview)
                Spacer(Modifier.width(6.dp))
            }
            if (stats.first > 0 || stats.second > 0) {
                Text(
                    text = "+${stats.first}",
                    style = CodexTabularMonoStyle,
                    color = p.diffAddedFg,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "-${stats.second}",
                    style = CodexTabularMonoStyle,
                    color = p.diffRemovedFg,
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = tr("审查", "Review"),
                style = MaterialTheme.typography.labelMedium,
                color = p.accent,
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(p.accentSoft)
                    .clickable(onClick = onOpenDiff)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.codeBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                if (files.size > 1) {
                    files.forEach { path ->
                        Text(
                            text = path,
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.inkSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenDiff)
                                .padding(vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (hunks.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        hunks.take(4).forEach { hunk ->
                            Text(
                                text = hunk.header,
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                color = p.accentIcon,
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                            hunk.lines.take(36).forEach { line ->
                                val bg = when (line.kind) {
                                    DiffLineKind.Added -> p.diffAddedBg
                                    DiffLineKind.Removed -> p.diffRemovedBg
                                    else -> Color.Transparent
                                }
                                val fg = when (line.kind) {
                                    DiffLineKind.Added -> p.diffAddedFg
                                    DiffLineKind.Removed -> p.diffRemovedFg
                                    else -> p.inkSecondary
                                }
                                val prefix = when (line.kind) {
                                    DiffLineKind.Added -> "+"
                                    DiffLineKind.Removed -> "-"
                                    else -> " "
                                }
                                Text(
                                    text = "$prefix${line.text}",
                                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                    color = fg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(bg)
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanCard(item: TranscriptItem) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(p.surface, shape)
            .border(0.75.dp, p.accent.copy(alpha = 0.35f), shape)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.ListChecks, null, tint = p.accent, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                text = tr("执行计划", "Implementation Plan"),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = p.ink,
            )
        }
        Spacer(Modifier.height(8.dp))
        CodexMarkdownText(
            markdown = item.text,
            streaming = !item.completed,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SubAgentCard(
    item: TranscriptItem,
    capabilities: CodexVisualCapabilities,
) {
    val p = LocalCodexPalette.current
    ToolExecutionAccordion(
        icon = Lucide.Bot,
        title = item.toolName?.takeIf { it.isNotBlank() } ?: tr("并发子代理", "Subagent Activity"),
        subtitle = if (!item.completed) tr("运行中…", "Working…") else item.status,
        body = item.text,
        inProgress = !item.completed,
        capabilities = capabilities,
        accent = p.info,
    )
}

@Composable
private fun ToolExecutionAccordion(
    icon: ImageVector,
    title: String,
    subtitle: String,
    body: String,
    inProgress: Boolean,
    capabilities: CodexVisualCapabilities,
    accent: Color,
) {
    val p = LocalCodexPalette.current
    var expanded by remember { mutableStateOf(false) }
    val shape = codexSquircle(CodexRadii.Panel)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(shape)
            .background(p.surfaceWell, shape)
            .border(0.75.dp, p.borderLight, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = body.isNotBlank()) { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .codexTextShimmer(active = inProgress, capabilities = capabilities, isDark = p.isDark),
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = subtitle,
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (body.isNotBlank()) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = p.inkMuted,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        AnimatedVisibility(visible = expanded && body.isNotBlank()) {
            SelectionContainer {
                Text(
                    text = body.take(4000),
                    style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                    color = p.inkSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.codeBg)
                        .padding(10.dp),
                )
            }
        }
    }
}

@Composable
private fun CompactNoticePill(
    icon: ImageVector,
    label: String,
    detail: String,
    accent: Color,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(codexSquircle(CodexRadii.Button))
            .background(p.surfaceWell)
            .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Button))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = p.inkSecondary,
        )
        if (detail.isNotBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = detail,
                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                color = p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun GuardianPill(info: AutoApprovalReviewInfo) {
    val p = LocalCodexPalette.current
    val isHighRisk = info.riskLevel.equals("high", ignoreCase = true)
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (isHighRisk) p.warningSoft else p.successSoft)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Lucide.ShieldCheck,
            contentDescription = null,
            tint = if (isHighRisk) p.warning else p.success,
            modifier = Modifier.size(11.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = info.riskLevel ?: info.status,
            style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
            color = if (isHighRisk) p.warning else p.success,
        )
    }
}

@Composable
private fun SmallGhostAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(codexSquircle(CodexRadii.Button))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp), color = tint)
    }
}

private fun extractPatchDiff(raw: JsonObject): String {
    val changes = raw["changes"] as? JsonArray ?: return ""
    return buildString {
        for (c in changes) {
            val obj = c as? JsonObject ?: continue
            val diff = obj["diff"]?.jsonPrimitive?.contentOrNull
                ?: obj["patch"]?.jsonPrimitive?.contentOrNull
            if (!diff.isNullOrBlank()) appendLine(diff)
        }
    }.trim()
}

private fun formatDuration(ms: Long): String {
    val totalSec = ms / 1000L
    if (totalSec < 60L) return "${totalSec}s"
    val mins = totalSec / 60L
    val remSec = totalSec % 60L
    return "${mins}m ${remSec}s"
}

private fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Codex", text))
}
