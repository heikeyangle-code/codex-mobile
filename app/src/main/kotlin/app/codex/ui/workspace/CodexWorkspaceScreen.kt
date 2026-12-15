package app.codex.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.terminal.CodexTerminalManager
import app.codex.core.terminal.TerminalPane
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.chat.CodexChatController
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.rememberCodexHaptics
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.FolderGit2
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Terminal
import kotlinx.coroutines.launch
import com.composables.icons.lucide.X

/**
 * Deck 2: Immersive Multi-Tool Engineering Workbench (Fullscreen on phone, Split Right Pane on sw >= 600dp).
 * Houses:
 *  1. Diff / Code Review (`CodexDiffReviewPane`)
 *  2. Files & Artifact Previewer (`CodexFilesPreviewPane`)
 *  3. Multi-Tab Native 60fps PTY Terminal (`MultiTabTerminalPane`)
 *  4. Lazy On-Demand In-App Browser with 2× Loupe & Visual Annotate (`CodexBrowserAnnotatePane`)
 */
@Composable
fun CodexDeck2Workbench(
    showBackToChat: Boolean,
    onBackToChat: () -> Unit,
    onAttachFileToChat: (name: String, guestPath: String) -> Unit,
    onAttachImageToChat: (guestPath: String) -> Unit = {},
    onSendPromptToChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val haptics = rememberCodexHaptics()
    val controller = CodexWorkspaceController.shared
    val state by controller.state.collectAsState()
    val chatSession by CodexChatController.shared.session.collectAsState()

    val watchScope = rememberCoroutineScope()

    LaunchedEffect(state.selectedTab) {
        if (state.selectedTab == CodexWorkspaceController.WorkspaceTab.Files && state.currentGuestDir.isEmpty()) {
            controller.browseDefault(ctx)
        } else if (state.selectedTab == CodexWorkspaceController.WorkspaceTab.Diff && state.gitDiffText.isEmpty()) {
            controller.refreshGitDiff(ctx)
        } else if (state.selectedTab == CodexWorkspaceController.WorkspaceTab.Terminal && CodexTerminalManager.tabs.isEmpty()) {
            CodexTerminalManager.createTab(ctx)
        }
    }

    // Live fs/watch + fs/unwatch subscription for Deck 2 File Browser
    DisposableEffect(state.selectedTab, state.currentGuestDir) {
        val watchPath = state.currentGuestDir
        val shouldWatch = state.selectedTab == CodexWorkspaceController.WorkspaceTab.Files && watchPath.isNotBlank()
        val watchId = "deck2_files_${watchPath.hashCode()}"
        if (shouldWatch) {
            watchScope.launch {
                val client = CodexAppServerHost.shared.client ?: return@launch
                runCatching { client.workspace.watch(watchId = watchId, path = watchPath) }
            }
        }
        onDispose {
            if (shouldWatch) {
                watchScope.launch {
                    val client = CodexAppServerHost.shared.client ?: return@launch
                    runCatching { client.workspace.unwatch(watchId) }
                }
            }
        }
    }

    // Auto-refresh Deck 2 File Browser when server emits fs/changed
    LaunchedEffect(chatSession.fsRefreshEpoch) {
        if (chatSession.fsRefreshEpoch > 0L &&
            state.selectedTab == CodexWorkspaceController.WorkspaceTab.Files &&
            state.currentGuestDir.isNotBlank()
        ) {
            controller.quickJump(ctx, state.currentGuestDir)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // --- Top Deck 2 Floating Pill Segmented Chrome Bar (1:1 Codex Desktop Workbench) ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .clip(codexSquircle(CodexRadii.Pill))
                .background(p.surfaceDock)
                .border(0.75.dp, p.borderStrong, codexSquircle(CodexRadii.Pill))
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (showBackToChat) {
                IconButton(onClick = onBackToChat, modifier = Modifier.size(34.dp)) {
                    Icon(Lucide.ArrowLeft, null, tint = p.ink, modifier = Modifier.size(18.dp))
                }
            }
            val tabs = listOf(
                Triple(CodexWorkspaceController.WorkspaceTab.Diff, Lucide.GitCompare, tr("审查", "Diff")),
                Triple(CodexWorkspaceController.WorkspaceTab.Files, Lucide.FileCode2, tr("文件", "Files")),
                Triple(CodexWorkspaceController.WorkspaceTab.Terminal, Lucide.Terminal, tr("终端", "Term")),
                Triple(CodexWorkspaceController.WorkspaceTab.Browser, Lucide.Globe, tr("预览", "Web")),
            )
            tabs.forEach { (tab, icon, label) ->
                val selected = state.selectedTab == tab
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(codexSquircle(CodexRadii.Pill))
                        .background(if (selected) p.surfaceRaised else Color.Transparent)
                        .border(
                            width = if (selected) 0.75.dp else 0.dp,
                            color = if (selected) p.borderStrong else Color.Transparent,
                            shape = codexSquircle(CodexRadii.Pill),
                        )
                        .clickable { controller.selectTab(ctx, tab) }
                        .padding(vertical = 7.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        icon,
                        null,
                        tint = if (selected) p.accent else p.inkSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                        color = if (selected) p.ink else p.inkSecondary,
                        maxLines = 1,
                    )
                }
            }
        }

        // Cross-Deck Urgent Approval Banner (never miss a blocking Deck 1 approval while in Deck 2)
        if (chatSession.pendingRequests.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.warningSoft)
                    .clickable(onClick = onBackToChat)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.ShieldAlert, null, tint = p.warning, modifier = Modifier.size(15.dp))
                Text(
                    text = tr(
                        "Codex 正在等待审批（${chatSession.pendingRequests.size} 项）",
                        "Codex needs approval (${chatSession.pendingRequests.size})",
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = p.warning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Pill))
                        .background(p.warning)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = tr("去处理", "Review"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = Color.White,
                    )
                }
            }
        } else if (chatSession.turnInFlight) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.accentSoft)
                    .clickable(onClick = onBackToChat)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(Lucide.Activity, null, tint = p.accent, modifier = Modifier.size(13.dp))
                Text(
                    text = tr("Codex 正在后台执行任务…", "Codex is working in chat…"),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = p.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (showBackToChat) {
                    Text(
                        text = tr("返回对话", "Open chat"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = p.accent,
                    )
                }
            }
        }

        // Unified Workspace Repo, Branch & Live Diff Context Strip
        val repoFolder = chatSession.activeCwd?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: state.currentGuestDir.substringAfterLast('/').takeIf { it.isNotBlank() }
        if (!repoFolder.isNullOrBlank() || state.gitBranchName.isNotBlank() || chatSession.diffStats.hasChanges) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surface)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!repoFolder.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Lucide.FolderGit2, null, tint = p.inkMuted, modifier = Modifier.size(12.dp))
                        Text(
                            text = repoFolder,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                            color = p.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (state.gitBranchName.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Lucide.GitBranch, null, tint = p.accent, modifier = Modifier.size(11.dp))
                        Text(
                            text = state.gitBranchName,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (chatSession.diffStats.hasChanges) {
                    Text("+${chatSession.diffStats.added}", style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.diffAddedFg)
                    Text("-${chatSession.diffStats.removed}", style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.diffRemovedFg)
                }
                Row(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Pill))
                        .background(p.surfaceWell)
                        .border(0.5.dp, p.border, codexSquircle(CodexRadii.Pill))
                        .clickable {
                            onSendPromptToChat("/review")
                            if (showBackToChat) onBackToChat()
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(11.dp))
                    Text(
                        text = tr("AI 审查", "AI Review"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = p.inkSecondary,
                    )
                }
            }
        }

        // Inline workbench toast banner
        val msg = state.errorMessage ?: state.statusMessage
        if (!msg.isNullOrBlank()) {
            val isErr = state.errorMessage != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isErr) p.dangerSoft else p.accentSoft)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isErr) p.danger else p.accent,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    Lucide.X,
                    null,
                    tint = p.inkMuted,
                    modifier = Modifier.size(14.dp).clickable { controller.clearBanner() },
                )
            }
        }

        HorizontalDivider(color = p.borderLight)

        // --- Active Tool Content ---
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (state.selectedTab) {
                CodexWorkspaceController.WorkspaceTab.Diff -> DiffReviewPane(
                    state = state,
                    onRefresh = { controller.refreshGitDiff(ctx) },
                    onScopeChange = { controller.setDiffScope(ctx, it) },
                    onToggleWrap = { controller.toggleWrapDiff() },
                    onToggleSplit = { controller.toggleSplitDiff() },
                    onAutoSetSplit = { controller.setSplitDiffMode(it) },
                    onToggleCollapseTests = { controller.toggleCollapseTests() },
                    onStageAll = {
                        haptics.approveConfirm()
                        controller.stageAll(ctx)
                    },
                    onRevertAll = {
                        haptics.declineReject()
                        controller.revertAll(ctx)
                    },
                    onStageFile = { rel ->
                        haptics.swipeDetent(true)
                        controller.stageFile(ctx, rel)
                    },
                    onRevertFile = { rel ->
                        haptics.declineReject()
                        controller.revertFile(ctx, rel)
                    },
                    onStageHunk = { file, hunk ->
                        haptics.swipeDetent(true)
                        controller.stageHunk(ctx, file, hunk)
                    },
                    onRevertHunk = { file, hunk ->
                        haptics.declineReject()
                        controller.revertHunk(ctx, file, hunk)
                    },
                    onCommitStaged = { commitMsg ->
                        haptics.approveConfirm()
                        controller.commitStaged(ctx, commitMsg)
                    },
                    onAddAnnotation = { file, line, snippet, comment ->
                        controller.addInlineAnnotation(file, line, snippet, comment)
                    },
                    onRemoveAnnotation = { id -> controller.removeInlineAnnotation(id) },
                    onSendBatchedAnnotations = {
                        controller.consumeAnnotationsPrompt()?.let { prompt ->
                            haptics.approveConfirm()
                            onSendPromptToChat(prompt)
                            if (showBackToChat) onBackToChat()
                        }
                    },
                )

                CodexWorkspaceController.WorkspaceTab.Files -> FilesAndPreviewPane(
                    state = state,
                    onBrowseUp = { controller.navigateUp(ctx) },
                    onQuickJump = { controller.quickJump(ctx, it) },
                    onCreateFile = { controller.createNewFile(ctx, it) },
                    onCreateFolder = { controller.createNewFolder(ctx, it) },
                    onDeleteEntry = { controller.deleteEntry(ctx, it) },
                    onSearchRipgrep = { controller.searchRipgrep(ctx, it) },
                    onOpenDir = { controller.openDirEntry(ctx, it) },
                    onOpenFile = { controller.openFile(it) },
                    onOpenGuestPath = { controller.openGuestPath(ctx, it) },
                    onCloseFile = { controller.closeFile() },
                    onSaveFile = { controller.saveSelectedFile(it) },
                    onAttachToChat = { name, path ->
                        onAttachFileToChat(name, path)
                        if (showBackToChat) onBackToChat()
                    },
                    onAttachImageAndPrompt = { guestPath, prompt ->
                        onAttachImageToChat(guestPath)
                        onSendPromptToChat(prompt)
                        if (showBackToChat) onBackToChat()
                    },
                    onOpenTerminalHere = { guestDir ->
                        CodexTerminalManager.createTab(ctx, guestCwd = guestDir)
                        controller.selectTab(ctx, CodexWorkspaceController.WorkspaceTab.Terminal)
                    },
                )

                CodexWorkspaceController.WorkspaceTab.Terminal -> MultiTabTerminalPane()

                CodexWorkspaceController.WorkspaceTab.Browser -> CodexBrowserAnnotatePane(
                    url = state.browserUrl,
                    annotateEnabled = state.browserAnnotateEnabled,
                    desktopMode = state.browserDesktopMode,
                    haptics = haptics,
                    onUrlChange = { controller.updateBrowserUrl(it) },
                    onToggleAnnotate = { controller.toggleBrowserAnnotate() },
                    onToggleDesktopMode = { controller.toggleBrowserDesktopMode() },
                    onAttachScreenshotToChat = { pngPath -> onAttachImageToChat(pngPath) },
                    onSendAnnotationToChat = { prompt ->
                        onSendPromptToChat(prompt)
                        if (showBackToChat) onBackToChat()
                    },
                )
            }
        }
    }
}

@Composable
private fun MultiTabTerminalPane() {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val tabs = CodexTerminalManager.tabs
    val active = CodexTerminalManager.activeTab

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceWell)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val selected = active?.id == tab.id
                Row(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(if (selected) p.surfaceRaised else p.surface)
                        .border(0.75.dp, if (selected) p.accent else p.border, codexSquircle(CodexRadii.Button))
                        .clickable { CodexTerminalManager.selectTab(tab.id) }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tab.title.ifBlank { "bash #${tab.id}" },
                        style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                        color = if (selected) p.ink else p.inkSecondary,
                        maxLines = 1,
                    )
                    if (tabs.size > 1) {
                        Spacer(Modifier.width(5.dp))
                        Icon(
                            Lucide.X,
                            null,
                            tint = p.inkMuted,
                            modifier = Modifier.size(12.dp).clickable { CodexTerminalManager.closeTab(tab.id) },
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(p.accentSoft)
                    .clickable { CodexTerminalManager.createTab(ctx) }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                Icon(Lucide.Plus, null, tint = p.accent, modifier = Modifier.size(14.dp))
            }
            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(p.surface)
                    .clickable { CodexTerminalManager.sendText("codex --version\n") }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                Text("codex -V", style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.inkSecondary)
            }
        }

        TerminalPane(
            tab = active,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

@Composable
internal fun SmallToolbarToggle(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .clip(codexSquircle(CodexRadii.Button))
            .background(if (active) p.accentSoft else p.surface)
            .border(0.75.dp, if (active) p.accent else p.border, codexSquircle(CodexRadii.Button))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (active) p.accent else p.inkSecondary, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp), color = if (active) p.accent else p.inkSecondary)
    }
}
