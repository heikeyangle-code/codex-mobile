package app.codex.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.codex.BuildConfig
import app.codex.R
import app.codex.core.i18n.CodexLanguage
import app.codex.core.i18n.CodexLocale
import app.codex.core.i18n.codexString
import app.codex.core.i18n.tr
import app.codex.core.render.CodexMarkdownText
import app.codex.core.runtime.GuestEngine
import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.terminal.CodexTerminalManager
import app.codex.core.terminal.TerminalPane
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexColorMode
import app.codex.ui.theme.CodexPalette
import app.codex.ui.theme.CodexThemePreset
import app.codex.ui.theme.CodexThemeStore
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.BatteryCharging
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.X
import kotlinx.serialization.Serializable

/**
 * Top-level Navigation 3 destinations for Codex for Android.
 */
@Serializable
sealed interface CodexRoute : NavKey {
    @Serializable
    data object Chat : CodexRoute

    @Serializable
    data object Terminal : CodexRoute

    @Serializable
    data object Models : CodexRoute

    @Serializable
    data object Settings : CodexRoute
}

@Composable
fun CodexAppRoot(
    runtimeController: CodexRuntimeController = CodexRuntimeController.shared,
) {
    val palette = LocalCodexPalette.current
    val runtimeState by runtimeController.state.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(CodexRoute.Chat)
    val currentRoute = backStack.lastOrNull() as? CodexRoute ?: CodexRoute.Chat

    fun switchTab(target: CodexRoute) {
        if (currentRoute == target) return
        backStack.clear()
        backStack.add(target)
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg),
        containerColor = palette.bg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            CodexTopBar(
                currentRoute = currentRoute,
                runtimeState = runtimeState,
                palette = palette,
            )
        },
        bottomBar = {
            CodexBottomBar(
                currentRoute = currentRoute,
                onSelect = ::switchTab,
                palette = palette,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            NavDisplay(
                backStack = backStack,
                onBack = {
                    if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider {
                    entry<CodexRoute.Chat> {
                        ChatOverviewScreen(
                            runtimeState = runtimeState,
                            runtimeController = runtimeController,
                            onOpenTerminal = { switchTab(CodexRoute.Terminal) },
                            palette = palette,
                        )
                    }
                    entry<CodexRoute.Terminal> {
                        WorkspaceTerminalScreen(
                            runtimeState = runtimeState,
                            palette = palette,
                        )
                    }
                    entry<CodexRoute.Models> {
                        ModelsOverviewScreen(palette = palette)
                    }
                    entry<CodexRoute.Settings> {
                        SettingsScreen(
                            runtimeState = runtimeState,
                            runtimeController = runtimeController,
                            palette = palette,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun CodexTopBar(
    currentRoute: CodexRoute,
    runtimeState: CodexRuntimeController.RuntimeUiState,
    palette: CodexPalette,
) {
    val title = when (currentRoute) {
        CodexRoute.Chat -> "Codex"
        CodexRoute.Terminal -> codexString(R.string.nav_workspace)
        CodexRoute.Models -> codexString(R.string.nav_models)
        CodexRoute.Settings -> codexString(R.string.nav_settings)
    }
    val statusColor = when (runtimeState.phase) {
        CodexRuntimeController.BootPhase.Ready -> palette.success
        CodexRuntimeController.BootPhase.Booting -> palette.warning
        CodexRuntimeController.BootPhase.Error -> palette.danger
        CodexRuntimeController.BootPhase.Idle -> palette.inkMuted
    }
    val envBadge = if (runtimeState.activeSystem == GuestSystem.Ubuntu) {
        "Ubuntu · ${runtimeState.activeEngine.name}"
    } else {
        "Termux"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.bg)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = palette.ink,
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                    )
                    Text(
                        text = envBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary,
                    )
                }
            }
        }
        HorizontalDivider(color = palette.border, thickness = 1.dp)
    }
}

@Composable
private fun CodexBottomBar(
    currentRoute: CodexRoute,
    onSelect: (CodexRoute) -> Unit,
    palette: CodexPalette,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surface)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(color = palette.border, thickness = 1.dp)
        NavigationBar(
            containerColor = palette.surface,
            tonalElevation = 0.dp,
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            val items = listOf(
                Triple(CodexRoute.Chat, codexString(R.string.nav_chat), Lucide.MessageSquare),
                Triple(CodexRoute.Terminal, codexString(R.string.nav_workspace), Lucide.Terminal),
                Triple(CodexRoute.Models, codexString(R.string.nav_models), Lucide.Cpu),
                Triple(CodexRoute.Settings, codexString(R.string.nav_settings), Lucide.Settings),
            )
            items.forEach { (route, label, icon) ->
                val selected = currentRoute == route
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(route) },
                    icon = { Icon(imageVector = icon, contentDescription = label, modifier = Modifier.size(20.dp)) },
                    label = { Text(text = label, style = MaterialTheme.typography.labelMedium) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = palette.accent,
                        selectedTextColor = palette.accent,
                        unselectedIconColor = palette.inkMuted,
                        unselectedTextColor = palette.inkMuted,
                        indicatorColor = palette.accentSoft,
                    ),
                )
            }
        }
    }
}

@Composable
private fun ChatOverviewScreen(
    runtimeState: CodexRuntimeController.RuntimeUiState,
    runtimeController: CodexRuntimeController,
    onOpenTerminal: () -> Unit,
    palette: CodexPalette,
) {
    val context = LocalContext.current
    val hostStatus by CodexAppServerHost.shared.status.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "runtime_card") {
            RuntimeStatusCard(
                runtimeState = runtimeState,
                hostStatus = hostStatus,
                onRetry = { runtimeController.boot(context) },
                onRepair = { runtimeController.boot(context, repair = true) },
                onRestartServer = { runtimeController.restartAppServer(context) },
                onOpenTerminal = onOpenTerminal,
                palette = palette,
            )
        }
        item(key = "render_preview") {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = tr("Codex 原生引擎基础已就绪", "Codex Native Foundation Ready"),
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.ink,
                    )
                    val previewZh = "基于上游 **openai/codex `${BuildConfig.UPSTREAM_CODEX_TAG}`** 构建：\n\n- 双系统隔离执行：**Ubuntu 24.04 四引擎容器** + **原生 Termux**（`app.cdx/files/tx`）\n- 零闪烁 Markdown、语法高亮与离线 MathJax 4 / Mermaid 12 管线\n- 前往 **终端** 标签可直接运行 `codex --version` 验证双系统运行时" // i18n-ok
                    val previewEn = "Built on upstream **openai/codex `${BuildConfig.UPSTREAM_CODEX_TAG}`**:\n\n- Isolated dual-system execution: **Ubuntu 24.04 4-engine container** + **native Termux** (`app.cdx/files/tx`)\n- Zero-flash Markdown, syntax highlighting, and offline MathJax 4 / Mermaid 12 pipeline\n- Open the **Terminal** tab to run `codex --version` inside the active guest runtime"
                    CodexMarkdownText(markdown = tr(previewZh, previewEn))
                }
            }
        }
    }
}

@Composable
private fun RuntimeStatusCard(
    runtimeState: CodexRuntimeController.RuntimeUiState,
    hostStatus: CodexAppServerHost.HostStatus,
    onRetry: () -> Unit,
    onRepair: () -> Unit,
    onRestartServer: () -> Unit,
    onOpenTerminal: () -> Unit,
    palette: CodexPalette,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val headline = when (runtimeState.phase) {
                CodexRuntimeController.BootPhase.Ready -> codexString(R.string.runtime_ready_title)
                CodexRuntimeController.BootPhase.Booting -> codexString(R.string.runtime_booting_title)
                CodexRuntimeController.BootPhase.Error -> codexString(R.string.runtime_error_title)
                CodexRuntimeController.BootPhase.Idle -> codexString(R.string.runtime_booting_title)
            }
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium,
                color = palette.ink,
            )
            if (runtimeState.stepLabel.isNotBlank()) {
                Text(
                    text = runtimeState.stepLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkSecondary,
                )
            }
            if (runtimeState.phase == CodexRuntimeController.BootPhase.Booting) {
                LinearProgressIndicator(
                    progress = { runtimeState.progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = palette.accent,
                    trackColor = palette.surfaceRaised,
                )
                if (runtimeState.stepDetail.isNotBlank()) {
                    Text(
                        text = runtimeState.stepDetail,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (runtimeState.errorMessage != null) {
                Text(
                    text = runtimeState.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.danger,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    ) {
                        Text(codexString(R.string.runtime_retry))
                    }
                    OutlinedButton(onClick = onRepair) {
                        Text(codexString(R.string.runtime_repair), color = palette.ink)
                    }
                }
            } else if (runtimeState.phase == CodexRuntimeController.BootPhase.Ready) {
                val serverLine = when (hostStatus) {
                    is CodexAppServerHost.HostStatus.Connected -> tr(
                        "App Server 已连接 · ${hostStatus.transportMode.name} · ${hostStatus.userAgent}",
                        "App Server connected · ${hostStatus.transportMode.name} · ${hostStatus.userAgent}",
                    )
                    is CodexAppServerHost.HostStatus.Starting -> hostStatus.detail
                    is CodexAppServerHost.HostStatus.Failed -> tr(
                        "App Server 启动失败：${hostStatus.message}",
                        "App Server failed: ${hostStatus.message}",
                    )
                    CodexAppServerHost.HostStatus.Stopped -> tr("App Server 未连接", "App Server stopped")
                }
                Text(
                    text = serverLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hostStatus is CodexAppServerHost.HostStatus.Failed) palette.danger else palette.inkSecondary,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onOpenTerminal,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent,
                        ),
                    ) {
                        Icon(Lucide.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("打开原生终端", "Open Native Terminal"))
                    }
                    OutlinedButton(onClick = onRestartServer) {
                        Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(14.dp), tint = palette.ink)
                        Spacer(Modifier.width(6.dp))
                        Text(tr("重启引擎", "Restart Server"), color = palette.ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkspaceTerminalScreen(
    runtimeState: CodexRuntimeController.RuntimeUiState,
    palette: CodexPalette,
) {
    val context = LocalContext.current
    LaunchedEffect(runtimeState.phase, runtimeState.activeSystem) {
        if (runtimeState.phase == CodexRuntimeController.BootPhase.Ready && CodexTerminalManager.tabs.isEmpty()) {
            CodexTerminalManager.openOrFocus(context)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CodexTerminalManager.tabs.forEach { tab ->
                    val selected = tab.id == CodexTerminalManager.activeTab?.id
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) palette.accentSoft else palette.surfaceRaised,
                        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                        modifier = Modifier.clickable { CodexTerminalManager.selectTab(tab.id) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = tab.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) palette.accent else palette.ink,
                                maxLines = 1,
                            )
                            Icon(
                                imageVector = Lucide.X,
                                contentDescription = tr("关闭标签", "Close tab"),
                                tint = palette.inkMuted,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { CodexTerminalManager.closeTab(tab.id) },
                            )
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { CodexTerminalManager.sendText("codex --version\n") },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp),
            ) {
                Text("codex -V", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = palette.ink)
            }
            IconButton(
                onClick = { CodexTerminalManager.createTab(context) },
                enabled = runtimeState.phase == CodexRuntimeController.BootPhase.Ready,
            ) {
                Icon(Lucide.Plus, contentDescription = tr("新建终端", "New tab"), tint = palette.ink)
            }
        }
        HorizontalDivider(color = palette.border, thickness = 1.dp)

        if (runtimeState.phase != CodexRuntimeController.BootPhase.Ready) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = runtimeState.stepLabel.ifBlank { codexString(R.string.runtime_booting_title) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkSecondary,
                )
            }
        } else {
            TerminalPane(
                tab = CodexTerminalManager.activeTab,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ModelsOverviewScreen(palette: CodexPalette) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "channel_a") {
            SettingsCard(
                icon = Lucide.Cpu,
                title = tr("通道 A · Codex 原生模型（零 Node.js）", "Channel A · Codex Native (Zero Node.js)"),
                subtitle = tr(
                    "直连官方 account/*、model/list 与原生 /v1/responses 供应商，支持 ChatGPT OAuth / Device Code 与 OpenAI API Key。",
                    "Direct official account/*, model/list, and native /v1/responses providers with ChatGPT OAuth, Device Code, and API Key.",
                ),
                palette = palette,
            ) {}
        }
        item(key = "channel_b") {
            SettingsCard(
                icon = Lucide.Globe,
                title = tr("通道 B · 扩展供应商（按需懒启动）", "Channel B · Extended Providers (Lazy On-Demand)"),
                subtitle = tr(
                    "独立 @earendil-works/pi-ai 本地 127.0.0.1 /v1/responses SSE 网关，凭据完全隔离，自动同步至 ~/.codex/config.toml。",
                    "Isolated @earendil-works/pi-ai loopback 127.0.0.1 /v1/responses SSE gateway with automatic ~/.codex/config.toml sync.",
                ),
                palette = palette,
            ) {}
        }
    }
}

@Composable
private fun SettingsScreen(
    runtimeState: CodexRuntimeController.RuntimeUiState,
    runtimeController: CodexRuntimeController,
    palette: CodexPalette,
) {
    val context = LocalContext.current
    val activeLang = CodexLocale.currentLanguageState
    val activeColorMode = CodexThemeStore.currentColorModeState
    val activePreset = CodexThemeStore.currentPresetState

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "language") {
            SettingsCard(
                icon = Lucide.Globe,
                title = codexString(R.string.settings_language),
                subtitle = tr("实时生效，无需重启应用或中断会话。", "Applies immediately with zero restart."),
                palette = palette,
            ) {
                ChoiceChipRow(
                    options = listOf(
                        CodexLanguage.System to tr("跟随系统", "System"),
                        CodexLanguage.English to "English",
                        CodexLanguage.SimplifiedChinese to "简体中文", // i18n-ok
                    ),
                    selected = activeLang,
                    onSelect = { CodexLocale.setLanguage(it) },
                    palette = palette,
                )
            }
        }

        item(key = "theme") {
            SettingsCard(
                icon = Lucide.Palette,
                title = codexString(R.string.settings_appearance),
                subtitle = tr("兼容上游 Codex [tui] theme 预设。", "Compatible with upstream Codex [tui] theme presets."),
                palette = palette,
            ) {
                ChoiceChipRow(
                    options = listOf(
                        CodexColorMode.System to tr("跟随系统", "System"),
                        CodexColorMode.Light to tr("浅色", "Light"),
                        CodexColorMode.Dark to tr("深色", "Dark"),
                    ),
                    selected = activeColorMode,
                    onSelect = { CodexThemeStore.setColorMode(it) },
                    palette = palette,
                )
                Spacer(Modifier.height(10.dp))
                ChoiceChipRow(
                    options = CodexThemePreset.entries.map { it to it.displayName },
                    selected = activePreset,
                    onSelect = { CodexThemeStore.setPreset(it) },
                    palette = palette,
                )
            }
        }

        item(key = "dual_system") {
            SettingsCard(
                icon = Lucide.Terminal,
                title = codexString(R.string.settings_runtime_system),
                subtitle = tr(
                    "两套环境物理隔离存储（ubuntu 与 tx），互不污染。",
                    "Physically isolated sibling trees (ubuntu vs tx).",
                ),
                palette = palette,
            ) {
                ChoiceChipRow(
                    options = listOf(
                        GuestSystem.Ubuntu to codexString(R.string.runtime_system_ubuntu),
                        GuestSystem.Termux to codexString(R.string.runtime_system_termux),
                    ),
                    selected = runtimeState.activeSystem,
                    onSelect = { runtimeController.switchSystem(context, it) },
                    palette = palette,
                )
                if (runtimeState.activeSystem == GuestSystem.Ubuntu) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = codexString(R.string.settings_container_engine),
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.inkSecondary,
                    )
                    Spacer(Modifier.height(6.dp))
                    ChoiceChipRow(
                        options = GuestEngine.entries.map { it to it.name },
                        selected = runtimeState.activeEngine,
                        onSelect = { runtimeController.selectEngine(context, it) },
                        palette = palette,
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { runtimeController.boot(context, repair = true) },
                ) {
                    Icon(Lucide.RefreshCw, contentDescription = null, modifier = Modifier.size(15.dp), tint = palette.ink)
                    Spacer(Modifier.width(6.dp))
                    Text(codexString(R.string.runtime_repair), color = palette.ink)
                }
            }
        }

        item(key = "battery") {
            SettingsCard(
                icon = Lucide.BatteryCharging,
                title = codexString(R.string.settings_background_reliability),
                subtitle = codexString(R.string.settings_battery_desc),
                palette = palette,
            ) {
                OutlinedButton(
                    onClick = {
                        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                        } else {
                            Intent(Settings.ACTION_SETTINGS)
                        }
                        runCatching { context.startActivity(intent) }.onFailure {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        }
                    },
                ) {
                    Text(codexString(R.string.settings_battery_action), color = palette.ink)
                }
            }
        }

        item(key = "footer") {
            Text(
                text = codexString(R.string.settings_upstream_version, BuildConfig.UPSTREAM_CODEX_TAG) +
                    " · appId=${context.packageName} · targetSdk=${BuildConfig.CONFIGURED_TARGET_SDK}",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkMuted,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun SettingsCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    palette: CodexPalette,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = palette.surface,
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Text(text = title, style = MaterialTheme.typography.titleMedium, color = palette.ink)
            }
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.inkSecondary)
            content()
        }
    }
}

@Composable
private fun <T> ChoiceChipRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    palette: CodexPalette,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isSelected) palette.accentSoft else palette.surfaceRaised,
                border = BorderStroke(1.dp, if (isSelected) palette.accent else palette.border),
                modifier = Modifier.clickable { onSelect(value) },
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) palette.accent else palette.ink,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}
