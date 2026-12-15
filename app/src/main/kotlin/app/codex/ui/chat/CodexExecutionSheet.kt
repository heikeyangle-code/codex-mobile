package app.codex.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.runtime.GuestCommandLine
import app.codex.core.runtime.PersistentProcessSpawner
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxEnvironment
import app.codex.protocol.CodexSessionState
import app.codex.protocol.ThreadSearchOccurrence
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSegmentedTrack
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.FormBanner
import app.codex.ui.models.LabeledField
import app.codex.ui.models.ModelsCard
import app.codex.ui.models.ModelsCardPadding
import app.codex.ui.models.ModelsDivider
import app.codex.ui.models.ModelsPageHorizontal
import app.codex.ui.models.ModelsSectionLabel
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.models.TagPill
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Clean Codex Desktop Workspace & Thread Control Sheet triggered from the Top Dynamic Capsule:
 * - Tab 0: Thread (Code Review, Compact, Thread Memory Read/Toggle, Search in Thread)
 * - Tab 1: Git (Branches, Checkout/Create, Worktrees)
 * - Tab 2: Processes (Background Terminals list/kill/clean)
 * - Tab 3: Remote Daemon (Mode B/C WebSocket connect/reconnect)
 *
 * Dual-OS runtime switching lives cleanly inside Settings rather than cluttering this sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodexExecutionSheet(
    session: CodexSessionState,
    hostStatus: CodexAppServerHost.HostStatus,
    runtimeState: CodexRuntimeController.RuntimeUiState,
    onReconnectLocal: () -> Unit,
    onConnectRemote: (String, String) -> Unit,
    onStartReview: () -> Unit,
    onCompact: () -> Unit,
    onRenameThread: (String) -> Unit = {},
    onForkThread: () -> Unit = {},
    onSwitchWorkspaceCwd: (String) -> Unit = {},
    onOpenNewThreadInCwd: (String) -> Unit,
    onOpenRuntimeSettings: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val chatUi by CodexChatController.shared.ui.collectAsState()

    var tab by remember { mutableIntStateOf(0) }
    var remoteUrl by remember { mutableStateOf("ws://192.168.1.10:8765") }
    var remoteToken by remember { mutableStateOf("") }

    // In-thread search occurrences (`thread/searchOccurrences`)
    var threadSearchQuery by remember { mutableStateOf("") }
    var threadOccurrences by remember { mutableStateOf<List<ThreadSearchOccurrence>>(emptyList()) }
    var threadSearching by remember { mutableStateOf(false) }

    // Git branch & worktree state
    var branches by remember { mutableStateOf<List<String>>(emptyList()) }
    var currentBranch by remember { mutableStateOf("") }
    var worktrees by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var newBranchName by remember { mutableStateOf("") }
    var gitNotice by remember { mutableStateOf<String?>(null) }
    var gitBusy by remember { mutableStateOf(false) }

    // Background terminals state
    var bgTerminals by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    val cwd = session.activeCwd ?: "/root/projects/default"

    suspend fun runGit(cmd: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = RuntimePreferences.get(ctx)
            val system = prefs.selectedSystem
            val engine = prefs.selectedEngine
            val paths = RuntimePaths(
                filesDir = ctx.filesDir,
                nativeLibDir = File(ctx.applicationInfo.nativeLibraryDir),
                systemOverride = system,
            )
            val layout = paths.layoutFor(system)
            val hostDir = layout.guestToHost(cwd)?.takeIf { it.isDirectory }
                ?: File(layout.hostProjectsRoot, "default").apply { mkdirs() }
            val builder = when (system) {
                GuestSystem.Termux -> TermuxEnvironment.configureProcessBuilder(
                    ProcessBuilder(TermuxEnvironment.buildShellCommand(paths.termux, cmd)),
                    paths = paths.termux,
                    cwd = hostDir,
                )
                GuestSystem.Ubuntu -> {
                    val argv = GuestCommandLine.build(paths, engine, cmd, cwd, null)
                    ProcessBuilder(argv).apply {
                        directory(GuestCommandLine.hostCwd(paths, engine).apply { mkdirs() })
                        environment().putAll(GuestCommandLine.environment(paths, engine))
                    }
                }
            }
            builder.redirectErrorStream(true)
            val proc = PersistentProcessSpawner.start(builder)
            val out = proc.inputStream.bufferedReader().use { it.readText() }
            val code = proc.waitFor()
            code to out.trim()
        }.getOrElse { -1 to (it.message ?: "exec failed") }
    }

    fun refreshGit() {
        scope.launch {
            gitBusy = true
            val (_, cur) = runGit("git rev-parse --abbrev-ref HEAD 2>/dev/null || true")
            currentBranch = cur.lines().firstOrNull().orEmpty()
            val (_, brOut) = runGit("git branch --format='%(refname:short)' 2>/dev/null || true")
            branches = brOut.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val (_, wtOut) = runGit("git worktree list --porcelain 2>/dev/null || true")
            val parsedWt = mutableListOf<Pair<String, String>>()
            var wtPath = ""
            var wtBranch = ""
            wtOut.lines().forEach { line ->
                when {
                    line.startsWith("worktree ") -> {
                        if (wtPath.isNotEmpty()) parsedWt += wtPath to wtBranch
                        wtPath = line.removePrefix("worktree ").trim()
                        wtBranch = ""
                    }
                    line.startsWith("branch ") -> wtBranch = line.removePrefix("branch refs/heads/").trim()
                }
            }
            if (wtPath.isNotEmpty()) parsedWt += wtPath to wtBranch
            worktrees = parsedWt
            gitBusy = false
        }
    }

    fun refreshBgTerminals() {
        val tid = session.activeThreadId ?: return
        val client = CodexAppServerHost.shared.client ?: return
        scope.launch {
            runCatching { client.workflow.backgroundTerminalsList(tid) }.onSuccess { list ->
                bgTerminals = list.map { t ->
                    val stats = buildList {
                        t.osPid?.let { add("pid $it") }
                        t.rssKb?.let { add("${it / 1024} MB") }
                        t.cpuPercent?.let { add("%.1f%%".format(it)) }
                    }.joinToString(" · ")
                    val desc = listOf(t.command.ifBlank { t.processId }, stats.ifBlank { t.status })
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    t.processId to desc
                }
            }
        }
    }

    LaunchedEffect(tab) {
        if (tab == 0 && session.activeThreadId != null) CodexChatController.shared.loadThreadMemory()
        if (tab == 1) refreshGit()
        if (tab == 2) refreshBgTerminals()
    }

    CodexDesktopSheet(
        onDismiss = onDismiss,
        maxHeightFraction = 0.92f,
        showHeader = false,
        contentPaddingHorizontal = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.84f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ModelsPageHorizontal),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = resolveHumanThreadTitle(
                            rawName = session.activeThreadName,
                            threadId = session.activeThreadId,
                            items = session.items,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(cwd, style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(p.surfaceWell)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.X, tr("关闭", "Close"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                }
            }

            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(horizontal = ModelsPageHorizontal)) {
                CodexSegmentedTrack(
                    options = listOf(
                        tr("线程", "Thread"),
                        tr("Git", "Git"),
                        tr("进程", "Processes"),
                        tr("远程", "Remote"),
                    ),
                    selectedIndex = tab,
                    onSelect = { tab = it },
                )
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    0 -> {
                        item(key = "thread_actions") {
                            var renameDraft by remember(session.activeThreadName, session.activeThreadId) {
                                mutableStateOf(
                                    session.activeThreadName
                                        ?.takeIf { !isRawUuidLike(it, session.activeThreadId) }
                                        .orEmpty(),
                                )
                            }
                            var cwdDraft by remember(cwd) { mutableStateOf(cwd) }
                            ModelsCard {
                                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text(tr("线程操作", "Thread Actions"), style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SecondaryAction(
                                            text = tr("代码审查", "Code Review"),
                                            modifier = Modifier.weight(1f),
                                            onClick = onStartReview,
                                        )
                                        SecondaryAction(
                                            text = tr("压缩上下文", "Compact"),
                                            modifier = Modifier.weight(1f),
                                            onClick = onCompact,
                                        )
                                        SecondaryAction(
                                            text = tr("分叉对话", "Fork"),
                                            modifier = Modifier.weight(1f),
                                            onClick = onForkThread,
                                        )
                                    }
                                    if (session.activeThreadId != null) {
                                        ModelsDivider()
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            CodexInsetField(
                                                value = renameDraft,
                                                onValueChange = { renameDraft = it },
                                                placeholder = tr("重命名当前对话…", "Rename active thread…"),
                                                monospace = false,
                                                clearable = true,
                                                modifier = Modifier.weight(1f),
                                            )
                                            FormActionChip(
                                                label = tr("重命名", "Rename"),
                                                accent = true,
                                                enabled = renameDraft.isNotBlank(),
                                                onClick = { onRenameThread(renameDraft.trim()) },
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            CodexInsetField(
                                                value = cwdDraft,
                                                onValueChange = { cwdDraft = it },
                                                placeholder = tr("工作目录路径…", "Workspace directory…"),
                                                clearable = true,
                                                modifier = Modifier.weight(1f),
                                            )
                                            FormActionChip(
                                                label = tr("切换目录", "Set CWD"),
                                                enabled = cwdDraft.isNotBlank() && cwdDraft.trim() != cwd,
                                                onClick = { onSwitchWorkspaceCwd(cwdDraft.trim()) },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Thread Memory card (`thread/memory/read` + `thread/memoryMode/set`)
                        item(key = "mem_hdr") {
                            ModelsSectionLabel(
                                text = tr("线程记忆", "Thread Memory"),
                                trailing = {
                                    FormActionChip(
                                        label = tr("刷新", "Refresh"),
                                        icon = Lucide.RefreshCw,
                                        onClick = { CodexChatController.shared.loadThreadMemory() },
                                    )
                                },
                            )
                        }
                        item(key = "mem_card") {
                            ModelsCard {
                                Column {
                                    ModelsToggleRow(
                                        title = tr("允许记忆整合", "Memory Consolidation"),
                                        supporting = tr("允许 Codex 将本线程的结论纳入长期记忆", "Allow Codex to consolidate this thread into memory"),
                                        checked = chatUi.threadMemoryEnabled,
                                        onCheckedChange = { CodexChatController.shared.setThreadMemoryEnabled(it) },
                                    )
                                    val summary = chatUi.threadMemorySummary
                                    if (!summary.isNullOrBlank()) {
                                        ModelsDivider(startIndent = ModelsCardPadding)
                                        Row(
                                            modifier = Modifier.padding(ModelsCardPadding),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Lucide.BookOpen, null, tint = p.inkMuted, modifier = Modifier.size(14.dp))
                                            Text(
                                                text = summary,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = p.inkSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // In-thread Search (`thread/searchOccurrences`)
                        item(key = "search_hdr") {
                            ModelsSectionLabel(tr("线程内检索", "Search in Thread"))
                        }
                        item(key = "search_card") {
                            ModelsCard {
                                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CodexInsetField(
                                            value = threadSearchQuery,
                                            onValueChange = { threadSearchQuery = it },
                                            placeholder = tr("检索当前对话中的关键词…", "Find occurrences in this thread…"),
                                            monospace = false,
                                            clearable = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        FormActionChip(
                                            label = tr("搜索", "Find"),
                                            icon = Lucide.Search,
                                            accent = true,
                                            loading = threadSearching,
                                            enabled = threadSearchQuery.isNotBlank() && session.activeThreadId != null,
                                            onClick = {
                                                val tid = session.activeThreadId ?: return@FormActionChip
                                                val client = CodexAppServerHost.shared.client ?: return@FormActionChip
                                                scope.launch {
                                                    threadSearching = true
                                                    threadOccurrences = runCatching {
                                                        client.threads.searchOccurrences(tid, threadSearchQuery.trim(), limit = 20)
                                                    }.getOrDefault(emptyList())
                                                    threadSearching = false
                                                }
                                            },
                                        )
                                    }
                                    threadOccurrences.take(8).forEachIndexed { idx, occ ->
                                        if (idx > 0) ModelsDivider()
                                        Text(
                                            text = occ.snippet.ifBlank { occ.itemId },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }

                        // Quiet link to Settings for runtime configuration
                        item(key = "runtime_link") {
                            ModelsCard(onClick = onOpenRuntimeSettings) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(ModelsCardPadding),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Lucide.Settings, null, tint = p.inkSecondary, modifier = Modifier.size(16.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(tr("运行环境与引擎设置", "Runtime & Engine Settings"), style = MaterialTheme.typography.bodyMedium, color = p.ink)
                                        Text(
                                            text = if (hostStatus is CodexAppServerHost.HostStatus.Connected && hostStatus.isRemote) {
                                                tr("当前连接远程主机", "Connected to Remote Daemon")
                                            } else {
                                                tr("在设置中管理本机运行环境、重启与修复", "Manage local runtime, restart & repair in Settings")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        // Git Branch & Worktrees
                        gitNotice?.let { msg ->
                            item(key = "git_notice") {
                                FormBanner(
                                    text = msg,
                                    tone = p.accent,
                                    icon = Lucide.GitBranch,
                                    onDismiss = { gitNotice = null },
                                    modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                                )
                            }
                        }
                        item(key = "git_branch_hdr") {
                            ModelsSectionLabel(
                                text = tr("Git 分支（当前：${currentBranch.ifBlank { "—" }}）", "Git Branches (HEAD: ${currentBranch.ifBlank { "—" }})"),
                                trailing = {
                                    FormActionChip(
                                        label = tr("刷新", "Refresh"),
                                        icon = Lucide.RefreshCw,
                                        loading = gitBusy,
                                        onClick = { refreshGit() },
                                    )
                                },
                            )
                        }
                        item(key = "git_new_branch") {
                            ModelsCard {
                                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CodexInsetField(
                                            value = newBranchName,
                                            onValueChange = { newBranchName = it },
                                            placeholder = tr("新分支名（如 feat/mobile-ui）", "New branch name (e.g. feat/mobile-ui)"),
                                            modifier = Modifier.weight(1f),
                                        )
                                        FormActionChip(
                                            label = tr("创建", "Create"),
                                            icon = Lucide.Plus,
                                            accent = true,
                                            enabled = newBranchName.isNotBlank() && !gitBusy,
                                                onClick = {
                                                    val br = newBranchName.trim()
                                                    newBranchName = ""
                                                    scope.launch {
                                                        val quoted = shellSingleQuote(br)
                                                        val (code, out) = runGit("git checkout -b $quoted")
                                                        gitNotice = if (code == 0) tr("已切至新分支 $br", "Checked out new branch $br") else out
                                                        refreshGit()
                                                    }
                                                },
                                            )
                                        }
                                        if (branches.isNotEmpty()) {
                                            ModelsDivider()
                                            branches.forEachIndexed { idx, br ->
                                                if (idx > 0) ModelsDivider()
                                                val isCur = br == currentBranch
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable(enabled = !isCur && !gitBusy) {
                                                            scope.launch {
                                                                val quoted = shellSingleQuote(br)
                                                                val (code, out) = runGit("git checkout $quoted")
                                                                gitNotice = if (code == 0) tr("已切换至分支 $br", "Switched to $br") else out
                                                                refreshGit()
                                                            }
                                                        }
                                                    .padding(vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(Lucide.GitBranch, null, tint = if (isCur) p.accent else p.inkMuted, modifier = Modifier.size(14.dp))
                                                Text(br, style = CodexTabularMonoStyle, color = if (isCur) p.accent else p.ink, modifier = Modifier.weight(1f))
                                                if (isCur) TagPill(tr("当前", "HEAD"), tone = p.accent)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (worktrees.isNotEmpty()) {
                            item(key = "wt_hdr") { ModelsSectionLabel(tr("Git Worktrees（${worktrees.size}）", "Git Worktrees (${worktrees.size})")) }
                            item(key = "wt_card") {
                                ModelsCard {
                                    Column {
                                        worktrees.forEachIndexed { idx, (wtPath, wtBr) ->
                                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        onOpenNewThreadInCwd(wtPath)
                                                        onDismiss()
                                                    }
                                                    .padding(horizontal = ModelsCardPadding, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(wtPath.substringAfterLast('/'), style = MaterialTheme.typography.bodyMedium, color = p.ink)
                                                    Text(wtPath, style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                if (wtBr.isNotBlank()) TagPill(wtBr, tone = p.accent)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        // Background Terminals
                        item(key = "bg_hdr") {
                            ModelsSectionLabel(
                                text = tr("后台终端（${bgTerminals.size}）", "Background Terminals (${bgTerminals.size})"),
                                trailing = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (bgTerminals.isNotEmpty()) {
                                            FormActionChip(
                                                label = tr("全部清理", "Clean All"),
                                                icon = Lucide.X,
                                                onClick = {
                                                    val tid = session.activeThreadId ?: return@FormActionChip
                                                    val c = CodexAppServerHost.shared.client ?: return@FormActionChip
                                                    scope.launch {
                                                        runCatching { c.threads.cleanBackgroundTerminals(tid) }
                                                        refreshBgTerminals()
                                                    }
                                                },
                                            )
                                        }
                                        FormActionChip(
                                            label = tr("刷新", "Refresh"),
                                            icon = Lucide.RefreshCw,
                                            onClick = { refreshBgTerminals() },
                                        )
                                    }
                                },
                            )
                        }
                        item(key = "bg_card") {
                            ModelsCard {
                                if (bgTerminals.isEmpty()) {
                                    Text(
                                        text = tr("当前线程没有运行中的后台终端进程。", "No background terminals running in this thread."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                        modifier = Modifier.padding(ModelsCardPadding),
                                    )
                                } else {
                                    Column {
                                        bgTerminals.forEachIndexed { idx, (id, desc) ->
                                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = ModelsCardPadding, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Icon(Lucide.Terminal, null, tint = p.accent, modifier = Modifier.size(15.dp))
                                                Column(Modifier.weight(1f)) {
                                                    Text(desc.ifBlank { id }, style = CodexTabularMonoStyle, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(id, style = CodexTabularMonoStyle.copy(fontSize = 10.sp), color = p.inkMuted)
                                                }
                                                DestructiveAction(
                                                    text = tr("终止", "Kill"),
                                                    onClick = {
                                                        val tid = session.activeThreadId ?: return@DestructiveAction
                                                        val c = CodexAppServerHost.shared.client ?: return@DestructiveAction
                                                        scope.launch {
                                                            runCatching { c.workflow.terminateBackgroundTerminal(tid, id) }
                                                            refreshBgTerminals()
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        // Remote Daemon (Mode B / C)
                        item(key = "remote_card") {
                            ModelsCard {
                                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Lucide.Server, null, tint = p.accent, modifier = Modifier.size(16.dp))
                                        Text(tr("连接远程 Codex 守护进程", "Connect Remote Codex Daemon"), style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = p.ink)
                                    }
                                    LabeledField(
                                        label = "WebSocket URL",
                                        value = remoteUrl,
                                        placeholder = "ws://192.168.1.10:8765",
                                        clearable = true,
                                    ) { remoteUrl = it }
                                    LabeledField(
                                        label = tr("Capability Token（可选）", "Capability Token (optional)"),
                                        value = remoteToken,
                                        placeholder = tr("粘贴 bearer token", "Paste capability token"),
                                        secret = true,
                                    ) { remoteToken = it }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        PrimaryAction(
                                            text = tr("连接远程主机", "Connect Remote"),
                                            modifier = Modifier.weight(1f),
                                            onClick = { onConnectRemote(remoteUrl, remoteToken) },
                                        )
                                        SecondaryAction(
                                            text = tr("切回本机", "Local"),
                                            onClick = onReconnectLocal,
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
}

private fun shellSingleQuote(value: String): String =
    "'" + value.replace("'", "'\"'\"'") + "'"

