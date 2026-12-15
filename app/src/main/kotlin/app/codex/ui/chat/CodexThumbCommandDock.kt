package app.codex.ui.chat

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.RefreshCw
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.runtime.RuntimePaths
import app.codex.core.runtime.RuntimePreferences
import app.codex.protocol.ApprovalsReviewer
import app.codex.protocol.AskForApproval
import app.codex.protocol.CodexSessionState
import app.codex.protocol.QueuedSubmission
import app.codex.protocol.ReasoningEffort
import app.codex.protocol.ThreadGoalStatus
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.CodexWavyProgressBar
import app.codex.ui.effects.codexGlassSurface
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexInsetField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.AtSign
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.FolderGit2
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.ImagePlus
import com.composables.icons.lucide.Infinity
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Paperclip
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.MicOff
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.MessageSquareDashed
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Target
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap
import dev.chrisbanes.haze.HazeState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val LONG_PASTE_THRESHOLD_CHARS = 1500

private sealed interface InlineTrigger {
    data class Slash(val prefix: String) : InlineTrigger
    data class Mention(val tokenStart: Int, val query: String) : InlineTrigger
    data class Skill(val tokenStart: Int, val query: String) : InlineTrigger
}

/**
 * 3-Layer Floating Liquid Glass Thumb Command Dock anchored at bottom of Deck 1:
 *  - Inline Floating Autocomplete Tray for `/commands`, `@files`, and `$skills`
 *  - Layer 3 (Top): Live Goal / Plan progress strip & Swipe-to-Steer / Edit / Reorder Queue bar
 *  - Layer 2 (Middle): Precision capability pills (Model+Effort/∞, Context %, Sandbox/Guardian, Plan, Realtime Voice, /, @, $)
 *  - Layer 1 (Bottom): Concentric 18dp Compose TextFieldState input, >1500-char Paste Auto-Collapse,
 *    Tap/Swipe-Right Ghost Prediction accept, Live Dictation waveform, Embedded Photo Picker, and CTA Send/Stop.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    var editQueueDraft by remember { mutableStateOf("") }

    LaunchedEffect(ui.goalEditorRequestNonce) {
        if (ui.goalEditorRequestNonce > 0) {
            goalEditorDraft = session.goal?.objective.orEmpty()
            showGoalEditorDialog = true
        }
    }

    LaunchedEffect(ui.composerSheetRequest) {
        when (ui.composerSheetRequest?.first) {
            "permissions" -> showPermissionsSheet = true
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
            "/side" to tr("开启旁路提问（继承当前上下文，不打断主线程）", "Open Side Chat with main thread context"),
            "/subagents" to tr("查看并切换当前线程的所有子代理", "Inspect & switch active thread subagents"),
            "/agents" to tr("打开代理指挥中心（全局任务状态总览）", "Open Agent Command Center overview"),
            "/goal" to tr("查看、设定或编辑长时自主运行目标", "Set or edit a long-running Goal"),
            "/goal pause" to tr("暂停当前长时目标", "Pause active Goal"),
            "/goal resume" to tr("恢复已暂停的长时目标", "Resume paused Goal"),
            "/goal clear" to tr("清除当前长时目标", "Clear active Goal"),
            "/persistent" to tr("切换 Persistent (∞) 零 Token 休眠模式", "Toggle Persistent (∞) mode"),
            "/review" to tr("对当前未提交更改发起代码审查", "Review uncommitted workspace changes"),
            "/compact" to tr("压缩当前会话上下文", "Compact conversation context"),
            "/recap" to tr("总结本线程进展与待办事项", "Summarize thread progress & next steps"),
            "/init" to tr("分析仓库并生成 AGENTS.md 指导文件", "Generate AGENTS.md for this workspace"),
            "/fork" to tr("从当前对话分叉出新线程", "Fork current thread"),
            "/undo" to tr("撤回上一轮对话与文件变更", "Revert last turn and changes"),
            "/stop" to tr("立即中断当前正在运行的轮次", "Interrupt active turn"),
            "/model" to tr("打开模型与思考深度控制台", "Open model & reasoning effort console"),
            "/permissions" to tr("选择权限模式（Ask / Guardian / Full Auto）", "Choose permission mode (Ask / Guardian / Full Auto)"),
            "/skills" to tr("浏览并附加 Codex 技能 ($)", "Browse & attach Codex skills ($)"),
            "/mention" to tr("模糊检索并引用工作区文件 (@)", "Fuzzy search & mention workspace files (@)"),
            "/voice" to tr("开启实时语音对话模式", "Open Live Realtime Voice session"),
            "/usage" to tr("查看当前会话 Token 与上下文窗口用量", "Show token & context window usage"),
            "/effort " to tr("设置思考深度（low/medium/high/xhigh/max）", "Set reasoning effort"),
            "/approval" to tr("快速循环切换工具审批策略", "Cycle tool approval policy"),
            "/fast" to tr("切换至 Fast 快速服务档位", "Switch to Fast service tier"),
            "/flex" to tr("切换至 Flex 弹性服务档位", "Switch to Flex service tier"),
            "/rename " to tr("重命名当前线程", "Rename active thread"),
            "/copy" to tr("复制最新一条助手回复", "Copy last assistant reply"),
            "/pwd" to tr("查看当前工作区路径", "Show current workspace path"),
            "/ps" to tr("查看后台运行中的终端进程", "List background terminals"),
            "/archive" to tr("归档当前线程", "Archive active thread"),
            "/memory" to tr("刷新当前线程记忆摘要", "Refresh thread memory summary"),
            "/status" to tr("查看当前模型、通道与 Token 状态", "Show active model, provider & tokens"),
            "/new" to tr("开启全新线程", "Start a new thread"),
            "/help" to tr("查看全部支持的斜杠命令", "Show all slash commands"),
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

    // Consume external draft injections (e.g. from Deck 2 Browser Annotate, Files, or Diff inline review).
    LaunchedEffect(ui.pendingDraftInjection) {
        val injected = controller.consumeDraftInjection()
        if (!injected.isNullOrBlank()) {
            val cur = textFieldState.text.toString()
            val merged = if (cur.isBlank()) injected else "$cur\n$injected"
            textFieldState.setTextAndPlaceCursorAtEnd(merged)
        }
    }

    // Auto-collapse pasted text blocks > 1,500 characters into a `@Pasted text.txt` file attachment
    val draftText = textFieldState.text.toString()
    var lastDraftLen by remember { mutableStateOf(0) }
    LaunchedEffect(draftText) {
        val delta = draftText.length - lastDraftLen
        if (delta > LONG_PASTE_THRESHOLD_CHARS && draftText.length > LONG_PASTE_THRESHOLD_CHARS) {
            val savedPath = writePastedTextToCodexAttachment(ctx, draftText)
            if (savedPath != null) {
                val fileName = File(savedPath).name
                controller.addMentionedFile(fileName, savedPath)
                textFieldState.clearText()
                controller.setStatus(tr("长文本已自动折叠为附件 @$fileName", "Long paste attached as @$fileName"))
            }
        }
        lastDraftLen = textFieldState.text.length
    }

    // Detect live inline `/`, `@`, or `$` trigger at end of composer text
    val inlineTrigger = remember(draftText) { detectInlineTrigger(draftText) }
    LaunchedEffect(inlineTrigger) {
        when (inlineTrigger) {
            is InlineTrigger.Mention -> controller.searchFilesForMention(ctx, inlineTrigger.query)
            is InlineTrigger.Skill -> if (ui.availableSkills.isEmpty()) controller.loadSkillsForComposer(ctx)
            else -> Unit
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        // --- Inline Floating `/`, `@`, `$` Autocomplete Tray ---
        when (val trig = inlineTrigger) {
            is InlineTrigger.Slash -> {
                val matches = slashCatalog.filter { it.first.startsWith(trig.prefix, ignoreCase = true) }
                if (matches.isNotEmpty()) {
                    InlineAutocompleteCard(hazeState = hazeState, capabilities = capabilities) {
                        matches.take(5).forEach { (cmd, desc) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(codexSquircle(CodexRadii.Button))
                                    .clickable {
                                        if (cmd.endsWith(" ")) {
                                            textFieldState.setTextAndPlaceCursorAtEnd(cmd)
                                        } else {
                                            textFieldState.clearText()
                                            controller.sendOrQueuePrompt(ctx, cmd)
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(cmd.trim(), style = CodexTabularMonoStyle.copy(fontSize = 12.sp), color = p.accent)
                                Spacer(Modifier.width(10.dp))
                                Text(desc, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            is InlineTrigger.Mention -> {
                if (ui.fileSuggestions.isNotEmpty()) {
                    InlineAutocompleteCard(hazeState = hazeState, capabilities = capabilities) {
                        ui.fileSuggestions.take(5).forEach { res ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(codexSquircle(CodexRadii.Button))
                                    .clickable {
                                        val name = res.fileName.ifBlank { res.path.substringAfterLast('/') }
                                        controller.addMentionedFile(name, res.path)
                                        val stripped = draftText.substring(0, trig.tokenStart).trimEnd()
                                        textFieldState.setTextAndPlaceCursorAtEnd(if (stripped.isEmpty()) "" else "$stripped ")
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(res.path, style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            is InlineTrigger.Skill -> {
                val hits = ui.availableSkills.filter {
                    trig.query.isBlank() || it.name.contains(trig.query, ignoreCase = true)
                }
                if (hits.isNotEmpty()) {
                    InlineAutocompleteCard(hazeState = hazeState, capabilities = capabilities) {
                        hits.take(5).forEach { sk ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(codexSquircle(CodexRadii.Button))
                                    .clickable {
                                        controller.toggleSkillAttachment(sk)
                                        val stripped = draftText.substring(0, trig.tokenStart).trimEnd()
                                        textFieldState.setTextAndPlaceCursorAtEnd(if (stripped.isEmpty()) "" else "$stripped ")
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("$${sk.name}", style = CodexTabularMonoStyle.copy(fontSize = 12.sp), color = p.accent)
                                if (sk.description.isNotBlank()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(sk.description, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            null -> Unit
        }

        // --- Layer 3A: Live Goal / Plan Progress Strip (1:1 Codex Desktop, expands UPWARDS cleanly) ---
        val plan = session.plan
        val goal = session.goal
        var liveGoalElapsedSeconds by remember(goal?.threadId, goal?.timeUsedSeconds, goal?.updatedAt) {
            mutableLongStateOf(goal?.timeUsedSeconds ?: 0L)
        }
        LaunchedEffect(goal?.threadId, goal?.status, goal?.timeUsedSeconds, goal?.updatedAt) {
            liveGoalElapsedSeconds = goal?.timeUsedSeconds ?: 0L
            if (goal != null && goal.status == ThreadGoalStatus.Active) {
                while (true) {
                    delay(1_000L)
                    liveGoalElapsedSeconds += 1L
                }
            }
        }
        if (plan != null || goal != null || session.isPersistentResting) {
            val goalStatusColor = when (goal?.status) {
                ThreadGoalStatus.Active -> p.accent
                ThreadGoalStatus.Paused -> p.warning
                ThreadGoalStatus.Blocked, ThreadGoalStatus.UsageLimited, ThreadGoalStatus.BudgetLimited -> p.danger
                ThreadGoalStatus.Complete -> p.success
                null -> if (session.isPersistentResting) p.info else p.accent
            }
            val goalStatusLabel = when (goal?.status) {
                ThreadGoalStatus.Active -> tr("运行中", "Active")
                ThreadGoalStatus.Paused -> tr("已暂停", "Paused")
                ThreadGoalStatus.Blocked -> tr("已停滞", "Stalled")
                ThreadGoalStatus.UsageLimited -> tr("用量受限", "Usage limited")
                ThreadGoalStatus.BudgetLimited -> tr("预算已达", "Budget limit")
                ThreadGoalStatus.Complete -> tr("已完成", "Complete")
                null -> ""
            }
            val canToggleGoalPause = goal != null && goal.status in setOf(
                ThreadGoalStatus.Active,
                ThreadGoalStatus.Paused,
                ThreadGoalStatus.Blocked,
                ThreadGoalStatus.UsageLimited,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .codexGlassSurface(
                        hazeState = hazeState,
                        capabilities = capabilities,
                        radius = CodexRadii.Card,
                        tintColor = p.surfaceDock.copy(alpha = 0.90f),
                        opaqueFallbackColor = p.surface,
                        isDark = p.isDark,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                // Upward-expanding Goal Detail Card (matches Codex Desktop top-start popover)
                AnimatedVisibility(visible = showGoalDetails && goal != null) {
                    if (goal != null) {
                        Column(
                            modifier = Modifier.padding(bottom = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(codexSquircle(6.dp))
                                            .background(goalStatusColor.copy(alpha = 0.16f))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = goalStatusLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = goalStatusColor,
                                        )
                                    }
                                    val tokSummary = if (goal.tokenBudget != null) {
                                        "${formatCompactGoalTokens(goal.tokensUsed)} / ${formatCompactGoalTokens(goal.tokenBudget!!)} tok"
                                    } else if (goal.tokensUsed > 0L) {
                                        "${formatCompactGoalTokens(goal.tokensUsed)} tok"
                                    } else {
                                        null
                                    }
                                    if (tokSummary != null) {
                                        Text(
                                            text = tokSummary,
                                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                            color = p.inkSecondary,
                                        )
                                    }
                                }
                                Text(
                                    text = formatGoalSeconds(liveGoalElapsedSeconds),
                                    style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                    color = p.inkSecondary,
                                )
                            }
                            Text(
                                text = goal.objective.ifBlank { tr("长时自主目标运行中", "Long-running Goal active") },
                                style = MaterialTheme.typography.bodySmall,
                                color = p.ink,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (canToggleGoalPause) {
                                    val isActive = goal.status == ThreadGoalStatus.Active
                                    GoalActionChip(
                                        icon = if (isActive) Lucide.Pause else Lucide.Play,
                                        label = if (isActive) tr("暂停", "Pause") else tr("继续", "Resume"),
                                        tint = p.accent,
                                        onClick = {
                                            haptics.sliderTick(0)
                                            controller.toggleGoalPause()
                                        },
                                    )
                                }
                                GoalActionChip(
                                    icon = Lucide.Pencil,
                                    label = tr("编辑", "Edit"),
                                    tint = p.ink,
                                    onClick = {
                                        haptics.sliderTick(0)
                                        goalEditorDraft = goal.objective
                                        showGoalEditorDialog = true
                                    },
                                )
                                GoalActionChip(
                                    icon = Lucide.X,
                                    label = tr("清除", "Clear"),
                                    tint = p.inkMuted,
                                    onClick = {
                                        haptics.sliderTick(0)
                                        showGoalDetails = false
                                        controller.clearGoal()
                                    },
                                )
                            }
                            HorizontalDivider(color = p.borderLight, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }

                // Upward-expanding Plan Checklist
                AnimatedVisibility(visible = showPlanChecklist && plan != null) {
                    Column(
                        modifier = Modifier.padding(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        plan?.plan?.forEach { step ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val done = step.status == "completed"
                                val active = step.status == "inProgress"
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                done -> p.success
                                                active -> p.accent
                                                else -> p.inkMuted
                                            },
                                        ),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = step.step,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (done) p.inkMuted else p.ink,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider(color = p.borderLight, modifier = Modifier.padding(top = 4.dp))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = goal != null || plan != null) {
                            haptics.sliderTick(0)
                            if (goal != null) showGoalDetails = !showGoalDetails
                            else if (plan != null) showPlanChecklist = !showPlanChecklist
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (goal != null) {
                        if (goal.status == ThreadGoalStatus.Active) {
                            val pulse = rememberInfiniteTransition(label = "goalPulse").animateFloat(
                                initialValue = 0.45f,
                                targetValue = 1.0f,
                                animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                                label = "goalDotAlpha",
                            ).value
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .alpha(pulse)
                                    .clip(CircleShape)
                                    .background(goalStatusColor),
                            )
                        } else if (goal.status == ThreadGoalStatus.Complete) {
                            Icon(Lucide.Check, null, tint = p.success, modifier = Modifier.size(14.dp))
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(goalStatusColor),
                            )
                        }
                    } else {
                        Icon(
                            imageVector = if (session.isPersistentResting) Lucide.Infinity else Lucide.ListChecks,
                            contentDescription = null,
                            tint = if (session.isPersistentResting) p.info else p.accent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = when {
                            goal != null -> goal.objective.ifBlank { tr("长时目标执行中", "Goal active") }
                            session.isPersistentResting -> tr("Persistent 休眠中 (0 tok)", "Persistent resting (0 tok)")
                            else -> plan?.explanation?.takeIf { it.isNotBlank() }
                                ?: tr("执行计划进度", "Plan progress")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (goal != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = formatGoalSeconds(liveGoalElapsedSeconds),
                            style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                            color = p.inkSecondary,
                        )
                        if (canToggleGoalPause) {
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = if (goal.status == ThreadGoalStatus.Active) Lucide.Pause else Lucide.Play,
                                contentDescription = if (goal.status == ThreadGoalStatus.Active) tr("暂停", "Pause") else tr("继续", "Resume"),
                                tint = p.accent,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable {
                                        haptics.sliderTick(0)
                                        controller.toggleGoalPause()
                                    },
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Lucide.Pencil,
                            contentDescription = tr("编辑目标", "Edit Goal"),
                            tint = p.inkSecondary,
                            modifier = Modifier
                                .size(14.dp)
                                .clickable {
                                    haptics.sliderTick(0)
                                    goalEditorDraft = goal.objective
                                    showGoalEditorDialog = true
                                },
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Lucide.X,
                            contentDescription = tr("清除目标", "Clear Goal"),
                            tint = p.inkMuted,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable {
                                    haptics.sliderTick(0)
                                    showGoalDetails = false
                                    controller.clearGoal()
                                },
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showGoalDetails) Lucide.ChevronDown else Lucide.ChevronUp,
                            contentDescription = null,
                            tint = p.inkMuted,
                            modifier = Modifier.size(14.dp),
                        )
                    } else if (plan != null) {
                        val doneCount = plan.plan.count { it.status == "completed" }
                        Text(
                            text = "$doneCount/${plan.plan.size}",
                            style = CodexTabularMonoStyle,
                            color = p.inkSecondary,
                        )
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showPlanChecklist) Lucide.ChevronDown else Lucide.ChevronUp,
                            contentDescription = null,
                            tint = p.inkMuted,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                if (session.turnInFlight || goal?.status == ThreadGoalStatus.Active) {
                    Spacer(Modifier.height(6.dp))
                    val ratio = when {
                        plan != null && plan.plan.isNotEmpty() ->
                            plan.plan.count { s -> s.status == "completed" }.toFloat() / plan.plan.size.toFloat()
                        goal?.tokenBudget != null && goal.tokenBudget!! > 0L ->
                            (goal.tokensUsed.toFloat() / goal.tokenBudget!!.toFloat()).coerceIn(0f, 1f)
                        else -> null
                    }
                    CodexWavyProgressBar(
                        progress = ratio,
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                    )
                }
            }
        }

        // --- Layer 3B: Queue Paused Banner + Swipe-to-Steer Queued Turns ---
        if (ui.queuePausedByInterrupt && session.queuedTurns.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(codexSquircle(CodexRadii.Panel))
                    .background(p.warningSoft)
                    .border(0.75.dp, p.warning.copy(alpha = 0.35f), codexSquircle(CodexRadii.Panel))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr("已中断，排队消息已暂停", "Queue paused because you interrupted"),
                    style = MaterialTheme.typography.labelMedium,
                    color = p.warning,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = tr("继续", "Resume"),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(p.surfaceElevated)
                        .clickable { controller.resumeQueuedTurns() }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }

        session.queuedTurns.forEachIndexed { idx, queued ->
            QueuedSwipeChip(
                item = queued,
                canMoveUp = idx > 0,
                haptics = haptics,
                onSteer = { controller.steerQueuedItem(queued) },
                onMoveUp = {
                    val ids = session.queuedTurns.map { it.id }.toMutableList()
                    if (idx > 0 && idx < ids.size) {
                        val moved = ids.removeAt(idx)
                        ids.add(idx - 1, moved)
                        controller.reorderQueuedItems(ids)
                    }
                },
                onEdit = {
                    editingQueueItem = queued
                    editQueueDraft = queued.previewText
                },
                onRemove = { controller.removeQueuedItem(queued.id) },
            )
        }

        // --- 1:1 Codex Desktop True Floating Island Composer (Detached Shadow + Frosted Glass + Quiet Footer) ---
        val composerShape = remember { codexSquircle(CodexRadii.Dock) }
        val composerBorderColor by animateColorAsState(
            targetValue = when {
                isComposerFocused -> p.accent.copy(alpha = 0.58f)
                session.turnInFlight -> p.info.copy(alpha = 0.42f)
                else -> p.borderStrong
            },
            animationSpec = tween(180),
            label = "composerBorder",
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Main floating composer island
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = if (isComposerFocused) 20.dp else 14.dp,
                        shape = composerShape,
                        ambientColor = Color.Black.copy(alpha = if (p.isDark) 0.48f else 0.14f),
                        spotColor = Color.Black.copy(alpha = if (p.isDark) 0.62f else 0.20f),
                    )
                    .codexGlassSurface(
                        hazeState = hazeState,
                        capabilities = capabilities,
                        radius = CodexRadii.Dock,
                        tintColor = p.surfaceDock.copy(alpha = if (p.isDark) 0.88f else 0.95f),
                        opaqueFallbackColor = p.surfaceDock,
                        isDark = p.isDark,
                    )
                    .border(0.85.dp, composerBorderColor, composerShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Attached context chips row (images, @files, $skills)
                if (ui.attachedImagePaths.isNotEmpty() || ui.mentionedFiles.isNotEmpty() || ui.selectedSkills.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ui.attachedImagePaths.forEach { path ->
                            ImageAttachmentThumbnail(
                                path = path,
                                onRemove = { controller.removeAttachedImage(path) },
                            )
                        }
                        ui.mentionedFiles.forEach { (name, path) ->
                            AttachmentChip(
                                label = "@$name",
                                onRemove = { controller.removeMentionedFile(path) },
                            )
                        }
                        ui.selectedSkills.forEach { sk ->
                            AttachmentChip(
                                label = "$${sk.name}",
                                onRemove = { controller.toggleSkillAttachment(sk) },
                            )
                        }
                    }
                }

                // Ghost Prediction Chip (Tap OR Swipe-Right to accept)
                val prediction = session.prediction
                if (prediction != null && textFieldState.text.isEmpty() && !session.turnInFlight) {
                    var ghostDragX by remember(prediction.text) { mutableFloatStateOf(0f) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(10.dp))
                            .background(if (ghostDragX > 48f) p.accentSoft else p.surfaceWell)
                            .border(0.5.dp, p.borderLight, codexSquircle(10.dp))
                            .pointerInput(prediction.text) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        if (ghostDragX > 64f) {
                                            haptics.swipeDetent(true)
                                            textFieldState.setTextAndPlaceCursorAtEnd(prediction.text)
                                            controller.dismissPrediction()
                                        }
                                        ghostDragX = 0f
                                    },
                                    onDragCancel = { ghostDragX = 0f },
                                    onHorizontalDrag = { _, delta -> if (delta > 0f) ghostDragX += delta },
                                )
                            }
                            .clickable {
                                haptics.swipeDetent(true)
                                textFieldState.setTextAndPlaceCursorAtEnd(prediction.text)
                                controller.dismissPrediction()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = prediction.text,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(6.dp))
                        CodexDesktopKbdBadge(text = tr("采纳", "Tab"), accent = true)
                    }
                }

                // Live Dictation RMS Waveform Strip
                AnimatedVisibility(visible = voiceState.dictating) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(10.dp))
                            .background(p.accentSoft)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        VoiceWaveformBars(level = voiceState.rmsLevel, color = p.accent)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = voiceState.partialTranscript.ifBlank { tr("正在听写…", "Listening…") },
                            style = MaterialTheme.typography.bodySmall,
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Lucide.MicOff,
                            contentDescription = null,
                            tint = p.danger,
                            modifier = Modifier
                                .size(17.dp)
                                .clickable { CodexVoiceHelper.shared.stopDictation() },
                        )
                    }
                }

                // Full-width clean TextFieldState input area (1:1 Codex Desktop)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp, max = 144.dp)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (textFieldState.text.isEmpty()) {
                        Text(
                            text = if (session.turnInFlight) {
                                tr("输入追问以排队或插队…", "Ask a follow-up to queue or steer…")
                            } else {
                                tr("向 Codex 提问，输入 / 命令、@ 文件、$ 技能…", "Ask Codex anything, or type / @ $…")
                            },
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        state = textFieldState,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp, color = p.ink),
                        cursorBrush = SolidColor(p.accent),
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isComposerFocused = it.isFocused },
                    )
                }

                // Bottom Action Bar inside composer card: [+] [Model·Effort] [Plan]  <--->  [CtxRing] [Steer?] [Mic] [Send/Stop]
                val hasInput = textFieldState.text.isNotBlank() ||
                    ui.attachedImagePaths.isNotEmpty() ||
                    ui.mentionedFiles.isNotEmpty() ||
                    ui.selectedSkills.isNotEmpty()
                val showStop = session.turnInFlight && !hasInput

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Unified [+] Attach & Insert Tools button (1:1 Codex Desktop)
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.borderLight, CircleShape)
                            .clickable {
                                haptics.sliderTick(0)
                                showAttachMenu = true
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Lucide.Plus, tr("插入与工具", "Add"), tint = p.inkSecondary, modifier = Modifier.size(16.dp))
                    }

                    // Model · Effort selector pill (1-tap opens Reasoning Slider + Persistent + Model Console)
                    val modelLabel = session.activeModel?.substringAfterLast('/')?.take(18) ?: tr("模型", "Model")
                    val effortTag = if (ui.persistentMode) "∞" else effortShortLabel(ui.effort)
                    DockPill(
                        icon = if (ui.persistentMode) Lucide.Infinity else Lucide.Cpu,
                        label = "$modelLabel · $effortTag",
                        highlighted = ui.persistentMode,
                        onClick = { showModelConsole = true },
                    )

                    // Compact Plan Mode pill
                    DockPill(
                        icon = Lucide.ListChecks,
                        label = "Plan",
                        highlighted = ui.planMode,
                        onClick = {
                            haptics.sliderTick(1)
                            controller.togglePlanMode()
                        },
                    )

                    Spacer(Modifier.weight(1f))

                    // Mid-turn 1-tap Steer button when typing while a turn is running (1:1 Codex Desktop)
                    if (session.turnInFlight && hasInput) {
                        Row(
                            modifier = Modifier
                                .clip(codexSquircle(CodexRadii.Pill))
                                .background(p.accentSoft)
                                .border(0.5.dp, p.accent.copy(alpha = 0.45f), codexSquircle(CodexRadii.Pill))
                                .clickable {
                                    haptics.sliderTick(2)
                                    val txt = textFieldState.text.toString()
                                    controller.sendOrQueuePrompt(ctx, txt, forceSteer = true) {
                                        textFieldState.clearText()
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(Lucide.Zap, null, tint = p.accent, modifier = Modifier.size(11.dp))
                            Text(
                                text = tr("插队", "Steer"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                            )
                        }
                    } else {
                        // Circular Context Usage Ring (1:1 Codex Desktop)
                        val usage = session.tokenUsage
                        val ctxPct = usage?.contextUsedPercent?.toInt()?.takeIf { it > 0 }
                        if (ctxPct != null) {
                            val usedTok = usage.last.totalTokens.takeIf { it > 0L } ?: usage.total.totalTokens
                            val maxTok = usage.modelContextWindow
                            val label = if (maxTok != null && maxTok > 0L && usedTok > 0L) {
                                "${formatCompactGoalTokens(usedTok)}/${formatCompactGoalTokens(maxTok)}"
                            } else {
                                "$ctxPct%"
                            }
                            ContextUsageRingPill(
                                percent = ctxPct,
                                label = label,
                                onClick = { showModelConsole = true },
                            )
                        }
                    }

                    // Voice Dictation icon button
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (voiceState.dictating) p.danger.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable {
                                if (voiceState.dictating) {
                                    CodexVoiceHelper.shared.stopDictation()
                                } else {
                                    CodexVoiceHelper.shared.startDictation(ctx) { spoken ->
                                        val cur = textFieldState.text.toString()
                                        val next = if (cur.isBlank()) spoken else "$cur $spoken"
                                        textFieldState.setTextAndPlaceCursorAtEnd(next)
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (voiceState.dictating) Lucide.MicOff else Lucide.Mic,
                            contentDescription = null,
                            tint = if (voiceState.dictating) p.danger else p.inkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    // Send / Queue / Stop Primary Circle CTA
                    val ctaBgColor by animateColorAsState(
                        targetValue = when {
                            showStop -> p.danger
                            hasInput -> p.ctaBg
                            else -> p.surfaceRaised
                        },
                        animationSpec = tween(150),
                        label = "ctaBg",
                    )
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(ctaBgColor)
                            .clickable(enabled = showStop || hasInput) {
                                if (showStop) {
                                    haptics.emergencyAbort()
                                    onInterrupt()
                                } else {
                                    haptics.sliderTick(3)
                                    onSend()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (showStop) Lucide.Square else Lucide.ArrowUp,
                            contentDescription = null,
                            tint = when {
                                showStop -> Color.White
                                hasInput -> p.ctaInk
                                else -> p.inkMuted
                            },
                            modifier = Modifier.size(if (showStop) 12.dp else 16.dp),
                        )
                    }
                }
            }

            // Quiet Codex Desktop Footer Bar below composer: Workspace (left) · Approval + Live Voice (right)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val cwdBadge = session.activeCwd?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: tr("工作区", "Local")
                Row(
                    modifier = Modifier
                        .clip(codexSquircle(6.dp))
                        .clickable(onClick = onOpenExecutionSheet)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Lucide.FolderGit2, null, tint = p.inkMuted, modifier = Modifier.size(11.dp))
                    Text(
                        text = cwdBadge,
                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.weight(1f))

                val (approvalIcon, approvalLabel, approvalAccent) = when {
                    ui.approvalPolicy == AskForApproval.Never ->
                        Triple(Lucide.Zap, tr("全自动", "Full Auto"), true)
                    ui.approvalsReviewer == ApprovalsReviewer.AutoReview ->
                        Triple(Lucide.ShieldCheck, tr("Guardian", "Guardian"), true)
                    else ->
                        Triple(Lucide.Shield, tr("需审批", "Ask"), false)
                }
                Row(
                    modifier = Modifier
                        .clip(codexSquircle(6.dp))
                        .clickable {
                            haptics.sliderTick(1)
                            showPermissionsSheet = true
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = approvalIcon,
                        contentDescription = null,
                        tint = if (approvalAccent) p.accent else p.inkMuted,
                        modifier = Modifier.size(11.dp),
                    )
                    Text(
                        text = approvalLabel,
                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                        color = if (approvalAccent) p.accent else p.inkMuted,
                    )
                }

                if (session.realtimeSession?.active == true) {
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(6.dp))
                            .background(p.accentSoft)
                            .clickable(onClick = onOpenRealtimeVoice)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Lucide.AudioLines, null, tint = p.accent, modifier = Modifier.size(11.dp))
                        Text(tr("语音中", "Live"), style = CodexTabularMonoStyle.copy(fontSize = 10.sp), color = p.accent)
                    }
                }
            }
        }
    }

    // --- Unified [+] Insert & Tools Bento Sheet (1:1 Codex Desktop) ---
    if (showAttachMenu) {
        CodexDesktopSheet(
            title = tr("插入与工具", "Add to Prompt"),
            subtitle = tr("附件、文件引用、技能、斜杠命令与实时语音", "Photos, @files, \$skills, /commands & voice"),
            icon = Lucide.Plus,
            onDismiss = { showAttachMenu = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AttachBentoTile(
                        icon = Lucide.ImagePlus,
                        title = tr("图片 / 截图", "Photo"),
                        badge = "IMG",
                        onClick = {
                            showAttachMenu = false
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f),
                    )
                    AttachBentoTile(
                        icon = Lucide.AtSign,
                        title = tr("引用文件", "Mention File"),
                        badge = "@",
                        onClick = {
                            showAttachMenu = false
                            controller.searchFilesForMention(ctx, "")
                            showMentionSheet = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AttachBentoTile(
                        icon = Lucide.Sparkles,
                        title = tr("Codex 技能", "Skills"),
                        badge = "$",
                        onClick = {
                            showAttachMenu = false
                            controller.loadSkillsForComposer(ctx)
                            showSkillSheet = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                    AttachBentoTile(
                        icon = Lucide.Terminal,
                        title = tr("斜杠命令", "Commands"),
                        badge = "/",
                        onClick = {
                            showAttachMenu = false
                            showSlashSheet = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AttachBentoTile(
                        icon = Lucide.Target,
                        title = tr("长时目标", "Goal"),
                        badge = "/goal",
                        onClick = {
                            showAttachMenu = false
                            goalEditorDraft = session.goal?.objective.orEmpty()
                            showGoalEditorDialog = true
                        },
                        modifier = Modifier.weight(1f),
                    )
                    AttachBentoTile(
                        icon = Lucide.AudioLines,
                        title = tr("实时语音", "Live Voice"),
                        badge = "VOICE",
                        onClick = {
                            showAttachMenu = false
                            onOpenRealtimeVoice()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AttachBentoTile(
                        icon = Lucide.MessageSquareDashed,
                        title = tr("旁路提问", "Side Chat"),
                        badge = "/side",
                        onClick = {
                            showAttachMenu = false
                            controller.requestSideChat(null)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    AttachBentoTile(
                        icon = Lucide.GitCompare,
                        title = tr("代码审查", "Code Review"),
                        badge = "/review",
                        onClick = {
                            showAttachMenu = false
                            controller.startUncommittedCodeReview()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AttachBentoTile(
                        icon = Lucide.Paperclip,
                        title = tr("持久附件", "Attachments"),
                        badge = "/attachments",
                        onClick = {
                            showAttachMenu = false
                            controller.openAttachmentsSheet()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    AttachBentoTile(
                        icon = Lucide.ShieldCheck,
                        title = tr("护航审查", "Guardian"),
                        badge = "/guardian",
                        onClick = {
                            showAttachMenu = false
                            controller.runGuardianReview()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    // --- 1:1 Codex Desktop Permission Mode Picker Sheet (Ask / Guardian / Full Auto) ---
    if (showPermissionsSheet) {
        val currentModeIdx = when {
            ui.approvalPolicy == AskForApproval.Never -> 2
            ui.approvalsReviewer == ApprovalsReviewer.AutoReview -> 1
            else -> 0
        }
        CodexDesktopSheet(
            title = tr("权限与审批策略", "Permission Mode"),
            subtitle = tr("对齐 Codex 桌面端三档执行审批模式", "Official Codex Desktop approval modes"),
            icon = Lucide.ShieldCheck,
            onDismiss = { showPermissionsSheet = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val modes = listOf(
                    Triple(
                        Lucide.Shield,
                        tr("需审批 · Ask for approval", "Ask for approval"),
                        tr("每次执行高风险命令或修改前弹窗请求你确认", "Prompts you before running commands or sensitive edits"),
                    ) to (AskForApproval.OnRequest to ApprovalsReviewer.User),
                    Triple(
                        Lucide.ShieldCheck,
                        tr("Guardian 自动审查 · Auto-review", "Guardian · Auto-review"),
                        tr("由安全审查代理自动评估风险，仅拦截异常操作", "Automated security reviewer approves safe actions for you"),
                    ) to (AskForApproval.OnRequest to ApprovalsReviewer.AutoReview),
                    Triple(
                        Lucide.Zap,
                        tr("全自动 · Full Auto", "Full Auto"),
                        tr("工作区内直接自主执行，不中断等待人工审批", "Runs autonomously inside workspace without approval prompts"),
                    ) to (AskForApproval.Never to ApprovalsReviewer.User),
                )
                modes.forEachIndexed { idx, (meta, pair) ->
                    val (mIcon, mTitle, mDesc) = meta
                    val selected = idx == currentModeIdx
                    val rowShape = codexSquircle(13.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(if (selected) p.accentSoft else p.surface)
                            .border(
                                width = if (selected) 0.9.dp else 0.5.dp,
                                color = if (selected) p.accent.copy(alpha = 0.55f) else p.borderLight,
                                shape = rowShape,
                            )
                            .clickable {
                                haptics.sliderTick(idx + 1)
                                controller.setApprovalMode(pair.first, pair.second)
                                showPermissionsSheet = false
                            }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(codexSquircle(9.dp))
                                .background(if (selected) p.accent.copy(alpha = 0.18f) else p.surfaceWell),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(mIcon, null, tint = if (selected) p.accent else p.inkSecondary, modifier = Modifier.size(16.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = mTitle,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (selected) p.accent else p.ink,
                            )
                            Text(
                                text = mDesc,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = p.inkSecondary,
                            )
                        }
                        if (selected) {
                            Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }

    // --- Precision Model Switcher, Tactile Effort Detents, Persistent & Service Tier Console ---
    if (showModelConsole) {
        CodexModelConsoleSheet(
            session = session,
            chatUi = ui,
            haptics = haptics,
            onSelectEffort = { controller.setEffort(it) },
            onTogglePersistent = {
                haptics.persistentLock()
                controller.togglePersistentMode()
            },
            onSelectServiceTier = { controller.setServiceTier(it) },
            onOpenFullModelsHub = {
                showModelConsole = false
                onOpenModelsScreen()
            },
            onDismiss = { showModelConsole = false },
        )
    }

    // --- 1:1 Codex Desktop Slash Command Picker Sheet (custom-drawn, searchable, categorized) ---
    if (showSlashSheet) {
        var slashFilter by remember { mutableStateOf("") }
        val filteredSlash = remember(slashCatalog, slashFilter) {
            val q = slashFilter.trim().lowercase()
            if (q.isEmpty()) slashCatalog
            else slashCatalog.filter { (cmd, desc) ->
                cmd.lowercase().contains(q) || desc.lowercase().contains(q)
            }
        }
        val categorized = remember(filteredSlash) {
            listOf(
                tr("工作流与规划", "WORKFLOW & PLANNING") to filteredSlash.filter { it.first.trim() in setOf("/plan", "/goal", "/goal pause", "/goal resume", "/goal clear", "/persistent", "/review", "/recap", "/init") },
                tr("子代理与旁路", "AGENTS & SIDE CHAT") to filteredSlash.filter { it.first.trim() in setOf("/side", "/subagents", "/agents") },
                tr("模型、思考与权限", "MODEL & POLICY") to filteredSlash.filter { it.first.trim() in setOf("/model", "/permissions", "/effort", "/approval", "/fast", "/flex", "/usage", "/status", "/memory") },
                tr("会话、上下文与终端", "SESSION & TOOLS") to filteredSlash.filter { it.first.trim() in setOf("/skills", "/mention", "/voice", "/new", "/fork", "/undo", "/stop", "/compact", "/rename", "/copy", "/pwd", "/ps", "/archive", "/help", "!git status") },
            ).filter { it.second.isNotEmpty() }
        }
        CodexDesktopSheet(
            title = tr("Codex 斜杠命令", "Codex Commands"),
            subtitle = tr("共 ${slashCatalog.size} 条指令 · 点按执行或填入", "${slashCatalog.size} commands · Tap to run or insert"),
            icon = Lucide.Terminal,
            onDismiss = { showSlashSheet = false },
        ) {
            CodexDesktopSearchInput(
                value = slashFilter,
                onValueChange = { slashFilter = it },
                placeholder = tr("筛选斜杠命令，如 plan / agents / goal…", "Filter commands, e.g. plan, agents, goal…"),
                trailingHint = "/",
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (categorized.isEmpty()) {
                    item(key = "slash_empty") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(tr("没有匹配的斜杠命令", "No matching commands"), style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                        }
                    }
                } else {
                    categorized.forEach { (sectionTitle, itemsInSec) ->
                        item(key = "sec_$sectionTitle") {
                            CodexDesktopSectionHeader(title = sectionTitle, count = itemsInSec.size)
                        }
                        items(itemsInSec, key = { "sl_${it.first}" }) { (cmd, desc) ->
                            val cleanCmd = cmd.trim()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(codexSquircle(11.dp))
                                    .background(p.surface)
                                    .border(0.5.dp, p.borderLight, codexSquircle(11.dp))
                                    .clickable {
                                        showSlashSheet = false
                                        if (cmd.endsWith(" ")) {
                                            textFieldState.setTextAndPlaceCursorAtEnd(cmd)
                                        } else {
                                            controller.sendOrQueuePrompt(ctx, cmd)
                                            textFieldState.clearText()
                                        }
                                    }
                                    .padding(horizontal = 11.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CodexDesktopKbdBadge(text = cleanCmd, accent = true)
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    color = p.inkSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // --- 1:1 Codex Desktop @File Fuzzy Mention Sheet (custom-drawn, scrollable, ext badges) ---
    if (showMentionSheet) {
        var query by remember { mutableStateOf("") }
        val attachedPaths = remember(ui.mentionedFiles) { ui.mentionedFiles.mapTo(HashSet()) { it.second } }
        CodexDesktopSheet(
            title = tr("引用工作区文件", "Mention Workspace File"),
            subtitle = tr("已附加 ${ui.mentionedFiles.size} 个文件 · 模糊检索", "${ui.mentionedFiles.size} attached · Fuzzy search"),
            icon = Lucide.AtSign,
            onDismiss = { showMentionSheet = false },
        ) {
            CodexDesktopSearchInput(
                value = query,
                onValueChange = {
                    query = it
                    controller.searchFilesForMention(ctx, it)
                },
                placeholder = tr("输入文件名或路径关键字…", "Fuzzy search workspace files…"),
                trailingHint = "@",
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 430.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (ui.fileSuggestions.isEmpty()) {
                    item(key = "mention_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(p.surfaceWell.copy(alpha = 0.6f))
                                .padding(vertical = 28.dp, horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = tr("输入关键字开始检索工作区文件", "Type a filename to search your workspace"),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                } else {
                    items(ui.fileSuggestions, key = { "mf_${it.path}" }) { res ->
                        val fname = res.fileName.ifBlank { res.path.substringAfterLast('/') }
                        val dir = res.path.substringBeforeLast('/', "")
                        val ext = fname.substringAfterLast('.', "").uppercase().take(4)
                        val alreadyAttached = res.path in attachedPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(11.dp))
                                .background(if (alreadyAttached) p.accentSoft else p.surface)
                                .border(
                                    0.5.dp,
                                    if (alreadyAttached) p.accent.copy(alpha = 0.45f) else p.borderLight,
                                    codexSquircle(11.dp),
                                )
                                .clickable {
                                    controller.addMentionedFile(fname, res.path)
                                    showMentionSheet = false
                                }
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(codexSquircle(8.dp))
                                    .background(p.surfaceWell),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(14.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fname,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                    color = p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (dir.isNotBlank()) {
                                    Text(
                                        text = dir,
                                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                        color = p.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (alreadyAttached) {
                                Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(15.dp))
                            } else if (ext.isNotEmpty() && ext != fname.uppercase()) {
                                CodexDesktopKbdBadge(text = ext)
                            }
                        }
                    }
                }
            }
        }
    }

    // --- 1:1 Codex Desktop $Skills Picker Sheet (custom-drawn, searchable, rich skill cards) ---
    if (showSkillSheet) {
        var skillFilter by remember { mutableStateOf("") }
        val filteredSkills = remember(ui.availableSkills, skillFilter) {
            val q = skillFilter.trim().lowercase()
            if (q.isEmpty()) ui.availableSkills
            else ui.availableSkills.filter {
                it.name.lowercase().contains(q) || it.description.lowercase().contains(q)
            }
        }
        CodexDesktopSheet(
            title = tr("Codex 技能", "Codex Skills"),
            subtitle = tr(
                "已挂载 ${ui.selectedSkills.size} / ${ui.availableSkills.size} 个可用技能",
                "${ui.selectedSkills.size} attached · ${ui.availableSkills.size} enabled",
            ),
            icon = Lucide.Sparkles,
            iconTint = p.accent,
            onDismiss = { showSkillSheet = false },
            headerActions = {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(codexSquircle(8.dp))
                        .background(p.surfaceWell)
                        .border(0.5.dp, p.borderLight, codexSquircle(8.dp))
                        .clickable { controller.loadSkillsForComposer(ctx) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Lucide.RefreshCw, tr("刷新技能", "Refresh skills"), tint = p.inkSecondary, modifier = Modifier.size(13.dp))
                }
            },
        ) {
            CodexDesktopSearchInput(
                value = skillFilter,
                onValueChange = { skillFilter = it },
                placeholder = tr("搜索技能名称或用途…", "Search skills by name or description…"),
                trailingHint = "$",
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 430.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (filteredSkills.isEmpty()) {
                    item(key = "skills_empty") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(p.surfaceWell.copy(alpha = 0.6f))
                                .border(0.5.dp, p.borderLight, codexSquircle(12.dp))
                                .padding(vertical = 28.dp, horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (ui.availableSkills.isEmpty()) {
                                    tr("当前工作区未发现已启用技能，可在生态中心安装或启用", "No enabled skills in workspace — enable skills in Ecosystem")
                                } else {
                                    tr("没有匹配该关键字的技能", "No skills match your search")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                } else {
                    items(filteredSkills, key = { "sk_${it.path}" }) { sk ->
                        val selected = ui.selectedSkills.any { it.path == sk.path }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(if (selected) p.accentSoft else p.surface)
                                .border(
                                    0.6.dp,
                                    if (selected) p.accent.copy(alpha = 0.5f) else p.borderLight,
                                    codexSquircle(12.dp),
                                )
                                .clickable { controller.toggleSkillAttachment(sk) }
                                .padding(horizontal = 11.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(codexSquircle(9.dp))
                                    .background(if (selected) p.accent.copy(alpha = 0.22f) else p.surfaceWell),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Lucide.Sparkles,
                                    contentDescription = null,
                                    tint = if (selected) p.accent else p.inkSecondary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "$${sk.displayName}",
                                        style = CodexTabularMonoStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                        color = p.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    sk.scope.takeIf { it.isNotBlank() }?.let { sc ->
                                        CodexDesktopKbdBadge(text = sc)
                                    }
                                }
                                if (sk.displayDescription.isNotBlank()) {
                                    Text(
                                        text = sk.displayDescription,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                        color = p.inkSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) p.accent else p.surfaceWell)
                                    .border(
                                        0.6.dp,
                                        if (selected) p.accent else p.border,
                                        CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(Lucide.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGoalEditorDialog) {
        CodexDesktopDialog(
            title = if (session.goal != null) tr("编辑长时目标 (Goal)", "Edit Goal") else tr("设定长时目标 (Goal)", "Set Goal"),
            subtitle = tr(
                "Codex 将围绕此目标持续自主推进，并在输入框上方实时展示耗时与状态。",
                "Codex will autonomously work toward this objective and track progress above the composer.",
            ),
            icon = Lucide.Target,
            onDismiss = { showGoalEditorDialog = false },
            confirmLabel = tr("保存目标", "Save Goal"),
            confirmEnabled = goalEditorDraft.isNotBlank(),
            onConfirm = {
                controller.setGoal(goalEditorDraft.trim(), ctx)
                showGoalEditorDialog = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = goalEditorDraft,
                onValueChange = { goalEditorDraft = it },
                placeholder = tr("例如：修复全部单元测试并优化首屏加载速度", "e.g., Fix all failing tests and optimize startup"),
                singleLine = false,
                modifier = Modifier.fillMaxWidth().heightIn(min = 76.dp),
            )
        }
    }

    editingQueueItem?.let { qItem ->
        CodexDesktopDialog(
            title = tr("编辑排队消息", "Edit Queued Message"),
            subtitle = tr("修改后将在当前轮次完成时按新指令自动执行。", "Updated instruction will run automatically next."),
            onDismiss = { editingQueueItem = null },
            confirmLabel = tr("保存", "Save"),
            confirmEnabled = editQueueDraft.isNotBlank(),
            onConfirm = {
                controller.editQueuedItem(qItem.id, editQueueDraft)
                editingQueueItem = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = editQueueDraft,
                onValueChange = { editQueueDraft = it },
                placeholder = tr("修改排队指令内容…", "Edit queued instruction…"),
                singleLine = false,
                minHeight = 76.dp,
                monospace = false,
            )
        }
    }
}
@Composable
private fun InlineAutocompleteCard(
    hazeState: HazeState?,
    capabilities: CodexVisualCapabilities,
    content: @Composable () -> Unit,
) {
    val p = LocalCodexPalette.current
    val autoShape = remember { codexSquircle(CodexRadii.Card) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 14.dp,
                shape = autoShape,
                ambientColor = Color.Black.copy(alpha = if (p.isDark) 0.45f else 0.12f),
                spotColor = Color.Black.copy(alpha = if (p.isDark) 0.55f else 0.16f),
            )
            .codexGlassSurface(
                hazeState = hazeState,
                capabilities = capabilities,
                radius = CodexRadii.Card,
                tintColor = p.surfaceElevated.copy(alpha = 0.94f),
                opaqueFallbackColor = p.surfaceElevated,
                isDark = p.isDark,
            )
            .padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        content()
    }
}

private fun detectInlineTrigger(text: String): InlineTrigger? {
    if (text.isEmpty() || text.endsWith("\n")) return null
    val trimmedStart = text.trimStart()
    if (trimmedStart.startsWith("/") && !trimmedStart.contains(' ') && !trimmedStart.contains('\n')) {
        return InlineTrigger.Slash(trimmedStart)
    }
    val lastSpace = text.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
    val tokenStart = lastSpace + 1
    val token = text.substring(tokenStart)
    if (token.startsWith("@") && token.length >= 1) {
        return InlineTrigger.Mention(tokenStart = tokenStart, query = token.removePrefix("@"))
    }
    if (token.startsWith("$") && token.length >= 1) {
        return InlineTrigger.Skill(tokenStart = tokenStart, query = token.removePrefix("$"))
    }
    return null
}

@Composable
private fun QueuedSwipeChip(
    item: QueuedSubmission,
    canMoveUp: Boolean,
    haptics: CodexHaptics,
    onSteer: () -> Unit,
    onMoveUp: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var dragX by remember(item.id) { mutableFloatStateOf(0f) }
    var triggered by remember(item.id) { mutableStateOf(false) }
    val shape = codexSquircle(CodexRadii.Panel)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when {
                    dragX > 60f -> p.accentSoft
                    dragX < -60f -> p.dangerSoft
                    else -> p.surfaceWell
                },
                shape,
            )
            .border(0.5.dp, p.border, shape)
            .pointerInput(item.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        when {
                            dragX > 90f -> onSteer()
                            dragX < -90f -> onRemove()
                        }
                        dragX = 0f
                        triggered = false
                    },
                    onDragCancel = {
                        dragX = 0f
                        triggered = false
                    },
                    onHorizontalDrag = { _, delta ->
                        dragX += delta
                        if (!triggered && kotlin.math.abs(dragX) > 90f) {
                            triggered = true
                            haptics.swipeDetent(true)
                        }
                    },
                )
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Lucide.CornerDownRight, null, tint = p.accent, modifier = Modifier.size(13.dp))
        Text(
            text = item.previewText.ifBlank { tr("排队消息", "Queued message") },
            style = MaterialTheme.typography.bodyMedium,
            color = p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (canMoveUp) {
            Icon(
                imageVector = Lucide.ChevronUp,
                contentDescription = tr("上移", "Move up"),
                tint = p.inkSecondary,
                modifier = Modifier.size(15.dp).clickable(onClick = onMoveUp),
            )
        }
        Icon(
            imageVector = Lucide.Pencil,
            contentDescription = tr("编辑", "Edit"),
            tint = p.inkSecondary,
            modifier = Modifier.size(13.dp).clickable(onClick = onEdit),
        )
        Text(
            text = tr("插队", "Steer"),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp),
            color = p.accent,
            modifier = Modifier
                .clip(codexSquircle(CodexRadii.Button))
                .background(p.accentSoft)
                .clickable {
                    haptics.swipeDetent(true)
                    onSteer()
                }
                .padding(horizontal = 7.dp, vertical = 3.dp),
        )
        Icon(
            imageVector = Lucide.X,
            contentDescription = null,
            tint = p.inkMuted,
            modifier = Modifier
                .size(15.dp)
                .clickable(onClick = onRemove),
        )
    }
}

@Composable
private fun VoiceWaveformBars(level: Float, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        val weights = listOf(0.45f, 0.8f, 1.0f, 0.7f, 0.5f)
        weights.forEach { w ->
            val h = (6f + 16f * (level * w).coerceIn(0.08f, 1f)).dp
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

@Composable
private fun DockPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Pill)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (highlighted) p.accentSoft else p.surfaceRaised, shape)
            .border(0.5.dp, if (highlighted) p.accent.copy(alpha = 0.5f) else p.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (highlighted) p.accent else p.inkSecondary, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
            color = if (highlighted) p.accent else p.ink,
            maxLines = 1,
        )
    }
}

@Composable
private fun AttachmentChip(label: String, onRemove: () -> Unit) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Button)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(p.accentSoft, shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.accent, maxLines = 1)
        Spacer(Modifier.width(4.dp))
        Icon(Lucide.X, null, tint = p.accent, modifier = Modifier.size(12.dp).clickable(onClick = onRemove))
    }
}

private fun effortShortLabel(e: ReasoningEffort): String = when (e) {
    ReasoningEffort.None -> "Instant"
    ReasoningEffort.Minimal -> "Light"
    ReasoningEffort.Low -> "Low"
    ReasoningEffort.Medium -> "Med"
    ReasoningEffort.High -> "High"
    ReasoningEffort.XHigh -> "XHigh"
    ReasoningEffort.Max -> "Max"
    ReasoningEffort.Ultra -> "Ultra"
    ReasoningEffort.Persistent -> "∞"
}

private fun formatGoalSeconds(seconds: Long): String {
    val h = seconds / 3600L
    val m = (seconds % 3600L) / 60L
    val s = seconds % 60L
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}

private fun formatCompactGoalTokens(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format("%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format("%.1fk", tokens / 1_000.0)
    else -> tokens.toString()
}

@Composable
private fun GoalActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(8.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.75.dp, p.borderLight, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = tint,
        )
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

private fun writePastedTextToCodexAttachment(context: Context, content: String): String? {
    return runCatching {
        val app = context.applicationContext
        val paths = RuntimePaths(
            filesDir = app.filesDir,
            nativeLibDir = File(app.applicationInfo.nativeLibraryDir),
            systemOverride = RuntimePreferences.get(app).selectedSystem,
        )
        val layout = paths.layout()
        val attachDir = File(layout.hostCodexHome, "attachments").apply { mkdirs() }
        val target = File(attachDir, "pasted-${System.currentTimeMillis()}.txt")
        target.writeText(content, Charsets.UTF_8)
        layout.hostToGuest(target)
    }.getOrNull()
}

@Composable
private fun ImageAttachmentThumbnail(
    path: String,
    onRemove: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(path) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(path)
                if (!f.isFile || !f.canRead()) return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, bounds)
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                val sample = (maxDim / 192).coerceAtLeast(1)
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }

    val shape = codexSquircle(10.dp)
    Box(
        modifier = Modifier
            .size(50.dp)
            .clip(shape)
            .background(p.surfaceWell)
            .border(0.75.dp, p.borderStrong, shape),
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = File(path).name,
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

@Composable
private fun ContextUsageRingPill(
    percent: Int,
    label: String,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val clamped = percent.coerceIn(0, 100)
    val ringColor = when {
        clamped >= 90 -> p.danger
        clamped >= 75 -> p.warning
        else -> p.accent
    }
    val shape = codexSquircle(CodexRadii.Pill)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (clamped >= 75) ringColor.copy(alpha = 0.14f) else p.surfaceWell)
            .border(0.75.dp, if (clamped >= 75) ringColor.copy(alpha = 0.40f) else p.borderLight, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        val trackColor = p.borderStrong
        Canvas(modifier = Modifier.size(13.dp)) {
            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke,
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * (clamped / 100f),
                useCenter = false,
                style = stroke,
            )
        }
        Text(
            text = label,
            style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
            color = if (clamped >= 75) ringColor else p.inkSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun AttachBentoTile(
    icon: ImageVector,
    title: String,
    badge: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(13.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(p.surface)
            .border(0.5.dp, p.borderLight, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(codexSquircle(9.dp))
                .background(p.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = p.accent, modifier = Modifier.size(15.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = badge,
                style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
                color = p.inkMuted,
            )
        }
    }
}
