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
import app.codex.ui.chat.formatShortModelName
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
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.HardDrive
import com.composables.icons.lucide.Layers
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
    AppearanceVoice,
    ToolsSecurity,
    ContextMemory,
    Ecosystem,
    McpServers,
    Skills,
    PluginsApps,
    HooksFeatures,
    RuntimeRemote,
    StorageConfig,
}

private data class SettingsSearchHit(
    val title: String,
    val subtitle: String,
    val keywords: String,
    val targetPage: CodexSettingsPage?, // null => open Models Hub
    val badge: String? = null,
)

/**
 * Codex Desktop-inspired Mobile Settings Hub:
 * - Zero duplicate destinations: every single row opens its own crisp, focused page.
 * - Live search across all settings categories plus active MCP servers, Skills & feature flags.
 * - 100% upstream Codex CLI/Desktop RPC wiring with thumb-friendly mobile interactions.
 */
@Composable
fun CodexSettingsScreen(
    capabilities: CodexVisualCapabilities,
    onOpenModels: () -> Unit,
    onBack: () -> Unit,
    initialPage: CodexSettingsPage = CodexSettingsPage.Home,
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

    BackHandler(enabled = currentPage != CodexSettingsPage.Home && initialPage == CodexSettingsPage.Home) {
        currentPage = CodexSettingsPage.Home
    }

    LaunchedEffect(session.ecosystemRefreshEpoch) {
        ecoController.refresh(ctx)
    }

    val pageTitle = when (currentPage) {
        CodexSettingsPage.Home -> tr("设置", "Settings")
        CodexSettingsPage.AppearanceVoice -> tr("外观、语言与语音", "Appearance, Language & Voice")
        CodexSettingsPage.ToolsSecurity -> tr("审批、沙箱与安全", "Approvals, Sandbox & Security")
        CodexSettingsPage.ContextMemory -> tr("推理、上下文与记忆", "Reasoning, Context & Memory")
        CodexSettingsPage.Ecosystem -> tr("扩展与生态中心", "Extensions Hub")
        CodexSettingsPage.McpServers -> tr("MCP 服务器", "MCP Servers")
        CodexSettingsPage.Skills -> tr("Skills 技能", "Skills")
        CodexSettingsPage.PluginsApps -> tr("插件、市场与连接器", "Plugins, Marketplaces & Apps")
        CodexSettingsPage.HooksFeatures -> tr("Hooks 与实验特性", "Hooks & Experimental Flags")
        CodexSettingsPage.RuntimeRemote -> tr("双系统引擎与远程控制", "Runtime & Remote Control")
        CodexSettingsPage.StorageConfig -> tr("存储、诊断与 config.toml", "Storage, Diagnostics & config.toml")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Crisp Desktop-style Header Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.bg)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    if (currentPage != CodexSettingsPage.Home && initialPage == CodexSettingsPage.Home) {
                        currentPage = CodexSettingsPage.Home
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
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (currentPage == CodexSettingsPage.Home) {
                    Text(
                        text = "Codex ${BuildConfig.VERSION_NAME} · ${BuildConfig.UPSTREAM_CODEX_TAG}",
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
            CodexSettingsPage.Home -> SettingsHomeView(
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

            CodexSettingsPage.AppearanceVoice -> AppearanceVoiceSettingsPage(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.ToolsSecurity -> ToolsSecuritySettingsPage(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.ContextMemory -> ContextMemorySettingsPage(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.Ecosystem -> CodexSettingsEcosystemHub(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.McpServers -> McpServersManagerView(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.Skills -> SkillsManagerView(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.PluginsApps -> PluginsAppsManagerView(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.HooksFeatures -> HooksFeaturesManagerView(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.RuntimeRemote -> RuntimeRemoteSettingsPage(
                eco = eco,
                ecoController = ecoController,
                rt = rt,
                rtController = rtController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )

            CodexSettingsPage.StorageConfig -> ResourcesStorageSettingsPage(
                eco = eco,
                ecoController = ecoController,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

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

    val mergedMcp = remember(eco.mcpServers, eco.config.configuredMcpServers) {
        mergeMcpServers(eco.mcpServers, eco.config.configuredMcpServers)
    }

    val searchCatalog = remember(CodexLocale.currentLanguageState, mergedMcp, eco.skills, eco.experimentalFeatures) {
        buildList {
            add(
                SettingsSearchHit(
                    title = tr("模型与供应商", "Models & Providers"),
                    subtitle = tr("Codex 官方账号、Pi-AI 供应商、OAuth 订阅、API Key 与思考强度", "Codex account, Pi-AI providers, OAuth, API keys & effort"),
                    keywords = "model provider oauth subscription api key openai anthropic gemini deepseek openrouter copilot thinking 模型 供应商 账号",
                    targetPage = null,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("外观、语言与语音", "Appearance, Language & Voice"),
                    subtitle = tr("15 套官方主题、深浅模式、AMOLED 纯黑、中英双语与实时语音", "15 themes, dark/light, AMOLED, EN/ZH language & Realtime Voice"),
                    keywords = "theme appearance color dark light amoled blur glass language chinese english voice 主题 外观 深色 浅色 语言 中文 英文 语音",
                    targetPage = CodexSettingsPage.AppearanceVoice,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("审批、沙箱与安全", "Approvals, Sandbox & Security"),
                    subtitle = tr("命令审批、AI 自动护航审查、沙箱隔离、联网权限、Web 搜索与 Code Mode", "Approval policy, auto-review, sandbox, network, web search & Code Mode"),
                    keywords = "approval sandbox network web search shell timeout security guardian code_mode 审批 沙箱 网络 安全 搜索 终端",
                    targetPage = CodexSettingsPage.ToolsSecurity,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("推理、上下文与记忆", "Reasoning, Context & Memory"),
                    subtitle = tr("思考强度、输出详略、服务档位、自动压缩阈值、上下文注入与跨会话记忆", "Reasoning effort, verbosity, service tier, auto-compact & memory"),
                    keywords = "context compact token reasoning effort plan summary verbosity tier priority flex memory history 上下文 压缩 推理 思考 记忆",
                    targetPage = CodexSettingsPage.ContextMemory,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("MCP 服务器", "MCP Servers"),
                    subtitle = tr("添加/编辑/启停 Stdio 与 HTTP MCP 服务器、OAuth、工具调用与资源读取", "Add/edit/toggle Stdio & HTTP MCP servers, OAuth, tools & resources"),
                    keywords = "mcp server tool stdio http sse resource oauth env headers 服务器 工具",
                    targetPage = CodexSettingsPage.McpServers,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("Skills 技能", "Skills"),
                    subtitle = tr("启停技能、配置额外扫描目录与强制重扫", "Toggle skills, configure extra roots & force reload"),
                    keywords = "skill root md scan 技能 目录",
                    targetPage = CodexSettingsPage.Skills,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("插件、市场与连接器", "Plugins, Marketplaces & Apps"),
                    subtitle = tr("管理插件市场、搜索安装插件、检视连接器 Apps 工具与授权", "Marketplaces, plugin search/install, Apps & connector tools"),
                    keywords = "plugin marketplace app connector extension 插件 市场 连接器 扩展",
                    targetPage = CodexSettingsPage.PluginsApps,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("Hooks 与实验特性", "Hooks & Experimental Flags"),
                    subtitle = tr("查看会话生命周期钩子并启停 Codex 实验开关", "Inspect session hooks and toggle experimental feature flags"),
                    keywords = "hook experimental feature flag labs 钩子 实验 开关",
                    targetPage = CodexSettingsPage.HooksFeatures,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("双系统引擎与远程控制", "Runtime & Remote Control"),
                    subtitle = tr("Ubuntu 24.04 四引擎 / Native Termux 切换、修复、电池保活与远程配对", "Ubuntu 24.04 / Termux runtime, repair, keep-alive & remote pairing"),
                    keywords = "runtime engine ubuntu termux proot proroot tawcroot repair battery remote pair 运行时 引擎 容器 修复 远程 配对",
                    targetPage = CodexSettingsPage.RuntimeRemote,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("存储、诊断与 config.toml", "Storage, Diagnostics & config.toml"),
                    subtitle = tr("磁盘清理、日志压缩、线程卸载延迟、隐私遥测、反馈报告与原子编辑 config.toml", "Disk cleaner, rollout compress, privacy, feedback & config.toml editor"),
                    keywords = "storage disk cache clean diagnostics feedback privacy analytics config toml 存储 磁盘 缓存 诊断 反馈 隐私 配置",
                    targetPage = CodexSettingsPage.StorageConfig,
                ),
            )
            // Live items indexed for instant jump
            mergedMcp.forEach { srv ->
                add(
                    SettingsSearchHit(
                        title = srv.name,
                        subtitle = srv.endpoint.ifBlank { tr("MCP 服务器", "MCP Server") },
                        keywords = "mcp ${srv.name} ${srv.endpoint}",
                        targetPage = CodexSettingsPage.McpServers,
                        badge = "MCP",
                    ),
                )
            }
            eco.skills.forEach { sk ->
                add(
                    SettingsSearchHit(
                        title = sk.displayName,
                        subtitle = sk.displayDescription.ifBlank { sk.path },
                        keywords = "skill ${sk.name} ${sk.displayName} ${sk.scope}",
                        targetPage = CodexSettingsPage.Skills,
                        badge = "Skill",
                    ),
                )
            }
            eco.experimentalFeatures.forEach { flag ->
                add(
                    SettingsSearchHit(
                        title = flag.displayName?.takeIf { it.isNotBlank() } ?: flag.name,
                        subtitle = flag.description.orEmpty().ifBlank { flag.name },
                        keywords = "flag experimental ${flag.name} ${flag.stage}",
                        targetPage = CodexSettingsPage.HooksFeatures,
                        badge = flag.stage.ifBlank { "Lab" },
                    ),
                )
            }
        }
    }

    val searchHits = remember(q, searchCatalog) {
        if (q.isEmpty()) emptyList()
        else searchCatalog.filter { hit ->
            hit.title.contains(q, ignoreCase = true) ||
                hit.subtitle.contains(q, ignoreCase = true) ||
                hit.keywords.contains(q, ignoreCase = true)
        }.take(20)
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
                placeholder = tr("搜索设置、MCP、Skills、实验开关或 config.toml", "Search settings, MCP, skills, flags, or config.toml"),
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
                                    trailingBadge = hit.badge,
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

        // 2. Account & Active Model Focus Hero Card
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

        // 3. Group 1: General & Agent (3 distinct dedicated pages)
        item(key = "home_grp_general") {
            val cfg = eco.config
            val modeLabel = when (CodexThemeStore.currentColorModeState) {
                CodexColorMode.System -> tr("跟随系统", "System")
                CodexColorMode.Dark -> tr("深色", "Dark")
                CodexColorMode.Light -> tr("浅色", "Light")
            }
            val langLabel = when (CodexLocale.currentLanguageState) {
                CodexLanguage.System -> tr("系统语言", "System")
                CodexLanguage.English -> "English"
                CodexLanguage.SimplifiedChinese -> "简体中文" // i18n-ok
            }
            val approvalText = if (cfg.approvalPolicy == "never") tr("自动放行", "Never Ask") else tr("按需审批", "On Request")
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
                ModelsSectionLabel(tr("通用与代理", "General & Agent"))
                ModelsCard {
                    Column {
                        SettingsEntryRow(
                            title = tr("外观、语言与语音", "Appearance, Language & Voice"),
                            supporting = "${CodexThemeStore.currentPresetState.displayName} · $modeLabel · $langLabel",
                            icon = Lucide.Palette,
                            iconTint = p.accent,
                            onClick = { onNavigate(CodexSettingsPage.AppearanceVoice) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("审批、沙箱与安全", "Approvals, Sandbox & Security"),
                            supporting = "$approvalText · $sandboxText · $wsText",
                            icon = Lucide.ShieldCheck,
                            iconTint = p.success,
                            onClick = { onNavigate(CodexSettingsPage.ToolsSecurity) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("推理、上下文与记忆", "Reasoning, Context & Memory"),
                            supporting = "${cfg.reasoningEffort} · $compactText · $memText",
                            icon = Lucide.SlidersHorizontal,
                            iconTint = p.info,
                            onClick = { onNavigate(CodexSettingsPage.ContextMemory) },
                        )
                    }
                }
            }
        }

        // 4. Group 2: Extensions & Ecosystem (4 distinct dedicated pages — ZERO overlap!)
        item(key = "home_grp_extensions") {
            val mcpConnected = mergedMcp.count { it.isConnected }
            val mcpTotal = mergedMcp.size
            val skillsEnabled = eco.skills.count { it.enabled }
            val enabledFlags = eco.experimentalFeatures.count { it.enabled }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ModelsSectionLabel(tr("扩展与生态", "Extensions"))
                ModelsCard {
                    Column {
                        SettingsEntryRow(
                            title = tr("MCP 服务器", "MCP Servers"),
                            supporting = if (mcpTotal > 0) {
                                tr("$mcpConnected/$mcpTotal 已连接 · 添加、编辑、启停与工具调试", "$mcpConnected/$mcpTotal connected · add, edit, toggle & invoke tools")
                            } else {
                                tr("接入 Stdio 或远程 HTTP/SSE 工具服务器与一键预设", "Add Stdio or HTTP/SSE tool servers & one-tap presets")
                            },
                            icon = Lucide.Server,
                            iconTint = p.accent,
                            trailingBadge = if (mcpTotal > 0) "$mcpConnected/$mcpTotal" else null,
                            onClick = { onNavigate(CodexSettingsPage.McpServers) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("Skills 技能", "Skills"),
                            supporting = tr(
                                "已启用 $skillsEnabled/${eco.skills.size} 项 · 扫描目录与强制重扫",
                                "$skillsEnabled/${eco.skills.size} active · extra roots & reload",
                            ),
                            icon = Lucide.Layers,
                            iconTint = p.info,
                            trailingBadge = if (eco.skills.isNotEmpty()) "$skillsEnabled/${eco.skills.size}" else null,
                            onClick = { onNavigate(CodexSettingsPage.Skills) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("插件、市场与连接器", "Plugins, Marketplaces & Apps"),
                            supporting = tr(
                                "${eco.marketplaces.size} 市场 · ${eco.plugins.size} 插件 · ${eco.apps.size} 连接器",
                                "${eco.marketplaces.size} markets · ${eco.plugins.size} plugins · ${eco.apps.size} apps",
                            ),
                            icon = Lucide.Plug,
                            iconTint = p.success,
                            trailingBadge = (eco.plugins.size + eco.apps.size).takeIf { it > 0 }?.toString(),
                            onClick = { onNavigate(CodexSettingsPage.PluginsApps) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("Hooks 与实验特性", "Hooks & Experimental Flags"),
                            supporting = tr(
                                "${eco.hooks.size} 钩子 · $enabledFlags/${eco.experimentalFeatures.size} 实验开关已启用",
                                "${eco.hooks.size} hooks · $enabledFlags/${eco.experimentalFeatures.size} flags active",
                            ),
                            icon = Lucide.Wrench,
                            iconTint = p.warning,
                            trailingBadge = if (enabledFlags > 0) "$enabledFlags" else null,
                            onClick = { onNavigate(CodexSettingsPage.HooksFeatures) },
                        )
                    }
                }
            }
        }

        // 5. Group 3: Runtime & System (2 distinct dedicated pages)
        item(key = "home_grp_system") {
            val phaseText = when (rt.phase) {
                CodexRuntimeController.BootPhase.Ready -> tr("就绪", "Ready")
                CodexRuntimeController.BootPhase.Booting -> tr("部署中", "Booting")
                CodexRuntimeController.BootPhase.AwaitingSystemChoice -> tr("待选择", "Setup")
                CodexRuntimeController.BootPhase.Error -> tr("异常", "Error")
                CodexRuntimeController.BootPhase.Idle -> tr("待命", "Idle")
            }
            val rcActive = eco.remoteControl?.enabled == true

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ModelsSectionLabel(tr("环境与系统", "Runtime & System"))
                ModelsCard {
                    Column {
                        SettingsEntryRow(
                            title = tr("双系统引擎与远程控制", "Runtime & Remote Control"),
                            supporting = buildString {
                                append("${rt.activeSystem.name} · ${rt.activeEngine.name} · $phaseText")
                                if (rcActive) append(" · " + tr("远程已开", "Remote ON"))
                            },
                            icon = Lucide.Cpu,
                            iconTint = if (rcActive) p.success else p.accent,
                            trailingBadge = if (rcActive) tr("远程", "RC") else null,
                            onClick = { onNavigate(CodexSettingsPage.RuntimeRemote) },
                        )
                        ModelsDivider(startIndent = 64.dp)
                        SettingsEntryRow(
                            title = tr("存储、诊断与 config.toml", "Storage, Diagnostics & config.toml"),
                            supporting = tr(
                                "总占用 ${formatByteSize(eco.storage.totalBytes)} · 可清理 ${formatByteSize(eco.storage.cacheBytes)} · 原始配置",
                                "Total ${formatByteSize(eco.storage.totalBytes)} · Cache ${formatByteSize(eco.storage.cacheBytes)} · Raw config",
                            ),
                            icon = Lucide.HardDrive,
                            iconTint = p.inkSecondary,
                            onClick = { onNavigate(CodexSettingsPage.StorageConfig) },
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
                    text = tr("账号、模型与供应商", "Account, Models & Providers"),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold),
                    color = p.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when (account) {
                        is Account.Chatgpt -> account.email.orEmpty().ifBlank { "ChatGPT ${account.planType.orEmpty()}" }
                        is Account.ApiKey -> tr("Codex 官方 API Key · 扩展供应商网关", "Codex API Key · Extended Providers")
                        else -> tr("登录官方账号或配置第三方供应商与模型", "Sign in to Codex or configure external providers")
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
                        text = formatShortModelName(activeModelId),
                        style = CodexTabularMonoStyle.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = p.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TagPill(
                text = if (isChannelB) tr("扩展网关", "Gateway") else tr("Codex 直连", "Codex Direct"),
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

/**
 * Unified General Page: Color Mode, 15 Official Themes (synced to `[tui] theme`),
 * Optical Glass & Accessibility, Zero-Restart Language Switch, and Realtime Voice.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceVoiceSettingsPage(
    eco: CodexEcosystemController.EcosystemUiState,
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
        // 1. Color Mode & Official Themes
        item(key = "av_theme_hdr") {
            ModelsSectionLabel(tr("主题预设与明暗模式", "Theme Presets & Color Mode"))
        }
        item(key = "av_theme_card") {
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
                        text = tr("官方主题预设（自动同步至 [tui] theme）", "Official Presets (Auto-syncs [tui] theme)"),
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

        // 2. Optical Glass & Accessibility
        item(key = "av_optical_hdr") {
            ModelsSectionLabel(tr("显示与动态优化", "Display & Motion"))
        }
        item(key = "av_optical_card") {
            ModelsCard {
                Column {
                    ModelsToggleRow(
                        title = tr("AMOLED 纯黑底层 (#000000)", "AMOLED Pure Black (#000000)"),
                        supporting = tr("深色模式下将背景压至纯黑以节省屏幕功耗", "Pitch-black canvas in dark mode"),
                        checked = CodexThemeStore.amoledPureBlackState,
                        onCheckedChange = { CodexThemeStore.setAmoledPureBlack(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("减少模糊效果（实色炭灰）", "Reduce Blur Effects"),
                        supporting = tr("关闭实时液态玻璃采样，切换至零功耗实色表面", "Switch translucent glass surfaces to opaque charcoal"),
                        checked = CodexThemeStore.reduceBlurState,
                        onCheckedChange = { CodexThemeStore.setReduceBlur(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("减弱动态效果", "Reduce Motion"),
                        supporting = tr("禁用空间弹跳动画，保留清晰进度提示", "Disable spring animations while keeping progress cues"),
                        checked = CodexThemeStore.reduceMotionState,
                        onCheckedChange = { CodexThemeStore.setReduceMotion(it) },
                    )
                    ModelsDivider(startIndent = ModelsCardPadding)
                    ModelsToggleRow(
                        title = tr("思考状态扫光特效", "Thinking Text Shimmer"),
                        supporting = tr("关闭装饰扫光的同时保留实时思考摘要", "Disable decorative shimmer while keeping live thinking"),
                        checked = CodexThemeStore.shimmerEnabledState,
                        onCheckedChange = { CodexThemeStore.setShimmerEnabled(it) },
                    )
                }
            }
        }

        // 3. Interface Language
        item(key = "av_lang_hdr") {
            ModelsSectionLabel(tr("界面语言", "Interface Language"))
        }
        item(key = "av_lang_card") {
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

        // 4. Realtime Voice
        item(key = "av_voice_hdr") {
            ModelsSectionLabel(tr("实时语音音色", "Realtime Voice"))
        }
        item(key = "av_voice_card") {
            val vs = eco.voiceSettings
            ModelsCard {
                if (vs == null || (vs.voices.isEmpty() && vs.voice.isNullOrBlank())) {
                    Text(
                        text = tr(
                            "登录官方 Codex 账号并连接后，可在此选择实时语音默认音色。",
                            "Sign in and connect to Codex to configure Realtime Voice.",
                        ),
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
