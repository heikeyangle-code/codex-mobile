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
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSegmentedTrack
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.ModelsCard
import app.codex.ui.models.ModelsCardPadding
import app.codex.ui.models.ModelsDivider
import app.codex.ui.models.ModelsSectionLabel
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.models.TagPill
import app.codex.ui.chat.CodexDesktopDialog
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Wrench
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Page A: Tools, Sandbox & Security (`approval_policy`, `approvals_reviewer`, `sandbox_mode`,
 * `sandbox_workspace_write.network_access`, `web_search`, `allow_login_shell`,
 * `background_terminal_max_timeout`). Zero hand-filled forms — pure tactile switches & chips.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolsSecuritySettingsPage(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val cfg = eco.config

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 0. Active Organization / Config Requirements (configRequirements/read)
        val reqEntries = (eco.configRequirements?.get("requirements") as? kotlinx.serialization.json.JsonObject
            ?: eco.configRequirements)
            ?.entries
            ?.filter { it.value.toString() != "null" && it.value.toString() != "{}" && it.value.toString() != "[]" }
            .orEmpty()
        if (reqEntries.isNotEmpty()) {
            item(key = "ts_requirements_hdr") {
                ModelsSectionLabel(tr("组织与环境策略约束", "Organization Policy Requirements"))
            }
            item(key = "ts_requirements_card") {
                ModelsCard {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        reqEntries.take(8).forEach { (k, v) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(k, style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                                Text(
                                    text = v.toString().trim('"').take(48),
                                    style = CodexTabularMonoStyle,
                                    color = p.warning,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 1. Approval Policy & Reviewer
        item(key = "ts_approval_hdr") {
            ModelsSectionLabel(tr("命令审批与安全护航", "Command Approvals & Review"))
        }
        item(key = "ts_approval_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.ShieldCheck, null, tint = p.accent, modifier = Modifier.size(15.dp))
                        Text(
                            text = tr("执行 Shell 与高风险工具前的审批策略", "When Codex asks permission before running commands"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkSecondary,
                        )
                    }
                    val approvalOptions = listOf("on-request", "never")
                    CodexSegmentedTrack(
                        options = listOf(
                            tr("按需审批", "On Request"),
                            tr("自动放行", "Never Ask"),
                        ),
                        selectedIndex = approvalOptions.indexOf(cfg.approvalPolicy).coerceAtLeast(0),
                        onSelect = { idx ->
                            val target = approvalOptions[idx]
                            ecoController.writeConfigSetting(
                                context = ctx,
                                keyPath = "approval_policy",
                                value = JsonPrimitive(target),
                                successLabel = tr("审批策略已更新为 $target", "Approval policy set to $target"),
                            )
                        },
                    )
                    ModelsDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = tr("审批升级处理人 (approvals_reviewer)", "Escalated Approval Reviewer"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        Text(
                            text = tr(
                                "选择由你手动审批，还是由 Codex 护航审查代理按风险自动裁决",
                                "Route escalated approvals to you manually or to Codex Auto-Review",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                        )
                        CodexSegmentedTrack(
                            options = listOf(
                                tr("人工审批", "Manual (User)"),
                                tr("AI 自动护航审查", "Auto Review"),
                            ),
                            selectedIndex = if (cfg.approvalsReviewer == "auto_review") 1 else 0,
                            onSelect = { idx ->
                                val target = if (idx == 1) "auto_review" else "user"
                                ecoController.writeConfigSetting(
                                    context = ctx,
                                    keyPath = "approvals_reviewer",
                                    value = JsonPrimitive(target),
                                    successLabel = tr("审批人已切换为 $target", "Approvals reviewer set to $target"),
                                )
                            },
                        )
                    }
                }
            }
        }

        // 2. Sandbox Mode & Network Access
        item(key = "ts_sandbox_hdr") {
            ModelsSectionLabel(tr("沙箱隔离与网络权限", "Sandbox Isolation & Network"))
        }
        item(key = "ts_sandbox_card") {
            ModelsCard {
                Column {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Shield, null, tint = p.info, modifier = Modifier.size(15.dp))
                            Text(
                                text = tr("控制 Codex 对文件系统的默认写入权限", "Default filesystem write boundary for shell tools"),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkSecondary,
                            )
                        }
                        val sandboxModes = listOf("read-only", "workspace-write", "danger-full-access")
                        CodexSegmentedTrack(
                            options = listOf(
                                tr("只读模式", "Read-Only"),
                                tr("工作区可写", "Workspace"),
                                tr("完全访问", "Full Access"),
                            ),
                            selectedIndex = sandboxModes.indexOf(cfg.sandboxMode).coerceAtLeast(1),
                            onSelect = { idx ->
                                val target = sandboxModes[idx]
                                ecoController.writeConfigSetting(
                                    context = ctx,
                                    keyPath = "sandbox_mode",
                                    value = JsonPrimitive(target),
                                    successLabel = tr("沙箱模式已切换为 $target", "Sandbox mode set to $target"),
                                )
                            },
                        )
                    }
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("工作区沙箱允许联网", "Allow Network in Workspace Sandbox"),
                        supporting = tr(
                            "开启后 workspace-write 沙箱内可执行 git push、npm/pip 安装与网络请求",
                            "Permit outbound network access (git, npm, pip, curl) in workspace-write mode",
                        ),
                        checked = cfg.sandboxNetworkAccess,
                        onCheckedChange = { checked ->
                            ecoController.writeConfigSetting(
                                context = ctx,
                                keyPath = "sandbox_workspace_write.network_access",
                                value = JsonPrimitive(checked),
                                successLabel = if (checked) tr("已允许工作区沙箱联网", "Sandbox network enabled")
                                else tr("已关闭工作区沙箱联网", "Sandbox network disabled"),
                            )
                        },
                    )
                }
            }
        }

        // 3. Built-in Tools: Web Search & Shell
        item(key = "ts_tools_hdr") {
            ModelsSectionLabel(tr("联网搜索与终端工具", "Web Search & Shell Tools"))
        }
        item(key = "ts_tools_card") {
            ModelsCard {
                Column {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Globe, null, tint = p.accent, modifier = Modifier.size(15.dp))
                            Text(
                                text = tr("内置联网搜索模式 (web_search)", "Built-in Web Search Mode"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        val wsOptions = listOf(
                            "disabled" to tr("关闭", "Disabled"),
                            "cached" to tr("缓存搜索", "Cached"),
                            "indexed" to tr("索引搜索", "Indexed"),
                            "live" to tr("实时联网", "Live"),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            wsOptions.forEach { (id, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.webSearch == id,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            context = ctx,
                                            keyPath = "web_search",
                                            value = JsonPrimitive(id),
                                            successLabel = tr("联网搜索已设为：$label", "Web search set to $label"),
                                        )
                                    },
                                )
                            }
                        }
                    }
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("允许登录 Shell 环境 (allow_login_shell)", "Allow Login Shell"),
                        supporting = tr(
                            "加载用户 Shell 配置文件（~/.bashrc / PATH）以识别已安装工具链",
                            "Load login shell profile (~/.bashrc, PATH) when running commands",
                        ),
                        checked = cfg.allowLoginShell,
                        onCheckedChange = { checked ->
                            ecoController.writeConfigSetting(
                                context = ctx,
                                keyPath = "allow_login_shell",
                                value = JsonPrimitive(checked),
                                successLabel = if (checked) tr("已开启登录 Shell", "Login shell enabled")
                                else tr("已关闭登录 Shell", "Login shell disabled"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("Code Mode 多工具编排 (exec / wait)", "Code Mode (V8 exec / wait)"),
                        supporting = tr(
                            "启用官方 V8 隔离宿主，将多步工具调用合并为 JS 脚本执行；默认仅特定旗舰模型自动开启",
                            "Run multi-step tool calls inside Codex's official V8 isolate host (exec / wait)",
                        ),
                        checked = cfg.codeModeEnabled,
                        onCheckedChange = { checked ->
                            ecoController.setCodeModeEnabled(ctx, checked)
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Terminal, null, tint = p.inkSecondary, modifier = Modifier.size(15.dp))
                            Text(
                                text = tr("后台终端单次等待超时", "Background Terminal Wait Timeout"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        val timeouts: List<Pair<Long?, String>> = listOf(
                            null to tr("默认", "Default"),
                            15_000L to "15s",
                            30_000L to "30s",
                            60_000L to "60s",
                            120_000L to "120s",
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            timeouts.forEach { (ms, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.backgroundTerminalMaxTimeoutMs == ms,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            context = ctx,
                                            keyPath = "background_terminal_max_timeout",
                                            value = if (ms == null) JsonNull else JsonPrimitive(ms),
                                            successLabel = tr("终端超时已设为 $label", "Terminal timeout set to $label"),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Multi-Agent Concurrency & Nesting Depth (`agents.max_threads`, `agents.max_depth`)
        item(key = "ts_agents_hdr") {
            ModelsSectionLabel(tr("多代理并发与深度限制", "Multi-Agent Concurrency & Depth"))
        }
        item(key = "ts_agents_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.Bot, null, tint = p.info, modifier = Modifier.size(15.dp))
                        Text(
                            text = tr("最大并行子代理数 (agents.max_threads)", "Max Parallel Subagents"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                    }
                    val threadLimits: List<Pair<Int?, String>> = listOf(
                        null to tr("默认", "Default"),
                        2 to "2",
                        4 to "4",
                        6 to "6",
                        8 to "8",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        threadLimits.forEach { (limit, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.agentMaxThreads == limit,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        context = ctx,
                                        keyPath = "agents.max_threads",
                                        value = if (limit == null) JsonNull else JsonPrimitive(limit),
                                        successLabel = tr("子代理并发上限已设为 $label", "Max subagent threads set to $label"),
                                    )
                                },
                            )
                        }
                    }
                    ModelsDivider()
                    Text(
                        text = tr("子代理最大嵌套层级 (agents.max_depth)", "Max Subagent Nesting Depth"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkMuted,
                    )
                    val depthLimits: List<Pair<Int?, String>> = listOf(
                        null to tr("默认", "Default"),
                        1 to tr("1 层", "1 Level"),
                        2 to tr("2 层", "2 Levels"),
                        3 to tr("3 层", "3 Levels"),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        depthLimits.forEach { (limit, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.agentMaxDepth == limit,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        context = ctx,
                                        keyPath = "agents.max_depth",
                                        value = if (limit == null) JsonNull else JsonPrimitive(limit),
                                        successLabel = tr("子代理最大深度已设为 $label", "Max subagent depth set to $label"),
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
 * Page B: Context, Reasoning & Memory (`model_reasoning_effort`, `plan_mode_reasoning_effort`,
 * `model_reasoning_summary`, `model_verbosity`, `service_tier`, `hide_agent_reasoning`,
 * `show_raw_agent_reasoning`, `model_auto_compact_token_limit`,
 * `model_post_turn_compact_threshold_percent`, `tool_output_token_limit`,
 * `include_*` context toggles, `history.persistence`, `memories.*`, and Memory Reset).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContextMemorySettingsPage(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val cfg = eco.config

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Reasoning Effort, Verbosity & Service Tier
        item(key = "cm_reason_hdr") {
            ModelsSectionLabel(tr("默认推理深度与输出风格", "Default Reasoning & Output"))
        }
        item(key = "cm_reason_card") {
            ModelsCard {
                Column {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(15.dp))
                            Text(
                                text = tr("全局默认思考强度 (model_reasoning_effort)", "Default Reasoning Effort"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        val efforts = listOf(
                            "none" to tr("无", "None"),
                            "minimal" to tr("极简", "Minimal"),
                            "low" to tr("低", "Low"),
                            "medium" to tr("中", "Medium"),
                            "high" to tr("高", "High"),
                            "xhigh" to tr("极高", "XHigh"),
                            "max" to tr("最大", "Max"),
                            "ultra" to tr("极限", "Ultra"),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            efforts.forEach { (id, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.reasoningEffort == id,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            context = ctx,
                                            keyPath = "model_reasoning_effort",
                                            value = JsonPrimitive(id),
                                            successLabel = tr("默认思考强度已设为 $label", "Reasoning effort set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        Text(
                            text = tr("Plan 规划模式思考强度", "Plan Mode Reasoning Effort"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        val planEfforts: List<Pair<String?, String>> = listOf(
                            null to tr("跟随默认", "Follow Default"),
                            "low" to tr("低", "Low"),
                            "medium" to tr("中", "Medium"),
                            "high" to tr("高", "High"),
                            "xhigh" to tr("极高", "XHigh"),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            planEfforts.forEach { (id, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.planReasoningEffort == id,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            context = ctx,
                                            keyPath = "plan_mode_reasoning_effort",
                                            value = if (id == null) JsonNull else JsonPrimitive(id),
                                            successLabel = tr("规划模式思考强度已设为 $label", "Plan reasoning set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        ModelsDivider()

                        Text(
                            text = tr("思考摘要详略 (model_reasoning_summary)", "Reasoning Summary"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        val summaries = listOf(
                            "auto" to tr("自动", "Auto"),
                            "concise" to tr("精简", "Concise"),
                            "detailed" to tr("详细", "Detailed"),
                            "none" to tr("隐藏", "None"),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            summaries.forEach { (id, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.reasoningSummary == id,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            context = ctx,
                                            keyPath = "model_reasoning_summary",
                                            value = JsonPrimitive(id),
                                            successLabel = tr("思考摘要已设为 $label", "Reasoning summary set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        Text(
                            text = tr("协作人格风格 (personality)", "Codex Personality"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        val personalities = listOf("none", "pragmatic", "friendly")
                        CodexSegmentedTrack(
                            options = listOf(tr("默认", "Default"), tr("务实精简", "Pragmatic"), tr("友好自然", "Friendly")),
                            selectedIndex = personalities.indexOf(cfg.personality).coerceAtLeast(0),
                            onSelect = { idx ->
                                val target = personalities[idx]
                                ecoController.writeConfigSetting(
                                    context = ctx,
                                    keyPath = "personality",
                                    value = if (target == "none") JsonNull else JsonPrimitive(target),
                                    successLabel = tr("协作风格已切换为 $target", "Personality set to $target"),
                                )
                            },
                        )

                        Text(
                            text = tr("回复详略度 (model_verbosity)", "Response Verbosity"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        val verbosities = listOf("low", "medium", "high")
                        CodexSegmentedTrack(
                            options = listOf(tr("简短", "Low"), tr("均衡", "Medium"), tr("详尽", "High")),
                            selectedIndex = verbosities.indexOf(cfg.modelVerbosity).coerceAtLeast(1),
                            onSelect = { idx ->
                                val target = verbosities[idx]
                                ecoController.writeConfigSetting(
                                    context = ctx,
                                    keyPath = "model_verbosity",
                                    value = JsonPrimitive(target),
                                    successLabel = tr("回复详略度已设为 $target", "Verbosity set to $target"),
                                )
                            },
                        )

                        Text(
                            text = tr("推理服务档位 (service_tier)", "Service Tier"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        val tiers = listOf("default", "priority", "flex")
                        CodexSegmentedTrack(
                            options = listOf(tr("标准", "Default"), tr("极速优先", "Priority"), tr("弹性 Flex", "Flex")),
                            selectedIndex = tiers.indexOf(cfg.serviceTier).coerceAtLeast(0),
                            onSelect = { idx ->
                                val target = tiers[idx]
                                ecoController.writeConfigSetting(
                                    context = ctx,
                                    keyPath = "service_tier",
                                    value = JsonPrimitive(target),
                                    successLabel = tr("服务档位已切换为 $target", "Service tier set to $target"),
                                )
                            },
                        )
                    }
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("隐藏思考过程卡片", "Hide Agent Reasoning"),
                        supporting = tr("在对话流中折叠/隐藏模型推理事件", "Suppress reasoning events in the conversation stream"),
                        checked = cfg.hideAgentReasoning,
                        onCheckedChange = { checked ->
                            ecoController.writeConfigSetting(
                                context = ctx,
                                keyPath = "hide_agent_reasoning",
                                value = JsonPrimitive(checked),
                                successLabel = if (checked) tr("已隐藏思考过程", "Agent reasoning hidden")
                                else tr("已恢复显示思考过程", "Agent reasoning visible"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("显示原始思维链文本", "Show Raw Agent Reasoning"),
                        supporting = tr("当模型返回原始 CoT 时直接展示原文", "Display raw chain-of-thought when provided by the model"),
                        checked = cfg.showRawAgentReasoning,
                        onCheckedChange = { checked ->
                            ecoController.writeConfigSetting(
                                context = ctx,
                                keyPath = "show_raw_agent_reasoning",
                                value = JsonPrimitive(checked),
                                successLabel = if (checked) tr("已开启原始思维链展示", "Raw reasoning enabled")
                                else tr("已关闭原始思维链展示", "Raw reasoning disabled"),
                            )
                        },
                    )
                }
            }
        }

        // 2. Context Window & Auto-Compaction Thresholds
        item(key = "cm_compact_hdr") {
            ModelsSectionLabel(tr("上下文窗口与自动压缩", "Context Window & Auto-Compaction"))
        }
        item(key = "cm_compact_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = tr("自动压缩 Token 阈值 (model_auto_compact_token_limit)", "Auto-Compact Token Limit"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    val compactLimits: List<Pair<Long?, String>> = listOf(
                        null to tr("模型自动", "Auto"),
                        64_000L to "64K",
                        128_000L to "128K",
                        200_000L to "200K",
                        400_000L to "400K",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        compactLimits.forEach { (limit, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.autoCompactTokenLimit == limit,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        context = ctx,
                                        keyPath = "model_auto_compact_token_limit",
                                        value = if (limit == null) JsonNull else JsonPrimitive(limit),
                                        successLabel = tr("自动压缩阈值已设为 $label", "Auto-compact limit set to $label"),
                                    )
                                },
                            )
                        }
                    }

                    Text(
                        text = tr("回合结束后压缩触发比例", "Post-Turn Compact Threshold"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkMuted,
                    )
                    val percents: List<Pair<Int?, String>> = listOf(
                        null to tr("默认", "Default"),
                        60 to "60%",
                        75 to "75%",
                        85 to "85%",
                        90 to "90%",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        percents.forEach { (pct, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.postTurnCompactPercent == pct,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        context = ctx,
                                        keyPath = "model_post_turn_compact_threshold_percent",
                                        value = if (pct == null) JsonNull else JsonPrimitive(pct),
                                        successLabel = tr("回合压缩比例已设为 $label", "Post-turn compact set to $label"),
                                    )
                                },
                            )
                        }
                    }

                    Text(
                        text = tr("单次工具输出 Token 上限 (tool_output_token_limit)", "Tool Output Token Limit"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkMuted,
                    )
                    val toolLimits: List<Pair<Long?, String>> = listOf(
                        null to tr("默认", "Default"),
                        4_000L to "4K",
                        8_000L to "8K",
                        16_000L to "16K",
                        32_000L to "32K",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        toolLimits.forEach { (limit, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.toolOutputTokenLimit == limit,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        context = ctx,
                                        keyPath = "tool_output_token_limit",
                                        value = if (limit == null) JsonNull else JsonPrimitive(limit),
                                        successLabel = tr("工具输出上限已设为 $label", "Tool output limit set to $label"),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // 3. System Prompt Context Injection Toggles
        item(key = "cm_inject_hdr") {
            ModelsSectionLabel(tr("提示词上下文注入控制", "Prompt Context Injection"))
        }
        item(key = "cm_inject_card") {
            ModelsCard {
                Column {
                    ModelsToggleRow(
                        title = tr("注入工作区环境信息", "Include Environment Context"),
                        supporting = tr("自动附加当前工作目录、Shell 与系统信息", "Attach cwd, shell, and OS metadata to prompts"),
                        checked = cfg.includeEnvContext,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_environment_context", JsonPrimitive(it),
                                tr("环境上下文注入已更新", "Environment context updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("注入当前本地时间与时区", "Include Date & Time Context"),
                        supporting = tr("让模型感知精确日期与本地时区", "Provide current local date & timezone"),
                        checked = cfg.includeEnvContextTime,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_environment_context_time", JsonPrimitive(it),
                                tr("时间上下文注入已更新", "Time context updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("注入 Apps 连接器指令", "Include Apps Instructions"),
                        supporting = tr("自动向模型说明已接入的外部 Apps 工具", "Expose connected Apps guidance in context"),
                        checked = cfg.includeAppsInstructions,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_apps_instructions", JsonPrimitive(it),
                                tr("Apps 指令注入已更新", "Apps instructions updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("注入协作模式指令", "Include Collaboration Instructions"),
                        supporting = tr("启用 Plan / 多代理协作提示词模板", "Include Plan & collaboration mode guidance"),
                        checked = cfg.includeCollabInstructions,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_collaboration_mode_instructions", JsonPrimitive(it),
                                tr("协作指令注入已更新", "Collaboration instructions updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("注入权限与沙箱说明", "Include Permissions Instructions"),
                        supporting = tr("向模型告知当前沙箱边界与审批规则", "Inform the model of active sandbox & approval rules"),
                        checked = cfg.includePermissionsInstructions,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_permissions_instructions", JsonPrimitive(it),
                                tr("权限说明注入已更新", "Permissions instructions updated"),
                            )
                        },
                    )
                }
            }
        }

        // 4. History & Cross-Thread Memory
        item(key = "cm_memory_hdr") {
            ModelsSectionLabel(tr("跨会话记忆与历史记录", "Cross-Thread Memory & History"))
        }
        item(key = "cm_memory_card") {
            ModelsCard {
                Column {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Lucide.History, null, tint = p.accent, modifier = Modifier.size(15.dp))
                                Text(
                                    text = tr("历史记录持久化 (history.persistence)", "History Persistence"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = p.ink,
                                )
                            }
                            eco.memoryStatus?.let { mem ->
                                TagPill(
                                    text = tr("已沉淀 ${mem.v2ConsolidatedThreads} 会话", "${mem.v2ConsolidatedThreads} threads"),
                                    tone = if (mem.v2Ready) p.success else null,
                                )
                            }
                        }
                        CodexSegmentedTrack(
                            options = listOf(tr("保存全部历史", "Save All"), tr("无痕不落盘", "None")),
                            selectedIndex = if (cfg.historyPersistence == "none") 1 else 0,
                            onSelect = { idx ->
                                val target = if (idx == 1) "none" else "save-all"
                                ecoController.writeConfigSetting(
                                    ctx, "history.persistence", JsonPrimitive(target),
                                    tr("历史持久化已设为 $target", "History persistence set to $target"),
                                )
                            },
                        )
                    }
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("启用跨会话记忆读取", "Use Cross-Thread Memories"),
                        supporting = tr("在新对话中自动引用过往沉淀的项目与偏好记忆", "Recall consolidated project & preference memories"),
                        checked = cfg.memoriesUseMemories,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "memories.use_memories", JsonPrimitive(it),
                                tr("记忆读取开关已更新", "Memory recall updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("自动提炼新记忆", "Generate New Memories"),
                        supporting = tr("会话结束后在后台异步提取长期知识", "Consolidate long-term knowledge from finished threads"),
                        checked = cfg.memoriesGenerateMemories,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "memories.generate_memories", JsonPrimitive(it),
                                tr("记忆提炼开关已更新", "Memory generation updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("暴露专用记忆工具", "Dedicated Memory Tools"),
                        supporting = tr("允许模型直接调用记忆读写工具主动检索", "Expose dedicated memory tools directly to the model"),
                        checked = cfg.memoriesDedicatedTools,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "memories.dedicated_tools", JsonPrimitive(it),
                                tr("专用记忆工具开关已更新", "Dedicated memory tools updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    var extractModelDraft by remember(cfg.memoriesExtractModel) { mutableStateOf(cfg.memoriesExtractModel) }
                    var consolidationModelDraft by remember(cfg.memoriesConsolidationModel) { mutableStateOf(cfg.memoriesConsolidationModel) }
                    Column(
                        modifier = Modifier.padding(ModelsCardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("记忆后台模型（可选，留空跟随默认）", "Memory Pipeline Models (Optional)"),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = p.ink,
                        )
                        Text(
                            text = tr(
                                "切换第三方模型时会自动同步；也可手动指定便宜快速的模型用于阶段 1 提取与阶段 2 整合。",
                                "Auto-synced for Channel B models; override here to use a faster or cheaper model for Stage 1 extraction & Stage 2 consolidation.",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                        )
                        CodexInsetField(
                            value = extractModelDraft,
                            onValueChange = { extractModelDraft = it },
                            placeholder = tr("提取模型（memories.extract_model，留空=默认）", "Extract model (memories.extract_model, empty = default)"),
                            singleLine = true,
                        )
                        CodexInsetField(
                            value = consolidationModelDraft,
                            onValueChange = { consolidationModelDraft = it },
                            placeholder = tr("整合模型（memories.consolidation_model，留空=默认）", "Consolidation model (memories.consolidation_model, empty = default)"),
                            singleLine = true,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        ) {
                            SecondaryAction(
                                text = tr("恢复默认", "Reset Default"),
                                onClick = {
                                    extractModelDraft = ""
                                    consolidationModelDraft = ""
                                    ecoController.writeConfigSettingsBatch(
                                        ctx,
                                        listOf(
                                            app.codex.protocol.ConfigEdit("memories.extract_model", JsonNull),
                                            app.codex.protocol.ConfigEdit("memories.consolidation_model", JsonNull),
                                        ),
                                        tr("记忆模型已恢复默认", "Memory models reset to default"),
                                    )
                                },
                            )
                            PrimaryAction(
                                text = tr("保存模型", "Save Models"),
                                onClick = {
                                    val ex = extractModelDraft.trim()
                                    val co = consolidationModelDraft.trim()
                                    ecoController.writeConfigSettingsBatch(
                                        ctx,
                                        listOf(
                                            app.codex.protocol.ConfigEdit(
                                                "memories.extract_model",
                                                if (ex.isNotEmpty()) JsonPrimitive(ex) else JsonNull,
                                            ),
                                            app.codex.protocol.ConfigEdit(
                                                "memories.consolidation_model",
                                                if (co.isNotEmpty()) JsonPrimitive(co) else JsonNull,
                                            ),
                                        ),
                                        tr("记忆后台模型已保存", "Memory pipeline models saved"),
                                    )
                                },
                            )
                        }
                    }
                    ModelsDivider(startIndent = ModelsCardPadding)
                    Box(Modifier.padding(ModelsCardPadding)) {
                        DestructiveAction(
                            text = tr("清空并重置 Codex 记忆库", "Reset Codex Memory Store"),
                            fullWidth = true,
                            onClick = { ecoController.resetMemory(ctx) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Page C: Resources, Storage & Privacy — real on-device disk breakdown, safe cache cleanup,
 * rollout compression, `thread_unload_delay_secs`, `project_doc_max_bytes`, live diagnostics,
 * and telemetry/privacy switches (`analytics.enabled`, `feedback.enabled`,
 * `check_for_update_on_startup`, `suppress_unstable_features_warning`).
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
    var showFeedbackDialog by remember { mutableStateOf(false) }
    var feedbackClass by remember { mutableStateOf("bug") }
    var feedbackReason by remember { mutableStateOf("") }
    var feedbackIncludeLogs by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. On-Device Storage Breakdown + Safe Cache Clean
        item(key = "rs_storage_hdr") {
            ModelsSectionLabel(
                text = tr("本地存储与缓存管理", "Local Storage & Cache"),
                trailing = {
                    TagPill(
                        text = formatByteSize(st.totalBytes),
                        tone = p.accent,
                    )
                },
            )
        }
        item(key = "rs_storage_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.HardDrive, null, tint = p.accent, modifier = Modifier.size(15.dp))
                        Text(
                            text = tr("实时扫描运行环境、会话数据、工作区与可清理缓存", "Live breakdown of runtime, Codex state, projects, and safe caches"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkSecondary,
                        )
                    }

                    // Proportional visual bar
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

        // 2. Runtime Resource & Document Limits
        item(key = "rs_limits_hdr") {
            ModelsSectionLabel(
                text = tr("内存回收与文档读取预算", "Memory Lifecycle & Doc Budgets"),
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
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    eco.diagnostics?.let { diag ->
                        val rssMb = diag.residentMemoryBytes?.let { it / (1024L * 1024L) }
                        val footMb = diag.physicalFootprintBytes?.let { it / (1024L * 1024L) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(p.surfaceWell)
                                .border(0.5.dp, p.border, RoundedCornerShape(9.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Lucide.Cpu, null, tint = p.accent, modifier = Modifier.size(13.dp))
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
                        60L to tr("1 分钟", "1m"),
                        300L to tr("5 分钟", "5m"),
                        900L to tr("15 分钟", "15m"),
                        1800L to tr("30 分钟", "30m"),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        unloadOpts.forEach { (secs, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.threadUnloadDelaySecs == secs,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        context = ctx,
                                        keyPath = "thread_unload_delay_secs",
                                        value = if (secs == null) JsonNull else JsonPrimitive(secs),
                                        successLabel = tr("线程卸载延迟已设为 $label", "Unload delay set to $label"),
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
                                        context = ctx,
                                        keyPath = "project_doc_max_bytes",
                                        value = if (bytes == null) JsonNull else JsonPrimitive(bytes),
                                        successLabel = tr("项目文档上限已设为 $label", "Project doc limit set to $label"),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // 3. Privacy, Telemetry & Startup Checks
        item(key = "rs_privacy_hdr") {
            ModelsSectionLabel(tr("隐私、遥测与启动行为", "Privacy, Telemetry & Startup"))
        }
        item(key = "rs_privacy_card") {
            ModelsCard {
                Column {
                    ModelsToggleRow(
                        title = tr("产品分析遥测 (analytics.enabled)", "Analytics Telemetry"),
                        supporting = tr("关闭后不再向 OpenAI 发送产品使用分析事件", "Disable OpenAI product analytics events on this device"),
                        checked = cfg.analyticsEnabled,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "analytics.enabled", JsonPrimitive(it),
                                tr("分析遥测设置已更新", "Analytics preference updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("允许云端反馈收集 (feedback.enabled)", "Feedback Collection"),
                        supporting = tr("关闭后禁止后台反馈上传（本地导出诊断包仍可用）", "Disable background feedback uploads (local export stays available)"),
                        checked = cfg.feedbackEnabled,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "feedback.enabled", JsonPrimitive(it),
                                tr("反馈收集设置已更新", "Feedback preference updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("启动时检查更新", "Check for Updates on Startup"),
                        supporting = tr("引擎初始化时检查是否有新版 Codex CLI", "Check for newer Codex releases on startup"),
                        checked = cfg.checkForUpdateOnStartup,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "check_for_update_on_startup", JsonPrimitive(it),
                                tr("启动更新检查已更新", "Startup update check updated"),
                            )
                        },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("静默实验特性警告", "Suppress Unstable Feature Warnings"),
                        supporting = tr("启用实验性开关后隐藏启动期的不稳定提示", "Hide startup warnings when unstable feature flags are enabled"),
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

        // 4. Cross-Thread Memory Status, Feedback & Diagnostics Package
        item(key = "rs_diag_feedback_hdr") {
            ModelsSectionLabel(tr("记忆库与诊断反馈", "Memory & Diagnostic Feedback"))
        }
        item(key = "rs_diag_feedback_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    eco.memoryStatus?.let { mem ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("跨会话记忆库状态", "Cross-Thread Memory Store"),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = p.ink,
                            )
                            TagPill(
                                text = tr(
                                    "已沉淀 ${mem.v2ConsolidatedThreads} 会话",
                                    "${mem.v2ConsolidatedThreads} threads",
                                ),
                                tone = if (mem.v2Ready) p.success else null,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryAction(
                            text = tr("提交反馈 / 导出诊断包", "Send / Save Feedback"),
                            modifier = Modifier.weight(1.2f),
                            onClick = { showFeedbackDialog = true },
                        )
                        DestructiveAction(
                            text = tr("重置记忆库", "Reset Memory"),
                            modifier = Modifier.weight(0.9f),
                            onClick = { ecoController.resetMemory(ctx) },
                        )
                    }
                }
            }
        }

        // 5. Atomic ~/.codex/config.toml Editor
        item(key = "rs_config_hdr") {
            ModelsSectionLabel(tr("原始配置文件 config.toml", "Raw Configuration (config.toml)"))
        }
        item(key = "rs_config_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.FileCode2, null, tint = p.accent, modifier = Modifier.size(15.dp))
                        Text(
                            text = eco.configTomlPath.ifBlank { "~/.codex/config.toml" },
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PrimaryAction(
                        text = tr("编辑并热重载 config.toml", "Edit & Reload config.toml"),
                        fullWidth = true,
                        onClick = {
                            configDraft = eco.configTomlContent
                            showConfigEditor = true
                        },
                    )
                }
            }
        }
    }

    if (showConfigEditor) {
        CodexDesktopDialog(
            title = "~/.codex/config.toml",
            subtitle = tr("保存后将原子写入磁盘并自动重载 MCP 与配置", "Atomically writes to disk & reloads config + MCP"),
            icon = Lucide.FileCode2,
            onDismiss = { showConfigEditor = false },
            confirmLabel = tr("保存并重载", "Save & Reload"),
            onConfirm = {
                ecoController.saveConfigToml(ctx, configDraft)
                showConfigEditor = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = configDraft,
                onValueChange = { configDraft = it },
                placeholder = "model = \"...\"",
                singleLine = false,
                minHeight = 230.dp,
                monospace = true,
            )
        }
    }

    if (showFeedbackDialog) {
        CodexDesktopDialog(
            title = tr("反馈与诊断报告", "Feedback & Diagnostics"),
            icon = Lucide.Wrench,
            onDismiss = { showFeedbackDialog = false },
            confirmLabel = tr("上传反馈", "Upload"),
            onConfirm = {
                ecoController.uploadFeedback(feedbackClass, feedbackReason, feedbackIncludeLogs)
                showFeedbackDialog = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    monospace = false,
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
                FormActionChip(
                    label = tr("仅保存到本地文件", "Save Local Copy Only"),
                    icon = Lucide.MessageSquare,
                    onClick = {
                        ecoController.saveFeedbackLocally(ctx, feedbackClass, feedbackReason, feedbackIncludeLogs)
                        showFeedbackDialog = false
                    },
                )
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
