package app.codex.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.CodexSessionState
import app.codex.protocol.PermissionGrantScope
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.cards.CodexApprovalCalloutCard
import app.codex.ui.cards.CodexTranscriptCard
import app.codex.ui.effects.CodexFeedEdgeFade
import app.codex.ui.effects.CodexMorphStatusOrb
import app.codex.ui.effects.CodexOrbStatus
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexGlassSurface
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.rememberCodexHaptics
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Menu
import com.composables.icons.lucide.MessageSquareDashed
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

/**
 * Deck 1: Central Thread Canvas with:
 * - Floating 48dp Liquid Glass Top Dynamic Capsule (pull-down -> Command Palette,
 *   left project/worktree pill -> Execution & Remote Host Sheet, right `+N -M` Diff badge -> Deck 2)
 * - 120Hz LazyColumn Transcript (zero BoxWithConstraints / SubcomposeLayout) with all 19 native cards
 * - High-elevation Glass Approval Callout Card (with anti-misclick + Decline & Steer)
 * - Side Chat non-polluting half-sheet
 * - 3-Layer Floating Liquid Glass Thumb Command Dock
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodexDeck1Canvas(
    capabilities: CodexVisualCapabilities,
    showDrawerButton: Boolean,
    showWorkbenchButton: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenCommandPalette: () -> Unit,
    onOpenDiffWorkbench: () -> Unit,
    onOpenTerminalWorkbench: () -> Unit,
    onOpenModelsScreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberCodexHaptics()

    val controller = CodexChatController.shared
    val session by controller.session.collectAsState()
    val ui by controller.ui.collectAsState()
    val hostStatus by CodexAppServerHost.shared.status.collectAsState()
    val runtimeState by CodexRuntimeController.shared.state.collectAsState()
    val voiceState by CodexVoiceHelper.shared.state.collectAsState()

    val hazeState = rememberHazeState()
    val listState = rememberLazyListState()
    val textFieldState = rememberTextFieldState()

    var showExecutionSheet by remember { mutableStateOf(false) }
    var showSideChatSheet by remember { mutableStateOf(false) }
    var stickToBottom by remember { mutableStateOf(true) }

    val isAtBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 2
            }
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && !isAtBottom) {
            stickToBottom = false
        } else if (isAtBottom) {
            stickToBottom = true
        }
    }

    val lastItemLen = session.items.lastOrNull()?.text?.length ?: 0
    LaunchedEffect(session.items.size, lastItemLen, stickToBottom) {
        if (stickToBottom && session.items.isNotEmpty()) {
            listState.scrollToItem(session.items.lastIndex)
        }
    }

    LaunchedEffect(session.pendingRequests.size) {
        if (session.pendingRequests.isNotEmpty()) {
            haptics.needsInputAlert()
        }
    }

    LaunchedEffect(hostStatus) {
        if (hostStatus is CodexAppServerHost.HostStatus.Connected) {
            controller.refreshThreads()
            CodexSidebarController.shared.refreshProjectsAndSections()
        }
    }

    val orbStatus = when {
        session.pendingRequests.isNotEmpty() -> CodexOrbStatus.NeedsInput
        hostStatus is CodexAppServerHost.HostStatus.Failed -> CodexOrbStatus.Error
        session.turnInFlight -> CodexOrbStatus.Thinking
        session.isPersistentResting -> CodexOrbStatus.Resting
        else -> CodexOrbStatus.Idle
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(p.bg)
            .imePadding(),
    ) {
        // --- Scrolling Feed Layer (marked as Haze 2.2 liquid glass source) ---
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
        ) {
            if (session.items.isEmpty()) {
                CodexEmptyThreadStage(
                    hostStatus = hostStatus,
                    runtimeState = runtimeState,
                    onQuickPrompt = { prompt ->
                        controller.sendOrQueuePrompt(ctx, prompt)
                    },
                    onRetryBoot = { CodexRuntimeController.shared.boot(ctx) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 86.dp, bottom = 190.dp, start = 20.dp, end = 20.dp),
                )
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 92.dp,
                        bottom = 220.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(
                        items = session.items,
                        key = { it.id },
                    ) { item ->
                        CodexTranscriptCard(
                            item = item,
                            autoReview = session.autoReviews[item.id],
                            capabilities = capabilities,
                            speakingItemId = voiceState.speakingItemId,
                            onOpenDiffWorkbench = onOpenDiffWorkbench,
                            onOpenTerminalWorkbench = onOpenTerminalWorkbench,
                            onReuseInComposer = { txt -> textFieldState.setTextAndPlaceCursorAtEnd(txt) },
                            onForkThread = {
                                session.activeThreadId?.let { controller.forkThread(it) }
                            },
                            onToggleReadAloud = { id, txt ->
                                CodexVoiceHelper.shared.toggleReadAloud(ctx, id, txt)
                            },
                        )
                    }
                }
            }
        }

        // --- Soft Top & Bottom Feed Edge Fades ---
        CodexFeedEdgeFade(
            isTop = true,
            color = p.bg,
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
                .align(Alignment.TopCenter),
        )
        CodexFeedEdgeFade(
            isTop = false,
            color = p.bg,
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .align(Alignment.BottomCenter),
        )

        // --- Top 48dp Floating Liquid Glass Dynamic Capsule (pull-down -> Command Palette) ---
        var pullDownY by remember { mutableFloatStateOf(0f) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .codexGlassSurface(
                        hazeState = hazeState,
                        capabilities = capabilities,
                        radius = CodexRadii.Pill,
                        tintColor = p.surfaceDock.copy(alpha = 0.86f),
                        opaqueFallbackColor = p.surfaceDock,
                        isDark = p.isDark,
                    )
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = {
                                if (pullDownY > 56f) {
                                    haptics.swipeDetent(true)
                                    onOpenCommandPalette()
                                }
                                pullDownY = 0f
                            },
                            onDragCancel = { pullDownY = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                if (dragAmount > 0f) pullDownY += dragAmount
                            },
                        )
                    }
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showDrawerButton) {
                    IconButton(onClick = onOpenDrawer, modifier = Modifier.size(34.dp)) {
                        Icon(Lucide.Menu, null, tint = p.ink, modifier = Modifier.size(18.dp))
                    }
                }

                // Project / Branch / Host status trigger
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(codexSquircle(CodexRadii.Pill))
                        .clickable { showExecutionSheet = true }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CodexMorphStatusOrb(
                        status = orbStatus,
                        capabilities = capabilities,
                        size = 11.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.activeThreadName?.takeIf { it.isNotBlank() }
                                ?: session.activeCwd?.substringAfterLast('/')?.ifBlank { "Codex" }
                                ?: "Codex",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val hostSubtitle = when (val st = hostStatus) {
                            is CodexAppServerHost.HostStatus.Connected ->
                                if (st.isRemote) tr("远程守护进程", "Remote Daemon")
                                else runtimeState.activeSystem.name
                            is CodexAppServerHost.HostStatus.Starting -> st.detail
                            is CodexAppServerHost.HostStatus.Failed -> tr("连接异常", "Disconnected")
                            CodexAppServerHost.HostStatus.Stopped -> tr("就绪", "Ready")
                        }
                        Text(
                            text = hostSubtitle,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Live +N -M Diff capsule -> Deck 2
                if (session.diffStats.hasChanges) {
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Pill))
                            .background(p.surfaceWell)
                            .border(0.75.dp, p.border, codexSquircle(CodexRadii.Pill))
                            .clickable(onClick = onOpenDiffWorkbench)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("+${session.diffStats.added}", style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.diffAddedFg)
                        Spacer(Modifier.width(4.dp))
                        Text("-${session.diffStats.removed}", style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.diffRemovedFg)
                    }
                    Spacer(Modifier.width(4.dp))
                }

                // Side Chat button
                IconButton(onClick = { showSideChatSheet = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Lucide.MessageSquareDashed, null, tint = p.inkSecondary, modifier = Modifier.size(16.dp))
                }

                // Command Palette button
                IconButton(onClick = onOpenCommandPalette, modifier = Modifier.size(32.dp)) {
                    Icon(Lucide.Search, null, tint = p.inkSecondary, modifier = Modifier.size(16.dp))
                }

                // Deck 2 Workbench toggle on phones
                if (showWorkbenchButton) {
                    IconButton(onClick = onOpenDiffWorkbench, modifier = Modifier.size(32.dp)) {
                        Icon(Lucide.Layers, null, tint = p.accent, modifier = Modifier.size(17.dp))
                    }
                }
            }

            // Inline error / warning / status banners
            val bannerError = ui.errorMessage ?: session.lastErrorMessage
            val bannerInfo = ui.statusMessage ?: session.lastWarningMessage
            if (!bannerError.isNullOrBlank() || !bannerInfo.isNullOrBlank()) {
                val isErr = !bannerError.isNullOrBlank()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(codexSquircle(CodexRadii.Panel))
                        .background(if (isErr) p.dangerSoft else p.surfaceElevated.copy(alpha = 0.94f))
                        .border(0.75.dp, if (isErr) p.danger.copy(alpha = 0.45f) else p.border, codexSquircle(CodexRadii.Panel))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = bannerError ?: bannerInfo.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isErr) p.danger else p.ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Lucide.X,
                        contentDescription = null,
                        tint = p.inkMuted,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable {
                                controller.clearAlerts()
                                CodexAppServerHost.shared.updateSession {
                                    it.copy(lastErrorMessage = null, lastWarningMessage = null)
                                }
                            },
                    )
                }
            }
        }

        // --- Bottom Stack: Scroll-to-Bottom Pill + Approval Callout + 3-Layer Thumb Command Dock ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(visible = !stickToBottom && session.items.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(p.surfaceElevated)
                        .border(0.75.dp, p.borderStrong, CircleShape)
                        .clickable {
                            stickToBottom = true
                            scope.launch { listState.animateScrollToItem(session.items.lastIndex) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.ArrowDown, null, tint = p.ink, modifier = Modifier.size(16.dp))
                }
            }

            // Blocking interactive Approval / ToolUserInput / MCP Elicitation Callout Card
            session.pendingRequests.firstOrNull()?.let { pending ->
                CodexApprovalCalloutCard(
                    request = pending,
                    pendingCount = session.pendingRequests.size,
                    capabilities = capabilities,
                    haptics = haptics,
                    onCommandDecision = { controller.respondCommandApproval(pending.id, it) },
                    onFileChangeDecision = { controller.respondFileChangeApproval(pending.id, it) },
                    onDeclineAndSteer = { isFile, instr ->
                        controller.declineAndSteer(ctx, pending.id, isFile, instr)
                    },
                    onToolUserInput = { controller.respondToolUserInput(pending.id, it) },
                    onMcpElicitation = { controller.respondMcpElicitation(pending.id, it) },
                    onPermissionsDecision = { perms, grantScope ->
                        if (grantScope != null) controller.respondPermissionsApproval(pending.id, perms, grantScope)
                        else controller.respondPermissionsApproval(pending.id, kotlinx.serialization.json.JsonObject(emptyMap()), PermissionGrantScope.Turn)
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            CodexThumbCommandDock(
                textFieldState = textFieldState,
                session = session,
                ui = ui,
                voiceState = voiceState,
                hazeState = hazeState,
                capabilities = capabilities,
                haptics = haptics,
                onSend = {
                    val prompt = textFieldState.text.toString()
                    textFieldState.clearText()
                    controller.sendOrQueuePrompt(ctx, prompt)
                },
                onInterrupt = { controller.interruptActiveTurn() },
                onOpenModelsScreen = onOpenModelsScreen,
                controller = controller,
            )
        }
    }

    // --- Execution Plane & Remote Daemon Host Sheet ---
    if (showExecutionSheet) {
        ExecutionHostSheet(
            session = session,
            hostStatus = hostStatus,
            onReconnectLocal = {
                showExecutionSheet = false
                CodexRuntimeController.shared.boot(ctx)
            },
            onConnectRemote = { wsUrl, token ->
                showExecutionSheet = false
                scope.launch { CodexAppServerHost.shared.connectRemote(ctx, wsUrl, token) }
            },
            onStartReview = {
                showExecutionSheet = false
                controller.startUncommittedCodeReview()
            },
            onCompact = {
                showExecutionSheet = false
                controller.compactActiveThread()
            },
            onDismiss = { showExecutionSheet = false },
        )
    }

    // --- Side Chat Half-Sheet (quick non-polluting side inquiry) ---
    if (showSideChatSheet) {
        SideChatSheet(
            activeCwd = session.activeCwd,
            onSendToMainDraft = { question ->
                showSideChatSheet = false
                controller.injectIntoDraft(question)
            },
            onDismiss = { showSideChatSheet = false },
        )
    }
}

@Composable
private fun CodexEmptyThreadStage(
    hostStatus: CodexAppServerHost.HostStatus,
    runtimeState: CodexRuntimeController.RuntimeUiState,
    onQuickPrompt: (String) -> Unit,
    onRetryBoot: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(codexSquircle(CodexRadii.Card))
                .background(p.surface)
                .border(0.75.dp, p.border, codexSquircle(CodexRadii.Card)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = tr("准备好开始构建了吗？", "Ready to build with Codex"),
            style = MaterialTheme.typography.headlineSmall,
            color = p.ink,
        )
        Spacer(Modifier.height(6.dp))
        val sub = when (hostStatus) {
            is CodexAppServerHost.HostStatus.Connected ->
                tr("直连官方 Codex App Server · 下拉顶栏打开全局命令面板", "Connected to official Codex App Server · Pull top pill for Command Palette")
            is CodexAppServerHost.HostStatus.Starting -> hostStatus.detail
            is CodexAppServerHost.HostStatus.Failed -> hostStatus.message
            CodexAppServerHost.HostStatus.Stopped -> runtimeState.stepDetail.ifBlank { runtimeState.stepLabel }
                .ifBlank { tr("正在初始化双系统环境…", "Initializing dual-system runtime…") }
        }
        Text(
            text = sub,
            style = MaterialTheme.typography.bodyMedium,
            color = p.inkSecondary,
        )

        if (hostStatus is CodexAppServerHost.HostStatus.Failed) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRetryBoot, shape = codexSquircle(CodexRadii.Button)) {
                Icon(Lucide.RefreshCw, null, tint = p.accent, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr("重新启动 Codex 引擎", "Restart Codex Engine"), color = p.ink)
            }
        } else {
            Spacer(Modifier.height(20.dp))
            val starters = listOf(
                tr("检查当前工作区 Git 状态与最近改动", "Inspect workspace git status and recent changes"),
                tr("审查未提交代码并给出重构建议", "Review uncommitted changes and suggest improvements"),
                tr("运行项目测试并定位所有失败原因", "Run project tests and diagnose any failures"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                starters.forEach { prompt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Panel))
                            .background(p.surface)
                            .border(0.75.dp, p.borderLight, codexSquircle(CodexRadii.Panel))
                            .clickable { onQuickPrompt(prompt) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Lucide.Terminal, null, tint = p.accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(prompt, style = MaterialTheme.typography.bodyMedium, color = p.ink)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExecutionHostSheet(
    session: CodexSessionState,
    hostStatus: CodexAppServerHost.HostStatus,
    onReconnectLocal: () -> Unit,
    onConnectRemote: (String, String) -> Unit,
    onStartReview: () -> Unit,
    onCompact: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var remoteUrl by remember { mutableStateOf("ws://192.168.1.10:8765") }
    var remoteToken by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = p.surfaceElevated) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(tr("执行平面与工作区操作", "Execution Plane & Workspace"), style = MaterialTheme.typography.titleMedium, color = p.ink)
            if (!session.activeCwd.isNullOrBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.GitBranch, null, tint = p.accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(session.activeCwd!!, style = CodexTabularMonoStyle, color = p.inkSecondary)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onStartReview,
                    shape = codexSquircle(CodexRadii.Button),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Lucide.GitCompare, null, tint = p.accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("代码审查", "Review"), color = p.ink)
                }
                OutlinedButton(
                    onClick = onCompact,
                    shape = codexSquircle(CodexRadii.Button),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(tr("压缩上下文", "Compact"), color = p.ink)
                }
            }

            // Mode A Local vs Mode B/C Remote Daemon
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(codexSquircle(CodexRadii.Panel))
                    .background(p.surface)
                    .border(0.75.dp, p.border, codexSquircle(CodexRadii.Panel))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.Server, null, tint = p.accent, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(tr("远程宿主机 / 配对守护进程 (Mode B/C)", "Remote Daemon / Paired Host (Mode B/C)"), style = MaterialTheme.typography.labelMedium, color = p.ink)
                }
                OutlinedTextField(
                    value = remoteUrl,
                    onValueChange = { remoteUrl = it },
                    label = { Text("WebSocket URL (ws:// or wss://)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = remoteToken,
                    onValueChange = { remoteToken = it },
                    label = { Text(tr("Capability Token（可选）", "Capability Token (optional)")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onConnectRemote(remoteUrl, remoteToken) },
                        colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                        shape = codexSquircle(CodexRadii.Button),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(tr("连接远程主机", "Connect Remote"))
                    }
                    OutlinedButton(
                        onClick = onReconnectLocal,
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Text(tr("切回本机双系统", "Local Dual-OS"), color = p.ink)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SideChatSheet(
    activeCwd: String?,
    onSendToMainDraft: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var draft by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = p.surfaceElevated) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(tr("Side Chat 旁路速记", "Side Chat Scratchpad"), style = MaterialTheme.typography.titleMedium, color = p.ink)
            Text(
                text = tr("在不打断当前运行回合的前提下草拟问题或上下文，随后一键送入主线程。", "Draft follow-ups or context notes without interrupting the running turn, then send to main thread."),
                style = MaterialTheme.typography.bodyMedium,
                color = p.inkSecondary,
            )
            if (!activeCwd.isNullOrBlank()) {
                Text(activeCwd, style = CodexTabularMonoStyle, color = p.inkMuted)
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(tr("写下你的旁路问题或待发指令…", "Draft a side note or follow-up…"), color = p.inkMuted) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(tr("关闭", "Close"), color = p.inkSecondary) }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onSendToMainDraft(draft) },
                    enabled = draft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                    shape = codexSquircle(CodexRadii.Button),
                ) {
                    Text(tr("注入主输入框", "Send to Composer"))
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}
