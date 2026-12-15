package app.codex.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.codex.core.i18n.tr
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.termux.GuestSystem
import app.codex.ui.chat.CodexDesktopDialog
import app.codex.ui.chat.CodexDesktopSegmentedControl
import app.codex.ui.chat.CodexDesktopSheet
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSearchField
import app.codex.ui.models.CodexSegmentedTrack
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.ModelsCard
import app.codex.ui.models.ModelsCardPadding
import app.codex.ui.models.ModelsDivider
import app.codex.ui.models.ModelsPageHorizontal
import app.codex.ui.models.ModelsSectionLabel
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.models.TagPill
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.BatteryCharging
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.RotateCcw
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Wrench

/**
 * Tab 1 (Ecosystem): MCP Servers (with resource/tool inspection), Skills (+ extra roots),
 * Plugins & Marketplaces (live search, install, detail, reconcile, add/upgrade/remove),
 * Apps/Connectors, Hooks, and Experimental Features.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexSettingsEcosystemTab(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    var expandedMcp by remember { mutableStateOf<String?>(null) }
    var mcpToolTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var mcpToolArgsDraft by remember { mutableStateOf("{}") }
    var showSkillRootsDialog by remember { mutableStateOf(false) }
    var showCustomMcpSheet by remember { mutableStateOf(false) }
    var customMcpMode by remember { mutableStateOf(0) } // 0 = Remote HTTP/SSE, 1 = Local Stdio
    var customMcpName by remember { mutableStateOf("") }
    var customMcpTarget by remember { mutableStateOf("") }
    var customMcpArgs by remember { mutableStateOf("") }
    var customMcpBearerEnv by remember { mutableStateOf("") }
    var skillRootsDraft by remember { mutableStateOf("") }
    var showAddMarketplaceDialog by remember { mutableStateOf(false) }
    var marketplaceSourceDraft by remember { mutableStateOf("") }
    var marketplaceRefDraft by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. MCP Servers
        item(key = "eco_mcp_hdr") {
            ModelsSectionLabel(
                text = tr("MCP 服务器（${eco.mcpServers.size}）", "MCP Servers (${eco.mcpServers.size})"),
                trailing = {
                    FormActionChip(
                        label = tr("全部重载", "Reload All"),
                        icon = Lucide.RefreshCw,
                        accent = true,
                        onClick = { ecoController.reloadMcpServers(ctx) },
                    )
                },
            )
        }
        item(key = "eco_mcp_card") {
            ModelsCard {
                val installedNames = eco.mcpServers.map { it.name }.toSet() + eco.config.configuredMcpNames
                val availablePresets = CURATED_MCP_PRESETS.filterNot { it.id in installedNames }
                Column {
                if (eco.mcpServers.isEmpty()) {
                    Text(
                        text = tr("尚未接入 MCP 服务器，点击下方推荐预设即可一键安装并热重载。", "No MCP servers connected yet — tap a preset below for one-tap install & reload."),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                } else {
                    Column {
                        eco.mcpServers.forEachIndexed { idx, srv ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            val isExpanded = expandedMcp == srv.name
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedMcp = if (isExpanded) null else srv.name }
                                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Lucide.Plug, null, tint = p.accent, modifier = Modifier.size(15.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(srv.name, style = CodexTabularMonoStyle.copy(fontWeight = FontWeight.SemiBold), color = p.ink)
                                        Text(
                                            text = "${srv.toolCount} tools · ${srv.resources.size} resources · ${srv.authStatus}",
                                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                            color = p.inkMuted,
                                        )
                                    }
                                    if (srv.authStatus.contains("oauth", ignoreCase = true) ||
                                        srv.authStatus.contains("unauth", ignoreCase = true)
                                    ) {
                                        FormActionChip(
                                            label = "OAuth",
                                            accent = true,
                                            onClick = { ecoController.startMcpOAuth(ctx, srv.name) },
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Lucide.ChevronDown else Lucide.ChevronRight,
                                        contentDescription = null,
                                        tint = p.inkMuted,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                                srv.toolsError?.takeIf { it.isNotBlank() }?.let { err ->
                                    Text(err, style = MaterialTheme.typography.bodySmall, color = p.danger)
                                }
                                if (isExpanded) {
                                    if (srv.toolNames.isNotEmpty()) {
                                        Text(
                                            text = tr("点击工具直接测试调用（mcpServer/tool/call）", "Tap any tool to test call (mcpServer/tool/call)"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkMuted,
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            srv.toolNames.take(18).forEach { toolName ->
                                                CodexChip(
                                                    text = toolName,
                                                    onClick = {
                                                        mcpToolArgsDraft = "{}"
                                                        mcpToolTarget = srv.name to toolName
                                                    },
                                                )
                                            }
                                        }
                                    }
                                    if (srv.resources.isNotEmpty()) {
                                        Text(
                                            text = tr("资源列表（点击读取）", "Resources (tap to read)"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.inkMuted,
                                        )
                                        srv.resources.take(10).forEach { res ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(p.surfaceWell)
                                                    .clickable { ecoController.readMcpResource(srv.name, res.uri) }
                                                    .padding(horizontal = 9.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text(
                                                    text = res.name.ifBlank { res.uri },
                                                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                                    color = p.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text(tr("读取", "Read"), style = MaterialTheme.typography.labelSmall, color = p.accent)
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        FormActionChip(
                                            label = tr("停用", "Disable"),
                                            onClick = { ecoController.toggleMcpServerEnabled(ctx, srv.name, false) },
                                        )
                                        FormActionChip(
                                            label = tr("移除", "Remove"),
                                            icon = Lucide.Trash2,
                                            onClick = { ecoController.removeMcpServer(ctx, srv.name) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (availablePresets.isNotEmpty()) {
                    ModelsDivider(startIndent = ModelsCardPadding)
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = tr("一键接入官方/热门 MCP 预设（免手写配置）", "One-Tap Curated MCP Presets (Zero-Form)"),
                            style = MaterialTheme.typography.labelSmall,
                            color = p.inkMuted,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            availablePresets.forEach { preset ->
                                FormActionChip(
                                    label = "+ ${tr(preset.titleZh, preset.titleEn)}",
                                    accent = true,
                                    onClick = { ecoController.installMcpPreset(ctx, preset) },
                                )
                            }
                        }
                    }
                }
                }
            }
        }

        // 2. Skills
        item(key = "eco_skills_hdr") {
            ModelsSectionLabel(
                text = tr("Skills 技能（${eco.skills.size}）", "Skills (${eco.skills.size})"),
                trailing = {
                    FormActionChip(
                        label = tr("附加目录", "Extra Roots"),
                        icon = Lucide.FolderPlus,
                        onClick = { showSkillRootsDialog = true },
                    )
                },
            )
        }
        item(key = "eco_skills_card") {
            ModelsCard {
                if (eco.skills.isEmpty()) {
                    Text(
                        text = tr("未发现技能，可通过附加目录加载自定义 SKILL.md。", "No skills found. Add extra roots to load custom SKILL.md folders."),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                } else {
                    Column {
                        eco.skills.forEachIndexed { idx, sk ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            ModelsToggleRow(
                                title = "$${sk.name}",
                                supporting = sk.description.ifBlank { sk.path },
                                checked = sk.enabled,
                                onCheckedChange = { ecoController.toggleSkill(ctx, sk) },
                            )
                        }
                    }
                }
            }
        }

        // 3. Plugins & Marketplaces
        item(key = "eco_plugins_hdr") {
            ModelsSectionLabel(
                text = tr("插件与市场（${eco.plugins.size}）", "Plugins & Marketplaces (${eco.plugins.size})"),
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FormActionChip(
                            label = tr("同步", "Sync"),
                            icon = Lucide.RefreshCw,
                            onClick = { ecoController.reconcilePlugins(ctx) },
                        )
                        FormActionChip(
                            label = tr("添加市场", "Add"),
                            icon = Lucide.Plus,
                            accent = true,
                            onClick = { showAddMarketplaceDialog = true },
                        )
                    }
                },
            )
        }
        item(key = "eco_plugins_search") {
            CodexSearchField(
                value = eco.pluginSearchQuery,
                onValueChange = { ecoController.searchPlugins(it) },
                placeholder = tr("搜索插件市场（plugin/search）…", "Search plugins (plugin/search)…"),
                modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
            )
        }
        item(key = "eco_plugins_card") {
            val listToShow = if (eco.pluginSearchQuery.isNotBlank()) eco.pluginSearchResults else eco.plugins
            ModelsCard {
                Column {
                    if (eco.marketplaces.isNotEmpty() && eco.pluginSearchQuery.isBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = ModelsCardPadding, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            FlowRow(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                eco.marketplaces.forEach { mk ->
                                    TagPill(mk.displayName?.takeIf { it.isNotBlank() } ?: mk.name)
                                }
                            }
                            FormActionChip(
                                label = tr("升级市场", "Upgrade"),
                                onClick = { ecoController.upgradeMarketplaces(ctx) },
                            )
                        }
                        ModelsDivider()
                    }
                    if (listToShow.isEmpty()) {
                        Text(
                            text = if (eco.pluginSearching) {
                                tr("正在检索插件…", "Searching plugins…")
                            } else if (eco.pluginSearchQuery.isNotBlank()) {
                                tr("未找到匹配插件", "No matching plugins")
                            } else {
                                tr("暂无已安装插件", "No plugins installed yet")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            modifier = Modifier.padding(ModelsCardPadding),
                        )
                    } else {
                        listToShow.forEachIndexed { idx, pl ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { ecoController.inspectPlugin(pl) }
                                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = pl.displayTitle,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = p.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (pl.installed) TagPill(tr("已装", "Installed"), tone = p.success)
                                    }
                                    if (pl.displayDescription.isNotBlank()) {
                                        Text(
                                            text = pl.displayDescription,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (pl.installed) {
                                    FormActionChip(
                                        label = tr("卸载", "Remove"),
                                        onClick = { ecoController.uninstallPlugin(ctx, pl.id) },
                                    )
                                } else {
                                    FormActionChip(
                                        label = tr("安装", "Install"),
                                        accent = true,
                                        onClick = { ecoController.installPlugin(ctx, pl) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Apps / Connectors & Hooks
        if (eco.apps.isNotEmpty() || eco.hooks.isNotEmpty()) {
            item(key = "eco_apps_hooks_hdr") {
                ModelsSectionLabel(
                    text = tr(
                        "连接器 Apps（${eco.apps.size}）与 Hooks（${eco.hooks.size}）",
                        "Apps (${eco.apps.size}) & Hooks (${eco.hooks.size})",
                    ),
                )
            }
            item(key = "eco_apps_hooks_card") {
                ModelsCard {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (eco.apps.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                eco.apps.forEach { app ->
                                    TagPill(
                                        text = app.name.ifBlank { app.id },
                                        tone = if (app.isEnabled) p.accent else null,
                                    )
                                }
                            }
                        }
                        if (eco.hooks.isNotEmpty()) {
                            if (eco.apps.isNotEmpty()) ModelsDivider()
                            eco.hooks.take(10).forEach { hook ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(hook.displayTitle, style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp), color = p.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            text = "${hook.event} · ${hook.handlerType}",
                                            style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                            color = p.inkMuted,
                                        )
                                    }
                                    TagPill(
                                        text = if (hook.enabled) tr("启用", "On") else tr("禁用", "Off"),
                                        tone = if (hook.enabled) p.success else null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Experimental Features
        if (eco.experimentalFeatures.isNotEmpty()) {
            item(key = "eco_exp_hdr") {
                ModelsSectionLabel(tr("实验特性（${eco.experimentalFeatures.size}）", "Experimental Features (${eco.experimentalFeatures.size})"))
            }
            item(key = "eco_exp_card") {
                ModelsCard {
                    Column {
                        eco.experimentalFeatures.forEachIndexed { idx, feat ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            ModelsToggleRow(
                                title = feat.displayName?.takeIf { it.isNotBlank() } ?: feat.name,
                                supporting = feat.description.orEmpty().ifBlank { feat.stage },
                                checked = feat.enabled,
                                onCheckedChange = { ecoController.toggleExperimentalFeature(ctx, feat) },
                            )
                        }
                    }
                }
            }
        }
    }

    // Custom-Drawn Sheet: Guided Custom MCP Server Form (HTTP/SSE or Local Stdio -> config/value/write RPC)
    if (showCustomMcpSheet) {
        CodexDesktopSheet(
            title = tr("添加自定义 MCP 服务器", "Add Custom MCP Server"),
            subtitle = tr("通过官方 config/value/write RPC 写入并热重载", "Writes via config/value/write RPC & hot-reloads"),
            icon = Lucide.Plug,
            onDismiss = { showCustomMcpSheet = false },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CodexDesktopSegmentedControl(
                    labels = listOf(tr("远程 HTTP / SSE", "Remote HTTP / SSE"), tr("本地 Stdio 命令", "Local Stdio")),
                    selectedIndex = customMcpMode,
                    onSelect = { customMcpMode = it },
                )
                CodexInsetField(
                    value = customMcpName,
                    onValueChange = { customMcpName = it },
                    placeholder = tr("服务器名称（如 linear / postgres）", "Server name (e.g. linear, postgres)"),
                    clearable = true,
                )
                CodexInsetField(
                    value = customMcpTarget,
                    onValueChange = { customMcpTarget = it },
                    placeholder = if (customMcpMode == 0) "https://mcp.example.com/sse" else "npx",
                    clearable = true,
                )
                if (customMcpMode == 0) {
                    CodexInsetField(
                        value = customMcpBearerEnv,
                        onValueChange = { customMcpBearerEnv = it },
                        placeholder = tr("可选 Bearer Token 环境变量名（如 LINEAR_API_KEY）", "Optional bearer_token_env_var (e.g. LINEAR_API_KEY)"),
                        clearable = true,
                    )
                } else {
                    CodexInsetField(
                        value = customMcpArgs,
                        onValueChange = { customMcpArgs = it },
                        placeholder = tr("命令参数（空格分隔，如 -y @modelcontextprotocol/server-github）", "Arguments (space-separated, e.g. -y @scope/mcp-server)"),
                        clearable = true,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FormActionChip(
                        label = tr("取消", "Cancel"),
                        onClick = { showCustomMcpSheet = false },
                    )
                    FormActionChip(
                        label = tr("保存并热重载", "Save & Reload"),
                        icon = Lucide.Check,
                        onClick = {
                            ecoController.addCustomMcpServer(
                                context = ctx,
                                name = customMcpName,
                                isRemoteHttp = customMcpMode == 0,
                                urlOrCommand = customMcpTarget,
                                argsLine = customMcpArgs,
                                bearerEnvVar = customMcpBearerEnv,
                            )
                            customMcpName = ""
                            customMcpTarget = ""
                            customMcpArgs = ""
                            customMcpBearerEnv = ""
                            showCustomMcpSheet = false
                        },
                    )
                }
            }
        }
    }

    // Custom-Drawn Dialog: Add Extra Skill Roots
    if (showSkillRootsDialog) {
        CodexDesktopDialog(
            title = tr("设置 Skills 附加扫描目录", "Set Extra Skill Roots"),
            subtitle = tr("每行一个绝对路径（留空则清除附加目录）", "One absolute path per line (empty clears)"),
            icon = Lucide.Sparkles,
            onDismiss = { showSkillRootsDialog = false },
            confirmLabel = tr("保存", "Save"),
            onConfirm = {
                ecoController.setSkillExtraRoots(ctx, skillRootsDraft)
                showSkillRootsDialog = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = skillRootsDraft,
                onValueChange = { skillRootsDraft = it },
                placeholder = "/home/user/.agents/skills",
                singleLine = false,
                minHeight = 76.dp,
            )
        }
    }

    // Custom-Drawn Dialog: Add Plugin Marketplace
    if (showAddMarketplaceDialog) {
        CodexDesktopDialog(
            title = tr("添加插件市场", "Add Plugin Marketplace"),
            icon = Lucide.Plug,
            onDismiss = { showAddMarketplaceDialog = false },
            confirmLabel = tr("添加", "Add"),
            confirmEnabled = marketplaceSourceDraft.isNotBlank(),
            onConfirm = {
                ecoController.addMarketplace(ctx, marketplaceSourceDraft, marketplaceRefDraft)
                marketplaceSourceDraft = ""
                marketplaceRefDraft = ""
                showAddMarketplaceDialog = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CodexInsetField(
                    value = marketplaceSourceDraft,
                    onValueChange = { marketplaceSourceDraft = it },
                    placeholder = tr("Git 仓库 URL 或本地路径", "Git URL or local path"),
                )
                CodexInsetField(
                    value = marketplaceRefDraft,
                    onValueChange = { marketplaceRefDraft = it },
                    placeholder = tr("可选分支 / Tag（如 main）", "Optional branch / tag (e.g. main)"),
                )
            }
        }
    }

    // Custom-Drawn Dialog: Plugin Detail (`plugin/read` — 1:1 official components)
    eco.selectedPluginDetail?.let { detail ->
        val subtitleParts = listOfNotNull(
            detail.marketplaceName.takeIf { it.isNotBlank() },
            detail.developerName?.takeIf { it.isNotBlank() },
            detail.category?.takeIf { it.isNotBlank() },
        )
        val hasAnyComponent = detail.skills.isNotEmpty() ||
            detail.apps.isNotEmpty() ||
            detail.appNames.isNotEmpty() ||
            detail.appTemplates.isNotEmpty() ||
            detail.mcpServers.isNotEmpty() ||
            detail.hookEvents.isNotEmpty() ||
            detail.scheduledTasks.isNotEmpty()

        CodexDesktopDialog(
            title = detail.summary.displayTitle,
            subtitle = subtitleParts.joinToString(" · ").takeIf { it.isNotBlank() },
            icon = Lucide.Plug,
            onDismiss = { ecoController.clearPluginDetail() },
            confirmLabel = if (detail.summary.installed) tr("卸载", "Uninstall") else tr("安装", "Install"),
            confirmDestructive = detail.summary.installed,
            onConfirm = {
                if (detail.summary.installed) {
                    ecoController.uninstallPlugin(ctx, detail.summary.id)
                } else {
                    ecoController.installPlugin(ctx, detail.summary)
                }
                ecoController.clearPluginDetail()
            },
            cancelLabel = tr("关闭", "Close"),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val desc = detail.description?.takeIf { it.isNotBlank() } ?: detail.summary.displayDescription
                if (desc.isNotBlank()) {
                    Text(desc, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                }

                if (detail.capabilities.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        detail.capabilities.forEach { cap -> TagPill(cap) }
                    }
                }

                if (detail.skills.isNotEmpty()) {
                    PluginDetailSectionBlock(
                        title = tr("技能 (${detail.skills.size})", "Skills (${detail.skills.size})"),
                    ) {
                        detail.skills.forEach { sk ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "$${sk.name}",
                                        style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    if (detail.onboardingSkillName == sk.name) {
                                        TagPill(tr("引导", "Onboarding"), tone = p.accent)
                                    }
                                    if (!sk.enabled) {
                                        TagPill(tr("已停用", "Disabled"))
                                    }
                                }
                                if (sk.displayDescription.isNotBlank()) {
                                    Text(
                                        text = sk.displayDescription,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                    )
                                }
                            }
                        }
                    }
                }

                val resolvedApps = detail.apps.ifEmpty {
                    detail.appNames.map { app.codex.protocol.PluginAppInfo(name = it) }
                }
                if (resolvedApps.isNotEmpty()) {
                    PluginDetailSectionBlock(
                        title = tr("连接器 Apps (${resolvedApps.size})", "Apps (${resolvedApps.size})"),
                    ) {
                        resolvedApps.forEach { appItem ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = appItem.name,
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                            color = p.ink,
                                        )
                                        appItem.category?.takeIf { it.isNotBlank() }?.let { TagPill(it) }
                                    }
                                    appItem.description?.takeIf { it.isNotBlank() }?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                        )
                                    }
                                }
                                appItem.installUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                    FormActionChip(
                                        label = tr("去授权", "Connect"),
                                        accent = true,
                                        onClick = {
                                            runCatching {
                                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                if (detail.appTemplates.isNotEmpty()) {
                    PluginDetailSectionBlock(
                        title = tr("连接器模板 (${detail.appTemplates.size})", "App Templates (${detail.appTemplates.size})"),
                    ) {
                        detail.appTemplates.forEach { tpl ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = tpl.name,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    tpl.category?.takeIf { it.isNotBlank() }?.let { TagPill(it) }
                                    tpl.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                                        val reasonLabel = when (reason) {
                                            "NOT_CONFIGURED_FOR_WORKSPACE" -> tr("工作区未配置", "Unconfigured")
                                            "NO_ACTIVE_WORKSPACE" -> tr("无活动工作区", "No workspace")
                                            else -> reason
                                        }
                                        TagPill(reasonLabel, tone = p.warning)
                                    }
                                }
                                tpl.description?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                                }
                            }
                        }
                    }
                }

                if (detail.mcpServers.isNotEmpty()) {
                    PluginDetailSectionBlock(
                        title = tr("MCP 服务器 (${detail.mcpServers.size})", "MCP Servers (${detail.mcpServers.size})"),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            detail.mcpServers.forEach { srv -> TagPill(srv, tone = p.accent) }
                        }
                    }
                }

                if (detail.hookEvents.isNotEmpty()) {
                    PluginDetailSectionBlock(
                        title = tr("钩子 Hooks (${detail.hookEvents.size})", "Hooks (${detail.hookEvents.size})"),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            detail.hookEvents.forEach { ev -> TagPill(ev) }
                        }
                    }
                }

                if (detail.scheduledTasks.isNotEmpty()) {
                    PluginDetailSectionBlock(
                        title = tr("定时任务 (${detail.scheduledTasks.size})", "Scheduled Tasks (${detail.scheduledTasks.size})"),
                    ) {
                        detail.scheduledTasks.forEach { task ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = task.name,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    if (task.scheduleSummary.isNotBlank()) {
                                        TagPill(task.scheduleSummary)
                                    }
                                }
                                if (task.prompt.isNotBlank()) {
                                    Text(
                                        text = task.prompt,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                if (!hasAnyComponent) {
                    Text(
                        text = tr("该插件未声明额外组件。", "No bundled components declared."),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                    )
                }

                if (detail.defaultPrompts.isNotEmpty()) {
                    PluginDetailSectionBlock(
                        title = tr("推荐开场词", "Starter Prompts"),
                    ) {
                        detail.defaultPrompts.forEach { prompt ->
                            Text(
                                text = "• $prompt",
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkSecondary,
                            )
                        }
                    }
                }

                detail.websiteUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        FormActionChip(
                            label = tr("访问主页", "Website"),
                            onClick = {
                                runCatching {
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    // Custom-Drawn Dialog: Post-Install Apps Needing Auth (`plugin/install` -> `appsNeedingAuth`)
    if (eco.pendingPluginAuthApps.isNotEmpty()) {
        CodexDesktopDialog(
            title = tr("需要授权连接器", "Connector Authorization Required"),
            subtitle = tr(
                "插件已安装，以下连接器需要完成授权后才能调用。",
                "Plugin installed. Authorize these connectors before using them.",
            ),
            icon = Lucide.Plug,
            onDismiss = { ecoController.clearPendingPluginAuth() },
            confirmLabel = tr("完成", "Done"),
            onConfirm = { ecoController.clearPendingPluginAuth() },
            cancelLabel = tr("稍后", "Later"),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                eco.pendingPluginAuthApps.forEach { appItem ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(p.surfaceWell)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = appItem.name,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = p.ink,
                            )
                            appItem.description?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                            }
                        }
                        appItem.installUrl?.takeIf { it.isNotBlank() }?.let { url ->
                            FormActionChip(
                                label = tr("去授权", "Authorize"),
                                accent = true,
                                onClick = {
                                    runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // Custom-Drawn Dialog: MCP Tool Call
    mcpToolTarget?.let { (server, tool) ->
        CodexDesktopDialog(
            title = "$server / $tool",
            subtitle = tr("输入 JSON 参数对象后调用 MCP 工具", "JSON arguments object for MCP tool call"),
            icon = Lucide.Wrench,
            onDismiss = { mcpToolTarget = null },
            confirmLabel = tr("执行", "Run"),
            onConfirm = {
                ecoController.callMcpTool(server, tool, mcpToolArgsDraft)
                mcpToolTarget = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = mcpToolArgsDraft,
                onValueChange = { mcpToolArgsDraft = it },
                placeholder = "{}",
                singleLine = false,
                minHeight = 84.dp,
            )
        }
    }

    // Custom-Drawn Dialog: MCP Resource / Tool Inspection Output
    if (!eco.mcpInspectionOutput.isNullOrBlank()) {
        CodexDesktopDialog(
            title = eco.mcpInspectionTitle.orEmpty(),
            icon = Lucide.Plug,
            onDismiss = { ecoController.clearMcpInspection() },
            confirmLabel = tr("关闭", "Close"),
            onConfirm = { ecoController.clearMcpInspection() },
            cancelLabel = tr("完成", "Done"),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.surfaceWell)
                    .padding(10.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = eco.mcpInspectionOutput.orEmpty(),
                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                    color = p.ink,
                )
            }
        }
    }
}

/**
 * Tab 2 (System & Runtime): Dual-OS Runtime Environment (Ubuntu 24.04 4-Engine / Native Termux),
 * Remote Control Pairing & Paired Clients, External Agent Config Import,
 * Memory / Rollout / Live Diagnostics / Feedback, and atomic `config.toml` Editor.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexSettingsSystemTab(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    rt: CodexRuntimeController.RuntimeUiState,
    rtController: CodexRuntimeController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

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
        // 1. Dual-OS Runtime Environment (cleanly housed inside Settings!)
        item(key = "sys_runtime_hdr") {
            ModelsSectionLabel(tr("双系统运行环境", "Dual-OS Runtime Environment"))
        }
        item(key = "sys_runtime_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.HardDrive, null, tint = p.accent, modifier = Modifier.size(15.dp))
                        Text(
                            text = tr("Ubuntu 24.04 与 Native Termux 物理平级隔离", "Isolated Ubuntu 24.04 & Native Termux runtimes"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkSecondary,
                        )
                    }
                    CodexSegmentedTrack(
                        options = listOf("Ubuntu 24.04", "Native Termux"),
                        selectedIndex = if (rt.activeSystem == GuestSystem.Ubuntu) 0 else 1,
                        onSelect = { idx ->
                            rtController.switchSystem(ctx, if (idx == 0) GuestSystem.Ubuntu else GuestSystem.Termux)
                        },
                    )
                    if (rt.activeSystem == GuestSystem.Ubuntu) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = tr("容器引擎", "Container Engine"),
                                style = MaterialTheme.typography.labelSmall,
                                color = p.inkMuted,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                GuestEngine.entries.forEach { engine ->
                                    CodexChip(
                                        text = engine.name,
                                        selected = rt.activeEngine == engine,
                                        onClick = { rtController.selectEngine(ctx, engine) },
                                    )
                                }
                            }
                        }
                    }
                    // Status badges for both isolated systems + Code Mode / Node telemetry
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val ubuntuBadge = if (rt.ubuntuInstalled) tr("Ubuntu 已就绪", "Ubuntu Ready") else tr("Ubuntu 未部署", "Ubuntu Not Installed")
                        val termuxBadge = when {
                            !rt.termuxCapability.supported -> tr("Termux 需 sideload28", "Termux needs sideload28")
                            rt.termuxInstalled -> tr("Termux 已就绪", "Termux Ready")
                            else -> tr("Termux 未部署", "Termux Not Installed")
                        }
                        CodexChip(text = ubuntuBadge, selected = rt.ubuntuInstalled, onClick = {})
                        CodexChip(text = termuxBadge, selected = rt.termuxInstalled, onClick = {})
                        if (rt.codeModeHostPresent) {
                            CodexChip(text = "Code Mode", selected = true, onClick = {})
                        }
                        if (rt.activeSystem == GuestSystem.Termux && !rt.termuxNodePresent && rt.phase == CodexRuntimeController.BootPhase.Ready) {
                            CodexChip(
                                text = tr("缺少 Node (点击修复)", "Node Missing (Repair)"),
                                selected = false,
                                onClick = { rtController.boot(ctx, repair = true, presentOverlay = true) },
                            )
                        }
                    }
                    if (rt.phase == CodexRuntimeController.BootPhase.Booting) {
                        val pct = (rt.progressFraction * 100f).toInt().coerceIn(0, 99)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "${rt.stepLabel.ifBlank { tr("正在部署…", "Provisioning…") }} ($pct%)",
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                color = p.accent,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = tr("查看进度", "Details"),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                                modifier = Modifier.clickable { rtController.expandSetupOverlay() },
                            )
                        }
                    } else {
                        Text(
                            text = rt.stepDetail.ifBlank { rt.stepLabel }.ifBlank { "${rt.activeSystem.name} · ${rt.activeEngine.name}" },
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.inkMuted,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryAction(
                            text = tr("重启服务", "Restart Server"),
                            modifier = Modifier.weight(1f),
                            onClick = { rtController.restartAppServer(ctx) },
                        )
                        SecondaryAction(
                            text = tr("无损修复", "Repair Runtime"),
                            modifier = Modifier.weight(1f),
                            onClick = { rtController.boot(ctx, repair = true, presentOverlay = true) },
                        )
                    }
                }
            }
        }

        // 2. Remote Control & Paired Clients
        item(key = "sys_remote_hdr") {
            ModelsSectionLabel(tr("远程控制与已配对设备", "Remote Control & Paired Devices"))
        }
        item(key = "sys_remote_card") {
            ModelsCard {
                Column {
                    val rcEnabled = eco.remoteControl?.enabled == true
                    ModelsToggleRow(
                        title = tr("启用 Codex 远程控制", "Enable Codex Remote Control"),
                        supporting = tr(
                            "状态：${eco.remoteControl?.status ?: "disabled"} · 已连接 ${eco.remoteClients.size} 台设备",
                            "Status: ${eco.remoteControl?.status ?: "disabled"} · ${eco.remoteClients.size} client(s)",
                        ),
                        checked = rcEnabled,
                        onCheckedChange = { ecoController.toggleRemoteControl(ctx, it) },
                    )
                    ModelsDivider()
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        eco.remotePairing?.let { pair ->
                            val code = pair.displayCode
                            if (!code.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(p.accentSoft)
                                        .border(0.5.dp, p.accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = if (pair.claimed) tr("已配对成功", "Paired") else tr("手动配对码", "Pairing Code"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = p.accent,
                                        )
                                        Text(
                                            text = code,
                                            style = CodexTabularMonoStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                                            color = p.ink,
                                        )
                                    }
                                    FormActionChip(
                                        label = tr("复制", "Copy"),
                                        icon = Lucide.Copy,
                                        onClick = {
                                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("Codex Pairing Code", code))
                                        },
                                    )
                                    FormActionChip(
                                        label = tr("检查", "Check"),
                                        accent = true,
                                        onClick = { ecoController.checkRemotePairingStatus(ctx) },
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FormActionChip(
                                label = tr("生成配对码", "Generate Pairing Code"),
                                icon = Lucide.Server,
                                accent = true,
                                onClick = { ecoController.startRemotePairing() },
                            )
                        }
                        if (eco.remoteClients.isNotEmpty()) {
                            ModelsDivider()
                            eco.remoteClients.forEach { rc ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(rc.label, style = MaterialTheme.typography.bodyMedium, color = p.ink)
                                        val meta = listOfNotNull(rc.platform, rc.osVersion, rc.appVersion).joinToString(" · ")
                                        if (meta.isNotBlank()) {
                                            Text(meta, style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp), color = p.inkMuted)
                                        }
                                    }
                                    FormActionChip(
                                        label = tr("撤销", "Revoke"),
                                        onClick = { ecoController.revokeRemoteClient(ctx, rc) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. External Agent Config Detection & Import
        if (eco.externalConfigs.isNotEmpty() || eco.importHistories.isNotEmpty()) {
            item(key = "sys_ext_cfg_hdr") {
                ModelsSectionLabel(
                    text = tr("外部代理配置迁移（${eco.externalConfigs.size}）", "External Config Migration (${eco.externalConfigs.size})"),
                )
            }
            item(key = "sys_ext_cfg_card") {
                ModelsCard {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        eco.externalConfigs.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.displayLabel, style = MaterialTheme.typography.labelMedium, color = p.ink)
                                    Text(item.description.ifBlank { item.cwd.orEmpty() }, style = MaterialTheme.typography.bodySmall, color = p.inkMuted, maxLines = 2)
                                }
                                FormActionChip(
                                    label = tr("导入", "Import"),
                                    accent = true,
                                    onClick = { ecoController.importExternalConfigs(ctx, listOf(item)) },
                                )
                            }
                        }
                        if (eco.externalConfigs.size > 1) {
                            PrimaryAction(
                                text = tr("一键全部导入（${eco.externalConfigs.size}）", "Import All (${eco.externalConfigs.size})"),
                                fullWidth = true,
                                onClick = { ecoController.importExternalConfigs(ctx, eco.externalConfigs) },
                            )
                        }
                        if (eco.importHistories.isNotEmpty()) {
                            Text(
                                text = tr(
                                    "历史导入记录：${eco.importHistories.size} 次",
                                    "Import history: ${eco.importHistories.size} run(s)",
                                ),
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.inkMuted,
                            )
                        }
                    }
                }
            }
        }

        // 4. Memory, Storage, Diagnostics & Feedback
        item(key = "sys_diag_hdr") {
            ModelsSectionLabel(
                text = tr("记忆库、诊断与反馈", "Memory, Diagnostics & Feedback"),
                trailing = {
                    FormActionChip(
                        label = tr("刷新诊断", "Refresh"),
                        icon = Lucide.Activity,
                        onClick = { ecoController.refreshDiagnostics() },
                    )
                },
            )
        }
        item(key = "sys_diag_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    eco.memoryStatus?.let { mem ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tr("跨会话记忆库", "Cross-Thread Memory"),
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
                        ) {
                            Text(
                                text = buildString {
                                    append("PID ${diag.pid}")
                                    if (rssMb != null) append(" · RSS ${rssMb}MB")
                                    if (footMb != null) append(" · Foot ${footMb}MB")
                                },
                                style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                color = p.inkSecondary,
                            )
                            Text(
                                text = "${diag.gauges.size} gauges",
                                style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                color = p.inkMuted,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SecondaryAction(
                            text = tr("压缩日志", "Compress Logs"),
                            modifier = Modifier.weight(1f),
                            onClick = { ecoController.compressRollout(ctx) },
                        )
                        DestructiveAction(
                            text = tr("重置记忆库", "Reset Memory"),
                            modifier = Modifier.weight(1f),
                            onClick = { ecoController.resetMemory(ctx) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FormActionChip(
                            label = tr("提交反馈 / 导出诊断包", "Send / Save Feedback"),
                            icon = Lucide.MessageSquare,
                            accent = true,
                            onClick = { showFeedbackDialog = true },
                        )
                    }
                }
            }
        }

        // 5. ~/.codex/config.toml Atomic Editor + Android Keep-Alive
        item(key = "sys_config_hdr") {
            ModelsSectionLabel(tr("配置文件与后台保活", "config.toml & Background Keep-Alive"))
        }
        item(key = "sys_config_card") {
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        PrimaryAction(
                            text = tr("编辑 config.toml", "Edit config.toml"),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                configDraft = eco.configTomlContent
                                showConfigEditor = true
                            },
                        )
                        SecondaryAction(
                            text = tr("忽略电池优化", "Battery Whitelist"),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                            data = Uri.parse("package:${ctx.packageName}")
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        },
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    // Custom-Drawn Dialog: Atomic config.toml Editor
    if (showConfigEditor) {
        CodexDesktopDialog(
            title = "~/.codex/config.toml",
            subtitle = tr("高级原始配置（原子写入）", "Advanced raw configuration (atomic save)"),
            icon = Lucide.FileCode2,
            onDismiss = { showConfigEditor = false },
            confirmLabel = tr("原子保存", "Save"),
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
                minHeight = 220.dp,
                monospace = true,
            )
        }
    }

    // Custom-Drawn Dialog: Feedback Upload / Local Save (`feedback/upload` & `feedback/save`)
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
private fun PluginDetailSectionBlock(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val p = LocalCodexPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(p.surfaceWell)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = p.inkSecondary,
        )
        content()
    }
}
