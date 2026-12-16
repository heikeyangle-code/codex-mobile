package app.codex.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.codex.core.i18n.tr
import app.codex.protocol.CodexSessionState
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.FormActionChip
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexExpressiveRow
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveSheet
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Paperclip
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2

/**
 * Pure, focused Attachment & Context Picker Sheet (replaces the old bloated `+` mega-menu).
 *
 * Strictly scoped to attaching context into the current prompt or active thread:
 *  - Tab 0: Photos & @ Workspace Files (streaming `fuzzyFileSearch/sessionStart|Update|Stop`)
 *  - Tab 1: $ Skills
 *  - Tab 2: Persistent Thread Attachments (`thread/attachment/add|list|remove` & `thread/attachmentOwner/list`)
 */
@Composable
internal fun CodexAttachPickerSheet(
    initialTab: Int = 0,
    session: CodexSessionState,
    chatUi: CodexChatController.ChatUiState,
    controller: CodexChatController,
    onPickPhoto: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var tab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var fileQuery by remember { mutableStateOf("") }
    var attachPathDraft by remember { mutableStateOf("") }
    var attachNoteDraft by remember { mutableStateOf("") }
    var attachmentOwners by remember { mutableStateOf<List<String>>(emptyList()) }

    val cwd = session.activeCwd ?: "/root/projects/default"

    // Start & cleanly stop upstream streaming Fuzzy File Search session
    DisposableEffect(cwd) {
        controller.startFuzzySearchSession(listOf(cwd))
        onDispose { controller.stopFuzzySearchSession() }
    }

    LaunchedEffect(tab) {
        when (tab) {
            0 -> controller.searchFilesForMention(ctx, fileQuery)
            1 -> controller.loadSkillsForComposer(ctx)
            2 -> {
                controller.loadThreadAttachments()
                controller.listAttachmentOwners { attachmentOwners = it }
            }
        }
    }

    LaunchedEffect(fileQuery) {
        controller.updateFuzzySearchSession(fileQuery)
        controller.searchFilesForMention(ctx, fileQuery)
    }

    val mergedFiles = remember(session.fuzzySearchMatches, chatUi.fileSuggestions) {
        if (session.fuzzySearchMatches.isNotEmpty()) session.fuzzySearchMatches else chatUi.fileSuggestions
    }

    CodexExpressiveSheet(
        title = tr("附加内容", "Attach Context"),
        subtitle = tr("图片、工作区文件、技能与线程附件", "Images, workspace files, skills & thread attachments"),
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f),
        ) {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                CodexExpressiveSegmentBar(
                    labels = listOf(
                        tr("图片与文件", "Media & Files"),
                        tr("技能 ($)", "Skills ($)"),
                        tr("线程附件", "Thread Files"),
                    ),
                    selectedIndex = tab,
                    onSelect = { tab = it },
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (tab) {
                    0 -> {
                        item(key = "pick_photo") {
                            CodexExpressiveCard {
                                CodexExpressiveRow(
                                    icon = Lucide.Image,
                                    iconTint = p.accent,
                                    title = tr("从相册选择图片", "Choose Photo from Gallery"),
                                    subtitle = tr("附加截图或设计稿给 Codex 分析", "Attach screenshots or mockups for Codex"),
                                    onClick = {
                                        onDismiss()
                                        onPickPhoto()
                                    },
                                )
                            }
                        }

                        item(key = "file_search_input") {
                            CodexSectionTitle(tr("引用工作区文件 (@)", "Mention Workspace File (@)"))
                            Spacer(Modifier.height(4.dp))
                            CodexInsetField(
                                value = fileQuery,
                                onValueChange = { fileQuery = it },
                                placeholder = tr("输入文件名模糊检索…", "Fuzzy search workspace files…"),
                                clearable = true,
                            )
                        }

                        if (mergedFiles.isEmpty()) {
                            item(key = "no_files") {
                                Text(
                                    text = tr("未找到匹配的工作区文件", "No matching workspace files"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                )
                            }
                        } else {
                            item(key = "files_list") {
                                CodexExpressiveCard {
                                    Column {
                                        mergedFiles.take(24).forEachIndexed { idx, f ->
                                            if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                            val name = f.fileName.ifBlank { f.path.substringAfterLast('/') }
                                            val alreadyAdded = chatUi.mentionedFiles.any { it.second == f.path }
                                            CodexExpressiveRow(
                                                icon = Lucide.FileCode2,
                                                iconTint = if (alreadyAdded) p.accent else p.inkSecondary,
                                                title = name,
                                                subtitle = f.path,
                                                trailing = {
                                                    if (alreadyAdded) {
                                                        Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(16.dp))
                                                    }
                                                },
                                                onClick = {
                                                    controller.addMentionedFile(name, f.path)
                                                    onDismiss()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    1 -> {
                        val selectedPaths = chatUi.selectedSkills.map { it.path }.toSet()
                        if (chatUi.availableSkills.isEmpty()) {
                            item(key = "no_skills") {
                                CodexExpressiveCard {
                                    Text(
                                        text = tr("当前工作区暂无可用技能，可在生态中心安装或启用。", "No enabled skills found. Manage skills in Ecosystem."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        } else {
                            item(key = "skills_card") {
                                CodexExpressiveCard {
                                    Column {
                                        chatUi.availableSkills.forEachIndexed { idx, skill ->
                                            if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                            val sel = skill.path in selectedPaths
                                            CodexExpressiveRow(
                                                icon = Lucide.Sparkles,
                                                iconTint = if (sel) p.accent else p.inkSecondary,
                                                title = "$${skill.name}",
                                                subtitle = skill.shortDescription ?: skill.description.ifBlank { skill.path },
                                                trailing = {
                                                    if (sel) {
                                                        Icon(Lucide.Check, null, tint = p.accent, modifier = Modifier.size(16.dp))
                                                    }
                                                },
                                                onClick = { controller.toggleSkillAttachment(skill) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        item(key = "add_thread_attach") {
                            CodexExpressiveCard {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CodexInsetField(
                                        value = attachPathDraft,
                                        onValueChange = { attachPathDraft = it },
                                        placeholder = tr("附件标题（如 API 规范或约束）…", "Attachment title (e.g. API spec or rule)…"),
                                        monospace = false,
                                        clearable = true,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CodexInsetField(
                                            value = attachNoteDraft,
                                            onValueChange = { attachNoteDraft = it },
                                            placeholder = tr("附件内容或路径（可选）…", "Content or path (optional)…"),
                                            monospace = false,
                                            clearable = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                        FormActionChip(
                                            label = tr("附加", "Attach"),
                                            accent = true,
                                            enabled = attachPathDraft.isNotBlank() && session.activeThreadId != null,
                                            onClick = {
                                                controller.addThreadAttachment(attachPathDraft.trim(), attachNoteDraft.trim())
                                                attachPathDraft = ""
                                                attachNoteDraft = ""
                                            },
                                        )
                                    }
                                    if (attachmentOwners.isNotEmpty()) {
                                        Text(
                                            text = tr("附件归属线程数：${attachmentOwners.size}", "Attachment owners: ${attachmentOwners.size}"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkMuted,
                                        )
                                    }
                                }
                            }
                        }

                        if (chatUi.threadAttachments.isEmpty()) {
                            item(key = "empty_thread_att") {
                                Text(
                                    text = tr("当前线程尚未附加持久文件。", "No persistent attachments on this thread."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                    modifier = Modifier.padding(horizontal = 4.dp),
                                )
                            }
                        } else {
                            items(chatUi.threadAttachments, key = { it.identityKey.ifBlank { it.hashCode().toString() } }) { att ->
                                CodexExpressiveCard {
                                    CodexExpressiveRow(
                                        icon = Lucide.Paperclip,
                                        iconTint = p.accent,
                                        title = att.identityKey.ifBlank { att.attachmentType },
                                        subtitle = att.payload.toString().take(90),
                                        trailing = {
                                            Icon(
                                                imageVector = Lucide.Trash2,
                                                contentDescription = tr("移除", "Remove"),
                                                tint = p.danger,
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clickable { controller.removeThreadAttachment(att) },
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
