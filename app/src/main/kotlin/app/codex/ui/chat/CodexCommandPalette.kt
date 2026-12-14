package app.codex.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.FuzzyFileSearchResult
import app.codex.protocol.ThreadRecord
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexGlassSurface
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import dev.chrisbanes.haze.HazeState

private enum class PaletteScope { All, Chats, Files, Commands }

private data class PaletteCommand(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val action: () -> Unit,
)

/**
 * Full-screen liquid glass Command Palette (⌘K + ⌘P unified) powered by live streaming
 * `thread/search/stream` and fuzzy file search. Zero boxy `OutlinedTextField`.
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
    var scope by remember { mutableStateOf(PaletteScope.All) }

    LaunchedEffect(query) {
        CodexChatController.shared.searchFilesForMention(ctx, query)
        CodexSidebarController.shared.searchGlobal(query)
    }

    val commands = remember(p) {
        listOf(
            PaletteCommand("new", tr("新建对话", "New Thread"), "/new", Lucide.MessageSquarePlus, onNewThread),
            PaletteCommand("review", tr("代码审查未提交变更", "Review Uncommitted Changes"), "/review", Lucide.Sparkles, onStartReview),
            PaletteCommand("compact", tr("压缩会话上下文", "Compact Context"), "/compact", Lucide.ListChecks, onCompact),
            PaletteCommand("diff", tr("打开 Diff 审查", "Open Diff Review"), "Workbench", Lucide.GitCompare, onOpenDiff),
            PaletteCommand("files", tr("打开文件浏览器", "Open File Explorer"), "Workbench", Lucide.FileCode2, onOpenFiles),
            PaletteCommand("term", tr("打开终端", "Open Terminal"), "Workbench", Lucide.Terminal, onOpenTerminal),
            PaletteCommand("browser", tr("打开内置浏览器", "Open Browser & Annotate"), "Workbench", Lucide.Globe, onOpenBrowser),
            PaletteCommand("settings", tr("设置、模型与账户", "Settings, Models & Account"), "Settings", Lucide.Settings, onOpenSettings),
        )
    }

    val q = query.trim().lowercase()
    val filteredThreads = remember(threads, sidebarUi.searchResults, q) {
        if (q.isEmpty()) {
            threads.take(8).map { it to "" }
        } else if (sidebarUi.searchResults.isNotEmpty()) {
            sidebarUi.searchResults.take(15).map { it.thread to it.snippet }
        } else {
            threads.filter { it.displayTitle.lowercase().contains(q) }.take(12).map { it to "" }
        }
    }
    val filteredCommands = remember(commands, q) {
        if (q.isEmpty()) commands
        else commands.filter { it.title.lowercase().contains(q) || it.subtitle.lowercase().contains(q) }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg.copy(alpha = capabilities.scrimAlpha.coerceAtLeast(0.74f)))
            .clickable(onClick = onDismiss)
            .statusBarsPadding()
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .codexGlassSurface(
                    hazeState = hazeState,
                    capabilities = capabilities,
                    radius = CodexRadii.Dock,
                    tintColor = p.surfaceElevated.copy(alpha = 0.94f),
                    opaqueFallbackColor = p.surfaceElevated,
                    isDark = p.isDark,
                )
                .clickable(enabled = false) {}
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sidebarUi.searching) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.8.dp, color = p.accent)
                } else {
                    Icon(Lucide.Search, null, tint = p.accent, modifier = Modifier.size(17.dp))
                }
                CodexInsetField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = tr("搜索对话、文件或执行命令…", "Search chats, files, or commands…"),
                    monospace = false,
                    clearable = true,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Lucide.X, null, tint = p.inkSecondary, modifier = Modifier.size(17.dp))
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val tabs = listOf(
                    PaletteScope.All to tr("全部", "All"),
                    PaletteScope.Chats to tr("对话", "Chats"),
                    PaletteScope.Files to tr("文件", "Files"),
                    PaletteScope.Commands to tr("命令", "Commands"),
                )
                tabs.forEach { (tab, label) ->
                    val active = scope == tab
                    Box(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Pill))
                            .background(if (active) p.accentSoft else p.surfaceWell)
                            .border(0.5.dp, if (active) p.accent else p.border, codexSquircle(CodexRadii.Pill))
                            .clickable { scope = tab }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = if (active) p.accent else p.inkSecondary)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (scope == PaletteScope.All || scope == PaletteScope.Commands) {
                    items(filteredCommands, key = { "cmd_${it.id}" }) { cmd ->
                        PaletteRow(
                            icon = cmd.icon,
                            title = cmd.title,
                            snippet = "",
                            meta = cmd.subtitle,
                            onClick = {
                                onDismiss()
                                cmd.action()
                            },
                        )
                    }
                }
                if (scope == PaletteScope.All || scope == PaletteScope.Chats) {
                    items(filteredThreads, key = { "chat_${it.first.id}" }) { (t, snippet) ->
                        PaletteRow(
                            icon = Lucide.MessageSquare,
                            title = t.displayTitle,
                            snippet = snippet,
                            meta = t.cwd.substringAfterLast('/').ifBlank { "thread" },
                            onClick = {
                                onDismiss()
                                onSelectThread(t.id)
                            },
                        )
                    }
                }
                if (scope == PaletteScope.All || scope == PaletteScope.Files) {
                    items(fileSuggestions.take(10), key = { "file_${it.path}" }) { f ->
                        PaletteRow(
                            icon = Lucide.FileCode2,
                            title = f.fileName.ifBlank { f.path.substringAfterLast('/') },
                            snippet = "",
                            meta = f.path,
                            onClick = {
                                onAttachFile(f.fileName.ifBlank { f.path.substringAfterLast('/') }, f.path)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteRow(
    icon: ImageVector,
    title: String,
    snippet: String,
    meta: String,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(codexSquircle(CodexRadii.Button))
            .background(p.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (snippet.isNotBlank()) {
                Text(
                    text = snippet,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = meta,
            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
            color = p.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
