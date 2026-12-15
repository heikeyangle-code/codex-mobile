package app.codex.ui.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.FuzzyFileSearchResult
import app.codex.protocol.QueuedSubmission
import app.codex.protocol.SkillMetadata
import app.codex.protocol.ThreadGoal
import app.codex.protocol.ThreadGoalStatus
import app.codex.protocol.ThreadPredictionState
import app.codex.protocol.TurnPlanUpdate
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
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Target
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X

internal enum class ComposerAutocompleteKind { Slash, Mention, Skill }

internal data class ComposerAutocompleteToken(
    val kind: ComposerAutocompleteKind,
    val startIndex: Int,
    val endIndex: Int,
    val query: String,
)

/**
 * Extracts the active `/`, `@`, or `$` trigger token immediately preceding the end of [draft]
 * (or whitespace-delimited boundary) so inline autocomplete replaces only that token.
 */
internal fun detectActiveAutocompleteToken(draft: String): ComposerAutocompleteToken? {
    if (draft.isEmpty()) return null
    val trimmedEnd = draft.length
    val lastSpace = draft.lastIndexOfAny(charArrayOf(' ', '\n', '\t'))
    val tokenStart = lastSpace + 1
    if (tokenStart >= trimmedEnd) return null
    val token = draft.substring(tokenStart, trimmedEnd)
    val prefix = token.firstOrNull() ?: return null
    val kind = when (prefix) {
        '/' -> if (tokenStart == 0) ComposerAutocompleteKind.Slash else return null
        '@' -> ComposerAutocompleteKind.Mention
        '$' -> ComposerAutocompleteKind.Skill
        else -> return null
    }
    return ComposerAutocompleteToken(
        kind = kind,
        startIndex = tokenStart,
        endIndex = trimmedEnd,
        query = token.substring(1),
    )
}

internal fun replaceTokenInDraft(draft: String, token: ComposerAutocompleteToken, replacement: String): String {
    val before = draft.substring(0, token.startIndex.coerceIn(0, draft.length))
    val after = draft.substring(token.endIndex.coerceIn(0, draft.length))
    return before + replacement + after
}

@Composable
internal fun ComposerAutocompleteTray(
    token: ComposerAutocompleteToken,
    slashMatches: List<Pair<String, String>>,
    fileSuggestions: List<FuzzyFileSearchResult>,
    skillSuggestions: List<SkillMetadata>,
    onPickSlash: (String) -> Unit,
    onPickFile: (FuzzyFileSearchResult) -> Unit,
    onPickSkill: (SkillMetadata) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val hasResults = when (token.kind) {
        ComposerAutocompleteKind.Slash -> slashMatches.isNotEmpty()
        ComposerAutocompleteKind.Mention -> fileSuggestions.isNotEmpty()
        ComposerAutocompleteKind.Skill -> skillSuggestions.isNotEmpty()
    }
    if (!hasResults) return

    val shape = codexSquircle(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(shape)
            .background(p.surfaceElevated)
            .border(0.75.dp, p.borderStrong, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceWell.copy(alpha = 0.7f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val (icon, title) = when (token.kind) {
                ComposerAutocompleteKind.Slash -> Lucide.Terminal to tr("斜杠命令", "Commands")
                ComposerAutocompleteKind.Mention -> Lucide.AtSign to tr("引用文件", "Mention File")
                ComposerAutocompleteKind.Skill -> Lucide.Sparkles to tr("附加技能", "Attach Skill")
            }
            Icon(icon, null, tint = p.accent, modifier = Modifier.size(12.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = p.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Lucide.X,
                tr("关闭补全", "Dismiss"),
                tint = p.inkMuted,
                modifier = Modifier
                    .size(14.dp)
                    .clickable(onClick = onDismiss),
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 210.dp),
        ) {
            when (token.kind) {
                ComposerAutocompleteKind.Slash -> {
                    itemsIndexed(slashMatches.take(8), key = { _, pair -> pair.first }) { idx, (cmd, desc) ->
                        if (idx > 0) HorizontalDivider(color = p.borderLight, thickness = 0.5.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickSlash(cmd) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = cmd.trim(),
                                style = CodexTabularMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = p.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                ComposerAutocompleteKind.Mention -> {
                    itemsIndexed(fileSuggestions.take(8), key = { _, f -> "${f.root}/${f.path}" }) { idx, f ->
                        if (idx > 0) HorizontalDivider(color = p.borderLight, thickness = 0.5.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickFile(f) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Lucide.FileText, null, tint = p.inkMuted, modifier = Modifier.size(13.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = f.fileName.ifBlank { f.path.substringAfterLast('/') },
                                    style = CodexTabularMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                    color = p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = f.path,
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                    color = p.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                ComposerAutocompleteKind.Skill -> {
                    itemsIndexed(skillSuggestions.take(8), key = { _, s -> s.path.ifBlank { s.name } }) { idx, skill ->
                        if (idx > 0) HorizontalDivider(color = p.borderLight, thickness = 0.5.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPickSkill(skill) }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "$${skill.name}",
                                style = CodexTabularMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                            )
                            Text(
                                text = skill.displayDescription.ifBlank { skill.scope },
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = p.inkSecondary,
                                maxLines = 1,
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

@Composable
internal fun ComposerPredictionBar(
    prediction: ThreadPredictionState,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(shape)
            .background(p.surfaceElevated)
            .border(0.75.dp, p.accent.copy(alpha = 0.35f), shape)
            .clickable(onClick = onAccept)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(13.dp))
        Text(
            text = prediction.text,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = tr("填入", "Use"),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = p.accent,
        )
        Icon(
            Lucide.X,
            tr("忽略建议", "Dismiss"),
            tint = p.inkMuted,
            modifier = Modifier
                .size(14.dp)
                .clickable(onClick = onDismiss),
        )
    }
}

@Composable
internal fun ComposerGoalStrip(
    goal: ThreadGoal,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onTogglePause: () -> Unit,
    onEdit: () -> Unit,
    onClear: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val isPaused = goal.status == ThreadGoalStatus.Paused
    val statusColor = when (goal.status) {
        ThreadGoalStatus.Active -> p.accent
        ThreadGoalStatus.Paused -> p.warning
        ThreadGoalStatus.Complete -> p.success
        else -> p.danger
    }
    val shape = codexSquircle(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(shape)
            .background(p.surfaceElevated)
            .border(0.75.dp, statusColor.copy(alpha = 0.35f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(Lucide.Target, null, tint = statusColor, modifier = Modifier.size(13.dp))
            Text(
                text = goal.objective.ifBlank { tr("长期目标", "Active Goal") },
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val statusLabel = when (goal.status) {
                ThreadGoalStatus.Active -> tr("运行中", "Active")
                ThreadGoalStatus.Paused -> tr("已暂停", "Paused")
                ThreadGoalStatus.Complete -> tr("已完成", "Done")
                ThreadGoalStatus.Blocked -> tr("受阻", "Blocked")
                ThreadGoalStatus.BudgetLimited -> tr("预算上限", "Budget")
                ThreadGoalStatus.UsageLimited -> tr("额度上限", "Limit")
            }
            Text(
                text = statusLabel,
                style = CodexTabularMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = statusColor,
            )
            Icon(
                if (expanded) Lucide.ChevronDown else Lucide.ChevronUp,
                null,
                tint = p.inkMuted,
                modifier = Modifier.size(14.dp),
            )
        }

        val budget = goal.tokenBudget
        if (budget != null && budget > 0L) {
            val frac = (goal.tokensUsed.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { frac },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = statusColor,
                trackColor = p.surfaceWell,
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceWell.copy(alpha = 0.6f))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallTrayButton(
                    icon = if (isPaused) Lucide.Play else Lucide.Pause,
                    label = if (isPaused) tr("继续", "Resume") else tr("暂停", "Pause"),
                    tint = statusColor,
                    onClick = onTogglePause,
                )
                SmallTrayButton(
                    icon = Lucide.Pencil,
                    label = tr("编辑", "Edit"),
                    tint = p.inkSecondary,
                    onClick = onEdit,
                )
                Spacer(Modifier.weight(1f))
                SmallTrayButton(
                    icon = Lucide.Trash2,
                    label = tr("清除", "Clear"),
                    tint = p.danger,
                    onClick = onClear,
                )
            }
        }
    }
}

@Composable
internal fun ComposerPlanStrip(
    plan: TurnPlanUpdate,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val total = plan.plan.size
    if (total == 0) return
    val done = plan.plan.count { it.status.equals("completed", ignoreCase = true) }
    val currentStep = plan.plan.firstOrNull { it.status.equals("inProgress", ignoreCase = true) || it.status.equals("in_progress", ignoreCase = true) }
        ?: plan.plan.firstOrNull { !it.status.equals("completed", ignoreCase = true) }

    val shape = codexSquircle(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(shape)
            .background(p.surfaceElevated)
            .border(0.75.dp, p.borderStrong, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(Lucide.ListChecks, null, tint = p.accent, modifier = Modifier.size(13.dp))
            Text(
                text = currentStep?.step ?: tr("计划步骤已全部完成", "All plan steps complete"),
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$done/$total",
                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = p.accent,
            )
            Icon(
                if (expanded) Lucide.ChevronDown else Lucide.ChevronUp,
                null,
                tint = p.inkMuted,
                modifier = Modifier.size(14.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(p.surfaceWell.copy(alpha = 0.55f))
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                plan.plan.forEach { step ->
                    val isDone = step.status.equals("completed", ignoreCase = true)
                    val isRunning = step.status.equals("inProgress", ignoreCase = true) || step.status.equals("in_progress", ignoreCase = true)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isDone -> p.successSoft
                                        isRunning -> p.accentSoft
                                        else -> p.surface
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isDone) {
                                Icon(Lucide.Check, null, tint = p.success, modifier = Modifier.size(9.dp))
                            } else {
                                Box(
                                    Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(if (isRunning) p.accent else p.inkMuted.copy(alpha = 0.5f)),
                                )
                            }
                        }
                        Text(
                            text = step.step,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 11.5.sp,
                                textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                            ),
                            color = if (isDone) p.inkMuted else p.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ComposerQueuedTurnsTray(
    queuedTurns: List<QueuedSubmission>,
    queuePaused: Boolean,
    turnInFlight: Boolean,
    onResumeQueue: () -> Unit,
    onSteer: (QueuedSubmission) -> Unit,
    onEdit: (QueuedSubmission) -> Unit,
    onMoveUp: (Int) -> Unit,
    onRemove: (String) -> Unit,
) {
    if (queuedTurns.isEmpty()) return
    val p = LocalCodexPalette.current
    val shape = codexSquircle(14.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .clip(shape)
            .background(p.surfaceElevated)
            .border(0.75.dp, p.borderStrong, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (queuePaused) p.warningSoft else p.surfaceWell.copy(alpha = 0.65f))
                .padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Lucide.CornerDownRight,
                null,
                tint = if (queuePaused) p.warning else p.accent,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = if (queuePaused) {
                    tr("队列已暂停（${queuedTurns.size} 条待发）", "Queue paused (${queuedTurns.size} waiting)")
                } else {
                    tr("待发送队列 · ${queuedTurns.size} 条", "Queued · ${queuedTurns.size}")
                },
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = if (queuePaused) p.warning else p.inkSecondary,
                modifier = Modifier.weight(1f),
            )
            if (queuePaused && !turnInFlight) {
                Box(
                    modifier = Modifier
                        .clip(codexSquircle(CodexRadii.Pill))
                        .background(p.accent)
                        .clickable(onClick = onResumeQueue)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = tr("继续发送", "Resume"),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
            }
        }

        queuedTurns.take(4).forEachIndexed { idx, item ->
            if (idx > 0) HorizontalDivider(color = p.borderLight, thickness = 0.5.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onEdit(item) }
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.previewText.ifBlank { tr("(空消息)", "(empty)") },
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (turnInFlight) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(p.accentSoft)
                            .clickable { onSteer(item) }
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = tr("插队", "Steer"),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = p.accent,
                        )
                    }
                }
                if (idx > 0) {
                    Icon(
                        Lucide.ArrowUp,
                        tr("上移", "Move up"),
                        tint = p.inkMuted,
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { onMoveUp(idx) },
                    )
                }
                Icon(
                    Lucide.X,
                    tr("移除", "Remove"),
                    tint = p.inkMuted,
                    modifier = Modifier
                        .size(14.dp)
                        .clickable { onRemove(item.id) },
                )
            }
        }
    }
}

@Composable
private fun SmallTrayButton(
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
            .background(p.surface)
            .border(0.5.dp, p.borderLight, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(11.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            color = tint,
        )
    }
}
