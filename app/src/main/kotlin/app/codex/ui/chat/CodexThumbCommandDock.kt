package app.codex.ui.chat

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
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
import app.codex.protocol.ServiceTier
import app.codex.protocol.ThreadGoalStatus
import app.codex.ui.effects.CodexHaptics
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.CodexWavyProgressBar
import app.codex.ui.effects.codexGlassSurface
import app.codex.ui.effects.codexSquircle
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.AtSign
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.CornerDownRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.ImagePlus
import com.composables.icons.lucide.Infinity
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.MicOff
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Slash
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Zap
import dev.chrisbanes.haze.HazeState
import java.io.File
import kotlin.math.roundToInt

private val STEPPED_EFFORTS = listOf(
    ReasoningEffort.None,
    ReasoningEffort.Minimal,
    ReasoningEffort.Low,
    ReasoningEffort.Medium,
    ReasoningEffort.High,
    ReasoningEffort.XHigh,
    ReasoningEffort.Max,
    ReasoningEffort.Ultra,
)

/**
 * 3-Layer Floating Liquid Glass Thumb Command Dock anchored at bottom of Deck 1:
 *  - Layer 3 (Top): Live Goal / Plan progress strip & Swipe-to-Steer Queue bar
 *  - Layer 2 (Middle): Precision capability pills (Model+Effort/∞ Console, Sandbox/Guardian, Plan, /, @, $)
 *  - Layer 1 (Bottom): Concentric 18dp Compose 1.13 TextFieldState input, Ghost Prediction accept,
 *    Live Dictation waveform, Embedded Photo Picker, and monochrome CTA Send/Stop button.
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
    controller: CodexChatController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    var showModelConsole by remember { mutableStateOf(false) }
    var showSlashSheet by remember { mutableStateOf(false) }
    var showMentionSheet by remember { mutableStateOf(false) }
    var showSkillSheet by remember { mutableStateOf(false) }
    var showPlanChecklist by remember { mutableStateOf(false) }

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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // --- Layer 3A: Live Goal / Plan Progress Strip (expands UPWARDS cleanly) ---
        val plan = session.plan
        val goal = session.goal
        if (plan != null || goal != null || session.isPersistentResting) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .codexGlassSurface(
                        hazeState = hazeState,
                        capabilities = capabilities,
                        radius = CodexRadii.Card,
                        tintColor = p.surfaceDock.copy(alpha = 0.88f),
                        opaqueFallbackColor = p.surface,
                        isDark = p.isDark,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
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
                        .clickable(enabled = plan != null) { showPlanChecklist = !showPlanChecklist },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (session.isPersistentResting) Lucide.Infinity else Lucide.ListChecks,
                        contentDescription = null,
                        tint = if (session.isPersistentResting) p.info else p.accent,
                        modifier = Modifier.size(14.dp),
                    )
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
                        Text(
                            text = formatGoalSeconds(goal.timeUsedSeconds),
                            style = CodexTabularMonoStyle,
                            color = p.inkSecondary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = if (goal.status == ThreadGoalStatus.Paused) Lucide.Play else Lucide.Pause,
                            contentDescription = null,
                            tint = p.accent,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { controller.toggleGoalPause() },
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Lucide.X,
                            contentDescription = null,
                            tint = p.inkMuted,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { controller.clearGoal() },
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
                if (session.turnInFlight) {
                    Spacer(Modifier.height(6.dp))
                    val ratio = plan?.takeIf { it.plan.isNotEmpty() }?.let {
                        it.plan.count { s -> s.status == "completed" }.toFloat() / it.plan.size.toFloat()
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

        session.queuedTurns.forEach { queued ->
            QueuedSwipeChip(
                item = queued,
                haptics = haptics,
                onSteer = { controller.steerQueuedItem(queued) },
                onRemove = { controller.removeQueuedItem(queued.id) },
            )
        }

        // --- Main Glass Thumb Dock (Layer 2 + Layer 1) ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .codexGlassSurface(
                    hazeState = hazeState,
                    capabilities = capabilities,
                    radius = CodexRadii.Dock,
                    tintColor = p.surfaceDock.copy(alpha = 0.88f),
                    opaqueFallbackColor = p.surfaceDock,
                    isDark = p.isDark,
                )
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Layer 2: Precision Capability Pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val modelLabel = session.activeModel?.substringAfterLast('/') ?: tr("模型", "Model")
                val effortTag = if (ui.persistentMode) "∞" else effortShortLabel(ui.effort)
                DockPill(
                    icon = if (ui.persistentMode) Lucide.Infinity else Lucide.Cpu,
                    label = "$modelLabel · $effortTag",
                    highlighted = ui.persistentMode,
                    onClick = { showModelConsole = true },
                )

                val (approvalIcon, approvalLabel, approvalAccent) = when {
                    ui.approvalPolicy == AskForApproval.Never ->
                        Triple(Lucide.Zap, tr("全自动", "Full Auto"), true)
                    ui.approvalsReviewer == ApprovalsReviewer.AutoReview ->
                        Triple(Lucide.ShieldCheck, tr("Guardian 审查", "Guardian"), true)
                    else ->
                        Triple(Lucide.Shield, tr("按需审批", "Ask"), false)
                }
                DockPill(
                    icon = approvalIcon,
                    label = approvalLabel,
                    highlighted = approvalAccent,
                    onClick = {
                        haptics.sliderTick(2)
                        controller.cycleApprovalMode()
                    },
                )

                DockPill(
                    icon = Lucide.ListChecks,
                    label = tr("Plan", "Plan"),
                    highlighted = ui.planMode,
                    onClick = {
                        haptics.sliderTick(1)
                        controller.togglePlanMode()
                    },
                )

                DockIconPill(icon = Lucide.Slash, onClick = { showSlashSheet = true })
                DockIconPill(
                    icon = Lucide.AtSign,
                    onClick = {
                        controller.searchFilesForMention(ctx, "")
                        showMentionSheet = true
                    },
                )
                DockIconPill(
                    icon = Lucide.Sparkles,
                    onClick = {
                        controller.loadSkillsForComposer(ctx)
                        showSkillSheet = true
                    },
                )
            }

            // Attached context chips row
            if (ui.attachedImagePaths.isNotEmpty() || ui.mentionedFiles.isNotEmpty() || ui.selectedSkills.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ui.attachedImagePaths.forEach { path ->
                        AttachmentChip(
                            label = File(path).name,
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

            // Ghost Prediction Chip (only when input is empty and prediction is ready)
            val prediction = session.prediction
            if (prediction != null && textFieldState.text.isEmpty() && !session.turnInFlight) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .clip(codexSquircle(CodexRadii.Panel))
                        .background(p.surfaceWell)
                        .border(0.75.dp, p.borderLight, codexSquircle(CodexRadii.Panel))
                        .clickable {
                            haptics.swipeDetent(true)
                            textFieldState.setTextAndPlaceCursorAtEnd(prediction.text)
                            controller.dismissPrediction()
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = prediction.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tr("采纳", "Accept"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.accent,
                    )
                }
            }

            // Live Dictation RMS Waveform Strip
            AnimatedVisibility(visible = voiceState.dictating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .clip(codexSquircle(CodexRadii.Panel))
                        .background(p.accentSoft)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VoiceWaveformBars(level = voiceState.rmsLevel, color = p.accent)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = voiceState.partialTranscript.ifBlank { tr("正在听写…", "Listening…") },
                        style = MaterialTheme.typography.bodyMedium,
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
                            .size(18.dp)
                            .clickable { CodexVoiceHelper.shared.stopDictation() },
                    )
                }
            }

            // Layer 1: Concentric 18dp TextFieldState Composer Row
            val innerShape = codexSquircle(CodexRadii.DockInner)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(innerShape)
                    .background(p.bg.copy(alpha = 0.84f), innerShape)
                    .border(0.75.dp, p.borderLight, innerShape)
                    .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                IconButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(Lucide.ImagePlus, contentDescription = null, tint = p.inkSecondary, modifier = Modifier.size(18.dp))
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 34.dp, max = 140.dp)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (textFieldState.text.isEmpty()) {
                        Text(
                            text = if (session.turnInFlight) {
                                tr("输入追问以排队（右滑立即插队）…", "Queue follow-up (swipe chip to steer)…")
                            } else {
                                tr("向 Codex 提问或下达工程任务…", "Ask Codex to code, debug, or review…")
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        state = textFieldState,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.ink),
                        cursorBrush = SolidColor(p.accent),
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                IconButton(
                    onClick = {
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
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (voiceState.dictating) Lucide.MicOff else Lucide.Mic,
                        contentDescription = null,
                        tint = if (voiceState.dictating) p.danger else p.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Spacer(Modifier.width(4.dp))

                val hasInput = textFieldState.text.isNotBlank() || ui.attachedImagePaths.isNotEmpty()
                val showStop = session.turnInFlight && !hasInput
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                showStop -> p.danger
                                hasInput -> p.ctaBg
                                else -> p.surfaceRaised
                            },
                        )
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
                        modifier = Modifier.size(if (showStop) 14.dp else 18.dp),
                    )
                }
            }
        }
    }

    // --- Precision Model & Stepped Reasoning Console Sheet ---
    if (showModelConsole) {
        ModelPrecisionConsoleSheet(
            session = session,
            ui = ui,
            haptics = haptics,
            onSetEffort = { controller.setEffort(it) },
            onTogglePersistent = {
                haptics.persistentLock()
                controller.togglePersistentMode()
            },
            onSetTier = { controller.setServiceTier(it) },
            onOpenModelsScreen = {
                showModelConsole = false
                onOpenModelsScreen()
            },
            onDismiss = { showModelConsole = false },
        )
    }

    // --- Slash Command Picker Sheet ---
    if (showSlashSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSlashSheet = false },
            containerColor = p.surfaceElevated,
        ) {
            val commands = listOf(
                "/plan" to tr("切换规划模式（先产出可执行计划）", "Toggle Plan Mode"),
                "/goal " to tr("设定长时自主运行目标", "Set a long-running Goal"),
                "/persistent" to tr("切换 Persistent (∞) 零 Token 休眠模式", "Toggle Persistent (∞) mode"),
                "/review" to tr("对当前未提交更改发起代码审查", "Review uncommitted workspace changes"),
                "/compact" to tr("压缩当前会话上下文", "Compact conversation context"),
                "/new" to tr("开启全新线程", "Start a new thread"),
            )
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(tr("Codex 斜杠命令", "Codex Slash Commands"), style = MaterialTheme.typography.titleMedium, color = p.ink)
                Spacer(Modifier.height(4.dp))
                commands.forEach { (cmd, desc) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Panel))
                            .background(p.surface)
                            .clickable {
                                showSlashSheet = false
                                if (cmd.endsWith(" ")) {
                                    textFieldState.setTextAndPlaceCursorAtEnd(cmd)
                                } else {
                                    controller.sendOrQueuePrompt(ctx, cmd)
                                    textFieldState.clearText()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(cmd.trim(), style = CodexTabularMonoStyle, color = p.accent)
                        Spacer(Modifier.width(12.dp))
                        Text(desc, style = MaterialTheme.typography.bodyMedium, color = p.inkSecondary)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // --- @File Fuzzy Search Picker Sheet ---
    if (showMentionSheet) {
        var query by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showMentionSheet = false },
            containerColor = p.surfaceElevated,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(tr("引用工作区文件 (@)", "Mention Workspace File (@)"), style = MaterialTheme.typography.titleMedium, color = p.ink)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        controller.searchFilesForMention(ctx, it)
                    },
                    placeholder = { Text(tr("输入文件名模糊检索…", "Fuzzy search files…"), color = p.inkMuted) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                ui.fileSuggestions.forEach { res ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(CodexRadii.Button))
                            .clickable {
                                controller.addMentionedFile(res.fileName.ifBlank { res.path.substringAfterLast('/') }, res.path)
                                showMentionSheet = false
                            }
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(res.path, style = CodexTabularMonoStyle, color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // --- $Skills Picker Sheet ---
    if (showSkillSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSkillSheet = false },
            containerColor = p.surfaceElevated,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(tr("挂载 Codex 技能 ($)", "Attach Codex Skills ($)"), style = MaterialTheme.typography.titleMedium, color = p.ink)
                Spacer(Modifier.height(8.dp))
                if (ui.availableSkills.isEmpty()) {
                    Text(tr("当前工作区未发现已启用技能", "No enabled skills found in workspace"), color = p.inkMuted)
                } else {
                    ui.availableSkills.forEach { sk ->
                        val selected = ui.selectedSkills.any { it.path == sk.path }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(CodexRadii.Button))
                                .background(if (selected) p.accentSoft else Color.Transparent)
                                .clickable { controller.toggleSkillAttachment(sk) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("$${sk.name}", style = CodexTabularMonoStyle, color = p.ink)
                                if (sk.description.isNotBlank()) {
                                    Text(sk.description, style = MaterialTheme.typography.bodyMedium, color = p.inkSecondary, maxLines = 2)
                                }
                            }
                            if (selected) Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun QueuedSwipeChip(
    item: QueuedSubmission,
    haptics: CodexHaptics,
    onSteer: () -> Unit,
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
            .border(0.75.dp, p.border, shape)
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
    ) {
        Icon(Lucide.CornerDownRight, null, tint = p.accent, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(7.dp))
        Text(
            text = item.previewText.ifBlank { tr("排队消息", "Queued message") },
            style = MaterialTheme.typography.bodyMedium,
            color = p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = tr("插队", "Steer"),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = p.accent,
            modifier = Modifier
                .clip(codexSquircle(CodexRadii.Button))
                .background(p.accentSoft)
                .clickable {
                    haptics.swipeDetent(true)
                    onSteer()
                }
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
        Spacer(Modifier.width(4.dp))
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPrecisionConsoleSheet(
    session: CodexSessionState,
    ui: CodexChatController.ChatUiState,
    haptics: CodexHaptics,
    onSetEffort: (ReasoningEffort) -> Unit,
    onTogglePersistent: () -> Unit,
    onSetTier: (ServiceTier?) -> Unit,
    onOpenModelsScreen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val initialIdx = STEPPED_EFFORTS.indexOf(ui.effort).coerceAtLeast(0)
    var sliderIdx by remember(ui.effort) { mutableFloatStateOf(initialIdx.toFloat()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = p.surfaceElevated,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Active model header + circular token gauge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.activeModel ?: tr("默认 Codex 模型", "Default Codex Model"),
                        style = MaterialTheme.typography.titleMedium,
                        color = p.ink,
                    )
                    Text(
                        text = session.activeModelProvider ?: "openai",
                        style = CodexTabularMonoStyle,
                        color = p.inkMuted,
                    )
                }
                session.tokenUsage?.contextUsedPercent?.let { pct ->
                    TokenRingGauge(
                        percent = pct,
                        label = "${(pct * 100).roundToInt()}%",
                    )
                    Spacer(Modifier.width(10.dp))
                }
                TextButton(onClick = onOpenModelsScreen) {
                    Text(tr("全部模型", "All Models"), color = p.accent)
                }
            }

            HorizontalDivider(color = p.borderLight)

            // Stepped Reasoning Depth Slider (Instant -> Ultra) with increasing haptics
            Column {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(tr("推理深度", "Reasoning Depth"), style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                    Text(
                        text = if (ui.persistentMode) tr("Persistent (已锁定 ∞)", "Persistent (Locked ∞)")
                        else effortFullLabel(STEPPED_EFFORTS[sliderIdx.roundToInt().coerceIn(0, STEPPED_EFFORTS.lastIndex)]),
                        style = CodexTabularMonoStyle,
                        color = p.accent,
                    )
                }
                Slider(
                    value = sliderIdx,
                    onValueChange = { raw ->
                        val snapped = raw.roundToInt().coerceIn(0, STEPPED_EFFORTS.lastIndex)
                        if (snapped != sliderIdx.roundToInt()) {
                            haptics.sliderTick(snapped)
                            onSetEffort(STEPPED_EFFORTS[snapped])
                        }
                        sliderIdx = snapped.toFloat()
                    },
                    enabled = !ui.persistentMode,
                    valueRange = 0f..(STEPPED_EFFORTS.lastIndex.toFloat()),
                    steps = STEPPED_EFFORTS.size - 2,
                    colors = SliderDefaults.colors(
                        thumbColor = p.ctaBg,
                        activeTrackColor = p.accent,
                        inactiveTrackColor = p.borderStrong,
                    ),
                )
            }

            // Infinity Persistent Mode Lock
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(codexSquircle(CodexRadii.Panel))
                    .background(p.surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Infinity, null, tint = p.info, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("Persistent 模式 (∞)", "Persistent Mode (∞)"), style = MaterialTheme.typography.labelMedium, color = p.ink)
                    Text(
                        text = tr("长任务自动零 Token 休眠并按事件唤醒", "Rests at 0 tokens between events & auto-wakes"),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = p.inkMuted,
                    )
                }
                Switch(checked = ui.persistentMode, onCheckedChange = { onTogglePersistent() })
            }

            // Service Tier selector (Standard / Fast / Flex)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val tiers = listOf(
                    null to tr("标准", "Standard"),
                    ServiceTier.Fast to tr("极速 Fast", "Fast"),
                    ServiceTier.Flex to tr("弹性 Flex", "Flex"),
                )
                tiers.forEach { (tier, label) ->
                    val selected = ui.serviceTier == tier
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(if (selected) p.accentSoft else p.surface)
                            .border(0.75.dp, if (selected) p.accent else p.border, codexSquircle(CodexRadii.Button))
                            .clickable {
                                haptics.sliderTick(1)
                                onSetTier(tier)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) p.accent else p.ink)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun TokenRingGauge(percent: Float, label: String) {
    val p = LocalCodexPalette.current
    val ringColor = when {
        percent > 0.85f -> p.danger
        percent > 0.65f -> p.warning
        else -> p.accent
    }
    Box(modifier = Modifier.size(34.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(34.dp)) {
            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            drawArc(color = p.borderStrong, startAngle = 0f, sweepAngle = 360f, useCenter = false, style = stroke)
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = 360f * percent.coerceIn(0f, 1f),
                useCenter = false,
                style = stroke,
            )
        }
        Text(label, style = CodexTabularMonoStyle.copy(fontSize = 9.sp), color = p.ink)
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
            .border(0.75.dp, if (highlighted) p.accent.copy(alpha = 0.5f) else p.border, shape)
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
private fun DockIconPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Pill)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(p.surfaceRaised, shape)
            .border(0.75.dp, p.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = p.inkSecondary, modifier = Modifier.size(13.dp))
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

private fun effortFullLabel(e: ReasoningEffort): String = when (e) {
    ReasoningEffort.None -> "Instant"
    ReasoningEffort.Minimal -> "Light"
    ReasoningEffort.Low -> "Low"
    ReasoningEffort.Medium -> "Medium"
    ReasoningEffort.High -> "High"
    ReasoningEffort.XHigh -> "Extra High"
    ReasoningEffort.Max -> "Max"
    ReasoningEffort.Ultra -> "Ultra"
    ReasoningEffort.Persistent -> "Persistent (∞)"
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
