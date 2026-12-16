package app.codex.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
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
import app.codex.protocol.ApprovalsReviewer
import app.codex.protocol.AskForApproval
import app.codex.protocol.CodexSessionState
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.ServiceTier
import app.codex.protocol.ThreadSearchOccurrence
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexModelsController
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.FormBanner
import app.codex.ui.models.LabeledField
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexExpressiveRow
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveSheet
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexStatusDot
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Cloud
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Unified Session Control Sheet (Late-2026 Android Expressive × Codex Desktop).
 *
 * Replaces the fragmented old Model Console, Permissions Sheet, Execution Sheet,
 * and scattered Composer footer pills with ONE clean, thumb-friendly 4-tab control cabin:
 *  - Tab 0: Model, Reasoning Effort, Service Tier & Context Window
 *  - Tab 1: Collaboration Mode (`collaborationMode/list`), Approvals & Permission Profiles
 *  - Tab 2: Workspace, Git Branches/Worktrees, Environments (`environment/add|info|status`) & Remote Host
 *  - Tab 3: Thread Actions (Review, Compact, Fork, Sample, Summary), Memory, Search & Bg Terminals
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexSessionControlSheet(
    initialTab: Int = 0,
    session: CodexSessionState,
    chatUi: CodexChatController.ChatUiState,
    hostStatus: CodexAppServerHost.HostStatus,
    runtimeState: CodexRuntimeController.RuntimeUiState,
    haptics: CodexHaptics,
    controller: CodexChatController,
    onOpenModelsScreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val modelsUi by CodexModelsController.shared.state.collectAsState()

    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    val cwd = session.activeCwd ?: "/root/projects/default"

    // Tab 2: Git + Environments + Remote state
    var branches by remember { mutableStateOf<List<String>>(emptyList()) }
    var currentBranch by remember { mutableStateOf("") }
    var worktrees by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var newBranchName by remember { mutableStateOf("") }
    var gitNotice by remember { mutableStateOf<String?>(null) }
    var gitBusy by remember { mutableStateOf(false) }
    var environments by remember { mutableStateOf<List<EnvironmentSummary>>(emptyList()) }
    var newEnvName by remember { mutableStateOf("") }
    var newEnvTarget by remember { mutableStateOf("") }
    var remoteUrl by remember { mutableStateOf("ws://192.168.1.10:8765") }
    var remoteToken by remember { mutableStateOf("") }

    // Tab 3: Thread search, sample, summary & background terminals
    var threadSearchQuery by remember { mutableStateOf("") }
    var threadOccurrences by remember { mutableStateOf<List<ThreadSearchOccurrence>>(emptyList()) }
    var threadSearching by remember { mutableStateOf(false) }
    var bgTerminals by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var conversationSummary by remember { mutableStateOf<String?>(null) }
    var samplePrompt by remember { mutableStateOf("") }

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
            proc.waitFor() to out.trim()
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
                    t.processId to listOf(t.command.ifBlank { t.processId }, stats.ifBlank { t.status })
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                }
            }
        }
    }

    LaunchedEffect(tab) {
        when (tab) {
            0 -> controller.loadModelConsoleMetadata()
            1 -> {
                controller.loadModelConsoleMetadata()
                controller.loadCollaborationModes()
            }
            2 -> {
                refreshGit()
                controller.loadEnvironmentStatus { environments = it }
            }
            3 -> {
                if (session.activeThreadId != null) {
                    controller.loadThreadMemory()
                    refreshBgTerminals()
                }
            }
        }
    }

    CodexExpressiveSheet(
        title = tr("会话控制舱", "Session Controls"),
        subtitle = listOfNotNull(
            formatShortModelName(session.activeModel),
            cwd.substringAfterLast('/').takeIf { it.isNotBlank() },
        ).joinToString(" · "),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                CodexExpressiveSegmentBar(
                    labels = listOf(
                        tr("模型", "Model"),
                        tr("权限", "Safety"),
                        tr("工作区", "Workspace"),
                        tr("线程", "Thread"),
                    ),
                    selectedIndex = tab,
                    onSelect = {
                        haptics.sliderTick(it)
                        tab = it
                    },
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    // ==================== TAB 0: MODEL & REASONING ====================
                    0 -> {
                        item(key = "active_model_card") {
                            val activeModel = session.activeModel ?: tr("默认模型", "Default Model")
                            val ctxPct = session.tokenUsage?.contextUsedPercent?.let { (it * 100f).toInt().coerceIn(0, 100) }
                            CodexExpressiveCard {
                                CodexExpressiveRow(
                                    icon = Lucide.Cpu,
                                    iconTint = p.accent,
                                    title = formatShortModelName(activeModel),
                                    subtitle = buildString {
                                        append(session.activeModelProvider ?: tr("Codex 原生通道", "Codex Native"))
                                        if (ctxPct != null) append(" · ${tr("上下文", "Context")} $ctxPct%")
                                    },
                                    trailing = {
                                        Text(
                                            text = tr("模型中心", "All Models"),
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = p.accent,
                                        )
                                        Icon(Lucide.ChevronRight, null, tint = p.accent, modifier = Modifier.size(15.dp))
                                    },
                                    onClick = {
                                        onDismiss()
                                        onOpenModelsScreen()
                                    },
                                )
                                if (modelsUi.nativeModels.isNotEmpty()) {
                                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = tr("快速切换模型", "Quick Switch Model"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkMuted,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            modelsUi.nativeModels.take(8).forEach { m ->
                                                val sel = session.activeModel == m.model || session.activeModel == m.id
                                                SelectableControlOption(
                                                    label = formatShortModelName(m.displayName.ifBlank { m.model }),
                                                    selected = sel,
                                                    onClick = {
                                                        haptics.sliderTick(1)
                                                        CodexModelsController.shared.selectNativeModel(ctx, m.model)
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "reasoning_card") {
                            CodexSectionTitle(tr("思考深度与持续运行", "Reasoning Effort"))
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    val efforts = listOf(
                                        ReasoningEffort.None to tr("极速", "None"),
                                        ReasoningEffort.Minimal to tr("极简", "Minimal"),
                                        ReasoningEffort.Low to tr("轻度", "Low"),
                                        ReasoningEffort.Medium to tr("标准", "Medium"),
                                        ReasoningEffort.High to tr("深度", "High"),
                                        ReasoningEffort.XHigh to tr("极深", "XHigh"),
                                        ReasoningEffort.Max to "Max",
                                        ReasoningEffort.Ultra to "Ultra",
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        efforts.forEach { (eff, lbl) ->
                                            SelectableControlOption(
                                                label = lbl,
                                                selected = !chatUi.persistentMode && chatUi.effort == eff,
                                                onClick = {
                                                    haptics.sliderTick(2)
                                                    controller.setEffort(eff)
                                                },
                                            )
                                        }
                                        SelectableControlOption(
                                            label = tr("∞ 持续自主", "∞ Persistent"),
                                            selected = chatUi.persistentMode,
                                            onClick = {
                                                haptics.sliderTick(3)
                                                controller.togglePersistentMode()
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "service_tier_card") {
                            CodexSectionTitle(tr("服务档位", "Service Tier"))
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        SelectableControlOption(
                                            label = tr("标准默认", "Standard"),
                                            selected = chatUi.serviceTier == null,
                                            onClick = { controller.setServiceTier(null) },
                                        )
                                        SelectableControlOption(
                                            label = tr("极速 Fast", "Fast"),
                                            selected = chatUi.serviceTier == ServiceTier.Fast,
                                            onClick = { controller.setServiceTier(ServiceTier.Fast) },
                                        )
                                        SelectableControlOption(
                                            label = tr("弹性 Flex", "Flex"),
                                            selected = chatUi.serviceTier == ServiceTier.Flex,
                                            onClick = { controller.setServiceTier(ServiceTier.Flex) },
                                        )
                                    }
                                    if (session.tokenUsage != null) {
                                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            val pct = session.tokenUsage?.contextUsedPercent?.let { (it * 100f).toInt() } ?: 0
                                            Text(
                                                text = tr("当前上下文占用 $pct%", "Context Window $pct% Used"),
                                                style = CodexTabularMonoStyle.copy(fontSize = 12.sp),
                                                color = p.inkSecondary,
                                            )
                                            FormActionChip(
                                                label = tr("压缩上下文", "Compact"),
                                                accent = true,
                                                onClick = {
                                                    controller.compactActiveThread()
                                                    onDismiss()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ==================== TAB 1: COLLABORATION MODE & PERMISSIONS ====================
                    1 -> {
                        item(key = "collab_mode_card") {
                            CodexSectionTitle(tr("协作与规划模式", "Collaboration Mode"))
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column {
                                    ModelsToggleRow(
                                        title = tr("规划模式 (Plan Mode)", "Plan Mode"),
                                        supporting = tr("先制定分步计划并等待你审阅，确认后再动手改代码", "Draft a step-by-step plan for approval before editing"),
                                        checked = chatUi.planMode,
                                        onCheckedChange = {
                                            haptics.sliderTick(if (it) 1 else 0)
                                            controller.setPlanMode(it)
                                        },
                                    )
                                    if (chatUi.collaborationModes.isNotEmpty()) {
                                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = tr("服务端协作模式（collaborationMode/list）", "Server Collaboration Modes"),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = p.inkMuted,
                                            )
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                SelectableControlOption(
                                                    label = tr("默认", "Default"),
                                                    selected = chatUi.selectedCollaborationMode == null && !chatUi.planMode,
                                                    onClick = { controller.selectCollaborationMode(null) },
                                                )
                                                chatUi.collaborationModes.forEach { mask ->
                                                    val key = mask.mode?.lowercase() ?: mask.name
                                                    val sel = chatUi.selectedCollaborationMode.equals(key, ignoreCase = true)
                                                    SelectableControlOption(
                                                        label = mask.name.ifBlank { key },
                                                        selected = sel,
                                                        onClick = { controller.selectCollaborationMode(key) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "approval_policy_card") {
                            CodexSectionTitle(tr("命令与文件审批策略", "Approval Policy"))
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column {
                                    ApprovalPolicyRow(
                                        icon = Lucide.Shield,
                                        title = tr("按需人工审批（推荐）", "Ask On Request (Recommended)"),
                                        subtitle = tr("执行命令或修改工作区文件前先弹窗征求你的同意", "Prompt before running commands or modifying files"),
                                        selected = chatUi.approvalPolicy == AskForApproval.OnRequest && chatUi.approvalsReviewer == ApprovalsReviewer.User,
                                        tint = p.accent,
                                        onClick = {
                                            haptics.sliderTick(0)
                                            controller.setApprovalMode(AskForApproval.OnRequest, ApprovalsReviewer.User)
                                        },
                                    )
                                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    ApprovalPolicyRow(
                                        icon = Lucide.ShieldCheck,
                                        title = tr("Guardian 智能护航审批", "Guardian Auto-Review"),
                                        subtitle = tr("由服务端自动审核低风险操作，高危操作仍交由人工确认", "Server Guardian reviews safe actions; escalates risky ones"),
                                        selected = chatUi.approvalPolicy == AskForApproval.OnRequest && chatUi.approvalsReviewer == ApprovalsReviewer.AutoReview,
                                        tint = p.success,
                                        onClick = {
                                            haptics.sliderTick(1)
                                            controller.setApprovalMode(AskForApproval.OnRequest, ApprovalsReviewer.AutoReview)
                                        },
                                    )
                                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    ApprovalPolicyRow(
                                        icon = Lucide.ShieldAlert,
                                        title = tr("全自动免审批 (Full Auto)", "Full Auto (Never Ask)"),
                                        subtitle = tr("完全信任当前任务，自动放行命令与文件写入", "Execute commands and edits automatically without prompts"),
                                        selected = chatUi.approvalPolicy == AskForApproval.Never,
                                        tint = p.warning,
                                        onClick = {
                                            haptics.sliderTick(2)
                                            controller.setApprovalMode(AskForApproval.Never, ApprovalsReviewer.User)
                                        },
                                    )
                                }
                            }
                        }

                        if (chatUi.permissionProfiles.isNotEmpty()) {
                            item(key = "perm_profiles_card") {
                                CodexSectionTitle(tr("权限配置文件", "Permission Profiles"))
                                Spacer(Modifier.height(4.dp))
                                CodexExpressiveCard {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            SelectableControlOption(
                                                label = tr("系统默认", "Default"),
                                                selected = chatUi.selectedPermissionProfile.isNullOrBlank(),
                                                onClick = { controller.setPermissionProfile(null) },
                                            )
                                            chatUi.permissionProfiles.forEach { prof ->
                                                SelectableControlOption(
                                                    label = formatPermissionProfileLabel(prof.id),
                                                    selected = chatUi.selectedPermissionProfile == prof.id,
                                                    onClick = { controller.setPermissionProfile(prof.id) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ==================== TAB 2: WORKSPACE, GIT, ENVIRONMENTS & REMOTE ====================
                    2 -> {
                        item(key = "cwd_card") {
                            var cwdDraft by remember(cwd) { mutableStateOf(cwd) }
                            CodexSectionTitle(tr("当前工作目录", "Workspace Directory"))
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CodexInsetField(
                                            value = cwdDraft,
                                            onValueChange = { cwdDraft = it },
                                            placeholder = "/root/projects/default",
                                            clearable = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        FormActionChip(
                                            label = tr("切换", "Set"),
                                            accent = true,
                                            enabled = cwdDraft.isNotBlank() && cwdDraft.trim() != cwd,
                                            onClick = {
                                                controller.updateActiveThreadCwd(cwdDraft.trim())
                                                onDismiss()
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (!gitNotice.isNullOrBlank()) {
                            item(key = "git_notice") {
                                FormBanner(
                                    text = gitNotice!!,
                                    tone = p.accent,
                                    icon = Lucide.GitBranch,
                                    onDismiss = { gitNotice = null },
                                )
                            }
                        }

                        item(key = "git_card") {
                            CodexSectionTitle(
                                title = tr("Git 分支（${currentBranch.ifBlank { "—" }}）", "Git Branches (${currentBranch.ifBlank { "—" }})"),
                                trailing = {
                                    FormActionChip(
                                        label = tr("刷新", "Refresh"),
                                        icon = Lucide.RefreshCw,
                                        loading = gitBusy,
                                        onClick = { refreshGit() },
                                    )
                                },
                            )
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CodexInsetField(
                                            value = newBranchName,
                                            onValueChange = { newBranchName = it },
                                            placeholder = tr("新建分支名…", "New branch name…"),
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
                                                    val q = "'" + br.replace("'", "'\"'\"'") + "'"
                                                    val (code, out) = runGit("git checkout -b $q")
                                                    gitNotice = if (code == 0) tr("已切至新分支 $br", "Checked out $br") else out
                                                    refreshGit()
                                                }
                                            },
                                        )
                                    }
                                    if (branches.isNotEmpty()) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            branches.take(12).forEach { br ->
                                                SelectableControlOption(
                                                    label = br,
                                                    selected = br == currentBranch,
                                                    onClick = {
                                                        if (br != currentBranch && !gitBusy) {
                                                            scope.launch {
                                                                val q = "'" + br.replace("'", "'\"'\"'") + "'"
                                                                val (code, out) = runGit("git checkout $q")
                                                                gitNotice = if (code == 0) tr("已切换至 $br", "Switched to $br") else out
                                                                refreshGit()
                                                            }
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                    if (worktrees.size > 1) {
                                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                        Text(
                                            text = tr("Git Worktrees（点击在新对话打开）", "Git Worktrees (tap to open thread)"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkMuted,
                                        )
                                        worktrees.forEach { (wtPath, wtBr) ->
                                            CodexExpressiveRow(
                                                icon = Lucide.Layers,
                                                title = wtPath.substringAfterLast('/'),
                                                subtitle = listOf(wtBr, wtPath).filter { it.isNotBlank() }.joinToString(" · "),
                                                onClick = {
                                                    controller.startNewThread(ctx, cwdOverride = wtPath)
                                                    onDismiss()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Upstream Environments (`environment/status`, `environment/info`, `environment/add`, `thread/environment/attach`)
                        item(key = "env_card") {
                            CodexSectionTitle(
                                title = tr("运行环境（Environments）", "Environments"),
                                trailing = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        session.environmentConnected?.let { connected ->
                                            CodexStatusDot(color = if (connected) p.success else p.warning)
                                        }
                                        FormActionChip(
                                            label = tr("刷新", "Refresh"),
                                            icon = Lucide.RefreshCw,
                                            onClick = { controller.loadEnvironmentStatus { environments = it } },
                                        )
                                    }
                                },
                            )
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (environments.isEmpty()) {
                                        Text(
                                            text = session.environmentStatusDetail
                                                ?: tr("当前使用本机内置运行时环境。", "Using local on-device runtime environment."),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                        )
                                    } else {
                                        environments.forEach { env ->
                                            CodexExpressiveRow(
                                                icon = Lucide.Cloud,
                                                title = env.name,
                                                subtitle = listOf(env.status, env.detail).filter { it.isNotBlank() }.joinToString(" · "),
                                                trailing = {
                                                    FormActionChip(
                                                        label = tr("关联", "Attach"),
                                                        accent = true,
                                                        onClick = { controller.attachEnvironmentToThread(env.id) },
                                                    )
                                                },
                                            )
                                        }
                                    }
                                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        CodexInsetField(
                                            value = newEnvName,
                                            onValueChange = { newEnvName = it },
                                            placeholder = tr("环境名", "Env name"),
                                            monospace = false,
                                            modifier = Modifier.weight(0.9f),
                                        )
                                        CodexInsetField(
                                            value = newEnvTarget,
                                            onValueChange = { newEnvTarget = it },
                                            placeholder = tr("目标地址或路径", "Target URI/path"),
                                            modifier = Modifier.weight(1.3f),
                                        )
                                        FormActionChip(
                                            label = tr("添加", "Add"),
                                            enabled = newEnvName.isNotBlank() && newEnvTarget.isNotBlank(),
                                            onClick = {
                                                val n = newEnvName.trim()
                                                val t = newEnvTarget.trim()
                                                newEnvName = ""
                                                newEnvTarget = ""
                                                controller.addAndAttachEnvironment(n, t) {
                                                    controller.loadEnvironmentStatus { environments = it }
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Remote Daemon & Runtime Settings
                        item(key = "remote_card") {
                            CodexSectionTitle(tr("远程守护进程与引擎", "Remote Daemon & Runtime"))
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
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
                                            text = tr("连接远程", "Connect"),
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                scope.launch {
                                                    CodexAppServerHost.shared.connectRemote(ctx, remoteUrl, remoteToken)
                                                }
                                                onDismiss()
                                            },
                                        )
                                        SecondaryAction(
                                            text = tr("切回本机", "Local"),
                                            onClick = {
                                                CodexRuntimeController.shared.boot(ctx)
                                                onDismiss()
                                            },
                                        )
                                    }
                                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    CodexExpressiveRow(
                                        icon = Lucide.Settings,
                                        title = tr("运行环境与双系统设置", "Runtime & Dual-OS Settings"),
                                        subtitle = if (hostStatus is CodexAppServerHost.HostStatus.Connected && hostStatus.isRemote) {
                                            tr("当前连接远程主机", "Connected to Remote Daemon")
                                        } else {
                                            tr("管理 Ubuntu / Termux 引擎与诊断修复", "Manage Ubuntu / Termux runtime & diagnostics")
                                        },
                                        onClick = {
                                            onDismiss()
                                            onOpenSettings()
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // ==================== TAB 3: THREAD ACTIONS, MEMORY, SEARCH & PROCESSES ====================
                    else -> {
                        item(key = "thread_quick_actions") {
                            var renameDraft by remember(session.activeThreadName, session.activeThreadId) {
                                mutableStateOf(
                                    session.activeThreadName
                                        ?.takeIf { !isRawUuidLike(it, session.activeThreadId) }
                                        .orEmpty(),
                                )
                            }
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        SecondaryAction(
                                            text = tr("代码审查", "Review"),
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                controller.startUncommittedCodeReview()
                                                onDismiss()
                                            },
                                        )
                                        SecondaryAction(
                                            text = tr("压缩", "Compact"),
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                controller.compactActiveThread()
                                                onDismiss()
                                            },
                                        )
                                        SecondaryAction(
                                            text = tr("分叉", "Fork"),
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                session.activeThreadId?.let { controller.forkThread(it) }
                                                onDismiss()
                                            },
                                        )
                                    }
                                    if (session.activeThreadId != null) {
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
                                                onClick = {
                                                    session.activeThreadId?.let { controller.renameThread(it, renameDraft.trim()) }
                                                },
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            FormActionChip(
                                                label = tr("生成摘要", "Summary"),
                                                icon = Lucide.Sparkles,
                                                onClick = {
                                                    controller.loadConversationSummary { conversationSummary = it.ifBlank { tr("暂无摘要", "No summary yet") } }
                                                },
                                            )
                                            FormActionChip(
                                                label = tr("设定目标", "Goal"),
                                                onClick = {
                                                    CodexModalCoordinator.shared.open(
                                                        CodexChatModal.GoalEditor(session.goal?.objective.orEmpty()),
                                                    )
                                                },
                                            )
                                            FormActionChip(
                                                label = tr("取消订阅", "Unsubscribe"),
                                                onClick = {
                                                    session.activeThreadId?.let { controller.unsubscribeThread(it) }
                                                },
                                            )
                                        }
                                        if (!conversationSummary.isNullOrBlank()) {
                                            Text(
                                                text = conversationSummary!!,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = p.inkSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Thread Sampling (`thread/sample` + `thread/sample/cancel` + `thread/sample/textDelta`)
                        if (session.activeThreadId != null) {
                            item(key = "sample_card") {
                                CodexSectionTitle(tr("无副作用采样草稿（thread/sample）", "Thread Sampling"))
                                Spacer(Modifier.height(4.dp))
                                CodexExpressiveCard {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            CodexInsetField(
                                                value = samplePrompt,
                                                onValueChange = { samplePrompt = it },
                                                placeholder = tr("快速试探模型回答（不写入对话历史）…", "Sample a quick completion without mutating thread…"),
                                                monospace = false,
                                                modifier = Modifier.weight(1f),
                                            )
                                            FormActionChip(
                                                label = tr("采样", "Sample"),
                                                accent = true,
                                                enabled = samplePrompt.isNotBlank(),
                                                onClick = { controller.sampleFromThread(samplePrompt.trim()) },
                                            )
                                            if (session.sampleStreamText != null) {
                                                FormActionChip(
                                                    label = tr("停止", "Stop"),
                                                    onClick = { controller.cancelThreadSample() },
                                                )
                                            }
                                        }
                                        session.sampleStreamText?.takeIf { it.isNotBlank() }?.let { txt ->
                                            Text(
                                                text = txt,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = p.inkSecondary,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Thread Memory
                        item(key = "memory_card") {
                            CodexSectionTitle(
                                title = tr("线程记忆", "Thread Memory"),
                                trailing = {
                                    FormActionChip(
                                        label = tr("刷新", "Refresh"),
                                        icon = Lucide.RefreshCw,
                                        onClick = { controller.loadThreadMemory() },
                                    )
                                },
                            )
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column {
                                    ModelsToggleRow(
                                        title = tr("允许记忆整合", "Memory Consolidation"),
                                        supporting = tr("允许 Codex 将本线程的结论纳入长期记忆", "Allow Codex to consolidate this thread into memory"),
                                        checked = chatUi.threadMemoryEnabled,
                                        onCheckedChange = { controller.setThreadMemoryEnabled(it) },
                                    )
                                    chatUi.threadMemorySummary?.takeIf { it.isNotBlank() }?.let { sum ->
                                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(Lucide.BookOpen, null, tint = p.inkMuted, modifier = Modifier.size(15.dp))
                                            Text(sum, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                                        }
                                    }
                                }
                            }
                        }

                        // In-Thread Search (`thread/searchOccurrences`)
                        item(key = "in_thread_search") {
                            CodexSectionTitle(tr("线程内检索", "Search in Thread"))
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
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
                                        if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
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

                        // Background Terminals
                        item(key = "bg_terminals") {
                            CodexSectionTitle(
                                title = tr("后台终端（${bgTerminals.size}）", "Background Terminals (${bgTerminals.size})"),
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
                            Spacer(Modifier.height(4.dp))
                            CodexExpressiveCard {
                                if (bgTerminals.isEmpty()) {
                                    Text(
                                        text = tr("当前线程没有运行中的后台终端进程。", "No background terminals running in this thread."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                        modifier = Modifier.padding(14.dp),
                                    )
                                } else {
                                    Column {
                                        bgTerminals.forEachIndexed { idx, (id, desc) ->
                                            if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                            CodexExpressiveRow(
                                                icon = Lucide.Terminal,
                                                iconTint = p.accent,
                                                title = desc.ifBlank { id },
                                                subtitle = id,
                                                trailing = {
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
                                                },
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
}

@Composable
private fun SelectableControlOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(12.dp)
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(shape)
            .background(if (selected) p.accentSoft else p.surfaceWell, shape)
            .border(
                width = if (selected) 1.dp else 0.5.dp,
                color = if (selected) p.accent else p.borderLight,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (selected) {
            Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(13.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) p.accent else p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ApprovalPolicyRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    CodexExpressiveRow(
        icon = icon,
        iconTint = if (selected) tint else p.inkSecondary,
        title = title,
        subtitle = subtitle,
        trailing = {
            if (selected) {
                Icon(Lucide.Check, null, tint = tint, modifier = Modifier.size(18.dp))
            }
        },
        onClick = onClick,
    )
}
