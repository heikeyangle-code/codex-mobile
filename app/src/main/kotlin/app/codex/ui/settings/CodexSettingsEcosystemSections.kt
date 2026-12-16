package app.codex.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codex.core.i18n.tr
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.terminal.CodexEngineController
import app.codex.core.terminal.CodexNotificationCenter
import app.codex.protocol.SkillMetadata
import app.codex.runtime.CodexNotificationBridge
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexInsetField
import app.codex.ui.models.CodexSearchField
import app.codex.ui.models.FormActionChip
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.PrimaryAction
import app.codex.ui.models.SecondaryAction
import app.codex.ui.models.TagPill
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveSheet
import app.codex.ui.theme.CodexExpressiveTokens
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Sparkles
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * 4-Tab Extensions Hub opened from Deck 0 Sidebar (`CodexRoute.Ecosystem`).
 * Delegates directly to the exact same ground-up Expressive managers used by Settings drill-downs.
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
                .padding(horizontal = CodexExpressiveTokens.PageHorizontal, vertical = 6.dp),
        ) {
            CodexExpressiveSegmentBar(
                labels = listOf(
                    "MCP",
                    "Skills",
                    tr("插件", "Plugins"),
                    "Hooks",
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
 * Dedicated Expressive Skills Manager (`skills/list`, `skills/config/write`,
 * `skills/extraRoots/set`) + full upstream `[skills]` config controls
 * (`include_instructions`, `bundled.enabled`, `max_context_tokens`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SkillsManagerView(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val cfg = eco.config

    var searchQuery by remember { mutableStateOf("") }
    var showExtraRootsSheet by remember { mutableStateOf(false) }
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
        contentPadding = PaddingValues(
            start = CodexExpressiveTokens.PageHorizontal,
            end = CodexExpressiveTokens.PageHorizontal,
            top = 8.dp,
            bottom = 36.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "skills_action_card") {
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
                            Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(18.dp))
                        }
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
                            onClick = { showExtraRootsSheet = true },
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

        // Upstream [skills] global controls
        item(key = "skills_global_hdr") {
            CodexSectionTitle(tr("全局技能注入策略 ([skills])", "Global Skills Policy ([skills])"))
        }
        item(key = "skills_global_card") {
            CodexExpressiveCard {
                Column {
                    ModelsToggleRow(
                        title = tr("自动注入 Skills 使用说明", "Include Skills Instructions"),
                        supporting = tr(
                            "skills.include_instructions · 在每轮上下文中注入可用技能目录",
                            "skills.include_instructions · injects available skills catalog into turns",
                        ),
                        checked = cfg.skillsIncludeInstructions,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "skills.include_instructions", JsonPrimitive(it),
                                tr("Skills 说明注入开关已更新", "Skills instructions toggle updated"),
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("启用 Codex 内置技能", "Enable Bundled Skills"),
                        supporting = tr(
                            "skills.bundled.enabled · 随官方二进制内置的系统技能",
                            "skills.bundled.enabled · built-in skills shipped with Codex",
                        ),
                        checked = cfg.skillsBundledEnabled,
                        onCheckedChange = {
                            ecoController.writeConfigSetting(
                                ctx, "skills.bundled.enabled", JsonPrimitive(it),
                                tr("内置技能开关已更新", "Bundled skills updated"),
                                refreshEcosystem = true,
                            )
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("技能目录最大上下文 Token 上限 (skills.max_context_tokens)", "Skills Catalog Token Budget"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.ink,
                        )
                        val tokenOpts: List<Pair<Int?, String>> = listOf(
                            null to tr("默认 (2%)", "Default (2%)"),
                            2_000 to "2K",
                            4_000 to "4K",
                            6_000 to "6K",
                            10_000 to "10K",
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            tokenOpts.forEach { (limit, label) ->
                                CodexChip(
                                    text = label,
                                    selected = cfg.skillsMaxContextTokens == limit,
                                    onClick = {
                                        ecoController.writeConfigSetting(
                                            ctx,
                                            "skills.max_context_tokens",
                                            if (limit == null) JsonNull else JsonPrimitive(limit),
                                            tr("技能目录预算已设为 $label", "Skills catalog budget set to $label"),
                                        )
                                    },
                                )
                            }
                        }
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
                )
            }
        }

        item(key = "skills_list_hdr") {
            CodexSectionTitle(tr("已发现技能（${filteredSkills.size}）", "Discovered Skills (${filteredSkills.size})"))
        }

        if (filteredSkills.isEmpty()) {
            item(key = "skills_empty") {
                CodexExpressiveCard {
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
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    )
                }
            }
        } else {
            item(key = "skills_list_card") {
                CodexExpressiveCard {
                    Column {
                        filteredSkills.forEachIndexed { idx, skill ->
                            if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { inspectingSkill = skill }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (skill.enabled) p.ink else p.inkMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (skill.scope.isNotBlank()) TagPill(skill.scope)
                                        if (!skill.pluginId.isNullOrBlank()) TagPill(tr("插件", "plugin"), tone = p.accent)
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

    if (showExtraRootsSheet) {
        CodexExpressiveSheet(
            title = tr("配置额外 Skills 扫描目录", "Extra Skill Roots"),
            subtitle = "skills/extraRoots/set",
            onDismiss = { showExtraRootsSheet = false },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = tr("每行一个绝对路径（或用逗号分隔），例如 /root/my-skills。", "One absolute path per line (or comma-separated)."),
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkMuted,
                )
                CodexInsetField(
                    value = extraRootsDraft,
                    onValueChange = { extraRootsDraft = it },
                    placeholder = "/root/my-skills\n/root/projects/shared-skills",
                    singleLine = false,
                    minHeight = 96.dp,
                    monospace = true,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryAction(
                        text = tr("取消", "Cancel"),
                        modifier = Modifier.weight(1f),
                        onClick = { showExtraRootsSheet = false },
                    )
                    PrimaryAction(
                        text = tr("保存并重扫", "Save & Scan"),
                        modifier = Modifier.weight(1.2f),
                        onClick = {
                            ecoController.setSkillExtraRoots(ctx, extraRootsDraft)
                            showExtraRootsSheet = false
                        },
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }

    inspectingSkill?.let { skill ->
        CodexExpressiveSheet(
            title = skill.displayName,
            subtitle = listOfNotNull(skill.scope.takeIf { it.isNotBlank() }, skill.pluginId?.takeIf { it.isNotBlank() }).joinToString(" · "),
            onDismiss = { inspectingSkill = null },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (skill.displayDescription.isNotBlank()) {
                    Text(skill.displayDescription, style = MaterialTheme.typography.bodySmall, color = p.inkSecondary)
                }
                if (skill.path.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(codexSquircle(12.dp))
                            .background(p.surfaceWell)
                            .border(0.5.dp, p.borderLight, codexSquircle(12.dp))
                            .padding(12.dp),
                    ) {
                        Text(skill.path, style = CodexTabularMonoStyle.copy(fontSize = 11.sp), color = p.inkSecondary)
                    }
                }
                CodexExpressiveCard {
                    ModelsToggleRow(
                        title = tr("启用该技能", "Enable Skill"),
                        supporting = tr("对话中可通过 \$${skill.name} 触发", "Invoke via \$${skill.name} in chat"),
                        checked = skill.enabled,
                        onCheckedChange = {
                            ecoController.toggleSkill(ctx, skill)
                            inspectingSkill = null
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/**
 * Dedicated Expressive Dual-OS Runtime, Remote Control & External Config Migration Page.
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
        contentPadding = PaddingValues(
            start = CodexExpressiveTokens.PageHorizontal,
            end = CodexExpressiveTokens.PageHorizontal,
            top = 8.dp,
            bottom = 36.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Dual-OS Runtime Environment
        item(key = "rr_runtime_hdr") {
            CodexSectionTitle(tr("双系统运行环境", "Dual-OS Runtime Environment"))
        }
        item(key = "rr_runtime_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.HardDrive, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = tr("Ubuntu 24.04 与 Native Termux 物理平级隔离", "Isolated Ubuntu 24.04 & Native Termux runtimes"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkSecondary,
                        )
                    }
                    CodexExpressiveSegmentBar(
                        labels = listOf("Ubuntu 24.04", "Native Termux"),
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
                        if (rt.codeModeHostPresent) TagPill("Code Mode", tone = p.accent)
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
                }
            }
        }

        // 1b. Background Keep-Alive & Ground-Up 4-Channel Notifications
        item(key = "rr_keepalive_hdr") {
            CodexSectionTitle(tr("后台保活与原生通知系统", "Background Keep-Alive & Notifications"))
        }
        item(key = "rr_keepalive_card") {
            val notifPrefs by CodexNotificationBridge.prefs.collectAsStateWithLifecycle()
            val engineStatus by CodexEngineController.status.collectAsStateWithLifecycle()
            val pm = remember(ctx) { ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager }
            val batteryExempt = runCatching { pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true }.getOrDefault(false)
            val notifGranted = CodexNotificationCenter.hasNotificationPermission(ctx)

            CodexExpressiveCard {
                Column {
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TagPill(
                                text = if (batteryExempt) tr("电池不受限", "Battery Unrestricted") else tr("受电池优化限制", "Battery Optimized"),
                                tone = if (batteryExempt) p.success else p.warning,
                            )
                            TagPill(
                                text = if (notifGranted) tr("通知权限已授予", "Notifications Granted") else tr("通知权限未开启", "Notifications Off"),
                                tone = if (notifGranted) p.success else p.warning,
                            )
                            if (engineStatus.wakeLockHeld || engineStatus.wifiLockHeld) {
                                TagPill(
                                    text = listOfNotNull(
                                        if (engineStatus.wakeLockHeld) "WakeLock" else null,
                                        if (engineStatus.wifiLockHeld) "WifiLock" else null,
                                    ).joinToString(" + "),
                                    tone = p.accent,
                                )
                            }
                            if (engineStatus.activeTerminalCount > 0) {
                                TagPill(
                                    text = tr("${engineStatus.activeTerminalCount} 个后台终端", "${engineStatus.activeTerminalCount} PTY(s)"),
                                    tone = p.accent,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            SecondaryAction(
                                text = if (batteryExempt) {
                                    tr("电池策略已放行", "Battery Exempt")
                                } else {
                                    tr("放行电池优化", "Ignore Battery Opt")
                                },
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
                            SecondaryAction(
                                text = tr("系统通知渠道", "System Channels"),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    runCatching {
                                        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        } else {
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = Uri.parse("package:${ctx.packageName}")
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        }
                                        ctx.startActivity(intent)
                                    }
                                },
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("强力后台常驻保活", "Persistent Background Keep-Alive"),
                        supporting = tr(
                            "保持前台服务、CPU 唤醒锁与低延迟 Wi-Fi 锁，切后台、锁屏或切换网络不掉线",
                            "Holds FGS, WakeLock, and low-latency WifiLock so backgrounding or screen lock never disconnects",
                        ),
                        checked = notifPrefs.keepAliveEnabled,
                        onCheckedChange = { enabled ->
                            CodexNotificationBridge.updatePrefs(ctx) { it.copy(keepAliveEnabled = enabled) }
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("高优先级审批与人工响应通知", "High-Priority Approval & Input Alerts"),
                        supporting = tr(
                            "后台收到命令/文件审批、权限升级、提问输入或 MCP 请求时立即弹窗提醒并支持快捷处理",
                            "Heads-up alerts for approvals, permissions, user input, and MCP requests with safe request-bound actions",
                        ),
                        checked = notifPrefs.approvalsEnabled,
                        onCheckedChange = { enabled ->
                            CodexNotificationBridge.updatePrefs(ctx) { it.copy(approvalsEnabled = enabled) }
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("任务完成与断连告警通知", "Task Results & Disconnect Alerts"),
                        supporting = tr(
                            "后台轮次完成（含耗时与改动统计）、执行失败或引擎断连时提醒，点击直达目标对话",
                            "Alerts on background turn completion (with duration & diff stats), failure, or disconnect with exact deep link",
                        ),
                        checked = notifPrefs.turnResultsEnabled,
                        onCheckedChange = { enabled ->
                            CodexNotificationBridge.updatePrefs(ctx) { it.copy(turnResultsEnabled = enabled) }
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("子代理与后台终端退出通知", "Sub-Agent & Background Terminal Alerts"),
                        supporting = tr(
                            "子代理完成/失败或后台 PTY 终端长耗时命令结束时推送结果，点击直达对应标签",
                            "Notifies when sub-agents finish/fail or background PTY commands exit with direct tab jump",
                        ),
                        checked = notifPrefs.backgroundTasksEnabled,
                        onCheckedChange = { enabled ->
                            CodexNotificationBridge.updatePrefs(ctx) { it.copy(backgroundTasksEnabled = enabled) }
                        },
                    )
                }
            }
        }

        // 2. Remote Control & Paired Clients
        item(key = "rr_remote_hdr") {
            CodexSectionTitle(tr("远程控制与设备配对", "Remote Control & Paired Devices"))
        }
        item(key = "rr_remote_card") {
            CodexExpressiveCard {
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
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        eco.remotePairing?.let { pair ->
                            val code = pair.displayCode
                            if (!code.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(codexSquircle(12.dp))
                                        .background(p.accentSoft)
                                        .border(0.5.dp, p.accent.copy(alpha = 0.45f), codexSquircle(12.dp))
                                        .padding(12.dp),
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
                            HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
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
                CodexSectionTitle(
                    tr("外部代理配置迁移（${eco.externalConfigs.size}）", "External Config Migration (${eco.externalConfigs.size})"),
                )
            }
            item(key = "rr_ext_cfg_card") {
                CodexExpressiveCard {
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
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
