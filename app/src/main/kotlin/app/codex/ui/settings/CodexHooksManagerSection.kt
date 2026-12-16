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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import app.codex.protocol.HookSummary
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSearchField
import app.codex.ui.models.DestructiveAction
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
import app.codex.ui.theme.CodexTouchIconButton
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.FlaskConical
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Webhook

/**
 * Ground-up Expressive Manager for Lifecycle Hooks (`hooks/list`, `[hooks.<EventName>]`,
 * `[hooks.state.<key>].enabled`) and Experimental Feature Flags (`experimentalFeature/list`,
 * `features.<name>`). Every single hook and flag is genuinely interactive.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HooksFeaturesManagerView(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Hooks, 1 = Feature Flags
    var flagSearch by remember { mutableStateOf("") }
    var flagStageFilter by remember { mutableStateOf("all") } // all | enabled | beta | dev
    var showAddHookSheet by remember { mutableStateOf(false) }
    var inspectingHook by remember { mutableStateOf<HookSummary?>(null) }
    var pendingDeleteInline by remember { mutableStateOf<Triple<String, Int, Int>?>(null) }

    val inlineHookCount = remember(eco.config.inlineHooks) {
        eco.config.inlineHooks.values.sumOf { groups -> groups.sumOf { it.hooks.size } }
    }
    val enabledFlagsCount = remember(eco.experimentalFeatures) { eco.experimentalFeatures.count { it.enabled } }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CodexExpressiveTokens.PageHorizontal, vertical = 6.dp),
        ) {
            CodexExpressiveSegmentBar(
                labels = listOf(
                    tr("Hooks (${eco.hooks.size})", "Hooks (${eco.hooks.size})"),
                    tr("实验开关 ($enabledFlagsCount/${eco.experimentalFeatures.size})", "Flags ($enabledFlagsCount/${eco.experimentalFeatures.size})"),
                ),
                selectedIndex = activeTab,
                onSelect = { activeTab = it },
            )
        }

        if (activeTab == 0) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = CodexExpressiveTokens.PageHorizontal,
                    end = CodexExpressiveTokens.PageHorizontal,
                    top = 6.dp,
                    bottom = 36.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Hero & Primary Actions
                item(key = "hooks_hero") {
                    CodexExpressiveCard(elevated = true) {
                        Column(
                            modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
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
                                    Icon(Lucide.Webhook, null, tint = p.accent, modifier = Modifier.size(18.dp))
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = tr("生命周期 Hooks 编排", "Lifecycle Hooks Engine"),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = p.ink,
                                    )
                                    val activeCount = eco.hooks.count { h ->
                                        eco.config.hookStates[h.key]?.enabled ?: h.enabled
                                    }
                                    Text(
                                        text = tr(
                                            "已启用 $activeCount / ${eco.hooks.size} 项 · 内联规则 $inlineHookCount 条 · 支持 14 种事件",
                                            "$activeCount / ${eco.hooks.size} active · $inlineHookCount inline · 14 lifecycle events",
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
                                    text = tr("+ 新建 Hook", "+ Add Hook"),
                                    modifier = Modifier.weight(1.3f),
                                    onClick = { showAddHookSheet = true },
                                )
                                SecondaryAction(
                                    text = tr("刷新列表", "Refresh"),
                                    modifier = Modifier.weight(0.9f),
                                    onClick = { ecoController.refresh(ctx) },
                                )
                            }
                        }
                    }
                }

                // Discovered Hooks (from hooks/list: user, project, plugin, inline TOML)
                item(key = "hooks_discovered_hdr") {
                    CodexSectionTitle(
                        title = tr("已发现 Hooks（${eco.hooks.size}）", "Discovered Hooks (${eco.hooks.size})"),
                    )
                }

                if (eco.hooks.isEmpty()) {
                    item(key = "hooks_empty") {
                        CodexExpressiveCard {
                            Column(
                                modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = tr("当前工作区暂无活跃 Hook", "No hooks discovered yet"),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = p.ink,
                                )
                                Text(
                                    text = tr(
                                        "点击上方「+ 新建 Hook」即可直接在 config.toml 中配置 SessionStart、PreToolUse、PostToolUse、Stop 等 14 种生命周期钩子。",
                                        "Tap '+ Add Hook' above to configure inline command or MCP tool hooks across all 14 lifecycle events.",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                )
                            }
                        }
                    }
                } else {
                    item(key = "hooks_discovered_card") {
                        CodexExpressiveCard {
                            Column {
                                eco.hooks.forEachIndexed { idx, hook ->
                                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    val effectiveEnabled = eco.config.hookStates[hook.key]?.enabled ?: hook.enabled
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { inspectingHook = hook }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        CodexStatusDot(
                                            color = if (effectiveEnabled) p.success else p.inkMuted,
                                            size = 8.dp,
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    text = hook.event.ifBlank { hook.displayTitle },
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (effectiveEnabled) p.ink else p.inkMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                TagPill(hook.handlerType, tone = p.accent)
                                                if (!hook.matcher.isNullOrBlank()) {
                                                    TagPill(hook.matcher!!)
                                                }
                                            }
                                            if (hook.command.isNotBlank()) {
                                                Text(
                                                    text = hook.command,
                                                    style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                                    color = p.inkSecondary,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            val metaLine = listOfNotNull(
                                                hook.source.takeIf { it.isNotBlank() },
                                                hook.trustStatus.takeIf { it.isNotBlank() },
                                                if (hook.isManaged) tr("托管", "managed") else null,
                                            ).joinToString(" · ")
                                            if (metaLine.isNotBlank()) {
                                                Text(
                                                    text = metaLine,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = p.inkMuted,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = effectiveEnabled,
                                            enabled = hook.key.isNotBlank(),
                                            onCheckedChange = { checked ->
                                                ecoController.toggleHookEnabled(ctx, hook.key, checked)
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

                // Inline TOML Hooks (`[hooks.<EventName>]`) with direct Delete support
                if (eco.config.inlineHooks.isNotEmpty()) {
                    item(key = "hooks_inline_hdr") {
                        CodexSectionTitle(
                            title = tr("config.toml 内联规则（$inlineHookCount）", "Inline TOML Hooks ($inlineHookCount)"),
                        )
                    }
                    item(key = "hooks_inline_card") {
                        CodexExpressiveCard {
                            Column {
                                var firstRow = true
                                eco.config.inlineHooks.forEach { (eventName, groups) ->
                                    groups.forEachIndexed { gIdx, grp ->
                                        grp.hooks.forEachIndexed { hIdx, h ->
                                            if (!firstRow) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                            firstRow = false
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 16.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                                ) {
                                                    FlowRow(
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                                    ) {
                                                        TagPill(eventName, tone = p.accent)
                                                        TagPill(h.type)
                                                        if (!grp.matcher.isNullOrBlank()) TagPill(grp.matcher)
                                                        if (h.isAsync) TagPill("async")
                                                        if (h.onFailure == "block") TagPill("block", tone = p.danger)
                                                        h.timeoutSec?.let { TagPill("${it}s") }
                                                    }
                                                    val body = when (h.type) {
                                                        "command" -> h.command
                                                        "mcp_tool" -> "${h.server} / ${h.tool}"
                                                        else -> h.type
                                                    }
                                                    if (body.isNotBlank()) {
                                                        Text(
                                                            text = body,
                                                            style = CodexTabularMonoStyle.copy(fontSize = 11.sp),
                                                            color = p.ink,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                                CodexTouchIconButton(
                                                    icon = Lucide.Trash2,
                                                    contentDescription = tr("删除", "Delete"),
                                                    tint = p.danger,
                                                    onClick = { pendingDeleteInline = Triple(eventName, gIdx, hIdx) },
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
        } else {
            // Experimental Feature Flags Tab
            val filteredFlags = remember(eco.experimentalFeatures, flagSearch, flagStageFilter) {
                val q = flagSearch.trim()
                eco.experimentalFeatures.filter { f ->
                    val matchesStage = when (flagStageFilter) {
                        "enabled" -> f.enabled
                        "beta" -> f.stage.equals("beta", ignoreCase = true)
                        "dev" -> f.stage.contains("dev", ignoreCase = true) || f.stage.contains("exp", ignoreCase = true)
                        else -> true
                    }
                    val matchesQ = q.isEmpty() ||
                        f.name.contains(q, ignoreCase = true) ||
                        f.displayName.orEmpty().contains(q, ignoreCase = true) ||
                        f.description.orEmpty().contains(q, ignoreCase = true)
                    matchesStage && matchesQ
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = CodexExpressiveTokens.PageHorizontal,
                    end = CodexExpressiveTokens.PageHorizontal,
                    top = 6.dp,
                    bottom = 36.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "flags_search_filter") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CodexSearchField(
                            value = flagSearch,
                            onValueChange = { flagSearch = it },
                            placeholder = tr("搜索实验特性名称或说明…", "Search experimental flags…"),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                "all" to tr("全部 (${eco.experimentalFeatures.size})", "All (${eco.experimentalFeatures.size})"),
                                "enabled" to tr("已开启 ($enabledFlagsCount)", "Enabled ($enabledFlagsCount)"),
                                "beta" to "Beta",
                                "dev" to tr("开发中", "Under Dev"),
                            ).forEach { (id, label) ->
                                CodexChip(
                                    text = label,
                                    selected = flagStageFilter == id,
                                    onClick = { flagStageFilter = id },
                                )
                            }
                        }
                    }
                }

                if (filteredFlags.isEmpty()) {
                    item(key = "flags_empty") {
                        CodexExpressiveCard {
                            Row(
                                modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Lucide.FlaskConical, null, tint = p.inkMuted, modifier = Modifier.size(18.dp))
                                Text(
                                    text = if (eco.experimentalFeatures.isEmpty()) {
                                        tr("连接 Codex 引擎后将自动加载实验特性列表。", "Connect to Codex server to load experimental feature flags.")
                                    } else {
                                        tr("没有匹配的实验特性开关", "No matching feature flags")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = p.inkMuted,
                                )
                            }
                        }
                    }
                } else {
                    item(key = "flags_list") {
                        CodexExpressiveCard {
                            Column {
                                filteredFlags.forEachIndexed { idx, feature ->
                                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                    val supporting = buildString {
                                        append("features.${feature.name}")
                                        if (feature.stage.isNotBlank()) append(" · ${feature.stage}")
                                        feature.description?.takeIf { it.isNotBlank() }?.let {
                                            append('\n')
                                            append(it)
                                        }
                                    }
                                    ModelsToggleRow(
                                        title = feature.displayName?.takeIf { it.isNotBlank() } ?: feature.name,
                                        supporting = supporting,
                                        checked = feature.enabled,
                                        onCheckedChange = { ecoController.toggleExperimentalFeature(ctx, feature) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Hook Inspector Expressive Sheet
    inspectingHook?.let { hook ->
        val effectiveEnabled = eco.config.hookStates[hook.key]?.enabled ?: hook.enabled
        CodexExpressiveSheet(
            title = hook.event.ifBlank { hook.displayTitle },
            subtitle = hook.key.ifBlank { hook.handlerType },
            onDismiss = { inspectingHook = null },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CodexExpressiveCard {
                    ModelsToggleRow(
                        title = tr("启用此 Hook", "Enable Hook"),
                        supporting = tr(
                            "写入 [hooks.state] 覆盖状态并即时热重载",
                            "Writes [hooks.state] override and hot-reloads immediately",
                        ),
                        checked = effectiveEnabled,
                        onCheckedChange = { checked ->
                            if (hook.key.isNotBlank()) {
                                ecoController.toggleHookEnabled(ctx, hook.key, checked)
                            }
                        },
                    )
                }

                CodexExpressiveCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HookMetaLine(tr("事件", "Event"), hook.event)
                        HookMetaLine(tr("类型", "Handler"), hook.handlerType)
                        if (!hook.matcher.isNullOrBlank()) {
                            HookMetaLine(tr("匹配规则", "Matcher"), hook.matcher!!)
                        }
                        if (hook.command.isNotBlank()) {
                            HookMetaLine(tr("命令 / 工具", "Command / Tool"), hook.command, mono = true)
                        }
                        if (hook.source.isNotBlank()) {
                            HookMetaLine(tr("来源", "Source"), hook.source)
                        }
                        if (hook.sourcePath.isNotBlank()) {
                            HookMetaLine(tr("文件路径", "Source Path"), hook.sourcePath, mono = true)
                        }
                        if (hook.cwd.isNotBlank()) {
                            HookMetaLine(tr("作用域目录", "CWD"), hook.cwd, mono = true)
                        }
                        if (hook.trustStatus.isNotBlank()) {
                            HookMetaLine(tr("信任状态", "Trust Status"), hook.trustStatus)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    // Add Inline Hook Expressive Bottom Sheet
    if (showAddHookSheet) {
        AddInlineHookSheet(
            configuredMcpNames = eco.config.configuredMcpNames.sorted(),
            onDismiss = { showAddHookSheet = false },
            onSave = { eventName, matcher, handler ->
                ecoController.addInlineHook(ctx, eventName, matcher, handler)
                showAddHookSheet = false
            },
        )
    }

    // Delete Confirmation Sheet for Inline Hook
    pendingDeleteInline?.let { (eventName, gIdx, hIdx) ->
        CodexExpressiveSheet(
            title = tr("删除内联 Hook？", "Delete Inline Hook?"),
            subtitle = "hooks.$eventName",
            onDismiss = { pendingDeleteInline = null },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = tr(
                        "将从 ~/.codex/config.toml 中移除这条 $eventName 钩子规则并立即重新加载。",
                        "Removes this $eventName hook rule from ~/.codex/config.toml and reloads immediately.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SecondaryAction(
                        text = tr("取消", "Cancel"),
                        modifier = Modifier.weight(1f),
                        onClick = { pendingDeleteInline = null },
                    )
                    DestructiveAction(
                        text = tr("确认删除", "Delete"),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            ecoController.deleteInlineHook(ctx, eventName, gIdx, hIdx)
                            pendingDeleteInline = null
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddInlineHookSheet(
    configuredMcpNames: List<String>,
    onDismiss: () -> Unit,
    onSave: (eventName: String, matcher: String?, handler: InlineHookHandler) -> Unit,
) {
    val p = LocalCodexPalette.current
    var selectedEvent by remember { mutableStateOf("PreToolUse") }
    var matcher by remember { mutableStateOf("") }
    var handlerTypeIndex by remember { mutableIntStateOf(0) } // 0=command, 1=mcp_tool, 2=prompt, 3=agent
    var command by remember { mutableStateOf("") }
    var mcpServer by remember { mutableStateOf(configuredMcpNames.firstOrNull().orEmpty()) }
    var mcpTool by remember { mutableStateOf("") }
    var isAsync by remember { mutableStateOf(false) }
    var onFailure by remember { mutableStateOf("continue") }
    var timeoutSec by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("") }

    val handlerTypes = listOf("command", "mcp_tool", "prompt", "agent")
    val handlerType = handlerTypes[handlerTypeIndex]

    CodexExpressiveSheet(
        title = tr("新建生命周期 Hook", "New Lifecycle Hook"),
        subtitle = "config.toml · [hooks.$selectedEvent]",
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = tr("1. 触发生命周期事件（14 种上游事件）", "1. Lifecycle Event (14 upstream events)"),
                style = MaterialTheme.typography.labelMedium,
                color = p.ink,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                UPSTREAM_HOOK_EVENTS.forEach { ev ->
                    CodexChip(
                        text = ev,
                        selected = selectedEvent == ev,
                        onClick = { selectedEvent = ev },
                    )
                }
            }

            Text(
                text = tr("2. 匹配规则 Matcher（可选，留空匹配全部）", "2. Matcher Filter (Optional)"),
                style = MaterialTheme.typography.labelMedium,
                color = p.ink,
            )
            CodexInsetField(
                value = matcher,
                onValueChange = { matcher = it },
                placeholder = tr("例如：Bash 或 Edit|Write", "e.g. Bash or Edit|Write"),
                singleLine = true,
                monospace = true,
            )

            Text(
                text = tr("3. 执行处理器类型", "3. Handler Type"),
                style = MaterialTheme.typography.labelMedium,
                color = p.ink,
            )
            CodexExpressiveSegmentBar(
                labels = listOf("Command", "MCP Tool", "Prompt", "Agent"),
                selectedIndex = handlerTypeIndex,
                onSelect = { handlerTypeIndex = it },
            )

            when (handlerType) {
                "command" -> {
                    CodexInsetField(
                        value = command,
                        onValueChange = { command = it },
                        placeholder = tr("Shell 命令，例如：python3 ~/.codex/check.py", "Shell command, e.g. python3 ~/.codex/check.py"),
                        singleLine = false,
                        minHeight = 68.dp,
                        monospace = true,
                    )
                    CodexExpressiveCard {
                        ModelsToggleRow(
                            title = tr("异步后台执行 (async)", "Run Asynchronously (async)"),
                            supporting = tr("不阻塞主对话流程，在后台静默运行", "Run in background without blocking the turn"),
                            checked = isAsync,
                            onCheckedChange = { isAsync = it },
                        )
                    }
                }
                "mcp_tool" -> {
                    if (configuredMcpNames.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            configuredMcpNames.forEach { srv ->
                                CodexChip(
                                    text = srv,
                                    selected = mcpServer == srv,
                                    onClick = { mcpServer = srv },
                                )
                            }
                        }
                    }
                    CodexInsetField(
                        value = mcpServer,
                        onValueChange = { mcpServer = it },
                        placeholder = tr("MCP 服务器名称", "MCP server name"),
                        singleLine = true,
                        monospace = true,
                    )
                    CodexInsetField(
                        value = mcpTool,
                        onValueChange = { mcpTool = it },
                        placeholder = tr("MCP 工具名称", "MCP tool name"),
                        singleLine = true,
                        monospace = true,
                    )
                }
                else -> {
                    Text(
                        text = tr(
                            "使用内置 $handlerType 处理器响应 $selectedEvent 事件。",
                            "Registers a built-in $handlerType handler for $selectedEvent.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                    )
                }
            }

            if (handlerType == "command" || handlerType == "mcp_tool") {
                Text(
                    text = tr("失败策略 (onFailure)", "Failure Policy (onFailure)"),
                    style = MaterialTheme.typography.labelMedium,
                    color = p.ink,
                )
                CodexExpressiveSegmentBar(
                    labels = listOf(
                        tr("继续执行 (continue)", "Continue"),
                        tr("阻断操作 (block)", "Block"),
                    ),
                    selectedIndex = if (onFailure == "block") 1 else 0,
                    onSelect = { onFailure = if (it == 1) "block" else "continue" },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        CodexInsetField(
                            value = timeoutSec,
                            onValueChange = { timeoutSec = it.filter { ch -> ch.isDigit() } },
                            placeholder = tr("超时秒数（可选）", "Timeout sec"),
                            singleLine = true,
                            monospace = true,
                        )
                    }
                    Box(Modifier.weight(1.4f)) {
                        CodexInsetField(
                            value = statusMessage,
                            onValueChange = { statusMessage = it },
                            placeholder = tr("执行状态提示（可选）", "Status message"),
                            singleLine = true,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SecondaryAction(
                    text = tr("取消", "Cancel"),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
                PrimaryAction(
                    text = tr("保存并热重载", "Save & Reload"),
                    modifier = Modifier.weight(1.2f),
                    onClick = {
                        onSave(
                            selectedEvent,
                            matcher.trim().takeIf { it.isNotEmpty() },
                            InlineHookHandler(
                                type = handlerType,
                                command = command.trim(),
                                server = mcpServer.trim(),
                                tool = mcpTool.trim(),
                                isAsync = isAsync,
                                timeoutSec = timeoutSec.toLongOrNull(),
                                onFailure = onFailure,
                                statusMessage = statusMessage.trim(),
                            ),
                        )
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun HookMetaLine(
    label: String,
    value: String,
    mono: Boolean = false,
) {
    val p = LocalCodexPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = p.inkMuted,
        )
        Text(
            text = value,
            style = if (mono) CodexTabularMonoStyle.copy(fontSize = 11.5.sp) else MaterialTheme.typography.bodySmall,
            color = p.ink,
        )
    }
}
