package app.codex.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.protocol.ConfigEdit
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.models.TagPill
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexExpressiveSheet
import app.codex.ui.theme.CodexExpressiveTokens
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Page C: Named Config Profiles (`profile` / `[profiles.<name>]`), Global Developer Instructions,
 * Review Model Override, Project Root Markers / Fallback Docs, File Opener & External Notify Command.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfilesInstructionsSettingsPage(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val cfg = eco.config

    var devInstrDraft by remember(cfg.developerInstructions) { mutableStateOf(cfg.developerInstructions) }
    var reviewModelDraft by remember(cfg.reviewModel) { mutableStateOf(cfg.reviewModel) }
    var docFallbacksDraft by remember(cfg.projectDocFallbackFilenames) {
        mutableStateOf(cfg.projectDocFallbackFilenames.joinToString(", "))
    }
    var rootMarkersDraft by remember(cfg.projectRootMarkers) {
        mutableStateOf(cfg.projectRootMarkers.joinToString(", "))
    }
    var notifyCmdDraft by remember(cfg.notifyCommand) {
        mutableStateOf(cfg.notifyCommand.joinToString(" "))
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = CodexExpressiveTokens.PageHorizontal,
            end = CodexExpressiveTokens.PageHorizontal,
            top = 8.dp,
            bottom = 36.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Named Config Profiles
        item(key = "pi_profiles_hdr") {
            CodexSectionTitle(tr("配置方案切换 (profile / [profiles])", "Config Profiles"))
        }
        item(key = "pi_profiles_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.Layers, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = tr("当前启用方案：${cfg.activeProfile.ifBlank { tr("默认（顶层配置）", "Default (root)") }}", "Active profile: ${cfg.activeProfile.ifBlank { "Default" }}"),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = p.ink,
                        )
                    }
                    if (cfg.profiles.isEmpty()) {
                        Text(
                            text = tr(
                                "尚未在 config.toml 中定义命名 [profiles.<name>]。可在「存储、诊断与 config.toml」中定义多套模型与安全预设后在此一键切换。",
                                "No named [profiles.<name>] defined in config.toml yet. Add profiles in config.toml to switch between presets with one tap here.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            CodexChip(
                                text = tr("默认配置", "Default"),
                                selected = cfg.activeProfile.isBlank(),
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx, "profile", JsonNull,
                                        tr("已切换回默认顶层配置", "Switched to default root config"),
                                    )
                                },
                            )
                            cfg.profiles.values.forEach { prof ->
                                CodexChip(
                                    text = prof.name,
                                    selected = cfg.activeProfile == prof.name,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx, "profile", JsonPrimitive(prof.name),
                                            tr("已切换到配置方案：${prof.name}", "Switched to profile: ${prof.name}"),
                                        )
                                    },
                                )
                            }
                        }
                        cfg.profiles[cfg.activeProfile]?.let { active ->
                            val details = listOfNotNull(
                                active.model.takeIf { it.isNotBlank() }?.let { "model: $it" },
                                active.modelProvider.takeIf { it.isNotBlank() }?.let { "provider: $it" },
                                active.approvalPolicy.takeIf { it.isNotBlank() }?.let { "approval: $it" },
                                active.sandboxMode.takeIf { it.isNotBlank() }?.let { "sandbox: $it" },
                                active.reasoningEffort.takeIf { it.isNotBlank() }?.let { "effort: $it" },
                            ).joinToString(" · ")
                            if (details.isNotBlank()) {
                                Text(details, style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.inkMuted)
                            }
                        }
                    }
                }
            }
        }

        // 2. Global Developer Instructions & Review Model
        item(key = "pi_instr_hdr") {
            CodexSectionTitle(tr("全局开发指令与代码审查模型", "Developer Instructions & Review Model"))
        }
        item(key = "pi_instr_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.FileText, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = tr("全局开发者指令 (developer_instructions)", "Developer Instructions"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                    }
                    CodexInsetField(
                        value = devInstrDraft,
                        onValueChange = { devInstrDraft = it },
                        placeholder = tr("以 developer 角色附加到每轮对话的全局偏好与规范…", "Global developer-role instructions injected into every turn…"),
                        singleLine = false,
                        minHeight = 96.dp,
                    )
                    Text(
                        text = tr("代码审查专用模型 (review_model，留空跟随主模型)", "Code Review Model Override (review_model)"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    CodexInsetField(
                        value = reviewModelDraft,
                        onValueChange = { reviewModelDraft = it },
                        placeholder = tr("例如：gpt-5.4 或留空跟随当前模型", "e.g. gpt-5.4 or leave empty"),
                        singleLine = true,
                        monospace = true,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        SecondaryAction(
                            text = tr("清空", "Clear"),
                            onClick = {
                                devInstrDraft = ""
                                reviewModelDraft = ""
                                ecoController.writeConfigSettingsBatch(
                                    ctx,
                                    listOf(
                                        ConfigEdit("developer_instructions", JsonNull),
                                        ConfigEdit("review_model", JsonNull),
                                    ),
                                    tr("全局指令与审查模型已重置", "Instructions & review model cleared"),
                                )
                            },
                        )
                        PrimaryAction(
                            text = tr("保存指令", "Save"),
                            onClick = {
                                val di = devInstrDraft.trim()
                                val rm = reviewModelDraft.trim()
                                ecoController.writeConfigSettingsBatch(
                                    ctx,
                                    listOf(
                                        ConfigEdit("developer_instructions", if (di.isNotEmpty()) JsonPrimitive(di) else JsonNull),
                                        ConfigEdit("review_model", if (rm.isNotEmpty()) JsonPrimitive(rm) else JsonNull),
                                    ),
                                    tr("全局指令与审查模型已保存", "Instructions & review model saved"),
                                )
                            },
                        )
                    }
                }
            }
        }

        // 3. Project Discovery, File Opener & External Notify Command
        item(key = "pi_proj_hdr") {
            CodexSectionTitle(tr("项目识别、引用跳转与外部通知", "Project Discovery, Citations & Notifications"))
        }
        item(key = "pi_proj_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = tr("AGENTS.md 回退文档名 (project_doc_fallback_filenames)", "Fallback Project Doc Filenames"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    CodexInsetField(
                        value = docFallbacksDraft,
                        onValueChange = { docFallbacksDraft = it },
                        placeholder = "CLAUDE.md, README.md",
                        singleLine = true,
                        monospace = true,
                    )
                    Text(
                        text = tr("项目根目录标识 (project_root_markers，默认 .git)", "Project Root Markers"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    CodexInsetField(
                        value = rootMarkersDraft,
                        onValueChange = { rootMarkersDraft = it },
                        placeholder = ".git, package.json, settings.gradle.kts",
                        singleLine = true,
                        monospace = true,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.Bell, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = tr("完成外部通知命令 (notify)", "External Notify Command (notify)"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                    }
                    CodexInsetField(
                        value = notifyCmdDraft,
                        onValueChange = { notifyCmdDraft = it },
                        placeholder = tr("留空关闭；例如：/root/notify.sh", "Empty = off; e.g. /root/notify.sh"),
                        singleLine = true,
                        monospace = true,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        PrimaryAction(
                            text = tr("保存项目与通知设置", "Save Project & Notify"),
                            onClick = {
                                val fallbacks = parseCsvList(docFallbacksDraft)
                                val markers = parseCsvList(rootMarkersDraft)
                                val notifyArgs = splitShellArgs(notifyCmdDraft)
                                ecoController.writeConfigSettingsBatch(
                                    ctx,
                                    listOf(
                                        ConfigEdit("project_doc_fallback_filenames", JsonArray(fallbacks.map { JsonPrimitive(it) })),
                                        ConfigEdit(
                                            "project_root_markers",
                                            if (markers.isEmpty()) JsonNull else JsonArray(markers.map { JsonPrimitive(it) }),
                                        ),
                                        ConfigEdit(
                                            "notify",
                                            if (notifyArgs.isEmpty()) JsonNull else JsonArray(notifyArgs.map { JsonPrimitive(it) }),
                                        ),
                                    ),
                                    tr("项目识别与通知设置已保存", "Project discovery & notify settings saved"),
                                )
                            },
                        )
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Text(
                        text = tr("文件引用 URI 协议 (file_opener)", "Citation File Opener"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("none", "vscode", "vscode-insiders", "cursor", "windsurf").forEach { opener ->
                            CodexChip(
                                text = opener,
                                selected = cfg.fileOpener == opener,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx, "file_opener", JsonPrimitive(opener),
                                        tr("文件协议已设为 $opener", "File opener set to $opener"),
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

/**
 * Page D: Resources, Storage, Diagnostics, Privacy, Feedback & Atomic `config.toml` Editor.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResourcesStorageSettingsPage(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val cfg = eco.config
    val st = eco.storage

    var showConfigEditor by remember { mutableStateOf(false) }
    var configDraft by remember(eco.configTomlContent) { mutableStateOf(eco.configTomlContent) }
    var showFeedbackSheet by remember { mutableStateOf(false) }
    var feedbackClass by remember { mutableStateOf("bug") }
    var feedbackReason by remember { mutableStateOf("") }
    var feedbackIncludeLogs by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = CodexExpressiveTokens.PageHorizontal,
            end = CodexExpressiveTokens.PageHorizontal,
            top = 8.dp,
            bottom = 36.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Storage Breakdown & Safe Cache Cleanup
        item(key = "rs_storage_hdr") {
            CodexSectionTitle(
                title = tr("本地存储与缓存管理", "Local Storage & Cache"),
                trailing = { TagPill(formatByteSize(st.totalBytes), tone = p.accent) },
            )
        }
        item(key = "rs_storage_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.HardDrive, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = tr("实时扫描运行环境、会话数据、工作区与可清理缓存", "Live breakdown of runtime, Codex state, projects, and safe caches"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkSecondary,
                        )
                    }
                    val total = st.totalBytes.coerceAtLeast(1L).toFloat()
                    val runtimeFrac = (st.runtimeBytes / total).coerceAtLeast(0.04f)
                    val codexFrac = (st.codexHomeBytes / total).coerceAtLeast(0.04f)
                    val projectsFrac = (st.projectsBytes / total).coerceAtLeast(0.04f)
                    val cacheFrac = (st.cacheBytes / total).coerceAtLeast(0.04f)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(p.surfaceWell),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(Modifier.weight(runtimeFrac).height(8.dp).background(p.accent))
                        Box(Modifier.weight(codexFrac).height(8.dp).background(p.info))
                        Box(Modifier.weight(projectsFrac).height(8.dp).background(p.success))
                        Box(Modifier.weight(cacheFrac).height(8.dp).background(p.warning))
                    }
                    StorageLegendRow(tr("双系统运行环境 (Rootfs / Termux)", "Runtime (Rootfs / Termux)"), formatByteSize(st.runtimeBytes), p.accent)
                    StorageLegendRow(tr("Codex 会话、状态库与配置 (~/.codex)", "Codex Sessions & State (~/.codex)"), formatByteSize(st.codexHomeBytes), p.info)
                    StorageLegendRow(tr("本地项目代码工作区", "Projects Workspace"), formatByteSize(st.projectsBytes), p.success)
                    StorageLegendRow(tr("可安全清理缓存与旧日志", "Safe Cache & Rotated Logs"), formatByteSize(st.cacheBytes), p.warning)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryAction(
                            text = tr("清理安全缓存", "Clear Cache"),
                            modifier = Modifier.weight(1f),
                            onClick = { ecoController.clearSafeCaches(ctx) },
                        )
                        SecondaryAction(
                            text = tr("压缩会话日志", "Compress Rollouts"),
                            modifier = Modifier.weight(1f),
                            onClick = { ecoController.compressRollout(ctx) },
                        )
                    }
                }
            }
        }

        // 2. Runtime Resource Limits & Diagnostics
        item(key = "rs_limits_hdr") {
            CodexSectionTitle(
                title = tr("内存回收与文档读取预算", "Memory Lifecycle & Doc Budgets"),
                trailing = {
                    FormActionChip(
                        label = tr("刷新诊断", "Diagnostics"),
                        icon = Lucide.Activity,
                        onClick = { ecoController.refreshDiagnostics() },
                    )
                },
            )
        }
        item(key = "rs_limits_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    eco.diagnostics?.let { diag ->
                        val rssMb = diag.residentMemoryBytes?.let { it / (1024L * 1024L) }
                        val footMb = diag.physicalFootprintBytes?.let { it / (1024L * 1024L) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(codexSquircle(10.dp))
                                .background(p.surfaceWell)
                                .border(0.5.dp, p.borderLight, codexSquircle(10.dp))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Lucide.Cpu, null, tint = p.accent, modifier = Modifier.size(14.dp))
                                Text(
                                    text = buildString {
                                        append("PID ${diag.pid}")
                                        if (rssMb != null) append(" · RSS ${rssMb}MB")
                                        if (footMb != null) append(" · Foot ${footMb}MB")
                                    },
                                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                    color = p.inkSecondary,
                                )
                            }
                            Text(
                                text = "${diag.gauges.size} gauges",
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.inkMuted,
                            )
                        }
                    }
                    Text(
                        text = tr("空闲线程内存自动卸载延迟 (thread_unload_delay_secs)", "Idle Thread Unload Delay"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    val unloadOpts: List<Pair<Long?, String>> = listOf(
                        null to tr("默认", "Default"),
                        60L to "1m",
                        300L to "5m",
                        900L to "15m",
                        1800L to "30m",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        unloadOpts.forEach { (secs, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.threadUnloadDelaySecs == secs,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "thread_unload_delay_secs",
                                        if (secs == null) JsonNull else JsonPrimitive(secs),
                                        tr("线程卸载延迟已设为 $label", "Unload delay set to $label"),
                                    )
                                },
                            )
                        }
                    }

                    Text(
                        text = tr("AGENTS.md 项目文档最大读取体积 (project_doc_max_bytes)", "AGENTS.md Max Read Size"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    val docSizes: List<Pair<Long?, String>> = listOf(
                        null to tr("默认 (32KB)", "Default (32KB)"),
                        32_768L to "32 KB",
                        65_536L to "64 KB",
                        131_072L to "128 KB",
                        262_144L to "256 KB",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        docSizes.forEach { (bytes, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.projectDocMaxBytes == bytes,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "project_doc_max_bytes",
                                        if (bytes == null) JsonNull else JsonPrimitive(bytes),
                                        tr("项目文档上限已设为 $label", "Project doc limit set to $label"),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // 3. Privacy, Telemetry & Startup
        item(key = "rs_privacy_hdr") {
            CodexSectionTitle(tr("隐私、遥测与启动行为", "Privacy, Telemetry & Startup"))
        }
        item(key = "rs_privacy_card") {
            CodexExpressiveCard {
                Column {
                    ModelsToggleRow(
                        title = tr("产品分析遥测 (analytics.enabled)", "Analytics Telemetry"),
                        supporting = tr("关闭后不再向 OpenAI 发送产品使用分析事件", "Disable OpenAI product analytics events"),
                        checked = cfg.analyticsEnabled,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "analytics.enabled", JsonPrimitive(it),
                                tr("分析遥测设置已更新", "Analytics preference updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("允许云端反馈收集 (feedback.enabled)", "Feedback Collection"),
                        supporting = tr("关闭后禁止后台反馈上传（本地导出诊断包仍可用）", "Disable background feedback uploads"),
                        checked = cfg.feedbackEnabled,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "feedback.enabled", JsonPrimitive(it),
                                tr("反馈收集设置已更新", "Feedback preference updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("启动时检查更新", "Check for Updates on Startup"),
                        supporting = "check_for_update_on_startup",
                        checked = cfg.checkForUpdateOnStartup,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "check_for_update_on_startup", JsonPrimitive(it),
                                tr("启动更新检查已更新", "Startup update check updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("静默实验特性警告", "Suppress Unstable Feature Warnings"),
                        supporting = "suppress_unstable_features_warning",
                        checked = cfg.suppressUnstableWarning,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "suppress_unstable_features_warning", JsonPrimitive(it),
                                tr("实验警告提示设置已更新", "Unstable warning setting updated"),
                            )
                        },
                    )
                }
            }
        }

        // 4. Diagnostics Feedback & Raw config.toml
        item(key = "rs_config_hdr") {
            CodexSectionTitle(tr("诊断反馈与原始 config.toml", "Diagnostics & Raw config.toml"))
        }
        item(key = "rs_config_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = eco.configTomlPath.ifBlank { "~/.codex/config.toml" },
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PrimaryAction(
                            text = tr("编辑 config.toml", "Edit config.toml"),
                            modifier = Modifier.weight(1.1f),
                            onClick = {
                                configDraft = eco.configTomlContent
                                showConfigEditor = true
                            },
                        )
                        SecondaryAction(
                            text = tr("反馈 / 诊断包", "Feedback"),
                            modifier = Modifier.weight(0.9f),
                            onClick = { showFeedbackSheet = true },
                        )
                    }
                }
            }
        }
    }

    if (showConfigEditor) {
        CodexExpressiveSheet(
            title = "~/.codex/config.toml",
            subtitle = tr("保存后原子写入磁盘并自动重载 MCP 与配置", "Atomically writes to disk & reloads config + MCP"),
            onDismiss = { showConfigEditor = false },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CodexInsetField(
                    value = configDraft,
                    onValueChange = { configDraft = it },
                    placeholder = "model = \"...\"",
                    singleLine = false,
                    minHeight = 240.dp,
                    monospace = true,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryAction(
                        text = tr("取消", "Cancel"),
                        modifier = Modifier.weight(1f),
                        onClick = { showConfigEditor = false },
                    )
                    PrimaryAction(
                        text = tr("保存并重载", "Save & Reload"),
                        modifier = Modifier.weight(1.2f),
                        onClick = {
                            ecoController.saveConfigToml(ctx, configDraft)
                            showConfigEditor = false
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    if (showFeedbackSheet) {
        CodexExpressiveSheet(
            title = tr("反馈与诊断报告", "Feedback & Diagnostics"),
            subtitle = "feedback/upload · feedback/save",
            onDismiss = { showFeedbackSheet = false },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "bug" to tr("缺陷 Bug", "Bug"),
                        "bad_result" to tr("输出不佳", "Bad Result"),
                        "good_result" to tr("效果很好", "Good Result"),
                        "other" to tr("其他", "Other"),
                    ).forEach { (id, label) ->
                        CodexChip(
                            text = label,
                            selected = feedbackClass == id,
                            onClick = { feedbackClass = id },
                        )
                    }
                }
                CodexInsetField(
                    value = feedbackReason,
                    onValueChange = { feedbackReason = it },
                    placeholder = tr("补充说明问题或建议…", "Describe what happened…"),
                    singleLine = false,
                    minHeight = 84.dp,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { feedbackIncludeLogs = !feedbackIncludeLogs },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(tr("附带当前会话日志", "Include session logs"), style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                    TagPill(
                        text = if (feedbackIncludeLogs) tr("包含", "Included") else tr("不含", "Excluded"),
                        tone = if (feedbackIncludeLogs) p.accent else null,
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryAction(
                        text = tr("本地保存", "Save Local"),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            ecoController.saveFeedbackLocally(ctx, feedbackClass, feedbackReason, feedbackIncludeLogs)
                            showFeedbackSheet = false
                        },
                    )
                    PrimaryAction(
                        text = tr("上传反馈", "Upload"),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            ecoController.uploadFeedback(feedbackClass, feedbackReason, feedbackIncludeLogs)
                            showFeedbackSheet = false
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun StorageLegendRow(label: String, sizeText: String, dotColor: Color) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = p.inkSecondary,
            )
        }
        Text(
            text = sizeText,
            style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
            color = p.ink,
        )
    }
}
