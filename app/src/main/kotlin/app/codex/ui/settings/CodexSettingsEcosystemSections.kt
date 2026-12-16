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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import app.codex.protocol.PluginDetailInfo
import app.codex.protocol.SkillMetadata
import app.codex.ui.chat.CodexDesktopDialog
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSearchField
import app.codex.ui.models.CodexSegmentedTrack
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
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.FolderPlus
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Wrench

/**
 * 4-Tab Extensions Hub opened from Deck 0 Sidebar (`CodexRoute.Ecosystem`).
 * Delegates directly to the exact same dedicated managers used by Settings drill-down pages.
 */
@Composable
internal fun CodexSettingsEcosystemHub(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    var activeTab by remember { mutableIntStateOf(0) }
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ModelsPageHorizontal, vertical = 6.dp),
        ) {
            CodexSegmentedTrack(
                options = listOf(
                    "MCP",
                    "Skills",
                    tr("插件", "Plugins"),
                    tr("实验", "Labs"),
                ),
                selectedIndex = activeTab,
                onSelect = { activeTab = it },
            )
        }
        when (activeTab) {
            0 -> McpServersManagerView(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            1 -> SkillsManagerView(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            2 -> PluginsAppsManagerView(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            else -> HooksFeaturesManagerView(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

/**
 * Dedicated Skills Manager (`skills/list`, `skills/list(forceReload = true)`,
 * `skills/config/write`, `skills/extraRoots/set`) + tap-to-inspect Skill Detail Dialog.
 */
@Composable
internal fun SkillsManagerView(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    var searchQuery by remember { mutableStateOf("") }
    var showExtraRootsDialog by remember { mutableStateOf(false) }
    var extraRootsDraft by remember { mutableStateOf("") }
    var inspectingSkill by remember { mutableStateOf<SkillMetadata?>(null) }

    val enabledCount = remember(eco.skills) { eco.skills.count { it.enabled } }
    val filteredSkills = remember(eco.skills, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) eco.skills
        else eco.skills.filter { s ->
            s.displayName.contains(q, ignoreCase = true) ||
                s.name.contains(q, ignoreCase = true) ||
                s.displayDescription.contains(q, ignoreCase = true) ||
                s.scope.contains(q, ignoreCase = true) ||
                s.path.contains(q, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "skills_action_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = tr("Codex Skills 技能库", "Codex Skills Library"),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = p.ink,
                            )
                            Text(
                                text = tr(
                                    "已启用 $enabledCount / ${eco.skills.size} 项 · 对话中输入 \$技能名 随时调用",
                                    "$enabledCount / ${eco.skills.size} active · invoke with \$skill in chat",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                        if (eco.skills.isNotEmpty()) {
                            TagPill("$enabledCount/${eco.skills.size}", tone = if (enabledCount > 0) p.success else null)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PrimaryAction(
                            text = tr("配置扫描目录", "Extra Roots"),
                            modifier = Modifier.weight(1.1f),
                            onClick = { showExtraRootsDialog = true },
                        )
                        SecondaryAction(
                            text = tr("强制重扫", "Force Reload"),
                            modifier = Modifier.weight(0.9f),
                            onClick = { ecoController.forceReloadSkills(ctx) },
                        )
                    }
                }
            }
        }

        if (eco.skills.size > 4) {
            item(key = "skills_search") {
                CodexSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = tr("搜索技能名称、作用域或路径…", "Search skills by name, scope, or path…"),
                    modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                )
            }
        }

        item(key = "skills_list_hdr") {
            ModelsSectionLabel(tr("已发现技能（${filteredSkills.size}）", "Discovered Skills (${filteredSkills.size})"))
        }

        if (filteredSkills.isEmpty()) {
            item(key = "skills_empty") {
                ModelsCard {
                    Text(
                        text = if (eco.skills.isEmpty()) {
                            tr(
                                "尚未发现技能。将 SKILL.md 放入 ~/.codex/skills 或工作区 .codex/skills，然后点击「强制重扫」。",
                                "No skills found yet. Place SKILL.md under ~/.codex/skills or workspace .codex/skills, then tap Force Reload.",
                            )
                        } else {
                            tr("没有匹配的技能", "No matching skills")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                }
            }
        } else {
            item(key = "skills_list_card") {
                ModelsCard {
                    Column {
                        filteredSkills.forEachIndexed { idx, skill ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { inspectingSkill = skill }
                                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = skill.displayName,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = if (skill.enabled) p.ink else p.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (skill.scope.isNotBlank()) {
                                            TagPill(skill.scope)
                                        }
                                        if (!skill.pluginId.isNullOrBlank()) {
                                            TagPill(tr("插件", "plugin"), tone = p.accent)
                                        }
                                    }
                                    val desc = skill.displayDescription
                                    if (desc.isNotBlank()) {
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Switch(
                                    checked = skill.enabled,
                                    onCheckedChange = { ecoController.toggleSkill(ctx, skill) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = p.bg,
                                        checkedTrackColor = p.accent,
                                        uncheckedThumbColor = p.inkMuted,
                                        uncheckedTrackColor = p.surfaceWell,
                                        uncheckedBorderColor = p.border,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExtraRootsDialog) {
        CodexDesktopDialog(
            title = tr("额外 Skills 扫描目录", "Extra Skill Roots"),
            subtitle = tr("每行一个绝对路径（同步写入 skills/extraRoots/set）", "One absolute directory path per line"),
            icon = Lucide.FolderPlus,
            onDismiss = { showExtraRootsDialog = false },
            confirmLabel = tr("保存并扫描", "Save & Scan"),
            onConfirm = {
                ecoController.setSkillExtraRoots(ctx, extraRootsDraft)
                showExtraRootsDialog = false
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            CodexInsetField(
                value = extraRootsDraft,
                onValueChange = { extraRootsDraft = it },
                placeholder = "/root/.codex/skills\n/root/projects/my-skills",
                singleLine = false,
                minHeight = 96.dp,
            )
        }
    }

    inspectingSkill?.let { skill ->
        CodexDesktopDialog(
            title = skill.displayName,
            subtitle = listOfNotNull(
                skill.scope.takeIf { it.isNotBlank() },
                skill.pluginId?.takeIf { it.isNotBlank() }?.let { "plugin: $it" },
            ).joinToString(" · ").ifBlank { null },
            icon = Lucide.Sparkles,
            onDismiss = { inspectingSkill = null },
            confirmLabel = tr("复制路径", "Copy Path"),
            onConfirm = {
                if (skill.path.isNotBlank()) {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Skill Path", skill.path))
                }
                inspectingSkill = null
            },
            cancelLabel = tr("关闭", "Close"),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (skill.description.isNotBlank()) {
                    Text(
                        text = skill.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkSecondary,
                    )
                }
                if (skill.path.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.surfaceWell)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = skill.path,
                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                            color = p.ink,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dedicated Plugins, Marketplaces & Apps/Connectors Manager.
 * Wires: `plugin/list`, `plugin/search`, `plugin/read`, `plugin/install`, `plugin/uninstall`,
 * `plugin/reconcile`, `marketplace/add`, `marketplace/upgrade`, `marketplace/remove`,
 * `app/list`, `app/installed`, `app/read`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PluginsAppsManagerView(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    var showAddMarketplaceDialog by remember { mutableStateOf(false) }
    var marketplaceSourceDraft by remember { mutableStateOf("") }
    var marketplaceRefDraft by remember { mutableStateOf("") }
    var pendingRemoveMarketplace by remember { mutableStateOf<String?>(null) }
    var showPluginShareDialog by remember { mutableStateOf(false) }
    var sharePluginIdDraft by remember { mutableStateOf("") }
    var shareIdDraft by remember { mutableStateOf("") }
    var shareTargetsDraft by remember { mutableStateOf("") }
    var shareOutputText by remember { mutableStateOf("") }
    var pluginSkillNameDraft by remember { mutableStateOf("") }

    val installedAppsById = remember(eco.installedApps) {
        eco.installedApps.associateBy { it.id }
    }
    val displayedPlugins = if (eco.pluginSearchQuery.isNotBlank()) eco.pluginSearchResults else eco.plugins

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Plugin Marketplaces
        item(key = "pm_markets_hdr") {
            ModelsSectionLabel(
                text = tr("插件市场（${eco.marketplaces.size}）", "Plugin Marketplaces (${eco.marketplaces.size})"),
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FormActionChip(
                            label = tr("添加", "Add"),
                            icon = Lucide.Plus,
                            accent = true,
                            onClick = { showAddMarketplaceDialog = true },
                        )
                        FormActionChip(
                            label = tr("升级", "Upgrade"),
                            onClick = { ecoController.upgradeMarketplaces(ctx) },
                        )
                        FormActionChip(
                            label = tr("同步", "Sync"),
                            onClick = { ecoController.reconcilePlugins(ctx) },
                        )
                    }
                },
            )
        }
        item(key = "pm_markets_card") {
            ModelsCard {
                if (eco.marketplaces.isEmpty()) {
                    Text(
                        text = tr(
                            "暂无自定义插件市场。点击右上角「添加」输入 GitHub 仓库或目录路径即可接入。",
                            "No marketplaces added yet. Tap 'Add' to register a GitHub repo or local path.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                } else {
                    Column {
                        eco.marketplaces.forEachIndexed { idx, market ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = ModelsCardPadding, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = market.name,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = p.ink,
                                    )
                                    val meta = buildString {
                                        append(tr("${market.plugins.size} 个插件", "${market.plugins.size} plugin(s)"))
                                        market.path?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                                    }
                                    Text(
                                        text = meta,
                                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                        color = p.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                FormActionChip(
                                    label = tr("移除", "Remove"),
                                    icon = Lucide.Trash2,
                                    onClick = { pendingRemoveMarketplace = market.name },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Plugins Search & List
        item(key = "pm_plugins_hdr") {
            ModelsSectionLabel(
                text = tr("插件目录（${displayedPlugins.size}）", "Plugins (${displayedPlugins.size})"),
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FormActionChip(
                            label = tr("已安装", "Installed"),
                            onClick = { ecoController.refreshInstalledPlugins() },
                        )
                        FormActionChip(
                            label = tr("分享 / 技能", "Share / Skill"),
                            accent = true,
                            onClick = { showPluginShareDialog = true },
                        )
                    }
                },
            )
        }
        item(key = "pm_plugins_search") {
            CodexSearchField(
                value = eco.pluginSearchQuery,
                onValueChange = { ecoController.searchPlugins(it) },
                placeholder = tr("实时检索插件市场（plugin/search）…", "Search plugin catalog (plugin/search)…"),
                modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
            )
        }
        if (displayedPlugins.isEmpty()) {
            item(key = "pm_plugins_empty") {
                ModelsCard {
                    Text(
                        text = if (eco.pluginSearching) {
                            tr("正在检索插件目录…", "Searching plugins…")
                        } else if (eco.pluginSearchQuery.isNotBlank()) {
                            tr("未找到匹配插件", "No plugins matched your query")
                        } else {
                            tr("当前市场暂无可用插件", "No plugins available in configured marketplaces")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                }
            }
        } else {
            item(key = "pm_plugins_card") {
                ModelsCard {
                    Column {
                        displayedPlugins.forEachIndexed { idx, plugin ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { ecoController.inspectPlugin(plugin) }
                                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = plugin.displayTitle,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = p.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (plugin.installed) {
                                            TagPill(
                                                text = if (plugin.enabled) tr("已启用", "Active") else tr("已安装", "Installed"),
                                                tone = if (plugin.enabled) p.success else p.accent,
                                            )
                                        }
                                        if (plugin.marketplaceName.isNotBlank()) {
                                            TagPill(plugin.marketplaceName)
                                        }
                                    }
                                    if (plugin.displayDescription.isNotBlank()) {
                                        Text(
                                            text = plugin.displayDescription,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (plugin.installed) {
                                    FormActionChip(
                                        label = tr("卸载", "Uninstall"),
                                        onClick = { ecoController.uninstallPlugin(ctx, plugin.id) },
                                    )
                                } else {
                                    FormActionChip(
                                        label = tr("安装", "Install"),
                                        accent = true,
                                        onClick = { ecoController.installPlugin(ctx, plugin) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Apps & Connectors (`app/list` + `app/installed` + interactive `app/read`)
        item(key = "pm_apps_hdr") {
            ModelsSectionLabel(
                text = tr(
                    "连接器与 Apps（${eco.apps.size}）",
                    "Apps & Connectors (${eco.apps.size})",
                ),
            )
        }
        item(key = "pm_apps_card") {
            ModelsCard {
                if (eco.apps.isEmpty()) {
                    Text(
                        text = tr(
                            "暂无可用连接器。登录官方账号或安装插件后，可在此检视每个连接器的工具列表与授权状态。",
                            "No connectors available yet. Sign in or install a plugin to inspect connector tools and authorization.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                } else {
                    Column {
                        eco.apps.forEachIndexed { idx, appInfo ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            val installed = installedAppsById[appInfo.id]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { ecoController.inspectApp(appInfo.id) }
                                    .padding(horizontal = ModelsCardPadding, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = appInfo.name.ifBlank { appInfo.id },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = p.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        when {
                                            installed != null && installed.callable -> TagPill(tr("已连接", "Connected"), tone = p.success)
                                            appInfo.isEnabled -> TagPill(tr("已启用", "Enabled"), tone = p.accent)
                                            appInfo.isAccessible -> TagPill(tr("可授权", "Available"))
                                        }
                                    }
                                    appInfo.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // Add Marketplace Dialog
    if (showAddMarketplaceDialog) {
        CodexDesktopDialog(
            title = tr("添加插件市场", "Add Plugin Marketplace"),
            subtitle = tr("支持 GitHub owner/repo、Git URL 或本地绝对路径", "GitHub owner/repo, Git URL, or local directory path"),
            icon = Lucide.Plus,
            onDismiss = { showAddMarketplaceDialog = false },
            confirmLabel = tr("添加", "Add"),
            confirmEnabled = marketplaceSourceDraft.trim().isNotEmpty(),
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
                    placeholder = "owner/repo",
                    singleLine = true,
                )
                CodexInsetField(
                    value = marketplaceRefDraft,
                    onValueChange = { marketplaceRefDraft = it },
                    placeholder = tr("分支或标签（可选，例如 main）", "Branch or tag (optional, e.g. main)"),
                    singleLine = true,
                )
            }
        }
    }

    if (showPluginShareDialog) {
        CodexDesktopDialog(
            title = tr("插件分享与技能读取", "Plugin Share & Skill Reader"),
            subtitle = tr("支持 plugin/share/* 分享协作与 plugin/skill/read 检视", "Manage plugin shares and inspect plugin skills"),
            icon = Lucide.Plug,
            onDismiss = { showPluginShareDialog = false },
            confirmLabel = tr("列出分享", "List Shares"),
            onConfirm = {
                ecoController.listPluginShares { shareOutputText = it }
            },
            cancelLabel = tr("关闭", "Close"),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CodexInsetField(
                    value = sharePluginIdDraft,
                    onValueChange = { sharePluginIdDraft = it },
                    placeholder = tr("插件 ID（用于创建分享或读取技能）", "Plugin ID (for save share / read skill)"),
                    singleLine = true,
                )
                CodexInsetField(
                    value = pluginSkillNameDraft,
                    onValueChange = { pluginSkillNameDraft = it },
                    placeholder = tr("插件技能名（用于 plugin/skill/read）", "Plugin skill name (plugin/skill/read)"),
                    singleLine = true,
                )
                CodexInsetField(
                    value = shareIdDraft,
                    onValueChange = { shareIdDraft = it },
                    placeholder = tr("分享 ID（用于检出 / 更新目标 / 删除）", "Share ID (checkout / update / delete)"),
                    singleLine = true,
                )
                CodexInsetField(
                    value = shareTargetsDraft,
                    onValueChange = { shareTargetsDraft = it },
                    placeholder = tr("目标列表（逗号分隔，可选）", "Targets (comma-separated, optional)"),
                    singleLine = true,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val targets = shareTargetsDraft.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    FormActionChip(
                        label = tr("保存分享", "Save Share"),
                        accent = true,
                        onClick = {
                            if (sharePluginIdDraft.isNotBlank()) {
                                ecoController.savePluginShare(sharePluginIdDraft.trim(), targets) {
                                    shareOutputText = it
                                }
                            }
                        },
                    )
                    FormActionChip(
                        label = tr("更新目标", "Update Targets"),
                        onClick = {
                            if (shareIdDraft.isNotBlank()) {
                                ecoController.updatePluginShareTargets(shareIdDraft.trim(), targets) {
                                    shareOutputText = it
                                }
                            }
                        },
                    )
                    FormActionChip(
                        label = tr("检出分享", "Checkout"),
                        onClick = {
                            if (shareIdDraft.isNotBlank()) {
                                ecoController.checkoutPluginShare(ctx, shareIdDraft.trim())
                            }
                        },
                    )
                    FormActionChip(
                        label = tr("删除分享", "Delete"),
                        onClick = {
                            if (shareIdDraft.isNotBlank()) {
                                ecoController.deletePluginShare(shareIdDraft.trim())
                            }
                        },
                    )
                    FormActionChip(
                        label = tr("读取技能", "Read Skill"),
                        onClick = {
                            if (sharePluginIdDraft.isNotBlank() && pluginSkillNameDraft.isNotBlank()) {
                                ecoController.readPluginSkillContent(
                                    sharePluginIdDraft.trim(),
                                    pluginSkillNameDraft.trim(),
                                ) { shareOutputText = it }
                            }
                        },
                    )
                }
                if (shareOutputText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(p.surfaceWell)
                            .padding(8.dp),
                    ) {
                        Text(
                            text = shareOutputText,
                            style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                            color = p.ink,
                        )
                    }
                }
            }
        }
    }

    // Confirm Remove Marketplace Dialog
    pendingRemoveMarketplace?.let { marketName ->
        CodexDesktopDialog(
            title = tr("移除插件市场？", "Remove Marketplace?"),
            subtitle = tr(
                "将从本地配置移除插件市场「$marketName」。",
                "Remove marketplace '$marketName' from Codex?",
            ),
            icon = Lucide.Trash2,
            onDismiss = { pendingRemoveMarketplace = null },
            confirmLabel = tr("移除", "Remove"),
            confirmDestructive = true,
            onConfirm = {
                ecoController.removeMarketplace(ctx, marketName)
                pendingRemoveMarketplace = null
            },
            cancelLabel = tr("取消", "Cancel"),
        ) {
            Text(marketName, style = CodexTabularMonoStyle, color = p.danger)
        }
    }

    // Full Plugin Detail Inspector Dialog (`plugin/read`)
    eco.selectedPluginDetail?.let { detail ->
        PluginDetailInspectorDialog(
            detail = detail,
            onDismiss = { ecoController.clearPluginDetail() },
            onInstall = {
                ecoController.installPlugin(ctx, detail.summary)
                ecoController.clearPluginDetail()
            },
            onUninstall = {
                ecoController.uninstallPlugin(ctx, detail.summary.id)
                ecoController.clearPluginDetail()
            },
        )
    }

    // Post-Install Apps Needing Auth Dialog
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
                                icon = Lucide.ExternalLink,
                                accent = true,
                                onClick = {
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // App / Connector Detail Inspector Dialog (`app/read`)
    eco.selectedAppDetail?.let { connector ->
        val tools = connector.toolSummaries.orEmpty()
        CodexDesktopDialog(
            title = connector.name.ifBlank { connector.id },
            subtitle = tr("共 ${tools.size} 个连接器工具", "${tools.size} connector tool(s)"),
            icon = Lucide.Plug,
            onDismiss = { ecoController.clearAppDetail() },
            confirmLabel = if (!connector.installUrl.isNullOrBlank()) tr("打开授权页", "Open Auth") else tr("完成", "Done"),
            onConfirm = {
                connector.installUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }
                ecoController.clearAppDetail()
            },
            cancelLabel = tr("关闭", "Close"),
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                connector.description?.takeIf { it.isNotBlank() }?.let { desc ->
                    Text(desc, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                }
                if (tools.isEmpty()) {
                    Text(
                        text = tr("未返回工具摘要，请先完成连接器授权。", "No tool summaries returned. Authorize connector first."),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                    )
                } else {
                    tools.forEach { tool ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(p.surfaceWell)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = tool.title?.takeIf { it.isNotBlank() } ?: tool.name,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = if (tool.isEnabled) p.ink else p.inkMuted,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (tool.isReadOnly) TagPill(tr("只读", "RO"))
                                if (!tool.isEnabled) TagPill(tr("已禁用", "Off"), tone = p.warning)
                            }
                            if (tool.description.isNotBlank()) {
                                Text(
                                    text = tool.description,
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
        }
    }
}

/**
 * Dedicated Hooks & Experimental Features Manager (`hooks/list`, `experimentalFeature/list`,
 * `experimentalFeature/enablement/set`).
 */
@Composable
internal fun HooksFeaturesManagerView(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var flagSearch by remember { mutableStateOf("") }

    val filteredFlags = remember(eco.experimentalFeatures, flagSearch) {
        val q = flagSearch.trim()
        if (q.isEmpty()) eco.experimentalFeatures
        else eco.experimentalFeatures.filter { f ->
            f.name.contains(q, ignoreCase = true) ||
                f.displayName.orEmpty().contains(q, ignoreCase = true) ||
                f.description.orEmpty().contains(q, ignoreCase = true) ||
                f.stage.contains(q, ignoreCase = true)
        }
    }
    val enabledFlagsCount = remember(eco.experimentalFeatures) { eco.experimentalFeatures.count { it.enabled } }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Session Hooks
        item(key = "hf_hooks_hdr") {
            ModelsSectionLabel(tr("会话钩子 Hooks（${eco.hooks.size}）", "Session Hooks (${eco.hooks.size})"))
        }
        item(key = "hf_hooks_card") {
            ModelsCard {
                if (eco.hooks.isEmpty()) {
                    Text(
                        text = tr(
                            "尚未配置会话钩子。可在 ~/.codex/hooks.json 或项目 .codex/hooks.json 中定义生命周期钩子。",
                            "No session hooks configured. Define lifecycle hooks in ~/.codex/hooks.json or .codex/hooks.json.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                } else {
                    Column {
                        eco.hooks.forEachIndexed { idx, hook ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = ModelsCardPadding, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = hook.displayTitle,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = if (hook.enabled) p.ink else p.inkMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (hook.event.isNotBlank()) TagPill(hook.event, tone = p.accent)
                                    if (hook.handlerType.isNotBlank()) TagPill(hook.handlerType)
                                    TagPill(
                                        text = if (hook.enabled) tr("启用", "On") else tr("停用", "Off"),
                                        tone = if (hook.enabled) p.success else null,
                                    )
                                }
                                if (hook.command.isNotBlank()) {
                                    Text(
                                        text = hook.command,
                                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                        color = p.inkMuted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val meta = listOfNotNull(
                                    hook.matcher?.takeIf { it.isNotBlank() }?.let { "matcher: $it" },
                                    hook.source.takeIf { it.isNotBlank() },
                                    hook.trustStatus.takeIf { it.isNotBlank() },
                                ).joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = CodexTabularMonoStyle.copy(fontSize = 10.sp),
                                        color = p.inkMuted.copy(alpha = 0.85f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Experimental Feature Flags
        item(key = "hf_exp_hdr") {
            ModelsSectionLabel(
                text = tr(
                    "实验特性开关（$enabledFlagsCount / ${eco.experimentalFeatures.size}）",
                    "Experimental Feature Flags ($enabledFlagsCount / ${eco.experimentalFeatures.size})",
                ),
            )
        }
        if (eco.experimentalFeatures.size > 5) {
            item(key = "hf_exp_search") {
                CodexSearchField(
                    value = flagSearch,
                    onValueChange = { flagSearch = it },
                    placeholder = tr("过滤实验特性名称或说明…", "Filter experimental flags…"),
                    modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
                )
            }
        }
        item(key = "hf_exp_card") {
            ModelsCard {
                if (filteredFlags.isEmpty()) {
                    Text(
                        text = tr("暂无匹配的实验特性开关", "No experimental feature flags available"),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                } else {
                    Column {
                        filteredFlags.forEachIndexed { idx, flag ->
                            if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { ecoController.toggleExperimentalFeature(ctx, flag) }
                                    .padding(horizontal = ModelsCardPadding, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = flag.displayName?.takeIf { it.isNotBlank() } ?: flag.name,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                            color = p.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (flag.stage.isNotBlank()) {
                                            TagPill(
                                                text = flag.stage,
                                                tone = if (flag.stage.equals("beta", ignoreCase = true)) p.accent else null,
                                            )
                                        }
                                    }
                                    val desc = flag.description.orEmpty()
                                    if (desc.isNotBlank()) {
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = p.inkMuted,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Switch(
                                    checked = flag.enabled,
                                    onCheckedChange = { ecoController.toggleExperimentalFeature(ctx, flag) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = p.bg,
                                        checkedTrackColor = p.accent,
                                        uncheckedThumbColor = p.inkMuted,
                                        uncheckedTrackColor = p.surfaceWell,
                                        uncheckedBorderColor = p.border,
                                    ),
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
 * Dedicated Runtime, Remote Control & External Config Migration Page.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RuntimeRemoteSettingsPage(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    rt: CodexRuntimeController.RuntimeUiState,
    rtController: CodexRuntimeController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Dual-OS Runtime Environment
        item(key = "rr_runtime_hdr") {
            ModelsSectionLabel(tr("双系统运行环境", "Dual-OS Runtime Environment"))
        }
        item(key = "rr_runtime_card") {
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
                        TagPill(ubuntuBadge, tone = if (rt.ubuntuInstalled) p.success else null)
                        TagPill(termuxBadge, tone = if (rt.termuxInstalled) p.success else null)
                        if (rt.codeModeHostPresent) {
                            TagPill("Code Mode", tone = p.accent)
                        }
                        if (rt.activeSystem == GuestSystem.Termux && !rt.termuxNodePresent && rt.phase == CodexRuntimeController.BootPhase.Ready) {
                            FormActionChip(
                                label = tr("缺少 Node（点击修复）", "Node Missing (Repair)"),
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
                    SecondaryAction(
                        text = tr("忽略 Android 电池优化（后台保活）", "Ignore Battery Optimizations (Keep-Alive)"),
                        fullWidth = true,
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

        // 2. Remote Control & Paired Clients
        item(key = "rr_remote_hdr") {
            ModelsSectionLabel(tr("远程控制与设备配对", "Remote Control & Paired Devices"))
        }
        item(key = "rr_remote_card") {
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
                        FormActionChip(
                            label = tr("生成配对码", "Generate Pairing Code"),
                            icon = Lucide.Server,
                            accent = true,
                            onClick = { ecoController.startRemotePairing() },
                        )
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
            item(key = "rr_ext_cfg_hdr") {
                ModelsSectionLabel(
                    text = tr("外部代理配置迁移（${eco.externalConfigs.size}）", "External Config Migration (${eco.externalConfigs.size})"),
                )
            }
            item(key = "rr_ext_cfg_card") {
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
                                    Text(
                                        text = item.description.ifBlank { item.cwd.orEmpty() },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                        maxLines = 2,
                                    )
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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginDetailInspectorDialog(
    detail: PluginDetailInfo,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val subtitleMeta = listOfNotNull(
        detail.marketplaceName.takeIf { it.isNotBlank() },
        detail.developerName?.takeIf { it.isNotBlank() },
        detail.category?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    CodexDesktopDialog(
        title = detail.summary.displayTitle,
        subtitle = subtitleMeta.ifBlank { null },
        icon = Lucide.Plug,
        onDismiss = onDismiss,
        confirmLabel = if (detail.summary.installed) tr("卸载插件", "Uninstall") else tr("安装插件", "Install"),
        confirmDestructive = detail.summary.installed,
        onConfirm = { if (detail.summary.installed) onUninstall() else onInstall() },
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
                    detail.capabilities.forEach { cap -> TagPill(cap, tone = p.accent) }
                }
            }

            val hasAnyComponent = detail.skills.isNotEmpty() ||
                detail.apps.isNotEmpty() ||
                detail.appTemplates.isNotEmpty() ||
                detail.mcpServers.isNotEmpty() ||
                detail.hookEvents.isNotEmpty() ||
                detail.scheduledTasks.isNotEmpty()

            if (detail.skills.isNotEmpty()) {
                PluginDetailSectionBlock(title = tr("内置技能 (${detail.skills.size})", "Bundled Skills (${detail.skills.size})")) {
                    detail.skills.forEach { sk ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = sk.displayName,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = p.ink,
                            )
                            if (sk.displayDescription.isNotBlank()) {
                                Text(sk.displayDescription, style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                            }
                        }
                    }
                }
            }

            if (detail.apps.isNotEmpty()) {
                PluginDetailSectionBlock(title = tr("连接器 Apps (${detail.apps.size})", "Apps (${detail.apps.size})")) {
                    detail.apps.forEach { app ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(app.name, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = p.ink)
                                app.description?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = p.inkMuted)
                                }
                            }
                            app.installUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                Spacer(Modifier.width(6.dp))
                                FormActionChip(
                                    label = tr("授权", "Auth"),
                                    icon = Lucide.ExternalLink,
                                    accent = true,
                                    onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                                )
                            }
                        }
                    }
                }
            }

            if (detail.mcpServers.isNotEmpty()) {
                PluginDetailSectionBlock(title = tr("MCP 服务器 (${detail.mcpServers.size})", "MCP Servers (${detail.mcpServers.size})")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        detail.mcpServers.forEach { srv -> TagPill(srv, tone = p.accent) }
                    }
                }
            }

            if (detail.hookEvents.isNotEmpty()) {
                PluginDetailSectionBlock(title = tr("钩子 Hooks (${detail.hookEvents.size})", "Hooks (${detail.hookEvents.size})")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        detail.hookEvents.forEach { ev -> TagPill(ev) }
                    }
                }
            }

            if (detail.scheduledTasks.isNotEmpty()) {
                PluginDetailSectionBlock(title = tr("定时任务 (${detail.scheduledTasks.size})", "Scheduled Tasks (${detail.scheduledTasks.size})")) {
                    detail.scheduledTasks.forEach { task ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(task.name, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = p.ink)
                                if (task.scheduleSummary.isNotBlank()) TagPill(task.scheduleSummary)
                            }
                            if (task.prompt.isNotBlank()) {
                                Text(task.prompt, style = MaterialTheme.typography.bodySmall, color = p.inkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                PluginDetailSectionBlock(title = tr("推荐开场词", "Starter Prompts")) {
                    detail.defaultPrompts.forEach { prompt ->
                        Text("• $prompt", style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                    }
                }
            }

            detail.websiteUrl?.takeIf { it.isNotBlank() }?.let { url ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    FormActionChip(
                        label = tr("访问主页", "Website"),
                        icon = Lucide.ExternalLink,
                        onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun PluginDetailSectionBlock(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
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
