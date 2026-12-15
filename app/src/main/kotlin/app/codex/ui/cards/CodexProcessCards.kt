package app.codex.ui.cards

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.render.Ansi
import app.codex.core.render.CodexMarkdownText
import app.codex.core.render.DiffLineKind
import app.codex.core.render.DiffParser
import app.codex.core.render.LocalCodexLinkHandler
import app.codex.core.render.LocalRowToggleAnchor
import app.codex.protocol.AutoApprovalReviewInfo
import app.codex.protocol.CommandActionInfo
import app.codex.protocol.TranscriptItem
import app.codex.protocol.ThreadRecord
import app.codex.protocol.ThreadItemType
import app.codex.ui.effects.CodexMorphStatusOrb
import app.codex.ui.effects.CodexOrbStatus
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.effects.codexTextShimmer
import app.codex.ui.models.CodexInsetField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowUpRight
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Wrench
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement

/**
 * Codex Desktop–aligned Reasoning timeline row:
 * - While streaming: borderless shimmering headline (live bold summary title or "Thinking · Xs")
 *   with a clean indented left-rail thought stream.
 * - On completion: auto-collapses smoothly into a quiet single-line `Thought for Xs ›` row
 *   unless the user manually pinned it open.
 */
@Composable
internal fun ReasoningTimelineRow(
    item: TranscriptItem,
    capabilities: CodexVisualCapabilities,
    turnInFlight: Boolean = false,
) {
    val p = LocalCodexPalette.current
    val toggleAnchor = LocalRowToggleAnchor.current
    val streaming = !item.completed && turnInFlight
    // 1:1 Codex Desktop mobile-tuned rhythm: collapsed by default both while thinking and after completion,
    // persisting manual expand/collapse across LazyColumn recycling via rememberSaveable.
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    var userToggled by rememberSaveable(item.id) { mutableStateOf(false) }

    // Live ticking seconds while thinking.
    var liveElapsedMs by remember(item.id) { mutableLongStateOf(item.computedDurationMs ?: 0L) }
    LaunchedEffect(streaming, item.startedAtMs, item.computedDurationMs) {
        if (!streaming) {
            liveElapsedMs = item.computedDurationMs ?: liveElapsedMs
            return@LaunchedEffect
        }
        val origin = item.startedAtMs ?: System.currentTimeMillis()
        while (true) {
            liveElapsedMs = (System.currentTimeMillis() - origin).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    val summaryBody = remember(item.summary, item.reasoningSummaryParts) {
        if (item.reasoningSummaryParts.isNotEmpty()) {
            item.reasoningSummaryParts.filter { it.isNotBlank() }.joinToString("\n\n").trim()
        } else {
            item.summary.trim()
        }
    }
    val detailMarkdown = remember(summaryBody, item.text) {
        buildString {
            if (summaryBody.isNotBlank()) append(summaryBody)
            if (item.text.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(item.text.trim())
            }
        }
    }
    val liveHeadline = remember(summaryBody) { extractLatestBoldHeadline(summaryBody) }

    val displayDurationMs = item.computedDurationMs ?: liveElapsedMs.takeIf { it >= 1000L }
    val headerLabel = when {
        streaming && !liveHeadline.isNullOrBlank() -> liveHeadline
        streaming && liveElapsedMs >= 1000L ->
            tr("思考中 · ${formatDuration(liveElapsedMs)}", "Thinking · ${formatDuration(liveElapsedMs)}")
        streaming -> tr("思考中…", "Thinking…")
        displayDurationMs != null && displayDurationMs >= 1000L ->
            tr("思考了 ${formatDuration(displayDurationMs)}", "Thought for ${formatDuration(displayDurationMs)}")
        else -> tr("思考过程", "Thought")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(codexSquircle(CodexRadii.Button))
                .clickable(enabled = detailMarkdown.isNotEmpty()) {
                    toggleAnchor?.invoke()
                    userToggled = true
                    expanded = !expanded
                }
                .padding(horizontal = 2.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (streaming) {
                CodexMorphStatusOrb(
                    status = CodexOrbStatus.Thinking,
                    capabilities = capabilities,
                    size = 7.dp,
                )
            }
            Text(
                text = headerLabel,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (streaming) FontWeight.Medium else FontWeight.Normal,
                    fontSize = 12.5.sp,
                ),
                color = if (streaming) p.ink else p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .codexTextShimmer(active = streaming, capabilities = capabilities, isDark = p.isDark),
            )
            if (detailMarkdown.isNotEmpty()) {
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = p.inkMuted.copy(alpha = 0.8f),
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded && detailMarkdown.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            val railColor = p.borderStrong
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, top = 2.dp, bottom = 6.dp)
                    .drawBehind {
                        drawLine(
                            color = railColor,
                            start = Offset(1.dp.toPx(), 4.dp.toPx()),
                            end = Offset(1.dp.toPx(), size.height - 4.dp.toPx()),
                            strokeWidth = 1.5.dp.toPx(),
                        )
                    }
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = detailMarkdown,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            lineHeight = 18.5.sp,
                        ),
                        color = p.reasoning,
                    )
                }
            }
        }
    }
}

/**
 * Codex Desktop–aligned semantic Command / Exploration timeline item:
 * - Quiet read / search / listFiles actions collapse to ultra-clean borderless editorial rows.
 * - Shell commands, active executions, non-zero exits, and Guardian-reviewed commands display
 *   a refined inset well with ANSI output, stdin badges, and 1-tap Guardian Override when denied.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CommandExecutionRow(
    item: TranscriptItem,
    autoReview: AutoApprovalReviewInfo?,
    capabilities: CodexVisualCapabilities,
    turnInFlight: Boolean = false,
    onOpenTerminal: () -> Unit,
    onOpenFileAtLine: ((guestPath: String, lineNumber: Int?) -> Unit)? = null,
    onApproveGuardianDenied: ((AutoApprovalReviewInfo) -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val toggleAnchor = LocalRowToggleAnchor.current
    val running = !item.completed && turnInFlight
    val exitCode = item.exitCode
    val isSuccess = exitCode == null || exitCode == 0
    val isGuardianDenied = autoReview != null && (
        autoReview.status.equals("denied", ignoreCase = true) ||
            autoReview.status.equals("rejected", ignoreCase = true)
        )

    val semantic = remember(item.commandActions, item.command, running) {
        describeCommandSemantic(item.commandActions, item.command, running)
    }
    val isQuietExploration = semantic.isExploration && !running && isSuccess && autoReview == null

    // Collapsed by default while running and on success; only auto-surfaces error output on non-zero exit.
    var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
    var userToggled by rememberSaveable(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.completed, isSuccess) {
        if (item.completed && !isSuccess && !userToggled) {
            expanded = true
        }
    }

    val cleanOutput = remember(item.text) { Ansi.strip(item.text).trimEnd() }
    val duration = item.computedDurationMs
    val shape = codexSquircle(CodexRadii.Panel)

    val containerMod = if (isQuietExploration && !expanded) {
        Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(codexSquircle(CodexRadii.Button))
    } else {
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(shape)
            .background(p.surfaceWell, shape)
            .border(
                width = 0.5.dp,
                color = when {
                    isGuardianDenied -> p.danger.copy(alpha = 0.5f)
                    !isSuccess -> p.danger.copy(alpha = 0.4f)
                    running -> p.accent.copy(alpha = 0.38f)
                    else -> p.border
                },
                shape = shape,
            )
    }

    Column(modifier = containerMod) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    toggleAnchor?.invoke()
                    userToggled = true
                    expanded = !expanded
                }
                .padding(
                    horizontal = if (isQuietExploration && !expanded) 4.dp else 11.dp,
                    vertical = if (isQuietExploration && !expanded) 5.dp else 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (running) {
                CodexMorphStatusOrb(
                    status = CodexOrbStatus.Thinking,
                    capabilities = capabilities,
                    size = 8.dp,
                )
            } else {
                Icon(
                    imageVector = semantic.icon,
                    contentDescription = null,
                    tint = when {
                        !isSuccess || isGuardianDenied -> p.danger
                        semantic.isExploration -> p.inkMuted
                        else -> p.inkSecondary
                    },
                    modifier = Modifier.size(13.5.dp),
                )
            }

            Text(
                text = semantic.verb,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (semantic.isExploration && !running) FontWeight.Normal else FontWeight.Medium,
                    fontSize = 12.sp,
                ),
                color = if (running) p.ink else p.inkSecondary,
                maxLines = 1,
                modifier = Modifier.codexTextShimmer(active = running, capabilities = capabilities, isDark = p.isDark),
            )

            if (semantic.target.isNotBlank()) {
                Text(
                    text = semantic.target,
                    style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                    color = if (semantic.isExploration && !running) p.inkSecondary else p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .codexTextShimmer(active = running, capabilities = capabilities, isDark = p.isDark),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (autoReview != null) {
                GuardianPill(autoReview)
            }
            if (duration != null && duration >= 100L) {
                Text(
                    text = formatDurationCompact(duration),
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                )
            }
            if (exitCode != null && exitCode != 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(p.dangerSoft)
                        .padding(horizontal = 5.dp, vertical = 1.5.dp),
                ) {
                    Text(
                        text = "exit $exitCode",
                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                        color = p.danger,
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = p.inkMuted.copy(alpha = 0.75f),
                modifier = Modifier.size(13.dp),
            )
        }

        // Inline Guardian Override strip when Guardian blocked an action the user wants to allow
        if (isGuardianDenied && autoReview != null && onApproveGuardianDenied != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.dangerSoft.copy(alpha = 0.55f))
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.ShieldAlert, null, tint = p.danger, modifier = Modifier.size(13.dp))
                Text(
                    text = autoReview.rationale?.takeIf { it.isNotBlank() }
                        ?: tr("Guardian 自动审查拦截了此操作", "Blocked by Guardian auto-review"),
                    style = MaterialTheme.typography.labelSmall,
                    color = p.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(p.ctaBg)
                        .clickable { onApproveGuardianDenied(autoReview) }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = tr("强制放行", "Override"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = p.ctaInk,
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.codeBg)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!item.command.isNullOrBlank()) {
                    Text(
                        text = "$ ${item.command}",
                        style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                        color = p.ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!item.cwd.isNullOrBlank()) {
                    Text(
                        text = item.cwd!!,
                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.terminalInputs.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        item.terminalInputs.take(4).forEach { stdin ->
                            Text(
                                text = "stdin: ${stdin.trim().take(48)}",
                                style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                color = p.info,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(p.infoSoft)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (cleanOutput.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        SelectionContainer {
                            Text(
                                text = cleanOutput.takeLast(8000),
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                                color = p.inkSecondary,
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallGhostAction(
                        icon = Lucide.Copy,
                        label = tr("复制", "Copy"),
                        tint = p.inkMuted,
                        onClick = { copyText(ctx, cleanOutput.ifBlank { item.command.orEmpty() }) },
                    )
                    val openPath = semantic.openablePath
                    if (!openPath.isNullOrBlank() && onOpenFileAtLine != null) {
                        SmallGhostAction(
                            icon = Lucide.FileCode2,
                            label = tr("打开文件", "Open File"),
                            tint = p.accent,
                            onClick = { onOpenFileAtLine(resolveGuestRefPath(openPath), null) },
                        )
                    }
                    SmallGhostAction(
                        icon = Lucide.Terminal,
                        label = tr("终端", "Terminal"),
                        tint = p.inkSecondary,
                        onClick = onOpenTerminal,
                    )
                }
            }
        }
    }
}

/**
 * Codex Desktop–aligned File Change card with per-file A/M/D tags, net +N -M counts,
 * Guardian status/override, inline unified diff preview, and 1-tap Diff Workbench review.
 */
@Composable
internal fun FileChangeRow(
    item: TranscriptItem,
    autoReview: AutoApprovalReviewInfo?,
    onOpenDiff: () -> Unit,
    onOpenFileAtLine: ((guestPath: String, lineNumber: Int?) -> Unit)?,
    onApproveGuardianDenied: ((AutoApprovalReviewInfo) -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var expanded by remember(item.id) { mutableStateOf(false) }

    val rawDiff = remember(item.text, item.fileChanges, item.rawPayload) {
        when {
            item.fileChanges.any { it.diff.isNotBlank() } ->
                item.fileChanges.mapNotNull { it.diff.takeIf(String::isNotBlank) }.joinToString("\n")
            item.text.isNotBlank() -> item.text
            else -> extractPatchDiff(item.rawPayload)
        }
    }
    val hunks = remember(rawDiff) { DiffParser.parse(rawDiff) }
    val stats = remember(hunks) {
        var add = 0
        var rem = 0
        for (h in hunks) {
            for (l in h.lines) {
                if (l.kind == DiffLineKind.Added) add++
                if (l.kind == DiffLineKind.Removed) rem++
            }
        }
        add to rem
    }
    val entries = remember(item.fileChanges, item.filePaths) {
        if (item.fileChanges.isNotEmpty()) {
            item.fileChanges.map { it.path to it.kind }
        } else {
            item.filePaths.map { it to "update" }
        }
    }
    val isGuardianDenied = autoReview != null && (
        autoReview.status.equals("denied", ignoreCase = true) ||
            autoReview.status.equals("rejected", ignoreCase = true)
        )
    val shape = codexSquircle(CodexRadii.Panel)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(shape)
            .background(p.surface, shape)
            .border(0.5.dp, if (isGuardianDenied) p.danger.copy(alpha = 0.5f) else p.border, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    toggleAnchor?.invoke()
                    expanded = !expanded
                }
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (entries.size == 1) {
                FileKindBadge(entries.first().second)
            } else {
                Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        entries.size == 1 -> entries.first().first.substringAfterLast('/')
                        entries.isNotEmpty() -> tr("编辑了 ${entries.size} 个文件", "Edited ${entries.size} files")
                        else -> tr("文件变更", "Edited files")
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium, fontSize = 12.5.sp),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entries.size == 1 && entries.first().first.contains('/')) {
                    Text(
                        text = entries.first().first,
                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (autoReview != null) {
                GuardianPill(autoReview)
            }
            if (stats.first > 0 || stats.second > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (stats.first > 0) {
                        Text("+${stats.first}", style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.diffAddedFg)
                    }
                    if (stats.second > 0) {
                        Text("-${stats.second}", style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.diffRemovedFg)
                    }
                }
            }
            Box(
                modifier = Modifier
                    .clip(codexSquircle(CodexRadii.Button))
                    .background(p.surfaceWell)
                    .border(0.5.dp, p.border, codexSquircle(CodexRadii.Button))
                    .clickable(onClick = onOpenDiff)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(tr("Diff", "Diff"), style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.accent)
            }
            Icon(
                imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = p.inkMuted,
                modifier = Modifier.size(13.dp),
            )
        }

        if (isGuardianDenied && autoReview != null && onApproveGuardianDenied != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.dangerSoft.copy(alpha = 0.55f))
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.ShieldAlert, null, tint = p.danger, modifier = Modifier.size(13.dp))
                Text(
                    text = autoReview.rationale?.takeIf { it.isNotBlank() }
                        ?: tr("Guardian 拦截了此文件修改", "Blocked by Guardian auto-review"),
                    style = MaterialTheme.typography.labelSmall,
                    color = p.ink,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(p.ctaBg)
                        .clickable { onApproveGuardianDenied(autoReview) }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = tr("强制放行", "Override"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = p.ctaInk,
                    )
                }
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.codeBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (entries.size > 1) {
                    entries.forEach { (path, kind) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    onOpenFileAtLine?.invoke(resolveGuestRefPath(path), null) ?: onOpenDiff()
                                }
                                .padding(vertical = 3.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FileKindBadge(kind)
                            Text(
                                text = path,
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                color = p.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                if (hunks.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        hunks.take(5).forEach { hunk ->
                            Text(
                                text = hunk.header,
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.accentIcon,
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                            hunk.lines.take(40).forEach { line ->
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
                                Text(
                                    text = "$prefix${line.text}",
                                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                                    color = fg,
                                    modifier = Modifier
                                        .background(bg)
                                        .padding(horizontal = 4.dp, vertical = 0.5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Codex Desktop–aligned Plan confirmation card ("Implement this plan?"):
 * - Primary CTA: Approve & Implement (`thread/prepareApprovedPlan` + start execution)
 * - Secondary CTA: Stay in Plan Mode (dismisses confirmation cleanly)
 * - Inline feedback input box to refine the plan without leaving Plan mode
 * - Auto-dismisses once execution starts or a newer turn arrives (zero ghost residue)
 */
@Composable
internal fun PlanProposalCard(
    item: TranscriptItem,
    awaitingDecision: Boolean = true,
    onApprovePlan: ((planMarkdown: String) -> Unit)? = null,
    onStayInPlanMode: (() -> Unit)? = null,
    onSendPlanFeedback: ((feedback: String) -> Unit)? = null,
    onRevisePlan: ((planMarkdown: String) -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Card)
    var approved by remember(item.id) { mutableStateOf(false) }
    var dismissed by remember(item.id) { mutableStateOf(false) }
    var feedbackDraft by remember(item.id) { mutableStateOf("") }
    val showConfirmFooter = awaitingDecision && item.completed && item.text.isNotBlank() && onApprovePlan != null && !approved && !dismissed

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(shape)
            .background(p.surface, shape)
            .border(0.75.dp, p.accent.copy(alpha = 0.36f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.accentSoft.copy(alpha = 0.45f))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(Lucide.ListChecks, null, tint = p.accent, modifier = Modifier.size(14.dp))
            Text(
                text = tr("实施计划", "Implementation Plan"),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = p.ink,
                modifier = Modifier.weight(1f),
            )
            if (!item.completed) {
                Text(
                    text = tr("撰写中…", "Drafting…"),
                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                    color = p.accent,
                )
            } else if (approved) {
                Text(
                    text = tr("已批准执行", "Approved"),
                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = p.success,
                )
            }
        }

        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            CodexMarkdownText(
                markdown = item.text,
                streaming = !item.completed,
                modifier = Modifier.fillMaxWidth(),
            )
            AnimatedVisibility(visible = showConfirmFooter) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HorizontalDivider(color = p.borderLight)
                    Text(
                        text = tr("立即执行此计划？", "Implement this plan?"),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = p.ink,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(codexSquircle(CodexRadii.Button))
                                .background(p.ctaBg)
                                .clickable {
                                    approved = true
                                    onApprovePlan?.invoke(item.text)
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Lucide.Play,
                                contentDescription = null,
                                tint = p.ctaInk,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = tr("执行此计划", "Implement plan"),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = p.ctaInk,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(codexSquircle(CodexRadii.Button))
                                .background(p.surfaceWell)
                                .border(0.5.dp, p.border, codexSquircle(CodexRadii.Button))
                                .clickable {
                                    dismissed = true
                                    onStayInPlanMode?.invoke()
                                }
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = tr("留在 Plan 模式", "Stay in Plan"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.inkSecondary,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CodexInsetField(
                            value = feedbackDraft,
                            onValueChange = { feedbackDraft = it },
                            placeholder = tr("或直接输入计划修改意见…", "Tell Codex what to change in this plan…"),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        val canSendFeedback = feedbackDraft.isNotBlank()
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(codexSquircle(CodexRadii.Button))
                                .background(if (canSendFeedback) p.accent else p.surfaceWell)
                                .border(0.5.dp, if (canSendFeedback) p.accent else p.border, codexSquircle(CodexRadii.Button))
                                .clickable(enabled = canSendFeedback) {
                                    val clean = feedbackDraft.trim()
                                    if (clean.isNotEmpty()) {
                                        dismissed = true
                                        feedbackDraft = ""
                                        if (onSendPlanFeedback != null) {
                                            onSendPlanFeedback(clean)
                                        } else {
                                            onRevisePlan?.invoke(clean)
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Lucide.Send,
                                contentDescription = tr("发送修改意见", "Send plan feedback"),
                                tint = if (canSendFeedback) p.ctaInk else p.inkMuted,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Rich MCP Tool Call timeline row showing server/app/tool, read-only indicator, live progress notes,
 * and collapsible structured JSON arguments + result/error output.
 */
@Composable
internal fun McpToolCallRow(
    item: TranscriptItem,
    capabilities: CodexVisualCapabilities,
    turnInFlight: Boolean = false,
) {
    val p = LocalCodexPalette.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var expanded by remember(item.id) { mutableStateOf(false) }
    val running = !item.completed && turnInFlight
    val hasError = !item.errorMessage.isNullOrBlank() || item.status.equals("failed", ignoreCase = true)

    val label = listOfNotNull(
        item.appName?.takeIf { it.isNotBlank() } ?: item.serverName?.takeIf { it.isNotBlank() },
        item.actionName?.takeIf { it.isNotBlank() } ?: item.toolName?.takeIf { it.isNotBlank() },
    ).joinToString(" / ").ifBlank { tr("MCP 工具", "MCP Tool") }

    val detailText = remember(item.argumentsJson, item.progressNotes, item.text, item.errorMessage) {
        buildString {
            val args = item.argumentsJson
            if (args != null && args.toString() != "{}") {
                appendLine("Arguments:")
                appendLine(prettyCompactJson(args))
            }
            if (item.progressNotes.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                appendLine(item.progressNotes.joinToString("\n"))
            }
            if (!item.errorMessage.isNullOrBlank()) {
                if (isNotEmpty()) appendLine()
                appendLine("Error: ${item.errorMessage}")
            }
            if (item.text.isNotBlank()) {
                if (isNotEmpty()) appendLine()
                append(item.text.trim())
            }
        }.trim()
    }

    val shape = codexSquircle(CodexRadii.Panel)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(shape)
            .background(p.surfaceWell, shape)
            .border(0.5.dp, if (hasError) p.danger.copy(alpha = 0.45f) else p.borderLight, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = detailText.isNotEmpty()) {
                    toggleAnchor?.invoke()
                    expanded = !expanded
                }
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (running) {
                CodexMorphStatusOrb(status = CodexOrbStatus.Thinking, capabilities = capabilities, size = 8.dp)
            } else {
                Icon(Lucide.Plug, null, tint = if (hasError) p.danger else p.accent, modifier = Modifier.size(13.5.dp))
            }
            Text(
                text = label,
                style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .codexTextShimmer(active = running, capabilities = capabilities, isDark = p.isDark),
            )
            if (item.readOnlyHint == true) {
                Text(
                    text = tr("只读", "RO"),
                    style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
                    color = p.inkMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(p.surface)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            if (running && item.progressNotes.isNotEmpty()) {
                Text(
                    text = item.progressNotes.last().take(28),
                    style = MaterialTheme.typography.labelSmall,
                    color = p.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (item.computedDurationMs != null && item.computedDurationMs!! >= 100L) {
                Text(
                    text = formatDurationCompact(item.computedDurationMs!!),
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                )
            }
            if (detailText.isNotEmpty()) {
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = p.inkMuted,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        AnimatedVisibility(visible = expanded && detailText.isNotEmpty()) {
            SelectionContainer {
                Text(
                    text = detailText.take(6000),
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = if (hasError) p.danger else p.inkSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.codeBg)
                        .padding(10.dp),
                )
            }
        }
    }
}

/**
 * Action-aware Web Search row displaying Search / Open Page / Find in Page + clickable citation chips
 * routed straight to Deck 2 Browser via [LocalCodexLinkHandler].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WebSearchRow(
    item: TranscriptItem,
    capabilities: CodexVisualCapabilities,
    turnInFlight: Boolean = false,
) {
    val p = LocalCodexPalette.current
    val linkHandler = LocalCodexLinkHandler.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var expanded by remember(item.id) { mutableStateOf(false) }
    val running = !item.completed && turnInFlight
    val action = item.webSearchAction

    val headline = remember(action, item.text, running) {
        when (action?.type) {
            "openPage" -> {
                val host = extractHost(action.url.orEmpty())
                if (running) tr("正在打开 $host…", "Opening $host…") else tr("已打开 $host", "Opened $host")
            }
            "findInPage" -> {
                val pat = action.pattern.orEmpty().take(36)
                if (running) tr("页面内查找 \"$pat\"…", "Finding \"$pat\"…") else tr("页面内查找 \"$pat\"", "Found \"$pat\"")
            }
            else -> {
                val q = action?.query?.takeIf { it.isNotBlank() }
                    ?: action?.queries?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: item.text.trim().take(64)
                if (q.isNotBlank()) {
                    if (running) tr("正在搜索 \"$q\"…", "Searching \"$q\"…") else tr("已搜索 \"$q\"", "Searched \"$q\"")
                } else {
                    if (running) tr("联网检索中…", "Searching web…") else tr("联网检索", "Web search")
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(codexSquircle(CodexRadii.Button))
                .clickable(enabled = item.text.isNotBlank() || item.webSearchResults.isNotEmpty()) {
                    toggleAnchor?.invoke()
                    expanded = !expanded
                }
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (running) {
                CodexMorphStatusOrb(status = CodexOrbStatus.Thinking, capabilities = capabilities, size = 7.dp)
            } else {
                Icon(Lucide.Globe, null, tint = p.inkMuted, modifier = Modifier.size(13.5.dp))
            }
            Text(
                text = headline,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                color = if (running) p.ink else p.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .codexTextShimmer(active = running, capabilities = capabilities, isDark = p.isDark),
            )
            if (item.webSearchResults.isNotEmpty()) {
                Text(
                    text = tr("${item.webSearchResults.size} 条来源", "${item.webSearchResults.size} sources"),
                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                    color = p.inkMuted,
                )
            }
            Icon(
                imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                tint = p.inkMuted,
                modifier = Modifier.size(13.dp),
            )
        }

        if (item.webSearchResults.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.padding(start = 20.dp, top = 2.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item.webSearchResults.take(if (expanded) 12 else 4).forEach { link ->
                    val host = extractHost(link.url)
                    Row(
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Button))
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.border, codexSquircle(CodexRadii.Button))
                            .clickable { linkHandler?.invoke(link.url) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = link.title.ifBlank { host }.take(34),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(Lucide.ArrowUpRight, null, tint = p.accent, modifier = Modifier.size(11.dp))
                    }
                }
            }
        }

        AnimatedVisibility(visible = expanded && item.text.isNotBlank()) {
            SelectionContainer {
                Text(
                    text = item.text.take(3000),
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = p.inkSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, top = 2.dp, bottom = 4.dp)
                        .clip(codexSquircle(CodexRadii.Code))
                        .background(p.codeBg)
                        .padding(9.dp),
                )
            }
        }
    }
}

/**
 * Rich Subagent / Multi-Agent Collaboration card showing live agent status chips
 * and 1-tap jump into the spawned subagent thread (`item.subAgentThreadId`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubAgentRow(
    item: TranscriptItem,
    capabilities: CodexVisualCapabilities,
    turnInFlight: Boolean = false,
    subAgentMeta: Map<String, ThreadRecord> = emptyMap(),
    onOpenSubAgentThread: ((String) -> Unit)? = null,
) {
    val p = LocalCodexPalette.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var expanded by remember(item.id) { mutableStateOf(false) }
    val shape = codexSquircle(CodexRadii.Panel)
    val running = turnInFlight && !item.completed && item.status.lowercase() !in setOf("completed", "failed", "interrupted")
    val failed = item.status.equals("failed", ignoreCase = true)
    val interrupted = item.status.equals("interrupted", ignoreCase = true)

    fun resolveAgentName(agentId: String?): String {
        if (agentId.isNullOrBlank()) return ""
        val meta = subAgentMeta[agentId]
        if (meta != null) return meta.formattedAgentLabel
        val pathName = item.subAgentPath?.removePrefix("/root/")?.takeIf { it.isNotBlank() }
        if (pathName != null && agentId == item.subAgentThreadId) return pathName
        return agentId.take(12)
    }

    val primaryTargetId = item.subAgentThreadId
        ?: item.subAgentReceiverIds.firstOrNull()
        ?: item.agentStates.firstOrNull()?.agentId
    val primaryTargetName = resolveAgentName(primaryTargetId)
        .ifBlank { item.subAgentPath?.removePrefix("/root/").orEmpty() }

    val semanticTitle = when (item.type) {
        ThreadItemType.SubAgentActivity -> {
            val agentDisp = primaryTargetName.ifBlank { tr("子代理", "Subagent") }
            when (item.subAgentActivityKind?.lowercase()) {
                "started" -> tr("已启动 $agentDisp", "Started $agentDisp")
                "interacted" -> tr("已交互 $agentDisp", "Interacted with $agentDisp")
                "interrupted" -> tr("已中断 $agentDisp", "Interrupted $agentDisp")
                "completed" -> tr("已完成 $agentDisp", "Completed $agentDisp")
                else -> agentDisp
            }
        }
        else -> {
            val targetSuffix = if (primaryTargetName.isNotBlank()) " $primaryTargetName" else ""
            when (item.subAgentTool?.lowercase()) {
                "spawnagent" -> if (running) tr("正在派生$targetSuffix", "Spawning$targetSuffix")
                else if (failed) tr("派生失败$targetSuffix", "Failed to spawn$targetSuffix")
                else tr("已派生$targetSuffix", "Spawned$targetSuffix")
                "sendinput", "sendmessage", "followuptask" -> if (running) tr("正在发送指令至$targetSuffix", "Sending input to$targetSuffix")
                else tr("已发送指令至$targetSuffix", "Sent input to$targetSuffix")
                "wait" -> when {
                    running -> if (primaryTargetName.isNotBlank()) tr("等待$targetSuffix", "Waiting for$targetSuffix") else tr("等待子代理", "Waiting")
                    failed -> tr("等待出错", "Finished waiting with an error")
                    interrupted -> tr("已中断等待", "Interrupted")
                    else -> tr("等待完成", "Finished waiting")
                }
                "closeagent" -> tr("已关闭$targetSuffix", "Closed$targetSuffix")
                "resumeagent" -> tr("已恢复$targetSuffix", "Resumed$targetSuffix")
                "interruptagent" -> tr("已中断$targetSuffix", "Interrupted$targetSuffix")
                "listagents" -> tr("列出活跃子代理", "Listed subagents")
                else -> item.toolName?.takeIf { it.isNotBlank() } ?: tr("并行子代理", "Subagent")
            }
        }
    }

    val modelEffortSubtitle = listOfNotNull(
        item.subAgentModel?.substringAfterLast('/')?.takeIf { it.isNotBlank() },
        item.subAgentReasoningEffort?.takeIf { it.isNotBlank() },
        item.subAgentPath?.removePrefix("/root/")?.takeIf { it.isNotBlank() && it != primaryTargetName },
    ).joinToString(" · ")

    val promptPreview = item.subAgentPrompt?.trim()?.takeIf { it.isNotBlank() }
    val detailBody = item.text.takeIf { it.isNotBlank() } ?: promptPreview.orEmpty()
    val borderColor = when {
        failed -> p.danger.copy(alpha = 0.45f)
        running -> p.info.copy(alpha = 0.45f)
        else -> p.borderLight
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(shape)
            .background(p.surfaceWell, shape)
            .border(0.5.dp, borderColor, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = detailBody.isNotBlank() || item.agentStates.isNotEmpty()) {
                    toggleAnchor?.invoke()
                    expanded = !expanded
                }
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (running) {
                CodexMorphStatusOrb(status = CodexOrbStatus.Thinking, capabilities = capabilities, size = 8.dp)
            } else {
                Icon(
                    imageVector = Lucide.Bot,
                    contentDescription = null,
                    tint = if (failed) p.danger else p.info,
                    modifier = Modifier.size(14.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = semanticTitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.codexTextShimmer(active = running, capabilities = capabilities, isDark = p.isDark),
                )
                if (modelEffortSubtitle.isNotBlank()) {
                    Text(
                        text = modelEffortSubtitle,
                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (!expanded && !promptPreview.isNullOrBlank()) {
                    Text(
                        text = promptPreview.lineSequence().firstOrNull().orEmpty().take(90),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!primaryTargetId.isNullOrBlank() && onOpenSubAgentThread != null) {
                Row(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Button))
                        .background(p.accentSoft)
                        .clickable { onOpenSubAgentThread(primaryTargetId) }
                        .padding(horizontal = 8.dp, vertical = 3.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(tr("查看线程", "Open"), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium), color = p.accent)
                    Icon(Lucide.ArrowUpRight, null, tint = p.accent, modifier = Modifier.size(11.dp))
                }
            }
            if (detailBody.isNotBlank() || item.agentStates.isNotEmpty()) {
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = p.inkMuted,
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        if (item.agentStates.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.padding(start = 11.dp, end = 11.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item.agentStates.forEach { st ->
                    val dotColor = when (st.status.lowercase()) {
                        "completed" -> p.success
                        "errored", "failed", "notfound" -> p.danger
                        "running", "pendinginit" -> p.accent
                        "interrupted" -> p.warning
                        else -> p.inkMuted
                    }
                    val agentLabel = resolveAgentName(st.agentId).ifBlank { st.agentId.take(14) }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.surface)
                            .border(0.5.dp, p.borderLight, RoundedCornerShape(6.dp))
                            .then(
                                if (onOpenSubAgentThread != null && st.agentId.isNotBlank()) {
                                    Modifier.clickable { onOpenSubAgentThread(st.agentId) }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                        Text(
                            text = agentLabel,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                            color = p.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = st.status,
                            style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
                            color = p.inkMuted,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = expanded && detailBody.isNotBlank()) {
            SelectionContainer {
                Text(
                    text = detailBody.take(4000),
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = p.inkSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.codeBg)
                        .padding(10.dp),
                )
            }
        }
    }
}
/**
 * Clean collapsible generic tool / hook / dynamic-tool row.
 */
@Composable
internal fun ToolExecutionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    body: String,
    inProgress: Boolean,
    capabilities: CodexVisualCapabilities,
    accent: Color,
) {
    val p = LocalCodexPalette.current
    val toggleAnchor = LocalRowToggleAnchor.current
    var expanded by remember { mutableStateOf(false) }
    val shape = codexSquircle(CodexRadii.Panel)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(shape)
            .background(p.surfaceWell, shape)
            .border(0.5.dp, p.borderLight, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = body.isNotBlank()) {
                    toggleAnchor?.invoke()
                    expanded = !expanded
                }
                .padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (inProgress) {
                CodexMorphStatusOrb(status = CodexOrbStatus.Thinking, capabilities = capabilities, size = 8.dp)
            } else {
                Icon(icon, null, tint = accent, modifier = Modifier.size(13.5.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .codexTextShimmer(active = inProgress, capabilities = capabilities, isDark = p.isDark),
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (body.isNotBlank()) {
                Icon(
                    imageVector = if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                    contentDescription = null,
                    tint = p.inkMuted,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
        AnimatedVisibility(visible = expanded && body.isNotBlank()) {
            SelectionContainer {
                Text(
                    text = body.take(4500),
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    color = p.inkSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(p.codeBg)
                        .padding(10.dp),
                )
            }
        }
    }
}

/**
 * Minimalist Codex Desktop horizontal timeline divider for system events
 * (Context Compaction, Code Review enter/exit, Persistent Sleep).
 */
@Composable
internal fun CompactTimelineDivider(
    icon: ImageVector,
    label: String,
    detail: String,
    accent: Color,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HorizontalDivider(modifier = Modifier.weight(0.3f), color = p.borderLight)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = p.inkMuted,
                maxLines = 1,
            )
            if (detail.isNotBlank()) {
                Text(
                    text = "· ${detail.take(36)}",
                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                    color = p.inkMuted.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        HorizontalDivider(modifier = Modifier.weight(0.3f), color = p.borderLight)
    }
}

@Composable
internal fun GuardianPill(info: AutoApprovalReviewInfo) {
    val p = LocalCodexPalette.current
    val denied = info.status.equals("denied", ignoreCase = true) || info.status.equals("rejected", ignoreCase = true)
    val isHighRisk = denied || info.riskLevel.equals("high", ignoreCase = true)
    val bg = when {
        denied -> p.dangerSoft
        isHighRisk -> p.warningSoft
        else -> p.successSoft
    }
    val fg = when {
        denied -> p.danger
        isHighRisk -> p.warning
        else -> p.success
    }
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = if (denied) Lucide.ShieldAlert else Lucide.ShieldCheck,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(10.5.dp),
        )
        Text(
            text = info.riskLevel ?: info.status,
            style = CodexTabularMonoStyle.copy(fontSize = 9.5.sp),
            color = fg,
        )
    }
}

@Composable
private fun FileKindBadge(kind: String) {
    val p = LocalCodexPalette.current
    val (letter, bg, fg) = when (kind.lowercase()) {
        "add", "create", "added" -> Triple("A", p.diffAddedBg, p.diffAddedFg)
        "delete", "remove", "deleted" -> Triple("D", p.diffRemovedBg, p.diffRemovedFg)
        else -> Triple("M", p.accentSoft, p.accent)
    }
    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = letter,
            style = CodexTabularMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = fg,
        )
    }
}

private data class CommandSemantic(
    val icon: ImageVector,
    val verb: String,
    val target: String,
    val isExploration: Boolean,
    val openablePath: String? = null,
)

private fun describeCommandSemantic(
    actions: List<CommandActionInfo>,
    rawCommand: String?,
    running: Boolean,
): CommandSemantic {
    val primary = actions.firstOrNull()
    if (primary != null) {
        when (primary.type.lowercase()) {
            "read" -> {
                val path = primary.path ?: primary.name.orEmpty()
                val label = path.substringAfterLast('/').ifBlank { primary.name.orEmpty() }
                return CommandSemantic(
                    icon = Lucide.FileText,
                    verb = if (running) tr("读取中", "Reading") else tr("读取", "Read"),
                    target = label,
                    isExploration = true,
                    openablePath = path.takeIf { it.isNotBlank() },
                )
            }
            "search" -> {
                val q = primary.query?.takeIf { it.isNotBlank() }?.let { "\"$it\"" }.orEmpty()
                val pathHint = primary.path?.takeIf { it.isNotBlank() }?.let { " in ${it.substringAfterLast('/')}" }.orEmpty()
                return CommandSemantic(
                    icon = Lucide.Search,
                    verb = if (running) tr("搜索中", "Searching") else tr("搜索", "Searched"),
                    target = (q + pathHint).ifBlank { rawCommand.orEmpty() },
                    isExploration = true,
                )
            }
            "listfiles" -> {
                val dir = primary.path?.takeIf { it.isNotBlank() } ?: "."
                return CommandSemantic(
                    icon = Lucide.Folder,
                    verb = if (running) tr("浏览中", "Listing") else tr("浏览", "Listed"),
                    target = dir,
                    isExploration = true,
                )
            }
        }
    }
    val cmd = rawCommand?.trim().orEmpty()
    return CommandSemantic(
        icon = Lucide.Terminal,
        verb = if (running) tr("执行中", "Running") else tr("运行", "Ran"),
        target = cmd.ifBlank { tr("命令", "command") },
        isExploration = false,
    )
}

private val BOLD_HEADLINE_REGEX = Regex("""\*\*([^*]{2,96})\*\*""")

private fun extractLatestBoldHeadline(summary: String): String? {
    if (summary.isBlank()) return null
    val boldMatch = BOLD_HEADLINE_REGEX.findAll(summary).lastOrNull()?.groupValues?.getOrNull(1)?.trim()
    if (!boldMatch.isNullOrBlank()) return boldMatch
    val lastHeading = summary.lines().lastOrNull { it.trim().startsWith("#") }
        ?.trim()?.trimStart('#')?.trim()
    if (!lastHeading.isNullOrBlank()) return lastHeading.take(72)
    return null
}

private fun extractHost(url: String): String {
    val cleaned = url.substringAfter("://", url).substringBefore('/').substringBefore('?')
    return cleaned.removePrefix("www.").ifBlank { url.take(28) }
}

private fun prettyCompactJson(el: JsonElement): String =
    el.toString().take(2400)

internal fun formatDurationCompact(ms: Long): String {
    if (ms < 1000L) return "${ms}ms"
    if (ms < 10_000L) return String.format(java.util.Locale.US, "%.1fs", ms / 1000.0)
    return formatDuration(ms)
}

internal fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(1L)
    if (totalSec < 60L) return "${totalSec}s"
    val mins = totalSec / 60L
    val remSec = totalSec % 60L
    return "${mins}m ${remSec}s"
}
