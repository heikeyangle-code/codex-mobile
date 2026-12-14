package app.codex.ui.workspace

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.DiffHunk
import app.codex.core.render.DiffLine
import app.codex.core.render.DiffLineKind
import app.codex.core.render.DiffParser
import app.codex.core.render.WordDiff
import app.codex.core.render.WordDiffSpan
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Archive
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Columns2
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.GitCommitHorizontal
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.WrapText

private data class ParsedDiffFileSection(
    val filePath: String,
    val rawDiff: String,
    val isTestFile: Boolean,
)

private data class SplitRowPair(
    val left: DiffLine?,
    val right: DiffLine?,
    val leftHighlights: List<WordDiffSpan> = emptyList(),
    val rightHighlights: List<WordDiffSpan> = emptyList(),
)

/**
 * Deck 2 Code Review & Git Diff Pane:
 * - Unstaged / Staged / Last Turn / Remote (`gitDiffToRemote`) scope pills
 * - Unified & Split side-by-side Diff (auto-enables Split on sw >= 600dp)
 * - Per-file +N/-M counts, "Viewed" checkmarks, and Revert All confirmation guard
 * - File-level AND Hunk-level Stage/Revert, Git Commit Bar, and Batched Inline Annotations
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiffReviewPane(
    state: CodexWorkspaceController.WorkspaceUiState,
    onRefresh: () -> Unit,
    onScopeChange: (CodexWorkspaceController.DiffScope) -> Unit,
    onToggleWrap: () -> Unit,
    onToggleSplit: () -> Unit,
    onAutoSetSplit: (Boolean) -> Unit,
    onToggleCollapseTests: () -> Unit,
    onStageAll: () -> Unit,
    onRevertAll: () -> Unit,
    onStageFile: (String) -> Unit,
    onRevertFile: (String) -> Unit,
    onStageHunk: (String, DiffHunk) -> Unit,
    onRevertHunk: (String, DiffHunk) -> Unit,
    onCommitStaged: (String) -> Unit,
    onAddAnnotation: (filePath: String, lineNumber: Int?, snippet: String, comment: String) -> Unit,
    onRemoveAnnotation: (String) -> Unit,
    onSendBatchedAnnotations: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    var splitInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(screenWidthDp) {
        if (!splitInitialized) {
            splitInitialized = true
            if (screenWidthDp >= 600) onAutoSetSplit(true)
        }
    }

    val sections = remember(state.gitDiffText) { splitUnifiedDiffByFile(state.gitDiffText) }
    var annotationTarget by remember { mutableStateOf<Triple<String, Int?, String>?>(null) }
    var annotationText by remember { mutableStateOf("") }
    var showAnnotationsSheet by remember { mutableStateOf(false) }
    var showCommitBar by remember { mutableStateOf(false) }
    var commitMessage by remember { mutableStateOf("") }
    var showRevertAllConfirm by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Tier 1: Clean Segmented Scope Track + Sync Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, top = 7.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val scopes = listOf(
                CodexWorkspaceController.DiffScope.Unstaged to tr("未暂存", "Unstaged"),
                CodexWorkspaceController.DiffScope.Staged to tr("已暂存", "Staged"),
                CodexWorkspaceController.DiffScope.LastTurn to tr("本轮", "Last Turn"),
                CodexWorkspaceController.DiffScope.Remote to tr("远程", "Remote"),
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(codexSquircle(10.dp))
                    .background(p.surfaceWell)
                    .border(0.5.dp, p.border, codexSquircle(10.dp))
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                scopes.forEach { (sc, label) ->
                    val active = state.diffScope == sc
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(codexSquircle(8.dp))
                            .background(if (active) p.surfaceRaised else Color.Transparent)
                            .clickable { onScopeChange(sc) }
                            .padding(vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (active) p.ink else p.inkSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            SmallToolbarToggle(icon = Lucide.RefreshCw, label = tr("刷新", "Sync"), active = false, onClick = onRefresh)
        }

        // Tier 2: View Options & Batch Git Actions
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SmallToolbarToggle(icon = Lucide.Columns2, label = if (state.splitDiffMode) tr("分栏", "Split") else tr("统一", "Unified"), active = state.splitDiffMode, onClick = onToggleSplit)
            SmallToolbarToggle(icon = Lucide.WrapText, label = tr("换行", "Wrap"), active = state.wrapDiffLines, onClick = onToggleWrap)
            SmallToolbarToggle(icon = Lucide.Archive, label = tr("折测试", "Tests"), active = state.collapseTestFiles, onClick = onToggleCollapseTests)
            SmallToolbarToggle(icon = Lucide.Check, label = tr("全暂存", "Stage All"), active = false, onClick = onStageAll)
            SmallToolbarToggle(icon = Lucide.RotateCcw, label = tr("全回滚", "Revert"), active = false, onClick = { showRevertAllConfirm = true })
            SmallToolbarToggle(icon = Lucide.GitCommitHorizontal, label = tr("提交", "Commit"), active = showCommitBar, onClick = { showCommitBar = !showCommitBar })
        }

        // Optional Git Branch + Commit Bar
        if (showCommitBar || state.gitBranchName.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceWell)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.GitBranch, null, tint = p.accent, modifier = Modifier.size(13.dp))
                Text(
                    text = state.gitBranchName.ifBlank { "HEAD" },
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                    color = p.ink,
                )
                if (showCommitBar) {
                    CodexInsetField(
                        value = commitMessage,
                        onValueChange = { commitMessage = it },
                        placeholder = tr("输入提交信息…", "Commit message…"),
                        minHeight = 36.dp,
                        monospace = false,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            onCommitStaged(commitMessage)
                            commitMessage = ""
                            showCommitBar = false
                        },
                        enabled = commitMessage.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Text(tr("提交", "Commit"), style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = tr("提交已暂存", "Commit Staged"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.accent,
                        modifier = Modifier.clickable { showCommitBar = true },
                    )
                }
            }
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
                        splitMode = state.splitDiffMode,
                        wrapLines = state.wrapDiffLines,
                        defaultCollapsed = state.collapseTestFiles && sec.isTestFile,
                        onStage = { onStageFile(sec.filePath) },
                        onRevert = { onRevertFile(sec.filePath) },
                        onStageHunk = { hunk -> onStageHunk(sec.filePath, hunk) },
                        onRevertHunk = { hunk -> onRevertHunk(sec.filePath, hunk) },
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
                    .border(0.5.dp, p.accent.copy(alpha = 0.45f))
                    .clickable { showAnnotationsSheet = true }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.MessageSquarePlus, null, tint = p.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = tr("已积累 ${state.inlineAnnotations.size} 条行内批注", "${state.inlineAnnotations.size} inline review comments"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    Text(
                        text = tr("点击查看或删改批注", "Tap to inspect or edit comments"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkMuted,
                    )
                }
                Button(
                    onClick = onSendBatchedAnnotations,
                    colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                    shape = codexSquircle(CodexRadii.Button),
                ) {
                    Icon(Lucide.Send, null, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr("发给 Codex", "Send"))
                }
            }
        }
    }

    if (showRevertAllConfirm) {
        AlertDialog(
            onDismissRequest = { showRevertAllConfirm = false },
            containerColor = p.surfaceElevated,
            title = { Text(tr("确认丢弃全部未暂存改动？", "Revert all unstaged changes?"), color = p.ink) },
            text = {
                Text(
                    text = tr("此操作会运行 `git checkout -- .`，工作区中尚未暂存的修改将不可恢复。", "This runs `git checkout -- .` and permanently discards unstaged edits."),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRevertAllConfirm = false
                        onRevertAll()
                    },
                ) {
                    Text(tr("确认回滚", "Revert All"), color = p.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRevertAllConfirm = false }) {
                    Text(tr("取消", "Cancel"), color = p.inkSecondary)
                }
            },
        )
    }

    annotationTarget?.let { (filePath, lineNum, snippet) ->
        AlertDialog(
            onDismissRequest = { annotationTarget = null },
            containerColor = p.surfaceElevated,
            title = { Text(tr("添加行内代码批注", "Inline Code Annotation"), color = p.ink) },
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
                    CodexInsetField(
                        value = annotationText,
                        onValueChange = { annotationText = it },
                        placeholder = tr("写下评审意见或修改指令…", "Write review comment…"),
                        singleLine = false,
                        minHeight = 72.dp,
                        monospace = false,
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

    if (showAnnotationsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAnnotationsSheet = false },
            containerColor = p.surfaceElevated,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = tr("待发送的行内批注（${state.inlineAnnotations.size}）", "Queued Review Annotations (${state.inlineAnnotations.size})"),
                    style = MaterialTheme.typography.titleMedium,
                    color = p.ink,
                )
                state.inlineAnnotations.forEach { ann ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Panel))
                            .background(p.surface)
                            .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Panel))
                            .padding(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = if (ann.lineNumber != null) "${ann.filePath}:${ann.lineNumber}" else ann.filePath,
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                color = p.accent,
                            )
                            Text(ann.comment, style = MaterialTheme.typography.bodySmall, color = p.ink)
                        }
                        Icon(
                            Lucide.Trash2,
                            null,
                            tint = p.danger,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { onRemoveAnnotation(ann.id) },
                        )
                    }
                }
                Button(
                    onClick = {
                        showAnnotationsSheet = false
                        onSendBatchedAnnotations()
                    },
                    enabled = state.inlineAnnotations.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                    shape = codexSquircle(CodexRadii.Button),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(tr("全部发送给 Codex 修复", "Send All Annotations to Codex"))
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }
}

@Composable
private fun DiffFileCard(
    section: ParsedDiffFileSection,
    splitMode: Boolean,
    wrapLines: Boolean,
    defaultCollapsed: Boolean,
    onStage: () -> Unit,
    onRevert: () -> Unit,
    onStageHunk: (DiffHunk) -> Unit,
    onRevertHunk: (DiffHunk) -> Unit,
    onTapLineAnnotate: (Int?, String) -> Unit,
) {
    val p = LocalCodexPalette.current
    var collapsed by remember(section.filePath, defaultCollapsed) { mutableStateOf(defaultCollapsed) }
    var viewed by remember(section.filePath) { mutableStateOf(false) }
    var dragX by remember(section.filePath) { mutableFloatStateOf(0f) }
    val hunks = remember(section.rawDiff) { DiffParser.parse(section.rawDiff) }
    val stats = remember(hunks) {
        var add = 0
        var rem = 0
        for (h in hunks) for (l in h.lines) {
            if (l.kind == DiffLineKind.Added) add++
            if (l.kind == DiffLineKind.Removed) rem++
        }
        add to rem
    }
    val shape = codexSquircle(CodexRadii.Panel)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surface, shape)
            .border(0.5.dp, p.border, shape),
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
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(Lucide.FileCode2, null, tint = if (viewed) p.success else p.accent, modifier = Modifier.size(14.dp))
            Text(
                text = section.filePath,
                style = CodexTabularMonoStyle.copy(fontWeight = FontWeight.SemiBold),
                color = if (viewed) p.inkMuted else p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (stats.first > 0) Text("+${stats.first}", style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.diffAddedFg)
            if (stats.second > 0) Text("-${stats.second}", style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.diffRemovedFg)
            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(if (viewed) p.successSoft else Color.Transparent)
                    .clickable {
                        viewed = !viewed
                        if (viewed) collapsed = true
                    }
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Icon(Lucide.Check, tr("已审", "Viewed"), tint = if (viewed) p.success else p.inkMuted, modifier = Modifier.size(12.dp))
            }
            Text(
                text = tr("暂存", "Stage"),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = p.success,
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .clickable(onClick = onStage)
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
            Text(
                text = tr("回滚", "Revert"),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = p.danger,
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .clickable(onClick = onRevert)
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }

        if (!collapsed) {
            val contentModifier = if (wrapLines || splitMode) {
                Modifier.fillMaxWidth().background(p.codeBg)
            } else {
                Modifier.fillMaxWidth().background(p.codeBg).horizontalScroll(rememberScrollState())
            }
            Column(modifier = contentModifier.padding(vertical = 4.dp)) {
                hunks.forEach { hunk ->
                    // Hunk header with Hunk-level Stage / Revert (also supports swipe)
                    var hunkDragX by remember(hunk.header) { mutableFloatStateOf(0f) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                when {
                                    hunkDragX > 50f -> p.successSoft
                                    hunkDragX < -50f -> p.dangerSoft
                                    else -> p.surfaceWell.copy(alpha = 0.65f)
                                },
                            )
                            .pointerInput(hunk.header) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        when {
                                            hunkDragX > 80f -> onStageHunk(hunk)
                                            hunkDragX < -80f -> onRevertHunk(hunk)
                                        }
                                        hunkDragX = 0f
                                    },
                                    onDragCancel = { hunkDragX = 0f },
                                    onHorizontalDrag = { _, delta -> hunkDragX += delta },
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = hunk.header,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                            color = p.accentIcon,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = tr("暂存块", "Stage"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = p.success,
                            modifier = Modifier
                                .clip(codexSquircle(CodexRadii.Button))
                                .clickable { onStageHunk(hunk) }
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                        Text(
                            text = tr("回滚块", "Revert"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = p.danger,
                            modifier = Modifier
                                .clip(codexSquircle(CodexRadii.Button))
                                .clickable { onRevertHunk(hunk) }
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }

                    val pairedRows = remember(hunk) { pairHunkLinesWithWordDiff(hunk.lines) }
                    if (splitMode) {
                        pairedRows.forEach { pair ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                SplitDiffCell(
                                    line = pair.left,
                                    highlights = pair.leftHighlights,
                                    isLeft = true,
                                    wrapLines = wrapLines,
                                    onTap = { l -> onTapLineAnnotate(l.oldLineNumber, l.text) },
                                    modifier = Modifier.weight(1f),
                                )
                                Box(Modifier.width(1.dp).height(18.dp).background(p.borderLight))
                                SplitDiffCell(
                                    line = pair.right,
                                    highlights = pair.rightHighlights,
                                    isLeft = false,
                                    wrapLines = wrapLines,
                                    onTap = { l -> onTapLineAnnotate(l.newLineNumber, l.text) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    } else {
                        val wordMap = remember(hunk) { buildUnifiedWordHighlightMap(hunk.lines) }
                        hunk.lines.forEachIndexed { idx, line ->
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
                            val wordBg = when (line.kind) {
                                DiffLineKind.Added -> p.diffAddedFg.copy(alpha = 0.24f)
                                DiffLineKind.Removed -> p.diffRemovedFg.copy(alpha = 0.24f)
                                else -> Color.Transparent
                            }
                            val prefix = when (line.kind) {
                                DiffLineKind.Added -> "+"
                                DiffLineKind.Removed -> "-"
                                else -> " "
                            }
                            val ln = line.newLineNumber ?: line.oldLineNumber
                            val styledLine = buildHighlightedDiffText(prefix, line.text, wordMap[idx].orEmpty(), wordBg)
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
                                    text = styledLine,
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
}

@Composable
private fun SplitDiffCell(
    line: DiffLine?,
    highlights: List<WordDiffSpan>,
    isLeft: Boolean,
    wrapLines: Boolean,
    onTap: (DiffLine) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    if (line == null) {
        Box(modifier = modifier.height(18.dp).background(p.surfaceWell.copy(alpha = 0.35f)))
        return
    }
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
    val wordBg = when (line.kind) {
        DiffLineKind.Added -> p.diffAddedFg.copy(alpha = 0.24f)
        DiffLineKind.Removed -> p.diffRemovedFg.copy(alpha = 0.24f)
        else -> Color.Transparent
    }
    val ln = if (isLeft) line.oldLineNumber else line.newLineNumber
    val prefix = when (line.kind) {
        DiffLineKind.Added -> "+"
        DiffLineKind.Removed -> "-"
        else -> " "
    }
    Row(
        modifier = modifier
            .background(bg)
            .clickable { onTap(line) }
            .padding(horizontal = 4.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = (ln?.toString() ?: "").padStart(3, ' '),
            style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
            color = p.inkMuted,
            modifier = Modifier.width(26.dp),
        )
        Text(
            text = buildHighlightedDiffText(prefix, line.text, highlights, wordBg),
            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
            color = fg,
            softWrap = wrapLines,
            maxLines = if (wrapLines) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun buildHighlightedDiffText(
    prefix: String,
    text: String,
    spans: List<WordDiffSpan>,
    highlightBg: Color,
): AnnotatedString = buildAnnotatedString {
    append(prefix)
    val baseOffset = prefix.length
    append(text)
    if (highlightBg != Color.Transparent) {
        for (sp in spans) {
            val s = (baseOffset + sp.start).coerceIn(baseOffset, baseOffset + text.length)
            val e = (baseOffset + sp.end).coerceIn(s, baseOffset + text.length)
            if (e > s) {
                addStyle(SpanStyle(background = highlightBg), s, e)
            }
        }
    }
}

private fun buildUnifiedWordHighlightMap(lines: List<DiffLine>): Map<Int, List<WordDiffSpan>> {
    val map = mutableMapOf<Int, List<WordDiffSpan>>()
    var i = 0
    while (i < lines.size) {
        if (lines[i].kind == DiffLineKind.Removed) {
            val remStart = i
            while (i < lines.size && lines[i].kind == DiffLineKind.Removed) i++
            val addStart = i
            while (i < lines.size && lines[i].kind == DiffLineKind.Added) i++
            val pairs = minOf(addStart - remStart, i - addStart)
            for (k in 0 until pairs) {
                val (remSpans, addSpans) = WordDiff.computeInlineHighlights(
                    lines[remStart + k].text,
                    lines[addStart + k].text,
                )
                if (remSpans.isNotEmpty()) map[remStart + k] = remSpans
                if (addSpans.isNotEmpty()) map[addStart + k] = addSpans
            }
        } else {
            i++
        }
    }
    return map
}

private fun pairHunkLinesWithWordDiff(lines: List<DiffLine>): List<SplitRowPair> {
    val out = mutableListOf<SplitRowPair>()
    var i = 0
    while (i < lines.size) {
        when (lines[i].kind) {
            DiffLineKind.Context -> {
                out += SplitRowPair(left = lines[i], right = lines[i])
                i++
            }
            DiffLineKind.Removed -> {
                val rems = mutableListOf<DiffLine>()
                while (i < lines.size && lines[i].kind == DiffLineKind.Removed) rems += lines[i++]
                val adds = mutableListOf<DiffLine>()
                while (i < lines.size && lines[i].kind == DiffLineKind.Added) adds += lines[i++]
                val count = maxOf(rems.size, adds.size)
                for (k in 0 until count) {
                    val l = rems.getOrNull(k)
                    val r = adds.getOrNull(k)
                    val (lh, rh) = if (l != null && r != null) {
                        WordDiff.computeInlineHighlights(l.text, r.text)
                    } else emptyList<WordDiffSpan>() to emptyList()
                    out += SplitRowPair(left = l, right = r, leftHighlights = lh, rightHighlights = rh)
                }
            }
            DiffLineKind.Added -> {
                out += SplitRowPair(left = null, right = lines[i])
                i++
            }
            else -> i++
        }
    }
    return out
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
