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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import app.codex.core.render.CodexMarkdownText
import app.codex.core.render.RenderConfig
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
import app.codex.ui.models.FormBanner
import app.codex.ui.models.ModelsToggleRow
import app.codex.ui.models.TagPill
import app.codex.ui.runtime.CodexRuntimeController
import app.codex.ui.theme.CodexColorMode
import app.codex.ui.theme.CodexExpressiveCard
import app.codex.ui.theme.CodexExpressiveRow
import app.codex.ui.theme.CodexExpressiveSegmentBar
import app.codex.ui.theme.CodexExpressiveTokens
import app.codex.ui.theme.CodexRadii
import app.codex.ui.theme.CodexSectionTitle
import app.codex.ui.theme.CodexTabularMonoStyle
import app.codex.ui.theme.CodexThemePreset
import app.codex.ui.theme.CodexThemeStore
import app.codex.ui.theme.CodexTouchIconButton
import app.codex.ui.theme.LocalCodexPalette
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Cpu
import com.composables.icons.lucide.FileText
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
import com.composables.icons.lucide.Webhook
import com.composables.icons.lucide.Wrench
import com.composables.icons.lucide.X

enum class CodexSettingsPage {
    Home,
    AppearanceVoice,
    ProfilesInstructions,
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
 * Ground-Up Late-2026 Material 3 Expressive × Codex Desktop Mobile Settings Hub:
 * - 100% aligned with upstream `openai/codex` `rust-v0.177.4` config schema and RPCs.
 * - Zero dead controls, zero deprecated keys, unified live search across settings,
 *   MCP servers, Skills, Hooks, Plugins, Apps, Profiles & Feature Flags.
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
        CodexSettingsPage.ProfilesInstructions -> tr("配置方案与全局指令", "Profiles & Instructions")
        CodexSettingsPage.ToolsSecurity -> tr("审批、沙箱与多智能体", "Approvals, Sandbox & Agents")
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
        // Late-2026 Expressive Top App Bar (>=44dp touch targets)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(p.bg)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CodexTouchIconButton(
                icon = Lucide.ArrowLeft,
                contentDescription = tr("返回", "Back"),
                tint = p.ink,
                onClick = {
                    if (currentPage != CodexSettingsPage.Home && initialPage == CodexSettingsPage.Home) {
                        currentPage = CodexSettingsPage.Home
                    } else {
                        onBack()
                    }
                },
            )
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pageTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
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
            CodexTouchIconButton(
                icon = Lucide.RefreshCw,
                contentDescription = tr("刷新", "Refresh"),
                tint = p.inkSecondary,
                iconSize = 17.dp,
                onClick = { ecoController.refresh(ctx) },
            )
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
                modifier = Modifier.padding(horizontal = CodexExpressiveTokens.PageHorizontal, vertical = 6.dp),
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

            CodexSettingsPage.ProfilesInstructions -> ProfilesInstructionsSettingsPage(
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
    val cfg = eco.config
    val mergedMcpCount = remember(eco.mcpServers, cfg.configuredMcpServers) {
        (eco.mcpServers.map { it.name } + cfg.configuredMcpServers.keys).distinct().size
    }
    val enabledSkills = remember(eco.skills) { eco.skills.count { it.enabled } }
    val enabledFlags = remember(eco.experimentalFeatures) { eco.experimentalFeatures.count { it.enabled } }
    val installedPlugins = remember(eco.plugins) { eco.plugins.count { it.installed } }

    val searchIndex = remember(eco, cfg, activeModelId, mergedMcpCount, enabledSkills, enabledFlags) {
        buildList {
            add(
                SettingsSearchHit(
                    title = tr("账号、模型与供应商", "Account, Models & Providers"),
                    subtitle = tr("ChatGPT OAuth、API Key、第三方供应商、模型与限额", "ChatGPT OAuth, API Key, providers, models & quotas"),
                    keywords = "account login oauth model provider quota api key $activeModelId",
                    targetPage = null,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("外观、语言与语音", "Appearance, Language & Voice"),
                    subtitle = tr("主题预设、深浅模式、AMOLED 纯黑、中英文切换、实时语音", "Themes, dark mode, AMOLED, bilingual language, realtime voice"),
                    keywords = "theme dark light amoled blur motion shimmer language chinese english voice",
                    targetPage = CodexSettingsPage.AppearanceVoice,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("配置方案与全局指令", "Profiles & Instructions"),
                    subtitle = tr("Profile 切换、developer_instructions、审查模型、项目标识、通知命令", "Config profiles, developer instructions, review model, project markers, notify"),
                    keywords = "profile profiles developer_instructions review_model project_root_markers notify file_opener agents.md",
                    targetPage = CodexSettingsPage.ProfilesInstructions,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("审批、沙箱与多智能体", "Approvals, Sandbox & Agents"),
                    subtitle = tr("审批策略/细粒度审批、Guardian 审核、沙箱网络/可写目录、Shell 环境变量、Code Mode、子代理", "Approval policy, granular, guardian, sandbox, shell env, web search, code mode, subagents"),
                    keywords = "approval granular guardian auto_review sandbox workspace network writable_roots shell_environment_policy web_search code_mode agents subagent max_concurrent_threads_per_session",
                    targetPage = CodexSettingsPage.ToolsSecurity,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("推理、上下文与记忆", "Reasoning, Context & Memory"),
                    subtitle = tr("思考强度、服务等级、上下文压缩、响应处理、目标预算、跨会话记忆", "Reasoning effort, service tier, context window, auto compact, responses, goals, history, memories"),
                    keywords = "reasoning effort plan verbosity service_tier fast flex compact context window responses goals history memory",
                    targetPage = CodexSettingsPage.ContextMemory,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("MCP 工具服务器", "MCP Tool Servers"),
                    subtitle = tr("Stdio / HTTP 增删改查、OAuth 凭据策略、预设、工具调用与资源预览", "Add, edit, toggle, delete, OAuth store, startup grace, presets & tools"),
                    keywords = "mcp server stdio http sse oauth preset tool resource mcp_oauth_credentials_store",
                    targetPage = CodexSettingsPage.McpServers,
                    badge = if (mergedMcpCount > 0) "$mergedMcpCount" else null,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("Skills 技能库", "Skills Library"),
                    subtitle = tr("全局注入策略、内置技能、Token 预算、扫描目录与启停开关", "Global policy, bundled skills, token budget, extra roots & toggles"),
                    keywords = "skill skills root scan instructions bundled max_context_tokens",
                    targetPage = CodexSettingsPage.Skills,
                    badge = if (eco.skills.isNotEmpty()) "$enabledSkills/${eco.skills.size}" else null,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("插件、市场与连接器", "Plugins, Marketplaces & Apps"),
                    subtitle = tr("插件启停/安装/卸载、市场自动更新、连接器全局/应用级策略与分享", "Plugin toggles, install/uninstall, marketplace auto_update, apps policy & shares"),
                    keywords = "plugin marketplace connector app apps auto_update destructive open_world share",
                    targetPage = CodexSettingsPage.PluginsApps,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("Hooks 与实验特性", "Hooks & Experimental Flags"),
                    subtitle = tr("14 种生命周期 Hook 创建/启停/删除、实验开关筛选与热重载", "14 lifecycle hooks CRUD & toggles, experimental feature flags"),
                    keywords = "hook hooks PreToolUse PostToolUse SessionStart Stop matcher experimental feature flag labs",
                    targetPage = CodexSettingsPage.HooksFeatures,
                    badge = if (eco.hooks.isNotEmpty() || enabledFlags > 0) "${eco.hooks.size}+$enabledFlags" else null,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("双系统引擎与远程控制", "Runtime & Remote Control"),
                    subtitle = tr("Ubuntu 24.04 / Native Termux、容器引擎、远程配对、外部配置导入", "Ubuntu, Termux, PRoot, TAWCROOT, remote control pairing, external import"),
                    keywords = "ubuntu termux proot tawcroot chroot runtime repair battery remote control pairing import",
                    targetPage = CodexSettingsPage.RuntimeRemote,
                ),
            )
            add(
                SettingsSearchHit(
                    title = tr("存储、诊断与 config.toml", "Storage, Diagnostics & config.toml"),
                    subtitle = tr("磁盘分布、安全缓存清理、日志压缩、隐私遥测、诊断反馈、原始配置编辑", "Storage, cache, rollout compress, diagnostics, privacy, telemetry, feedback, config.toml"),
                    keywords = "storage cache rollout diagnostics pid rss memory privacy analytics telemetry feedback config.toml",
                    targetPage = CodexSettingsPage.StorageConfig,
                ),
            )
            // Dynamic live items in search index
            cfg.configuredMcpServers.values.forEach { srv ->
                add(
                    SettingsSearchHit(
                        title = "MCP · ${srv.name}",
                        subtitle = srv.endpointSummary.ifBlank { tr("已配置 MCP 服务器", "Configured MCP Server") },
                        keywords = "mcp ${srv.name} ${srv.endpointSummary}",
                        targetPage = CodexSettingsPage.McpServers,
                        badge = if (srv.enabled) tr("已启用", "On") else tr("已停用", "Off"),
                    ),
                )
            }
            eco.hooks.forEach { hook ->
                add(
                    SettingsSearchHit(
                        title = "Hook · ${hook.event.ifBlank { hook.displayTitle }}",
                        subtitle = hook.command.ifBlank { hook.key },
                        keywords = "hook ${hook.event} ${hook.key} ${hook.command} ${hook.matcher.orEmpty()}",
                        targetPage = CodexSettingsPage.HooksFeatures,
                        badge = hook.handlerType,
                    ),
                )
            }
            eco.plugins.forEach { plugin ->
                add(
                    SettingsSearchHit(
                        title = "Plugin · ${plugin.displayTitle}",
                        subtitle = plugin.displayDescription.ifBlank { plugin.marketplaceName },
                        keywords = "plugin ${plugin.id} ${plugin.name} ${plugin.displayTitle} ${plugin.marketplaceName}",
                        targetPage = CodexSettingsPage.PluginsApps,
                        badge = if (plugin.installed) tr("已装", "Installed") else null,
                    ),
                )
            }
            eco.skills.forEach { sk ->
                add(
                    SettingsSearchHit(
                        title = "Skill · ${sk.displayName}",
                        subtitle = sk.displayDescription.ifBlank { sk.path },
                        keywords = "skill ${sk.name} ${sk.displayName} ${sk.scope}",
                        targetPage = CodexSettingsPage.Skills,
                        badge = if (sk.enabled) tr("启用", "On") else null,
                    ),
                )
            }
            eco.experimentalFeatures.forEach { f ->
                val fTitle = f.displayName?.takeIf { it.isNotBlank() } ?: f.name
                add(
                    SettingsSearchHit(
                        title = fTitle,
                        subtitle = f.description?.takeIf { it.isNotBlank() } ?: "features.${f.name}",
                        keywords = "feature flag ${f.name} $fTitle ${f.stage}",
                        targetPage = CodexSettingsPage.HooksFeatures,
                        badge = if (f.enabled) tr("已开", "On") else f.stage.ifBlank { null },
                    ),
                )
            }
        }
    }

    val trimmedQuery = query.trim()
    val hits = remember(trimmedQuery, searchIndex) {
        if (trimmedQuery.isEmpty()) emptyList()
        else searchIndex.filter { h ->
            h.title.contains(trimmedQuery, ignoreCase = true) ||
                h.subtitle.contains(trimmedQuery, ignoreCase = true) ||
                h.keywords.contains(trimmedQuery, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = CodexExpressiveTokens.PageHorizontal,
            end = CodexExpressiveTokens.PageHorizontal,
            top = 6.dp,
            bottom = 36.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Unified Live Search Bar
        item(key = "home_search") {
            CodexSearchField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = tr("搜索设置、Hooks、插件、MCP、Skills 或开关…", "Search settings, hooks, plugins, MCP, skills…"),
            )
        }

        if (trimmedQuery.isNotEmpty()) {
            item(key = "search_hdr") {
                CodexSectionTitle(tr("搜索结果（${hits.size}）", "Search Results (${hits.size})"))
            }
            if (hits.isEmpty()) {
                item(key = "search_empty") {
                    CodexExpressiveCard {
                        Text(
                            text = tr("未找到与「$trimmedQuery」匹配的设置项。", "No settings match \"$trimmedQuery\"."),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkMuted,
                            modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        )
                    }
                }
            } else {
                item(key = "search_results") {
                    CodexExpressiveCard {
                        Column {
                            hits.forEachIndexed { idx, hit ->
                                if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                                CodexExpressiveRow(
                                    title = hit.title,
                                    subtitle = hit.subtitle,
                                    trailing = {
                                        if (!hit.badge.isNullOrBlank()) TagPill(hit.badge, tone = p.accent)
                                        Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        onQueryChange("")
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

        // 0. Hero Account & Model Summary Card
        item(key = "home_account_hero") {
            AccountAndModelHeroCard(
                account = account,
                activeModelId = activeModelId,
                activeProviderId = activeProviderId,
                currentEffort = currentEffort,
                connectedPiCount = connectedPiCount,
                onClick = onOpenModels,
            )
        }

        // 1. General
        item(key = "sec_general_hdr") {
            CodexSectionTitle(tr("常规", "General"))
        }
        item(key = "sec_general_card") {
            val activeLangLabel = when (CodexLocale.currentLanguageState) {
                CodexLanguage.System -> tr("系统语言", "System")
                CodexLanguage.English -> "English"
                CodexLanguage.SimplifiedChinese -> "简体中文"
            }
            val profileSummary = buildString {
                if (cfg.activeProfile.isNotBlank()) append("Profile: ${cfg.activeProfile}")
                else append(tr("默认方案", "Default profile"))
                if (cfg.profiles.isNotEmpty()) append(" · ${cfg.profiles.size} " + tr("个预设", "saved"))
                if (cfg.developerInstructions.isNotBlank()) append(" · " + tr("自定义指令", "Custom instructions"))
            }
            CodexExpressiveCard {
                Column {
                    CodexExpressiveRow(
                        icon = Lucide.Palette,
                        iconTint = p.accent,
                        title = tr("外观、语言与语音", "Appearance, Language & Voice"),
                        subtitle = "${CodexThemeStore.currentPresetState.displayName} · $activeLangLabel",
                        trailing = { Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp)) },
                        onClick = { onNavigate(CodexSettingsPage.AppearanceVoice) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    CodexExpressiveRow(
                        icon = Lucide.FileText,
                        iconTint = p.info,
                        title = tr("配置方案与全局指令", "Profiles & Instructions"),
                        subtitle = profileSummary,
                        trailing = {
                            if (cfg.activeProfile.isNotBlank()) TagPill(cfg.activeProfile, tone = p.accent)
                            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                        },
                        onClick = { onNavigate(CodexSettingsPage.ProfilesInstructions) },
                    )
                }
            }
        }

        // 2. Agent & Safety
        item(key = "sec_agent_hdr") {
            CodexSectionTitle(tr("智能体与安全", "Agent & Safety"))
        }
        item(key = "sec_agent_card") {
            val safetySummary = listOf(
                when (cfg.approvalPolicy) {
                    "never" -> tr("免确认", "Auto")
                    "granular" -> tr("细粒度审批", "Granular")
                    else -> tr("按需审批", "On-Request")
                },
                if (cfg.approvalsReviewer == "auto_review") "Guardian" else tr("手动审核", "Manual"),
                cfg.sandboxMode,
                if (cfg.codeModeEnabled) "Code Mode" else null,
            ).filterNotNull().joinToString(" · ")

            val contextSummary = listOf(
                cfg.reasoningEffort,
                if (cfg.serviceTier == "priority") "Fast" else if (cfg.serviceTier == "flex") "Flex" else null,
                if (cfg.memoriesUseMemories) tr("记忆已开", "Memory On") else tr("记忆已关", "Memory Off"),
            ).filterNotNull().joinToString(" · ")

            CodexExpressiveCard {
                Column {
                    CodexExpressiveRow(
                        icon = Lucide.ShieldCheck,
                        iconTint = p.success,
                        title = tr("审批、沙箱与多智能体", "Approvals, Sandbox & Agents"),
                        subtitle = safetySummary,
                        trailing = { Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp)) },
                        onClick = { onNavigate(CodexSettingsPage.ToolsSecurity) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    CodexExpressiveRow(
                        icon = Lucide.SlidersHorizontal,
                        iconTint = p.accent,
                        title = tr("推理、上下文与记忆", "Reasoning, Context & Memory"),
                        subtitle = contextSummary,
                        trailing = { Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp)) },
                        onClick = { onNavigate(CodexSettingsPage.ContextMemory) },
                    )
                }
            }
        }

        // 3. Extensions (MCP, Skills, Plugins/Apps, Hooks/Flags)
        item(key = "sec_ext_hdr") {
            CodexSectionTitle(tr("扩展与自动化", "Extensions & Automation"))
        }
        item(key = "sec_ext_card") {
            val inlineHookCount = cfg.inlineHooks.values.sumOf { g -> g.sumOf { it.hooks.size } }
            CodexExpressiveCard {
                Column {
                    CodexExpressiveRow(
                        icon = Lucide.Server,
                        iconTint = p.accent,
                        title = tr("MCP 工具服务器", "MCP Tool Servers"),
                        subtitle = if (mergedMcpCount > 0) {
                            tr("共配置 $mergedMcpCount 项 · OAuth 存储 ${cfg.mcpOAuthCredentialsStore}", "$mergedMcpCount configured · OAuth ${cfg.mcpOAuthCredentialsStore}")
                        } else {
                            tr("添加 Stdio / HTTP 服务器、OAuth 策略与常用预设", "Add Stdio / HTTP servers, OAuth store & presets")
                        },
                        trailing = {
                            if (mergedMcpCount > 0) TagPill("$mergedMcpCount", tone = p.accent)
                            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                        },
                        onClick = { onNavigate(CodexSettingsPage.McpServers) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    CodexExpressiveRow(
                        icon = Lucide.Sparkles,
                        iconTint = p.warning,
                        title = tr("Skills 技能库", "Skills Library"),
                        subtitle = if (eco.skills.isNotEmpty()) {
                            tr("已启用 $enabledSkills / ${eco.skills.size} 项技能 · 含全局策略", "$enabledSkills / ${eco.skills.size} active · global policy")
                        } else {
                            tr("配置全局注入策略、扫描目录与内置技能", "Configure global skills policy, roots & toggles")
                        },
                        trailing = {
                            if (eco.skills.isNotEmpty()) TagPill("$enabledSkills/${eco.skills.size}", tone = p.accent)
                            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                        },
                        onClick = { onNavigate(CodexSettingsPage.Skills) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    CodexExpressiveRow(
                        icon = Lucide.Plug,
                        iconTint = p.info,
                        title = tr("插件、市场与连接器", "Plugins, Marketplaces & Apps"),
                        subtitle = tr(
                            "已装 $installedPlugins 插件 · ${eco.marketplaces.size} 市场 · ${eco.apps.size} 连接器",
                            "$installedPlugins installed · ${eco.marketplaces.size} markets · ${eco.apps.size} apps",
                        ),
                        trailing = {
                            if (installedPlugins > 0) TagPill("$installedPlugins", tone = p.accent)
                            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                        },
                        onClick = { onNavigate(CodexSettingsPage.PluginsApps) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    CodexExpressiveRow(
                        icon = Lucide.Webhook,
                        iconTint = p.success,
                        title = tr("Hooks 与实验特性", "Hooks & Experimental Flags"),
                        subtitle = tr(
                            "${eco.hooks.size} 个活跃 Hook（$inlineHookCount 内联）· $enabledFlags/${eco.experimentalFeatures.size} 实验开关",
                            "${eco.hooks.size} hooks ($inlineHookCount inline) · $enabledFlags/${eco.experimentalFeatures.size} flags",
                        ),
                        trailing = {
                            if (eco.hooks.isNotEmpty() || enabledFlags > 0) {
                                TagPill("${eco.hooks.size}/$enabledFlags", tone = p.accent)
                            }
                            Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp))
                        },
                        onClick = { onNavigate(CodexSettingsPage.HooksFeatures) },
                    )
                }
            }
        }

        // 4. System & Storage
        item(key = "sec_sys_hdr") {
            CodexSectionTitle(tr("系统与存储", "System & Storage"))
        }
        item(key = "sec_sys_card") {
            val runtimeSummary = buildString {
                append(rt.activeSystem.name)
                if (rt.activeSystem.name.equals("Ubuntu", ignoreCase = true)) {
                    append(" · ${rt.activeEngine.name}")
                }
                if (eco.remoteControl?.enabled == true) {
                    append(" · ")
                    append(tr("远程控制已开", "Remote On"))
                }
            }
            val storageSummary = buildString {
                append(formatByteSize(eco.storage.totalBytes))
                eco.diagnostics?.residentMemoryBytes?.let { rss ->
                    append(" · RSS ${rss / (1024L * 1024L)}MB")
                }
                append(" · config.toml")
            }
            CodexExpressiveCard {
                Column {
                    CodexExpressiveRow(
                        icon = Lucide.HardDrive,
                        iconTint = p.inkSecondary,
                        title = tr("双系统引擎与远程控制", "Runtime & Remote Control"),
                        subtitle = runtimeSummary,
                        trailing = { Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp)) },
                        onClick = { onNavigate(CodexSettingsPage.RuntimeRemote) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    CodexExpressiveRow(
                        icon = Lucide.Layers,
                        iconTint = p.inkSecondary,
                        title = tr("存储、诊断与 config.toml", "Storage, Diagnostics & config.toml"),
                        subtitle = storageSummary,
                        trailing = { Icon(Lucide.ChevronRight, null, tint = p.inkMuted, modifier = Modifier.size(16.dp)) },
                        onClick = { onNavigate(CodexSettingsPage.StorageConfig) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountAndModelHeroCard(
    account: Account?,
    activeModelId: String,
    activeProviderId: String,
    currentEffort: ReasoningEffort,
    connectedPiCount: Int,
    onClick: () -> Unit,
) {
    val p = LocalCodexPalette.current
    val isChannelB = activeProviderId.isNotBlank() &&
        !activeProviderId.equals("openai", ignoreCase = true) &&
        !activeProviderId.equals("codex", ignoreCase = true)
    val cardBg = lerp(p.surfaceElevated, p.accent, if (p.isDark) 0.09f else 0.05f)
    val shape = codexSquircle(CodexExpressiveTokens.CardRadius)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardBg, shape)
            .border(0.75.dp, p.accent.copy(alpha = 0.30f), shape)
            .clickable(onClick = onClick)
            .padding(CodexExpressiveTokens.CardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(codexSquircle(13.dp))
                    .background(p.accent.copy(alpha = if (p.isDark) 0.22f else 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.Cpu, null, tint = p.accent, modifier = Modifier.size(20.dp))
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

/**
 * General Page: Color Mode, Official Themes (synced to `[tui] theme`),
 * Display & Motion, Zero-Restart Bilingual Switch, and Realtime Voice.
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
        contentPadding = PaddingValues(
            start = CodexExpressiveTokens.PageHorizontal,
            end = CodexExpressiveTokens.PageHorizontal,
            top = 8.dp,
            bottom = 36.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "av_theme_hdr") {
            CodexSectionTitle(tr("主题预设与明暗模式", "Theme Presets & Color Mode"))
        }
        item(key = "av_theme_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CodexExpressiveSegmentBar(
                        labels = listOf(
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
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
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

        item(key = "av_optical_hdr") {
            CodexSectionTitle(tr("显示与动态优化", "Display & Motion"))
        }
        item(key = "av_optical_card") {
            CodexExpressiveCard {
                Column {
                    ModelsToggleRow(
                        title = tr("AMOLED 纯黑底层 (#000000)", "AMOLED Pure Black (#000000)"),
                        supporting = tr("深色模式下将背景压至纯黑以节省屏幕功耗", "Pitch-black canvas in dark mode"),
                        checked = CodexThemeStore.amoledPureBlackState,
                        onCheckedChange = { CodexThemeStore.setAmoledPureBlack(it) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("减少模糊效果（实色炭灰）", "Reduce Blur Effects"),
                        supporting = tr("关闭实时液态玻璃采样，切换至零功耗实色表面", "Switch translucent glass surfaces to opaque charcoal"),
                        checked = CodexThemeStore.reduceBlurState,
                        onCheckedChange = { CodexThemeStore.setReduceBlur(it) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("减弱动态效果", "Reduce Motion"),
                        supporting = tr("禁用空间弹跳动画，保留清晰进度提示", "Disable spring animations while keeping progress cues"),
                        checked = CodexThemeStore.reduceMotionState,
                        onCheckedChange = { CodexThemeStore.setReduceMotion(it) },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("思考状态扫光特效", "Thinking Text Shimmer"),
                        supporting = tr("关闭装饰扫光的同时保留实时思考摘要", "Disable decorative shimmer while keeping live thinking"),
                        checked = CodexThemeStore.shimmerEnabledState,
                        onCheckedChange = { CodexThemeStore.setShimmerEnabled(it) },
                    )
                }
            }
        }

        // --- Typography & Rich Rendering Studio ---
        item(key = "av_typo_hdr") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                CodexSectionTitle(tr("排版与富渲染引擎", "Typography & Rich Rendering"))
                if (CodexThemeStore.renderConfigState != RenderConfig()) {
                    Text(
                        text = tr("恢复默认", "Reset"),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = p.accent,
                        modifier = Modifier
                            .clip(codexSquircle(CodexRadii.Button))
                            .clickable { CodexThemeStore.resetTypographyDefaults() }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
        item(key = "av_typo_preview") {
            val previewMarkdown = remember(CodexLocale.currentLanguageState) {
                tr(
                    "### 实时排版预览\n中文与 `JetBrains Mono` 混排支持行内公式 \$E = mc^2\$，调节下方字号与行距即刻生效。\n\n```kotlin\nfun streamDelta(chunk: String): Int {\n    return chunk.length\n}\n```",
                    "### Live Typography Preview\nProse with `JetBrains Mono` inline code and math \$E = mc^2\$ updates live as you tune below.\n\n```kotlin\nfun streamDelta(chunk: String): Int {\n    return chunk.length\n}\n```",
                )
            }
            CodexExpressiveCard {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(CodexExpressiveTokens.CardPadding),
                ) {
                    CodexMarkdownText(
                        markdown = previewMarkdown,
                        streaming = false,
                        selectable = false,
                    )
                }
            }
        }
        item(key = "av_typo_scales") {
            val rc = CodexThemeStore.renderConfigState
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = tr("正文字号比例", "Body Text Size"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkSecondary,
                    )
                    val bodyScaleOptions = listOf(0.90f, 1.00f, 1.10f, 1.20f)
                    val bodySelected = bodyScaleOptions.indices.minByOrNull {
                        kotlin.math.abs(bodyScaleOptions[it] - rc.fontScale)
                    } ?: 1
                    CodexExpressiveSegmentBar(
                        labels = listOf(
                            tr("紧凑", "90%"),
                            tr("标准", "100%"),
                            tr("舒适", "110%"),
                            tr("大字", "120%"),
                        ),
                        selectedIndex = bodySelected,
                        onSelect = { idx ->
                            CodexThemeStore.updateRenderConfig { it.copy(fontScale = bodyScaleOptions[idx]) }
                        },
                    )

                    Text(
                        text = tr("代码字号比例（JetBrains Mono）", "Code Font Size (JetBrains Mono)"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkSecondary,
                    )
                    val codeScaleOptions = listOf(0.90f, 1.00f, 1.12f)
                    val codeSelected = codeScaleOptions.indices.minByOrNull {
                        kotlin.math.abs(codeScaleOptions[it] - rc.codeFontScale)
                    } ?: 1
                    CodexExpressiveSegmentBar(
                        labels = listOf(
                            tr("紧凑", "Small"),
                            tr("标准", "Default"),
                            tr("大号", "Large"),
                        ),
                        selectedIndex = codeSelected,
                        onSelect = { idx ->
                            CodexThemeStore.updateRenderConfig { it.copy(codeFontScale = codeScaleOptions[idx]) }
                        },
                    )

                    Text(
                        text = tr("行距与段落呼吸感", "Reading Density & Leading"),
                        style = MaterialTheme.typography.labelSmall,
                        color = p.inkSecondary,
                    )
                    val lineOptions = listOf(0.92f to 6f, 1.00f to 8f, 1.12f to 11f)
                    val lineSelected = lineOptions.indices.minByOrNull {
                        kotlin.math.abs(lineOptions[it].first - rc.lineSpacingMultiplier)
                    } ?: 1
                    CodexExpressiveSegmentBar(
                        labels = listOf(
                            tr("紧凑高密", "Tight"),
                            tr("均衡", "Balanced"),
                            tr("舒展阅读", "Relaxed"),
                        ),
                        selectedIndex = lineSelected,
                        onSelect = { idx ->
                            val (lineMult, paraDp) = lineOptions[idx]
                            CodexThemeStore.updateRenderConfig {
                                it.copy(lineSpacingMultiplier = lineMult, paragraphSpacingDp = paraDp)
                            }
                        },
                    )
                }
            }
        }
        item(key = "av_typo_toggles") {
            val rc = CodexThemeStore.renderConfigState
            CodexExpressiveCard {
                Column {
                    ModelsToggleRow(
                        title = tr("代码块默认显示行号", "Show Code Line Numbers"),
                        supporting = tr("在代码块左侧展示等宽行号栏，也可在单块顶部随时切换", "Display tabular line-number gutter in fenced code blocks"),
                        checked = rc.showLineNumbers,
                        onCheckedChange = { v -> CodexThemeStore.updateRenderConfig { it.copy(showLineNumbers = v) } },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("代码块默认自动换行", "Soft-Wrap Code Lines"),
                        supporting = tr("关闭时保留横向滑动并自动锁定横纵手势轴向", "Keep horizontal scrolling with 2D axis lock when off"),
                        checked = rc.wrapCodeLines,
                        onCheckedChange = { v -> CodexThemeStore.updateRenderConfig { it.copy(wrapCodeLines = v) } },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("超长代码块自动折叠", "Auto-Collapse Long Code Blocks"),
                        supporting = tr("超过 22 行的已落定代码块默认展示前 14 行以保持阅读流畅", "Fold settled code blocks over 22 lines until expanded"),
                        checked = rc.autoCollapseLongCode,
                        onCheckedChange = { v -> CodexThemeStore.updateRenderConfig { it.copy(autoCollapseLongCode = v) } },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("LaTeX 数学公式排版", "Math & LaTeX Rendering"),
                        supporting = tr("离线 MathJax 4 块级公式渲染（支持点击缩放）与行内公式美化", "Offline MathJax 4 display equations with zoom & inline math"),
                        checked = rc.enableMathRendering,
                        onCheckedChange = { v -> CodexThemeStore.updateRenderConfig { it.copy(enableMathRendering = v) } },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("Mermaid 图表与 SVG 矢量图", "Mermaid & SVG Diagrams"),
                        supporting = tr("离线渲染 Mermaid 12 流程图与净化 SVG，支持双指缩放灯箱", "Offline Mermaid 12 diagrams & sanitized SVG with lightbox"),
                        checked = rc.enableDiagramRendering,
                        onCheckedChange = { v -> CodexThemeStore.updateRenderConfig { it.copy(enableDiagramRendering = v) } },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("结构化数据交互视图", "Structured Data Trees & Tables"),
                        supporting = tr("自动将 JSON / YAML / XML / CSV 升级为可折叠树与数据表", "Render JSON/YAML/XML as interactive trees and CSV as tables"),
                        checked = rc.enableStructuredTrees,
                        onCheckedChange = { v -> CodexThemeStore.updateRenderConfig { it.copy(enableStructuredTrees = v) } },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = p.borderLight)
                    ModelsToggleRow(
                        title = tr("终端 ANSI 彩色输出", "ANSI Terminal Colors"),
                        supporting = tr("在命令卡片与终端代码块中还原 16/256/真彩色与 OSC-8 链接", "Render 16/256/truecolor SGR styles & OSC-8 links in output"),
                        checked = rc.enableAnsiColors,
                        onCheckedChange = { v -> CodexThemeStore.updateRenderConfig { it.copy(enableAnsiColors = v) } },
                    )
                }
            }
        }

        item(key = "av_lang_hdr") {
            CodexSectionTitle(tr("界面语言", "Interface Language"))
        }
        item(key = "av_lang_card") {
            CodexExpressiveCard {
                Column(
                    modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Lucide.Globe, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        Text(
                            text = tr("零重启即时切换双语界面", "Instant zero-restart bilingual switch"),
                            style = MaterialTheme.typography.bodySmall,
                            color = p.inkSecondary,
                        )
                    }
                    val cur = CodexLocale.currentLanguageState
                    CodexExpressiveSegmentBar(
                        labels = listOf(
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

        item(key = "av_voice_hdr") {
            CodexSectionTitle(tr("实时语音音色", "Realtime Voice"))
        }
        item(key = "av_voice_card") {
            val vs = eco.voiceSettings
            CodexExpressiveCard {
                if (vs == null || (vs.voices.isEmpty() && vs.voice.isNullOrBlank())) {
                    Text(
                        text = tr(
                            "登录官方 Codex 账号并连接后，可在此选择实时语音默认音色。",
                            "Sign in and connect to Codex to configure Realtime Voice.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = p.inkMuted,
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                    )
                } else {
                    Column(
                        modifier = Modifier.padding(CodexExpressiveTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Lucide.Volume2, null, tint = p.accent, modifier = Modifier.size(16.dp))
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
