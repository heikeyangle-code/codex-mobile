package app.codex.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.LocalCodexLinkHandler
import app.codex.core.render.LocalRowToggleAnchor
import app.codex.core.render.LocalViewportTopCompensator
import app.codex.core.render.rememberCodexTailFollow
import app.codex.core.render.rememberedRowHeight
import app.codex.core.render.trackViewportTop
import app.codex.protocol.CodexSessionState
import app.codex.protocol.PermissionGrantScope
import app.codex.protocol.ServerRequestKind
import app.codex.protocol.ThreadItemType
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.cards.ChangedFilesSummaryCard
import app.codex.ui.cards.ChatFeedEntry
import app.codex.ui.cards.CodexApprovalCalloutCard
import app.codex.ui.cards.CodexTranscriptCard
import app.codex.ui.cards.TurnActivityAccordionCard
import app.codex.ui.cards.buildCodexChatFeed
import app.codex.ui.effects.CodexLogoMark
import app.codex.ui.effects.CodexMorphStatusOrb
import app.codex.ui.effects.CodexOrbStatus
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.CodexWavyProgressBar
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.codexTextShimmer
import app.codex.ui.effects.rememberCodexHaptics
import app.codex.ui.models.CodexModelsController
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.ModelsCard
import app.codex.ui.models.ModelsCardPadding
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexExpressiveRow
import app.codex.ui.theme.CodexExpressiveSheet
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.CodexTouchIconButton
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Menu
import com.composables.icons.lucide.MessageSquarePlus
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val INLINE_LINK_FILE_REGEX = Regex("""^(.+?):(\d{1,6})$""")

/**
 * Deck 1: Codex Desktop–aligned Central Thread Canvas.
 *
 * - Minimalist 48dp Liquid Glass Top Capsule (workspace/thread title, live working state,
 *   `+N -M` Diff badge, Side Chat, Command Palette, Workbench) — zero Dual-OS/Channel clutter.
 * - True pixel-accurate [rememberCodexTailFollow] streaming scroll with immediate upward-drag release,
 *   Jump-to-Bottom (with unseen badge), Jump-to-Top, and paginated "Load earlier turns".
 * - All 19 Codex Desktop transcript items, live Working/Hook/Retry strip, and full Approval/Elicitation callout.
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
    onOpenFileAtLine: (String, Int?) -> Unit,
    onOpenBrowserUrl: (String) -> Unit = {},
    onOpenModelsScreen: () -> Unit,
    onOpenSettings: () -> Unit = {},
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
    val modelsUi by CodexModelsController.shared.state.collectAsState()

    val hazeState = rememberHazeState()
    val listState = rememberLazyListState()
    val textFieldState = rememberTextFieldState()

    val activeModal by CodexModalCoordinator.shared.active.collectAsState()
    val sideChatHolder = remember(session.activeThreadId) { SideChatSessionHolder() }
    SideChatNotificationObserver(holder = sideChatHolder)

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            copyPickedImageToCodexAttachments(ctx, uri)?.let { path ->
                controller.addAttachedImage(path)
                haptics.sliderTick(1)
            }
        }
    }

    LaunchedEffect(ui.sideChatRequestNonce) {
        if (ui.sideChatRequestNonce > 0) {
            val pending = controller.consumePendingSideChatPrompt()
            CodexModalCoordinator.shared.open(CodexChatModal.SideChat(pending))
        }
    }
    LaunchedEffect(ui.agentsSheetRequestNonce) {
        if (ui.agentsSheetRequestNonce > 0) {
            CodexModalCoordinator.shared.open(CodexChatModal.AgentsCenter(ui.agentsSheetInitialTab))
        }
    }
    LaunchedEffect(ui.goalEditorRequestNonce) {
        if (ui.goalEditorRequestNonce > 0) {
            CodexModalCoordinator.shared.open(
                CodexChatModal.GoalEditor(session.goal?.objective.orEmpty()),
            )
        }
    }
    LaunchedEffect(ui.showAttachmentsSheet) {
        if (ui.showAttachmentsSheet) {
            controller.dismissAttachmentsSheet()
            CodexModalCoordinator.shared.open(CodexChatModal.AttachPicker(initialTab = 2))
        }
    }
    // Auto-sync thread when server pushes `thread/compacted` or `thread/reverted`
    LaunchedEffect(session.threadReloadEpoch) {
        val tid = session.activeThreadId
        if (session.threadReloadEpoch > 0L && !tid.isNullOrBlank()) {
            controller.openThread(tid)
        }
    }
    // Auto-refresh persistent attachments on `thread/attachment/updated`
    LaunchedEffect(session.threadAttachmentsEpoch, session.activeThreadId) {
        if (session.threadAttachmentsEpoch > 0L && !session.activeThreadId.isNullOrBlank()) {
            controller.loadThreadAttachments()
        }
    }

    // Auto-discover sub-agent nicknames/roles whenever a new CollabAgentToolCall or SubAgentActivity appears
    val activeRootThreadId = session.activeParentThreadId?.takeIf { it.isNotBlank() } ?: session.activeThreadId
    val unresolvedSubAgentIds = remember(session.items, ui.subAgentMetaById) {
        val ids = linkedSetOf<String>()
        session.items.forEach { item ->
            if (item.type == ThreadItemType.CollabAgentToolCall || item.type == ThreadItemType.SubAgentActivity) {
                item.subAgentThreadId?.takeIf { it.isNotBlank() && it !in ui.subAgentMetaById }?.let { ids.add(it) }
                item.subAgentReceiverIds.forEach { id -> if (id.isNotBlank() && id !in ui.subAgentMetaById) ids.add(id) }
                item.agentStates.forEach { st -> if (st.agentId.isNotBlank() && st.agentId !in ui.subAgentMetaById) ids.add(st.agentId) }
            }
        }
        ids.toList()
    }
    LaunchedEffect(activeRootThreadId, unresolvedSubAgentIds) {
        if (!activeRootThreadId.isNullOrBlank() && unresolvedSubAgentIds.isNotEmpty() && !ui.loadingSubAgents) {
            controller.refreshSubAgentsForThread(activeRootThreadId)
        }
    }
    val activeRootSubAgents = remember(ui.subAgentsByRoot, activeRootThreadId) {
        if (activeRootThreadId.isNullOrBlank()) emptyList() else ui.subAgentsByRoot[activeRootThreadId].orEmpty()
    }

    // Accurate elapsed timer anchored to session.turnStartedAtMs (survives navigation & recomposition)
    var turnElapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(session.turnInFlight, session.activeTurnId, session.turnStartedAtMs) {
        if (!session.turnInFlight) {
            turnElapsedSeconds = 0L
            return@LaunchedEffect
        }
        val originMs = session.turnStartedAtMs ?: System.currentTimeMillis()
        while (true) {
            turnElapsedSeconds = ((System.currentTimeMillis() - originMs) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    // Monotonic content revision ticks on EVERY streaming delta / concurrent tool / hook mutation
    // so TailFollow catches updates to both tail items and parallel sub-agent/tool items.
    val contentRevision = session.streamRevision

    val feedEntries = remember(session.items, session.turnInFlight) {
        buildCodexChatFeed(session.items, session.turnInFlight)
    }
    val awaitingPlanItemId = remember(session.items, session.turnInFlight) {
        if (session.turnInFlight) null
        else {
            val lastPlanIdx = session.items.indexOfLast {
                it.type == ThreadItemType.Plan && it.completed && it.text.isNotBlank()
            }
            if (lastPlanIdx < 0) null
            else {
                val hasSubsequentTurn = session.items.drop(lastPlanIdx + 1).any {
                    it.type == ThreadItemType.UserMessage ||
                        it.type == ThreadItemType.CommandExecution ||
                        it.type == ThreadItemType.FileChange
                }
                if (hasSubsequentTurn) null else session.items[lastPlanIdx].id
            }
        }
    }
    val userTurnAnchors = remember(feedEntries) {
        feedEntries.mapIndexedNotNull { idx, entry ->
            val single = entry as? ChatFeedEntry.SingleItem
            if (single?.item?.type == ThreadItemType.UserMessage) {
                idx to single.item.text.trim().ifBlank { tr("(图片/附件消息)", "(Media prompt)") }
            } else null
        }
    }
    val hasLoadEarlier = !session.turnsBackwardsCursor.isNullOrBlank()
    val totalFeedRows = feedEntries.size +
        (if (hasLoadEarlier) 1 else 0) +
        (if (session.turnInFlight || session.activeHooks.isNotEmpty()) 1 else 0)

    val tailFollow = rememberCodexTailFollow(
        listState = listState,
        transcriptRows = totalFeedRows,
        contentRevision = contentRevision,
        threadKey = session.activeThreadId,
    )

    LaunchedEffect(session.pendingRequests.size) {
        if (session.pendingRequests.isNotEmpty()) {
            haptics.needsInputAlert()
        }
    }

    LaunchedEffect(hostStatus) {
        if (hostStatus is CodexAppServerHost.HostStatus.Connected) {
            controller.refreshThreads()
            CodexSidebarController.shared.refreshProjectsAndSections()
            CodexModelsController.shared.refresh(ctx)
        }
    }

    // Auto-refresh thread list whenever server emits thread/archived|deleted|created|section/changed
    LaunchedEffect(session.sidebarRefreshEpoch) {
        if (session.sidebarRefreshEpoch > 0L) {
            controller.refreshThreads()
            CodexSidebarController.shared.refreshProjectsAndSections()
        }
    }

    val orbStatus = when {
        session.pendingRequests.isNotEmpty() -> CodexOrbStatus.NeedsInput
        runtimeState.phase == CodexRuntimeController.BootPhase.Error ||
            hostStatus is CodexAppServerHost.HostStatus.Failed -> CodexOrbStatus.Error
        runtimeState.phase == CodexRuntimeController.BootPhase.Booting ||
            hostStatus is CodexAppServerHost.HostStatus.Starting -> CodexOrbStatus.Thinking
        session.turnInFlight || session.activeHooks.isNotEmpty() -> CodexOrbStatus.Thinking
        session.isPersistentResting -> CodexOrbStatus.Resting
        else -> CodexOrbStatus.Idle
    }

    val bannerError = ui.errorMessage ?: session.lastErrorMessage
    val bannerInfo = ui.statusMessage
        ?: session.moderationNotice
        ?: session.transientRetryMessage
        ?: session.authRecoveryMessage
        ?: session.safetyBuffering?.let { sb ->
            if (sb.showBufferingUi) {
                tr("安全校验缓冲中 (${sb.model})…", "Safety check buffering (${sb.model})…")
            } else null
        }
        ?: session.lastWarningMessage
    val hasBanner = !bannerError.isNullOrBlank() || !bannerInfo.isNullOrBlank()

    // Link router for Markdown links & WebSearch results
    val handleLink: (String) -> Unit = remember(onOpenBrowserUrl, onOpenFileAtLine) {
        { url ->
            val clean = url.trim()
            when {
                clean.startsWith("http://", ignoreCase = true) ||
                    clean.startsWith("https://", ignoreCase = true) -> onOpenBrowserUrl(clean)
                clean.startsWith("file://", ignoreCase = true) -> {
                    val stripped = clean.removePrefix("file://")
                    val m = INLINE_LINK_FILE_REGEX.matchEntire(stripped)
                    if (m != null) onOpenFileAtLine(m.groupValues[1], m.groupValues[2].toIntOrNull())
                    else onOpenFileAtLine(stripped, null)
                }
                clean.startsWith("/") -> {
                    val m = INLINE_LINK_FILE_REGEX.matchEntire(clean)
                    if (m != null) onOpenFileAtLine(m.groupValues[1], m.groupValues[2].toIntOrNull())
                    else onOpenFileAtLine(clean, null)
                }
                else -> onOpenBrowserUrl(clean)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(p.bg)
            .imePadding(),
    ) {
        // --- Solid Codex Desktop Header Bar (zero text bleed-through behind status bar!) ---
        var pullDownY by remember { mutableFloatStateOf(0f) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.bg)
                .statusBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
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
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (showDrawerButton) {
                    CodexTouchIconButton(
                        icon = Lucide.Menu,
                        contentDescription = tr("侧边栏", "Sidebar"),
                        onClick = onOpenDrawer,
                    )
                }

                // Clean Codex Desktop Thread / Workspace Trigger (never shows raw UUID IDs)
                val humanTitle = remember(session.activeThreadName, session.activeThreadId, session.items) {
                    resolveHumanThreadTitle(
                        rawName = session.activeThreadName,
                        threadId = session.activeThreadId,
                        items = session.items,
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(codexSquircle(12.dp))
                        .clickable {
                            CodexModalCoordinator.shared.open(CodexChatModal.SessionControl(initialTab = 2))
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CodexMorphStatusOrb(
                        status = orbStatus,
                        capabilities = capabilities,
                        size = 8.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = humanTitle,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.5.sp,
                            ),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val hostSubtitle = when {
                            session.turnInFlight ->
                                tr("运行中 · ${formatElapsed(turnElapsedSeconds)}", "Working · ${formatElapsed(turnElapsedSeconds)}")
                            runtimeState.phase == CodexRuntimeController.BootPhase.Booting -> {
                                val pct = (runtimeState.progressFraction * 100f).toInt().coerceIn(0, 99)
                                tr("正在准备 · $pct%", "Preparing · $pct%")
                            }
                            runtimeState.phase == CodexRuntimeController.BootPhase.Error ->
                                tr("引擎异常 · 点击查看", "Engine error · Tap")
                            hostStatus is CodexAppServerHost.HostStatus.Connected -> {
                                val st = hostStatus as CodexAppServerHost.HostStatus.Connected
                                if (st.isRemote) {
                                    tr("远程主机", "Remote")
                                } else {
                                    val folder = session.activeCwd?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                                    val model = session.activeModel?.takeIf { it.isNotBlank() }?.let(::formatShortModelName)
                                    listOfNotNull(folder, model).joinToString(" · ").ifBlank { tr("就绪", "Ready") }
                                }
                            }
                            hostStatus is CodexAppServerHost.HostStatus.Starting ->
                                (hostStatus as CodexAppServerHost.HostStatus.Starting).detail
                            hostStatus is CodexAppServerHost.HostStatus.Failed ->
                                tr("连接断开 · 点击重连", "Disconnected · Tap")
                            else -> tr("正在连接", "Connecting")
                        }
                        Text(
                            text = hostSubtitle,
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = if (orbStatus == CodexOrbStatus.Error) p.danger else p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Multi-turn timeline jumper (only when thread has >= 2 user turns)
                if (userTurnAnchors.size >= 2) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 40.dp, minHeight = 36.dp)
                            .clip(codexSquircle(10.dp))
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.borderLight, codexSquircle(10.dp))
                            .clickable { CodexModalCoordinator.shared.open(CodexChatModal.TurnTimeline) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = tr("${userTurnAnchors.size} 轮", "${userTurnAnchors.size}T"),
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            color = p.inkSecondary,
                        )
                    }
                }

                // New Thread button (>=44dp touch hitbox)
                CodexTouchIconButton(
                    icon = Lucide.MessageSquarePlus,
                    contentDescription = tr("新建对话", "New Chat"),
                    tint = p.inkSecondary,
                    onClick = {
                        haptics.sliderTick(1)
                        controller.startNewThread(ctx)
                    },
                )

                // Search / Quick Actions Palette (>=44dp touch hitbox)
                CodexTouchIconButton(
                    icon = Lucide.Search,
                    contentDescription = tr("搜索与快捷操作", "Search & Actions"),
                    tint = p.inkSecondary,
                    onClick = onOpenCommandPalette,
                )

                // Unified Diff (+N -M) OR Deck 2 Workbench toggle
                if (session.diffStats.hasChanges) {
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 38.dp)
                            .clip(codexSquircle(CodexRadii.Pill))
                            .background(p.surfaceWell)
                            .border(0.6.dp, p.borderStrong, codexSquircle(CodexRadii.Pill))
                            .clickable(onClick = onOpenDiffWorkbench)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("+${session.diffStats.added}", style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.diffAddedFg)
                        Spacer(Modifier.width(3.dp))
                        Text("-${session.diffStats.removed}", style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.diffRemovedFg)
                    }
                } else if (showWorkbenchButton) {
                    CodexTouchIconButton(
                        icon = Lucide.Layers,
                        contentDescription = tr("工作台", "Workbench"),
                        tint = p.accent,
                        onClick = onOpenDiffWorkbench,
                    )
                }
            }

            // Sub-Agent Parent Breadcrumb OR Live Subagents Strip (docked cleanly in header column)
            if (session.isActiveThreadSubAgent) {
                val subLabel = buildString {
                    val nick = session.activeAgentNickname?.trim().orEmpty()
                    val role = session.activeAgentRole?.trim().orEmpty()
                    when {
                        nick.isNotEmpty() && role.isNotEmpty() -> append("$nick [$role]")
                        nick.isNotEmpty() -> append(nick)
                        role.isNotEmpty() -> append("[$role]")
                        else -> append(session.activeThreadName ?: tr("子代理线程", "Subagent Thread"))
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(codexSquircle(10.dp))
                        .background(p.surfaceWell)
                        .border(0.5.dp, p.info.copy(alpha = 0.4f), codexSquircle(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!session.activeParentThreadId.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(codexSquircle(7.dp))
                                .background(p.accentSoft)
                                .clickable { controller.returnToParentThread() }
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Lucide.ArrowLeft, null, tint = p.accent, modifier = Modifier.size(12.dp))
                            Text(
                                text = tr("父线程", "Parent"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                            )
                        }
                    }
                    Icon(Lucide.Bot, null, tint = p.info, modifier = Modifier.size(14.dp))
                    Text(
                        text = subLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(7.dp))
                            .background(p.surface)
                            .border(0.5.dp, p.borderLight, codexSquircle(7.dp))
                            .clickable { controller.requestAgentsCenter(initialTab = 0) }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = tr("切换", "Switch"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkSecondary,
                        )
                        Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(11.dp))
                    }
                }
            } else if (activeRootSubAgents.isNotEmpty()) {
                val runningCount = activeRootSubAgents.count {
                    it.isActive || session.threadStatusByThread[it.id].equals("active", ignoreCase = true)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(codexSquircle(10.dp))
                        .background(p.surfaceWell)
                        .border(0.5.dp, if (runningCount > 0) p.info.copy(alpha = 0.45f) else p.borderLight, codexSquircle(10.dp))
                        .clickable { controller.requestAgentsCenter(initialTab = 0) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (runningCount > 0) {
                        CodexMorphStatusOrb(status = CodexOrbStatus.Thinking, capabilities = capabilities, size = 7.dp)
                    } else {
                        Icon(Lucide.Bot, null, tint = p.info, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = if (runningCount > 0) {
                            tr(
                                "${activeRootSubAgents.size} 个子代理 · $runningCount 运行中",
                                "${activeRootSubAgents.size} subagents · $runningCount running",
                            )
                        } else {
                            tr(
                                "${activeRootSubAgents.size} 个子代理",
                                "${activeRootSubAgents.size} subagents",
                            )
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = p.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = tr("查看", "Inspect"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = p.accent,
                    )
                    Icon(Lucide.ChevronRight, null, tint = p.accent, modifier = Modifier.size(12.dp))
                }
            }

            // Compact Error / Retry / Status Banner (tap to expand/copy, X to dismiss)
            if (hasBanner) {
                val isErr = !bannerError.isNullOrBlank()
                val rawBannerText = bannerError ?: bannerInfo.orEmpty()
                var bannerExpanded by remember(rawBannerText) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(codexSquircle(10.dp))
                        .background(if (isErr) p.dangerSoft else p.surfaceWell)
                        .border(0.5.dp, if (isErr) p.danger.copy(alpha = 0.45f) else p.borderLight, codexSquircle(10.dp))
                        .clickable { bannerExpanded = !bannerExpanded }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = rawBannerText,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            color = if (isErr) p.danger else p.inkSecondary,
                            maxLines = if (bannerExpanded) 12 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Lucide.X,
                            contentDescription = tr("关闭提示", "Dismiss"),
                            tint = p.inkMuted,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable {
                                    controller.clearAlerts()
                                    CodexAppServerHost.shared.updateSession {
                                        it.copy(
                                            lastErrorMessage = null,
                                            lastWarningMessage = null,
                                            transientRetryMessage = null,
                                            authRecoveryMessage = null,
                                            moderationNotice = null,
                                        )
                                    }
                                },
                        )
                    }
                    if (bannerExpanded && rawBannerText.length > 64) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(codexSquircle(7.dp))
                                    .background(p.surface)
                                    .clickable {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("codex-notice", rawBannerText))
                                    }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(Lucide.Copy, null, tint = p.inkSecondary, modifier = Modifier.size(11.dp))
                                Text(
                                    text = tr("复制详情", "Copy"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = p.inkSecondary,
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = p.borderLight, thickness = 0.5.dp)
        }

        // --- Middle Scrolling Feed Area (cleanly clipped between header and composer!) ---
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .hazeSource(hazeState),
        ) {
            if (session.items.isEmpty()) {
                CodexEmptyThreadStage(
                    session = session,
                    hostStatus = hostStatus,
                    runtimeState = runtimeState,
                    hasChannelBConfigured = modelsUi.channelBProviders.any { it.models.isNotEmpty() },
                    onQuickPrompt = { prompt ->
                        controller.sendOrQueuePrompt(ctx, prompt)
                    },
                    onOpenModels = onOpenModelsScreen,
                    onOpenRuntimeSettings = onOpenSettings,
                    onRetryBoot = { CodexRuntimeController.shared.boot(ctx) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                )
            } else {
                CompositionLocalProvider(
                    LocalRowToggleAnchor provides { tailFollow.holdOnLocalToggle() },
                    LocalCodexLinkHandler provides handleLink,
                    LocalViewportTopCompensator provides { bottomY, deltaPx ->
                        tailFollow.compensateAboveViewport(bottomY, deltaPx)
                    },
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = 12.dp,
                            bottom = 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .trackViewportTop(tailFollow),
                    ) {
                        if (hasLoadEarlier) {
                            item(key = "load_earlier_turns", contentType = "load_earlier_turns") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(codexSquircle(CodexRadii.Pill))
                                            .background(p.surfaceWell)
                                            .border(0.5.dp, p.border, codexSquircle(CodexRadii.Pill))
                                            .clickable(enabled = !ui.loadingEarlierTurns) {
                                                controller.loadEarlierTurns()
                                            }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (ui.loadingEarlierTurns) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(12.dp),
                                                strokeWidth = 1.5.dp,
                                                color = p.accent,
                                            )
                                        } else {
                                            Icon(Lucide.History, null, tint = p.inkSecondary, modifier = Modifier.size(13.dp))
                                        }
                                        Text(
                                            text = if (ui.loadingEarlierTurns) {
                                                tr("正在加载更早记录…", "Loading earlier turns…")
                                            } else {
                                                tr("加载更早对话记录", "Load earlier turns")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkSecondary,
                                        )
                                    }
                                }
                            }
                        }

                        items(
                            items = feedEntries,
                            key = { it.stableKey },
                            contentType = { it.contentType },
                        ) { entry ->
                            val hasMarkdownContent = entry is ChatFeedEntry.SingleItem && (
                                entry.item.type == ThreadItemType.AgentMessage ||
                                    entry.item.type == ThreadItemType.Plan ||
                                    entry.item.type == ThreadItemType.Reasoning
                                )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .rememberedRowHeight(
                                        rowKey = entry.stableKey,
                                        contentReady = true,
                                        hasMarkdown = hasMarkdownContent,
                                    ),
                            ) {
                            when (entry) {
                                is ChatFeedEntry.SingleItem -> {
                                    CodexTranscriptCard(
                                        item = entry.item,
                                        turnInFlight = session.turnInFlight,
                                        autoReview = session.autoReviews[entry.item.id],
                                        capabilities = capabilities,
                                        speakingItemId = voiceState.speakingItemId,
                                        threadId = session.activeThreadId,
                                        onOpenDiffWorkbench = onOpenDiffWorkbench,
                                        onOpenTerminalWorkbench = onOpenTerminalWorkbench,
                                        onReuseInComposer = { txt -> textFieldState.setTextAndPlaceCursorAtEnd(txt) },
                                        onEditAndRevert = { turnId, txt -> controller.revertAndEditTurn(turnId, txt) },
                                        onOpenFileAtLine = onOpenFileAtLine,
                                        onForkThread = { turnId ->
                                            session.activeThreadId?.let { controller.forkThread(it, lastTurnId = turnId) }
                                        },
                                        onToggleReadAloud = { id, txt ->
                                            CodexVoiceHelper.shared.toggleReadAloud(ctx, id, txt)
                                        },
                                        onApprovePlan = { planMd ->
                                            controller.approvePlanAndImplement(ctx, planMd)
                                        },
                                        awaitingPlanItemId = awaitingPlanItemId,
                                        onStayInPlanMode = {
                                            controller.setPlanMode(true)
                                            controller.setStatus(tr("已留在 Plan 模式", "Staying in Plan mode"))
                                        },
                                        onSendPlanFeedback = { feedback ->
                                            controller.setPlanMode(true)
                                            controller.sendOrQueuePrompt(ctx, feedback)
                                        },
                                        onApproveGuardianDenied = { review ->
                                            controller.approveGuardianDeniedAction(review)
                                        },
                                        subAgentMeta = ui.subAgentMetaById,
                                        onOpenSubAgentThread = { subTid ->
                                            controller.openThread(subTid)
                                        },
                                        onQuickReply = { reply ->
                                            controller.sendOrQueuePrompt(ctx, reply)
                                        },
                                    )
                                }
                                is ChatFeedEntry.ActivityGroup -> {
                                    TurnActivityAccordionCard(
                                        group = entry,
                                        turnInFlight = session.turnInFlight,
                                        autoReviews = session.autoReviews,
                                        capabilities = capabilities,
                                        speakingItemId = voiceState.speakingItemId,
                                        threadId = session.activeThreadId,
                                        onOpenDiffWorkbench = onOpenDiffWorkbench,
                                        onOpenTerminalWorkbench = onOpenTerminalWorkbench,
                                        onReuseInComposer = { txt -> textFieldState.setTextAndPlaceCursorAtEnd(txt) },
                                        onEditAndRevert = { turnId, txt -> controller.revertAndEditTurn(turnId, txt) },
                                        onOpenFileAtLine = onOpenFileAtLine,
                                        onForkThread = { turnId ->
                                            session.activeThreadId?.let { controller.forkThread(it, lastTurnId = turnId) }
                                        },
                                        onToggleReadAloud = { id, txt ->
                                            CodexVoiceHelper.shared.toggleReadAloud(ctx, id, txt)
                                        },
                                        onApprovePlan = { planMd ->
                                            controller.approvePlanAndImplement(ctx, planMd)
                                        },
                                        awaitingPlanItemId = awaitingPlanItemId,
                                        onStayInPlanMode = {
                                            controller.setPlanMode(true)
                                            controller.setStatus(tr("已留在 Plan 模式", "Staying in Plan mode"))
                                        },
                                        onSendPlanFeedback = { feedback ->
                                            controller.setPlanMode(true)
                                            controller.sendOrQueuePrompt(ctx, feedback)
                                        },
                                        onApproveGuardianDenied = { review ->
                                            controller.approveGuardianDeniedAction(review)
                                        },
                                        subAgentMeta = ui.subAgentMetaById,
                                        onOpenSubAgentThread = { subTid ->
                                            controller.openThread(subTid)
                                        },
                                        onQuickReply = { reply ->
                                            controller.sendOrQueuePrompt(ctx, reply)
                                        },
                                    )
                                }
                                is ChatFeedEntry.ChangedFilesSummary -> {
                                    ChangedFilesSummaryCard(
                                        summary = entry,
                                        onOpenDiffWorkbench = onOpenDiffWorkbench,
                                        onOpenFileAtLine = onOpenFileAtLine,
                                    )
                                }
                            }
                            }
                        }

                        if (session.turnInFlight || session.activeHooks.isNotEmpty()) {
                            item(key = "live_turn_footer", contentType = "live_turn_footer") {
                                val activeHook = session.activeHooks.values.firstOrNull()
                                val liveText = when {
                                    !session.transientRetryMessage.isNullOrBlank() -> session.transientRetryMessage!!
                                    activeHook != null -> tr(
                                        "正在执行 Hook · ${activeHook.eventName.ifBlank { activeHook.id }}",
                                        "Running hook · ${activeHook.eventName.ifBlank { activeHook.id }}",
                                    )
                                    else -> tr(
                                        "正在工作 · ${formatElapsed(turnElapsedSeconds)}",
                                        "Working · ${formatElapsed(turnElapsedSeconds)}",
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CodexMorphStatusOrb(
                                        status = CodexOrbStatus.Thinking,
                                        capabilities = capabilities,
                                        size = 8.dp,
                                    )
                                    Text(
                                        text = liveText,
                                        style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                                        color = p.inkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.codexTextShimmer(
                                            active = true,
                                            capabilities = capabilities,
                                            isDark = p.isDark,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Isolated Right-Edge Turn Tick Rail (uses derivedStateOf so scroll never recomposes outer canvas)
            if (userTurnAnchors.size >= 2) {
                TurnHistoryTickRail(
                    listState = listState,
                    userTurnAnchors = userTurnAnchors,
                    hasLoadEarlier = hasLoadEarlier,
                    onJumpToFeedIndex = { anchorPos, target ->
                        haptics.sliderTick(anchorPos)
                        tailFollow.holdOnLocalToggle()
                        scope.launch { listState.animateScrollToItem(target) }
                    },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 3.dp),
                )
            }

            // Floating scroll controls: Jump-to-Top (when deep in long history) + Jump-to-Bottom
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = session.items.isNotEmpty() && tailFollow.showJumpToTop && !tailFollow.following,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Box(
                        modifier = Modifier
                            .shadow(3.dp, CircleShape)
                            .clip(CircleShape)
                            .background(p.surfaceElevated.copy(alpha = 0.94f))
                            .border(0.5.dp, p.borderStrong, CircleShape)
                            .clickable { tailFollow.jumpToTop() }
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Lucide.ArrowUp,
                            contentDescription = tr("回到顶部", "Jump to top"),
                            tint = p.inkSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = session.items.isNotEmpty() && tailFollow.showJumpToBottom,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                Row(
                    modifier = Modifier
                        .shadow(4.dp, CircleShape)
                        .clip(CircleShape)
                        .background(p.surfaceElevated)
                        .border(0.5.dp, p.borderStrong, CircleShape)
                        .clickable { tailFollow.reArmAndJumpToBottom(totalFeedRows) }
                        .padding(horizontal = if (tailFollow.unseenRows > 0) 11.dp else 9.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Lucide.ArrowDown, tr("回到底部", "Bottom"), tint = p.ink, modifier = Modifier.size(15.dp))
                        if (tailFollow.unseenRows > 0) {
                            Text(
                                text = "+${tailFollow.unseenRows}",
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                            )
                        }
                    }
                }
            }
        }

        // --- Bottom Dock: Blocking Approval Callout + Clean Composer ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.bg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            session.pendingRequests.firstOrNull()?.let { pending ->
                if (pending.kind == ServerRequestKind.McpServerElicitation) {
                    DisposableEffect(pending.id) {
                        controller.syncElicitationCounter(increment = true)
                        onDispose { controller.syncElicitationCounter(increment = false) }
                    }
                }
                CodexApprovalCalloutCard(
                    request = pending,
                    items = session.items,
                    pendingCount = session.pendingRequests.size,
                    capabilities = capabilities,
                    haptics = haptics,
                    onCommandDecision = { controller.respondCommandApproval(pending.id, it) },
                    onFileChangeDecision = { controller.respondFileChangeApproval(pending.id, it) },
                    onDeclineAndSteer = { isFile, instr ->
                        controller.declineAndSteer(ctx, pending.id, isFile, instr)
                    },
                    onToolUserInput = { controller.respondToolUserInput(pending.id, it) },
                    onMcpElicitation = { act, payload -> controller.respondMcpElicitation(pending.id, act, payload) },
                    onPermissionsDecision = { perms, grantScope ->
                        if (grantScope != null) controller.respondPermissionsApproval(pending.id, perms, grantScope)
                        else controller.respondPermissionsApproval(pending.id, kotlinx.serialization.json.JsonObject(emptyMap()), PermissionGrantScope.Turn)
                    },
                    onDynamicToolResponse = { success, out ->
                        controller.respondDynamicToolCall(pending.id, success, out)
                    },
                    onUserVerification = { server, challenge ->
                        controller.triggerUserVerification(pending.id, server, challenge)
                    },
                    onRejectUnknown = {
                        controller.rejectUnknownServerRequest(pending.id)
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
                    controller.sendOrQueuePrompt(ctx, prompt) {
                        textFieldState.clearText()
                        tailFollow.reArmAndJumpToBottom(totalFeedRows + 1)
                    }
                },
                onInterrupt = { controller.interruptActiveTurn() },
                onOpenModelsScreen = onOpenModelsScreen,
                onOpenExecutionSheet = {
                    CodexModalCoordinator.shared.open(CodexChatModal.SessionControl(initialTab = 2))
                },
                onOpenRealtimeVoice = {
                    CodexModalCoordinator.shared.open(CodexChatModal.RealtimeVoice)
                },
                controller = controller,
            )
        }
    }

    // --- Single Mutually Exclusive Modal Coordinator (Zero overlapping sheets / Z-order traps) ---
    when (val modal = activeModal) {
        CodexChatModal.None -> Unit

        is CodexChatModal.SessionControl -> {
            CodexSessionControlSheet(
                initialTab = modal.initialTab,
                session = session,
                chatUi = ui,
                hostStatus = hostStatus,
                runtimeState = runtimeState,
                haptics = haptics,
                controller = controller,
                onOpenModelsScreen = {
                    CodexModalCoordinator.shared.dismiss()
                    onOpenModelsScreen()
                },
                onOpenSettings = {
                    CodexModalCoordinator.shared.dismiss()
                    onOpenSettings()
                },
                onDismiss = { CodexModalCoordinator.shared.dismiss() },
            )
        }

        is CodexChatModal.AttachPicker -> {
            CodexAttachPickerSheet(
                initialTab = modal.initialTab,
                session = session,
                chatUi = ui,
                controller = controller,
                onPickPhoto = {
                    CodexModalCoordinator.shared.dismiss()
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onDismiss = { CodexModalCoordinator.shared.dismiss() },
            )
        }

        is CodexChatModal.SideChat -> {
            CodexSideChatSheet(
                parentThreadId = session.activeThreadId,
                activeCwd = session.activeCwd,
                holder = sideChatHolder,
                capabilities = capabilities,
                initialPrompt = modal.initialPrompt,
                onInjectIntoMainComposer = { question ->
                    CodexModalCoordinator.shared.dismiss()
                    controller.injectIntoDraft(question)
                },
                onDismiss = { CodexModalCoordinator.shared.dismiss() },
            )
        }

        is CodexChatModal.AgentsCenter -> {
            CodexAgentsCenterSheet(
                session = session,
                ui = ui,
                initialTab = modal.initialTab,
                capabilities = capabilities,
                onSelectThread = { tid -> controller.openThread(tid) },
                onInterruptSubAgent = { subId -> controller.interruptSubAgentThread(subId) },
                onRefreshSubAgents = { rootId -> controller.refreshSubAgentsForThread(rootId) },
                onUnsubscribeSubAgent = { subId -> controller.unsubscribeThread(subId) },
                onDismiss = { CodexModalCoordinator.shared.dismiss() },
            )
        }

        CodexChatModal.RealtimeVoice -> {
            CodexRealtimeVoiceSheet(
                session = session,
                onDismiss = { CodexModalCoordinator.shared.dismiss() },
            )
        }

        is CodexChatModal.GoalEditor -> {
            ComposerGoalEditorDialog(
                initialObjective = modal.initialObjective.ifBlank { session.goal?.objective.orEmpty() },
                onSave = { objective ->
                    controller.setGoal(objective, ctx)
                    CodexModalCoordinator.shared.dismiss()
                },
                onDismiss = { CodexModalCoordinator.shared.dismiss() },
            )
        }

        CodexChatModal.TurnTimeline -> {
            var timelineEntries by remember(session.activeThreadId) {
                mutableStateOf<List<ThreadTimelineEntry>>(emptyList())
            }
            LaunchedEffect(session.activeThreadId) {
                controller.loadThreadTimeline { timelineEntries = it }
            }
            CodexExpressiveSheet(
                title = tr("对话时间线与轮次导航", "Turn Timeline"),
                subtitle = tr(
                    "共 ${userTurnAnchors.size} 轮对话 · 点按平滑跳转",
                    "${userTurnAnchors.size} turns · Tap to jump",
                ),
                onDismiss = { CodexModalCoordinator.shared.dismiss() },
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 460.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (userTurnAnchors.isNotEmpty()) {
                        item {
                            CodexSectionTitle(tr("消息锚点", "Turn Anchors"))
                        }
                        items(userTurnAnchors.size, key = { "anchor_${userTurnAnchors[it].first}" }) { idx ->
                            val (feedIndex, previewText) = userTurnAnchors[idx]
                            CodexExpressiveRow(
                                title = previewText,
                                subtitle = tr("第 ${idx + 1} 轮对话", "Turn #${idx + 1}"),
                                icon = Lucide.History,
                                trailing = {
                                    Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(15.dp))
                                },
                                onClick = {
                                    CodexModalCoordinator.shared.dismiss()
                                    scope.launch {
                                        val targetIdx = feedIndex + (if (hasLoadEarlier) 1 else 0)
                                        listState.animateScrollToItem(targetIdx.coerceAtLeast(0))
                                    }
                                },
                            )
                        }
                    }
                    if (timelineEntries.isNotEmpty()) {
                        item {
                            CodexSectionTitle(tr("服务端时间线 (thread/timeline/list)", "Server Timeline"))
                        }
                        items(timelineEntries, key = { "tl_${it.id}" }) { entry ->
                            CodexExpressiveRow(
                                title = entry.label,
                                subtitle = listOfNotNull(entry.turnId?.take(12), entry.status).joinToString(" · ").ifBlank { null },
                                onClick = {
                                    entry.turnId?.let { tid ->
                                        controller.loadThreadItemsPage(turnId = tid)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        CodexChatModal.CommandPalette -> {
            LaunchedEffect(Unit) {
                CodexModalCoordinator.shared.dismiss()
                onOpenCommandPalette()
            }
        }
    }
}

@Composable
private fun CodexEmptyThreadStage(
    session: CodexSessionState,
    hostStatus: CodexAppServerHost.HostStatus,
    runtimeState: CodexRuntimeController.RuntimeUiState,
    hasChannelBConfigured: Boolean,
    onQuickPrompt: (String) -> Unit,
    onOpenModels: () -> Unit,
    onOpenRuntimeSettings: () -> Unit,
    onRetryBoot: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    val isBooting = runtimeState.phase == CodexRuntimeController.BootPhase.Booting ||
        hostStatus is CodexAppServerHost.HostStatus.Starting
    val isFailed = runtimeState.phase == CodexRuntimeController.BootPhase.Error ||
        hostStatus is CodexAppServerHost.HostStatus.Failed
    val isConnected = hostStatus is CodexAppServerHost.HostStatus.Connected
    val needsAuthOnboarding = isConnected &&
        session.accountChecked &&
        session.account == null &&
        session.requiresOpenaiAuth &&
        !hasChannelBConfigured &&
        (session.activeModelProvider == null || session.activeModelProvider == "openai")

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            // --- State 1: Booting / Provisioning / Connecting ---
            isBooting -> {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(codexSquircle(CodexRadii.Card))
                        .background(p.surface)
                        .border(0.5.dp, p.border, codexSquircle(CodexRadii.Card)),
                    contentAlignment = Alignment.Center,
                ) {
                    CodexLogoMark(size = 30.dp, tint = p.ink)
                }
                Spacer(Modifier.height(16.dp))
                val title = when (hostStatus) {
                    is CodexAppServerHost.HostStatus.Starting -> hostStatus.detail
                    else -> runtimeState.stepLabel.ifBlank { tr("正在启动 Codex…", "Starting Codex…") }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                CodexWavyProgressBar(
                    progress = if (runtimeState.phase == CodexRuntimeController.BootPhase.Booting) runtimeState.progressFraction else null,
                    modifier = Modifier.fillMaxWidth(0.72f).height(4.dp),
                )
                if (runtimeState.stepDetail.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = runtimeState.stepDetail,
                        style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                        color = p.inkMuted,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // --- State 2: Honest Error Diagnostic Card with Recovery ---
            isFailed -> {
                var showLogs by remember { mutableStateOf(false) }
                val errMsg = (hostStatus as? CodexAppServerHost.HostStatus.Failed)?.message
                    ?: runtimeState.errorMessage
                    ?: tr("Codex 引擎启动失败", "Codex engine failed to start")
                val stderr = (hostStatus as? CodexAppServerHost.HostStatus.Failed)?.stderrTail.orEmpty()

                ModelsCard(horizontalPadding = 0.dp) {
                    Column(
                        modifier = Modifier.padding(ModelsCardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Lucide.ShieldAlert, null, tint = p.danger, modifier = Modifier.size(18.dp))
                            Text(
                                text = tr("Codex 引擎未能就绪", "Codex Engine Unavailable"),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = p.ink,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text(
                            text = errMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = p.danger,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (stderr.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (showLogs) tr("收起日志", "Hide Log") else tr("查看日志", "Show Log"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = p.accent,
                                    modifier = Modifier.clickable { showLogs = !showLogs },
                                )
                                FormActionChip(
                                    label = tr("复制", "Copy"),
                                    icon = Lucide.Copy,
                                    onClick = {
                                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("codex-stderr", "$errMsg\n\n$stderr"))
                                    },
                                )
                            }
                            if (showLogs) {
                                Text(
                                    text = stderr.takeLast(1400),
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                    color = p.inkSecondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(codexSquircle(CodexRadii.Button))
                                        .background(p.surfaceWell)
                                        .padding(10.dp),
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryAction(
                                text = tr("重试启动", "Retry"),
                                modifier = Modifier.weight(1f),
                                onClick = onRetryBoot,
                            )
                            SecondaryAction(
                                text = tr("运行环境设置", "Runtime Settings"),
                                modifier = Modifier.weight(1f),
                                onClick = onOpenRuntimeSettings,
                            )
                        }
                    }
                }
            }

            // --- State 3: Connected but Unauthenticated Onboarding Card (pure Codex Desktop style) ---
            needsAuthOnboarding -> {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(codexSquircle(CodexRadii.Card))
                        .background(p.surface)
                        .border(0.5.dp, p.border, codexSquircle(CodexRadii.Card)),
                    contentAlignment = Alignment.Center,
                ) {
                    CodexLogoMark(size = 28.dp, tint = p.ink)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = tr("欢迎使用 Codex", "Welcome to Codex"),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = tr(
                        "登录 ChatGPT 账号，或在设置中配置 API 密钥即可开始编程。",
                        "Sign in with ChatGPT or configure a model provider in Settings to start coding.",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = p.inkSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                PrimaryAction(
                    text = tr("登录或配置模型", "Sign In / Configure Model"),
                    modifier = Modifier.fillMaxWidth(0.84f),
                    onClick = onOpenModels,
                )
            }

            // --- State 4: Pure Minimalist Codex Desktop Ready Stage ---
            else -> {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(codexSquircle(CodexRadii.Card))
                        .background(p.surface)
                        .border(0.5.dp, p.border, codexSquircle(CodexRadii.Card)),
                    contentAlignment = Alignment.Center,
                ) {
                    CodexLogoMark(size = 26.dp, tint = p.ink)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = tr("今天要构建什么？", "What shall we build?"),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                )
                Spacer(Modifier.height(8.dp))

                // Subtle active model pill
                Row(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Pill))
                        .background(p.surfaceWell)
                        .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Pill))
                        .clickable(onClick = onOpenModels)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Lucide.Cpu, null, tint = p.inkSecondary, modifier = Modifier.size(12.5.dp))
                    Text(
                        text = session.activeModel?.takeIf { it.isNotBlank() }?.let(::formatShortModelName)
                            ?: tr("选择模型", "Select Model"),
                        style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                        color = p.ink,
                    )
                }

                Spacer(Modifier.height(24.dp))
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
                                .border(0.5.dp, p.borderLight, codexSquircle(CodexRadii.Panel))
                                .clickable { onQuickPrompt(prompt) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Lucide.Terminal, null, tint = p.inkSecondary, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.bodyMedium,
                                color = p.ink,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TurnHistoryTickRail(
    listState: androidx.compose.foundation.lazy.LazyListState,
    userTurnAnchors: List<Pair<Int, String>>,
    hasLoadEarlier: Boolean,
    onJumpToFeedIndex: (anchorPos: Int, targetFeedIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val activeAnchorIdx by remember(listState, userTurnAnchors, hasLoadEarlier) {
        derivedStateOf {
            val offset = if (hasLoadEarlier) 1 else 0
            val visibleFeedIdx = (listState.firstVisibleItemIndex - offset).coerceAtLeast(0)
            userTurnAnchors.indexOfLast { it.first <= visibleFeedIdx }.coerceAtLeast(0)
        }
    }
    val visibleTicks = remember(userTurnAnchors) {
        if (userTurnAnchors.size <= 16) userTurnAnchors.mapIndexed { i, pair -> i to pair }
        else {
            val step = (userTurnAnchors.size - 1).toFloat() / 15f
            (0..15).map { slot ->
                val idx = (slot * step).toInt().coerceIn(0, userTurnAnchors.lastIndex)
                idx to userTurnAnchors[idx]
            }.distinctBy { it.first }
        }
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        visibleTicks.forEach { (anchorPos, pair) ->
            val (feedIdx, _) = pair
            val isCurrent = anchorPos == activeAnchorIdx
            Box(
                modifier = Modifier
                    .width(18.dp)
                    .height(10.dp)
                    .clickable {
                        val target = feedIdx + if (hasLoadEarlier) 1 else 0
                        onJumpToFeedIndex(anchorPos, target)
                    },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    modifier = Modifier
                        .width(if (isCurrent) 12.dp else 6.dp)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(
                            if (isCurrent) p.ink.copy(alpha = 0.85f)
                            else p.inkMuted.copy(alpha = 0.42f),
                        ),
                )
            }
        }
    }
}

private fun formatElapsed(seconds: Long): String {
    val m = seconds / 60L
    val s = seconds % 60L
    return if (m > 0L) "${m}m ${s}s" else "${s}s"
}
