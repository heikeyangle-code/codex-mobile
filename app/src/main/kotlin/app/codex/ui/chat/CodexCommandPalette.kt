package app.codex.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.FuzzyFileSearchResult
import app.codex.protocol.ThreadRecord
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexGlassSurface
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.MessageSquareDashed
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Target
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import dev.chrisbanes.haze.HazeState

private data class PaletteCommand(
    val id: String,
    val title: String,
    val description: String,
    val badge: String,
    val icon: ImageVector,
    val tintAccent: Boolean = false,
    val action: () -> Unit,
)

/**
 * 1:1 Codex Desktop Spotlight Command Palette (`⌘K` + `⌘P`).
 *
 * Custom-drawn floating obsidian/paper liquid-glass frame with top specular rim,
 * live streaming `thread/search/stream`, fuzzy workspace file search, and quick actions
 * including `/agents`, `/subagents`, `/side`, `/goal`, `/plan`, `/review`, `/compact`, and Workbench.
 */
@Composable
fun CodexCommandPaletteOverlay(
    threads: List<ThreadRecord>,
    fileSuggestions: List<FuzzyFileSearchResult>,
    hazeState: HazeState?,
    capabilities: CodexVisualCapabilities,
    onSelectThread: (String) -> Unit,
    onAttachFile: (String, String) -> Unit,
    onNewThread: () -> Unit,
    onStartReview: () -> Unit,
    onCompact: () -> Unit,
    onOpenDiff: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val sidebarUi by CodexSidebarController.shared.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var scopeIdx by remember { mutableIntStateOf(0) } // 0=All, 1=Commands, 2=Chats, 3=Files

    LaunchedEffect(query) {
        CodexChatController.shared.searchFilesForMention(ctx, query)
        CodexSidebarController.shared.searchGlobal(query)
    }

    val commands = remember(p) {
        listOf(
            PaletteCommand(
                "new",
                tr("新建对话", "New Thread"),
                tr("在当前工作区开启全新任务", "Start a fresh task in workspace"),
                "/new",
                Lucide.MessageSquarePlus,
                tintAccent = true,
                action = onNewThread,
            ),
            PaletteCommand(
                "subagents",
                tr("子代理切换器", "Subagents Switcher"),
                tr("查看或切换当前线程派生的子代理", "Inspect & switch active subagents"),
                "/subagents",
                Lucide.Bot,
                tintAccent = true,
                action = { CodexChatController.shared.requestAgentsCenter(initialTab = 0) },
            ),
            PaletteCommand(
                "agents",
                tr("代理指挥中心", "Agent Command Center"),
                tr("全局任务与多代理运行状态总览", "Global multi-agent task overview"),
                "/agents",
                Lucide.Bot,
                action = { CodexChatController.shared.requestAgentsCenter(initialTab = 1) },
            ),
            PaletteCommand(
                "side",
                tr("旁路提问", "Side Chat"),
                tr("独立隔离上下文提问，不打断主线程", "Ask a side question without interrupting"),
                "/side",
                Lucide.MessageSquareDashed,
                action = { CodexChatController.shared.requestSideChat() },
            ),
            PaletteCommand(
                "goal",
                tr("设定长时目标", "Set / Edit Goal"),
                tr("配置持续自主运行目标与计时条", "Configure autonomous goal tracker"),
                "/goal",
                Lucide.Target,
                action = { CodexChatController.shared.requestGoalEditor() },
            ),
            PaletteCommand(
                "review",
                tr("代码审查未提交变更", "Review Uncommitted Changes"),
                tr("对工作区改动产出优先级审查意见", "Run prioritized code review on diff"),
                "/review",
                Lucide.Sparkles,
                action = onStartReview,
            ),
            PaletteCommand(
                "compact",
                tr("压缩会话上下文", "Compact Context"),
                tr("释放上下文窗口 Token 配额", "Summarize history to free tokens"),
                "/compact",
                Lucide.ListChecks,
                action = onCompact,
            ),
            PaletteCommand(
                "diff",
                tr("打开 Diff 审查工作台", "Open Diff Workbench"),
                tr("查看逐块代码变更、行内批注与提交", "Review hunks, line comments & commit"),
                "Diff",
                Lucide.GitCompare,
                action = onOpenDiff,
            ),
            PaletteCommand(
                "files",
                tr("打开文件浏览器", "Open File Explorer"),
                tr("浏览源码与富文本预览", "Browse files & rich previews"),
                "Files",
                Lucide.FileCode2,
                action = onOpenFiles,
            ),
            PaletteCommand(
                "term",
                tr("打开内置终端", "Open Terminal"),
                tr("交互式工作区终端会话", "Interactive workspace terminal"),
                "Term",
                Lucide.Terminal,
                action = onOpenTerminal,
            ),
            PaletteCommand(
                "browser",
                tr("打开内置浏览器", "Open Browser & Annotate"),
                tr("预览页面并截图批注", "Preview pages & annotate"),
                "Web",
                Lucide.Globe,
                action = onOpenBrowser,
            ),
            PaletteCommand(
                "settings",
                tr("设置、模型与账户", "Settings, Models & Account"),
                tr("模型路由、双通道与运行环境配置", "Models, providers & runtime settings"),
                "Prefs",
                Lucide.Settings,
                action = onOpenSettings,
            ),
        )
    }

    val q = query.trim().lowercase()
    val filteredThreads = remember(threads, sidebarUi.searchResults, q) {
        if (q.isEmpty()) {
            threads.take(6).map { it to "" }
        } else if (sidebarUi.searchResults.isNotEmpty()) {
            sidebarUi.searchResults.take(15).map { it.thread to it.snippet }
        } else {
            threads.filter {
                it.displayTitle.lowercase().contains(q) ||
                    it.formattedAgentLabel.lowercase().contains(q)
            }.take(12).map { it to "" }
        }
    }
    val filteredCommands = remember(commands, q) {
        if (q.isEmpty()) commands
        else commands.filter {
            it.title.lowercase().contains(q) ||
                it.description.lowercase().contains(q) ||
                it.badge.lowercase().contains(q)
        }
    }
    val filteredFiles = remember(fileSuggestions, q) {
        if (q.isEmpty()) fileSuggestions.take(6) else fileSuggestions.take(12)
    }

    val panelShape = codexSquircle(20.dp)
    val rimColor = if (p.isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.09f)
    val topGlow = if (p.isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.6f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (p.isDark) 0.64f else 0.36f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .statusBarsPadding()
            .imePadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .codexGlassSurface(
                    hazeState = hazeState,
                    capabilities = capabilities,
                    radius = 20.dp,
                    tintColor = p.surfaceElevated.copy(alpha = 0.96f),
                    opaqueFallbackColor = p.surfaceElevated,
                    isDark = p.isDark,
                )
                .border(0.75.dp, rimColor, panelShape)
                .drawBehind {
                    drawLine(
                        brush = Brush.horizontalGradient(listOf(Color.Transparent, topGlow, Color.Transparent)),
                        start = Offset(size.width * 0.1f, 1.dp.toPx()),
                        end = Offset(size.width * 0.9f, 1.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Spotlight Search Bar + Close Pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CodexDesktopSearchInput(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = tr("搜索命令、对话、子代理或工作区文件…", "Search commands, chats, subagents, or files…"),
                    loading = sidebarUi.searching,
                    trailingHint = "⌘K",
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(codexSquircle(10.dp))
                        .background(p.surfaceWell)
                        .border(0.5.dp, p.borderLight, codexSquircle(10.dp))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.X, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                }
            }

            // Custom Segmented Scope Track
            CodexDesktopSegmentedControl(
                labels = listOf(
                    tr("全部", "All"),
                    tr("命令", "Commands"),
                    tr("对话", "Threads"),
                    tr("文件", "Files"),
                ),
                selectedIndex = scopeIdx,
                onSelect = { scopeIdx = it },
            )

            // Results List
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if ((scopeIdx == 0 || scopeIdx == 1) && filteredCommands.isNotEmpty()) {
                    item(key = "hdr_cmds") {
                        CodexDesktopSectionHeader(
                            title = tr("快捷命令", "QUICK ACTIONS"),
                            count = filteredCommands.size,
                        )
                    }
                    items(filteredCommands, key = { "cmd_${it.id}" }) { cmd ->
                        PaletteActionRow(
                            icon = cmd.icon,
                            title = cmd.title,
                            subtitle = cmd.description,
                            badge = cmd.badge,
                            tintAccent = cmd.tintAccent,
                            onClick = {
                                onDismiss()
                                cmd.action()
                            },
                        )
                    }
                }

                if ((scopeIdx == 0 || scopeIdx == 2) && filteredThreads.isNotEmpty()) {
                    item(key = "hdr_chats") {
                        Spacer(Modifier.height(4.dp))
                        CodexDesktopSectionHeader(
                            title = tr("最近对话", "THREADS"),
                            count = filteredThreads.size,
                        )
                    }
                    items(filteredThreads, key = { "chat_${it.first.id}" }) { (t, snippet) ->
                        PaletteActionRow(
                            icon = if (t.isSubAgent) Lucide.Bot else Lucide.MessageSquare,
                            title = if (t.isSubAgent) t.formattedAgentLabel else resolveHumanThreadTitle(t.displayTitle, t.id),
                            subtitle = snippet.ifBlank { t.cwd.substringAfterLast('/').ifBlank { "workspace" } },
                            badge = if (t.isActive) tr("运行中", "Live") else t.gitInfo?.branch?.take(14).orEmpty(),
                            tintAccent = t.isActive,
                            statusDotColor = when {
                                t.isWaitingForUser -> p.warning
                                t.isActive -> p.success
                                else -> null
                            },
                            onClick = {
                                onDismiss()
                                onSelectThread(t.id)
                            },
                        )
                    }
                }

                if ((scopeIdx == 0 || scopeIdx == 3) && filteredFiles.isNotEmpty()) {
                    item(key = "hdr_files") {
                        Spacer(Modifier.height(4.dp))
                        CodexDesktopSectionHeader(
                            title = tr("工作区文件", "WORKSPACE FILES"),
                            count = filteredFiles.size,
                        )
                    }
                    items(filteredFiles, key = { "file_${it.path}" }) { f ->
                        val name = f.fileName.ifBlank { f.path.substringAfterLast('/') }
                        val ext = name.substringAfterLast('.', "").uppercase().take(4)
                        PaletteActionRow(
                            icon = Lucide.FileCode2,
                            title = name,
                            subtitle = f.path,
                            badge = if (ext.isNotEmpty() && ext != name.uppercase()) ext else "FILE",
                            onClick = {
                                onAttachFile(name, f.path)
                                onDismiss()
                            },
                        )
                    }
                }

                if (filteredCommands.isEmpty() && filteredThreads.isEmpty() && filteredFiles.isEmpty()) {
                    item(key = "palette_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("未找到匹配的命令、对话或文件", "No matching commands, threads, or files"),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                }
            }

            // Desktop-style subtle footer hint bar
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(p.borderLight),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = tr("点按即执行或跳转 · 支持实时全文检索", "Tap to run or jump · Live full-text search"),
                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                    color = p.inkMuted,
                )
                CodexDesktopKbdBadge(text = "ESC")
            }
        }
    }
}

@Composable
private fun PaletteActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badge: String,
    tintAccent: Boolean = false,
    statusDotColor: Color? = null,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(11.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surface.copy(alpha = if (p.isDark) 0.72f else 0.9f))
            .border(0.5.dp, p.borderLight, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(codexSquircle(8.dp))
                .background(if (tintAccent) p.accentSoft else p.surfaceWell),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (tintAccent) p.accent else p.inkSecondary,
                modifier = Modifier.size(14.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (statusDotColor != null) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(statusDotColor))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (badge.isNotBlank()) {
            CodexDesktopKbdBadge(text = badge, accent = tintAccent)
        }
    }
}
