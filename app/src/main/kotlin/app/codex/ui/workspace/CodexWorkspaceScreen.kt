package app.codex.ui.workspace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.CodeHighlightCache
import app.codex.core.render.DiffLineKind
import app.codex.core.render.DiffParser
import app.codex.core.render.LocalRenderStyle
import app.codex.core.terminal.CodexTerminalManager
import app.codex.core.terminal.TerminalPane
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.rememberCodexHaptics
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.AtSign
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.WrapText
import com.composables.icons.lucide.X

/**
 * Deck 2: Immersive Multi-Tool Engineering Workbench (Fullscreen on phone, Split Right Pane on sw >= 600dp).
 * Houses:
 *  1. Diff / Code Review (Unified/Split, wrap, collapse tests, Stage/Revert, line `+` Inline Annotations batch bar)
 *  2. Files & Artifact Previewer (breadcrumbs, ripgrep live search, syntax viewer/editor, ZIP stream browser)
 *  3. Multi-Tab Native 60fps PTY Terminal
 *  4. Lazy On-Demand In-App Browser with DOM Annotate / Adjust inspector
 */
@Composable
fun CodexDeck2Workbench(
    showBackToChat: Boolean,
    onBackToChat: () -> Unit,
    onAttachFileToChat: (name: String, guestPath: String) -> Unit,
    onSendPromptToChat: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val haptics = rememberCodexHaptics()
    val controller = CodexWorkspaceController.shared
    val state by controller.state.collectAsState()

    LaunchedEffect(state.selectedTab) {
        if (state.selectedTab == CodexWorkspaceController.WorkspaceTab.Files && state.currentGuestDir.isEmpty()) {
            controller.browseDefault(ctx)
        } else if (state.selectedTab == CodexWorkspaceController.WorkspaceTab.Diff && state.gitDiffText.isEmpty()) {
            controller.refreshGitDiff(ctx)
        } else if (state.selectedTab == CodexWorkspaceController.WorkspaceTab.Terminal && CodexTerminalManager.tabs.isEmpty()) {
            CodexTerminalManager.createTab(ctx)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // --- Top Deck 2 Chrome Bar (Back + 4-Tool Segmented Bar) ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceWell)
                .padding(horizontal = 8.dp, vertical = 6.dp),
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
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(if (selected) p.surfaceRaised else Color.Transparent)
                        .border(
                            width = if (selected) 0.75.dp else 0.dp,
                            color = if (selected) p.border else Color.Transparent,
                            shape = codexSquircle(CodexRadii.Button),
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
                    onAddAnnotation = { file, line, snippet, comment ->
                        controller.addInlineAnnotation(file, line, snippet, comment)
                    },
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
                    onSearchRipgrep = { controller.searchRipgrep(ctx, it) },
                    onOpenDir = { controller.browseHostDir(ctx, it.hostFile) },
                    onOpenFile = { controller.openFile(it) },
                    onOpenGuestPath = { controller.openGuestPath(ctx, it) },
                    onCloseFile = { controller.closeFile() },
                    onSaveFile = { controller.saveSelectedFile(it) },
                    onAttachToChat = { name, path ->
                        onAttachFileToChat(name, path)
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
                    onSendAnnotationToChat = { prompt ->
                        onSendPromptToChat(prompt)
                        if (showBackToChat) onBackToChat()
                    },
                )
            }
        }
    }
}

private data class ParsedDiffFileSection(
    val filePath: String,
    val rawDiff: String,
    val isTestFile: Boolean,
)

@Composable
private fun DiffReviewPane(
    state: CodexWorkspaceController.WorkspaceUiState,
    onRefresh: () -> Unit,
    onScopeChange: (CodexWorkspaceController.DiffScope) -> Unit,
    onToggleWrap: () -> Unit,
    onToggleCollapseTests: () -> Unit,
    onStageAll: () -> Unit,
    onRevertAll: () -> Unit,
    onStageFile: (String) -> Unit,
    onRevertFile: (String) -> Unit,
    onAddAnnotation: (filePath: String, lineNumber: Int?, snippet: String, comment: String) -> Unit,
    onSendBatchedAnnotations: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val sections = remember(state.gitDiffText) { splitUnifiedDiffByFile(state.gitDiffText) }
    var annotationTarget by remember { mutableStateOf<Triple<String, Int?, String>?>(null) }
    var annotationText by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        // Scope & Review Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val scopes = listOf(
                CodexWorkspaceController.DiffScope.Unstaged to tr("未暂存", "Unstaged"),
                CodexWorkspaceController.DiffScope.Staged to tr("已暂存", "Staged"),
                CodexWorkspaceController.DiffScope.LastTurn to tr("本轮变更", "Last Turn"),
            )
            scopes.forEach { (sc, label) ->
                val active = state.diffScope == sc
                Box(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Pill))
                        .background(if (active) p.accentSoft else p.surface)
                        .border(0.75.dp, if (active) p.accent else p.border, codexSquircle(CodexRadii.Pill))
                        .clickable { onScopeChange(sc) }
                        .padding(horizontal = 9.dp, vertical = 5.dp),
                ) {
                    Text(label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp), color = if (active) p.accent else p.inkSecondary)
                }
            }

            SmallToolbarToggle(icon = Lucide.WrapText, label = tr("换行", "Wrap"), active = state.wrapDiffLines, onClick = onToggleWrap)
            SmallToolbarToggle(icon = Lucide.Archive, label = tr("折测试", "Tests"), active = state.collapseTestFiles, onClick = onToggleCollapseTests)
            SmallToolbarToggle(icon = Lucide.Check, label = tr("全暂存", "Stage All"), active = false, onClick = onStageAll)
            SmallToolbarToggle(icon = Lucide.RotateCcw, label = tr("全回滚", "Revert"), active = false, onClick = onRevertAll)
            SmallToolbarToggle(icon = Lucide.RefreshCw, label = tr("刷新", "Sync"), active = false, onClick = onRefresh)
        }

        HorizontalDivider(color = p.borderLight)

        if (sections.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Lucide.GitCompare, null, tint = p.inkMuted, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (state.loading) tr("正在拉取 Git 变更…", "Loading git diff…")
                        else tr("当前工作区干净，暂无差异", "Working tree clean — no diff"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.inkMuted,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(sections, key = { it.filePath }) { sec ->
                    DiffFileCard(
                        section = sec,
                        wrapLines = state.wrapDiffLines,
                        defaultCollapsed = state.collapseTestFiles && sec.isTestFile,
                        onStage = { onStageFile(sec.filePath) },
                        onRevert = { onRevertFile(sec.filePath) },
                        onTapLineAnnotate = { lineNum, text ->
                            annotationTarget = Triple(sec.filePath, lineNum, text)
                            annotationText = ""
                        },
                    )
                }
            }
        }

        // Batched Inline Annotations Send Bar
        if (state.inlineAnnotations.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceElevated)
                    .border(0.75.dp, p.accent.copy(alpha = 0.45f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.MessageSquarePlus, null, tint = p.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = tr("已积累 ${state.inlineAnnotations.size} 条行内批注", "${state.inlineAnnotations.size} inline review comments ready"),
                    style = MaterialTheme.typography.labelMedium,
                    color = p.ink,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onSendBatchedAnnotations,
                    colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                    shape = codexSquircle(CodexRadii.Button),
                ) {
                    Icon(Lucide.Send, null, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr("批量发给 Codex", "Send to Agent"))
                }
            }
        }
    }

    annotationTarget?.let { (filePath, lineNum, snippet) ->
        AlertDialog(
            onDismissRequest = { annotationTarget = null },
            containerColor = p.surfaceElevated,
            title = {
                Text(
                    text = tr("添加行内代码批注", "Inline Code Annotation"),
                    color = p.ink,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (lineNum != null) "$filePath:$lineNum" else filePath,
                        style = CodexTabularMonoStyle,
                        color = p.accent,
                    )
                    if (snippet.isNotBlank()) {
                        Text(
                            text = snippet.take(100),
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.inkSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(p.codeBg, codexSquircle(CodexRadii.Code))
                                .padding(8.dp),
                        )
                    }
                    OutlinedTextField(
                        value = annotationText,
                        onValueChange = { annotationText = it },
                        placeholder = { Text(tr("写下评审意见或修改指令…", "Write review comment…"), color = p.inkMuted) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onAddAnnotation(filePath, lineNum, snippet, annotationText)
                        annotationTarget = null
                    },
                    enabled = annotationText.isNotBlank(),
                ) {
                    Text(tr("加入批量队列", "Add Comment"), color = p.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { annotationTarget = null }) {
                    Text(tr("取消", "Cancel"), color = p.inkSecondary)
                }
            },
        )
    }
}

@Composable
private fun DiffFileCard(
    section: ParsedDiffFileSection,
    wrapLines: Boolean,
    defaultCollapsed: Boolean,
    onStage: () -> Unit,
    onRevert: () -> Unit,
    onTapLineAnnotate: (Int?, String) -> Unit,
) {
    val p = LocalCodexPalette.current
    var collapsed by remember(section.filePath, defaultCollapsed) { mutableStateOf(defaultCollapsed) }
    var dragX by remember(section.filePath) { mutableFloatStateOf(0f) }
    val hunks = remember(section.rawDiff) { DiffParser.parse(section.rawDiff) }
    val shape = codexSquircle(CodexRadii.Panel)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surface, shape)
            .border(0.75.dp, p.border, shape),
    ) {
        // File Header (swipe right to Stage, swipe left to Revert)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    when {
                        dragX > 60f -> p.successSoft
                        dragX < -60f -> p.dangerSoft
                        else -> p.surfaceWell
                    },
                )
                .pointerInput(section.filePath) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            when {
                                dragX > 90f -> onStage()
                                dragX < -90f -> onRevert()
                            }
                            dragX = 0f
                        },
                        onDragCancel = { dragX = 0f },
                        onHorizontalDrag = { _, delta -> dragX += delta },
                    )
                }
                .clickable { collapsed = !collapsed }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                text = section.filePath,
                style = CodexTabularMonoStyle.copy(fontWeight = FontWeight.SemiBold),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = tr("暂存", "Stage"),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = p.success,
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .clickable(onClick = onStage)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            Text(
                text = tr("回滚", "Revert"),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = p.danger,
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .clickable(onClick = onRevert)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        if (!collapsed) {
            val contentModifier = if (wrapLines) {
                Modifier.fillMaxWidth().background(p.codeBg)
            } else {
                Modifier.fillMaxWidth().background(p.codeBg).horizontalScroll(rememberScrollState())
            }
            Column(modifier = contentModifier.padding(vertical = 4.dp)) {
                hunks.forEach { hunk ->
                    Text(
                        text = hunk.header,
                        style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                        color = p.accentIcon,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                    hunk.lines.forEach { line ->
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
                        val ln = line.newLineNumber ?: line.oldLineNumber
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .clickable { onTapLineAnnotate(ln, line.text) }
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = (ln?.toString() ?: "").padStart(4, ' '),
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.inkMuted,
                                modifier = Modifier.width(34.dp),
                            )
                            Text(
                                text = "+",
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.accent.copy(alpha = 0.65f),
                                modifier = Modifier.width(14.dp),
                            )
                            Text(
                                text = "$prefix${line.text}",
                                style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                                color = fg,
                                softWrap = wrapLines,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilesAndPreviewPane(
    state: CodexWorkspaceController.WorkspaceUiState,
    onBrowseUp: () -> Unit,
    onQuickJump: (String) -> Unit,
    onSearchRipgrep: (String) -> Unit,
    onOpenDir: (CodexWorkspaceController.FileEntry) -> Unit,
    onOpenFile: (CodexWorkspaceController.FileEntry) -> Unit,
    onOpenGuestPath: (String) -> Unit,
    onCloseFile: () -> Unit,
    onSaveFile: (String) -> Unit,
    onAttachToChat: (String, String) -> Unit,
    onOpenTerminalHere: (String) -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val renderStyle = LocalRenderStyle.current

    if (state.selectedFile != null) {
        val file = state.selectedFile
        var editing by remember(file.guestPath) { mutableStateOf(false) }
        var draft by remember(file.guestPath, state.selectedFileContent) { mutableStateOf(state.selectedFileContent) }
        val ext = file.name.substringAfterLast('.', "")
        val highlighted = remember(state.selectedFileContent, ext, renderStyle) {
            CodeHighlightCache.highlight(state.selectedFileContent, ext, renderStyle.syntax, renderStyle.isDark)
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // File preview header + breadcrumb + actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceWell)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCloseFile, modifier = Modifier.size(30.dp)) {
                    Icon(Lucide.ArrowLeft, null, tint = p.ink, modifier = Modifier.size(16.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(file.name, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = p.ink, maxLines = 1)
                    Text(file.guestPath, style = CodexTabularMonoStyle.copy(fontSize = 10.sp), color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onAttachToChat(file.name, file.guestPath) }, modifier = Modifier.size(30.dp)) {
                    Icon(Lucide.AtSign, null, tint = p.accent, modifier = Modifier.size(15.dp))
                }
                if (state.zipEntries.isEmpty()) {
                    if (editing) {
                        IconButton(
                            onClick = {
                                onSaveFile(draft)
                                editing = false
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(Lucide.Save, null, tint = p.success, modifier = Modifier.size(16.dp))
                        }
                    } else {
                        IconButton(onClick = { editing = true }, modifier = Modifier.size(30.dp)) {
                            Icon(Lucide.Pencil, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            if (state.zipEntries.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item(key = "zip_hdr") {
                        Text(tr("压缩包内文件目录（免解压只读）", "Archive Contents (Stream Preview)"), style = MaterialTheme.typography.labelMedium, color = p.accent)
                    }
                    items(state.zipEntries) { entry ->
                        Text(entry, style = CodexTabularMonoStyle, color = p.inkSecondary, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            } else if (editing) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    textStyle = CodexTabularMonoStyle.copy(color = p.ink),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp),
                )
            } else {
                val lines = remember(state.selectedFileContent) { state.selectedFileContent.split('\n') }
                if (state.highlightLineNumber != null) {
                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth().background(p.codeBg).padding(8.dp)) {
                        itemsIndexed(lines) { idx, line ->
                            val ln = idx + 1
                            val isTarget = ln == state.highlightLineNumber
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isTarget) p.accentSoft else Color.Transparent)
                                    .padding(vertical = 1.dp),
                            ) {
                                Text(ln.toString().padStart(4, ' '), style = CodexTabularMonoStyle, color = p.inkMuted, modifier = Modifier.width(38.dp))
                                Text(line, style = CodexTabularMonoStyle, color = p.ink)
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(p.codeBg)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        Text(text = highlighted, style = CodexTabularMonoStyle)
                    }
                }
            }
        }
        return
    }

    // Directory Explorer + Breadcrumbs + Ripgrep Filter
    Column(modifier = Modifier.fillMaxSize()) {
        // Horizontal Breadcrumb rail
        val segments = remember(state.currentGuestDir) {
            state.currentGuestDir.split('/').filter { it.isNotBlank() }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceWell)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "..",
                style = CodexTabularMonoStyle,
                color = p.accent,
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .clickable(onClick = onBrowseUp)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            segments.forEachIndexed { idx, seg ->
                Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(12.dp))
                val full = "/" + segments.take(idx + 1).joinToString("/")
                Text(
                    text = seg,
                    style = CodexTabularMonoStyle,
                    color = if (idx == segments.lastIndex) p.ink else p.inkSecondary,
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Button))
                        .clickable { onQuickJump(full) }
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = tr("在此开终端", "Term Here"),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = p.accent,
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(p.accentSoft)
                    .clickable { onOpenTerminalHere(state.currentGuestDir) }
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
        }

        // Ripgrep Live Search Box
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.ripgrepQuery,
                onValueChange = onSearchRipgrep,
                leadingIcon = { Icon(Lucide.Search, null, tint = p.inkMuted, modifier = Modifier.size(15.dp)) },
                placeholder = { Text(tr("ripgrep 实时模糊检索文件…", "Fuzzy search files with ripgrep…"), color = p.inkMuted) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (state.ripgrepQuery.isNotBlank() && state.ripgrepResults.isNotEmpty()) {
                items(state.ripgrepResults, key = { "rg_${it.path}" }) { hit ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(p.surface)
                            .clickable { onOpenGuestPath(hit.path) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(hit.path, style = CodexTabularMonoStyle, color = p.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(
                            Lucide.AtSign,
                            null,
                            tint = p.accent,
                            modifier = Modifier.size(15.dp).clickable { onAttachToChat(hit.fileName.ifBlank { hit.path.substringAfterLast('/') }, hit.path) },
                        )
                    }
                }
            } else {
                items(state.entries, key = { it.guestPath }) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(p.surface)
                            .clickable { if (entry.isDirectory) onOpenDir(entry) else onOpenFile(entry) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (entry.isDirectory) Lucide.Folder else Lucide.FileCode2,
                            contentDescription = null,
                            tint = if (entry.isDirectory) p.accent else p.inkSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!entry.isDirectory) {
                            Icon(
                                Lucide.Copy,
                                null,
                                tint = p.inkMuted,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("path", entry.guestPath))
                                    },
                            )
                            Spacer(Modifier.width(10.dp))
                            Icon(
                                Lucide.AtSign,
                                null,
                                tint = p.accent,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clickable { onAttachToChat(entry.name, entry.guestPath) },
                            )
                        }
                    }
                }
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
        // Multi-tab strip + quick actions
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
private fun SmallToolbarToggle(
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

private fun splitUnifiedDiffByFile(rawDiff: String): List<ParsedDiffFileSection> {
    if (rawDiff.isBlank()) return emptyList()
    val lines = rawDiff.lines()
    val result = mutableListOf<ParsedDiffFileSection>()
    var currentPath = "changes.patch"
    val buf = StringBuilder()

    fun flush() {
        val text = buf.toString().trim()
        if (text.isNotBlank()) {
            val lower = currentPath.lowercase()
            val isTest = lower.contains("test") || lower.contains("spec")
            result += ParsedDiffFileSection(filePath = currentPath, rawDiff = text, isTestFile = isTest)
        }
        buf.clear()
    }

    for (line in lines) {
        if (line.startsWith("diff --git ")) {
            flush()
            val afterB = line.substringAfter(" b/", "").trim()
            currentPath = afterB.ifBlank { line.removePrefix("diff --git ").trim() }
        }
        buf.appendLine(line)
    }
    flush()
    return result
}
