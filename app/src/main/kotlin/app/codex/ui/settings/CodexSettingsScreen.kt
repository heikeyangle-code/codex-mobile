package app.codex.ui.settings

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.codex.BuildConfig
import app.codex.core.i18n.CodexLanguage
import app.codex.core.i18n.CodexLocale
import app.codex.core.i18n.tr
import app.codex.models.ChannelBRepository
import app.codex.protocol.Account
import app.codex.protocol.ReasoningEffort
import app.codex.runtime.CodexAppServerHost
import app.codex.ui.chat.CodexChatController
import app.codex.ui.effects.CodexVisualCapabilities
import app.codex.ui.effects.codexSquircle
import app.codex.ui.models.CodexChip
import app.codex.ui.models.CodexModelsController
import app.codex.ui.models.CodexSearchField
import app.codex.ui.models.CodexSegmentedTrack
import app.codex.ui.models.FormBanner
import app.codex.ui.models.ModelsCard
import app.codex.ui.models.ModelsCardPadding
import app.codex.ui.models.ModelsDivider
import app.codex.ui.models.ModelsPageHorizontal
import app.codex.ui.models.ModelsSectionLabel
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.TagPill
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexColorMode
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.CodexThemePreset
import app.codex.ui.theme.CodexThemeStore
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.FileCode2
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Palette
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Server
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.X

enum class CodexSettingsPage {
    Home,
    ToolsSecurity,
    ContextMemory,
    ResourcesStorage,
    Appearance,
    LanguageVoice,
    Ecosystem,
    System,
}

private data class SettingsSearchHit(
    val title: String,
    val subtitle: String,
    val keywords: String,
    val targetPage: CodexSettingsPage?, // null => open Models Hub
)

/**
 * Flagship Settings Hub modeled after Pi's clean mobile settings architecture:
 *  - Home: instant live search + single accent-rimmed Focus Hero Card (`Models & Providers`
 *    showing live model, channel badge, reasoning effort, and account/provider state) +
 *    3 clear visual groups (`Ecosystem & Extensions`, `Appearance, Language & Voice`,
 *    `System & Runtime`) with zero visual clutter and smooth drill-down navigation.
 *  - Drill-down sub-pages: Appearance & Optical Glass, Language & Realtime Voice,
 *    Ecosystem (MCP / Skills / Plugins / Apps / Hooks / Experimental), and System
 *    (Dual-OS Runtime / Remote Control / External Config Import / Memory / Diagnostics / `config.toml`).
 */
@Composable
fun CodexSettingsScreen(
    capabilities: CodexVisualCapabilities,
    onOpenModels: () -> Unit,
    onBack: () -> Unit,
    initialPage: CodexSettingsPage = CodexCodexSettingsPage.Home,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current
    val ecoController = CodexEcosystemController.shared
    val eco by ecoController.state.collectAsStateWithLifecycle()
    val rtController = CodexRuntimeController.shared
    val rt by rtController.state.collectAsStateWithLifecycle()
    val session by CodexAppServerHost.shared.session.collectAsStateWithLifecycle()
    val modelsUi by CodexModelsController.shared.state.collectAsStateWithLifecycle()
    val chatUi by CodexChatController.shared.ui.collectAsStateWithLifecycle()
    val customProviders by ChannelBRepository.providers.collectAsStateWithLifecycle()
    val piCatalog by ChannelBRepository.catalog.collectAsStateWithLifecycle()

    var currentPage by remember(initialPage) { mutableStateOf(initialPage) }
    var searchQuery by remember { mutableStateOf("") }

    BackHandler(enabled = currentPage != CodexCodexSettingsPage.Home && initialPage == CodexCodexSettingsPage.Home) {
        currentPage = CodexCodexSettingsPage.Home
    }

    LaunchedEffect(session.ecosystemRefreshEpoch) {
        ecoController.refresh(ctx)
    }

    val pageTitle = when (currentPage) {
        CodexCodexSettingsPage.Home -> tr("设置", "Settings")
        CodexCodexSettingsPage.ToolsSecurity -> tr("工具、沙箱与安全", "Tools, Sandbox & Security")
        CodexCodexSettingsPage.ContextMemory -> tr("上下文、推理与记忆", "Context, Reasoning & Memory")
        CodexCodexSettingsPage.ResourcesStorage -> tr("资源、存储与隐私", "Resources, Storage & Privacy")
        CodexCodexSettingsPage.Appearance -> tr("外观与主题", "Appearance & Themes")
        CodexCodexSettingsPage.LanguageVoice -> tr("语言与实时语音", "Language & Voice")
        CodexCodexSettingsPage.Ecosystem -> tr("扩展、MCP 与生态", "Ecosystem & Extensions")
        CodexCodexSettingsPage.System -> tr("引擎、远程与系统", "Engine, Remote & System")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Unified Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.bg)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (currentPage != CodexCodexSettingsPage.Home && initialPage == CodexCodexSettingsPage.Home) {
                        currentPage = CodexCodexSettingsPage.Home
                    } else {
                        onBack()
                    }
                },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(Lucide.ArrowLeft, tr("返回", "Back"), tint = p.ink, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pageTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (currentPage == CodexCodexSettingsPage.Home) {
                    Text(
                        text = "Codex ${BuildConfig.VERSION_NAME} · ${BuildConfig.UPSTREAM_CODEX_TAG} · ${capabilities.tier.name}",
                        style = CodexTabularMonoStyle.copy(fontSize = 10.5.sp),
                        color = p.inkMuted,
                    )
                }
            }
            IconButton(onClick = { ecoController.refresh(ctx) }, modifier = Modifier.size(36.dp)) {
                Icon(Lucide.RefreshCw, tr("刷新", "Refresh"), tint = p.inkSecondary, modifier = Modifier.size(16.dp))
            }
        }

        if (eco.loading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = p.accent,
                trackColor = p.surfaceWell,
            )
        }

        val banner = eco.errorMessage ?: eco.statusMessage
        if (!banner.isNullOrBlank()) {
            val isErr = eco.errorMessage != null
            FormBanner(
                text = banner,
                tone = if (isErr) p.danger else p.success,
                icon = if (isErr) Lucide.X else Lucide.Check,
                onDismiss = { ecoController.clearBanner() },
                modifier = Modifier.padding(horizontal = ModelsPageHorizontal, vertical = 6.dp),
            )
        }

        when (currentPage) {
            CodexCodexSettingsPage.Home -> SettingsHomeView(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                account = session.account ?: modelsUi.account,
                activeModelId = session.activeModel?.takeIf { it.isNotBlank() } ?: modelsUi.activeModelId,
                activeProviderId = session.activeModelProvider?.takeIf { it.isNotBlank() } ?: modelsUi.activeProviderId,
                currentEffort = chatUi.effort,
                connectedPiCount = piCatalog?.providers?.count { it.configured } ?: customProviders.size,
                eco = eco,
                rt = rt,
                onOpenModels = onOpenModels,
                onNavigate = { currentPage = it },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexCodexSettingsPage.ToolsSecurity -> ToolsSecuritySettingsPage(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexCodexSettingsPage.ContextMemory -> ContextMemorySettingsPage(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexCodexSettingsPage.ResourcesStorage -> ResourcesStorageSettingsPage(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexCodexSettingsPage.Appearance -> AppearanceSettingsPage(
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexCodexSettingsPage.LanguageVoice -> LanguageVoiceSettingsPage(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexCodexSettingsPage.Ecosystem -> CodexSettingsEcosystemTab(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexCodexSettingsPage.System -> CodexSettingsSystemTab(
                eco = eco,
                ecoController = ecoController,
                rt = rt,
                rtController = rtController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsHomeView(
    query: String,
    onQueryChange: (String) -> Unit,
    account: Account?,
    activeModelId: String,
    activeProviderId: String,
    currentEffort: ReasoningEffort,
    connectedPiCount: Int,
    eco: CodexEcosystemController.EcosystemUiState,
    rt: CodexRuntimeController.RuntimeUiState,
    onOpenModels: () -> Unit,
    onNavigate: (CodexSettingsPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val q = query.trim()

    val searchCatalog = remember(CodexLocale.currentLanguageState) {
        listOf(
            SettingsSearchHit(
                title = tr("模型与供应商", "Models & Providers"),
                subtitle = tr("Codex 原生账号、44 家 Pi-AI 供应商、OAuth 订阅、API Key、作用域模型与缓存", "Codex account, 44 Pi-AI providers, OAuth, API keys, scoped models & cache"),
                keywords = "model provider oauth subscription api key openai anthropic gemini deepseek openrouter copilot thinking cache models.json 模型 供应商 账号 思考 缓存",
                targetPage = null,
            ),
            SettingsSearchHit(
                title = tr("工具、沙箱与安全策略", "Tools, Sandbox & Security"),
                subtitle = tr("命令审批、AI 自动护航审查、沙箱读写与联网权限、Web 搜索与登录 Shell", "Approval policy, auto-review, sandbox mode, network access, web search & shell"),
                keywords = "approval sandbox network web search shell timeout security guardian review 审批 沙箱 网络 安全 联网 搜索 终端 工具 超时",
                targetPage = CodexSettingsPage.ToolsSecurity,
            ),
            SettingsSearchHit(
                title = tr("上下文、推理与记忆管理", "Context, Reasoning & Memory"),
                subtitle = tr("默认思考强度、输出详略、服务档位、自动压缩阈值、提示词注入与跨会话记忆", "Reasoning effort, verbosity, service tier, auto-compact tokens, context injection & memory"),
                keywords = "context compact token reasoning effort plan summary verbosity tier priority flex memory history 上下文 压缩 推理 思考 详略 记忆 历史 提示词",
                targetPage = CodexSettingsPage.ContextMemory,
            ),
            SettingsSearchHit(
                title = tr("资源、存储与隐私", "Resources, Storage & Privacy"),
                subtitle = tr("磁盘占用分析、安全清理缓存、压缩会话日志、线程卸载延迟、AGENTS.md 预算与遥测开关", "Disk breakdown, cache cleaner, rollout compression, thread unload, AGENTS.md limit & privacy"),
                keywords = "storage disk cache clean resource memory unload agents privacy analytics telemetry update 存储 磁盘 缓存 清理 资源 内存 隐私 遥测 更新",
                targetPage = CodexSettingsPage.ResourcesStorage,
            ),
            SettingsSearchHit(
                title = tr("MCP 服务器", "MCP Servers"),
                subtitle = tr("外部工具服务器、资源浏览与工具调用测试", "External tool servers, resources, and tool test calls"),
                keywords = "mcp server tool stdio http sse resource 服务器 工具",
                targetPage = CodexSettingsPage.Ecosystem,
            ),
            SettingsSearchHit(
                title = tr("技能、插件与连接器", "Skills, Plugins & Apps"),
                subtitle = tr("管理 Skills 目录、Marketplace 插件市场与 Apps", "Manage Skills roots, Plugin Marketplaces, and Apps"),
                keywords = "skill plugin marketplace app connector extension 技能 插件 市场 扩展",
                targetPage = CodexSettingsPage.Ecosystem,
            ),
            SettingsSearchHit(
                title = tr("Hooks 与实验特性", "Hooks & Experimental Features"),
                subtitle = tr("查看会话钩子并启停 Codex 实验功能开关", "Inspect session hooks and toggle Codex experimental feature flags"),
                keywords = "hook experimental feature flag 钩子 实验 功能",
                targetPage = CodexSettingsPage.Ecosystem,
            ),
            SettingsSearchHit(
                title = tr("外观、主题与液态玻璃", "Appearance, Themes & Optical Glass"),
                subtitle = tr("15 套官方主题预设（同步 [tui] theme）、深浅模式、AMOLED 纯黑与动态减弱", "15 official presets (synced to [tui] theme), dark/light, AMOLED black & motion"),
                keywords = "theme appearance color dark light amoled blur glass shimmer motion 主题 外观 配色 深色 浅色 纯黑 模糊",
                targetPage = CodexSettingsPage.Appearance,
            ),
            SettingsSearchHit(
                title = tr("界面语言与实时语音", "Language & Realtime Voice"),
                subtitle = tr("零重启切换中/英双语界面，选择 Codex 实时语音音色", "Zero-restart EN/ZH switch and Codex Realtime Voice selection"),
                keywords = "language chinese english bilingual voice realtime audio 语言 中文 英文 语音 音色",
                targetPage = CodexSettingsPage.LanguageVoice,
            ),
            SettingsSearchHit(
                title = tr("引擎与双系统运行环境", "Engine & Dual-OS Runtime"),
                subtitle = tr("Ubuntu 24.04 四引擎容器 / 原生 Termux 切换、自检修复与电池优化", "Ubuntu 24.04 4-engine container / Native Termux, repair & battery optimization"),
                keywords = "runtime engine ubuntu termux proot proroot tawcroot repair battery 运行时 引擎 容器 修复",
                targetPage = CodexSettingsPage.System,
            ),
            SettingsSearchHit(
                title = tr("远程控制与设备配对", "Remote Control & Pairing"),
                subtitle = tr("连接远程 Codex Desktop 服务端、管理已配对客户端", "Connect remote Codex server and manage paired clients"),
                keywords = "remote control pair desktop client token 远程 配对 桌面",
                targetPage = CodexSettingsPage.System,
            ),
            SettingsSearchHit(
                title = tr("config.toml、记忆与诊断", "config.toml, Memory & Diagnostics"),
                subtitle = tr("直接编辑 ~/.codex/config.toml、导入外部代理配置、查看记忆与诊断报告", "Edit ~/.codex/config.toml, import external configs, view memory & diagnostics"),
                keywords = "config toml memory diagnostics external import rollout 配置 记忆 诊断 导入",
                targetPage = CodexSettingsPage.System,
            ),
        )
    }

    val searchHits = remember(q, searchCatalog) {
        if (q.isEmpty()) emptyList()
        else searchCatalog.filter { hit ->
            hit.title.contains(q, ignoreCase = true) ||
                hit.subtitle.contains(q, ignoreCase = true) ||
                hit.keywords.contains(q, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 6.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Live Search Bar
        item(key = "home_search") {
            CodexSearchField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = tr("搜索设置、模型、MCP、主题或 config.toml", "Search settings, models, MCP, themes, or config.toml"),
                modifier = Modifier.padding(horizontal = ModelsPageHorizontal),
            )
        }

        if (q.isNotEmpty()) {
            if (searchHits.isEmpty()) {
                item(key = "home_no_hits") {
                    ModelsCard {
                        Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = tr("没有匹配的设置项", "No matching settings"),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = p.ink,
                            )
                            Text(
                                text = tr("换个关键词，或清空搜索浏览完整分组。", "Try another keyword, or clear search to browse categories."),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkMuted,
                            )
                        }
                    }
                }
            } else {
                item(key = "home_hits") {
                    ModelsCard {
                        Column {
                            searchHits.forEachIndexed { idx, hit ->
                                if (idx > 0) ModelsDivider(startIndent = ModelsCardPadding)
                                SettingsEntryRow(
                                    title = hit.title,
                                    supporting = hit.subtitle,
                                    onClick = {
                                        if (hit.targetPage == null) onOpenModels() else onNavigate(hit.targetPage)
                                    },
                                )
                            }
                        }
                    }
                }
            }
            return@LazyColumn
        }

        // 2. Single Accent-Rimmed Focus Hero Card (Models & Providers)
        item(key = "home_hero_models") {
            SettingsModelsHeroCard(
                account = account,
                activeModelId = activeModelId,
                activeProviderId = activeProviderId,
                currentEffort = currentEffort,
                connectedPiCount = connectedPiCount,
                onClick = onOpenModels,
            )
        }

        // 2.5 Group 0: Codex Core, Context & Resources (Zero-Form Native Controls)
        item(key = "home_grp_core") {
            val cfg = eco.config
            val approvalText = when (cfg.approvalPolicy) {
                "never" -> tr("自动放行", "Never Ask")
                "untrusted" -> tr("仅未信任", "Untrusted")
                else -> tr("按需审批", "On Request")
            }
            val sandboxText = when (cfg.sandboxMode) {
                "read-only" -> tr("只读", "Read-Only")
                "danger-full-access" -> tr("完全访问", "Full Access")
                else -> tr("工作区可写", "Workspace")
            }
            val wsText = when (cfg.webSearch) {
                "live" -> tr("实时联网", "Live Web")
                "indexed" -> tr("索引搜索", "Indexed")
                "disabled" -> tr("搜索关闭", "Web Off")
                else -> tr("缓存搜索", "Cached")
            }
            val compactText = cfg.autoCompactTokenLimit?.let { "${it / 1000}K" } ?: tr("自动压缩", "Auto Compact")
            val memText = if (cfg.memoriesUseMemories) tr("记忆已开", "Memory On") else tr("记忆已关", "Memory Off")

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ModelsSectionLabel(tr("工具、上下文与资源", "Tools, Context & Resources"))
                ModelsCard {
                    Column {
                        SettingsEntryRow(
                            title = tr("工具、沙箱与安全", "Tools, Sandbox & Security"),
                            supporting = "$approvalText · $sandboxText · $wsText",
                            icon = Lucide.ShieldCheck,
                            iconTint = p.accent,
                            onClick = { onNavigate(CodexSettingsPage.ToolsSecurity) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("上下文、推理与记忆", "Context, Reasoning & Memory"),
                            supporting = "${cfg.reasoningEffort} · $compactText · $memText",
                            icon = Lucide.SlidersHorizontal,
                            iconTint = p.info,
                            onClick = { onNavigate(CodexSettingsPage.ContextMemory) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("资源、存储与隐私", "Resources, Storage & Privacy"),
                            supporting = tr(
                                "总占用 ${formatByteSize(eco.storage.totalBytes)} · 可清理缓存 ${formatByteSize(eco.storage.cacheBytes)}",
                                "Total ${formatByteSize(eco.storage.totalBytes)} · Cache ${formatByteSize(eco.storage.cacheBytes)}",
                            ),
                            icon = Lucide.HardDrive,
                            iconTint = p.warning,
                            onClick = { onNavigate(CodexSettingsPage.ResourcesStorage) },
                        )
                    }
                }
            }
        }

        // 3. Group 1: Ecosystem & Extensions
        item(key = "home_grp_eco") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ModelsSectionLabel(tr("扩展、MCP 与生态", "Ecosystem & Extensions"))
                ModelsCard {
                    Column {
                        SettingsEntryRow(
                            title = tr("MCP 服务器", "MCP Servers"),
                            supporting = if (eco.mcpServers.isNotEmpty()) {
                                tr("已接入 ${eco.mcpServers.size} 台服务器 · 工具与资源检视", "${eco.mcpServers.size} server(s) connected · inspect tools & resources")
                            } else {
                                tr("接入外部工具服务器：连接检测、工具调用与资源浏览", "Connect external tool servers, resources & tool calls")
                            },
                            icon = Lucide.Server,
                            iconTint = p.accent,
                            trailingBadge = if (eco.mcpServers.isNotEmpty()) "${eco.mcpServers.size}" else null,
                            onClick = { onNavigate(CodexSettingsPage.Ecosystem) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        val skillPluginCount = eco.skills.size + eco.plugins.size
                        SettingsEntryRow(
                            title = tr("技能、插件与连接器", "Skills, Plugins & Apps"),
                            supporting = tr(
                                "${eco.skills.size} 技能 · ${eco.plugins.size} 插件 · ${eco.apps.size} 连接器",
                                "${eco.skills.size} skills · ${eco.plugins.size} plugins · ${eco.apps.size} apps",
                            ),
                            icon = Lucide.Plug,
                            iconTint = p.success,
                            trailingBadge = if (skillPluginCount > 0) "$skillPluginCount" else null,
                            onClick = { onNavigate(CodexSettingsPage.Ecosystem) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        val enabledExp = eco.experimentalFeatures.count { it.enabled }
                        SettingsEntryRow(
                            title = tr("Hooks 与实验特性", "Hooks & Experimental Features"),
                            supporting = tr(
                                "${eco.hooks.size} 钩子 · $enabledExp/${eco.experimentalFeatures.size} 实验开关已启用",
                                "${eco.hooks.size} hooks · $enabledExp/${eco.experimentalFeatures.size} experimental flags active",
                            ),
                            icon = Lucide.Wrench,
                            iconTint = p.info,
                            onClick = { onNavigate(CodexSettingsPage.Ecosystem) },
                        )
                    }
                }
            }
        }

        // 4. Group 2: Appearance, Language & Voice
        item(key = "home_grp_look") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ModelsSectionLabel(tr("外观、语言与语音", "Appearance, Language & Voice"))
                ModelsCard {
                    Column {
                        val modeLabel = when (CodexThemeStore.currentColorModeState) {
                            CodexColorMode.System -> tr("跟随系统", "System")
                            CodexColorMode.Dark -> tr("深色", "Dark")
                            CodexColorMode.Light -> tr("浅色", "Light")
                        }
                        SettingsEntryRow(
                            title = tr("外观与官方主题", "Appearance & Official Themes"),
                            supporting = "${CodexThemeStore.currentPresetState.displayName} · $modeLabel" +
                                if (CodexThemeStore.amoledPureBlackState) " · AMOLED" else "",
                            icon = Lucide.Palette,
                            iconTint = p.accent,
                            onClick = { onNavigate(CodexSettingsPage.Appearance) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        val langLabel = when (CodexLocale.currentLanguageState) {
                            CodexLanguage.System -> tr("跟随系统", "System")
                            CodexLanguage.English -> "English"
                            CodexLanguage.SimplifiedChinese -> "简体中文" // i18n-ok
                        }
                        val voiceLabel = eco.voiceSettings?.selected?.takeIf { it.isNotBlank() }
                        SettingsEntryRow(
                            title = tr("语言与实时语音", "Language & Realtime Voice"),
                            supporting = if (voiceLabel != null) {
                                tr("$langLabel · 默认音色：$voiceLabel", "$langLabel · Voice: $voiceLabel")
                            } else {
                                tr("$langLabel · 零重启即时双语切换", "$langLabel · Instant zero-restart bilingual UI")
                            },
                            icon = Lucide.Globe,
                            iconTint = p.info,
                            onClick = { onNavigate(CodexSettingsPage.LanguageVoice) },
                        )
                    }
                }
            }
        }

        // 5. Group 3: System & Runtime
        item(key = "home_grp_sys") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ModelsSectionLabel(tr("引擎、远程与系统", "Engine, Remote & System"))
                ModelsCard {
                    Column {
                        val phaseText = when (rt.phase) {
                            CodexRuntimeController.BootPhase.Ready -> tr("就绪", "Ready")
                            CodexRuntimeController.BootPhase.Booting -> tr("启动中", "Booting")
                            CodexRuntimeController.BootPhase.Error -> tr("异常", "Error")
                            CodexRuntimeController.BootPhase.Idle -> tr("待命", "Idle")
                        }
                        SettingsEntryRow(
                            title = tr("引擎与双系统运行环境", "Engine & Dual-OS Runtime"),
                            supporting = "${rt.activeSystem.name} · ${rt.activeEngine.name} · $phaseText",
                            icon = Lucide.HardDrive,
                            iconTint = p.accent,
                            onClick = { onNavigate(CodexSettingsPage.System) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        val rcActive = eco.remoteControl?.enabled == true
                        SettingsEntryRow(
                            title = tr("远程控制与设备配对", "Remote Control & Pairing"),
                            supporting = if (rcActive) {
                                tr("远程控制已开启 · ${eco.remoteClients.size} 台已配对设备", "Remote active · ${eco.remoteClients.size} paired client(s)")
                            } else {
                                tr("连接远程 Codex Desktop 或管理配对设备", "Pair with remote Codex Desktop or manage clients")
                            },
                            icon = Lucide.Cpu,
                            iconTint = if (rcActive) p.success else p.inkSecondary,
                            trailingBadge = if (rcActive) tr("已开启", "ON") else null,
                            onClick = { onNavigate(CodexSettingsPage.System) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("config.toml、记忆与诊断", "config.toml, Memory & Diagnostics"),
                            supporting = tr("原子编辑 ~/.codex/config.toml、导入外部配置与运行诊断", "Edit ~/.codex/config.toml, import external configs & diagnostics"),
                            icon = Lucide.FileCode2,
                            iconTint = p.inkSecondary,
                            onClick = { onNavigate(CodexSettingsPage.System) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsModelsHeroCard(
    account: Account?,
    activeModelId: String,
    activeProviderId: String,
    currentEffort: ReasoningEffort,
    connectedPiCount: Int,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val isChannelB = activeProviderId.startsWith("cb_")
    val cardBg = lerp(p.surface, p.accent, if (p.isDark) 0.10f else 0.055f)
    val shape = codexSquircle(CodexRadii.Card)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ModelsPageHorizontal)
            .clip(shape)
            .background(cardBg)
            .border(1.dp, p.accent.copy(alpha = if (p.isDark) 0.38f else 0.30f), shape)
            .clickable(onClick = onClick)
            .padding(ModelsCardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(p.accentSoft)
                    .border(0.5.dp, p.accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.Sparkles, null, tint = p.accent, modifier = Modifier.size(19.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tr("模型与供应商", "Models & Providers"),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when (account) {
                        is Account.Chatgpt -> account.email.orEmpty().ifBlank { "ChatGPT ${account.planType.orEmpty()}" }
                        is Account.ApiKey -> tr("Codex 原生 API Key · 44 家 Pi-AI 供应商", "Codex API Key · 44 Pi-AI Providers")
                        else -> tr("Codex 官方直连、44 家 Pi-AI 订阅/API Key 与缓存", "Codex Direct, 44 Pi-AI OAuth/API Key providers & caching")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = p.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Lucide.ChevronRight, null, tint = p.accent, modifier = Modifier.size(18.dp))
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (activeModelId.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(p.accent.copy(alpha = if (p.isDark) 0.18f else 0.12f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(p.accent))
                    Text(
                        text = activeModelId,
                        style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TagPill(
                text = if (isChannelB) tr("Pi-AI 网关", "Pi-AI Gateway") else tr("Codex 直连", "Codex Direct"),
                tone = if (isChannelB) p.accent else p.success,
            )
            TagPill(
                text = when (currentEffort) {
                    ReasoningEffort.None -> tr("极速", "Off")
                    ReasoningEffort.Minimal -> tr("极简思考", "Minimal")
                    ReasoningEffort.Low -> tr("轻度思考", "Low")
                    ReasoningEffort.Medium -> tr("均衡思考", "Medium")
                    ReasoningEffort.High -> tr("深度思考", "High")
                    ReasoningEffort.XHigh -> tr("超深思考", "XHigh")
                    ReasoningEffort.Max -> tr("极限思考", "Max")
                    ReasoningEffort.Ultra -> tr("极致思考", "Ultra")
                    ReasoningEffort.Persistent -> tr("∞ 持久", "∞ Persistent")
                },
            )
            if (connectedPiCount > 0) {
                TagPill(tr("已连 $connectedPiCount 供应商", "$connectedPiCount connected"))
            }
        }
    }
}

@Composable
private fun SettingsEntryRow(
    title: String,
    supporting: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    iconTint: Color = LocalCodexPalette.current.ink,
    trailingBadge: String? = null,
) {
    val p = LocalCodexPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = ModelsCardPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.surfaceWell)
                    .border(0.5.dp, p.border, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = iconTint, modifier = Modifier.size(17.dp))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = p.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = p.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!trailingBadge.isNullOrBlank()) {
            TagPill(trailingBadge, tone = p.accent)
        }
        Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun AppearanceSettingsPage(
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current
    val ctx = LocalContext.current

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "app_mode_hdr") {
            ModelsSectionLabel(tr("主题预设与明暗模式", "Theme Presets & Color Mode"))
        }
        item(key = "app_mode_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CodexSegmentedTrack(
                        options = listOf(
                            tr("跟随系统", "System"),
                            tr("深色炭黑", "Dark"),
                            tr("浅色", "Light"),
                        ),
                        selectedIndex = when (CodexThemeStore.currentColorModeState) {
                            CodexColorMode.System -> 0
                            CodexColorMode.Dark -> 1
                            CodexColorMode.Light -> 2
                        },
                        onSelect = { idx ->
                            CodexThemeStore.setColorMode(
                                when (idx) {
                                    0 -> CodexColorMode.System
                                    1 -> CodexColorMode.Dark
                                    else -> CodexColorMode.Light
                                },
                            )
                        },
                    )

                    Text(
                        text = tr("官方主题预设（自动同步至 ~/.codex/config.toml [tui] theme）", "Official Presets (Auto-syncs [tui] theme)"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkMuted,
                    )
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
                                    .border(0.5.dp, if (selected) p.accent else p.border, codexSquircle(CodexRadii.Pill))
                                    .clickable {
                                        CodexThemeStore.setPreset(preset)
                                        ecoController.syncThemePresetToConfig(ctx, preset)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(if (p.isDark) preset.accentDark else preset.accentLight))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                                    color = if (selected) p.accent else p.ink,
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "app_optical_hdr") {
            ModelsSectionLabel(tr("液态玻璃与无障碍优化", "Optical Glass & Accessibility"))
        }
        item(key = "app_optical_card") {
            ModelsCard {
                Column {
                    ModelsToggleRow(
                        title = tr("AMOLED 纯黑底层 (#000000)", "AMOLED Pure Black (#000000)"),
                        supporting = tr("将深色模式画布压至纯黑以节省屏幕功耗", "Pitch-black L0/L1 canvas in dark mode"),
                        checked = CodexThemeStore.amoledPureBlackState,
                        onCheckedChange = { CodexThemeStore.setAmoledPureBlack(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("减少模糊效果（实色炭灰）", "Reduce Blur Effects (Opaque Charcoal)"),
                        supporting = tr("关闭实时液态玻璃采样，切换至零功耗实色表面", "Switch liquid glass surfaces to crisp opaque charcoal"),
                        checked = CodexThemeStore.reduceBlurState,
                        onCheckedChange = { CodexThemeStore.setReduceBlur(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("减弱动态效果", "Reduce Motion"),
                        supporting = tr("禁用空间弹跳动画，始终保留清晰任务进度标识", "Disable spatial springs while preserving progress cues"),
                        checked = CodexThemeStore.reduceMotionState,
                        onCheckedChange = { CodexThemeStore.setReduceMotion(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("思考状态 112° 扫光特效", "Thinking 112° Text Shimmer"),
                        supporting = tr("可在关闭装饰扫光的同时保留实时思考摘要", "Disable decorative shimmer without hiding live thinking"),
                        checked = CodexThemeStore.shimmerEnabledState,
                        onCheckedChange = { CodexThemeStore.setShimmerEnabled(it) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LanguageVoiceSettingsPage(
    eco: CodexEcosystemController.EcosystemUiState,
    ecoController: CodexEcosystemController,
    modifier: Modifier = Modifier,
) {
    val p = LocalCodexPalette.current

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "lv_lang_hdr") {
            ModelsSectionLabel(tr("界面语言", "Interface Language"))
        }
        item(key = "lv_lang_card") {
            ModelsCard {
                Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.Globe, null, tint = p.accent, modifier = Modifier.size(15.dp))
                        Text(
                            text = tr("零重启即时切换双语界面", "Instant zero-restart bilingual switch"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkSecondary,
                        )
                    }
                    val cur = CodexLocale.currentLanguageState
                    CodexSegmentedTrack(
                        options = listOf(
                            tr("跟随系统", "System"),
                            "English", // i18n-ok
                            "简体中文", // i18n-ok
                        ),
                        selectedIndex = when (cur) {
                            CodexLanguage.System -> 0
                            CodexLanguage.English -> 1
                            CodexLanguage.SimplifiedChinese -> 2
                        },
                        onSelect = { idx ->
                            val target = when (idx) {
                                0 -> CodexLanguage.System
                                1 -> CodexLanguage.English
                                else -> CodexLanguage.SimplifiedChinese
                            }
                            CodexLocale.setLanguage(target)
                        },
                    )
                }
            }
        }

        item(key = "lv_voice_hdr") {
            ModelsSectionLabel(tr("实时语音音色", "Realtime Voice"))
        }
        item(key = "lv_voice_card") {
            val vs = eco.voiceSettings
            ModelsCard {
                if (vs == null || (vs.voices.isEmpty() && vs.voice.isNullOrBlank())) {
                    Text(
                        text = tr("登录官方 Codex 账号并连接后，可在此选择实时语音默认音色。", "Sign in and connect to Codex to configure Realtime Voice."),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(ModelsCardPadding),
                    )
                } else {
                    Column(Modifier.padding(ModelsCardPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Volume2, null, tint = p.accent, modifier = Modifier.size(15.dp))
                            Text(
                                text = tr(
                                    "当前默认音色：${vs.selected.ifBlank { vs.voice ?: "—" }}",
                                    "Default voice: ${vs.selected.ifBlank { vs.voice ?: "—" }}",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = p.inkSecondary,
                            )
                        }
                        if (vs.voices.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                vs.voices.forEach { opt ->
                                    CodexChip(
                                        text = opt.displayName,
                                        selected = opt.voice == vs.selected,
                                        onClick = { ecoController.selectVoice(opt.voice) },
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
