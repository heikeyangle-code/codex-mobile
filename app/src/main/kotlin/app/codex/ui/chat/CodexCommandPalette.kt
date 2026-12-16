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
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.runtime.DisposableEffect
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
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveTokens
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.CodexTouchIconButton
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.ChevronRight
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
    val metaTag: String,
    val icon: ImageVector,
    val tintAccent: Boolean = false,
    val action: () -> Unit,
)

/**
 * Touch-First Mobile Search & Quick Actions Palette (Late-2026 Android M3 Expressive × Codex).
 *
 * Zero desktop keyboard badges (`⌘K` / `ESC`), >=48dp touch targets, live streaming
 * `thread/search/stream` + `thread/search/cancel`, and live `fuzzyFileSearch/sessionStart|Update|Stop`.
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
    val session by CodexChatController.shared.session.collectAsState()
    var query by remember { mutableStateOf("") }
    var scopeIdx by remember { mutableIntStateOf(0) } // 0=All, 1=Actions, 2=Threads, 3=Files

    val activeCwd = session.activeCwd ?: "/root/projects/default"
    DisposableEffect(activeCwd) {
        CodexChatController.shared.startFuzzySearchSession(listOf(activeCwd))
        onDispose {
            CodexChatController.shared.stopFuzzySearchSession()
            CodexSidebarController.shared.cancelActiveSearch()
        }
    }

    LaunchedEffect(query) {
        CodexChatController.shared.updateFuzzySearchSession(query)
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
                tr("Diff 审查工作台", "Diff Workbench"),
                tr("查看逐块代码变更、行内批注与提交", "Review hunks, line comments & commit"),
                "",
                Lucide.GitCompare,
                action = onOpenDiff,
            ),
            PaletteCommand(
                "files",
                tr("文件浏览器", "File Explorer"),
                tr("浏览源码与富文本预览", "Browse files & rich previews"),
                "",
                Lucide.FileCode2,
                action = onOpenFiles,
            ),
            PaletteCommand(
                "term",
                tr("工作区终端", "Workspace Terminal"),
                tr("交互式 PTY 与后台进程会话", "Interactive PTY & background processes"),
                "",
                Lucide.Terminal,
                action = onOpenTerminal,
            ),
            PaletteCommand(
                "browser",
                tr("内置预览浏览器", "Live Preview Browser"),
                tr("预览页面并截图批注", "Preview pages & annotate"),
                "",
                Lucide.Globe,
                action = onOpenBrowser,
            ),
            PaletteCommand(
                "settings",
                tr("设置、模型与账户", "Settings, Models & Account"),
                tr("模型路由、双通道与运行环境配置", "Models, providers & runtime settings"),
                "",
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
                it.metaTag.lowercase().contains(q)
        }
    }
    val liveFiles = remember(session.fuzzySearchMatches, fileSuggestions, q) {
        val source = if (session.fuzzySearchMatches.isNotEmpty()) session.fuzzySearchMatches else fileSuggestions
        if (q.isEmpty()) source.take(6) else source.take(16)
    }

    val panelShape = codexSquircle(CodexExpressiveTokens.SheetRadius)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (p.isDark) 0.62f else 0.34f))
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
                .clip(panelShape)
                .background(p.surfaceElevated)
                .border(0.75.dp, p.borderStrong.copy(alpha = 0.7f), panelShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Touch-first Search Bar + >=44dp Close button (zero desktop ⌘K badge!)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CodexDesktopSearchInput(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = tr("搜索对话、子代理、文件或操作…", "Search threads, subagents, files, or actions…"),
                    loading = sidebarUi.searching,
                    trailingHint = null,
                    modifier = Modifier.weight(1f),
                )
                CodexTouchIconButton(
                    icon = Lucide.X,
                    contentDescription = tr("关闭搜索", "Close search"),
                    tint = p.inkSecondary,
                    onClick = onDismiss,
                )
            }

            // Expressive Segmented Scope Bar
            CodexExpressiveSegmentBar(
                labels = listOf(
                    tr("全部", "All"),
                    tr("操作", "Actions"),
                    tr("对话", "Threads"),
                    tr("文件", "Files"),
                ),
                selectedIndex = scopeIdx,
                onSelect = { scopeIdx = it },
            )

            // Results List with >=48dp touch rows
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if ((scopeIdx == 0 || scopeIdx == 1) && filteredCommands.isNotEmpty()) {
                    item(key = "hdr_cmds") {
                        CodexSectionTitle(tr("快捷操作 (${filteredCommands.size})", "Quick Actions (${filteredCommands.size})"))
                    }
                    items(filteredCommands, key = { "cmd_${it.id}" }) { cmd ->
                        TouchPaletteRow(
                            icon = cmd.icon,
                            title = cmd.title,
                            subtitle = cmd.description,
                            trailingText = cmd.metaTag.ifBlank { null },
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
                        Spacer(Modifier.height(2.dp))
                        CodexSectionTitle(tr("对话与子代理 (${filteredThreads.size})", "Threads (${filteredThreads.size})"))
                    }
                    items(filteredThreads, key = { "chat_${it.first.id}" }) { (t, snippet) ->
                        TouchPaletteRow(
                            icon = if (t.isSubAgent) Lucide.Bot else Lucide.MessageSquare,
                            title = if (t.isSubAgent) t.formattedAgentLabel else resolveHumanThreadTitle(t.displayTitle, t.id),
                            subtitle = snippet.ifBlank { t.cwd.substringAfterLast('/').ifBlank { "workspace" } },
                            trailingText = if (t.isActive) tr("运行中", "Live") else t.gitInfo?.branch?.take(14),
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

                if ((scopeIdx == 0 || scopeIdx == 3) && liveFiles.isNotEmpty()) {
                    item(key = "hdr_files") {
                        Spacer(Modifier.height(2.dp))
                        CodexSectionTitle(tr("工作区文件 (${liveFiles.size})", "Workspace Files (${liveFiles.size})"))
                    }
                    items(liveFiles, key = { "file_${it.path}" }) { f ->
                        val name = f.fileName.ifBlank { f.path.substringAfterLast('/') }
                        TouchPaletteRow(
                            icon = Lucide.FileCode2,
                            title = name,
                            subtitle = f.path,
                            trailingText = tr("引用", "Attach"),
                            tintAccent = true,
                            onClick = {
                                onAttachFile(name, f.path)
                                onDismiss()
                            },
                        )
                    }
                }

                if (filteredCommands.isEmpty() && filteredThreads.isEmpty() && liveFiles.isEmpty()) {
                    item(key = "palette_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("未找到匹配的对话、文件或操作", "No matching threads, files, or actions"),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TouchPaletteRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailingText: String? = null,
    tintAccent: Boolean = false,
    statusDotColor: Color? = null,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .background(p.surface)
            .border(0.5.dp, p.borderLight, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(codexSquircle(10.dp))
                .background(if (tintAccent) p.accentSoft else p.surfaceWell),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (tintAccent) p.accent else p.inkSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (statusDotColor != null) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(statusDotColor))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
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
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Text(
                text = trailingText,
                style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                color = if (tintAccent) p.accent else p.inkMuted,
                maxLines = 1,
            )
        } else {
            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(15.dp))
        }
    }
}
