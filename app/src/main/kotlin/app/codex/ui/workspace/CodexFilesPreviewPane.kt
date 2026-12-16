package app.codex.ui.workspace

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.CodeHighlightCache
import app.codex.core.render.CodexMarkdownText
import app.codex.core.render.LocalRenderStyle
import app.codex.ui.chat.CodexDesktopDialog
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSearchField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.AtSign
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Eye
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.FilePlus
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Pin
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Trash2
import kotlin.math.roundToInt

private data class ImagePinNote(
    val number: Int,
    val normX: Float,
    val normY: Float,
    val note: String,
)

/**
 * Deck 2 Files & Artifact Previewer:
 * - Breadcrumbs + Create File / Create Folder + Delete + Ripgrep fuzzy search (local & remote fs RPC)
 * - Swipe-left quick actions (`@Chat`, `Copy Path`, `Delete`)
 * - Syntax-highlighted code viewer + inline editor + line-number jump highlight
 * - Markdown Rendered Preview vs Source toggle
 * - Native Image Viewer with Pinch-to-Zoom + Tap Coordinate Pin Annotations sent to Codex
 * - ZIP / JAR / APK streaming TOC viewer
 */
@Composable
internal fun FilesAndPreviewPane(
    state: CodexWorkspaceController.WorkspaceUiState,
    onBrowseUp: () -> Unit,
    onQuickJump: (String) -> Unit,
    onCreateFile: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteEntry: (CodexWorkspaceController.FileEntry) -> Unit,
    onSearchRipgrep: (String) -> Unit,
    onOpenDir: (CodexWorkspaceController.FileEntry) -> Unit,
    onOpenFile: (CodexWorkspaceController.FileEntry) -> Unit,
    onOpenGuestPath: (String) -> Unit,
    onCloseFile: () -> Unit,
    onSaveFile: (String) -> Unit,
    onAttachToChat: (String, String) -> Unit,
    onAttachImageAndPrompt: (guestPath: String, prompt: String) -> Unit,
    onOpenTerminalHere: (String) -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val renderStyle = LocalRenderStyle.current
    val preferredRichPreview = state.preferRichPreview

    if (state.selectedFile != null) {
        val file = state.selectedFile
        val extLower = file.name.substringAfterLast('.', "").lowercase()
        val isMarkdown = extLower == "md" || extLower == "markdown"
        val richFenceLang = when (extLower) {
            "csv", "tsv", "json", "jsonc" -> extLower
            "mmd", "mermaid" -> "mermaid"
            else -> null
        }
        val supportsRichPreview = isMarkdown || richFenceLang != null
        var editing by remember(file.guestPath) { mutableStateOf(false) }
        var previewMarkdown by remember(file.guestPath) { mutableStateOf(supportsRichPreview && preferredRichPreview) }
        var draft by remember(file.guestPath, state.selectedFileContent) { mutableStateOf(state.selectedFileContent) }
        val ext = file.name.substringAfterLast('.', "")
        val highlighted = remember(state.selectedFileContent, ext, renderStyle) {
            if (state.selectedFileIsImage || state.zipEntries.isNotEmpty()) null
            else CodeHighlightCache.highlight(state.selectedFileContent, ext, renderStyle.syntax, renderStyle.isDark)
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
                if (supportsRichPreview && !editing) {
                    IconButton(
                        onClick = {
                            val next = !previewMarkdown
                            previewMarkdown = next
                            CodexWorkspaceController.shared.setPreferRichPreview(next)
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            imageVector = if (previewMarkdown) Lucide.FileCode2 else Lucide.Eye,
                            contentDescription = null,
                            tint = p.accent,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                if (!state.selectedFileIsImage && state.zipEntries.isEmpty() && state.selectedFileContent.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, file.name)
                                putExtra(Intent.EXTRA_TEXT, state.selectedFileContent.take(200_000))
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { ctx.startActivity(Intent.createChooser(shareIntent, tr("分享文件", "Share file"))) }
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Lucide.ExternalLink, tr("分享文件", "Share file"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                    }
                }
                IconButton(
                    onClick = { CodexWorkspaceController.shared.inspectFileMetadata(file.guestPath) {} },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Lucide.Info, tr("文件元数据", "File Metadata"), tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                }
                IconButton(onClick = { onAttachToChat(file.name, file.guestPath) }, modifier = Modifier.size(34.dp)) {
                    Icon(Lucide.AtSign, tr("引用到对话", "Mention in chat"), tint = p.accent, modifier = Modifier.size(15.dp))
                }
                if (state.zipEntries.isEmpty() && !state.selectedFileIsImage) {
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

            when {
                state.selectedFileIsImage -> {
                    NativeImageAnnotateViewer(
                        file = file,
                        onSendAnnotatedImage = { prompt -> onAttachImageAndPrompt(file.guestPath, prompt) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
                state.zipEntries.isNotEmpty() -> {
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
                }
                editing -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        CodexInsetField(
                            value = draft,
                            onValueChange = { draft = it },
                            placeholder = tr("编辑文件内容…", "Edit file content…"),
                            singleLine = false,
                            minHeight = 320.dp,
                            monospace = true,
                        )
                    }
                }
                supportsRichPreview && previewMarkdown -> {
                    val renderedMarkdown = remember(state.selectedFileContent, isMarkdown, richFenceLang) {
                        if (isMarkdown) state.selectedFileContent
                        else "```${richFenceLang.orEmpty()}\n${state.selectedFileContent}\n```"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                    ) {
                        CodexMarkdownText(
                            markdown = renderedMarkdown,
                            streaming = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                state.highlightLineNumber != null -> {
                    val lines = remember(state.selectedFileContent) { state.selectedFileContent.split('\n') }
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
                                Text(ln.toString().padStart(4, ' '), style = CodexTabularMonoStyle, color = if (isTarget) p.accent else p.inkMuted, modifier = Modifier.width(38.dp))
                                Text(line, style = CodexTabularMonoStyle, color = p.ink)
                            }
                        }
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(p.codeBg)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        if (highlighted != null) {
                            Text(text = highlighted, style = CodexTabularMonoStyle)
                        }
                    }
                }
            }
        }
        return
    }

    var createDialogMode by remember { mutableStateOf<String?>(null) }
    var createName by remember { mutableStateOf("") }
    var deleteConfirm by remember { mutableStateOf<CodexWorkspaceController.FileEntry?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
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
            horizontalArrangement = Arrangement.spacedBy(4.dp),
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
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = {
                    createName = ""
                    createDialogMode = "file"
                },
                modifier = Modifier.size(26.dp),
            ) {
                Icon(Lucide.FilePlus, tr("新建文件", "New File"), tint = p.accent, modifier = Modifier.size(15.dp))
            }
            IconButton(
                onClick = {
                    createName = ""
                    createDialogMode = "folder"
                },
                modifier = Modifier.size(26.dp),
            ) {
                Icon(Lucide.FolderPlus, tr("新建目录", "New Folder"), tint = p.accent, modifier = Modifier.size(15.dp))
            }
            Text(
                text = tr("终端", "Term"),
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
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
            CodexSearchField(
                value = state.ripgrepQuery,
                onValueChange = onSearchRipgrep,
                placeholder = tr("模糊检索工作区文件…", "Fuzzy search workspace files…"),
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
                    var swipeRevealed by remember(entry.guestPath) { mutableStateOf(false) }
                    var dragAccum by remember(entry.guestPath) { mutableFloatStateOf(0f) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(if (swipeRevealed) p.surfaceRaised else p.surface)
                            .pointerInput(entry.guestPath) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        if (dragAccum < -48f) swipeRevealed = true
                                        else if (dragAccum > 48f) swipeRevealed = false
                                        dragAccum = 0f
                                    },
                                    onDragCancel = { dragAccum = 0f },
                                    onHorizontalDrag = { _, delta -> dragAccum += delta },
                                )
                            }
                            .clickable {
                                if (swipeRevealed) swipeRevealed = false
                                else if (entry.isDirectory) onOpenDir(entry) else onOpenFile(entry)
                            }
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
                        if (swipeRevealed) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Lucide.Copy,
                                    null,
                                    tint = p.inkSecondary,
                                    modifier = Modifier
                                        .size(15.dp)
                                        .clickable {
                                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("path", entry.guestPath))
                                            swipeRevealed = false
                                        },
                                )
                                if (!entry.isDirectory) {
                                    Icon(
                                        Lucide.AtSign,
                                        null,
                                        tint = p.accent,
                                        modifier = Modifier.size(15.dp).clickable {
                                            onAttachToChat(entry.name, entry.guestPath)
                                            swipeRevealed = false
                                        },
                                    )
                                }
                                Icon(
                                    Lucide.Trash2,
                                    null,
                                    tint = p.danger,
                                    modifier = Modifier.size(15.dp).clickable {
                                        deleteConfirm = entry
                                        swipeRevealed = false
                                    },
                                )
                            }
                        } else if (!entry.isDirectory) {
                            Icon(
                                Lucide.AtSign,
                                null,
                                tint = p.accent,
                                modifier = Modifier.size(15.dp).clickable { onAttachToChat(entry.name, entry.guestPath) },
                            )
                        }
                    }
                }
            }
        }
    }

    createDialogMode?.let { mode ->
        CodexDesktopDialog(
            title = if (mode == "folder") tr("新建目录", "New Folder") else tr("新建文件", "New File"),
            icon = if (mode == "folder") Lucide.FolderPlus else Lucide.FilePlus,
            onDismiss = { createDialogMode = null },
            confirmLabel = tr("创建", "Create"),
            confirmEnabled = createName.isNotBlank(),
            onConfirm = {
                if (mode == "folder") onCreateFolder(createName) else onCreateFile(createName)
                createDialogMode = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CodexInsetField(
                    value = createName,
                    onValueChange = { createName = it },
                    placeholder = if (mode == "folder") "components" else "notes.md",
                    clearable = true,
                )
                if (mode == "folder") {
                    Text(
                        text = tr("或点按生成防冲突唯一目录 (fs/createUniqueDirectory)", "Or create collision-free unique directory"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = p.accent,
                        modifier = Modifier
                            .clip(codexSquircle(8.dp))
                            .clickable {
                                val base = createName.trim().ifBlank { "workspace" }
                                CodexWorkspaceController.shared.createUniqueWorkspaceFolder(prefix = base)
                                createDialogMode = null
                            }
                            .padding(vertical = 4.dp),
                    )
                }
            }
        }
    }

    deleteConfirm?.let { entry ->
        CodexDesktopDialog(
            title = tr("确认删除？", "Delete ${entry.name}?"),
            icon = Lucide.Trash2,
            onDismiss = { deleteConfirm = null },
            confirmLabel = tr("删除", "Delete"),
            confirmDestructive = true,
            onConfirm = {
                onDeleteEntry(entry)
                deleteConfirm = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            Text(entry.guestPath, style = CodexTabularMonoStyle, color = p.inkSecondary)
        }
    }
}

@Composable
private fun NativeImageAnnotateViewer(
    file: CodexWorkspaceController.FileEntry,
    onSendAnnotatedImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val bitmap = remember(file.hostFile.absolutePath) {
        runCatching { BitmapFactory.decodeFile(file.hostFile.absolutePath) }.getOrNull()
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    val pins = remember(file.guestPath) { mutableStateListOf<ImagePinNote>() }
    var pendingPin by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var pinNoteDraft by remember { mutableStateOf("") }

    Column(modifier = modifier.background(p.codeBg)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        offset = if (scale > 1f) offset + pan else Offset.Zero
                    }
                }
                .pointerInput(canvasSize) {
                    detectTapGestures { pos ->
                        val nx = (pos.x / canvasSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val ny = (pos.y / canvasSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        pendingPin = nx to ny
                        pinNoteDraft = ""
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = file.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                )
            } else {
                Text(tr("无法解码图像", "Failed to decode image"), color = p.inkMuted)
            }

            pins.forEach { pin ->
                val px = (pin.normX * canvasSize.width).roundToInt() - 14
                val py = (pin.normY * canvasSize.height).roundToInt() - 14
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset { IntOffset(px.coerceAtLeast(0), py.coerceAtLeast(0)) }
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(p.accent)
                        .border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(pin.number.toString(), style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), color = Color.White)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceElevated)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (pins.isEmpty()) tr("点按图像任意位置打标注解（双指缩放）", "Tap image to pin notes (pinch to zoom)")
                else tr("已标注 ${pins.size} 个位置点", "${pins.size} image pin notes ready"),
                style = MaterialTheme.typography.labelMedium,
                color = p.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            if (pins.isNotEmpty()) {
                Button(
                    onClick = {
                        val prompt = buildString {
                            appendLine("[Image Pin Annotations: ${file.name}]")
                            pins.forEach { pin ->
                                val xPct = (pin.normX * 100).roundToInt()
                                val yPct = (pin.normY * 100).roundToInt()
                                appendLine("${pin.number}. @(${xPct}%, ${yPct}%): ${pin.note}")
                            }
                        }.trim()
                        onSendAnnotatedImage(prompt)
                        pins.clear()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                    shape = codexSquircle(CodexRadii.Button),
                ) {
                    Icon(Lucide.Send, null, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(tr("附图标注发送", "Send Pins"))
                }
            }
        }
    }

    pendingPin?.let { (nx, ny) ->
        CodexDesktopDialog(
            title = tr("添加图像坐标批注", "Pin Image Annotation"),
            icon = Lucide.Pin,
            onDismiss = { pendingPin = null },
            confirmLabel = tr("添加标记", "Add Pin"),
            confirmEnabled = pinNoteDraft.isNotBlank(),
            onConfirm = {
                pins += ImagePinNote(pins.size + 1, nx, ny, pinNoteDraft.trim())
                pendingPin = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = pinNoteDraft,
                onValueChange = { pinNoteDraft = it },
                placeholder = tr("描述该位置的视觉或布局问题…", "Describe visual feedback at this point…"),
                singleLine = false,
                minHeight = 68.dp,
                monospace = false,
            )
        }
    }
}
