package app.codex.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import app.codex.BuildConfig
import app.codex.core.i18n.CodexLanguage
import app.codex.core.i18n.CodexLocale
import app.codex.core.i18n.tr
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.termux.GuestSystem
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexColorMode
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.CodexThemePreset
import app.codex.ui.theme.CodexThemeStore
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.BatteryCharging
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.Shield
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X

/**
 * Unified Codex Ecosystem, Dual-System Runtime, Optical/Accessibility Preferences,
 * Official 15-Preset Theme Engine, and atomic `~/.codex/config.toml` Editor.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodexSettingsScreen(
    capabilities: CodexVisualCapabilities,
    onBack: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val ecoController = CodexEcosystemController.shared
    val eco by ecoController.state.collectAsState()
    val rtController = CodexRuntimeController.shared
    val rt by rtController.state.collectAsState()

    var showConfigEditor by remember { mutableStateOf(false) }
    var configDraft by remember(eco.configTomlContent) { mutableStateOf(eco.configTomlContent) }

    LaunchedEffect(Unit) {
        ecoController.refresh(ctx)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.surfaceWell)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(Lucide.ArrowLeft, null, tint = p.ink, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(tr("生态与设置", "Ecosystem & Settings"), style = MaterialTheme.typography.titleMedium, color = p.ink)
                Text(
                    text = "Codex ${BuildConfig.VERSION_NAME} · ${BuildConfig.UPSTREAM_CODEX_TAG} · ${capabilities.tier.name}",
                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                    color = p.inkMuted,
                )
            }
            IconButton(onClick = { ecoController.refresh(ctx) }, modifier = Modifier.size(36.dp)) {
                Icon(Lucide.RefreshCw, null, tint = p.inkSecondary, modifier = Modifier.size(16.dp))
            }
        }

        val banner = eco.errorMessage ?: eco.statusMessage
        if (!banner.isNullOrBlank()) {
            val isErr = eco.errorMessage != null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isErr) p.dangerSoft else p.accentSoft)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(banner, style = MaterialTheme.typography.labelMedium, color = if (isErr) p.danger else p.accent, modifier = Modifier.weight(1f))
                Icon(Lucide.X, null, tint = p.inkMuted, modifier = Modifier.size(14.dp).clickable { ecoController.clearBanner() })
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 1. Language (Zero-restart Bilingual EN / ZH-CN)
            item(key = "sec_lang") {
                SettingsCard(title = tr("界面语言（零重启即时切换）", "Language (Zero-Restart)"), icon = Lucide.Globe) {
                    val cur = CodexLocale.currentLanguageState
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        val langs = listOf(
                            CodexLanguage.System to tr("跟随系统", "System"),
                            CodexLanguage.English to "English",
                            CodexLanguage.SimplifiedChinese to "简体中文", // i18n-ok
                        )
                        langs.forEach { (lang, label) ->
                            SelectablePill(
                                label = label,
                                selected = cur == lang,
                                onClick = { CodexLocale.setLanguage(lang) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 2. Appearance, 15 Presets, AMOLED, Optical & Accessibility Controls
            item(key = "sec_appearance") {
                SettingsCard(title = tr("外观、液态玻璃与无障碍", "Appearance, Optical Glass & Accessibility"), icon = Lucide.Palette) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        val modes = listOf(
                            CodexColorMode.System to tr("跟随系统", "System"),
                            CodexColorMode.Dark to tr("深色炭黑", "Dark"),
                            CodexColorMode.Light to tr("浅色", "Light"),
                        )
                        modes.forEach { (mode, label) ->
                            SelectablePill(
                                label = label,
                                selected = CodexThemeStore.currentColorModeState == mode,
                                onClick = { CodexThemeStore.setColorMode(mode) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(tr("官方主题预设（自动同步 [tui] theme）", "Official Presets (Auto-sync [tui] theme)"), style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CodexThemePreset.entries.forEach { preset ->
                            val selected = CodexThemeStore.currentPresetState == preset
                            Row(
                                modifier = Modifier
                                    .clip(codexSquircle(CodexRadii.Pill))
                                    .background(if (selected) p.accentSoft else p.surfaceWell)
                                    .border(0.75.dp, if (selected) p.accent else p.border, codexSquircle(CodexRadii.Pill))
                                    .clickable {
                                        CodexThemeStore.setPreset(preset)
                                        ecoController.syncThemePresetToConfig(ctx, preset)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(9.dp).clip(CircleShape).background(if (p.isDark) preset.accentDark else preset.accentLight))
                                Spacer(Modifier.width(6.dp))
                                Text(preset.displayName, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp), color = if (selected) p.accent else p.ink)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    SettingsSwitchRow(
                        title = tr("AMOLED 纯黑底层 (#000000)", "AMOLED Pure Black (#000000)"),
                        subtitle = tr("将深色模式 L0/L1 画布压至纯黑以节省屏幕功耗", "Pitch-black L0/L1 canvas in dark mode"),
                        checked = CodexThemeStore.amoledPureBlackState,
                        onCheckedChange = { CodexThemeStore.setAmoledPureBlack(it) },
                    )
                    SettingsSwitchRow(
                        title = tr("减少模糊效果（不透明炭灰平替）", "Reduce Blur Effects (Opaque Charcoal)"),
                        subtitle = tr("关闭实时液态玻璃采样，切换至零功耗实色表面", "Switch liquid glass surfaces to crisp opaque charcoal"),
                        checked = CodexThemeStore.reduceBlurState,
                        onCheckedChange = { CodexThemeStore.setReduceBlur(it) },
                    )
                    SettingsSwitchRow(
                        title = tr("减弱动态效果", "Reduce Motion"),
                        subtitle = tr("禁用空间弹跳动画，始终保留清晰任务进度标识", "Disable spatial springs while preserving progress indicators"),
                        checked = CodexThemeStore.reduceMotionState,
                        onCheckedChange = { CodexThemeStore.setReduceMotion(it) },
                    )
                    SettingsSwitchRow(
                        title = tr("思考状态 112° 扫光特效", "Thinking 112° Text Shimmer"),
                        subtitle = tr("独立开关，可在关闭装饰扫光的同时保留波形进度条", "Independent toggle — disable shimmer without hiding progress"),
                        checked = CodexThemeStore.shimmerEnabledState,
                        onCheckedChange = { CodexThemeStore.setShimmerEnabled(it) },
                    )
                }
            }

            // 3. Dual-System Execution Runtime (Ubuntu 24.04 4-Engine + Native Termux)
            item(key = "sec_runtime") {
                SettingsCard(title = tr("双系统运行环境（平级隔离）", "Dual-System Runtime (Isolated)"), icon = Lucide.HardDrive) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        SelectablePill(
                            label = "Ubuntu 24.04",
                            selected = rt.activeSystem == GuestSystem.Ubuntu,
                            onClick = { rtController.switchSystem(ctx, GuestSystem.Ubuntu) },
                            modifier = Modifier.weight(1f),
                        )
                        SelectablePill(
                            label = "Native Termux",
                            selected = rt.activeSystem == GuestSystem.Termux,
                            onClick = { rtController.switchSystem(ctx, GuestSystem.Termux) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rt.activeSystem == GuestSystem.Ubuntu) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            GuestEngine.entries.forEach { engine ->
                                SelectablePill(
                                    label = engine.name,
                                    selected = rt.activeEngine == engine,
                                    onClick = { rtController.selectEngine(ctx, engine) },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = rt.stepDetail.ifBlank { rt.stepLabel }.ifBlank { "${rt.activeSystem.name} · ${rt.activeEngine.name}" },
                        style = CodexTabularMonoStyle,
                        color = p.inkSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { rtController.boot(ctx) },
                        shape = codexSquircle(CodexRadii.Button),
                    ) {
                        Icon(Lucide.RefreshCw, null, tint = p.accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("重启并重连 Codex App Server", "Restart & Reconnect App Server"), color = p.ink)
                    }
                }
            }

            // 4. Codex Ecosystem Hub (Skills, MCP, Plugins, Hooks, Experimental Features, Remote Control)
            item(key = "sec_mcp_skills") {
                SettingsCard(title = tr("MCP 服务器与 Skills 技能", "MCP Servers & Skills"), icon = Lucide.Plug) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = tr("已配置 ${eco.mcpServers.size} 个 MCP 服务", "${eco.mcpServers.size} MCP servers"),
                            style = MaterialTheme.typography.labelMedium,
                            color = p.inkSecondary,
                        )
                        TextButton(onClick = { ecoController.reloadMcpServers(ctx) }) {
                            Text(tr("全部重载", "Reload All"), color = p.accent)
                        }
                    }
                    eco.mcpServers.forEach { srv ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(codexSquircle(CodexRadii.Button))
                                .background(p.surfaceWell)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(srv.name, style = CodexTabularMonoStyle, color = p.ink)
                                Text(
                                    text = "${srv.toolCount} tools · ${srv.authStatus}",
                                    style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                                    color = p.inkMuted,
                                )
                            }
                            if (srv.authStatus.contains("oauth", ignoreCase = true) || srv.authStatus.contains("unauth", ignoreCase = true)) {
                                TextButton(onClick = { ecoController.startMcpOAuth(ctx, srv.name) }) {
                                    Text("OAuth", color = p.accent)
                                }
                            }
                        }
                    }

                    if (eco.skills.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(tr("已发现技能（${eco.skills.size}）", "Discovered Skills (${eco.skills.size})"), style = MaterialTheme.typography.labelMedium, color = p.inkSecondary)
                        eco.skills.forEach { sk ->
                            SettingsSwitchRow(
                                title = "$${sk.name}",
                                subtitle = sk.description.ifBlank { sk.path },
                                checked = sk.enabled,
                                onCheckedChange = { ecoController.toggleSkill(ctx, sk) },
                            )
                        }
                    }
                }
            }

            item(key = "sec_plugins_hooks") {
                SettingsCard(title = tr("插件、Hooks 与实验特性", "Plugins, Hooks & Experimental Features"), icon = Lucide.Sparkles) {
                    if (eco.plugins.isNotEmpty()) {
                        eco.plugins.forEach { pl ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.name.ifBlank { pl.id }, style = MaterialTheme.typography.labelMedium, color = p.ink)
                                    if (pl.description.isNotBlank()) {
                                        Text(pl.description, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp), color = p.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (pl.installed) {
                                    TextButton(onClick = { ecoController.uninstallPlugin(ctx, pl.id) }) {
                                        Text(tr("卸载", "Uninstall"), color = p.danger)
                                    }
                                }
                            }
                        }
                    } else {
                        Text(tr("未安装额外插件 · 已加载 ${eco.hooks.size} 个 Hooks / ${eco.apps.size} 个 Apps", "No extra plugins · ${eco.hooks.size} hooks · ${eco.apps.size} apps"), style = MaterialTheme.typography.bodyMedium, color = p.inkMuted)
                    }

                    if (eco.experimentalFeatures.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        eco.experimentalFeatures.take(8).forEach { feat ->
                            SettingsSwitchRow(
                                title = feat.displayName?.takeIf { it.isNotBlank() } ?: feat.name,
                                subtitle = feat.description.orEmpty().ifBlank { feat.stage },
                                checked = feat.enabled,
                                onCheckedChange = { ecoController.toggleExperimentalFeature(ctx, feat) },
                            )
                        }
                    }
                }
            }

            // 5. Remote Control Pairing & Memory
            item(key = "sec_remote_memory") {
                SettingsCard(title = tr("远程配对与记忆库", "Remote Control & Memory"), icon = Lucide.Server) {
                    val rcEnabled = eco.remoteControl?.enabled == true
                    SettingsSwitchRow(
                        title = tr("启用 Codex 远程控制", "Enable Codex Remote Control"),
                        subtitle = tr("已连接客户端：${eco.remoteClients.size}", "Connected clients: ${eco.remoteClients.size}"),
                        checked = rcEnabled,
                        onCheckedChange = { ecoController.toggleRemoteControl(ctx, it) },
                    )
                    eco.remotePairing?.let { pair ->
                        if (!pair.pairingCode.isNullOrBlank()) {
                            Text(
                                text = tr("配对码：${pair.pairingCode}", "Pairing code: ${pair.pairingCode}"),
                                style = CodexTabularMonoStyle.copy(fontWeight = FontWeight.Bold),
                                color = p.accent,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { ecoController.startRemotePairing() }, shape = codexSquircle(CodexRadii.Button)) {
                            Text(tr("生成配对码", "Start Pairing"), color = p.ink)
                        }
                        OutlinedButton(onClick = { ecoController.resetMemory() }, shape = codexSquircle(CodexRadii.Button)) {
                            Icon(Lucide.Trash2, null, tint = p.danger, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(tr("重置记忆", "Reset Memory"), color = p.danger)
                        }
                    }
                }
            }

            // 6. ~/.codex/config.toml Atomic Editor + Android Keep-Alive
            item(key = "sec_config_system") {
                SettingsCard(title = tr("配置文件与后台保活", "config.toml & Background Keep-Alive"), icon = Lucide.FileCode2) {
                    Text(
                        text = eco.configTomlPath.ifBlank { "~/.codex/config.toml" },
                        style = CodexTabularMonoStyle,
                        color = p.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                configDraft = eco.configTomlContent
                                showConfigEditor = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = p.ctaBg, contentColor = p.ctaInk),
                            shape = codexSquircle(CodexRadii.Button),
                        ) {
                            Text(tr("编辑 config.toml", "Edit config.toml"))
                        }
                        OutlinedButton(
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
                            shape = codexSquircle(CodexRadii.Button),
                        ) {
                            Icon(Lucide.BatteryCharging, null, tint = p.success, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(tr("忽略电池优化", "Battery Whitelist"), color = p.ink)
                        }
                    }
                }
            }
        }
    }

    if (showConfigEditor) {
        AlertDialog(
            onDismissRequest = { showConfigEditor = false },
            containerColor = p.surfaceElevated,
            title = { Text("~/.codex/config.toml", style = CodexTabularMonoStyle, color = p.ink) },
            text = {
                OutlinedTextField(
                    value = configDraft,
                    onValueChange = { configDraft = it },
                    textStyle = CodexTabularMonoStyle.copy(color = p.ink, fontSize = 11.sp),
                    minLines = 10,
                    maxLines = 16,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        ecoController.saveConfigToml(ctx, configDraft)
                        showConfigEditor = false
                    },
                ) {
                    Text(tr("原子保存", "Save"), color = p.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfigEditor = false }) {
                    Text(tr("取消", "Cancel"), color = p.inkSecondary)
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(p.surface, shape)
            .border(0.75.dp, p.border, shape)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = p.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = p.ink)
        }
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun SelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val shape = codexSquircle(CodexRadii.Button)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) p.accentSoft else p.surfaceWell, shape)
            .border(0.75.dp, if (selected) p.accent else p.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            color = if (selected) p.accent else p.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = p.ink)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp), color = p.inkMuted, maxLines = 2)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
