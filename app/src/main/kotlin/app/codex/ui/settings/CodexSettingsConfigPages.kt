package app.codex.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.codex.core.i18n.tr
import app.codex.protocol.ConfigEdit
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.models.TagPill
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveTokens
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Brain
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Users
import com.composables.icons.lucide.Zap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Page A: Approvals, Permissions, Sandbox, Shell Environment, Code Mode & Multi-Agent.
 * 100% aligned with upstream `rust-v0.177.4` `AskForApproval` (incl. `granular`),
 * `SandboxWorkspaceWrite`, `ShellEnvironmentPolicyToml`, and `AgentsToml`
 * (`max_concurrent_threads_per_session`, `enabled`, `default_subagent_model`, etc.).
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

    var writableRootsDraft by remember(cfg.sandboxWritableRoots) {
        mutableStateOf(cfg.sandboxWritableRoots.joinToString("\n"))
    }
    var shellEnvSetDraft by remember(cfg.shellEnvPolicy.setVars) {
        mutableStateOf(formatKeyValueLines(cfg.shellEnvPolicy.setVars))
    }
    var subagentModelDraft by remember(cfg.agentDefaultSubagentModel) {
        mutableStateOf(cfg.agentDefaultSubagentModel)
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
        // 1. Approval Policy (On-Request / Granular / Never) + Reviewer + Permissions Profile
        item(key = "ts_approval_hdr") {
            CodexSectionTitle(tr("命令审批与审核策略", "Approvals & Permissions"))
        }
        item(key = "ts_approval_card") {
            CodexExpressiveCard {
                Column {
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.ShieldCheck, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = tr("工具执行审批策略 (approval_policy)", "Approval Policy"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        CodexExpressiveSegmentBar(
                            labels = listOf(
                                tr("按需询问", "On-Request"),
                                tr("细粒度", "Granular"),
                                tr("免确认", "Never"),
                            ),
                            selectedIndex = when (cfg.approvalPolicy) {
                                "granular" -> 1
                                "never" -> 2
                                else -> 0
                            },
                            onSelect = { idx ->
                                when (idx) {
                                    0 -> ecoController.writeConfigSetting(
                                        ctx, "approval_policy", JsonPrimitive("on-request"),
                                        tr("审批策略已设为 on-request", "Approval policy set to on-request"),
                                    )
                                    1 -> ecoController.writeGranularApprovalPolicy(ctx, cfg.granularApproval)
                                    else -> ecoController.writeConfigSetting(
                                        ctx, "approval_policy", JsonPrimitive("never"),
                                        tr("审批策略已设为 never", "Approval policy set to never"),
                                    )
                                }
                            },
                        )
                    }

                    // Granular 5-switch panel (upstream GranularApprovalConfig)
                    if (cfg.approvalPolicy == "granular") {
                        val g = cfg.granularApproval
                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                        ModelsToggleRow(
                            title = tr("允许沙箱提权审批 (sandbox_approval)", "Sandbox Escalation Prompts"),
                            supporting = tr("允许命令请求额外权限或提权执行", "Allow escalation prompts for sandboxed commands"),
                            checked = g.sandboxApproval,
                            onCheckedChange = { ecoController.writeGranularApprovalPolicy(ctx, g.copy(sandboxApproval = it)) },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                        ModelsToggleRow(
                            title = tr("允许规则触发审批 (rules)", "Execpolicy Rule Prompts"),
                            supporting = tr("允许 execpolicy 的 prompt 规则弹窗询问", "Allow prompts triggered by execpolicy rules"),
                            checked = g.rules,
                            onCheckedChange = { ecoController.writeGranularApprovalPolicy(ctx, g.copy(rules = it)) },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                        ModelsToggleRow(
                            title = tr("允许 MCP 表单征询 (mcp_elicitations)", "MCP Elicitation Prompts"),
                            supporting = tr("允许 MCP 工具向用户请求额外输入或确认", "Allow MCP server elicitation requests"),
                            checked = g.mcpElicitations,
                            onCheckedChange = { ecoController.writeGranularApprovalPolicy(ctx, g.copy(mcpElicitations = it)) },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                        ModelsToggleRow(
                            title = tr("允许动态权限请求 (request_permissions)", "Request Permissions Prompts"),
                            supporting = tr("允许 request_permissions 工具弹窗申请权限", "Allow prompts from the request_permissions tool"),
                            checked = g.requestPermissions,
                            onCheckedChange = { ecoController.writeGranularApprovalPolicy(ctx, g.copy(requestPermissions = it)) },
                        )
                        HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                        ModelsToggleRow(
                            title = tr("允许技能脚本审批 (skill_approval)", "Skill Script Approval"),
                            supporting = tr("允许 Skills 附带脚本执行前弹窗审批", "Allow approval prompts for skill script execution"),
                            checked = g.skillApproval,
                            onCheckedChange = { ecoController.writeGranularApprovalPolicy(ctx, g.copy(skillApproval = it)) },
                        )
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = tr("审批审核人 (approvals_reviewer)", "Approvals Reviewer"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        CodexExpressiveSegmentBar(
                            labels = listOf(
                                tr("手动审核 (user)", "Manual"),
                                tr("Guardian 自动审核", "Auto Review"),
                            ),
                            selectedIndex = if (cfg.approvalsReviewer == "auto_review") 1 else 0,
                            onSelect = { idx ->
                                val target = if (idx == 1) "auto_review" else "user"
                                ecoController.writeConfigSetting(
                                    ctx, "approvals_reviewer", JsonPrimitive(target),
                                    tr("审核人已切换为 $target", "Approvals reviewer set to $target"),
                                )
                            },
                        )

                        if (cfg.permissionProfiles.isNotEmpty() || cfg.defaultPermissions.isNotBlank()) {
                            Text(
                                text = tr("默认权限配置集 (default_permissions)", "Default Permissions Profile"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CodexChip(
                                    text = tr("默认", "Default"),
                                    selected = cfg.defaultPermissions.isBlank(),
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx, "default_permissions", JsonNull,
                                            tr("已清除默认权限配置集", "Default permissions profile cleared"),
                                        )
                                    },
                                )
                                cfg.permissionProfiles.forEach { prof ->
                                    CodexChip(
                                        text = prof,
                                        selected = cfg.defaultPermissions == prof,
                                        onClick = {
                                            ecoController.writeConfigSetting(
                                                ctx, "default_permissions", JsonPrimitive(prof),
                                                tr("默认权限集已设为 $prof", "Default permissions set to $prof"),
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

        // 2. Sandbox & Workspace Write Controls
        item(key = "ts_sandbox_hdr") {
            CodexSectionTitle(tr("沙箱隔离与工作区写入", "Sandbox & Workspace Write"))
        }
        item(key = "ts_sandbox_card") {
            CodexExpressiveCard {
                Column {
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = tr("沙箱隔离级别 (sandbox_mode)", "Sandbox Mode"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        CodexExpressiveSegmentBar(
                            labels = listOf(
                                tr("只读", "Read-Only"),
                                tr("工作区可写", "Workspace"),
                                tr("完全访问", "Full Access"),
                            ),
                            selectedIndex = when (cfg.sandboxMode) {
                                "read-only" -> 0
                                "danger-full-access" -> 2
                                else -> 1
                            },
                            onSelect = { idx ->
                                val target = when (idx) {
                                    0 -> "read-only"
                                    2 -> "danger-full-access"
                                    else -> "workspace-write"
                                }
                                ecoController.writeConfigSetting(
                                    ctx, "sandbox_mode", JsonPrimitive(target),
                                    tr("沙箱模式已切换为 $target", "Sandbox mode set to $target"),
                                )
                            },
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("允许沙箱内访问网络 (network_access)", "Sandbox Network Access"),
                        supporting = tr("workspace-write 模式下允许终端访问外部网络", "Allow outbound network calls in workspace-write mode"),
                        checked = cfg.sandboxNetworkAccess,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "sandbox_workspace_write.network_access", JsonPrimitive(it),
                                tr("沙箱网络访问已更新", "Sandbox network access updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("隔离 /tmp 写入 (exclude_slash_tmp)", "Exclude /tmp from Writable Roots"),
                        supporting = tr("禁止工作区写沙箱写入系统 /tmp 目录", "Disallow writing to /tmp in workspace-write mode"),
                        checked = cfg.sandboxExcludeSlashTmp,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "sandbox_workspace_write.exclude_slash_tmp", JsonPrimitive(it),
                                tr("已更新 /tmp 隔离策略", "Updated /tmp exclusion"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("隔离 TMPDIR (exclude_tmpdir_env_var)", "Exclude TMPDIR"),
                        supporting = tr("不自动将 TMPDIR 环境变量目录加入可写白名单", "Do not automatically include TMPDIR as writable"),
                        checked = cfg.sandboxExcludeTmpdirEnvVar,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "sandbox_workspace_write.exclude_tmpdir_env_var", JsonPrimitive(it),
                                tr("已更新 TMPDIR 隔离策略", "Updated TMPDIR exclusion"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("额外可写目录 (sandbox_workspace_write.writable_roots)", "Additional Writable Roots"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        CodexInsetField(
                            value = writableRootsDraft,
                            onValueChange = { writableRootsDraft = it },
                            placeholder = tr("每行一个绝对路径（留空仅限当前工作区）", "One absolute path per line"),
                            singleLine = false,
                            minHeight = 64.dp,
                            monospace = true,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            PrimaryAction(
                                text = tr("保存可写目录", "Save Roots"),
                                onClick = {
                                    val list = parseCsvList(writableRootsDraft)
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "sandbox_workspace_write.writable_roots",
                                        JsonArray(list.map { JsonPrimitive(it) }),
                                        tr("已保存额外可写目录（${list.size}）", "Saved writable roots (${list.size})"),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // 3. Web Search, Shell Environment & Code Mode
        item(key = "ts_shell_hdr") {
            CodexSectionTitle(tr("联网搜索、Shell 环境变量与 Code Mode", "Web Search, Shell Env & Code Mode"))
        }
        item(key = "ts_shell_card") {
            val envPol = cfg.shellEnvPolicy
            CodexExpressiveCard {
                Column {
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Globe, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = tr("内置联网搜索 (web_search)", "Built-in Web Search"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        CodexExpressiveSegmentBar(
                            labels = listOf(tr("关闭", "Off"), tr("缓存检索", "Cached"), tr("实时联网", "Live")),
                            selectedIndex = when (cfg.webSearch) {
                                "disabled" -> 0
                                "live" -> 2
                                else -> 1
                            },
                            onSelect = { idx ->
                                val target = when (idx) {
                                    0 -> "disabled"
                                    2 -> "live"
                                    else -> "cached"
                                }
                                ecoController.writeConfigSetting(
                                    ctx, "web_search", JsonPrimitive(target),
                                    tr("联网搜索已设为 $target", "Web search set to $target"),
                                )
                            },
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("允许登录 Shell (allow_login_shell)", "Allow Login Shell"),
                        supporting = tr("执行命令时加载 ~/.profile 与 ~/.bashrc 环境", "Load login shell profile when running commands"),
                        checked = cfg.allowLoginShell,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "allow_login_shell", JsonPrimitive(it),
                                tr("登录 Shell 设置已更新", "Login shell preference updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Terminal, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = tr("Shell 环境变量继承 (shell_environment_policy.inherit)", "Shell Env Inheritance"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        CodexExpressiveSegmentBar(
                            labels = listOf("core", "all", "none"),
                            selectedIndex = when (envPol.inherit) {
                                "all" -> 1
                                "none" -> 2
                                else -> 0
                            },
                            onSelect = { idx ->
                                val next = when (idx) {
                                    1 -> "all"
                                    2 -> "none"
                                    else -> "core"
                                }
                                ecoController.writeShellEnvPolicy(ctx, envPol.copy(inherit = next))
                            },
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("保留敏感环境变量 (ignore_default_excludes)", "Ignore Default Env Excludes"),
                        supporting = tr("不过滤包含 KEY / SECRET / TOKEN 字样的父进程环境变量", "Keep parent env vars matching KEY/SECRET/TOKEN"),
                        checked = envPol.ignoreDefaultExcludes,
                        onCheckedChange = {
                            ecoController.writeShellEnvPolicy(ctx, envPol.copy(ignoreDefaultExcludes = it))
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("强制注入环境变量 (shell_environment_policy.set)", "Forced Shell Env Overrides"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        CodexInsetField(
                            value = shellEnvSetDraft,
                            onValueChange = { shellEnvSetDraft = it },
                            placeholder = "KEY=VALUE",
                            singleLine = false,
                            minHeight = 60.dp,
                            monospace = true,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            PrimaryAction(
                                text = tr("保存环境变量", "Save Env Vars"),
                                onClick = {
                                    ecoController.writeShellEnvPolicy(
                                        ctx,
                                        envPol.copy(setVars = parseKeyValueLines(shellEnvSetDraft)),
                                    )
                                },
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("后台终端超时上限 (background_terminal_max_timeout)", "Background Terminal Max Timeout"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        val timeouts: List<Pair<Long?, String>> = listOf(
                            null to tr("默认 (5m)", "Default (5m)"),
                            60_000L to "1m",
                            300_000L to "5m",
                            900_000L to "15m",
                            1_800_000L to "30m",
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            timeouts.forEach { (ms, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.backgroundTerminalMaxTimeoutMs == ms,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx,
                                            "background_terminal_max_timeout",
                                            if (ms == null) JsonNull else JsonPrimitive(ms),
                                            tr("后台终端超时已设为 $label", "Background terminal timeout set to $label"),
                                        )
                                    },
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("Code Mode V8 多工具编排 (features.code_mode)", "Code Mode (V8 exec/wait)"),
                        supporting = tr("在单次对话中通过 V8 宿主脚本批量编排多工具调用", "Orchestrate multi-tool batches in a single V8 turn"),
                        checked = cfg.codeModeEnabled,
                        onCheckedChange = { ecoController.setCodeModeEnabled(ctx, it) },
                    )
                }
            }
        }

        // 4. Multi-Agent Concurrency (EXACT upstream rust-v0.177.4 AgentsToml keys!)
        item(key = "ts_agents_hdr") {
            CodexSectionTitle(tr("多智能体与子代理 ([agents])", "Multi-Agent & Subagents ([agents])"))
        }
        item(key = "ts_agents_card") {
            CodexExpressiveCard {
                Column {
                    ModelsToggleRow(
                        title = tr("启用多智能体协同 (agents.enabled)", "Enable Multi-Agent Tools"),
                        supporting = tr("允许主代理派生并行子代理线程处理子任务", "Allow spawning parallel subagent threads"),
                        checked = cfg.agentsEnabled,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "agents.enabled", JsonPrimitive(it),
                                tr("多智能体开关已更新", "Multi-agent toggle updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Users, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = tr("单会话最大并发子代理数 (max_concurrent_threads_per_session)", "Max Concurrent Subagents"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        val threadOpts: List<Pair<Int?, String>> = listOf(
                            null to tr("默认", "Default"),
                            2 to "2",
                            4 to "4",
                            6 to "6",
                            8 to "8",
                            12 to "12",
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            threadOpts.forEach { (count, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.agentMaxConcurrentThreads == count,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx,
                                            "agents.max_concurrent_threads_per_session",
                                            if (count == null) JsonNull else JsonPrimitive(count),
                                            tr("并发子代理上限已设为 $label", "Max concurrent subagents set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        Text(
                            text = tr("子代理最大嵌套深度 (agents.max_depth)", "Max Subagent Nesting Depth"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        val depthOpts: List<Pair<Int?, String>> = listOf(
                            null to tr("默认", "Default"),
                            1 to "1",
                            2 to "2",
                            3 to "3",
                            4 to "4",
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            depthOpts.forEach { (depth, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.agentMaxDepth == depth,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx,
                                            "agents.max_depth",
                                            if (depth == null) JsonNull else JsonPrimitive(depth),
                                            tr("子代理嵌套深度已设为 $label", "Subagent max depth set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        Text(
                            text = tr("子代理默认思考强度 (default_subagent_reasoning_effort)", "Default Subagent Effort"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "" to tr("跟随主代理", "Inherit"),
                                "low" to tr("低", "Low"),
                                "medium" to tr("中", "Medium"),
                                "high" to tr("高", "High"),
                                "xhigh" to "XHigh",
                            ).forEach { (eff, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.agentDefaultSubagentEffort == eff,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx,
                                            "agents.default_subagent_reasoning_effort",
                                            if (eff.isEmpty()) JsonNull else JsonPrimitive(eff),
                                            tr("子代理默认思考强度已设为 $label", "Subagent effort set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        Text(
                            text = tr("子代理默认模型 (agents.default_subagent_model)", "Default Subagent Model"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) {
                                CodexInsetField(
                                    value = subagentModelDraft,
                                    onValueChange = { subagentModelDraft = it },
                                    placeholder = tr("留空跟随当前主模型", "Empty = inherit main model"),
                                    singleLine = true,
                                    monospace = true,
                                )
                            }
                            PrimaryAction(
                                text = tr("保存", "Save"),
                                onClick = {
                                    val m = subagentModelDraft.trim()
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "agents.default_subagent_model",
                                        if (m.isEmpty()) JsonNull else JsonPrimitive(m),
                                        tr("子代理默认模型已保存", "Default subagent model saved"),
                                    )
                                },
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("中断时记录模型可见提示 (agents.interrupt_message)", "Record Interrupt Message"),
                        supporting = tr("代理轮次被中断时向模型注入明确中断记录", "Record a model-visible message when an agent turn is interrupted"),
                        checked = cfg.agentInterruptMessage,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "agents.interrupt_message", JsonPrimitive(it),
                                tr("中断提示设置已更新", "Interrupt message toggle updated"),
                            )
                        },
                    )
                }
            }
        }
    }
}

/**
 * Page B: Reasoning, Output, Context Window, Auto-Compaction, Responses, Goals, History & Memory.
 * Removes deprecated `personality` and exposes all upstream `rust-v0.177.4` fields.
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
        contentPadding = PaddingValues(
            start = CodexExpressiveTokens.PageHorizontal,
            end = CodexExpressiveTokens.PageHorizontal,
            top = 8.dp,
            bottom = 36.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Reasoning, Verbosity & Service Tier (zero deprecated personality!)
        item(key = "cm_reasoning_hdr") {
            CodexSectionTitle(tr("推理强度、输出详略与服务等级", "Reasoning, Verbosity & Service Tier"))
        }
        item(key = "cm_reasoning_card") {
            CodexExpressiveCard {
                Column {
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Brain, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = tr("默认思考深度 (model_reasoning_effort)", "Default Reasoning Effort"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "none" to tr("无", "None"),
                                "minimal" to tr("极简", "Minimal"),
                                "low" to tr("低", "Low"),
                                "medium" to tr("中", "Medium"),
                                "high" to tr("高", "High"),
                                "xhigh" to "XHigh",
                            ).forEach { (id, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.reasoningEffort == id,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx, "model_reasoning_effort", JsonPrimitive(id),
                                            tr("默认思考深度已设为 $label", "Reasoning effort set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        Text(
                            text = tr("Plan 规划模式思考深度 (plan_mode_reasoning_effort)", "Plan Mode Reasoning Effort"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                null to tr("跟随默认", "Default"),
                                "low" to tr("低", "Low"),
                                "medium" to tr("中", "Medium"),
                                "high" to tr("高", "High"),
                                "xhigh" to "XHigh",
                            ).forEach { (id, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.planReasoningEffort == id,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx,
                                            "plan_mode_reasoning_effort",
                                            if (id == null) JsonNull else JsonPrimitive(id),
                                            tr("规划模式深度已设为 $label", "Plan effort set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        Text(
                            text = tr("思考摘要展示 (model_reasoning_summary)", "Reasoning Summary"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        CodexExpressiveSegmentBar(
                            labels = listOf(tr("自动", "Auto"), tr("精简", "Concise"), tr("详尽", "Detailed"), tr("关闭", "None")),
                            selectedIndex = when (cfg.reasoningSummary) {
                                "concise" -> 1
                                "detailed" -> 2
                                "none" -> 3
                                else -> 0
                            },
                            onSelect = { idx ->
                                val target = when (idx) {
                                    1 -> "concise"
                                    2 -> "detailed"
                                    3 -> "none"
                                    else -> "auto"
                                }
                                ecoController.writeConfigSetting(
                                    ctx, "model_reasoning_summary", JsonPrimitive(target),
                                    tr("思考摘要已设为 $target", "Reasoning summary set to $target"),
                                )
                            },
                        )

                        Text(
                            text = tr("回答详略度 (model_verbosity)", "Output Verbosity"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        CodexExpressiveSegmentBar(
                            labels = listOf(tr("简明", "Low"), tr("均衡", "Medium"), tr("详细", "High")),
                            selectedIndex = when (cfg.modelVerbosity) {
                                "low" -> 0
                                "high" -> 2
                                else -> 1
                            },
                            onSelect = { idx ->
                                val target = when (idx) {
                                    0 -> "low"
                                    2 -> "high"
                                    else -> "medium"
                                }
                                ecoController.writeConfigSetting(
                                    ctx, "model_verbosity", JsonPrimitive(target),
                                    tr("回答详略已设为 $target", "Verbosity set to $target"),
                                )
                            },
                        )

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Zap, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = tr("服务速度等级 (service_tier)", "Service Tier"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        CodexExpressiveSegmentBar(
                            labels = listOf(tr("标准", "Standard"), tr("极速 Fast", "Fast"), tr("弹性 Flex", "Flex")),
                            selectedIndex = when (cfg.serviceTier) {
                                "priority" -> 1
                                "flex" -> 2
                                else -> 0
                            },
                            onSelect = { idx ->
                                val target = when (idx) {
                                    1 -> JsonPrimitive("fast")
                                    2 -> JsonPrimitive("flex")
                                    else -> JsonNull
                                }
                                ecoController.writeConfigSetting(
                                    ctx, "service_tier", target,
                                    tr("服务等级已更新", "Service tier updated"),
                                )
                            },
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("隐藏思考过程卡片 (hide_agent_reasoning)", "Hide Agent Reasoning"),
                        supporting = tr("仅展示最终回答与工具结果，隐藏思维链", "Hide reasoning blocks from the conversation stream"),
                        checked = cfg.hideAgentReasoning,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "hide_agent_reasoning", JsonPrimitive(it),
                                tr("思考卡片显示设置已更新", "Reasoning visibility updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("显示原始思维链 (show_raw_agent_reasoning)", "Show Raw Reasoning"),
                        supporting = tr("当模型返回原始推理文本时直接完整呈现", "Display raw reasoning content when available"),
                        checked = cfg.showRawAgentReasoning,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "show_raw_agent_reasoning", JsonPrimitive(it),
                                tr("原始思维链开关已更新", "Raw reasoning toggle updated"),
                            )
                        },
                    )
                }
            }
        }

        // 2. Context Window, Compaction, Responses & Goals Budget
        item(key = "cm_compact_hdr") {
            CodexSectionTitle(tr("上下文窗口、自动压缩与响应流", "Context Window, Compaction & Responses"))
        }
        item(key = "cm_compact_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.Layers, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = tr("自动压缩 Token 阈值 (model_auto_compact_token_limit)", "Auto-Compact Token Limit"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                    }
                    val tokenOpts: List<Pair<Long?, String>> = listOf(
                        null to tr("默认", "Default"),
                        64_000L to "64K",
                        128_000L to "128K",
                        180_000L to "180K",
                        256_000L to "256K",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        tokenOpts.forEach { (limit, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.autoCompactTokenLimit == limit,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "model_auto_compact_token_limit",
                                        if (limit == null) JsonNull else JsonPrimitive(limit),
                                        tr("自动压缩阈值已设为 $label", "Auto-compact limit set to $label"),
                                    )
                                },
                            )
                        }
                    }

                    Text(
                        text = tr("压缩计费范围 (model_auto_compact_token_limit_scope)", "Auto-Compact Scope"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    CodexExpressiveSegmentBar(
                        labels = listOf(tr("完整上下文 (total)", "Total"), tr("前缀之后增量 (body)", "After Prefix")),
                        selectedIndex = if (cfg.autoCompactTokenLimitScope == "body_after_prefix") 1 else 0,
                        onSelect = { idx ->
                            val target = if (idx == 1) "body_after_prefix" else "total"
                            ecoController.writeConfigSetting(
                                ctx, "model_auto_compact_token_limit_scope", JsonPrimitive(target),
                                tr("自动压缩范围已设为 $target", "Auto-compact scope set to $target"),
                            )
                        },
                    )

                    Text(
                        text = tr("轮次后自动压缩比例 (model_post_turn_compact_threshold_percent)", "Post-Turn Compact Threshold"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    val pctOpts: List<Pair<Int?, String>> = listOf(
                        null to tr("关闭", "Off"),
                        70 to "70%",
                        80 to "80%",
                        90 to "90%",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        pctOpts.forEach { (pct, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.postTurnCompactPercent == pct,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "model_post_turn_compact_threshold_percent",
                                        if (pct == null) JsonNull else JsonPrimitive(pct),
                                        tr("轮次后压缩比例已设为 $label", "Post-turn compact set to $label"),
                                    )
                                },
                            )
                        }
                    }

                    Text(
                        text = tr("工具输出截断上限 (tool_output_token_limit)", "Tool Output Token Limit"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    val toolOpts: List<Pair<Long?, String>> = listOf(
                        null to tr("默认", "Default"),
                        4_000L to "4K",
                        10_000L to "10K",
                        20_000L to "20K",
                        50_000L to "50K",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        toolOpts.forEach { (limit, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.toolOutputTokenLimit == limit,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "tool_output_token_limit",
                                        if (limit == null) JsonNull else JsonPrimitive(limit),
                                        tr("工具输出上限已设为 $label", "Tool output limit set to $label"),
                                    )
                                },
                            )
                        }
                    }

                    Text(
                        text = tr("响应处理模式 (responses.process_mode)", "Response Process Mode"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    CodexExpressiveSegmentBar(
                        labels = listOf(tr("流式并行 (streaming)", "Streaming"), tr("完整后再执行", "After Complete")),
                        selectedIndex = if (cfg.responsesProcessMode == "after_complete_response") 1 else 0,
                        onSelect = { idx ->
                            val target = if (idx == 1) "after_complete_response" else "streaming"
                            ecoController.writeConfigSetting(
                                ctx, "responses.process_mode", JsonPrimitive(target),
                                tr("响应处理模式已设为 $target", "Response mode set to $target"),
                            )
                        },
                    )

                    Text(
                        text = tr("目标任务默认 Token 预算 (goals.max_goal_token_budget)", "Max Goal Token Budget"),
                        style = MaterialTheme.typography.labelMedium,
                        color = p.ink,
                    )
                    val goalOpts: List<Pair<Long?, String>> = listOf(
                        null to tr("默认", "Default"),
                        100_000L to "100K",
                        250_000L to "250K",
                        500_000L to "500K",
                        1_000_000L to "1M",
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        goalOpts.forEach { (budget, label) ->
                            CodexChip(
                                text = label,
                                selected = cfg.maxGoalTokenBudget == budget,
                                onClick = {
                                    ecoController.writeConfigSetting(
                                        ctx,
                                        "goals.max_goal_token_budget",
                                        if (budget == null) JsonNull else JsonPrimitive(budget),
                                        tr("目标 Token 预算已设为 $label", "Goal token budget set to $label"),
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // 3. Prompt & Context Injections
        item(key = "cm_inject_hdr") {
            CodexSectionTitle(tr("提示词与环境上下文注入", "Prompt & Context Injections"))
        }
        item(key = "cm_inject_card") {
            CodexExpressiveCard {
                Column {
                    ModelsToggleRow(
                        title = tr("注入运行环境上下文", "Include Environment Context"),
                        supporting = "include_environment_context",
                        checked = cfg.includeEnvContext,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_environment_context", JsonPrimitive(it),
                                tr("环境上下文注入已更新", "Environment context updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("在环境上下文中包含当前时间", "Include Current Time"),
                        supporting = "include_environment_context_time",
                        checked = cfg.includeEnvContextTime,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_environment_context_time", JsonPrimitive(it),
                                tr("时间上下文注入已更新", "Time context updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("注入连接器 Apps 使用指令", "Include Apps Instructions"),
                        supporting = "include_apps_instructions",
                        checked = cfg.includeAppsInstructions,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_apps_instructions", JsonPrimitive(it),
                                tr("Apps 指令注入已更新", "Apps instructions updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("注入协作/规划模式指令", "Include Collaboration Mode Instructions"),
                        supporting = "include_collaboration_mode_instructions",
                        checked = cfg.includeCollabInstructions,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "include_collaboration_mode_instructions", JsonPrimitive(it),
                                tr("协作模式指令注入已更新", "Collaboration instructions updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("注入沙箱与权限说明", "Include Permissions Instructions"),
                        supporting = "include_permissions_instructions",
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

        // 4. History & Cross-Thread Memory Pipeline
        item(key = "cm_memory_hdr") {
            CodexSectionTitle(tr("历史记录与跨会话记忆 ([history] / [memories])", "History & Cross-Thread Memory"))
        }
        item(key = "cm_memory_card") {
            CodexExpressiveCard {
                Column {
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Lucide.History, null, tint = p.accent, modifier = Modifier.size(16.dp))
                                Text(
                                    text = tr("历史持久化 (history.persistence)", "History Persistence"),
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
                        CodexExpressiveSegmentBar(
                            labels = listOf(tr("保存全部历史", "Save All"), tr("无痕不落盘", "None")),
                            selectedIndex = if (cfg.historyPersistence == "none") 1 else 0,
                            onSelect = { idx ->
                                val target = if (idx == 1) "none" else "save-all"
                                ecoController.writeConfigSetting(
                                    ctx, "history.persistence", JsonPrimitive(target),
                                    tr("历史持久化已设为 $target", "History persistence set to $target"),
                                )
                            },
                        )

                        Text(
                            text = tr("历史文件体积上限 (history.max_bytes)", "History Max Size"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        val histSizes: List<Pair<Long?, String>> = listOf(
                            null to tr("无限制", "Unlimited"),
                            5_242_880L to "5 MB",
                            20_971_520L to "20 MB",
                            52_428_800L to "50 MB",
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            histSizes.forEach { (bytes, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.historyMaxBytes == bytes,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx,
                                            "history.max_bytes",
                                            if (bytes == null) JsonNull else JsonPrimitive(bytes),
                                            tr("历史文件上限已设为 $label", "History max size set to $label"),
                                        )
                                    },
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(16.dp))
                            Text(
                                text = tr("记忆管线版本 (memories.version)", "Memory Pipeline Version"),
                                style = MaterialTheme.typography.labelMedium,
                                color = p.ink,
                            )
                        }
                        CodexExpressiveSegmentBar(
                            labels = listOf("v2 (Modern)", "v1 (Legacy)"),
                            selectedIndex = if (cfg.memoriesVersion == "v1") 1 else 0,
                            onSelect = { idx ->
                                val v = if (idx == 1) "v1" else "v2"
                                ecoController.writeConfigSetting(
                                    ctx, "memories.version", JsonPrimitive(v),
                                    tr("记忆管线版本已设为 $v", "Memory version set to $v"),
                                )
                            },
                        )
                    }

                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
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
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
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
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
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
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("外部上下文禁用记忆写入 (disable_on_external_context)", "Disable on External Context"),
                        supporting = tr("包含外部上下文的会话不写入跨会话记忆库", "Mark threads with external context as polluted for memory"),
                        checked = cfg.memoriesDisableOnExternalContext,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "memories.disable_on_external_context", JsonPrimitive(it),
                                tr("外部上下文记忆保护已更新", "External context memory guard updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)

                    var extractModelDraft by remember(cfg.memoriesExtractModel) { mutableStateOf(cfg.memoriesExtractModel) }
                    var consolidationModelDraft by remember(cfg.memoriesConsolidationModel) { mutableStateOf(cfg.memoriesConsolidationModel) }
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("记忆后台模型（可选，留空跟随默认）", "Memory Pipeline Models (Optional)"),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = p.ink,
                        )
                        CodexInsetField(
                            value = extractModelDraft,
                            onValueChange = { extractModelDraft = it },
                            placeholder = tr("提取模型（memories.extract_model）", "Extract model (memories.extract_model)"),
                            singleLine = true,
                            monospace = true,
                        )
                        CodexInsetField(
                            value = consolidationModelDraft,
                            onValueChange = { consolidationModelDraft = it },
                            placeholder = tr("整合模型（memories.consolidation_model）", "Consolidation model (memories.consolidation_model)"),
                            singleLine = true,
                            monospace = true,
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
                                            ConfigEdit("memories.extract_model", JsonNull),
                                            ConfigEdit("memories.consolidation_model", JsonNull),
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
                                            ConfigEdit("memories.extract_model", if (ex.isNotEmpty()) JsonPrimitive(ex) else JsonNull),
                                            ConfigEdit("memories.consolidation_model", if (co.isNotEmpty()) JsonPrimitive(co) else JsonNull),
                                        ),
                                        tr("记忆后台模型已保存", "Memory pipeline models saved"),
                                    )
                                },
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Box(Modifier.padding(CodexExpressiveTokens.CardPadding)) {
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
