package app.codex.ui.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.codex.core.i18n.tr
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.protocol.ApprovalsReviewer
import app.codex.protocol.AskForApproval
import app.codex.protocol.CodexSessionState
import app.codex.protocol.QueuedSubmission
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.ServiceTier
import app.codex.protocol.ThreadItemType
import app.codex.protocol.TranscriptItem
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexGlassSurface
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.AtSign
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Infinity
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.MicOff
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.X
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Strips redundant provider namespace prefixes (e.g. `global:`, `anthropic/`, `openai/`)
 * so model names stay crisp and legible in the compact composer pill.
 */
internal fun formatShortModelName(rawModel: String?): String {
    val clean = rawModel?.trim().orEmpty()
    if (clean.isEmpty()) return "Codex"
    val withoutPrefix = clean
        .removePrefix("global:")
        .removePrefix("openai/")
        .removePrefix("anthropic/")
        .removePrefix("google/")
        .removePrefix("deepseek/")
        .removePrefix("openrouter/")
        .substringAfterLast('/')
    return withoutPrefix.ifBlank { clean }
}

private val RAW_UUID_PREFIX_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F-]{3,}$")

internal fun isRawUuidLike(value: String?, threadId: String? = null): Boolean {
    val v = value?.trim().orEmpty()
    if (v.isEmpty()) return true
    if (!threadId.isNullOrBlank() && (v == threadId || v == threadId.take(12))) return true
    return RAW_UUID_PREFIX_REGEX.matches(v)
}

internal fun resolveHumanThreadTitle(
    rawName: String?,
    threadId: String?,
    items: List<TranscriptItem> = emptyList(),
): String {
    val trimmed = rawName?.trim()
    if (!trimmed.isNullOrEmpty() && !isRawUuidLike(trimmed, threadId)) {
        return trimmed
    }
    val firstUserLine = items
        .firstOrNull { it.type == ThreadItemType.UserMessage }
        ?.text
        ?.lineSequence()
        ?.map { it.trim() }
        ?.firstOrNull { it.isNotEmpty() }
        ?.take(48)
    if (!firstUserLine.isNullOrBlank()) {
        return firstUserLine
    }
    return tr("新对话", "New Chat")
}

internal fun formatEffortBadge(effort: ReasoningEffort, persistent: Boolean): String = when {
    persistent || effort == ReasoningEffort.Persistent -> "∞"
    effort == ReasoningEffort.None -> tr("极速", "Off")
    effort == ReasoningEffort.Minimal -> tr("极简", "Min")
    effort == ReasoningEffort.Low -> tr("轻", "Low")
    effort == ReasoningEffort.Medium -> tr("中", "Med")
    effort == ReasoningEffort.High -> tr("高", "High")
    effort == ReasoningEffort.XHigh -> tr("极高", "XHigh")
    effort == ReasoningEffort.Max -> "Max"
    effort == ReasoningEffort.Ultra -> "Ultra"
    else -> "Med"
}

/**
 * 1:1 Codex Desktop Floating Composer Island & Contextual Trays.
 *
 * Clean layered structure:
 *  - Contextual trays docked cleanly above composer (Queued turns, Goal, Plan, Prediction, Inline `/` `@` `$` Autocomplete)
 *  - Elevated rounded composer card: attachment strip, dictation bar, auto-growing input, non-truncating control bar
 *  - Spacious bottom metadata strip (Workspace + Git branch · Permission mode) with proper gesture-bar clearance
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CodexThumbCommandDock(
    textFieldState: TextFieldState,
    session: CodexSessionState,
    ui: CodexChatController.ChatUiState,
    voiceState: CodexVoiceHelper.VoiceState,
    hazeState: HazeState?,
    capabilities: CodexVisualCapabilities,
    haptics: CodexHaptics,
    onSend: () -> Unit,
    onInterrupt: () -> Unit,
    onOpenModelsScreen: () -> Unit,
    onOpenExecutionSheet: () -> Unit = {},
    onOpenRealtimeVoice: () -> Unit = {},
    controller: CodexChatController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    var showModelConsole by remember { mutableStateOf(false) }
    var showAttachMenu by remember { mutableStateOf(false) }
    var showPermissionsSheet by remember { mutableStateOf(false) }
    var showSlashSheet by remember { mutableStateOf(false) }
    var showMentionSheet by remember { mutableStateOf(false) }
    var showSkillSheet by remember { mutableStateOf(false) }
    var isComposerFocused by remember { mutableStateOf(false) }
    var showPlanChecklist by remember { mutableStateOf(false) }
    var showGoalDetails by remember { mutableStateOf(false) }
    var showGoalEditorDialog by remember { mutableStateOf(false) }
    var goalEditorDraft by remember { mutableStateOf("") }
    var editingQueueItem by remember { mutableStateOf<QueuedSubmission?>(null) }
    var dismissedAutoToken by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(ui.goalEditorRequestNonce) {
        if (ui.goalEditorRequestNonce > 0) {
            goalEditorDraft = session.goal?.objective.orEmpty()
            showGoalEditorDialog = true
        }
    }

    // Prevent composer dialogs/sheets from trapping behind Side Chat or Agents Center modals.
    LaunchedEffect(ui.sideChatRequestNonce, ui.agentsSheetRequestNonce) {
        if (ui.sideChatRequestNonce > 0 || ui.agentsSheetRequestNonce > 0) {
            showGoalEditorDialog = false
            showAttachMenu = false
            showPermissionsSheet = false
            showModelConsole = false
            showSlashSheet = false
            showMentionSheet = false
            showSkillSheet = false
            editingQueueItem = null
        }
    }

    LaunchedEffect(ui.composerSheetRequest) {
        when (ui.composerSheetRequest?.first) {
            "permissions" -> {
                controller.loadModelConsoleMetadata()
                showPermissionsSheet = true
            }
            "model" -> showModelConsole = true
            "skills" -> {
                controller.loadSkillsForComposer(ctx)
                showSkillSheet = true
            }
            "mention" -> {
                controller.searchFilesForMention(ctx, "")
                showMentionSheet = true
            }
            "voice" -> onOpenRealtimeVoice()
        }
    }

    val slashCatalog = remember {
        listOf(
            "/plan" to tr("切换规划模式（先产出可执行计划）", "Toggle Plan Mode"),
            "/side" to tr("开启旁路提问（继承上下文，不打断主线程）", "Open Side Chat with main context"),
            "/subagents" to tr("查看并切换当前线程的所有子代理", "Inspect & switch subagents"),
            "/agents" to tr("打开代理指挥中心", "Open Agent Command Center"),
            "/goal" to tr("查看、设定或编辑长时自主运行目标", "Set or edit a long-running Goal"),
            "/goal pause" to tr("暂停当前长时目标", "Pause active Goal"),
            "/goal resume" to tr("恢复已暂停的长时目标", "Resume paused Goal"),
            "/goal clear" to tr("清除当前长时目标", "Clear active Goal"),
            "/persistent" to tr("切换 Persistent (∞) 模式", "Toggle Persistent (∞) mode"),
            "/review" to tr("对当前未提交更改发起代码审查", "Review uncommitted workspace changes"),
            "/compact" to tr("压缩当前会话上下文", "Compact conversation context"),
            "/recap" to tr("总结本线程进展与待办事项", "Summarize thread progress & next steps"),
            "/init" to tr("分析仓库并生成 AGENTS.md", "Generate AGENTS.md for workspace"),
            "/fork" to tr("从当前对话分叉出新线程", "Fork current thread"),
            "/undo" to tr("撤回上一轮对话与文件变更", "Revert last turn and changes"),
            "/stop" to tr("立即中断当前运行轮次", "Interrupt active turn"),
            "/model" to tr("打开模型与思考深度控制台", "Open model & reasoning console"),
            "/permissions" to tr("选择权限与审批模式", "Choose permission & approval mode"),
            "/skills" to tr("浏览并附加 Codex 技能 ($)", "Browse & attach Codex skills ($)"),
            "/mention" to tr("模糊检索并引用工作区文件 (@)", "Fuzzy search & mention files (@)"),
            "/voice" to tr("开启实时语音对话模式", "Open Live Realtime Voice"),
            "/usage" to tr("查看 Token 与上下文窗口用量", "Show token & context window usage"),
            "/effort " to tr("设置思考深度（low/medium/high/xhigh/max）", "Set reasoning effort"),
            "/approval" to tr("快速循环切换审批策略", "Cycle approval policy"),
            "/fast" to tr("切换至 Fast 快速服务档位", "Switch to Fast service tier"),
            "/flex" to tr("切换至 Flex 弹性服务档位", "Switch to Flex service tier"),
            "/rename " to tr("重命名当前线程", "Rename active thread"),
            "/copy" to tr("复制最新一条助手回复", "Copy last assistant reply"),
            "/pwd" to tr("查看当前工作区路径", "Show current workspace path"),
            "/ps" to tr("查看后台终端进程", "List background terminals"),
            "/archive" to tr("归档当前线程", "Archive active thread"),
            "/memory" to tr("刷新当前线程记忆摘要", "Refresh thread memory summary"),
            "/status" to tr("查看模型、通道与 Token 状态", "Show active model & token status"),
            "/new" to tr("开启全新线程", "Start a new thread"),
            "/help" to tr("查看全部斜杠命令", "Show all slash commands"),
            "!git status" to tr("直接运行终端快捷命令（!前缀）", "Run shell command directly (! prefix)"),
        )
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            copyPickedImageToCodexAttachments(ctx, uri)?.let { guestPath ->
                controller.addAttachedImage(guestPath)
            }
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            CodexVoiceHelper.shared.startDictation(ctx) { spoken ->
                val cur = textFieldState.text.toString()
                val next = if (cur.isBlank()) spoken else "$cur $spoken"
                textFieldState.setTextAndPlaceCursorAtEnd(next)
            }
        }
    }

    // Consume external draft injections (from Deck 2 Browser Annotate, Files, Diff, or Side Chat).
    LaunchedEffect(ui.pendingDraftInjection) {
        val injected = controller.consumeDraftInjection()
        if (!injected.isNullOrBlank()) {
            val cur = textFieldState.text.toString()
            val merged = if (cur.isBlank()) injected else "$cur\n$injected"
            textFieldState.setTextAndPlaceCursorAtEnd(merged)
        }
    }

    val draftText = textFieldState.text.toString()
    val hasDraft = draftText.isNotBlank() ||
        ui.attachedImagePaths.isNotEmpty() ||
        ui.mentionedFiles.isNotEmpty() ||
        ui.selectedSkills.isNotEmpty()

    // Inline `/`, `@`, `$` autocomplete detection
    val activeToken = remember(draftText) { detectActiveAutocompleteToken(draftText) }
    LaunchedEffect(activeToken?.kind, activeToken?.query) {
        if (activeToken == null) {
            dismissedAutoToken = null
        } else {
            when (activeToken.kind) {
                ComposerAutocompleteKind.Mention -> controller.searchFilesForMention(ctx, activeToken.query)
                ComposerAutocompleteKind.Skill -> if (ui.availableSkills.isEmpty()) controller.loadSkillsForComposer(ctx)
                ComposerAutocompleteKind.Slash -> Unit
            }
        }
    }

    val slashMatches = remember(activeToken, slashCatalog) {
        if (activeToken?.kind != ComposerAutocompleteKind.Slash) emptyList()
        else {
            val needle = "/${activeToken.query}"
            slashCatalog.filter { (cmd, desc) ->
                cmd.startsWith(needle, ignoreCase = true) ||
                    (activeToken.query.isNotBlank() && desc.contains(activeToken.query, ignoreCase = true))
            }
        }
    }
    val skillMatches = remember(activeToken, ui.availableSkills) {
        if (activeToken?.kind != ComposerAutocompleteKind.Skill) emptyList()
        else {
            val q = activeToken.query
            if (q.isEmpty()) ui.availableSkills
            else ui.availableSkills.filter {
                it.name.contains(q, ignoreCase = true) || it.displayName.contains(q, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .padding(bottom = 8.dp),
    ) {
        // 1. Contextual Trays above the floating composer island
        if (activeToken != null && dismissedAutoToken != draftText) {
            ComposerAutocompleteTray(
                token = activeToken,
                slashMatches = slashMatches,
                fileSuggestions = ui.fileSuggestions,
                skillSuggestions = skillMatches,
                onPickSlash = { cmd ->
                    if (cmd.endsWith(" ")) {
                        textFieldState.setTextAndPlaceCursorAtEnd(cmd)
                    } else {
                        textFieldState.clearText()
                        controller.sendOrQueuePrompt(ctx, cmd) {}
                    }
                },
                onPickFile = { f ->
                    val name = f.fileName.ifBlank { f.path.substringAfterLast('/') }
                    controller.addMentionedFile(name, f.path)
                    val cleaned = replaceTokenInDraft(draftText, activeToken, "")
                    textFieldState.setTextAndPlaceCursorAtEnd(cleaned)
                },
                onPickSkill = { skill ->
                    controller.toggleSkillAttachment(skill)
                    val cleaned = replaceTokenInDraft(draftText, activeToken, "")
                    textFieldState.setTextAndPlaceCursorAtEnd(cleaned)
                },
                onDismiss = { dismissedAutoToken = draftText },
            )
        }

        if (session.queuedTurns.isNotEmpty()) {
            ComposerQueuedTurnsTray(
                queuedTurns = session.queuedTurns,
                queuePaused = ui.queuePausedByInterrupt,
                turnInFlight = session.turnInFlight,
                onResumeQueue = { controller.resumeQueuedTurns() },
                onSteer = { controller.steerQueuedItem(it) },
                onEdit = { editingQueueItem = it },
                onMoveUp = { idx ->
                    val list = session.queuedTurns.toMutableList()
                    if (idx in 1 until list.size) {
                        val moved = list.removeAt(idx)
                        list.add(idx - 1, moved)
                        controller.reorderQueuedItems(list.map { it.id })
                    }
                },
                onRemove = { controller.removeQueuedItem(it) },
            )
        }

        session.goal?.let { goal ->
            ComposerGoalStrip(
                goal = goal,
                expanded = showGoalDetails,
                onToggleExpanded = { showGoalDetails = !showGoalDetails },
                onTogglePause = { controller.toggleGoalPause() },
                onEdit = {
                    goalEditorDraft = goal.objective
                    showGoalEditorDialog = true
                },
                onClear = { controller.clearGoal() },
            )
        }

        session.plan?.takeIf { it.plan.isNotEmpty() }?.let { plan ->
            ComposerPlanStrip(
                plan = plan,
                expanded = showPlanChecklist,
                onToggleExpanded = { showPlanChecklist = !showPlanChecklist },
            )
        }

        if (!hasDraft && !session.turnInFlight && session.prediction != null) {
            val pred = session.prediction!!
            ComposerPredictionBar(
                prediction = pred,
                onAccept = {
                    textFieldState.setTextAndPlaceCursorAtEnd(pred.text)
                    controller.dismissPrediction()
                },
                onDismiss = { controller.dismissPrediction() },
            )
        }

        // 2. Main 1:1 Codex Desktop Floating Composer Card
        val composerShape = remember { codexSquircle(22.dp) }
        val borderColor = if (isComposerFocused) p.accent.copy(alpha = 0.65f) else p.borderStrong
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .shadow(
                    elevation = if (isComposerFocused) 10.dp else 6.dp,
                    shape = composerShape,
                    ambientColor = Color.Black.copy(alpha = if (p.isDark) 0.40f else 0.08f),
                    spotColor = Color.Black.copy(alpha = if (p.isDark) 0.50f else 0.12f),
                )
                .codexGlassSurface(
                    hazeState = hazeState,
                    capabilities = capabilities,
                    radius = 22.dp,
                    tintColor = p.surfaceDock.copy(alpha = if (p.isDark) 0.94f else 0.98f),
                    opaqueFallbackColor = p.surfaceDock,
                    isDark = p.isDark,
                )
                .border(if (isComposerFocused) 1.dp else 0.75.dp, borderColor, composerShape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Attachment Chips Row (Images, @Files, $Skills)
            val hasAttachments = ui.attachedImagePaths.isNotEmpty() ||
                ui.mentionedFiles.isNotEmpty() ||
                ui.selectedSkills.isNotEmpty()
            if (hasAttachments) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ui.attachedImagePaths.forEach { imgPath ->
                        ImageAttachmentThumbnail(
                            guestPath = imgPath,
                            onRemove = { controller.removeAttachedImage(imgPath) },
                        )
                    }
                    ui.mentionedFiles.forEach { (name, path) ->
                        AttachmentChip(
                            icon = Lucide.AtSign,
                            label = name,
                            tint = p.info,
                            onRemove = { controller.removeMentionedFile(path) },
                        )
                    }
                    ui.selectedSkills.forEach { skill ->
                        AttachmentChip(
                            icon = Lucide.Sparkles,
                            label = "$${skill.name}",
                            tint = p.accent,
                            onRemove = { controller.toggleSkillAttachment(skill) },
                        )
                    }
                }
            }

            // Live Dictation Strip
            if (voiceState.dictating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(codexSquircle(12.dp))
                        .background(p.accentSoft)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Lucide.AudioLines, null, tint = p.accent, modifier = Modifier.size(14.dp))
                    Text(
                        text = voiceState.partialTranscript.ifBlank { tr("正在聆听语音输入…", "Listening for voice input…") },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = p.accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = tr("停止", "Stop"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = p.danger,
                        modifier = Modifier.clickable { CodexVoiceHelper.shared.stopDictation() },
                    )
                }
            }

            // Multi-line Auto-Growing Input Field
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                if (draftText.isEmpty()) {
                    Text(
                        text = if (session.turnInFlight) {
                            tr("输入后续指令（将加入队列或插队）…", "Queue a follow-up or steer Codex…")
                        } else {
                            tr("向 Codex 提问，/ 命令 · @ 文件 · $ 技能", "Ask Codex anything… / commands · @ files · \$ skills")
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    state = textFieldState,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = p.ink,
                        fontSize = 15.sp,
                        lineHeight = 21.sp,
                    ),
                    cursorBrush = SolidColor(p.accent),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isComposerFocused = it.isFocused },
                )
            }

            // Bottom Control Bar Inside Composer Card (spacious, balanced, zero clipping)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Left flexible group: + button, Model+Effort pill, Plan toggle
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // + Add & Tools button
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.borderLight, CircleShape)
                            .clickable {
                                haptics.sliderTick(0)
                                showAttachMenu = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.Plus, tr("添加与工具", "Add & Tools"), tint = p.ink, modifier = Modifier.size(17.dp))
                    }

                    // Model + Effort Pill (no redundant double-∞, full remaining width before right CTAs)
                    val shortModel = remember(session.activeModel) { formatShortModelName(session.activeModel) }
                    val effortTag = formatEffortBadge(ui.effort, ui.persistentMode)
                    val tierTag = when (ui.serviceTier) {
                        ServiceTier.Fast -> " ⚡"
                        ServiceTier.Flex -> " ~"
                        null -> ""
                    }
                    val suffixTag = if (ui.persistentMode) {
                        tierTag.trim()
                    } else {
                        "· $effortTag$tierTag"
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(codexSquircle(CodexRadii.Pill))
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Pill))
                            .clickable {
                                controller.loadModelConsoleMetadata()
                                showModelConsole = true
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            if (ui.persistentMode) Lucide.Infinity else Lucide.Cpu,
                            null,
                            tint = if (ui.persistentMode) p.accent else p.inkSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = shortModel,
                            style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (suffixTag.isNotEmpty()) {
                            Text(
                                text = suffixTag,
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                color = p.inkSecondary,
                                maxLines = 1,
                            )
                        }
                    }

                    // Compact Plan Mode Toggle Pill
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Pill))
                            .background(if (ui.planMode) p.accentSoft else p.surfaceWell)
                            .border(
                                width = if (ui.planMode) 0.75.dp else 0.5.dp,
                                color = if (ui.planMode) p.accent.copy(alpha = 0.6f) else p.borderLight,
                                shape = codexSquircle(CodexRadii.Pill),
                            )
                            .clickable {
                                haptics.sliderTick(if (ui.planMode) 0 else 1)
                                controller.togglePlanMode()
                            }
                            .padding(horizontal = if (ui.planMode) 9.dp else 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            Lucide.ListChecks,
                            tr("规划模式", "Plan Mode"),
                            tint = if (ui.planMode) p.accent else p.inkSecondary,
                            modifier = Modifier.size(13.5.dp),
                        )
                        if (ui.planMode) {
                            Text(
                                text = "Plan",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                                maxLines = 1,
                            )
                        }
                    }
                }

                // Context Usage Ring (visible when token window is reported and not mid-steer)
                val ctxPercent = session.tokenUsage?.contextUsedPercent?.let { (it * 100f).toInt().coerceIn(0, 100) }
                if (ctxPercent != null && !(session.turnInFlight && hasDraft)) {
                    ContextRingDot(
                        percent = ctxPercent,
                        onClick = {
                            controller.loadModelConsoleMetadata()
                            showModelConsole = true
                        },
                    )
                }

                // Steer Now pill (only when typing while a turn is running)
                if (session.turnInFlight && hasDraft) {
                    Box(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Pill))
                            .background(p.accentSoft)
                            .border(0.75.dp, p.accent.copy(alpha = 0.5f), codexSquircle(CodexRadii.Pill))
                            .clickable {
                                val prompt = textFieldState.text.toString()
                                controller.sendOrQueuePrompt(ctx, prompt, forceSteer = true) {
                                    textFieldState.clearText()
                                }
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = tr("插队", "Steer"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = p.accent,
                        )
                    }
                } else {
                    // Mic button (Tap = Dictation, Long-Press = Live Realtime Voice)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (voiceState.dictating) p.accentSoft else Color.Transparent)
                            .combinedClickable(
                                onClick = {
                                    if (voiceState.dictating) {
                                        CodexVoiceHelper.shared.stopDictation()
                                    } else {
                                        val granted = ContextCompat.checkSelfPermission(
                                            ctx,
                                            Manifest.permission.RECORD_AUDIO,
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            CodexVoiceHelper.shared.startDictation(ctx) { spoken ->
                                                val cur = textFieldState.text.toString()
                                                val next = if (cur.isBlank()) spoken else "$cur $spoken"
                                                textFieldState.setTextAndPlaceCursorAtEnd(next)
                                            }
                                        } else {
                                            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                },
                                onLongClick = {
                                    haptics.swipeDetent(true)
                                    onOpenRealtimeVoice()
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (voiceState.dictating) Lucide.MicOff else Lucide.Mic,
                            tr("语音输入（长按实时语音）", "Dictate (long-press for Live Voice)"),
                            tint = if (voiceState.dictating) p.accent else p.inkSecondary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }

                // Primary Send / Queue / Stop Circular CTA
                val showStop = session.turnInFlight && !hasDraft
                val showQueue = session.turnInFlight && hasDraft
                val ctaEnabled = showStop || hasDraft
                val ctaBg = when {
                    showStop -> p.danger
                    ctaEnabled -> p.ink
                    else -> p.surfaceWell
                }
                val ctaTint = when {
                    showStop -> Color.White
                    ctaEnabled -> p.bg
                    else -> p.inkMuted
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(ctaBg)
                        .clickable(enabled = ctaEnabled) {
                            if (showStop) {
                                haptics.declineReject()
                                onInterrupt()
                            } else {
                                haptics.approveConfirm()
                                onSend()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = when {
                            showStop -> Lucide.Square
                            showQueue -> Lucide.CornerDownRight
                            else -> Lucide.ArrowUp
                        },
                        contentDescription = when {
                            showStop -> tr("停止", "Stop")
                            showQueue -> tr("加入队列", "Queue")
                            else -> tr("发送", "Send")
                        },
                        tint = ctaTint,
                        modifier = Modifier.size(if (showStop) 13.dp else 17.dp),
                    )
                }
            }
        }

        // 3. Clean Workspace & Permissions Footer Strip (comfortable bottom clearance above gesture bar)
        val workspaceName = session.activeCwd?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "workspace"
        val gitBranch = remember(ui.threads, session.activeThreadId) {
            ui.threads.firstOrNull { it.id == session.activeThreadId }?.gitInfo?.branch?.takeIf { it.isNotBlank() }
        }
        val (permIcon, permLabel, permColor) = when {
            ui.approvalPolicy == AskForApproval.Never ->
                Triple(Lucide.ShieldAlert, tr("全自动", "Full Auto"), p.warning)
            ui.approvalsReviewer == ApprovalsReviewer.AutoReview ->
                Triple(Lucide.ShieldCheck, tr("护航审批", "Guardian"), p.success)
            else ->
                Triple(Lucide.Shield, tr("按需审批", "Ask"), p.inkSecondary)
        }
        val profileSuffix = ui.selectedPermissionProfile
            ?.takeIf { it.isNotBlank() }
            ?.let { " · ${formatPermissionProfileLabel(it)}" }
            .orEmpty()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(codexSquircle(8.dp))
                    .clickable(onClick = onOpenExecutionSheet)
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Lucide.Folder, null, tint = p.inkMuted, modifier = Modifier.size(12.dp))
                Text(
                    text = workspaceName,
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                    color = p.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (gitBranch != null) {
                    Icon(Lucide.GitBranch, null, tint = p.inkMuted, modifier = Modifier.size(11.dp))
                    Text(
                        text = gitBranch,
                        style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (session.realtimeSession?.active == true) {
                Row(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Pill))
                        .background(p.accentSoft)
                        .clickable(onClick = onOpenRealtimeVoice)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Lucide.AudioLines, null, tint = p.accent, modifier = Modifier.size(11.dp))
                    Text(
                        text = tr("语音中", "Live"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = p.accent,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            Row(
                modifier = Modifier
                    .clip(codexSquircle(8.dp))
                    .clickable {
                        controller.loadModelConsoleMetadata()
                        showPermissionsSheet = true
                    }
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(permIcon, null, tint = permColor, modifier = Modifier.size(12.dp))
                Text(
                    text = permLabel + profileSuffix,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = permColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    // --- Modal Sheets & Dialogs ---
    if (showAttachMenu) {
        ComposerAttachAndToolsSheet(
            planMode = ui.planMode,
            hasActiveThread = session.activeThreadId != null,
            onPickPhoto = {
                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onOpenMention = {
                controller.searchFilesForMention(ctx, "")
                showMentionSheet = true
            },
            onOpenSkills = {
                controller.loadSkillsForComposer(ctx)
                showSkillSheet = true
            },
            onOpenAttachments = { controller.openAttachmentsSheet() },
            onOpenSlashCommands = { showSlashSheet = true },
            onTogglePlanMode = { controller.togglePlanMode() },
            onOpenSideChat = { controller.requestSideChat() },
            onOpenRealtimeVoice = onOpenRealtimeVoice,
            onOpenGoalEditor = {
                goalEditorDraft = session.goal?.objective.orEmpty()
                showGoalEditorDialog = true
            },
            onStartReview = { controller.startUncommittedCodeReview() },
            onCompactContext = { controller.compactActiveThread() },
            onOpenAgentsCenter = { controller.requestAgentsCenter(initialTab = 0) },
            onDismiss = { showAttachMenu = false },
        )
    }

    if (showPermissionsSheet) {
        ComposerPermissionsSheet(
            approvalPolicy = ui.approvalPolicy,
            approvalsReviewer = ui.approvalsReviewer,
            permissionProfiles = ui.permissionProfiles,
            selectedPermissionProfile = ui.selectedPermissionProfile,
            onSelectPolicy = { pol, rev -> controller.setApprovalMode(pol, rev) },
            onSelectProfile = { profId -> controller.setPermissionProfile(profId) },
            onDismiss = { showPermissionsSheet = false },
        )
    }

    if (showSlashSheet) {
        ComposerSlashCommandsSheet(
            commands = slashCatalog,
            onPickCommand = { cmd ->
                if (cmd.endsWith(" ")) {
                    textFieldState.setTextAndPlaceCursorAtEnd(cmd)
                } else {
                    controller.sendOrQueuePrompt(ctx, cmd) {}
                }
            },
            onDismiss = { showSlashSheet = false },
        )
    }

    if (showMentionSheet) {
        ComposerFileMentionSheet(
            suggestions = ui.fileSuggestions,
            onSearch = { q -> controller.searchFilesForMention(ctx, q) },
            onPickFile = { f ->
                val name = f.fileName.ifBlank { f.path.substringAfterLast('/') }
                controller.addMentionedFile(name, f.path)
            },
            onDismiss = { showMentionSheet = false },
        )
    }

    if (showSkillSheet) {
        ComposerSkillPickerSheet(
            skills = ui.availableSkills,
            selectedSkillPaths = ui.selectedSkills.map { it.path }.toSet(),
            onToggleSkill = { controller.toggleSkillAttachment(it) },
            onDismiss = { showSkillSheet = false },
        )
    }

    if (showModelConsole) {
        CodexModelConsoleSheet(
            session = session,
            chatUi = ui,
            haptics = haptics,
            onSelectEffort = { controller.setEffort(it) },
            onTogglePersistent = { controller.togglePersistentMode() },
            onSelectServiceTier = { controller.setServiceTier(it) },
            onOpenFullModelsHub = {
                showModelConsole = false
                onOpenModelsScreen()
            },
            onDismiss = { showModelConsole = false },
        )
    }

    if (showGoalEditorDialog) {
        ComposerGoalEditorDialog(
            initialObjective = goalEditorDraft,
            onSave = { obj ->
                controller.setGoal(obj, ctx)
                showGoalEditorDialog = false
            },
            onDismiss = { showGoalEditorDialog = false },
        )
    }

    editingQueueItem?.let { item ->
        ComposerEditQueuedDialog(
            initialText = item.previewText,
            onSave = { updated ->
                controller.editQueuedItem(item.id, updated)
                editingQueueItem = null
            },
            onDismiss = { editingQueueItem = null },
        )
    }
}

@Composable
private fun AttachmentChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onRemove: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(10.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(tint.copy(alpha = if (p.isDark) 0.16f else 0.10f))
            .border(0.5.dp, tint.copy(alpha = 0.35f), shape)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(12.dp))
        Text(
            text = label,
            style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
            color = p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            Lucide.X,
            tr("移除", "Remove"),
            tint = p.inkMuted,
            modifier = Modifier
                .size(12.dp)
                .clickable(onClick = onRemove),
        )
    }
}

@Composable
private fun ContextRingDot(
    percent: Int,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val clamped = percent.coerceIn(0, 100)
    val ringColor = when {
        clamped >= 90 -> p.danger
        clamped >= 75 -> p.warning
        else -> p.accent
    }
    val trackColor = p.borderStrong
    Row(
        modifier = Modifier
            .clip(codexSquircle(CodexRadii.Pill))
            .background(if (clamped >= 75) ringColor.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(modifier = Modifier.size(14.dp)) {
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            drawArc(color = trackColor, startAngle = 0f, sweepAngle = 360f, useCenter = false, style = stroke)
            drawArc(color = ringColor, startAngle = -90f, sweepAngle = 360f * (clamped / 100f), useCenter = false, style = stroke)
        }
        if (clamped >= 60) {
            Text(
                text = "$clamped%",
                style = CodexTabularMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = ringColor,
            )
        }
    }
}

@Composable
private fun ImageAttachmentThumbnail(
    guestPath: String,
    onRemove: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var bitmap by remember(guestPath) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(guestPath) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val app = ctx.applicationContext
                val layout = RuntimePaths(
                    filesDir = app.filesDir,
                    nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
                    systemOverride = RuntimePreferences.get(app).selectedSystem,
                ).layout()
                val direct = File(guestPath)
                val resolved = if (direct.isFile && direct.canRead()) {
                    direct
                } else {
                    layout.guestToHost(guestPath) ?: return@runCatching null
                }
                if (!resolved.isFile || !resolved.canRead()) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(resolved.absolutePath, bounds)
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                val sample = (maxDim / 192).coerceAtLeast(1)
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(resolved.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }

    val shape = codexSquircle(10.dp)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.75.dp, p.borderStrong, shape),
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = File(guestPath).name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Lucide.Image, null, tint = p.inkMuted, modifier = Modifier.size(18.dp))
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(3.dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.72f))
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.X, tr("移除图片", "Remove image"), tint = Color.White, modifier = Modifier.size(10.dp))
        }
    }
}

private fun copyPickedImageToCodexAttachments(context: Context, uri: Uri): String? {
    return runCatching {
        val app = context.applicationContext
        val paths = RuntimePaths(
            filesDir = app.filesDir,
            nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
            systemOverride = RuntimePreferences.get(app).selectedSystem,
        )
        val layout = paths.layout()
        val attachDir = File(layout.hostCodexHome, "attachments").apply { mkdirs() }
        val target = File(attachDir, "img-${System.currentTimeMillis()}.jpg")
        app.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { out -> input.copyTo(out) }
        } ?: return null
        layout.hostToGuest(target)
    }.getOrNull()
}
