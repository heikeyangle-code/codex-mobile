package app.codex.ui.cards

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.codex.core.i18n.tr
import app.codex.core.render.CodexMarkdownText
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.protocol.AutoApprovalReviewInfo
import app.codex.protocol.ThreadItemType
import app.codex.protocol.ThreadRecord
import app.codex.protocol.TranscriptItem
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.chat.CodexDesktopActionItem
import app.codex.ui.chat.CodexDesktopActionSheet
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.AtSign
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.GitFork
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Link2
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Moon
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.VolumeX
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.X
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

private val FILE_LINE_REF_REGEX = Regex(
    """(?<![A-Za-z0-9_])((?:/[A-Za-z0-9._-]+)+(?:\.[A-Za-z0-9]+)?|(?:[A-Za-z0-9._-]+/)+[A-Za-z0-9._-]+\.[A-Za-z0-9]{1,8}):(\d{1,6})\b""",
)

/**
 * Renders all 19 upstream `ThreadItemPayload` variants in 1:1 Codex Desktop editorial style.
 * Strictly avoids `BoxWithConstraints` / `SubcomposeLayout` for 120Hz LazyColumn stability.
 */
@Composable
fun CodexTranscriptCard(
    item: TranscriptItem,
    turnInFlight: Boolean = false,
    autoReview: AutoApprovalReviewInfo?,
    capabilities: CodexVisualCapabilities,
    speakingItemId: String?,
    threadId: String? = null,
    onOpenDiffWorkbench: () -> Unit,
    onOpenTerminalWorkbench: () -> Unit,
    onReuseInComposer: (String) -> Unit,
    onEditAndRevert: ((turnId: String, promptText: String) -> Unit)? = null,
    onOpenFileAtLine: ((guestPath: String, lineNumber: Int?) -> Unit)? = null,
    onForkThread: (turnId: String?) -> Unit,
    onToggleReadAloud: (String, String) -> Unit,
    onApprovePlan: ((planMarkdown: String) -> Unit)? = null,
    awaitingPlanItemId: String? = null,
    onStayInPlanMode: (() -> Unit)? = null,
    onSendPlanFeedback: ((String) -> Unit)? = null,
    onApproveGuardianDenied: ((AutoApprovalReviewInfo) -> Unit)? = null,
    subAgentMeta: Map<String, ThreadRecord> = emptyMap(),
    onOpenSubAgentThread: ((String) -> Unit)? = null,
    onQuickReply: ((String) -> Unit)? = null,
) {
    when (item.type) {
        ThreadItemType.UserMessage -> UserMessageRow(
            item = item,
            threadId = threadId,
            onReuseInComposer = onReuseInComposer,
            onEditAndRevert = onEditAndRevert,
            onForkThread = { onForkThread(item.turnId) },
        )

        ThreadItemType.AgentMessage -> AgentMessageRow(
            item = item,
            threadId = threadId,
            isSpeaking = speakingItemId == item.id,
            onOpenFileAtLine = onOpenFileAtLine,
            onToggleReadAloud = { onToggleReadAloud(item.id, item.text) },
            onForkThread = { onForkThread(item.turnId) },
            onQuickReply = onQuickReply,
        )

        ThreadItemType.Reasoning -> ReasoningTimelineRow(
            item = item,
            capabilities = capabilities,
            turnInFlight = turnInFlight,
        )

        ThreadItemType.CommandExecution -> CommandExecutionRow(
            item = item,
            autoReview = autoReview,
            capabilities = capabilities,
            turnInFlight = turnInFlight,
            onOpenTerminal = onOpenTerminalWorkbench,
            onOpenFileAtLine = onOpenFileAtLine,
            onApproveGuardianDenied = onApproveGuardianDenied,
        )

        ThreadItemType.FileChange -> FileChangeRow(
            item = item,
            autoReview = autoReview,
            onOpenDiff = onOpenDiffWorkbench,
            onOpenFileAtLine = onOpenFileAtLine,
            onApproveGuardianDenied = onApproveGuardianDenied,
        )

        ThreadItemType.Plan -> PlanProposalCard(
            item = item,
            awaitingDecision = awaitingPlanItemId == item.id,
            onApprovePlan = onApprovePlan,
            onStayInPlanMode = onStayInPlanMode,
            onSendPlanFeedback = onSendPlanFeedback,
            onRevisePlan = {
                onReuseInComposer(tr("请调整上述计划：", "Please revise the plan above: "))
            },
        )

        ThreadItemType.McpToolCall -> McpToolCallRow(
            item = item,
            capabilities = capabilities,
            turnInFlight = turnInFlight,
        )

        ThreadItemType.DynamicToolCall,
        ThreadItemType.FunctionCallOutput -> ToolExecutionRow(
            icon = Lucide.Wrench,
            title = item.toolName ?: tr("工具调用", "Tool Call"),
            subtitle = item.status,
            body = buildString {
                if (item.argumentsJson != null && item.argumentsJson.toString() != "{}") {
                    appendLine(item.argumentsJson.toString().take(1500))
                }
                if (item.text.isNotBlank()) {
                    if (isNotEmpty()) appendLine()
                    append(item.text)
                }
            }.trim(),
            inProgress = !item.completed && turnInFlight,
            capabilities = capabilities,
            accent = LocalCodexPalette.current.info,
        )

        ThreadItemType.CollabAgentToolCall,
        ThreadItemType.SubAgentActivity -> SubAgentRow(
            item = item,
            capabilities = capabilities,
            turnInFlight = turnInFlight,
            subAgentMeta = subAgentMeta,
            onOpenSubAgentThread = onOpenSubAgentThread,
        )

        ThreadItemType.WebSearch -> WebSearchRow(
            item = item,
            capabilities = capabilities,
            turnInFlight = turnInFlight,
        )

        ThreadItemType.ImageView,
        ThreadItemType.ImageGeneration -> TranscriptImageCard(
            item = item,
            threadId = threadId,
        )

        ThreadItemType.Sleep -> CompactTimelineDivider(
            icon = Lucide.Moon,
            label = tr("Persistent 休眠等待中 (0 tok)", "Persistent resting (0 tok)"),
            detail = item.text,
            accent = LocalCodexPalette.current.info,
        )

        ThreadItemType.EnteredReviewMode,
        ThreadItemType.ExitedReviewMode -> CompactTimelineDivider(
            icon = Lucide.Sparkles,
            label = if (item.type == ThreadItemType.EnteredReviewMode) {
                tr("开始代码审查", "Code review started")
            } else {
                tr("代码审查完成", "Code review finished")
            },
            detail = item.text.take(64),
            accent = LocalCodexPalette.current.warning,
        )

        ThreadItemType.ContextCompaction -> CompactTimelineDivider(
            icon = Lucide.Sparkles,
            label = tr("上下文已压缩", "Context compacted"),
            detail = "",
            accent = LocalCodexPalette.current.inkMuted,
        )

        ThreadItemType.HookPrompt -> ToolExecutionRow(
            icon = Lucide.Sparkles,
            title = tr("Hook 提示", "Hook Prompt"),
            subtitle = item.status,
            body = item.text,
            inProgress = !item.completed,
            capabilities = capabilities,
            accent = LocalCodexPalette.current.info,
        )

        ThreadItemType.Unknown -> ToolExecutionRow(
            icon = Lucide.Wrench,
            title = item.rawPayload["type"]?.jsonPrimitive?.contentOrNull ?: tr("事件项", "Event"),
            subtitle = item.status,
            body = item.text.ifBlank { item.rawPayload.toString().take(400) },
            inProgress = !item.completed,
            capabilities = capabilities,
            accent = LocalCodexPalette.current.inkSecondary,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun UserMessageRow(
    item: TranscriptItem,
    threadId: String?,
    onReuseInComposer: (String) -> Unit,
    onEditAndRevert: ((turnId: String, promptText: String) -> Unit)?,
    onForkThread: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val maxBubbleWidth = (screenWidthDp * 0.86f).coerceAtMost(380f).dp
    var showInlineActions by remember { mutableStateOf(false) }
    var showActionSheet by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val bubbleShape = remember {
        RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp)
    }
    val bubbleFill = if (p.isDark) Color(0xFF262626) else Color(0xFFF2F2F4)
    val imageAttachments = remember(item.attachments) {
        item.attachments.filter { it.kind == "image" || it.kind == "localImage" }
    }
    val chipAttachments = remember(item.attachments) {
        item.attachments.filterNot { it.kind == "image" || it.kind == "localImage" }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 52.dp, max = maxBubbleWidth)
                .clip(bubbleShape)
                .background(bubbleFill, bubbleShape)
                .border(0.5.dp, p.borderLight, bubbleShape)
                .combinedClickable(
                    onClick = { showInlineActions = !showInlineActions },
                    onLongClick = { showActionSheet = true },
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            // Render real image thumbnails when attached
            if (imageAttachments.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    imageAttachments.forEach { att ->
                        UserAttachmentThumb(path = att.pathOrUrl.ifBlank { att.label })
                    }
                }
            }
            // Render @file & $skill chips cleanly
            if (chipAttachments.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    chipAttachments.forEach { att ->
                        val (icon, prefix) = when (att.kind) {
                            "skill" -> Lucide.Sparkles to "$"
                            "mention" -> Lucide.AtSign to "@"
                            else -> Lucide.FileCode2 to ""
                        }
                        Row(
                            modifier = Modifier
                                .clip(codexSquircle(7.dp))
                                .background(p.surfaceWell)
                                .border(0.5.dp, p.borderLight, codexSquircle(7.dp))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(icon, null, tint = p.accent, modifier = Modifier.size(11.dp))
                            Text(
                                text = "$prefix${att.label.removePrefix("$").removePrefix("@").substringAfterLast('/')}",
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (item.text.isNotBlank() || item.attachments.isEmpty()) {
                SelectionContainer {
                    Text(
                        text = item.text.ifBlank { tr("[附件消息]", "[Attachment]") },
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
                        color = p.ink,
                    )
                }
            }
        }

        // Whisper-quiet inline action bar on tap (zero stock DropdownMenu!)
        AnimatedVisibility(visible = showInlineActions) {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallGhostAction(
                    icon = if (copied) Lucide.Check else Lucide.Copy,
                    label = if (copied) tr("已复制", "Copied") else tr("复制", "Copy"),
                    tint = if (copied) p.success else p.inkMuted,
                    onClick = {
                        copyText(ctx, item.text)
                        copied = true
                    },
                )
                if (!item.turnId.isNullOrBlank() && onEditAndRevert != null) {
                    SmallGhostAction(
                        icon = Lucide.RotateCcw,
                        label = tr("回退编辑", "Edit"),
                        tint = p.accent,
                        onClick = {
                            showInlineActions = false
                            onEditAndRevert(item.turnId!!, item.text)
                        },
                    )
                }
                SmallGhostAction(
                    icon = Lucide.ChevronRight,
                    label = tr("更多", "More"),
                    tint = p.inkMuted,
                    onClick = {
                        showInlineActions = false
                        showActionSheet = true
                    },
                )
            }
        }
    }

    if (showActionSheet) {
        val actions = buildList {
            add(
                CodexDesktopActionItem(
                    icon = Lucide.Copy,
                    label = tr("复制消息内容", "Copy Message"),
                    onClick = { copyText(ctx, item.text) },
                ),
            )
            if (!item.turnId.isNullOrBlank() && onEditAndRevert != null) {
                add(
                    CodexDesktopActionItem(
                        icon = Lucide.RotateCcw,
                        label = tr("回退并重新编辑此轮", "Edit & Revert Turn"),
                        subtitle = tr("撤销本轮变更并将内容放回输入框", "Revert this turn and edit prompt"),
                        accent = true,
                        onClick = { onEditAndRevert(item.turnId!!, item.text) },
                    ),
                )
            }
            add(
                CodexDesktopActionItem(
                    icon = Lucide.Sparkles,
                    label = tr("填入输入框重发", "Reuse in Composer"),
                    onClick = { onReuseInComposer(item.text) },
                ),
            )
            add(
                CodexDesktopActionItem(
                    icon = Lucide.GitFork,
                    label = tr("从此处分叉新线程", "Fork Thread Here"),
                    onClick = onForkThread,
                ),
            )
            if (!threadId.isNullOrBlank()) {
                add(
                    CodexDesktopActionItem(
                        icon = Lucide.Link2,
                        label = tr("复制线程深链 (codex://)", "Copy Deep Link"),
                        onClick = { copyText(ctx, "codex://thread/$threadId") },
                    ),
                )
            }
        }
        CodexDesktopActionSheet(
            title = tr("消息操作", "Message Actions"),
            subtitle = item.text.trim().take(48).ifBlank { tr("附件消息", "Attachment") },
            icon = Lucide.Sparkles,
            actions = actions,
            onDismiss = { showActionSheet = false },
        )
    }
}

@Composable
private fun UserAttachmentThumb(path: String) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var bmp by remember(path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path) {
        bmp = withContext(Dispatchers.IO) { decodeLocalGuestImage(ctx, path) }
    }
    val shape = codexSquircle(10.dp)
    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.5.dp, p.borderLight, shape),
        contentAlignment = Alignment.Center,
    ) {
        val img = bmp
        if (img != null) {
            Image(
                bitmap = img.asImageBitmap(),
                contentDescription = path.substringAfterLast('/'),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Lucide.Image, null, tint = p.inkMuted, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentMessageRow(
    item: TranscriptItem,
    threadId: String?,
    isSpeaking: Boolean,
    onOpenFileAtLine: ((guestPath: String, lineNumber: Int?) -> Unit)?,
    onToggleReadAloud: () -> Unit,
    onForkThread: () -> Unit,
    onQuickReply: ((String) -> Unit)?,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val fileRefs = remember(item.text, item.completed) {
        if (!item.completed || onOpenFileAtLine == null) emptyList()
        else FILE_LINE_REF_REGEX.findAll(item.text)
            .map { m -> m.groupValues[1] to m.groupValues[2].toIntOrNull() }
            .distinctBy { it.first to it.second }
            .take(6)
            .toList()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        CodexMarkdownText(
            markdown = item.text,
            streaming = !item.completed,
            modifier = Modifier.fillMaxWidth(),
        )

        // Memory Citations (if Codex cited consolidated memory notes)
        if (item.memoryCitations.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item.memoryCitations.take(4).forEach { cite ->
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Button))
                            .padding(horizontal = 8.dp, vertical = 3.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Lucide.BookOpen, null, tint = p.inkMuted, modifier = Modifier.size(11.dp))
                        Text(
                            text = cite.note.ifBlank { cite.path.substringAfterLast('/') }.take(38),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // File:line clickable jump pills
        if (fileRefs.isNotEmpty() && onOpenFileAtLine != null) {
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                fileRefs.forEach { (path, lineNum) ->
                    val label = buildString {
                        append(path.substringAfterLast('/'))
                        if (lineNum != null) append(":$lineNum")
                    }
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(p.accentSoft)
                            .border(0.5.dp, p.accent.copy(alpha = 0.35f), codexSquircle(CodexRadii.Button))
                            .clickable {
                                val resolved = resolveGuestRefPath(path)
                                onOpenFileAtLine(resolved, lineNum)
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(label, style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.accent)
                    }
                }
            }
        }

        // Async Follow-up Questions quick-reply pills
        if (item.completed && item.followUpQuestions.isNotEmpty() && onQuickReply != null) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item.followUpQuestions.forEach { q ->
                    if (q.question.isNotBlank()) {
                        Text(
                            text = q.question,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = p.inkSecondary,
                        )
                    }
                    if (q.options.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            q.options.forEach { opt ->
                                Box(
                                    modifier = Modifier
                                        .clip(codexSquircle(CodexRadii.Button))
                                        .background(p.surface)
                                        .border(0.5.dp, p.borderStrong, codexSquircle(CodexRadii.Button))
                                        .clickable { onQuickReply(opt.label) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = opt.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = p.ink,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (item.completed && item.text.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallGhostAction(
                    icon = if (copied) Lucide.Check else Lucide.Copy,
                    label = if (copied) tr("已复制", "Copied") else tr("复制", "Copy"),
                    tint = if (copied) p.success else p.inkMuted,
                    onClick = {
                        copyText(ctx, item.text)
                        copied = true
                    },
                )
                SmallGhostAction(
                    icon = Lucide.GitFork,
                    label = tr("分叉", "Fork"),
                    tint = p.inkMuted,
                    onClick = onForkThread,
                )
                if (isSpeaking) {
                    SmallGhostAction(
                        icon = Lucide.VolumeX,
                        label = tr("停止朗读", "Stop"),
                        tint = p.accent,
                        onClick = onToggleReadAloud,
                    )
                }
                SmallGhostAction(
                    icon = Lucide.Ellipsis,
                    label = "",
                    tint = p.inkMuted,
                    onClick = { showMoreSheet = true },
                )
            }
        }
        if (showMoreSheet) {
            CodexDesktopActionSheet(
                title = tr("回复操作", "Message Actions"),
                actions = listOf(
                    CodexDesktopActionItem(
                        icon = Lucide.Copy,
                        label = tr("复制回复全文", "Copy Response"),
                        onClick = {
                            copyText(ctx, item.text)
                            copied = true
                        },
                    ),
                    CodexDesktopActionItem(
                        icon = if (isSpeaking) Lucide.VolumeX else Lucide.Volume2,
                        label = if (isSpeaking) tr("停止朗读", "Stop Reading Aloud") else tr("朗读此回复", "Read Aloud"),
                        onClick = onToggleReadAloud,
                    ),
                    CodexDesktopActionItem(
                        icon = Lucide.GitFork,
                        label = tr("从此回复分叉新线程", "Branch Chat from Here"),
                        onClick = onForkThread,
                    ),
                ),
                onDismiss = { showMoreSheet = false },
            )
        }
    }
}

@Composable
private fun TranscriptImageCard(
    item: TranscriptItem,
    threadId: String?,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var bitmap by remember(item.id, item.imageData, item.savedImagePath) { mutableStateOf<Bitmap?>(null) }
    var showLightbox by remember { mutableStateOf(false) }

    LaunchedEffect(item.id, item.imageData, item.savedImagePath, item.text, threadId) {
        val candidatePath = item.savedImagePath?.takeIf { it.isNotBlank() }
            ?: item.rawPayload["path"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: item.text.trim().takeIf { it.startsWith("/") }

        val decoded = withContext(Dispatchers.IO) {
            decodeImagePayload(item.imageData)
                ?: decodeLocalGuestImage(ctx, candidatePath)
                ?: run {
                    val client = CodexAppServerHost.shared.client ?: return@run null
                    // Prefer upstream fs/readFile when a guest/remote path is known (works on Mode B/C too!)
                    if (!candidatePath.isNullOrBlank()) {
                        val b64 = runCatching { client.workspace.readFile(candidatePath) }.getOrNull()
                        val fromFs = decodeImagePayload(b64)
                        if (fromFs != null) return@run fromFs
                    }
                    // Fallback: re-hydrate item payload via official thread/items/read
                    val tid = threadId ?: return@run null
                    val turnId = item.turnId ?: return@run null
                    val entries = runCatching {
                        client.threads.itemsRead(tid, turnId, listOf(item.id))
                    }.getOrNull().orEmpty()
                    val firstObj = entries.firstOrNull()?.item as? JsonObject ?: return@run null
                    val raw = firstObj["result"]?.jsonPrimitive?.contentOrNull
                        ?: firstObj["url"]?.jsonPrimitive?.contentOrNull
                        ?: firstObj["imageUrl"]?.jsonPrimitive?.contentOrNull
                    decodeImagePayload(raw)
                }
        }
        bitmap = decoded
    }

    val label = if (item.type == ThreadItemType.ImageGeneration) {
        tr("已生成图像", "Generated Image")
    } else {
        tr("已查看图像", "Viewed Image")
    }
    val shape = codexSquircle(CodexRadii.Card)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(p.surface, shape)
            .border(0.5.dp, p.border, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Image, null, tint = p.accent, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(7.dp))
            Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium), color = p.ink)
            val captionPath = item.savedImagePath ?: item.text
            if (captionPath.isNotBlank()) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = captionPath.substringAfterLast('/').take(48),
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = label,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 300.dp)
                    .clip(codexSquircle(CodexRadii.Panel))
                    .background(p.surfaceWell)
                    .clickable { showLightbox = true },
            )
        } else if (!item.imageFailure.isNullOrBlank()) {
            Text(
                text = item.imageFailure!!,
                style = MaterialTheme.typography.bodySmall,
                color = p.danger,
            )
        }
    }

    if (showLightbox && bitmap != null) {
        ImageLightboxDialog(
            bitmap = bitmap!!,
            caption = (item.savedImagePath ?: item.text).ifBlank { label },
            onDismiss = { showLightbox = false },
        )
    }
}

@Composable
private fun ImageLightboxDialog(
    bitmap: Bitmap,
    caption: String,
    onDismiss: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        offset = if (scale > 1f) offset + pan else Offset.Zero
                    }
                },
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = caption,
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
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(18.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
                    .clickable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.X, tr("关闭", "Close"), tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Text(
                text = caption,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = 22.dp),
            )
        }
    }
}

@Composable
internal fun SmallGhostAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(codexSquircle(CodexRadii.Button))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(12.5.dp))
        if (label.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Text(text = label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp), color = tint)
        }
    }
}

internal fun resolveGuestRefPath(rawPath: String): String {
    if (rawPath.startsWith("/")) return rawPath
    val cwd = CodexAppServerHost.shared.session.value.activeCwd?.trimEnd('/') ?: "/root/projects/default"
    return "$cwd/${rawPath.removePrefix("./")}"
}

private const val MAX_TRANSCRIPT_IMAGE_PX = 1440

private fun computeSampleSize(outWidth: Int, outHeight: Int, maxDim: Int): Int {
    var sample = 1
    var w = outWidth
    var h = outHeight
    while (w / 2 >= maxDim || h / 2 >= maxDim) {
        w /= 2
        h /= 2
        sample *= 2
    }
    return sample.coerceAtLeast(1)
}

private fun decodeImagePayload(raw: String?): Bitmap? {
    if (raw.isNullOrBlank()) return null
    val clean = raw.trim()
    val b64 = when {
        clean.startsWith("data:image", ignoreCase = true) -> clean.substringAfter("base64,", "")
        clean.length > 120 && !clean.contains('/') && !clean.contains(' ') -> clean
        else -> return null
    }
    if (b64.isBlank()) return null
    val cacheKey = "img_b64|${b64.hashCode()}|${b64.length}"
    app.codex.core.render.RichBitmapCache.get(cacheKey)?.let { return it }
    return runCatching {
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_TRANSCRIPT_IMAGE_PX)
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.also { bmp ->
            app.codex.core.render.RichBitmapCache.put(cacheKey, bmp)
        }
    }.getOrNull()
}

private fun decodeLocalGuestImage(context: Context, guestPath: String?): Bitmap? {
    if (guestPath.isNullOrBlank()) return null
    val trimmed = guestPath.trim()
    if (!trimmed.startsWith("/")) return null
    val cacheKey = "img_path|$trimmed"
    app.codex.core.render.RichBitmapCache.get(cacheKey)?.let { return it }
    return runCatching {
        val appCtx = context.applicationContext
        val paths = RuntimePaths(
            filesDir = appCtx.filesDir,
            nativeLibDir = File(appCtx.applicationInfo.nativeLibraryDir),
            systemOverride = RuntimePreferences.get(appCtx).selectedSystem,
        )
        val host = paths.layout().guestToHost(trimmed)
        if (host != null && host.isFile) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(host.absolutePath, bounds)
            val opts = BitmapFactory.Options().apply {
                inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_TRANSCRIPT_IMAGE_PX)
            }
            BitmapFactory.decodeFile(host.absolutePath, opts)?.also { bmp ->
                app.codex.core.render.RichBitmapCache.put(cacheKey, bmp)
            }
        } else {
            null
        }
    }.getOrNull()
}

internal fun extractPatchDiff(raw: JsonObject): String {
    val direct = raw["diff"]?.jsonPrimitive?.contentOrNull
        ?: raw["patch"]?.jsonPrimitive?.contentOrNull
    if (!direct.isNullOrBlank()) return direct
    val changes = raw["changes"] as? JsonArray ?: return ""
    return buildString {
        for (c in changes) {
            val obj = c as? JsonObject ?: continue
            val diff = obj["diff"]?.jsonPrimitive?.contentOrNull
                ?: obj["patch"]?.jsonPrimitive?.contentOrNull
            if (!diff.isNullOrBlank()) appendLine(diff)
        }
    }.trim()
}

internal fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Codex", text))
}
