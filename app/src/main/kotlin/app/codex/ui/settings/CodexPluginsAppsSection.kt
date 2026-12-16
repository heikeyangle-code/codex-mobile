package app.codex.ui.settings

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import app.codex.protocol.AppInfo
import app.codex.protocol.ConnectorMetadata
import app.codex.protocol.PluginDetailInfo
import app.codex.protocol.PluginSummary
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSearchField
import app.codex.ui.models.DestructiveAction
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.models.TagPill
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveSheet
import app.codex.ui.theme.CodexExpressiveTokens
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexStatusDot
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.Store
import com.composables.icons.lucide.Trash2

/**
 * Ground-up Expressive Manager for Plugins, Marketplaces, and Apps/Connectors.
 * - Instant feedback on every tap (fallback metadata opens immediately while RPC hydrates).
 * - Full upstream `[plugins._default]`, `[plugins.<id>.enabled]`, `[marketplaces.<name>.auto_update]`,
 *   `[apps._default]`, `[apps.<id>]` policy editing, Plugin Share & Plugin Skill reader.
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

    var activeTab by remember { mutableIntStateOf(0) } // 0=Plugins, 1=Marketplaces, 2=Apps
    var pluginFilter by remember { mutableStateOf("all") } // all | installed | available
    var showAddMarketplaceSheet by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var sharePluginIdDraft by remember { mutableStateOf("") }
    var shareOutput by remember { mutableStateOf<String?>(null) }
    var skillPreview by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingRemoveMarketplace by remember { mutableStateOf<String?>(null) }

    val displayedPlugins = remember(eco.plugins, eco.pluginSearchQuery, eco.pluginSearchResults, pluginFilter) {
        val base = if (eco.pluginSearchQuery.isNotBlank()) eco.pluginSearchResults else eco.plugins
        when (pluginFilter) {
            "installed" -> base.filter { it.installed }
            "available" -> base.filter { !it.installed }
            else -> base
        }
    }
    val installedPluginsCount = remember(eco.plugins) { eco.plugins.count { it.installed } }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CodexExpressiveTokens.PageHorizontal, vertical = 6.dp),
        ) {
            CodexExpressiveSegmentBar(
                labels = listOf(
                    tr("插件 (${eco.plugins.size})", "Plugins (${eco.plugins.size})"),
                    tr("市场 (${eco.marketplaces.size})", "Markets (${eco.marketplaces.size})"),
                    tr("连接器 (${eco.apps.size})", "Apps (${eco.apps.size})"),
                ),
                selectedIndex = activeTab,
                onSelect = { activeTab = it },
            )
        }

        when (activeTab) {
            // ================================================================
            // TAB 0: PLUGINS
            // ================================================================
            0 -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = CodexExpressiveTokens.PageHorizontal,
                    end = CodexExpressiveTokens.PageHorizontal,
                    top = 6.dp,
                    bottom = 36.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "pl_hero") {
                    CodexExpressiveCard(elevated = true) {
                        Column {
                            ModelsToggleRow(
                                title = tr("默认启用已安装插件", "Enable Installed Plugins by Default"),
                                supporting = tr(
                                    "plugins._default.enabled · 已安装 $installedPluginsCount / ${eco.plugins.size} 个插件",
                                    "plugins._default.enabled · $installedPluginsCount / ${eco.plugins.size} installed",
                                ),
                                checked = eco.config.pluginsDefaultEnabled,
                                onCheckedChange = { ecoController.togglePluginsDefaultEnabled(ctx, it) },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SecondaryAction(
                                    text = tr("同步插件", "Reconcile"),
                                    modifier = Modifier.weight(1f),
                                    onClick = { ecoController.reconcilePlugins(ctx) },
                                )
                                SecondaryAction(
                                    text = tr("插件分享", "Shares"),
                                    modifier = Modifier.weight(1f),
                                    onClick = { showShareSheet = true },
                                )
                                SecondaryAction(
                                    text = tr("升级市场", "Upgrade"),
                                    modifier = Modifier.weight(1f),
                                    onClick = { ecoController.upgradeMarketplaces(ctx) },
                                )
                            }
                        }
                    }
                }

                item(key = "pl_search_filter") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CodexSearchField(
                            value = eco.pluginSearchQuery,
                            onValueChange = { ecoController.searchPlugins(it) },
                            placeholder = tr("搜索市场插件名称、能力或关键词…", "Search marketplace plugins…"),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                "all" to tr("全部 (${eco.plugins.size})", "All (${eco.plugins.size})"),
                                "installed" to tr("已安装 ($installedPluginsCount)", "Installed ($installedPluginsCount)"),
                                "available" to tr("可安装", "Available"),
                            ).forEach { (id, label) ->
                                CodexChip(
                                    text = label,
                                    selected = pluginFilter == id,
                                    onClick = { pluginFilter = id },
                                )
                            }
                        }
                    }
                }

                if (eco.pluginSearching) {
                    item(key = "pl_searching") {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(2.dp),
                            color = p.accent,
                            trackColor = p.surfaceWell,
                        )
                    }
                }

                if (displayedPlugins.isEmpty()) {
                    item(key = "pl_empty") {
                        CodexExpressiveCard {
                            Column(
                                modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (eco.pluginSearchQuery.isNotBlank()) {
                                        tr("未找到匹配的插件", "No matching plugins")
                                    } else {
                                        tr("尚未发现插件", "No plugins discovered yet")
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = p.ink,
                                )
                                Text(
                                    text = tr(
                                        "可切换到「市场」标签页添加 Git 或本地插件市场，或点击上方「同步插件」刷新远程目录。",
                                        "Switch to Markets to add a Git or local plugin marketplace, or tap Reconcile above.",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                )
                            }
                        }
                    }
                } else {
                    item(key = "pl_list_card") {
                        CodexExpressiveCard {
                            Column {
                                displayedPlugins.forEachIndexed { idx, plugin ->
                                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    val overrideEnabled = eco.config.pluginOverrides[plugin.id]?.enabled
                                    val effectiveEnabled = overrideEnabled ?: (plugin.enabled && eco.config.pluginsDefaultEnabled)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { ecoController.inspectPlugin(plugin) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(codexSquircle(11.dp))
                                                .background(if (plugin.installed) p.accentSoft else p.surfaceWell),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Lucide.Plug,
                                                contentDescription = null,
                                                tint = if (plugin.installed) p.accent else p.inkSecondary,
                                                modifier = Modifier.size(17.dp),
                                            )
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = plugin.displayTitle,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (plugin.installed && !effectiveEnabled) p.inkMuted else p.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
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
                                            Switch(
                                                checked = effectiveEnabled,
                                                onCheckedChange = { checked ->
                                                    ecoController.togglePluginEnabled(ctx, plugin.id, checked)
                                                },
                                                colors = SwitchDefaults.colors(
                                                    checkedThumbColor = p.bg,
                                                    checkedTrackColor = p.accent,
                                                    uncheckedThumbColor = p.inkMuted,
                                                    uncheckedTrackColor = p.surfaceWell,
                                                    uncheckedBorderColor = p.border,
                                                ),
                                            )
                                        } else {
                                            FormActionChip(
                                                label = tr("安装", "Install"),
                                                icon = Lucide.Plus,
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
            }

            // ================================================================
            // TAB 1: MARKETPLACES
            // ================================================================
            1 -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = CodexExpressiveTokens.PageHorizontal,
                    end = CodexExpressiveTokens.PageHorizontal,
                    top = 6.dp,
                    bottom = 36.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "mp_actions") {
                    CodexExpressiveCard(elevated = true) {
                        Column(
                            modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(codexSquircle(12.dp))
                                        .background(p.accentSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Lucide.Store, null, tint = p.accent, modifier = Modifier.size(18.dp))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = tr("插件市场源", "Plugin Marketplaces"),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = p.ink,
                                    )
                                    Text(
                                        text = tr(
                                            "支持 GitHub owner/repo、Git URL 或本地目录，可按市场独立配置自动更新",
                                            "Supports GitHub owner/repo, Git URLs, or local folders with per-market auto-update",
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = p.inkMuted,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                PrimaryAction(
                                    text = tr("+ 添加市场", "+ Add Marketplace"),
                                    modifier = Modifier.weight(1.3f),
                                    onClick = { showAddMarketplaceSheet = true },
                                )
                                SecondaryAction(
                                    text = tr("全部升级", "Upgrade All"),
                                    modifier = Modifier.weight(0.9f),
                                    onClick = { ecoController.upgradeMarketplaces(ctx) },
                                )
                            }
                        }
                    }
                }

                if (eco.marketplaces.isEmpty() && eco.config.marketplaceOverrides.isEmpty()) {
                    item(key = "mp_empty") {
                        CodexExpressiveCard {
                            Text(
                                text = tr(
                                    "当前未配置自定义市场。点击上方「+ 添加市场」接入社区或企业插件仓库。",
                                    "No marketplaces configured yet. Tap '+ Add Marketplace' to connect a Git or local plugin registry.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                                modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                            )
                        }
                    }
                } else {
                    val allMpNames = (eco.marketplaces.map { it.name } + eco.config.marketplaceOverrides.keys).distinct()
                    item(key = "mp_list_card") {
                        CodexExpressiveCard {
                            Column {
                                allMpNames.forEachIndexed { idx, mpName ->
                                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    val entry = eco.marketplaces.firstOrNull { it.name == mpName }
                                    val cfgMp = eco.config.marketplaceOverrides[mpName]
                                    Column(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = entry?.displayName?.takeIf { it.isNotBlank() } ?: mpName,
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = p.ink,
                                                )
                                                val meta = listOfNotNull(
                                                    entry?.let { tr("${it.plugins.size} 个插件", "${it.plugins.size} plugins") },
                                                    cfgMp?.ref?.takeIf { it.isNotBlank() }?.let { "ref: $it" },
                                                    cfgMp?.lastRevision?.takeIf { it.isNotBlank() }?.let { it.take(8) },
                                                ).joinToString(" · ")
                                                if (meta.isNotBlank()) {
                                                    Text(meta, style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.inkMuted)
                                                }
                                                val src = cfgMp?.source?.takeIf { it.isNotBlank() } ?: entry?.path.orEmpty()
                                                if (src.isNotBlank()) {
                                                    Text(
                                                        text = src,
                                                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                                        color = p.inkMuted,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                FormActionChip(
                                                    label = tr("升级", "Upgrade"),
                                                    icon = Lucide.RefreshCw,
                                                    onClick = { ecoController.upgradeMarketplaces(ctx, mpName) },
                                                )
                                                FormActionChip(
                                                    label = tr("移除", "Remove"),
                                                    icon = Lucide.Trash2,
                                                    onClick = { pendingRemoveMarketplace = mpName },
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = tr("列举插件时自动检查更新 (auto_update)", "Auto-check updates (auto_update)"),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = p.inkSecondary,
                                            )
                                            Switch(
                                                checked = cfgMp?.autoUpdate == true,
                                                onCheckedChange = { checked ->
                                                    ecoController.toggleMarketplaceAutoUpdate(ctx, mpName, checked)
                                                },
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

            // ================================================================
            // TAB 2: APPS / CONNECTORS
            // ================================================================
            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = CodexExpressiveTokens.PageHorizontal,
                    end = CodexExpressiveTokens.PageHorizontal,
                    top = 6.dp,
                    bottom = 36.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Global [apps._default] policy
                item(key = "apps_default_hdr") {
                    CodexSectionTitle(tr("连接器全局默认策略 ([apps._default])", "Global Connector Defaults ([apps._default])"))
                }
                item(key = "apps_default_card") {
                    val def = eco.config.appsDefaultOverride
                    CodexExpressiveCard {
                        Column {
                            ModelsToggleRow(
                                title = tr("启用连接器 Apps", "Enable Connectors"),
                                supporting = tr("关闭后默认隐藏所有外部连接器（可按单个应用覆盖）", "Surface connectors by default (overridable per app)"),
                                checked = def.enabled,
                                onCheckedChange = {
                                    ecoController.updateAppsDefaultPolicy(ctx, def.copy(enabled = it))
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = tr("工具默认审批策略", "Default Tool Approval Mode"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = p.ink,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf(
                                        "" to tr("跟随系统", "Default"),
                                        "auto" to tr("自动放行", "Auto"),
                                        "writes" to tr("仅写入审批", "Writes"),
                                        "prompt" to tr("始终询问", "Prompt"),
                                        "approve" to tr("严格确认", "Approve"),
                                    ).forEach { (mode, label) ->
                                        CodexChip(
                                            text = label,
                                            selected = def.defaultToolsApprovalMode == mode,
                                            onClick = {
                                                ecoController.updateAppsDefaultPolicy(ctx, def.copy(defaultToolsApprovalMode = mode))
                                            },
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                            ModelsToggleRow(
                                title = tr("允许破坏性工具 (destructive_enabled)", "Allow Destructive Tools"),
                                supporting = tr("允许调用带有 destructive_hint 标记的写入/删除工具", "Allow tools tagged with destructive_hint = true"),
                                checked = def.destructiveEnabled ?: true,
                                onCheckedChange = {
                                    ecoController.updateAppsDefaultPolicy(ctx, def.copy(destructiveEnabled = it))
                                },
                            )
                            HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                            ModelsToggleRow(
                                title = tr("允许外部开放网络工具 (open_world_enabled)", "Allow Open-World Tools"),
                                supporting = tr("允许调用带有 open_world_hint 标记的外部交互工具", "Allow tools tagged with open_world_hint = true"),
                                checked = def.openWorldEnabled ?: true,
                                onCheckedChange = {
                                    ecoController.updateAppsDefaultPolicy(ctx, def.copy(openWorldEnabled = it))
                                },
                            )
                        }
                    }
                }

                // Discovered Apps List
                item(key = "apps_list_hdr") {
                    CodexSectionTitle(tr("可用连接器（${eco.apps.size}）", "Available Connectors (${eco.apps.size})"))
                }
                if (eco.apps.isEmpty()) {
                    item(key = "apps_empty") {
                        CodexExpressiveCard {
                            Text(
                                text = tr(
                                    "当前未发现已绑定的连接器 Apps。登录官方 Codex 账号或安装含连接器的插件后将自动展示。",
                                    "No connectors discovered yet. Sign in to Codex or install a plugin that provides connectors.",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                                modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                            )
                        }
                    }
                } else {
                    item(key = "apps_list_card") {
                        CodexExpressiveCard {
                            Column {
                                eco.apps.forEachIndexed { idx, app ->
                                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    val override = eco.config.appOverrides[app.id]
                                    val effectiveEnabled = override?.enabled ?: app.isEnabled
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { ecoController.inspectApp(app) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        CodexStatusDot(
                                            color = when {
                                                !effectiveEnabled -> p.inkMuted
                                                app.isAccessible -> p.success
                                                else -> p.warning
                                            },
                                            size = 8.dp,
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = app.name.ifBlank { app.id },
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (effectiveEnabled) p.ink else p.inkMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (!app.isAccessible && !app.installUrl.isNullOrBlank()) {
                                                    TagPill(tr("需授权", "Auth"), tone = p.warning)
                                                }
                                            }
                                            app.description?.takeIf { it.isNotBlank() }?.let { desc ->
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
                                            checked = effectiveEnabled,
                                            onCheckedChange = { checked ->
                                                val base = override ?: AppConfigOverride(enabled = checked)
                                                ecoController.updateAppPolicy(ctx, app.id, base.copy(enabled = checked))
                                            },
                                            colors = SwitchDefaults.colors(
                                                checkedThumbColor = p.bg,
                                                checkedTrackColor = p.accent,
                                                uncheckedThumbColor = p.inkMuted,
                                                uncheckedTrackColor = p.surfaceWell,
                                                uncheckedBorderColor = p.border,
                                            ),
                                        )
                                        Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // =========================================================================
    // EXPRESSIVE SHEETS (Plugin Inspector, App Policy, Add Marketplace, Shares)
    // =========================================================================

    eco.selectedPluginDetail?.let { detail ->
        val overrideEnabled = eco.config.pluginOverrides[detail.summary.id]?.enabled
        val effectiveEnabled = overrideEnabled ?: (detail.summary.enabled && eco.config.pluginsDefaultEnabled)
        PluginInspectorExpressiveSheet(
            detail = detail,
            isHydrating = eco.selectedPluginLoading,
            effectiveEnabled = effectiveEnabled,
            onDismiss = { ecoController.clearPluginDetail() },
            onToggleEnabled = { enabled ->
                ecoController.togglePluginEnabled(ctx, detail.summary.id, enabled)
            },
            onInstall = { ecoController.installPlugin(ctx, detail.summary) },
            onUninstall = { ecoController.uninstallPlugin(ctx, detail.summary.id) },
            onInspectSkill = { skillName ->
                ecoController.readPluginSkillContent(detail.summary.id, skillName) { content ->
                    skillPreview = skillName to content
                }
            },
            onShare = {
                sharePluginIdDraft = detail.summary.id
                ecoController.clearPluginDetail()
                showShareSheet = true
            },
        )
    }

    eco.selectedAppDetail?.let { meta ->
        val appSummary = eco.apps.firstOrNull { it.id == meta.id }
        val currentOverride = eco.config.appOverrides[meta.id]
            ?: AppConfigOverride(enabled = appSummary?.isEnabled ?: true)
        AppPolicyExpressiveSheet(
            meta = meta,
            isHydrating = eco.selectedAppLoading,
            override = currentOverride,
            onDismiss = { ecoController.clearAppDetail() },
            onSavePolicy = { updated ->
                ecoController.updateAppPolicy(ctx, meta.id, updated)
            },
        )
    }

    if (eco.pendingPluginAuthApps.isNotEmpty()) {
        CodexExpressiveSheet(
            title = tr("完成连接器 OAuth 授权", "Authorize Plugin Connectors"),
            subtitle = tr("新安装的插件需要以下连接器权限", "The installed plugin requires these connectors"),
            onDismiss = { ecoController.clearPendingPluginAuth() },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                eco.pendingPluginAuthApps.forEach { app ->
                    CodexExpressiveCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(app.name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = p.ink)
                                app.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = p.inkMuted) }
                            }
                            app.installUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                Spacer(Modifier.width(8.dp))
                                FormActionChip(
                                    label = tr("前往授权", "Authorize"),
                                    icon = Lucide.ExternalLink,
                                    accent = true,
                                    onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showAddMarketplaceSheet) {
        AddMarketplaceExpressiveSheet(
            onDismiss = { showAddMarketplaceSheet = false },
            onAdd = { src, ref, sparse ->
                ecoController.addMarketplace(ctx, src, ref, sparse)
                showAddMarketplaceSheet = false
            },
        )
    }

    if (showShareSheet) {
        PluginShareExpressiveSheet(
            initialPluginId = sharePluginIdDraft,
            output = shareOutput,
            onDismiss = { showShareSheet = false },
            onListShares = { ecoController.listPluginShares { shareOutput = it } },
            onSaveShare = { pid, targets -> ecoController.savePluginShare(pid, targets) { shareOutput = it } },
            onCheckoutShare = { sid ->
                ecoController.checkoutPluginShare(ctx, sid)
                showShareSheet = false
            },
            onDeleteShare = { sid -> ecoController.deletePluginShare(sid) },
        )
    }

    skillPreview?.let { (skillName, content) ->
        CodexExpressiveSheet(
            title = skillName,
            subtitle = "plugin/skill/read",
            onDismiss = { skillPreview = null },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    text = content,
                    style = CodexTabularMonoStyle.copy(fontSize = 11.5.sp),
                    color = p.inkSecondary,
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    pendingRemoveMarketplace?.let { mpName ->
        CodexExpressiveSheet(
            title = tr("移除插件市场？", "Remove Marketplace?"),
            subtitle = mpName,
            onDismiss = { pendingRemoveMarketplace = null },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = tr("将移除市场源 $mpName（已安装的本地文件不会自动删除）。", "Removes marketplace source $mpName."),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkSecondary,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryAction(
                        text = tr("取消", "Cancel"),
                        modifier = Modifier.weight(1f),
                        onClick = { pendingRemoveMarketplace = null },
                    )
                    DestructiveAction(
                        text = tr("确认移除", "Remove"),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            ecoController.removeMarketplace(ctx, mpName)
                            pendingRemoveMarketplace = null
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginInspectorExpressiveSheet(
    detail: PluginDetailInfo,
    isHydrating: Boolean,
    effectiveEnabled: Boolean,
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onInstall: () -> Unit,
    onUninstall: () -> Unit,
    onInspectSkill: (String) -> Unit,
    onShare: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val subtitleMeta = listOfNotNull(
        detail.marketplaceName.takeIf { it.isNotBlank() },
        detail.developerName?.takeIf { it.isNotBlank() },
        detail.category?.takeIf { it.isNotBlank() },
    ).joinToString(" · ").ifBlank { detail.summary.id }

    CodexExpressiveSheet(
        title = detail.summary.displayTitle,
        subtitle = subtitleMeta,
        onDismiss = onDismiss,
    ) {
        if (isHydrating) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = p.accent,
                trackColor = p.surfaceWell,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val desc = detail.description?.takeIf { it.isNotBlank() } ?: detail.summary.displayDescription
            if (desc.isNotBlank()) {
                Text(desc, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
            }

            if (detail.summary.installed) {
                CodexExpressiveCard {
                    ModelsToggleRow(
                        title = tr("启用此插件", "Enable Plugin"),
                        supporting = "plugins.\"${detail.summary.id}\".enabled",
                        checked = effectiveEnabled,
                        onCheckedChange = onToggleEnabled,
                    )
                }
            }

            if (detail.capabilities.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    detail.capabilities.forEach { cap -> TagPill(cap, tone = p.accent) }
                }
            }

            if (detail.skills.isNotEmpty()) {
                PluginSectionBox(tr("内置技能 (${detail.skills.size}) · 点击查看指令", "Bundled Skills (${detail.skills.size}) · Tap to read")) {
                    detail.skills.forEach { sk ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onInspectSkill(sk.name) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(sk.displayName, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = p.ink)
                                if (sk.displayDescription.isNotBlank()) {
                                    Text(sk.displayDescription, style = MaterialTheme.typography.bodySmall, color = p.inkMuted, maxLines = 2)
                                }
                            }
                            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }

            if (detail.mcpServers.isNotEmpty()) {
                PluginSectionBox(tr("MCP 服务器 (${detail.mcpServers.size})", "MCP Servers (${detail.mcpServers.size})")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        detail.mcpServers.forEach { TagPill(it, tone = p.accent) }
                    }
                }
            }

            if (detail.hookEvents.isNotEmpty()) {
                PluginSectionBox(tr("钩子 Hooks (${detail.hookEvents.size})", "Hooks (${detail.hookEvents.size})")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        detail.hookEvents.forEach { TagPill(it) }
                    }
                }
            }

            if (detail.apps.isNotEmpty()) {
                PluginSectionBox(tr("连接器 Apps (${detail.apps.size})", "Connectors (${detail.apps.size})")) {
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

            if (detail.scheduledTasks.isNotEmpty()) {
                PluginSectionBox(tr("定时任务 (${detail.scheduledTasks.size})", "Scheduled Tasks (${detail.scheduledTasks.size})")) {
                    detail.scheduledTasks.forEach { task ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(task.name, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium), color = p.ink)
                                if (task.scheduleSummary.isNotBlank()) TagPill(task.scheduleSummary)
                            }
                            if (task.prompt.isNotBlank()) {
                                Text(task.prompt, style = MaterialTheme.typography.bodySmall, color = p.inkMuted, maxLines = 2)
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                detail.websiteUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    SecondaryAction(
                        text = tr("主页", "Website"),
                        modifier = Modifier.weight(0.8f),
                        onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                    )
                }
                if (detail.summary.installed) {
                    SecondaryAction(
                        text = tr("分享", "Share"),
                        modifier = Modifier.weight(0.8f),
                        onClick = onShare,
                    )
                    DestructiveAction(
                        text = tr("卸载插件", "Uninstall"),
                        modifier = Modifier.weight(1.2f),
                        onClick = onUninstall,
                    )
                } else {
                    PrimaryAction(
                        text = tr("安装插件", "Install Plugin"),
                        modifier = Modifier.weight(1.4f),
                        onClick = onInstall,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppPolicyExpressiveSheet(
    meta: ConnectorMetadata,
    isHydrating: Boolean,
    override: AppConfigOverride,
    onDismiss: () -> Unit,
    onSavePolicy: (AppConfigOverride) -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    var draft by remember(meta.id, override) { mutableStateOf(override) }

    CodexExpressiveSheet(
        title = meta.name.ifBlank { meta.id },
        subtitle = "apps.\"${meta.id}\"",
        onDismiss = onDismiss,
    ) {
        if (isHydrating) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = p.accent,
                trackColor = p.surfaceWell,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            meta.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
            }

            meta.installUrl?.takeIf { it.isNotBlank() }?.let { url ->
                PrimaryAction(
                    text = tr("前往 OAuth 授权连接器", "Authorize Connector (OAuth)"),
                    fullWidth = true,
                    onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                )
            }

            CodexExpressiveCard {
                Column {
                    ModelsToggleRow(
                        title = tr("启用该连接器", "Enable Connector"),
                        supporting = "apps.\"${meta.id}\".enabled",
                        checked = draft.enabled,
                        onCheckedChange = {
                            draft = draft.copy(enabled = it)
                            onSavePolicy(draft)
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("默认启用全部工具", "Default Tools Enabled"),
                        supporting = "default_tools_enabled",
                        checked = draft.defaultToolsEnabled,
                        onCheckedChange = {
                            draft = draft.copy(defaultToolsEnabled = it)
                            onSavePolicy(draft)
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("工具审批模式 (default_tools_approval_mode)", "Tool Approval Mode"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "" to tr("跟随全局", "Inherit"),
                                "auto" to tr("自动", "Auto"),
                                "writes" to tr("仅写入", "Writes"),
                                "prompt" to tr("询问", "Prompt"),
                                "approve" to tr("确认", "Approve"),
                            ).forEach { (mode, label) ->
                                CodexChip(
                                    text = label,
                                    selected = draft.defaultToolsApprovalMode == mode,
                                    onClick = {
                                        draft = draft.copy(defaultToolsApprovalMode = mode)
                                        onSavePolicy(draft)
                                    },
                                )
                            }
                        }
                        Text(
                            text = tr("审批审核人覆盖 (approvals_reviewer)", "Approvals Reviewer Override"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                "" to tr("跟随全局", "Inherit"),
                                "user" to tr("手动审核", "User"),
                                "auto_review" to tr("Guardian 自动审核", "Auto Review"),
                            ).forEach { (rev, label) ->
                                CodexChip(
                                    text = label,
                                    selected = draft.approvalsReviewer == rev,
                                    onClick = {
                                        draft = draft.copy(approvalsReviewer = rev)
                                        onSavePolicy(draft)
                                    },
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("允许破坏性操作", "Allow Destructive Tools"),
                        supporting = "destructive_enabled",
                        checked = draft.destructiveEnabled ?: true,
                        onCheckedChange = {
                            draft = draft.copy(destructiveEnabled = it)
                            onSavePolicy(draft)
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("允许外部开放网络操作", "Allow Open-World Tools"),
                        supporting = "open_world_enabled",
                        checked = draft.openWorldEnabled ?: true,
                        onCheckedChange = {
                            draft = draft.copy(openWorldEnabled = it)
                            onSavePolicy(draft)
                        },
                    )
                }
            }

            val tools = meta.toolSummaries.orEmpty()
            if (tools.isNotEmpty()) {
                PluginSectionBox(tr("已暴露工具 (${tools.size})", "Exposed Tools (${tools.size})")) {
                    tools.forEach { t ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = t.title?.takeIf { it.isNotBlank() } ?: t.name,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = if (t.isEnabled) p.ink else p.inkMuted,
                                )
                                if (t.isReadOnly) TagPill(tr("只读", "read-only"), tone = p.success)
                                if (!t.isEnabled) TagPill(tr("已停用", "disabled"))
                            }
                            if (t.description.isNotBlank()) {
                                Text(t.description, style = MaterialTheme.typography.bodySmall, color = p.inkMuted, maxLines = 2)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AddMarketplaceExpressiveSheet(
    onDismiss: () -> Unit,
    onAdd: (source: String, refName: String?, sparsePaths: List<String>) -> Unit,
) {
    val p = LocalCodexPalette.current
    var source by remember { mutableStateOf("") }
    var refName by remember { mutableStateOf("") }
    var sparsePaths by remember { mutableStateOf("") }

    CodexExpressiveSheet(
        title = tr("添加插件市场", "Add Plugin Marketplace"),
        subtitle = "marketplace/add",
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = tr("市场源地址（GitHub owner/repo、Git URL 或本地路径）", "Source (GitHub owner/repo, Git URL, or local path)"),
                style = MaterialTheme.typography.labelMedium,
                color = p.ink,
            )
            CodexInsetField(
                value = source,
                onValueChange = { source = it },
                placeholder = "openai/codex-plugins",
                singleLine = true,
                monospace = true,
            )
            CodexInsetField(
                value = refName,
                onValueChange = { refName = it },
                placeholder = tr("Git 分支 / 标签（可选，例如 main）", "Git ref / branch (optional, e.g. main)"),
                singleLine = true,
                monospace = true,
            )
            CodexInsetField(
                value = sparsePaths,
                onValueChange = { sparsePaths = it },
                placeholder = tr("Sparse Checkout 子目录（逗号分隔，可选）", "Sparse checkout paths (comma-separated, optional)"),
                singleLine = true,
                monospace = true,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryAction(text = tr("取消", "Cancel"), modifier = Modifier.weight(1f), onClick = onDismiss)
                PrimaryAction(
                    text = tr("添加市场", "Add Marketplace"),
                    modifier = Modifier.weight(1.2f),
                    onClick = {
                        if (source.trim().isNotEmpty()) {
                            onAdd(source.trim(), refName.trim().takeIf { it.isNotEmpty() }, parseCsvList(sparsePaths))
                        }
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PluginShareExpressiveSheet(
    initialPluginId: String,
    output: String?,
    onDismiss: () -> Unit,
    onListShares: () -> Unit,
    onSaveShare: (String, List<String>) -> Unit,
    onCheckoutShare: (String) -> Unit,
    onDeleteShare: (String) -> Unit,
) {
    val p = LocalCodexPalette.current
    var pluginId by remember(initialPluginId) { mutableStateOf(initialPluginId) }
    var targets by remember { mutableStateOf("") }
    var shareId by remember { mutableStateOf("") }

    CodexExpressiveSheet(
        title = tr("插件分享与检出", "Plugin Shares & Checkout"),
        subtitle = "plugin/share/*",
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CodexInsetField(
                value = pluginId,
                onValueChange = { pluginId = it },
                placeholder = tr("插件 ID（plugin@marketplace）", "Plugin ID (plugin@marketplace)"),
                singleLine = true,
                monospace = true,
            )
            CodexInsetField(
                value = targets,
                onValueChange = { targets = it },
                placeholder = tr("分享目标（逗号分隔，可选）", "Share targets (comma-separated, optional)"),
                singleLine = true,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryAction(
                    text = tr("创建分享", "Create Share"),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (pluginId.trim().isNotEmpty()) onSaveShare(pluginId.trim(), parseCsvList(targets))
                    },
                )
                SecondaryAction(
                    text = tr("查看列表", "List Shares"),
                    modifier = Modifier.weight(1f),
                    onClick = onListShares,
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
            CodexInsetField(
                value = shareId,
                onValueChange = { shareId = it },
                placeholder = tr("输入分享 ID 以检出或删除", "Share ID to checkout or delete"),
                singleLine = true,
                monospace = true,
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryAction(
                    text = tr("检出安装", "Checkout"),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (shareId.trim().isNotEmpty()) onCheckoutShare(shareId.trim())
                    },
                )
                DestructiveAction(
                    text = tr("删除分享", "Delete"),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (shareId.trim().isNotEmpty()) onDeleteShare(shareId.trim())
                    },
                )
            }
            if (!output.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.surfaceWell)
                        .border(0.5.dp, p.borderLight, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Text(output, style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.inkSecondary)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PluginSectionBox(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalCodexPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(codexSquircle(14.dp))
            .background(p.surfaceWell)
            .border(0.5.dp, p.borderLight, codexSquircle(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = p.inkSecondary,
        )
        content()
    }
}
