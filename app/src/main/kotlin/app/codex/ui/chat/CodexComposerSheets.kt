package app.codex.ui.chat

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.ApprovalsReviewer
import app.codex.protocol.AskForApproval
import app.codex.protocol.FuzzyFileSearchResult
import app.codex.protocol.PermissionProfileSummary
import app.codex.protocol.SkillMetadata
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexSearchField
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.AtSign
import com.composables.icons.lucide.AudioLines
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.GitCompare
import com.composables.icons.lucide.ImagePlus
import com.composables.icons.lucide.ListChecks
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareDashed
import com.composables.icons.lucide.Paperclip
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Target
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Zap

/**
 * Clean 1:1 Codex Desktop `+` Add & Tools sheet grouped into two clear sections:
 * 1. Attach to Message (Photo, @File, $Skill, Thread Attachments)
 * 2. Codex Tools & Modes (Side Chat, Live Voice, Code Review, Goal, Subagents, Compact, All /Commands)
 */
@Composable
internal fun ComposerAttachAndToolsSheet(
    planMode: Boolean,
    hasActiveThread: Boolean,
    onPickPhoto: () -> Unit,
    onOpenMention: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenAttachments: () -> Unit,
    onOpenSlashCommands: () -> Unit,
    onTogglePlanMode: () -> Unit,
    onOpenSideChat: () -> Unit,
    onOpenRealtimeVoice: () -> Unit,
    onOpenGoalEditor: () -> Unit,
    onStartReview: () -> Unit,
    onCompactContext: () -> Unit,
    onOpenAgentsCenter: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    CodexDesktopSheet(
        title = tr("添加与工具", "Add & Tools"),
        subtitle = tr("附加文件、图片、技能，或调用 Codex 原生工作流", "Attach media, files, skills, or launch native Codex workflows"),
        icon = Lucide.Plus,
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCaption(tr("添加到消息", "Attach to Message"))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickToolCard(
                    icon = Lucide.ImagePlus,
                    title = tr("图片", "Photo"),
                    subtitle = tr("本地相册", "Gallery"),
                    onClick = { onDismiss(); onPickPhoto() },
                    modifier = Modifier.weight(1f),
                )
                QuickToolCard(
                    icon = Lucide.AtSign,
                    title = tr("文件", "@File"),
                    subtitle = tr("模糊搜索", "Search"),
                    onClick = { onDismiss(); onOpenMention() },
                    modifier = Modifier.weight(1f),
                )
                QuickToolCard(
                    icon = Lucide.Sparkles,
                    title = tr("技能", "\$Skill"),
                    subtitle = tr("技能目录", "Skills"),
                    onClick = { onDismiss(); onOpenSkills() },
                    modifier = Modifier.weight(1f),
                )
            }

            SectionCaption(tr("Codex 模式与工作流", "Codex Modes & Workflows"))
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    WorkflowGridTile(
                        icon = Lucide.ListChecks,
                        title = tr("Plan 规划模式", "Plan Mode"),
                        subtitle = if (planMode) tr("已开启", "Active") else tr("先规划再执行", "Plan first"),
                        active = planMode,
                        onClick = { onDismiss(); onTogglePlanMode() },
                        modifier = Modifier.weight(1f),
                    )
                    WorkflowGridTile(
                        icon = Lucide.MessageSquareDashed,
                        title = tr("旁路提问", "Side Chat"),
                        subtitle = tr("继承上下文独立问", "Context-linked aside"),
                        onClick = { onDismiss(); onOpenSideChat() },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    WorkflowGridTile(
                        icon = Lucide.AudioLines,
                        title = tr("实时语音", "Live Voice"),
                        subtitle = tr("双向流式对话", "Full-duplex audio"),
                        onClick = { onDismiss(); onOpenRealtimeVoice() },
                        modifier = Modifier.weight(1f),
                    )
                    WorkflowGridTile(
                        icon = Lucide.GitCompare,
                        title = tr("代码审查", "Code Review"),
                        subtitle = tr("审查未提交改动", "Review changes"),
                        enabled = hasActiveThread,
                        onClick = { onDismiss(); onStartReview() },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    WorkflowGridTile(
                        icon = Lucide.Target,
                        title = tr("长期目标", "Goal (/goal)"),
                        subtitle = tr("多轮自主推进", "Autonomous goal"),
                        onClick = { onDismiss(); onOpenGoalEditor() },
                        modifier = Modifier.weight(1f),
                    )
                    WorkflowGridTile(
                        icon = Lucide.Bot,
                        title = tr("子代理中心", "Subagents"),
                        subtitle = tr("多代理并行切换", "Multi-agent tree"),
                        onClick = { onDismiss(); onOpenAgentsCenter() },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    WorkflowGridTile(
                        icon = Lucide.Paperclip,
                        title = tr("线程附件", "Attachments"),
                        subtitle = tr("持久附件与护航", "Context & Guardian"),
                        onClick = { onDismiss(); onOpenAttachments() },
                        modifier = Modifier.weight(1f),
                    )
                    WorkflowGridTile(
                        icon = Lucide.Zap,
                        title = tr("压缩上下文", "Compact"),
                        subtitle = tr("释放窗口额度", "Free context window"),
                        enabled = hasActiveThread,
                        onClick = { onDismiss(); onCompactContext() },
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(codexSquircle(12.dp))
                        .background(p.surface)
                        .border(0.5.dp, p.borderLight, codexSquircle(12.dp))
                        .clickable { onDismiss(); onOpenSlashCommands() }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Lucide.Terminal, null, tint = p.accent, modifier = Modifier.size(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr("全部斜杠命令（/）", "All Slash Commands (/)"),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                            color = p.ink,
                        )
                        Text(
                            text = tr("浏览所有 /命令 与 !shell 快捷指令", "Browse all /commands & !shell shortcuts"),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = p.inkMuted,
                        )
                    }
                    Text(
                        text = "/",
                        style = CodexTabularMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                        color = p.inkMuted,
                    )
                }
            }
        }
    }
}

/**
 * Clean 1:1 Codex Desktop Permission & Approval Mode selector sheet
 * backed by both official approval policies and upstream `permissionProfile/list`.
 */
@Composable
internal fun ComposerPermissionsSheet(
    approvalPolicy: AskForApproval,
    approvalsReviewer: ApprovalsReviewer,
    permissionProfiles: List<PermissionProfileSummary>,
    selectedPermissionProfile: String?,
    onSelectPolicy: (AskForApproval, ApprovalsReviewer) -> Unit,
    onSelectProfile: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    CodexDesktopSheet(
        title = tr("权限与审批策略", "Permissions & Approvals"),
        subtitle = tr("实时同步至当前线程与后续轮次（thread/settings/update）", "Synced live to active thread and turns"),
        icon = Lucide.ShieldCheck,
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionCaption(tr("审批模式", "Approval Mode"))
            PermissionModeOption(
                icon = Lucide.Shield,
                title = tr("按需审批（默认）", "Ask on Request (Default)"),
                subtitle = tr("修改文件或执行敏感命令前弹窗确认", "Prompt before shell commands or edits outside workspace"),
                selected = approvalPolicy == AskForApproval.OnRequest && approvalsReviewer == ApprovalsReviewer.User,
                accent = p.accent,
                onClick = {
                    onSelectPolicy(AskForApproval.OnRequest, ApprovalsReviewer.User)
                    onDismiss()
                },
            )
            PermissionModeOption(
                icon = Lucide.ShieldCheck,
                title = tr("Guardian 智能护航", "Guardian Auto-Review"),
                subtitle = tr("由 Codex 安全审查员自动评估并放行安全操作", "Automated Codex Guardian safety review before execution"),
                selected = approvalPolicy == AskForApproval.OnRequest && approvalsReviewer == ApprovalsReviewer.AutoReview,
                accent = p.success,
                onClick = {
                    onSelectPolicy(AskForApproval.OnRequest, ApprovalsReviewer.AutoReview)
                    onDismiss()
                },
            )
            PermissionModeOption(
                icon = Lucide.ShieldAlert,
                title = tr("全自动放行（Never Ask）", "Full Auto (Never Ask)"),
                subtitle = tr("在工作区沙箱内自动执行命令与补丁，无需手动确认", "Execute commands and edits automatically without prompting"),
                selected = approvalPolicy == AskForApproval.Never,
                accent = p.warning,
                onClick = {
                    onSelectPolicy(AskForApproval.Never, ApprovalsReviewer.User)
                    onDismiss()
                },
            )

            if (permissionProfiles.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                SectionCaption(tr("服务端权限配置档（permissionProfile/list）", "Permission Profiles"))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(codexSquircle(14.dp))
                        .background(p.surface)
                        .border(0.5.dp, p.borderLight, codexSquircle(14.dp)),
                ) {
                    ProfileRow(
                        title = tr("默认配置档", "Default Profile"),
                        subtitle = tr("使用 config.toml 默认沙箱与权限", "Use default config.toml sandbox rules"),
                        selected = selectedPermissionProfile.isNullOrBlank(),
                        onClick = {
                            onSelectProfile(null)
                            onDismiss()
                        },
                    )
                    permissionProfiles.forEach { prof ->
                        HorizontalDivider(color = p.borderLight, thickness = 0.5.dp)
                        val cleanLabel = formatPermissionProfileLabel(prof.id)
                        ProfileRow(
                            title = cleanLabel,
                            subtitle = prof.description.orEmpty().ifBlank {
                                if (prof.allowed) tr("可用权限配置档", "Allowed permission profile")
                                else tr("受限配置档", "Restricted profile")
                            },
                            selected = selectedPermissionProfile == prof.id,
                            enabled = prof.allowed,
                            onClick = {
                                onSelectProfile(prof.id)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ComposerSlashCommandsSheet(
    commands: List<Pair<String, String>>,
    onPickCommand: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, commands) {
        val q = query.trim()
        if (q.isEmpty()) commands
        else commands.filter { it.first.contains(q, ignoreCase = true) || it.second.contains(q, ignoreCase = true) }
    }
    CodexDesktopSheet(
        title = tr("斜杠命令", "Slash Commands"),
        subtitle = tr("点按即刻执行或填入输入框", "Tap to execute or insert into composer"),
        icon = Lucide.Terminal,
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CodexSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = tr("筛选命令，例如 /review、/compact…", "Filter commands, e.g. /review, /compact…"),
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.first }) { (cmd, desc) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(12.dp))
                            .background(p.surface)
                            .border(0.5.dp, p.borderLight, codexSquircle(12.dp))
                            .clickable {
                                onDismiss()
                                onPickCommand(cmd)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = cmd.trim(),
                            style = CodexTabularMonoStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                            color = p.accent,
                        )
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

@Composable
internal fun ComposerFileMentionSheet(
    suggestions: List<FuzzyFileSearchResult>,
    onSearch: (String) -> Unit,
    onPickFile: (FuzzyFileSearchResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var query by remember { mutableStateOf("") }
    LaunchedEffect(query) { onSearch(query) }

    CodexDesktopSheet(
        title = tr("引用工作区文件 (@)", "Mention Workspace File (@)"),
        subtitle = tr("实时模糊检索（fuzzyFileSearch）", "Live workspace fuzzy search"),
        icon = Lucide.AtSign,
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CodexSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = tr("输入文件名或路径关键字…", "Type filename or path…"),
            )
            if (suggestions.isEmpty()) {
                Text(
                    text = tr("未找到匹配文件，试试输入更短的关键词。", "No matching files found. Try a shorter query."),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkMuted,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(suggestions, key = { "${it.root}/${it.path}" }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(p.surface)
                                .border(0.5.dp, p.borderLight, codexSquircle(12.dp))
                                .clickable {
                                    onDismiss()
                                    onPickFile(item)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Icon(Lucide.FileText, null, tint = p.accent, modifier = Modifier.size(15.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.fileName.ifBlank { item.path.substringAfterLast('/') },
                                    style = CodexTabularMonoStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                                    color = p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.path,
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                    color = p.inkMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
internal fun ComposerSkillPickerSheet(
    skills: List<SkillMetadata>,
    selectedSkillPaths: Set<String>,
    onToggleSkill: (SkillMetadata) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, skills) {
        val q = query.trim()
        if (q.isEmpty()) skills
        else skills.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.displayName.contains(q, ignoreCase = true) ||
                it.displayDescription.contains(q, ignoreCase = true)
        }
    }
    CodexDesktopSheet(
        title = tr("Codex 技能 (\$Skill)", "Codex Skills (\$Skill)"),
        subtitle = tr("点按附加或取消附加到本条消息", "Tap to attach or detach skills for this prompt"),
        icon = Lucide.Sparkles,
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CodexSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = tr("搜索技能名称或用途…", "Search skills…"),
            )
            if (filtered.isEmpty()) {
                Text(
                    text = tr("当前工作区暂无可用技能，可在「设置 → 扩展与生态」中添加目录。", "No skills available yet. Configure skill roots in Settings → Ecosystem."),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkMuted,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(filtered, key = { it.path.ifBlank { it.name } }) { skill ->
                        val selected = skill.path in selectedSkillPaths
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(12.dp))
                                .background(if (selected) p.accentSoft else p.surface)
                                .border(
                                    width = if (selected) 1.dp else 0.5.dp,
                                    color = if (selected) p.accent else p.borderLight,
                                    shape = codexSquircle(12.dp),
                                )
                                .clickable { onToggleSkill(skill) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$${skill.name}",
                                    style = CodexTabularMonoStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (selected) p.accent else p.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (skill.displayDescription.isNotBlank()) {
                                    Text(
                                        text = skill.displayDescription,
                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                        color = p.inkSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (selected) {
                                Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ComposerGoalEditorDialog(
    initialObjective: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initialObjective) { mutableStateOf(initialObjective) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("设定长期目标（Goal）", "Set Long-Running Goal")) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(tr("例如：完成全部单元测试并修复所有失败用例", "e.g. Fix all failing tests and verify CI")) },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = draft.isNotBlank(),
                onClick = { onSave(draft.trim()) },
            ) {
                Text(tr("保存目标", "Save Goal"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"))
            }
        },
    )
}

@Composable
internal fun ComposerEditQueuedDialog(
    initialText: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(initialText) { mutableStateOf(initialText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("编辑待发送消息", "Edit Queued Message")) },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                minLines = 2,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = draft.isNotBlank(),
                onClick = { onSave(draft.trim()) },
            ) {
                Text(tr("更新", "Update"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("取消", "Cancel"))
            }
        },
    )
}

@Composable
private fun SectionCaption(text: String) {
    val p = LocalCodexPalette.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.sp),
        color = p.inkMuted,
        modifier = Modifier.padding(horizontal = 2.dp),
    )
}

@Composable
private fun QuickToolCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(p.surface)
            .border(0.5.dp, p.borderLight, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(p.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = p.accent, modifier = Modifier.size(16.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = p.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WorkflowGridTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(12.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (active) p.accentSoft else p.surface)
            .border(
                width = if (active) 0.9.dp else 0.5.dp,
                color = if (active) p.accent.copy(alpha = 0.6f) else p.borderLight,
                shape = shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(codexSquircle(8.dp))
                .background(if (active) p.accent.copy(alpha = 0.16f) else p.surfaceWell),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                null,
                tint = when {
                    !enabled -> p.inkMuted.copy(alpha = 0.45f)
                    active -> p.accent
                    else -> p.inkSecondary
                },
                modifier = Modifier.size(14.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = if (enabled) (if (active) p.accent else p.ink) else p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = if (active) p.accent.copy(alpha = 0.85f) else p.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PermissionModeOption(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) accent.copy(alpha = if (p.isDark) 0.16f else 0.10f) else p.surface)
            .border(if (selected) 1.dp else 0.5.dp, if (selected) accent else p.borderLight, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (selected) accent.copy(alpha = 0.18f) else p.surfaceWell),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = if (selected) accent else p.inkSecondary, modifier = Modifier.size(16.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp),
                color = p.ink,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = p.inkSecondary,
            )
        }
        if (selected) {
            Icon(Lucide.Check, null, tint = accent, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
private fun ProfileRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = CodexTabularMonoStyle.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                color = if (selected) p.accent else if (enabled) p.ink else p.inkMuted,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = p.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(16.dp))
        }
    }
}
